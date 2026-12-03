package org.mylove.tprt.perf.ops;

import java.util.Collection;
import java.util.Collections;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;

/**
 * Extensible multi-language compute operator registry & adaptive dispatcher for TPRT.
 * <p>
 * Combines pure zero-allocation Java fallbacks (best for small batch counts where JNI boundary crossing
 * is larger than loop work) with statically linked Rust + C AVX2/FMA native kernels inside {@code tprt_pool}
 * (best for medium/large batches). Future modifiers or addon modules can register additional operators via
 * {@link #register(String, String, int)}.
 */
public final class TprtNativeOps {

    public enum ExecutionMode {
        AUTO,
        FORCE_NATIVE,
        FORCE_JAVA;

        public static ExecutionMode parse(String value) {
            if (value == null) return AUTO;
            return switch (value.trim().toLowerCase()) {
                case "native", "force_native" -> FORCE_NATIVE;
                case "java", "force_java" -> FORCE_JAVA;
                default -> AUTO;
            };
        }
    }

    public static final class OpMetrics {
        private final LongAdder totalCalls = new LongAdder();
        private final LongAdder nativeCalls = new LongAdder();
        private final LongAdder javaCalls = new LongAdder();
        private final LongAdder nativeNanos = new LongAdder();
        private final LongAdder javaNanos = new LongAdder();
        private final AtomicLong lastBatchSize = new AtomicLong(0);

        public void recordNative(int batchSize, long elapsedNanos) {
            totalCalls.increment();
            nativeCalls.increment();
            nativeNanos.add(elapsedNanos);
            lastBatchSize.set(batchSize);
        }

        public void recordJava(int batchSize, long elapsedNanos) {
            totalCalls.increment();
            javaCalls.increment();
            javaNanos.add(elapsedNanos);
            lastBatchSize.set(batchSize);
        }

        public void reset() {
            totalCalls.reset();
            nativeCalls.reset();
            javaCalls.reset();
            nativeNanos.reset();
            javaNanos.reset();
            lastBatchSize.set(0);
        }

        public long totalCalls() { return totalCalls.sum(); }
        public long nativeCalls() { return nativeCalls.sum(); }
        public long javaCalls() { return javaCalls.sum(); }
        public long nativeNanos() { return nativeNanos.sum(); }
        public long javaNanos() { return javaNanos.sum(); }
        public long lastBatchSize() { return lastBatchSize.get(); }
    }

    public static final class OperatorHandle {
        private final String id;
        private final String description;
        private volatile int nativeThreshold;
        private final OpMetrics metrics = new OpMetrics();

        OperatorHandle(String id, String description, int nativeThreshold) {
            this.id = id;
            this.description = description;
            this.nativeThreshold = Math.max(1, nativeThreshold);
        }

        public String id() { return id; }
        public String description() { return description; }
        public int nativeThreshold() { return nativeThreshold; }
        public void setNativeThreshold(int threshold) { this.nativeThreshold = Math.max(1, threshold); }
        public OpMetrics metrics() { return metrics; }

        public boolean shouldUseNative(int batchSize) {
            ExecutionMode m = mode;
            if (m == ExecutionMode.FORCE_JAVA || batchSize <= 0) {
                return false;
            }
            if (!NativeOpsBridge.isAvailable()) {
                return false;
            }
            if (m == ExecutionMode.FORCE_NATIVE) {
                return true;
            }
            return batchSize >= nativeThreshold;
        }
    }

    /**
     * Reusable per-thread primitive coordinate buffer so spatial filters & target selectors
     * never allocate {@code Vec3} objects or temporary arrays per cast/tick.
     */
    public static final class SpatialScratch {
        public double[] px = new double[64];
        public double[] py = new double[64];
        public double[] pz = new double[64];
        public double[] ey = new double[64];
        public int[] indices = new int[64];

        public void ensureCapacity(int count) {
            if (px.length < count) {
                int newCap = Math.max(count, px.length * 2);
                px = new double[newCap];
                py = new double[newCap];
                pz = new double[newCap];
                ey = new double[newCap];
                indices = new int[newCap];
            }
        }
    }

    private static final double RAD_TO_DEG = 180.0D / Math.PI;
    private static final Map<String, OperatorHandle> REGISTRY = new ConcurrentHashMap<>();
    private static final ThreadLocal<SpatialScratch> THREAD_SCRATCH = ThreadLocal.withInitial(SpatialScratch::new);
    private static volatile ExecutionMode mode = ExecutionMode.AUTO;

    public static final OperatorHandle CONE_FILTER = register(
            "tprt:cone_filter",
            "3D cone distance & dot-product batch entity filter",
            16
    );
    public static final OperatorHandle CONE_BEST_PRIORITIZED = register(
            "tprt:cone_best_prioritized",
            "3D cone filter + weighted gaze-angle/distance priority scorer",
            16
    );
    public static final OperatorHandle AIM_CONE_BEST = register(
            "tprt:aim_cone_best",
            "Dual-cone homing projectile target scorer (player aim + arrow flight)",
            12
    );
    public static final OperatorHandle BATCH_SOFTCAP_SCALE = register(
            "tprt:batch_softcap_scale",
            "Vectorized rate/floor/cap batch numeric curve operator",
            32
    );

    private TprtNativeOps() {
    }

    public static OperatorHandle register(String id, String description, int defaultNativeThreshold) {
        return REGISTRY.computeIfAbsent(id, k -> new OperatorHandle(k, description, defaultNativeThreshold));
    }

    public static OperatorHandle get(String id) {
        return REGISTRY.get(id);
    }

    public static Collection<OperatorHandle> listOperators() {
        return Collections.unmodifiableCollection(REGISTRY.values());
    }

    public static ExecutionMode getMode() {
        return mode;
    }

    public static void setMode(ExecutionMode newMode) {
        mode = newMode == null ? ExecutionMode.AUTO : newMode;
    }

    public static SpatialScratch scratch(int requiredCapacity) {
        SpatialScratch s = THREAD_SCRATCH.get();
        s.ensureCapacity(requiredCapacity);
        return s;
    }

    public static void resetAllMetrics() {
        for (OperatorHandle op : REGISTRY.values()) {
            op.metrics().reset();
        }
    }

    // ==================== Operator 1: Cone Entity Filter ====================

    public static int coneFilterIndices(
            int count,
            double[] px, double[] py, double[] pz,
            double tipX, double tipY, double tipZ,
            double dirX, double dirY, double dirZ,
            double minDist, double maxDist, double cosLimit,
            int[] outIndices
    ) {
        if (count <= 0) return 0;
        long t0 = System.nanoTime();
        if (CONE_FILTER.shouldUseNative(count)) {
            int matched = NativeOpsBridge.nativeConeFilterIndices(
                    count, px, py, pz, tipX, tipY, tipZ, dirX, dirY, dirZ,
                    minDist, maxDist, cosLimit, outIndices
            );
            CONE_FILTER.metrics().recordNative(count, System.nanoTime() - t0);
            return matched;
        }
        int matched = coneFilterIndicesJava(
                count, px, py, pz, tipX, tipY, tipZ, dirX, dirY, dirZ,
                minDist, maxDist, cosLimit, outIndices
        );
        CONE_FILTER.metrics().recordJava(count, System.nanoTime() - t0);
        return matched;
    }

    /** Direct native kernel entry for diagnostics/micro-benchmarking without altering global mode or metrics. */
    public static int coneFilterIndicesNativeDirect(
            int count,
            double[] px, double[] py, double[] pz,
            double tipX, double tipY, double tipZ,
            double dirX, double dirY, double dirZ,
            double minDist, double maxDist, double cosLimit,
            int[] outIndices
    ) {
        return NativeOpsBridge.nativeConeFilterIndices(
                count, px, py, pz, tipX, tipY, tipZ, dirX, dirY, dirZ,
                minDist, maxDist, cosLimit, outIndices
        );
    }

    public static int coneFilterIndicesJava(
            int count,
            double[] px, double[] py, double[] pz,
            double tipX, double tipY, double tipZ,
            double dirX, double dirY, double dirZ,
            double minDist, double maxDist, double cosLimit,
            int[] outIndices
    ) {
        double minSq = minDist * minDist;
        double maxSq = maxDist * maxDist;
        int matched = 0;
        for (int i = 0; i < count; i++) {
            double dx = px[i] - tipX;
            double dy = py[i] - tipY;
            double dz = pz[i] - tipZ;
            double lenSq = dx * dx + dy * dy + dz * dz;
            if (lenSq < minSq || lenSq > maxSq) {
                continue;
            }
            double len = Math.sqrt(lenSq);
            double dot = dx * dirX + dy * dirY + dz * dirZ;
            if (dot >= cosLimit * len) {
                outIndices[matched++] = i;
            }
        }
        return matched;
    }

    // ==================== Operator 2: Cone Best Prioritized ====================

    public static int coneBestPrioritized(
            int count,
            double[] px, double[] py, double[] pz, double[] eyeY,
            double tipX, double tipY, double tipZ,
            double dirX, double dirY, double dirZ,
            double minDist, double maxDist, double cosLimit,
            double angleWeight, double distWeight
    ) {
        if (count <= 0) return -1;
        long t0 = System.nanoTime();
        if (CONE_BEST_PRIORITIZED.shouldUseNative(count)) {
            int best = NativeOpsBridge.nativeConeBestPrioritized(
                    count, px, py, pz, eyeY, tipX, tipY, tipZ, dirX, dirY, dirZ,
                    minDist, maxDist, cosLimit, angleWeight, distWeight
            );
            CONE_BEST_PRIORITIZED.metrics().recordNative(count, System.nanoTime() - t0);
            return best;
        }
        int best = coneBestPrioritizedJava(
                count, px, py, pz, eyeY, tipX, tipY, tipZ, dirX, dirY, dirZ,
                minDist, maxDist, cosLimit, angleWeight, distWeight
        );
        CONE_BEST_PRIORITIZED.metrics().recordJava(count, System.nanoTime() - t0);
        return best;
    }

    public static int coneBestPrioritizedJava(
            int count,
            double[] px, double[] py, double[] pz, double[] eyeY,
            double tipX, double tipY, double tipZ,
            double dirX, double dirY, double dirZ,
            double minDist, double maxDist, double cosLimit,
            double angleWeight, double distWeight
    ) {
        double minSq = minDist * minDist;
        double maxSq = maxDist * maxDist;
        int bestIdx = -1;
        double bestScore = Double.POSITIVE_INFINITY;

        for (int i = 0; i < count; i++) {
            double dx = px[i] - tipX;
            double dy = py[i] - tipY;
            double dz = pz[i] - tipZ;
            double lenSq = dx * dx + dy * dy + dz * dz;
            if (lenSq < minSq || lenSq > maxSq) {
                continue;
            }
            double len = Math.sqrt(lenSq);
            double dotPos = dx * dirX + dy * dirY + dz * dirZ;
            if (dotPos < cosLimit * len) {
                continue;
            }

            double edy = eyeY[i] - tipY;
            double eyeSq = dx * dx + edy * edy + dz * dz;
            double eyeDotNorm = eyeSq > 1e-12
                    ? clampUnit((dx * dirX + edy * dirY + dz * dirZ) / Math.sqrt(eyeSq))
                    : 1.0D;

            double score = (1.0D - eyeDotNorm) * angleWeight + (len / maxDist) * distWeight;
            if (score < bestScore) {
                bestScore = score;
                bestIdx = i;
            }
        }
        return bestIdx;
    }

    // ==================== Operator 3: Dual-Cone Homing Aim Scorer ====================

    public static int aimConeBest(
            int count,
            double[] px, double[] midY, double[] pz,
            double eyeX, double eyeY, double eyeZ,
            double lookX, double lookY, double lookZ,
            double cosAimCone,
            double arrowX, double arrowY, double arrowZ,
            double flightX, double flightY, double flightZ,
            double cosFlightCone,
            double maxTrackRange
    ) {
        if (count <= 0) return -1;
        long t0 = System.nanoTime();
        if (AIM_CONE_BEST.shouldUseNative(count)) {
            int best = NativeOpsBridge.nativeAimConeBest(
                    count, px, midY, pz,
                    eyeX, eyeY, eyeZ, lookX, lookY, lookZ, cosAimCone,
                    arrowX, arrowY, arrowZ, flightX, flightY, flightZ, cosFlightCone,
                    maxTrackRange
            );
            AIM_CONE_BEST.metrics().recordNative(count, System.nanoTime() - t0);
            return best;
        }
        int best = aimConeBestJava(
                count, px, midY, pz,
                eyeX, eyeY, eyeZ, lookX, lookY, lookZ, cosAimCone,
                arrowX, arrowY, arrowZ, flightX, flightY, flightZ, cosFlightCone,
                maxTrackRange
        );
        AIM_CONE_BEST.metrics().recordJava(count, System.nanoTime() - t0);
        return best;
    }

    public static int aimConeBestJava(
            int count,
            double[] px, double[] midY, double[] pz,
            double eyeX, double eyeY, double eyeZ,
            double lookX, double lookY, double lookZ,
            double cosAimCone,
            double arrowX, double arrowY, double arrowZ,
            double flightX, double flightY, double flightZ,
            double cosFlightCone,
            double maxTrackRange
    ) {
        double maxRangeSq = maxTrackRange * maxTrackRange;
        int bestIdx = -1;
        double bestScore = Double.POSITIVE_INFINITY;

        for (int i = 0; i < count; i++) {
            double ex = px[i] - eyeX;
            double ey = midY[i] - eyeY;
            double ez = pz[i] - eyeZ;
            double eyeSq = ex * ex + ey * ey + ez * ez;
            if (eyeSq < 1e-8D) {
                continue;
            }
            double eyeDot = clampUnit((ex * lookX + ey * lookY + ez * lookZ) / Math.sqrt(eyeSq));
            if (eyeDot < cosAimCone) {
                continue;
            }

            double ax = px[i] - arrowX;
            double ay = midY[i] - arrowY;
            double az = pz[i] - arrowZ;
            double arrSq = ax * ax + ay * ay + az * az;
            if (arrSq < 1e-8D || arrSq > maxRangeSq) {
                continue;
            }
            double arrLen = Math.sqrt(arrSq);
            double arrDot = clampUnit((ax * flightX + ay * flightY + az * flightZ) / arrLen);
            if (arrDot < cosFlightCone) {
                continue;
            }

            double score = Math.acos(eyeDot) * RAD_TO_DEG + arrLen * 0.25D;
            if (score < bestScore) {
                bestScore = score;
                bestIdx = i;
            }
        }
        return bestIdx;
    }

    // ==================== Operator 4: Vectorized Softcap Scaling Curve ====================

    public static void batchSoftcapScale(
            int count,
            float[] inVals,
            float rate,
            float floorVal,
            float capVal,
            float[] outVals
    ) {
        if (count <= 0) return;
        long t0 = System.nanoTime();
        if (BATCH_SOFTCAP_SCALE.shouldUseNative(count)) {
            NativeOpsBridge.nativeBatchSoftcapScale(count, inVals, rate, floorVal, capVal, outVals);
            BATCH_SOFTCAP_SCALE.metrics().recordNative(count, System.nanoTime() - t0);
            return;
        }
        batchSoftcapScaleJava(count, inVals, rate, floorVal, capVal, outVals);
        BATCH_SOFTCAP_SCALE.metrics().recordJava(count, System.nanoTime() - t0);
    }

    public static void batchSoftcapScaleJava(
            int count,
            float[] inVals,
            float rate,
            float floorVal,
            float capVal,
            float[] outVals
    ) {
        float maxCap = capVal > 0.0f ? capVal : Float.MAX_VALUE;
        for (int i = 0; i < count; i++) {
            float v = inVals[i];
            if (!(v > 0.0f)) {
                outVals[i] = 0.0f;
                continue;
            }
            float scaled = Math.min(Math.max(v * rate, floorVal), v);
            if (scaled > maxCap) {
                scaled = maxCap;
            }
            outVals[i] = scaled;
        }
    }

    private static double clampUnit(double v) {
        return v > 1.0D ? 1.0D : (v < -1.0D ? -1.0D : v);
    }
}
