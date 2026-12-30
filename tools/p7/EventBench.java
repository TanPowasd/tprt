import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.UUID;
import java.util.SplittableRandom;
import org.mylove.tprt.perf.ops.TprtNativeOps;
import java.util.function.LongSupplier;
import org.mylove.tprt.perf.ops.NativeOpsBridge;
import org.mylove.tprt.pool.JavaFallbackPoolBackend;
import org.mylove.tprt.pool.NativePoolBridge;
import org.mylove.tprt.pool.PoolBackend;
import org.mylove.tprt.pool.PoolPolicy;

/** Rotate three independent class loaders. Compare every round including warmup. */
public final class EventBench {
    static final int CALLS = 4096, WARM = 40, ROUNDS = 61;
    private static final String[] CASES = {"damage", "token", "guard", "heal", "absent-heal", "read",
            "aim/12", "aim/32", "aim/64", "aim/256", "aim/512"};

    public static final class Work {
        static LongSupplier tracking(int n, boolean java) {
            TprtNativeOps.setMode(java ? TprtNativeOps.ExecutionMode.FORCE_JAVA : TprtNativeOps.ExecutionMode.AUTO);
            var rng = new SplittableRandom(3506L + n);
            var rows = new double[32][3][n];
            for (var p : rows) {
                for (int i = 0; i < n; i++) {
                    boolean near = rng.nextBoolean();
                    double z = rng.nextDouble(4, 28);
                    p[0][i] = near ? z * rng.nextDouble(-.16, .16) : rng.nextDouble(-32, 32);
                    p[1][i] = rng.nextDouble(-1, 2) + 1;
                    p[2][i] = near ? z : rng.nextDouble(-32, 32);
                }
            }
            var scratch = new TprtNativeOps.SpatialScratch();
            scratch.ensureCapacity(n);
            var stats = TprtNativeOps.AIM_CONE_BEST.metrics();
            int calls = 32768 / n;
            return () -> {
                long sum = 0;
                long before = stats.nativeCalls();
                for (int j = 0; j < calls; j++) {
                    var p = rows[j & 31];
                    for (int i = 0; i < n; i++) scratch.setPoint(i, p[0][i], p[1][i], p[2][i]);
                    int winner = TprtNativeOps.aimConeBest(n, scratch, 0, 1.6, 0, 0, 0, 1,
                            Math.cos(Math.toRadians(22)), 0, 1.45, 1, 0, 0, 1, Math.cos(Math.toRadians(75)), 32);
                    sum = 31 * sum + winner;
                }
                if (stats.nativeCalls() - before != (java ? 0 : calls)) throw new AssertionError("tracking route");
                return sum;
            };
        }

        public static LongSupplier setup(String task, boolean java) {
            if (!java && NativeOpsBridge.getCapabilityFlags() != 15) throw new AssertionError("packaged backend");
            if (task.startsWith("aim/")) return tracking(Integer.parseInt(task.substring(4)), java);
            PoolBackend backend = java ? new JavaFallbackPoolBackend() : new NativePoolBridge();
            backend.clearAll();
            backend.resetRules();
            backend.setGlobalSanitizeForPlayers(false);
            int source = backend.internSource("test:normal", "", "", "");
            var policy = PoolPolicy.builder().sanitizeEnabled(true).deferRatio(.375f).damageCapPerHit(4).build();
            var ids = new UUID[256];
            for (int i = 0; i < ids.length; i++) {
                var key = ids[i] = new UUID(77 + (i % 11), 787 + i);
                if (!task.equals("absent-heal")) backend.setPolicy(key, false, policy);
                if (task.equals("token")) backend.beginToken(key);
                if (task.equals("read")) backend.addHealPool(key, false, i + 1);
            }
            return switch (task) {
                case "damage" -> () -> {
                    long sum = 0;
                    for (int i = 0; i < CALLS; i++) {
                        var hit = backend.processIncomingDamage(ids[i & 255], source, 1.25f, 10, 20, false, false);
                        sum += hit.flags() + Float.floatToRawIntBits(hit.damagePool()) + 31L * Float.floatToRawIntBits(hit.passthrough());
                    }
                    return sum;
                };
                case "token", "guard" -> () -> {
                    long sum = 0;
                    for (int i = 0; i < CALLS; i++) {
                        var result = backend.processSetHealthGuard(ids[i & 255], source, 20, 13, 20, false);
                        sum += result.action() + Float.floatToRawIntBits(result.damagePool())
                                + 31L * Float.floatToRawIntBits(result.targetHp());
                    }
                    return sum;
                };
                case "heal", "absent-heal" -> () -> {
                    long sum = 0;
                    for (int i = 0; i < CALLS; i++) {
                        var result = backend.processIncomingHeal(ids[i & 255], .75f, 10, 20, 0, .5f, false);
                        sum += Float.floatToRawIntBits(result.passthroughHeal()) + 31L * Float.floatToRawIntBits(result.healPool());
                    }
                    return sum;
                };
                case "read" -> () -> {
                    long sum = 0;
                    for (int i = 0; i < CALLS; i++) sum += Float.floatToRawIntBits(backend.getPools(ids[i & 255]).healPool());
                    return sum;
                };
                default -> throw new IllegalArgumentException(task);
            };
        }
    }

    private static URLClassLoader load(String jar) throws Exception {
        return new URLClassLoader(new URL[]{EventBench.class.getProtectionDomain().getCodeSource().getLocation(),
                Path.of(jar).toUri().toURL()}, ClassLoader.getPlatformClassLoader());
    }

    public static void main(String[] args) throws Exception {
        int rotate = Integer.parseInt(args[2]);
        try (var a = load(args[0]); var b = load(args[1]); var c = load(args[1])) {
            var loaders = new ClassLoader[]{a, b, c};
            System.out.println("task,round,p6,p7,java,control");
            for (String task : CASES) {
                var ops = new LongSupplier[3];
                for (int j = 0; j < 3; j++) {
                    int side = (rotate + j) % 3;
                    ops[side] = (LongSupplier) loaders[side].loadClass("EventBench$Work")
                            .getMethod("setup", String.class, boolean.class).invoke(null, task, side == 2);
                }
                long[] ns = new long[3], sums = new long[3];
                for (int r = -WARM; r < ROUNDS; r++) {
                    for (int i = 0; i < 3; i++) {
                        int side = (r + WARM + rotate + i * (1 + (rotate & 1))) % 3;
                        long before = System.nanoTime();
                        sums[side] = ops[side].getAsLong();
                        ns[side] = System.nanoTime() - before;
                    }
                    if (sums[0] != sums[1] || sums[1] != sums[2]) throw new AssertionError(task + "/" + r);
                    if (r >= 0) System.out.println(task + "," + r + "," + ns[0] + "," + ns[1] + "," + ns[2] + "," + sums[0]);
                }
            }
        }
    }
}
