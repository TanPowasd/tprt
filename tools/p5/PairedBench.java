import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;

/** Same-thread cross-check. Each loader owns a different JAR, extracted library, and ledger. */
public final class PairedBench {
    private static final class Build extends URLClassLoader {
        final Method pool, aim, result;

        private static URL[] locations(String jar, String rust) throws Exception {
            var tools = PairedBench.class.getProtectionDomain().getCodeSource().getLocation();
            var mod = Path.of(jar).toUri().toURL();
            return rust == null ? new URL[]{tools, mod} : new URL[]{tools, Path.of(rust).toUri().toURL(), mod};
        }

        Build(String[] args, int index) throws Exception {
            super(locations(args[index], args.length == 5 ? args[index + 3] : null),
                    ClassLoader.getPlatformClassLoader());
            var probe = loadClass("NativeBench");
            int expected = args.length == 5 ? 8 : 15;
            if (!probe.getMethod("flags").invoke(null).equals(expected)) throw new AssertionError("backend " + args[index]);
            pool = probe.getMethod("poolProbe", int.class, boolean.class);
            aim = probe.getMethod("aimProbe", String.class, int.class, boolean.class);
            result = probe.getMethod("observed");
        }

        Runnable[] pool(int n, boolean active) throws Exception {
            return (Runnable[]) pool.invoke(null, n, active);
        }

        Runnable[] aim(String pattern, int n, boolean homing) throws Exception {
            return (Runnable[]) aim.invoke(null, pattern, n, homing);
        }
    }

    private static long time(Runnable task) {
        long start = System.nanoTime();
        task.run();
        return System.nanoTime() - start;
    }

    private static void measure(Build p4, Build p5, String name, int n, int calls, Runnable[] a, Runnable[] b)
            throws Exception {
        for (int i = 0; i < a.length - 1; i++) {
            String task = a.length == 2 ? name : name.replace("/", i == 0 ? "-score-" : "-pack-");
            for (int j = -NativeBench.WARMUP; j < NativeBench.SAMPLES; j++) {
                boolean aFirst = (j & 1) == 0;
                long first = time(aFirst ? a[i] : b[i]);
                long second = time(aFirst ? b[i] : a[i]);
                if (!p4.result.invoke(null).equals(p5.result.invoke(null))) throw new AssertionError(task + "/" + n);
                if (j >= 0) System.out.println(task + "/" + n + "," + j + "," + calls + ","
                        + (aFirst ? first : second) + "," + (aFirst ? second : first));
            }
        }
        a[a.length - 1].run();
        b[b.length - 1].run();
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 3 && args.length != 5) {
            throw new IllegalArgumentException("old.jar new.jar reverse [old-rust-directory new-rust-directory]");
        }
        boolean reverse = Boolean.parseBoolean(args[2]);
        try (var first = new Build(args, reverse ? 1 : 0); var second = new Build(args, reverse ? 0 : 1)) {
            var a = reverse ? second : first;
            var b = reverse ? first : second;
            System.out.println("task,round,calls,p4,p5");
            for (int n : new int[]{1, 32, 256, 2048}) {
                for (boolean active : new boolean[]{false, true}) {
                    measure(a, b, active ? "settle" : "absent", n, Math.max(16, 32768 / Math.max(32, n)),
                            a.pool(n, active), b.pool(n, active));
                }
            }
            for (int n : new int[]{12, 16, 64, 127, 128, 129, 512, 2048}) {
                for (String pattern : new String[]{"sparse", "mixed", "dense"}) {
                    for (boolean homing : new boolean[]{false, true}) {
                        if (n == 12 && !homing || n == 16 && homing) continue;
                        if (n >= 127 && n <= 129 && (!homing || !pattern.equals("mixed"))) continue;
                        measure(a, b, (homing ? "soul/" : "priority/") + pattern, n,
                                Math.max(NativeBench.SETS, 131072 / n),
                                a.aim(pattern, n, homing), b.aim(pattern, n, homing));
                    }
                }
            }
        }
    }
}
