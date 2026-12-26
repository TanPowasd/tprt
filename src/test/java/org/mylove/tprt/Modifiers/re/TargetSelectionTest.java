package org.mylove.tprt.Modifiers.re;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedList;
import java.util.List;
import java.util.Random;
import java.util.function.ToDoubleBiFunction;

import static org.junit.jupiter.api.Assertions.*;

class TargetSelectionTest {
    private record Candidate(double squared, boolean pursuing) {}

    // 236946f: stable sort, then get(0). Keep these comparators independent of the new selector.
    private static void compare(List<Candidate> input) {
        var original = new ArrayList<>(input);
        var slash = new ArrayList<>(input);
        slash.sort(Comparator.<Candidate, Boolean>comparing(c -> !c.pursuing())
                .thenComparingDouble(Candidate::squared));
        var guard = new ArrayList<>(input);
        guard.sort(Comparator.comparingDouble(Candidate::squared));
        assertSame(slash.isEmpty() ? null : slash.get(0),
                TargetSelection.nearest(true, input, (p,c) -> c.squared(), (p,c) -> c.pursuing()), "slash");
        assertSame(guard.isEmpty() ? null : guard.get(0),
                TargetSelection.nearest(true, input, (p,c) -> c.squared(), null), "guard");
        for (int i = 0; i < original.size(); ++i) assertSame(original.get(i), input.get(i), "reordered input");
    }

    @Test void firstOfExactTiesWinsInEitherOrder() {
        var a = new Candidate(9, true);
        var b = new Candidate(9, true);
        var near = new Candidate(1, false);
        compare(List.of());
        compare(List.of(a));
        compare(List.of(near, a, b));
        compare(List.of(b, a, near));
        compare(List.of(new Candidate(9, false), b, a));
        compare(new LinkedList<>(List.of(a, b, near)));
        compare(List.of(near, new Candidate(25, true), new Candidate(16, true), new Candidate(.01, false)));
    }

    @Test void preservesComparingDoubleOrdering() {
        double[] values = {Double.NaN, Double.NEGATIVE_INFINITY, -0.0, +0.0, Math.nextUp(0d), 1,
                Math.nextUp(1d), 16, 25, Double.MAX_VALUE, Double.POSITIVE_INFINITY};
        for (double x : values) for (double y : values) for (int mask = 0; mask < 4; ++mask) {
            compare(List.of(new Candidate(x, (mask & 1) != 0), new Candidate(y, (mask & 2) != 0)));
        }
    }

    @Test void randomizedOrderedListsMatchTheOldSort() {
        var random = new Random(0x54505254L);
        for (int size : new int[]{0,1,2,3,8,31,32,64,256,1024}) {
            var candidates = new ArrayList<Candidate>();
            for (int round = 0; round < 128; round++) {
                candidates.clear();
                for (int i = 0; i < size; i++) {
                    double distance = round % 2 == 0 ? random.nextInt(12) : random.nextDouble() * 64;
                    candidates.add(new Candidate(distance, random.nextInt(4) == 0));
                }
                Collections.shuffle(candidates, random);
                compare(candidates);
            }
        }
    }

    @Test void singlePassAndNoUnneededSingletonQueries() {
        int[] reads = new int[2];
        ToDoubleBiFunction<int[], Candidate> distance = (counts, c) -> { counts[0]++; return c.squared(); };
        var c = new Candidate(1, false);
        assertSame(c, TargetSelection.nearest(reads, List.of(c), distance, (p,t) -> fail("singleton priority read")));
        assertEquals(0, reads[0]);
        var list = new ArrayList<Candidate>();
        for (int i = 0; i < 256; i++) list.add(new Candidate(256 - i, i % 4 == 0));
        assertSame(list.get(252), TargetSelection.nearest(reads, list, distance,
                (counts,t) -> { counts[1]++; return t.pursuing(); }));
        assertEquals(256, reads[1]);
        assertTrue(reads[0] <= list.size(), "distance computed more than once per candidate");
        reads[0] = 0;
        assertSame(list.get(255), TargetSelection.nearest(reads, list, distance, null));
        assertEquals(256, reads[0]);
    }
}
