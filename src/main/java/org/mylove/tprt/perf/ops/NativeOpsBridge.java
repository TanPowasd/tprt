package org.mylove.tprt.perf.ops;

import org.mylove.tprt.pool.NativeLibraryLoader;

import java.nio.ByteBuffer;

/**
 * Low-level JNI bridge for batch compute operators bundled inside the native `tprt_pool` library
 * (Rust orchestration + statically linked C/AVX2 SIMD kernels).
 */
public final class NativeOpsBridge {

    private static volatile int initState = 0; // 0 = unchecked, 1 = ready, -1 = unavailable
    private static volatile int capabilityFlags = 0;

    private NativeOpsBridge() {
    }

    // ===== JNI Declarations (matched in native/tprt_pool/src/ops.rs) =====

    static native int nativeGetOpsAbiVersion();

    static native int nativeGetCapabilityFlags();

    static native int nativeConeFilterIndices(
            int count,
            double[] px,
            double[] py,
            double[] pz,
            double tipX,
            double tipY,
            double tipZ,
            double dirX,
            double dirY,
            double dirZ,
            double minDist,
            double maxDist,
            double cosLimit,
            int[] outIndices
    );

    static native int nativeConeBestPrioritized(
            int count,
            double[] px,
            double[] py,
            double[] pz,
            double[] eyeY,
            double tipX,
            double tipY,
            double tipZ,
            double dirX,
            double dirY,
            double dirZ,
            double minDist,
            double maxDist,
            double cosLimit,
            double angleWeight,
            double distWeight
    );

    static native int nativeAimConeBest(
            int count,
            double[] px,
            double[] midY,
            double[] pz,
            double eyeX,
            double eyeY,
            double eyeZ,
            double lookX,
            double lookY,
            double lookZ,
            double cosAimCone,
            double arrowX,
            double arrowY,
            double arrowZ,
            double flightX,
            double flightY,
            double flightZ,
            double cosFlightCone,
            double maxTrackRange
    );

    static native void nativeBatchSoftcapScale(
            int count,
            float[] inVals,
            float rate,
            float floorVal,
            float capVal,
            float[] outVals
    );

    static native int nativeConeFilterDirect(
            ByteBuffer directBuf,
            int strideDoubles,
            int count,
            double tipX,
            double tipY,
            double tipZ,
            double dirX,
            double dirY,
            double dirZ,
            double minDist,
            double maxDist,
            double cosLimit
    );

    static native int nativeConeBestPrioritizedDirect(
            ByteBuffer directBuf,
            int strideDoubles,
            int count,
            double tipX,
            double tipY,
            double tipZ,
            double dirX,
            double dirY,
            double dirZ,
            double minDist,
            double maxDist,
            double cosLimit,
            double angleWeight,
            double distWeight
    );

    static native int nativeAimConeBestDirect(
            ByteBuffer directBuf,
            int strideDoubles,
            int count,
            double eyeX,
            double eyeY,
            double eyeZ,
            double lookX,
            double lookY,
            double lookZ,
            double cosAimCone,
            double arrowX,
            double arrowY,
            double arrowZ,
            double flightX,
            double flightY,
            double flightZ,
            double cosFlightCone,
            double maxTrackRange
    );

    public static boolean isAvailable() {
        int state = initState;
        if (state != 0) {
            return state > 0;
        }
        synchronized (NativeOpsBridge.class) {
            if (initState != 0) {
                return initState > 0;
            }
            if (!NativeLibraryLoader.ensureLoaded()) {
                initState = -1;
                return false;
            }
            try {
                int abi = nativeGetOpsAbiVersion();
                if (abi == 1) {
                    capabilityFlags = nativeGetCapabilityFlags();
                    initState = 1;
                    return true;
                }
            } catch (Throwable ignored) {
                // Prebuilt native binary might predate ops ABI v1 -> clean Java fallback.
            }
            initState = -1;
            return false;
        }
    }

    public static int getCapabilityFlags() {
        isAvailable();
        return capabilityFlags;
    }

    public static boolean isDirectOpsAvailable() {
        return isAvailable() && (capabilityFlags & 8) != 0;
    }

    public static String describeCapabilities() {
        if (!isAvailable()) {
            return "java-only (" + NativeLibraryLoader.getStatusReason() + ")";
        }
        int flags = capabilityFlags;
        boolean hasC = (flags & 1) != 0;
        boolean hasAvx2 = (flags & 2) != 0;
        boolean hasFma = (flags & 4) != 0;
        boolean hasZeroCopy = (flags & 8) != 0;
        String base;
        if (hasC) {
            if (hasAvx2 && hasFma) base = "rust+c-avx2-fma";
            else if (hasAvx2) base = "rust+c-avx2";
            else base = "rust+c-scalar";
        } else {
            base = "rust-scalar";
        }
        return hasZeroCopy ? base + "+zerocopy" : base;
    }
}
