package org.mylove.tprt.perf.ops;

import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mylove.tprt.perf.ops.TprtNativeOps.*;

/** Winners immediately inside and outside the P7 pruning boundaries. Use the unpruned Java score as oracle. */
class NativeTrackingBoundContractTest {
    private static final int[] SIZES = {3, 4, 5, 7, 8, 11, 12, 13, 15, 16, 19, 31, 32, 63, 64,
            65, 125, 126, 127, 128, 129, 130, 131, 255, 256, 257, 511, 512, 513, 2048, 2049};

    private static void check(SpatialScratch p, int n, double aim, int expected) {
        for (int i = 0; i < n; i++) p.setPoint(i, p.px[i], p.py[i], p.pz[i]);
        assertEquals(expected, aimConeBestJava(n, p.px, p.py, p.pz, 0, 0, 0, 0, 0, 1, aim,
                0, 0, 0, 0, 0, 1, -1, 32));
        assertEquals(expected, aimConeBest(n, p.px, p.py, p.pz, 0, 0, 0, 0, 0, 1, aim,
                0, 0, 0, 0, 0, 1, -1, 32));
        assertEquals(expected, aimConeBest(n, p, 0, 0, 0, 0, 0, 1, aim,
                0, 0, 0, 0, 0, 1, -1, 32));
    }

    private static SpatialScratch points() {
        var p = new SpatialScratch();
        p.ensureCapacity(2049);
        Arrays.fill(p.pz, 48); // out of range
        return p;
    }

    @Test void anOffAxisChallengerMayStillBeatAnEarlyAlignedTarget() {
        var mode = getMode();
        try {
            setMode(ExecutionMode.FORCE_NATIVE);
            var p = points();
            for (int n : SIZES) {
                for (int i = 1; i <= 32; i++) {
                    double x = i / 128.0, z = 4;
                    double length = Math.sqrt(x * x + z * z);
                    double tiedRange = length + 4 * Math.toDegrees(Math.acos(z / length));
                    p.px[n - 1] = x;
                    p.pz[n - 1] = z;
                    for (double shift : new double[]{-.0001, .0001}) {
                        p.pz[0] = tiedRange + shift;
                        check(p, n, .9, shift > 0 ? n - 1 : 0);
                    }
                    p.px[n - 1] = 0;
                    p.pz[n - 1] = 48;
                }
            }
        } finally {
            setMode(mode);
        }
    }

    @Test void equalRangeKeepsFirstAndOneUlpCloserCanWinAcrossLanes() {
        var mode = getMode();
        try {
            setMode(ExecutionMode.FORCE_NATIVE);
            var p = points();
            for (int n : SIZES) {
                for (int i = 0; i < Math.min(n - 1, 8); i++) {
                    p.pz[i] = p.pz[n - 1] = 8;
                    check(p, n, 1, i);
                    p.pz[n - 1] = Math.nextDown(8.0);
                    check(p, n, 1, n - 1);
                    p.pz[i] = p.pz[n - 1] = 48;
                }
            }
        } finally {
            setMode(mode);
        }
    }

    @Test void equalNonzeroAnglesKeepTheFirstAcrossVectorGroups() {
        var mode = getMode();
        try {
            setMode(ExecutionMode.FORCE_NATIVE);
            var p = points();
            for (int first = 0; first < 11; first++) {
                for (int second = first + 1; second < 12; second++) {
                    p.px[first] = p.px[second] = 1;
                    p.pz[first] = p.pz[second] = 4;
                    check(p, 12, .9, first);
                    p.px[first] = p.px[second] = 0;
                    p.pz[first] = p.pz[second] = 48;
                }
            }
        } finally {
            setMode(mode);
        }
    }

    @Test void saturatedRearTargetsStillCompeteOnDistanceAcrossGroups() {
        var mode = getMode();
        try {
            setMode(ExecutionMode.FORCE_NATIVE);
            var p = points();
            p.px[0] = 2;
            p.px[4] = 1;
            p.pz[0] = p.pz[4] = 0;
            for (int i = 0; i < 8; i++) p.setPoint(i, p.px[i], p.py[i], p.pz[i]);
            for (double x : new double[]{-32, Double.NEGATIVE_INFINITY}) {
                assertEquals(4, aimConeBestJava(8, p.px, p.py, p.pz, 0, 0, 0, x, 0, 0, x,
                        0, 0, 0, 1, 0, 0, .9, 32));
                assertEquals(4, aimConeBest(8, p, 0, 0, 0, x, 0, 0, x, 0, 0, 0, 1, 0, 0, .9, 32));
                assertEquals(4, aimConeBest(8, p.px, p.py, p.pz, 0, 0, 0, x, 0, 0, x, 0, 0, 0, 1, 0, 0, .9, 32));
            }
        } finally {
            setMode(mode);
        }
    }

    @Test void aWideOrBackwardConeRetainsItsOriginalSignAndRangeChecks() {
        var mode = getMode();
        try {
            setMode(ExecutionMode.FORCE_NATIVE);
            var p = points();
            p.pz[0] = -1;
            p.pz[32] = -2;
            p.px[32] = 3;
            check(p, 33, -1, 32);
            check(p, 33, 0, -1);
            p.pz[32] = 0;
            check(p, 33, 0, 32);
            p.pz[32] = .00001;
            p.px[32] = 0;
            check(p, 33, .9, -1);
            p.pz[32] = 32;
            check(p, 33, .9, 32);
            p.pz[32] = Math.nextUp(32.0);
            check(p, 33, .9, -1);
        } finally {
            setMode(mode);
        }
    }
}
