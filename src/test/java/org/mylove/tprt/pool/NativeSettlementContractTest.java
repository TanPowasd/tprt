package org.mylove.tprt.pool;

import java.util.Arrays;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mylove.tprt.pool.PoolBackend.*;

/** P7 must preserve absent vs inactive entries, internal tokens and independently clipped JNI outputs. */
class NativeSettlementContractTest {
    private final PoolBackend ledger = PoolEngine.backend();
    private final UUID key = new UUID(7, 9);

    @BeforeEach @AfterEach void reset() {
        ledger.clearAll();
        ledger.resetRules();
        ledger.setGlobalSanitizeForPlayers(false);
    }

    @Test void zeroStorageAndPassthroughDoNotCreateAnInactiveEntry() {
        ledger.addRule(TIER_BLACKLIST_IMMUNE, KIND_DAMAGE_TYPE_ID, "test:blocked");
        int other = ledger.internSource("test:other", "", "", "");
        int blocked = ledger.internSource("test:blocked", "", "", "");
        assertEquals(TIER_BLACKLIST_IMMUNE, ledger.classifySource(blocked));
        assertEquals(3, ledger.processIncomingHeal(key, 3, 8, 20, 0, 0, false).passthroughHeal());
        assertEquals(2, ledger.processIncomingDamage(key, other, 2, 10, 20, false, false).passthrough());
        assertEquals(GUARD_ALLOW, ledger.processSetHealthGuard(key, other, 20, 17, 20, false).action());
        assertTrue(ledger.processIncomingDamage(key, blocked, 1, 10, 20, false, false).wasSanitizedDrop());

        // An existing unsanitized entry differs from a missing one in v1.
        ledger.setPolicy(key, false, PoolPolicy.builder().sanitizeEnabled(false).deferRatio(0).build());
        assertEquals(1, ledger.processIncomingDamage(key, blocked, 1, 10, 20, false, false).passthrough());
        ledger.setGlobalSanitizeForPlayers(true);
        assertTrue(ledger.processIncomingDamage(key, blocked, 1, 10, 20, true, false).wasSanitizedDrop());
    }

    @Test void nestedInternalWritesBypassTheGuardUntilTheLastEndToken() {
        int source = ledger.internSource("test:normal", "", "", "");
        ledger.setPolicy(key, true, PoolPolicy.builder().sanitizeEnabled(true).damageCapPerHit(3).build());
        ledger.addHealPool(key, true, 2);
        ledger.beginToken(key);
        ledger.beginToken(key);
        var invalid = ledger.processSetHealthGuard(key, source, 10, Float.NaN, 20, true);
        assertEquals(GUARD_ALLOW, invalid.action());
        assertTrue(Float.isNaN(invalid.targetHp()));
        assertEquals(2, invalid.healPool());
        ledger.endToken(key);
        assertEquals(GUARD_ALLOW, ledger.processSetHealthGuard(key, source, 10, 4, 20, true).action());
        ledger.endToken(key);
        assertEquals(GUARD_REVERT_ONLY, ledger.processSetHealthGuard(key, source, 10, Float.NaN, 20, true).action());
        var hit = ledger.processSetHealthGuard(key, source, 10, 4, 20, true);
        assertEquals(new SetHealthOutcome(GUARD_REVERT_AND_WASH, 10, 3, 2, 1, 0), hit);
        assertEquals(new PoolLevels(1, 0, 0), ledger.getPools(key));
    }

    @Test void anEmptyLedgerStillWritesCleanOutputPrefixesAfterLiveBatches() {
        for (int n : new int[]{1, 32, 16383, 16384, 16385, 257, 2}) {
            long[] hi = new long[n], lo = new long[n];
            Arrays.fill(hi, 7);
            Arrays.fill(lo, 9);
            var hp = new float[n];
            var flags = new boolean[n];
            var out = new float[4][n + 1];
            ledger.setPolicy(key, true, PoolPolicy.builder().damageDrainRate(.25f).damageDrainFloor(0).build());
            ledger.addDamagePool(key, true, 8);
            ledger.tickBatch(1, n, hi, lo, hp, hp, flags, out[0], out[1], out[2], out[3]);
            assertEquals(2, out[0][0]);
            assertEquals(6, out[2][n - 1]);
            ledger.clearAll();
            Arrays.fill(out[0], -1);
            Arrays.fill(out[1], -1);
            Arrays.fill(out[2], -1);
            out[3] = new float[n - 1];
            Arrays.fill(out[3], -1);
            ledger.tickBatch(2, n, hi, lo, hp, hp, flags, out[0], out[1], out[2], out[3]);
            for (int c = 0; c < 4; c++) {
                var expected = new float[out[c].length];
                Arrays.fill(expected, Math.min(expected.length, ledger.isNative() ? n : n - 1), expected.length, -1);
                assertArrayEquals(expected, out[c], "n=" + n + " column " + c);
            }
        }
    }
}
