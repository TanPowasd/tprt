package org.mylove.tprt.perf.ops;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.SplittableRandom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mylove.tprt.perf.ops.TprtNativeOps.*;

/** Compare original Java scoring, heap JNI, and direct JNI, preserving the first index on ties. */
class NativePriorityContractTest {
    private static void compare(SpatialScratch b, int n, double min, double max, double cos,
                                double angle, double distance, int expected) {
        for (int i = 0; i < n; i++) b.setPointWithEye(i, b.px[i], b.py[i], b.pz[i], b.ey[i]);
        int reference = coneBestPrioritizedJava(n, b.px, b.py, b.pz, b.ey,
                0, 0, 0, 0, 0, 1, min, max, cos, angle, distance);
        if (expected >= -1) assertEquals(expected, reference);
        assertEquals(reference, coneBestPrioritized(n, b, 0, 0, 0, 0, 0, 1, min, max, cos, angle, distance));
        assertEquals(reference, coneBestPrioritized(n, b.px, b.py, b.pz, b.ey,
                0, 0, 0, 0, 0, 1, min, max, cos, angle, distance));
    }

    @Test void everyLaneAndRemainderCanWinOrTie() {
        var original = getMode();
        try {
            setMode(ExecutionMode.FORCE_NATIVE);
            var b = new SpatialScratch();
            b.ensureCapacity(520);
            for (int n : new int[]{1, 3, 4, 5, 8, 12, 15, 16, 17, 18, 19, 31, 32, 33, 63, 64, 65, 257, 515}) {
                Arrays.fill(b.px, 3);
                Arrays.fill(b.pz, Math.nextDown(4.0));
                for (int i = 0; i < n; i++) {
                    b.pz[i] = 4;
                    compare(b, n, 5, 5, .8, .75, .25, i);
                    b.pz[n - 1] = 4;
                    compare(b, n, 5, 5, .8, .75, .25, i);
                    b.pz[n - 1] = b.pz[i] = Math.nextDown(4.0);
                }
            }
        } finally {
            setMode(original);
        }
    }

    @Test void mixedFiniteInputsTinyEyeAndStrictScoreComparisons() {
        var original = getMode();
        try {
            setMode(ExecutionMode.FORCE_NATIVE);
            var r = new SplittableRandom(0x5052494f);
            var b = new SpatialScratch();
            b.ensureCapacity(520);
            for (int j = 0; j < 3072; j++) {
                int n = 1 + r.nextInt(519);
                for (int i = 0; i < n; i++) {
                    b.px[i] = r.nextDouble(-16, 16);
                    b.py[i] = r.nextDouble(-6, 6);
                    b.pz[i] = r.nextDouble(-8, 48);
                    b.ey[i] = b.py[i] + r.nextDouble(.1, 3);
                }
                int slot = j % n;
                b.px[slot] = b.pz[slot] = 0;
                b.py[slot] = 1;
                b.ey[slot] = (j & 1) == 0 ? 1e-6 : Math.nextUp(1e-6);
                compare(b, n, .5, 48, j % 5 == 0 ? 0 : .8, j % 3 == 0 ? -1 : .75, .25, -2);
            }
        } finally {
            setMode(original);
        }
    }

    @Test void homingKeepsExactScoreAndFirstWinnerAcrossBatchSizes() {
        var original = getMode();
        try {
            setMode(ExecutionMode.FORCE_NATIVE);
            var r = new SplittableRandom(0x50415254L);
            var b = new SpatialScratch();
            b.ensureCapacity(2048);
            double aim = Math.cos(Math.toRadians(22));
            double flight = Math.cos(Math.toRadians(75));
            for (int n : new int[]{11, 12, 13, 63, 64, 65, 124, 125, 126, 127, 128, 129, 130, 131, 256, 513, 2048}) {
                for (int round = 0; round < 96; round++) {
                    int first = r.nextInt(n - 1);
                    for (int i = 0; i < n; i++) {
                        boolean tied = round % 4 == 0 && (i == first || i == n - 1);
                        b.pz[i] = tied ? 1.125 : r.nextDouble(1.5, 36);
                        b.px[i] = tied ? 0 : r.nextDouble(-.35, .35) * b.pz[i];
                        b.py[i] = tied ? 0 : r.nextDouble(-.12, .12) * b.pz[i];
                        b.setPoint(i, b.px[i], b.py[i], b.pz[i]);
                    }
                    int reference = aimConeBestJava(n, b.px, b.py, b.pz, 0, 0, 0, 0, 0, 1, aim,
                            0, 0, 1, 0, 0, 1, flight, 32);
                    if (round % 4 == 0) assertEquals(first, reference);
                    assertEquals(reference, aimConeBest(n, b.px, b.py, b.pz, 0, 0, 0, 0, 0, 1, aim,
                            0, 0, 1, 0, 0, 1, flight, 32));
                    assertEquals(reference, aimConeBest(n, b, 0, 0, 0, 0, 0, 1, aim,
                            0, 0, 1, 0, 0, 1, flight, 32));
                }
            }
        } finally {
            setMode(original);
        }
    }
}
