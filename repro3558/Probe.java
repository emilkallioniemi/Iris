package repro;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;
import net.irisshaders.iris.uniforms.CapturedRenderingState;

public final class Probe implements PreLaunchEntrypoint {
    private static final CapturedRenderingState STATE = CapturedRenderingState.INSTANCE;

    private static Field field(Class<?> owner, String name) throws Exception {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static Method method(Class<?> owner, String name) {
        Method method = Arrays.stream(owner.getDeclaredMethods())
                .filter(m -> m.getName().equals(name)).findFirst().orElseThrow();
        method.setAccessible(true);
        return method;
    }

    // Model a bulk writer. Only the first integer (our sequence marker) matters here.
    private static void appendBatch(Object storage, int size) throws Exception {
        Class<?> type = storage.getClass();
        Field count = field(type, "currentParticleIndex");
        Field capacity = field(type, "capacity");
        Field ints = field(type, "intValues");
        Field floats = field(type, "floatValues");
        int start = count.getInt(storage);
        int end = start + size;
        if (end > capacity.getInt(storage)) {
            int cap = Math.max(end, 2 * capacity.getInt(storage));
            capacity.setInt(storage, cap);
            floats.set(storage, Arrays.copyOf((float[]) floats.get(storage), 12 * cap));
            ints.set(storage, Arrays.copyOf((int[]) ints.get(storage), 2 * cap));
        }
        int[] values = (int[]) ints.get(storage);
        for (int i = start; i < end; i++) values[2 * i] = i;
        count.setInt(storage, end);
    }

    private static void add(Method add, Object storage, int index, int id) throws Exception {
        STATE.setCurrentRenderedParticle(id);
        add.invoke(storage, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, index, 0);
    }

    private static void check(int[] runs) throws Exception {
        Class<?> type = Class.forName("net.minecraft.client.renderer.state.level.QuadParticleRenderState$Storage");
        var ctor = type.getDeclaredConstructor();
        ctor.setAccessible(true);
        Object storage = ctor.newInstance();
        Method add = method(type, "add");
        Method each = method(type, "forEachParticle");
        // Seed nonzero IDs to detect stale entries when the next frame reuses storage.
        for (int i = 0; i < 8; i++) add(add, storage, i, 17 + i);
        method(type, "clear").invoke(storage);

        int[] expected = new int[Arrays.stream(runs).map(Math::abs).sum()];
        int index = 0;
        for (int run : runs) {
            if (run < 0) {
                appendBatch(storage, -run);
                index += -run;
            } else {
                for (int j = 0; j < run; j++, index++) {
                    expected[index] = index + 18;
                    add(add, storage, index, expected[index]);
                }
            }
        }

        STATE.setCurrentRenderedParticle(-1);
        int[] count = {0};
        int[] wrong = {0};
        Object consumer = Proxy.newProxyInstance(type.getClassLoader(), each.getParameterTypes(), (p, m, args) -> {
            int i = count[0]++;
            if ((int) args[12] != i || STATE.getCurrentRenderedParticle() != expected[i]) wrong[0]++;
            return null;
        });
        each.invoke(storage, consumer);
        if (count[0] != expected.length) throw new AssertionError("Wrong particle count");
        if (STATE.getCurrentRenderedParticle() != 0) throw new AssertionError("Missing reset");
        if (wrong[0] != 0) throw new AssertionError(wrong[0] + " wrong IDs or markers");
    }

    @Override
    public void onPreLaunch() {
        int failures = 0;
        for (int[] runs : new int[][] {
                {0}, {1}, {512}, {1023}, {1024}, {1025}, {2049}, {8193}, {7},
                {-1024}, {-1025}, {-8193}, {-1025, 1}, {1, -1024}, {3, -1025, 2}, {5, -3, 2, -2}, {-7}
        }) {
            try {
                check(runs);
                System.out.println("PASS " + Arrays.toString(runs));
            } catch (Throwable t) {
                failures++;
                while (t.getCause() != null) t = t.getCause();
                System.out.println("FAIL " + Arrays.toString(runs) + " " + t + " " + t.getStackTrace()[0]);
            }
        }
        System.exit(failures == 0 ? 0 : 1);
    }
}
