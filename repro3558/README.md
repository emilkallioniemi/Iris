# Regression probe for IrisShaders/Iris#3558

This branch includes the fix and a standalone Fabric pre-launch probe. The PR contains only the mixin change. No world, account, graphics context or shader pack is needed.

## Run

Use JDK 25 on PATH and PowerShell 7. Supply a Minecraft 26.4.1 client JAR, a directory containing its runtime libraries (including Fabric Loader 0.20.1, Sponge Mixin and ASM), and the Fabric mods directory with Iris 1.12.5, Sodium 0.9.4 and Fabric API 0.169.5. Use a single version of each library. The loader includes MixinExtras 0.5.5. Tested on Windows with the following layout.

~~~powershell
git clone --depth 1 -b test/3558 https://github.com/emilkallioniemi/Iris.git iris-probe
Set-Location iris-probe
$lc = "$HOME/.lunarclient"
./repro3558/run.ps1 -Client "$lc/shared/versions/26.4.1/26.4.1.jar" -Libraries "$lc/shared/libraries" -Mods "$lc/profiles/26/mods/fabric-26.4.1"
~~~

The script prints the temporary run directory and leaves both logs there. It copies only the three named mods, runs the stock release, then compiles the changed mixin against that release and replaces just that class in the temporary copy. It requires the stock index-1024 crash and 17 passing patched cases. The stock Iris JAR tested had SHA-256 86b1bc1c18d1ea41d2a752a35ec1f1b4bf2fc0f5c957fda5895ba1fcc247f51d.

## What this checks

Fabric transforms the actual Minecraft Storage class. Positive lengths call add with distinct IDs. Negative lengths model an external batch writer by updating vanilla buffers, capacity and count directly. For example, [-1025, 1] appends 1,025 entries directly, then one through add. Every case seeds eight nonzero IDs and calls clear before testing. The consumer checks order, per-particle IDs (zero for untracked particles), callback count and the final state reset.

[Stock output](stock.txt) and [patched output](patched.txt) contain the case results. The probe models the storage writes, without launching Lunar or testing visual output. This distinguishes the failure from vanilla growth, which passes on stock Iris even at 8,193 particles.
