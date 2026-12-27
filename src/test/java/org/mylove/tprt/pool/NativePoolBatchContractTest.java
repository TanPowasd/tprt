package org.mylove.tprt.pool;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** Run unchanged with the packaged backend, the Rust-only library and Java fallback. */
class NativePoolBatchContractTest {
    private final PoolBackend actual = PoolEngine.backend();

    @AfterEach void clean() {
        actual.clearAll();
    }

    private void exercise(long owner) {
        PoolBackend oracle = new JavaFallbackPoolBackend();
        for (int i = 0; i < 97; i++) {
            var key = new UUID(owner, i);
            var policy = PoolPolicy.builder().sanitizeEnabled(true)
                    .damageDrainRate(.125f).damageDrainFloor(.375f).damageDrainInterval(1 + i % 4)
                    .healDrainRate(.25f).healDrainFloor(.625f).healDrainInterval(1 + i % 5)
                    .allowNeutralize(i % 3 == 0).fullHpMode(PoolPolicy.FullHpMode.values()[i % 3]).build();
            for (var b : new PoolBackend[]{oracle, actual}) {
                b.setPolicy(key, i % 5 == 0, policy);
                b.addDamagePool(key, i % 5 == 0, (i % 7) * 4.125f);
                b.addHealPool(key, i % 5 == 0, (i % 11) * 3.875f);
            }
        }
        int tick = 1;
        // Resize both ways. Include absent keys, repeat the same entity within a batch, and reuse a tick.
        for (int n : new int[]{0, 1, 33, 96, 3, 513, 7, 97, 16385, 32, 65, 0, 1, 256, 98}) {
            long[] hi = new long[n], lo = new long[n];
            float[] hp = new float[n], max = new float[n];
            var players = new boolean[n];
            Arrays.fill(hi, owner);
            for (int i = 0; i < n; i++) {
                lo[i] = i < 200 ? (i * 31L + tick) % 103 : i;
                hp[i] = i % 2 == 0 ? 20 : 11.375f;
                max[i] = 20;
                players[i] = lo[i] % 5 == 0;
            }
            var expected = new float[4][n + 2];
            var got = new float[4][n + 2];
            for (int k = 0; k < 4; k++) {
                Arrays.fill(expected[k], -777f);
                Arrays.fill(got[k], -777f);
            }
            oracle.tickBatch(tick / 2, n, hi, lo, hp, max, players, expected[0], expected[1], expected[2], expected[3]);
            actual.tickBatch(tick / 2, n, hi, lo, hp, max, players, got[0], got[1], got[2], got[3]);
            for (int k = 0; k < 4; k++) assertArrayEquals(expected[k], got[k], "tick " + tick + " column " + k);
            for (int i = 0; i < 97; i++) {
                var key = new UUID(owner, i);
                assertEquals(oracle.getPools(key), actual.getPools(key), key::toString);
            }
            tick++;
        }
    }

    @Test void independentBatchesAcrossThreadsAndCapacities() throws Exception {
        var executor = Executors.newFixedThreadPool(3);
        try {
            var a = executor.submit(() -> exercise(0x505401));
            var b = executor.submit(() -> exercise(0x505402));
            var c = executor.submit(() -> exercise(0x505403));
            for (var job : java.util.List.of(a, b, c)) job.get(30, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS));
        }
    }

    @Test void aliasedHpAndHealRetainEachBackendsReadOrder() {
        // Production columns are distinct. v1 JNI copies inputs before writing any outputs.
        // The Java fallback clears the row first, so aliasing has a different, pre-existing result.
        var id = new UUID(7, 3);
        actual.setPolicy(id, true, PoolPolicy.builder().healDrainInterval(1).healDrainRate(0)
                .healDrainFloor(2).fullHpMode(PoolPolicy.FullHpMode.PAUSE).build());
        actual.addHealPool(id, true, 4);
        float[] hp = {19.75f, -7}, remaining = {-1, -7};
        actual.tickBatch(9, 1, new long[]{7}, new long[]{3}, hp, new float[]{20}, new boolean[]{true},
                new float[1], hp, new float[1], remaining);
        float expected = actual.isNative() ? .25f : 2;
        assertArrayEquals(new float[]{expected, -7}, hp);
        assertArrayEquals(new float[]{4 - expected, -7}, remaining);
        assertEquals(4 - expected, actual.getPools(id).healPool());
    }

    @Test void inputAndOutputClippingFollowV1() {
        // Rust commits all valid input rows and clips each write separately. Java uses the shortest array.
        var id = new UUID(7, 2);
        actual.setPolicy(id, false, PoolPolicy.builder().damageDrainInterval(1).damageDrainRate(0)
                .damageDrainFloor(1).build());
        actual.addDamagePool(id, false, 5);
        float[] damage = {-7, -7, -7}, heal = {-7}, damagePool = {-7, -7, -7}, healPool = {-7, -7, -7};
        var hi = new long[]{7, 7, 7};
        var lo = new long[]{1, 2, 2};
        var hp = new float[]{20, 20, 20};
        for (int n : new int[]{-1, 0, 99}) {
            actual.tickBatch(9, n, hi, lo, hp, hp, new boolean[2], damage, heal, damagePool, healPool);
        }
        assertArrayEquals(new float[]{0, actual.isNative() ? 1 : -7, -7}, damage);
        assertArrayEquals(new float[]{0}, heal);
        assertArrayEquals(new float[]{0, actual.isNative() ? 4 : -7, -7}, damagePool);
        assertArrayEquals(new float[]{0, actual.isNative() ? 0 : -7, -7}, healPool);
        assertEquals(actual.isNative() ? 4 : 5, actual.getPools(id).damagePool());
    }
}
