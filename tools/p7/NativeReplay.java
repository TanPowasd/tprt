import java.io.BufferedOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.SplittableRandom;
import java.util.UUID;

import org.mylove.tprt.pool.JavaFallbackPoolBackend;
import org.mylove.tprt.pool.NativePoolBridge;
import org.mylove.tprt.pool.PoolBackend;
import org.mylove.tprt.pool.PoolPolicy;
import org.mylove.tprt.perf.ops.NativeOpsBridge;

import static org.mylove.tprt.perf.ops.TprtNativeOps.*;

/** Deterministic, packaged JNI differential. Write raw bits, including signed zero and NaNs. */
public final class NativeReplay {
    private static final DataOutputStream OUT = new DataOutputStream(new BufferedOutputStream(System.out));
    private static final float[] EDGE = {-0f, 0f, -1f, Float.MIN_VALUE, Float.NaN, Float.NEGATIVE_INFINITY,
            Float.POSITIVE_INFINITY, Float.MAX_VALUE, 1e-4f, Math.nextDown(1e-4f), Math.nextUp(1e-4f),
            1e-6f, Math.nextUp(1e-6f), .05f, .25f, .5f, 1f, 10f, 20f, Math.nextDown(20f), 256f};

    private static float amount(SplittableRandom rng) {
        return rng.nextBoolean() ? EDGE[rng.nextInt(EDGE.length)] : (float) rng.nextDouble(0, 64);
    }

    private static void bits(float... values) throws IOException {
        for (float value : values) OUT.writeInt(Float.floatToRawIntBits(value));
    }

    private static int[] sources(PoolBackend ledger) throws IOException {
        ledger.resetRules();
        int[] ids = new int[4];
        for (int t = 0; t < 4; t++) {
            String key = "trial:source" + t;
            if (t > 0) ledger.addRule(t, PoolBackend.KIND_DAMAGE_TYPE_ID, key);
            ids[t] = ledger.internSource(key, "", "", "");
            if (ledger.classifySource(ids[t]) != t) throw new AssertionError("tier " + t);
            OUT.writeInt(ids[t]);
        }
        return ids;
    }

    private static PoolPolicy policy(SplittableRandom rng) {
        return PoolPolicy.builder().sanitizeEnabled(rng.nextBoolean()).allowNeutralize(rng.nextBoolean())
                .deferRatio((float) rng.nextDouble()).damageDrainRate(.2f).damageDrainFloor(amount(rng))
                .healDrainRate(.3f).healDrainFloor(amount(rng)).fullHpDecayRate(.05f)
                .healDrainInterval(rng.nextInt(0, 22)).damageDrainInterval(rng.nextInt(0, 22))
                .emergencyHealRatio(rng.nextBoolean() ? 1 : .25f).damageCapPerHit(amount(rng))
                .blacklistCapPerHit(amount(rng)).fullHpMode(PoolPolicy.FullHpMode.values()[rng.nextInt(3)]).build();
    }

    private static void batch(PoolBackend ledger, UUID[] ids, int size, int tick, int kind,
                              SplittableRandom rng) throws IOException {
        var hi = new long[size];
        var lo = new long[size];
        var health = new float[size];
        var max = new float[size];
        var players = new boolean[size];
        for (int i = 0; i < size; i++) {
            UUID key = ids[i % 5 == 0 ? 0 : rng.nextInt(ids.length)];
            hi[i] = key.getMostSignificantBits();
            lo[i] = key.getLeastSignificantBits();
            health[i] = amount(rng);
            max[i] = rng.nextBoolean() ? 20 : amount(rng);
            players[i] = rng.nextBoolean();
        }
        float[][] output = new float[4][size + 2];
        if (kind == 1) output[2] = new float[size / 2];
        for (var column : output) Arrays.fill(column, -1234f);
        if (kind == 2) output[1] = health;
        if (kind == 3) output[2] = output[0];
        if (kind == 4) max = Arrays.copyOf(max, size / 3);
        ledger.tickBatch(tick, size, hi, lo, health, max, players, output[0], output[1], output[2], output[3]);
        for (var column : output) bits(column);
    }

    private static void ledger(int flags) throws Exception {
        PoolBackend l = flags == 0 ? new JavaFallbackPoolBackend() : new NativePoolBridge();
        var rng = new SplittableRandom(715260);
        UUID[] ids = new UUID[113];
        for (int i = 0; i < ids.length; i++) ids[i] = new UUID(rng.nextLong(), rng.nextLong());
        l.clearAll();
        int[] src = sources(l);
        for (int i = 0; i < 65536; i++) {
            UUID key = ids[rng.nextInt(ids.length)];
            boolean player = rng.nextBoolean();
            int source = src[rng.nextInt(src.length)];
            float a = amount(rng), b = amount(rng);
            switch (rng.nextInt(16)) {
                case 0 -> l.clearEntity(key);
                case 1 -> l.setPolicy(key, player, policy(rng));
                case 2 -> l.setExternalBridgePool(key, player, a);
                case 3 -> l.beginToken(key);
                case 4 -> l.endToken(key);
                case 5 -> l.setGlobalSanitizeForPlayers(player);
                case 6, 7 -> {
                    var d = player ? l.addDamagePool(key, false, a) : l.addHealPool(key, true, a);
                    bits(d.neutralized(), d.damagePool(), d.healPool());
                }
                case 8, 9 -> {
                    var d = l.processIncomingDamage(key, source, a, b, 20, player, i % 17 == 0);
                    OUT.writeInt(d.flags());
                    bits(d.passthrough(), d.deferred(), d.neutralized(), d.damagePool(), d.healPool());
                }
                case 10, 11 -> {
                    var g = l.processSetHealthGuard(key, source, a, b, 20, player);
                    OUT.writeInt(g.action());
                    bits(g.targetHp(), g.washed(), g.neutralized(), g.damagePool(), g.healPool());
                }
                case 12, 13 -> {
                    var d = l.processIncomingHeal(key, a, b, 20, player ? 0f : .75f,
                            i % 3 == 0 ? 0f : .4f, player);
                    bits(d.passthroughHeal(), d.storedToPool(), d.neutralized(), d.damagePool(), d.healPool());
                }
                case 14 -> {
                    var d = l.exportSnapshot(key);
                    bits(d.damagePool(), d.healPool());
                    OUT.writeLong(d.checksum());
                    OUT.writeBoolean(l.importSnapshot(key, player, d.damagePool(), d.healPool(), d.checksum(), true));
                }
                default -> batch(l, ids, rng.nextInt(1, 85), i / 16, flags == 0 ? 0 : rng.nextInt(5), rng);
            }
            var current = l.getPools(key);
            bits(current.damagePool(), current.healPool(), current.externalBridgePool());
        }
        // Alternate live rows and a truly empty ledger, including retained-buffer capacity boundaries.
        for (int size : new int[]{1, 32, 257, 16383, 16384, 16385, 64, 2}) {
            l.clearAll();
            l.addDamagePool(ids[0], true, 8);
            l.addHealPool(ids[1], true, 4);
            batch(l, ids, size, 100, 0, rng);
            l.clearAll();
            batch(l, ids, size, 101, 0, rng);
            if (flags != 0) {
                for (int kind = 1; kind <= 4; kind++) batch(l, ids, size, 101, kind, rng);
            }
        }
    }

    private static void aiming(int flags) throws Exception {
        var rng = new SplittableRandom(725621);
        int[] sizes = {4, 5, 7, 8, 11, 12, 13, 15, 16, 31, 32, 33, 63, 64, 65, 125, 126, 127, 128, 129,
                130, 131, 255, 256, 257, 511, 512, 513, 1023, 1024, 2048, 2049};
        setMode(flags == 0 ? ExecutionMode.FORCE_JAVA : ExecutionMode.FORCE_NATIVE);
        SpatialScratch points = new SpatialScratch();
        points.ensureCapacity(2049);
        for (int n : sizes) {
            for (int r = 0; r < 2048; r++) {
                int a = rng.nextInt(n - 1);
                int b = rng.nextInt(a + 1, n);
                double z = rng.nextDouble(1, 14);
                double x = Math.scalb(z, -rng.nextInt(5, 33));
                double distance = Math.sqrt(z * z + x * x);
                double cosine = z / distance;
                // Place the first target right around the rejection bound or the exact scoring boundary.
                double limit = (r & 4) == 0 ? 80 * Math.sqrt(1 - cosine) : Math.toDegrees(Math.acos(cosine));
                double first = distance + 4 * limit;
                first = switch (r & 3) {
                    case 1 -> Math.nextUp(first);
                    case 2 -> Math.nextDown(first);
                    default -> first;
                };
                for (int i = 0; i < n; i++) {
                    double px = 0, py = 0, pz = -10;
                    if (i == a) pz = first;
                    else if (i == b) {
                        px = x;
                        pz = z;
                    } else if ((r & 8) != 0) {
                        px = rng.nextDouble(-32, 32);
                        py = rng.nextDouble(-4, 4);
                        pz = rng.nextDouble(-12, 34);
                    }
                    if (r % 23 == 0 && i == 0) px = Double.NaN;
                    if (r % 31 == 0 && i == n - 1) pz = Double.POSITIVE_INFINITY;
                    if (r % 29 == 0 && i == 1) pz = Math.nextUp(.0001);
                    points.setPoint(i, points.px[i] = px, points.py[i] = py, points.pz[i] = pz);
                }
                double off = r % 9 == 0 ? .3 : 0;
                double min = Math.cos(Math.toRadians(22)), flight = Math.cos(Math.toRadians(75));
                int heap = aimConeBest(n, points.px, points.py, points.pz,
                        0, 0, 0, 0, 0, 1, min, off, 0, 0, 0, 0, 1, flight, 32);
                int direct = aimConeBest(n, points, 0, 0, 0, 0, 0, 1, min, off, 0, 0, 0, 0, 1, flight, 32);
                if (heap != direct) throw new AssertionError("direct vs heap " + n + "/" + r);
                OUT.writeInt(direct);
            }
        }
        var metrics = AIM_CONE_BEST.metrics();
        int calls = 2 * sizes.length * 2048;
        if (metrics.totalCalls() != calls || metrics.nativeCalls() != (flags == 0 ? 0 : calls)) {
            throw new AssertionError("wrong execution path");
        }
    }

    private static final double[] EXTREMES = {
            0.0, -0.0, Double.MIN_VALUE, -Double.MIN_VALUE, Double.MIN_NORMAL, Double.MAX_VALUE,
            -Double.MAX_VALUE, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY,
            1e-4, Math.nextDown(1e-4), Math.nextUp(1e-4), 32, Math.nextDown(32d), Math.nextUp(32d),
            .5, Math.nextDown(1d), Math.nextUp(1d), -1d, 1d, -32d, -2, 2, 1e155
    };

    private static double unusual(SplittableRandom r) {
        return EXTREMES[r.nextInt(EXTREMES.length)];
    }

    private static double signed(SplittableRandom r) {
        return r.nextDouble(-1, 1);
    }

    // Include inputs outside ordinary gameplay: the ABI accepts raw vectors and unrestricted thresholds.
    private static void wideCones(int flags) throws Exception {
        setMode(flags == 0 ? ExecutionMode.FORCE_JAVA : ExecutionMode.FORCE_NATIVE);
        var r = new SplittableRandom(0x757072747037L);
        var p = new SpatialScratch();
        p.ensureCapacity(2049);
        int events = 262144;
        for (int k = 0; k < events; k++) {
            int n = k % 41 == 0 ? 2049 : 1 + r.nextInt(144);
            double ex = 10 * signed(r), ey = 12 * signed(r), ez = 9 * signed(r);
            double ax = ex + 3 * signed(r), ay = ey + 3 * signed(r), az = ez + 3 * signed(r);
            double lx = signed(r), ly = signed(r), lz = signed(r);
            double len = Math.sqrt(lx * lx + ly * ly + lz * lz);
            if ((k & 7) != 0) {
                lx /= len;
                ly /= len;
                lz /= len;
            }
            double fx = lx + .3 * signed(r), fy = ly + .3 * signed(r), fz = lz + .3 * signed(r);
            double ca = k % 5 == 0 ? unusual(r) : signed(r);
            double cf = k % 7 == 0 ? unusual(r) : signed(r);
            double range = k % 9 == 0 ? unusual(r) : 32;
            if (k % 29 == 0) lx = unusual(r);
            if (k % 31 == 0) az = unusual(r);
            if (k % 33 == 0) fz = unusual(r);
            double edge = unusual(r);
            for (int i = 0; i < n; i++) {
                double x = ex + 18 * signed(r), y = ey + 4 * signed(r), z = ez + 24 * signed(r);
                switch (r.nextInt(7)) {
                    case 0 -> { x = ex + lx * edge; y = ey + ly * edge; z = ez + lz * edge; }
                    case 1 -> {
                        if (i > 0) {
                            x = p.px[i - 1];
                            y = p.py[i - 1];
                            z = Math.nextUp(p.pz[i - 1]);
                        }
                    }
                    case 2 -> { x = unusual(r); y = unusual(r); z = unusual(r); }
                    case 3 -> {
                        double d = 1.4 + signed(r);
                        x = ax + fx * d;
                        y = ay + fy * d;
                        z = az + fz * d;
                    }
                    case 4 -> {
                        double d = r.nextDouble(.001, 32);
                        x = ex + lx * d;
                        y = ey + ly * d;
                        z = ez + lz * d;
                    }
                }
                p.setPoint(i, p.px[i] = x, p.py[i] = y, p.pz[i] = z);
            }
            int direct = aimConeBest(n, p, ex, ey, ez, lx, ly, lz, ca, ax, ay, az, fx, fy, fz, cf, range);
            int heap = aimConeBest(n, p.px, p.py, p.pz, ex, ey, ez, lx, ly, lz, ca, ax, ay, az, fx, fy, fz, cf, range);
            if (direct != heap || direct >= n || direct < -1) throw new AssertionError(k + "/" + direct + "/" + heap);
            OUT.writeInt(direct);
        }
        var metrics = AIM_CONE_BEST.metrics();
        if (metrics.totalCalls() != 2L * events || metrics.nativeCalls() != (flags == 0 ? 0 : 2L * events)) {
            throw new AssertionError("wrong wide-cone execution path");
        }
    }

    public static void main(String[] args) throws Exception {
        int flags = Integer.parseInt(args[0]);
        if (NativeOpsBridge.getCapabilityFlags() != flags) throw new AssertionError("backend");
        if (args[1].equals("aim")) aiming(flags);
        else if (args[1].equals("pools")) ledger(flags);
        else if (args[1].equals("wide")) wideCones(flags);
        else throw new IllegalArgumentException(args[1]);
        OUT.flush();
    }
}
