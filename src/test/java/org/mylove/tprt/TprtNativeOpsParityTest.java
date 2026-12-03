package org.mylove.tprt;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mylove.tprt.perf.ops.NativeOpsBridge;
import org.mylove.tprt.perf.ops.TprtNativeOps;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

public class TprtNativeOpsParityTest {

    @BeforeAll
    static void initNativeOps() {
        TprtNativeOps.resetAllMetrics();
    }

    @Test
    @DisplayName("Native C+AVX2/Rust operators match pure Java fallbacks exactly across scalar, SIMD, and tail sizes")
    void testNativeVsJavaParity() {
        assertTrue(NativeOpsBridge.isAvailable(), "Expected tprt_pool native ops ABI v1 to load");
        System.out.println("[TPRT Ops Test] Capability = " + NativeOpsBridge.describeCapabilities());

        Random rng = new Random(123456L);
        int[] sizes = {0, 1, 3, 4, 7, 8, 15, 16, 33, 128, 257};
        double cosCone = Math.cos(Math.atan2(8.0, 24.0));
        double cosAim = Math.cos(Math.toRadians(35.0));
        double cosFlight = Math.cos(Math.toRadians(50.0));

        for (int n : sizes) {
            double[] px = new double[n];
            double[] py = new double[n];
            double[] pz = new double[n];
            double[] ey = new double[n];
            float[] inF = new float[n];
            float[] javaOutF = new float[n];
            float[] nativeOutF = new float[n];
            int[] javaIdx = new int[Math.max(1, n)];
            int[] nativeIdx = new int[Math.max(1, n)];

            for (int i = 0; i < n; i++) {
                px[i] = (rng.nextDouble() - 0.5) * 30.0;
                py[i] = (rng.nextDouble() - 0.5) * 16.0;
                pz[i] = (rng.nextDouble() - 0.2) * 30.0;
                ey[i] = py[i] + 1.62;
                inF[i] = (float) ((rng.nextDouble() - 0.1) * 200.0);
            }

            TprtNativeOps.setMode(TprtNativeOps.ExecutionMode.FORCE_JAVA);
            int jCount = TprtNativeOps.coneFilterIndices(n, px, py, pz, 0, 1.5, 0, 0, 0, 1, 0.5, 24.0, cosCone, javaIdx);
            int jBestCone = TprtNativeOps.coneBestPrioritized(n, px, py, pz, ey, 0, 1.5, 0, 0, 0, 1, 0.5, 24.0, cosCone, 0.7, 0.3);
            int jBestAim = TprtNativeOps.aimConeBest(n, px, ey, pz, 0, 1.62, 0, 0, 0, 1, cosAim, 0, 1.4, 0.5, 0, 0, 1, cosFlight, 32.0);
            TprtNativeOps.batchSoftcapScale(n, inF, 0.25f, 1.0f, 35.0f, javaOutF);

            TprtNativeOps.setMode(TprtNativeOps.ExecutionMode.FORCE_NATIVE);
            int nCount = TprtNativeOps.coneFilterIndices(n, px, py, pz, 0, 1.5, 0, 0, 0, 1, 0.5, 24.0, cosCone, nativeIdx);
            int nBestCone = TprtNativeOps.coneBestPrioritized(n, px, py, pz, ey, 0, 1.5, 0, 0, 0, 1, 0.5, 24.0, cosCone, 0.7, 0.3);
            int nBestAim = TprtNativeOps.aimConeBest(n, px, ey, pz, 0, 1.62, 0, 0, 0, 1, cosAim, 0, 1.4, 0.5, 0, 0, 1, cosFlight, 32.0);
            TprtNativeOps.batchSoftcapScale(n, inF, 0.25f, 1.0f, 35.0f, nativeOutF);

            assertEquals(jCount, nCount, "coneFilterIndices count mismatch at n=" + n);
            for (int i = 0; i < jCount; i++) {
                assertEquals(javaIdx[i], nativeIdx[i], "coneFilterIndices element mismatch at n=" + n + ", i=" + i);
            }
            assertEquals(jBestCone, nBestCone, "coneBestPrioritized mismatch at n=" + n);
            assertEquals(jBestAim, nBestAim, "aimConeBest mismatch at n=" + n);
            for (int i = 0; i < n; i++) {
                assertEquals(javaOutF[i], nativeOutF[i], 1e-4f, "batchSoftcapScale mismatch at n=" + n + ", i=" + i);
            }
        }
        TprtNativeOps.setMode(TprtNativeOps.ExecutionMode.AUTO);
    }

    @Test
    @DisplayName("Adaptive dispatcher respects threshold, extensible registry, and telemetry metrics")
    void testAdaptiveThresholdAndRegistry() {
        TprtNativeOps.resetAllMetrics();
        TprtNativeOps.setMode(TprtNativeOps.ExecutionMode.AUTO);

        int small = 4;
        int large = 64;
        double[] px = new double[large];
        double[] py = new double[large];
        double[] pz = new double[large];
        int[] out = new int[large];
        for (int i = 0; i < large; i++) {
            pz[i] = 5.0 + i * 0.1;
        }
        double cosCone = Math.cos(Math.atan2(6.0, 24.0));

        // Below threshold -> Java
        TprtNativeOps.coneFilterIndices(small, px, py, pz, 0, 0, 0, 0, 0, 1, 0.5, 24.0, cosCone, out);
        assertEquals(1L, TprtNativeOps.CONE_FILTER.metrics().javaCalls());
        assertEquals(0L, TprtNativeOps.CONE_FILTER.metrics().nativeCalls());

        // Above threshold -> Native
        TprtNativeOps.coneFilterIndices(large, px, py, pz, 0, 0, 0, 0, 0, 1, 0.5, 24.0, cosCone, out);
        assertEquals(1L, TprtNativeOps.CONE_FILTER.metrics().javaCalls());
        assertEquals(1L, TprtNativeOps.CONE_FILTER.metrics().nativeCalls());

        var custom = TprtNativeOps.register("test:custom_kernel", "Custom addon test kernel", 8);
        assertSame(custom, TprtNativeOps.get("test:custom_kernel"));
        assertTrue(custom.shouldUseNative(8));
        assertFalse(custom.shouldUseNative(4));
    }

    @Test
    @DisplayName("Benchmark Java vs Native C/AVX2 throughput at batch=512")
    void testThroughputBenchmark() {
        final int n = 512;
        final int iters = 2000;
        Random rng = new Random(99L);
        double[] px = new double[n];
        double[] py = new double[n];
        double[] pz = new double[n];
        int[] out = new int[n];
        for (int i = 0; i < n; i++) {
            px[i] = (rng.nextDouble() - 0.5) * 32.0;
            py[i] = (rng.nextDouble() - 0.5) * 12.0;
            pz[i] = rng.nextDouble() * 32.0;
        }
        double cosCone = Math.cos(Math.atan2(6.0, 24.0));

        TprtNativeOps.setMode(TprtNativeOps.ExecutionMode.FORCE_JAVA);
        for (int i = 0; i < 200; i++) {
            TprtNativeOps.coneFilterIndices(n, px, py, pz, 0, 0, 0, 0, 0, 1, 0.5, 24.0, cosCone, out);
        }
        long j0 = System.nanoTime();
        for (int i = 0; i < iters; i++) {
            TprtNativeOps.coneFilterIndices(n, px, py, pz, 0, 0, 0, 0, 0, 1, 0.5, 24.0, cosCone, out);
        }
        long jNs = (System.nanoTime() - j0) / iters;

        TprtNativeOps.setMode(TprtNativeOps.ExecutionMode.FORCE_NATIVE);
        for (int i = 0; i < 200; i++) {
            TprtNativeOps.coneFilterIndices(n, px, py, pz, 0, 0, 0, 0, 0, 1, 0.5, 24.0, cosCone, out);
        }
        long n0 = System.nanoTime();
        for (int i = 0; i < iters; i++) {
            TprtNativeOps.coneFilterIndices(n, px, py, pz, 0, 0, 0, 0, 0, 1, 0.5, 24.0, cosCone, out);
        }
        long nNs = (System.nanoTime() - n0) / iters;

        System.out.println("[TPRT Benchmark batch=" + n + "] Java=" + jNs + " ns/op, Native("
                + NativeOpsBridge.describeCapabilities() + ")=" + nNs + " ns/op");
        TprtNativeOps.setMode(TprtNativeOps.ExecutionMode.AUTO);
    }
}
