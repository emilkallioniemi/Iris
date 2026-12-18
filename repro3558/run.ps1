#requires -Version 7.0
param(
    [Parameter(Mandatory)] [string] $Client,
    [Parameter(Mandatory)] [string] $Libraries,
    [Parameter(Mandatory)] [string] $Mods
)
$ErrorActionPreference = 'Stop'
$root = (New-Item -ItemType Directory -Path (Join-Path ([IO.Path]::GetTempPath()) ([guid]::NewGuid().ToString()))).FullName
Write-Host "Isolated run directory $root"
$libs = @(Get-ChildItem -LiteralPath $Libraries -Recurse -Filter '*.jar')
$loader = @($libs | Where-Object Name -Like 'fabric-loader-0.20.1.jar')
if ($loader.Count -ne 1) { throw 'Expected one Fabric Loader 0.20.1' }
$clientJar = (Get-Item -LiteralPath $Client).FullName
$files = foreach ($pattern in 'iris-fabric-1.12.5*.jar','fabric-api-0.169.5*.jar','sodium-fabric-0.9.4*.jar') {
    $file = @(Get-ChildItem -LiteralPath $Mods -Filter $pattern)
    if ($file.Count -ne 1) { throw "Expected one $pattern" }
    $file[0]
}
$source = (Resolve-Path "$PSScriptRoot/../common/src/main/java/net/irisshaders/iris/mixin/MixinQuadParticleStorage.java").Path
Push-Location $root
try {
    New-Item -ItemType Directory -Path run/mods,probe,patch | Out-Null
    foreach ($file in $files) { Copy-Item -LiteralPath $file.FullName -Destination run/mods }
    $iris = (Get-Item run/mods/iris*.jar).FullName
    $extra = 'META-INF/jars/mixinextras-fabric-0.5.5.jar'
    jar xf $loader[0].FullName $extra
    if ($LASTEXITCODE) { throw 'Cannot extract MixinExtras' }
    $cp = ($libs.FullName + @($clientJar,$extra)) -join [IO.Path]::PathSeparator
    $compile = $cp + [IO.Path]::PathSeparator + $iris
    ('-cp "' + $cp.Replace('\','/') + '"') | Set-Content run.args
    ('-cp "' + $compile.Replace('\','/') + '"') | Set-Content compile.args
    '{"schemaVersion":1,"id":"probe","version":"1.0.0","entrypoints":{"preLaunch":["repro.Probe"]}}' | Set-Content probe/fabric.mod.json
    javac '@compile.args' -proc:none -d probe "$PSScriptRoot/Probe.java"
    if ($LASTEXITCODE) { throw 'Probe compilation failed' }
    jar cf run/mods/probe.jar -C probe .
    if ($LASTEXITCODE) { throw 'Cannot package probe' }
    foreach ($label in 'stock','patched') {
        if ($label -eq 'patched') {
            javac '@compile.args' -proc:none -d patch $source
            if ($LASTEXITCODE) { throw 'Mixin compilation failed' }
            jar uf $iris -C patch .
            if ($LASTEXITCODE) { throw 'Cannot update temporary JAR' }
        }
        java '@run.args' '-Djava.awt.headless=true' net.fabricmc.loader.impl.launch.knot.KnotClient --gameDir run *> "$label.log"
        $status = $LASTEXITCODE
        $lines = @(Get-Content "$label.log" | Where-Object { $_ -match '^(PASS|FAIL) ' })
        Write-Host $label
        $lines
        if ($lines.Count -ne 17) { throw "Incomplete run. See $label.log" }
        if ($label -eq 'stock') {
            if ($status -ne 1 -or !($lines -match '^FAIL \[-1025\].*Index 1024 out of bounds for length 1024.*restoreParticleId')) {
                throw 'Expected stock crash was not reproduced'
            }
        } elseif ($status -ne 0 -or ($lines -match '^FAIL')) { throw 'Regression detected' }
    }
} finally {
    Pop-Location
}
