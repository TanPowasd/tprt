import org.mylove.tprt.perf.ops.NativeOpsBridge;
import org.mylove.tprt.perf.ops.TprtNativeOps;
import org.mylove.tprt.pool.NativeLibraryLoader;
import org.mylove.tprt.pool.NativePoolBridge;
import org.mylove.tprt.pool.PoolPolicy;

import java.util.SplittableRandom;
import java.util.UUID;

/** Run against a single distributed JAR, with neither Forge nor the project output on the classpath. */
public final class NativeBench {
    static final int WARMUP = 32, SAMPLES = 41, SETS = 32;
    static volatile long sink;

    private static void measure(String name, int size, int calls, Runnable run) {
        for (int round = -WARMUP; round < SAMPLES; round++) {
            long start = System.nanoTime();
            run.run();
            long elapsed = System.nanoTime() - start;
            if (round >= 0) System.out.println(name + "," + size + "," + round + "," + calls + "," + elapsed + "," + sink);
        }
    }

    public static Runnable[] poolProbe(int n, boolean active) {
        var backend = new NativePoolBridge();
        var hi = new long[n];
        var lo = new long[n];
        var hp = new float[n];
        var max = new float[n];
        var players = new boolean[n];
        var out = new float[4][n];
        var policy = PoolPolicy.builder().damageDrainRate(0).damageDrainFloor(1).damageDrainInterval(1)
                .healDrainRate(0).healDrainFloor(1).healDrainInterval(1)
                .fullHpMode(PoolPolicy.FullHpMode.DRAIN_OVERFLOW).build();
        int calls = Math.max(16, 32768 / Math.max(32, n));
        for (int i = 0; i < n; i++) {
            hi[i] = 0x54505254;
            lo[i] = 10000L + i;
            players[i] = i % 7 == 0;
            hp[i] = i % 4 == 1 ? 14 : 20;
            max[i] = 20;
            if (active) {
                var id = new UUID(hi[i], lo[i]);
                backend.setPolicy(id, players[i], policy);
                if (i % 2 == 0) backend.addDamagePool(id, players[i], 1_000_000);
                else backend.addHealPool(id, players[i], 1_000_000);
            }
        }
        long[] tick = {0};
        Runnable operation = () -> {
            for (int j = 0; j < calls; j++) {
                backend.tickBatch(++tick[0], n, hi, lo, hp, max, players, out[0], out[1], out[2], out[3]);
            }
            sink = Float.floatToRawIntBits(out[2][0]) + 31L * Float.floatToRawIntBits(out[3][n - 1]);
        };
        Runnable verify = () -> {
            for (int i = 0; i < n; i++) {
                for (int k = 0; k < 4; k++) {
                    float expected = active && i % 2 == k % 2 ? (k < 2 ? 1 : 1_000_000 - tick[0]) : 0;
                    if (out[k][i] != expected) throw new AssertionError("pool " + k + "/" + i);
                }
            }
            backend.clearAll();
        };
        return new Runnable[]{operation, verify};
    }

    private static void pool(int n, boolean active) {
        var probe = poolProbe(n, active);
        measure(active ? "settle" : "absent", n, Math.max(16, 32768 / Math.max(32, n)), probe[0]);
        probe[1].run();
    }

    private static int select(int n, TprtNativeOps.SpatialScratch scratch, boolean homing) {
        if (homing) return TprtNativeOps.aimConeBest(n, scratch, 0, 1.6, 0, 0, 0, 1,
                Math.cos(Math.toRadians(22)), 0, 1.45, 1, 0, 0, 1, Math.cos(Math.toRadians(75)), 32);
        return TprtNativeOps.coneBestPrioritized(n, scratch, 0, 1.6, 0, 0, 0, 1,
                0.5, 48, Math.cos(Math.atan2(12, 48)), 0.75, 0.25);
    }

    public static Runnable[] aimProbe(String pattern, int n, boolean homing) {
        var random = new SplittableRandom(3506L + n);
        var points = new double[SETS][4][n];
        var scratch = new TprtNativeOps.SpatialScratch[SETS];
        var expected = new int[SETS];
        TprtNativeOps.setMode(TprtNativeOps.ExecutionMode.FORCE_JAVA);
        for (int s = 0; s < SETS; s++) {
            var b = scratch[s] = new TprtNativeOps.SpatialScratch();
            b.ensureCapacity(n);
            var p = points[s];
            for (int i = 0; i < n; i++) {
                boolean near = pattern.equals("dense") || pattern.equals("mixed") && random.nextBoolean();
                double max = homing ? 32 : 48;
                double z = random.nextDouble(4, max - 4);
                p[0][i] = near ? z * random.nextDouble(-.16, .16) : random.nextDouble(-max, max);
                p[1][i] = random.nextDouble(-1, 2) + (homing ? 1 : 0);
                p[2][i] = near ? z : random.nextDouble(-max, max);
                p[3][i] = p[1][i] + 1.65;
                b.setPointWithEye(i, p[0][i], p[1][i], p[2][i], p[3][i]);
            }
            expected[s] = select(n, b, homing);
        }
        TprtNativeOps.setMode(TprtNativeOps.ExecutionMode.AUTO);
        for (int s = 0; s < SETS; s++) {
            if (select(n, scratch[s], homing) != expected[s]) throw new AssertionError("winner " + pattern + "/" + n);
        }
        var op = homing ? TprtNativeOps.AIM_CONE_BEST : TprtNativeOps.CONE_BEST_PRIORITIZED;
        var metrics = op.metrics();
        long before = metrics.nativeCalls();
        int calls = Math.max(SETS, 131072 / n);
        var probes = new Runnable[3];
        for (boolean pack : new boolean[]{false, true}) {
            probes[pack ? 1 : 0] = () -> {
                long sum = 0;
                for (int j = 0; j < calls; j++) {
                    int s = j % SETS;
                    var b = scratch[s];
                    if (pack) {
                        var p = points[s];
                        if (homing) {
                            for (int i = 0; i < n; i++) b.setPoint(i, p[0][i], p[1][i], p[2][i]);
                        } else {
                            for (int i = 0; i < n; i++) b.setPointWithEye(i, p[0][i], p[1][i], p[2][i], p[3][i]);
                        }
                    }
                    sum += select(n, b, homing);
                }
                sink = sum;
            };
        }
        probes[2] = () -> {
            if (metrics.nativeCalls() - before != (n < op.nativeThreshold() ? 0 : 2L * calls * (WARMUP + SAMPLES))) {
                throw new AssertionError("unexpected native routing");
            }
        };
        return probes;
    }

    private static void aim(String pattern, int n, boolean homing) {
        var probes = aimProbe(pattern, n, homing);
        for (boolean pack : new boolean[]{false, true}) {
            measure((homing ? "soul-" : "priority-") + (pack ? "pack-" : "score-") + pattern,
                    n, Math.max(SETS, 131072 / n), probes[pack ? 1 : 0]);
        }
        probes[2].run();
    }

    public static int flags() {
        if (!NativeLibraryLoader.ensureLoaded() || !NativeOpsBridge.isDirectOpsAvailable()) {
            throw new IllegalStateException(NativeLibraryLoader.getStatusReason());
        }
        return NativeOpsBridge.getCapabilityFlags();
    }

    public static long observed() {
        return sink;
    }

    public static void main(String[] args) {
        System.err.println("flags=" + flags());
        System.out.println("path,n,round,calls,ns,observed");
        for (int size : new int[]{1, 32, 256, 2048}) {
            pool(size, false);
            pool(size, true);
        }
        for (int size : new int[]{16, 64, 512, 2048}) {
            for (String distribution : new String[]{"sparse", "mixed", "dense"}) {
                aim(distribution, size, false);
                aim(distribution, size == 16 ? 12 : size, true);
            }
        }
        for (int size : new int[]{127, 128, 129}) aim("mixed", size, true);
    }
}
