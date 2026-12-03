package org.mylove.tprt;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mylove.tprt.pool.JavaFallbackPoolBackend;
import org.mylove.tprt.pool.NativeLibraryLoader;
import org.mylove.tprt.pool.NativePoolBridge;
import org.mylove.tprt.pool.PoolBackend;
import org.mylove.tprt.pool.PoolEngine;
import org.mylove.tprt.pool.PoolPolicy;

import java.util.List;
import java.util.Random;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

public class PoolBackendParityTest {

    private NativePoolBridge rustBackend;
    private JavaFallbackPoolBackend javaBackend;
    private List<PoolBackend> both;

    @BeforeEach
    void setUp() {
        assertTrue(NativeLibraryLoader.ensureLoaded(),
                "Expected bundled Rust native library to load on Windows x64: " + NativeLibraryLoader.getStatusReason());
        assertTrue(PoolEngine.isNativeActive(), "PoolEngine should select rust-jni backend");

        rustBackend = new NativePoolBridge();
        javaBackend = new JavaFallbackPoolBackend();
        rustBackend.clearAll();
        javaBackend.clearAll();
        both = List.of(rustBackend, javaBackend);
    }

    @Test
    @DisplayName("Rule classification, wildcard matching, invariant whitelist, and hot-reload parity")
    void testRuleClassificationParity() {
        for (PoolBackend b : both) {
            int internalId = b.internSource("tprt:damage_pool", "", "", "");
            int msId = b.internSource("msmod:erase", "com.msmod.CursedDamage", "msmod:god_mob", "com.msmod.KillHook");
            int normId = b.internSource("minecraft:mob_attack", "net.minecraft.world.damagesource.DamageSource", "minecraft:zombie", "net.minecraft.server.Tick");

            assertEquals(PoolBackend.TIER_WHITELIST, b.classifySource(internalId));
            assertEquals(PoolBackend.TIER_NORMAL, b.classifySource(msId));
            assertEquals(PoolBackend.TIER_NORMAL, b.classifySource(normId));

            b.addRule(PoolBackend.TIER_BLACKLIST_WASH, PoolBackend.KIND_MOD_NAMESPACE, "msmod");
            assertEquals(PoolBackend.TIER_BLACKLIST_WASH, b.classifySource(msId));
            assertEquals(PoolBackend.TIER_WHITELIST, b.classifySource(internalId));

            b.addRule(PoolBackend.TIER_BLACKLIST_IMMUNE, PoolBackend.KIND_CALLER_PACKAGE, "com.msmod.");
            assertEquals(PoolBackend.TIER_BLACKLIST_IMMUNE, b.classifySource(msId));

            b.addRule(PoolBackend.TIER_WHITELIST, PoolBackend.KIND_DAMAGE_TYPE_ID, "msmod:erase");
            assertEquals(PoolBackend.TIER_WHITELIST, b.classifySource(msId));

            b.resetRules();
            assertEquals(PoolBackend.TIER_NORMAL, b.classifySource(msId));
            assertEquals(PoolBackend.TIER_WHITELIST, b.classifySource(internalId));
        }
    }

    @Test
    @DisplayName("Damage sanitization, blacklist wash, emergency heal, and neutralization parity")
    void testDamageAndHealParity() {
        UUID playerId = UUID.fromString("12345678-1234-5678-9abc-def012345678");
        PoolPolicy policy = PoolPolicy.builder()
                .sanitizeEnabled(true)
                .deferRatio(0.50f)
                .emergencyHealRatio(1.0f)
                .allowNeutralize(true)
                .blacklistCapPerHit(60.0f)
                .build();

        for (PoolBackend b : both) {
            b.setPolicy(playerId, true, policy);
            b.addRule(PoolBackend.TIER_BLACKLIST_WASH, PoolBackend.KIND_MOD_NAMESPACE, "ms");
            b.addRule(PoolBackend.TIER_BLACKLIST_IMMUNE, PoolBackend.KIND_DAMAGE_TYPE_ID, "ms:hard_ban");
        }

        int normSrcRust = rustBackend.internSource("minecraft:mob_attack", "", "", "");
        int normSrcJava = javaBackend.internSource("minecraft:mob_attack", "", "", "");
        int washSrcRust = rustBackend.internSource("ms:void", "", "", "");
        int washSrcJava = javaBackend.internSource("ms:void", "", "", "");
        int banSrcRust = rustBackend.internSource("ms:hard_ban", "", "", "");
        int banSrcJava = javaBackend.internSource("ms:hard_ban", "", "", "");

        // 1) NaN & Infinity dropped cleanly
        assertDamageOutcomesEqual(
                rustBackend.processIncomingDamage(playerId, normSrcRust, Float.NaN, 20f, 20f, true, false),
                javaBackend.processIncomingDamage(playerId, normSrcJava, Float.NaN, 20f, 20f, true, false)
        );
        assertDamageOutcomesEqual(
                rustBackend.processIncomingDamage(playerId, normSrcRust, Float.POSITIVE_INFINITY, 20f, 20f, true, false),
                javaBackend.processIncomingDamage(playerId, normSrcJava, Float.POSITIVE_INFINITY, 20f, 20f, true, false)
        );

        // 2) Blacklist immune cancels completely
        PoolBackend.DamageOutcome banRust = rustBackend.processIncomingDamage(playerId, banSrcRust, 500f, 20f, 20f, true, false);
        PoolBackend.DamageOutcome banJava = javaBackend.processIncomingDamage(playerId, banSrcJava, 500f, 20f, 20f, true, false);
        assertDamageOutcomesEqual(banRust, banJava);
        assertTrue(banRust.wasSanitizedDrop());
        assertEquals(0.0f, banRust.passthrough());

        // 3) Blacklist wash clamps to 60 and routes 100% into damage_pool
        PoolBackend.DamageOutcome washRust = rustBackend.processIncomingDamage(playerId, washSrcRust, 99999f, 20f, 20f, true, false);
        PoolBackend.DamageOutcome washJava = javaBackend.processIncomingDamage(playerId, washSrcJava, 99999f, 20f, 20f, true, false);
        assertDamageOutcomesEqual(washRust, washJava);
        assertTrue(washRust.wasBlacklistWashed());
        assertTrue(washRust.shouldCancelOriginal());
        assertEquals(0.0f, washRust.passthrough(), 1e-4f);
        assertEquals(60.0f, washRust.damagePool(), 1e-4f);

        // 4) Incoming heal stores overflow + direct and neutralizes damage pool
        PoolBackend.HealOutcome healRust = rustBackend.processIncomingHeal(playerId, 40f, 15f, 20f, 0.5f, 1.0f, true);
        PoolBackend.HealOutcome healJava = javaBackend.processIncomingHeal(playerId, 40f, 15f, 20f, 0.5f, 1.0f, true);
        assertEquals(healJava.passthroughHeal(), healRust.passthroughHeal(), 1e-4f);
        assertEquals(healJava.storedToPool(), healRust.storedToPool(), 1e-4f);
        assertEquals(healJava.neutralized(), healRust.neutralized(), 1e-4f);
        assertEquals(healJava.damagePool(), healRust.damagePool(), 1e-4f);
        assertEquals(healJava.healPool(), healRust.healPool(), 1e-4f);
        assertEquals(35.0f, healRust.storedToPool(), 1e-4f);
        assertEquals(25.0f, healRust.damagePool(), 1e-4f);
        assertEquals(0.0f, healRust.healPool(), 1e-4f);
    }

    @Test
    @DisplayName("SetHealth bypass guard, licensed tokens, batch tick, and snapshot checksum parity")
    void testSetHealthGuardBatchTickAndSnapshotParity() {
        UUID p1 = UUID.randomUUID();
        UUID mob = UUID.randomUUID();

        PoolPolicy playerPolicy = PoolPolicy.builder()
                .sanitizeEnabled(true)
                .deferRatio(0.4f)
                .damageDrainRate(0.25f)
                .damageDrainFloor(2.0f)
                .damageDrainInterval(20)
                .healDrainRate(0.5f)
                .healDrainFloor(1.0f)
                .healDrainInterval(20)
                .fullHpMode(PoolPolicy.FullHpMode.PAUSE)
                .allowNeutralize(true)
                .blacklistCapPerHit(30f)
                .build();

        PoolPolicy mobPolicy = PoolPolicy.builder()
                .sanitizeEnabled(true)
                .healDrainRate(0.5f)
                .healDrainFloor(1.0f)
                .healDrainInterval(20)
                .fullHpMode(PoolPolicy.FullHpMode.DRAIN_OVERFLOW)
                .build();

        for (PoolBackend b : both) {
            b.setPolicy(p1, true, playerPolicy);
            b.setPolicy(mob, false, mobPolicy);
            b.addRule(PoolBackend.TIER_BLACKLIST_WASH, PoolBackend.KIND_CALLER_PACKAGE, "com.evil.");
        }

        int evilCallerRust = rustBackend.internSource("", "", "", "com.evil.SetHealthKill");
        int evilCallerJava = javaBackend.internSource("", "", "", "com.evil.SetHealthKill");

        // Unlicensed downward setHealth is reverted and washed (capped at 30)
        PoolBackend.SetHealthOutcome gRust = rustBackend.processSetHealthGuard(p1, evilCallerRust, 40f, 0f, 40f, true);
        PoolBackend.SetHealthOutcome gJava = javaBackend.processSetHealthGuard(p1, evilCallerJava, 40f, 0f, 40f, true);
        assertEquals(PoolBackend.GUARD_REVERT_AND_WASH, gRust.action());
        assertEquals(gJava.action(), gRust.action());
        assertEquals(gJava.targetHp(), gRust.targetHp(), 1e-4f);
        assertEquals(gJava.washed(), gRust.washed(), 1e-4f);
        assertEquals(30f, gRust.damagePool(), 1e-4f);

        // Licensed token permits HP change
        rustBackend.beginToken(p1);
        javaBackend.beginToken(p1);
        PoolBackend.SetHealthOutcome tokRust = rustBackend.processSetHealthGuard(p1, evilCallerRust, 40f, 10f, 40f, true);
        PoolBackend.SetHealthOutcome tokJava = javaBackend.processSetHealthGuard(p1, evilCallerJava, 40f, 10f, 40f, true);
        assertEquals(PoolBackend.GUARD_ALLOW, tokRust.action());
        assertEquals(tokJava.action(), tokRust.action());
        assertEquals(10f, tokRust.targetHp(), 1e-4f);
        rustBackend.endToken(p1);
        javaBackend.endToken(p1);

        // Add heal pool to mob and verify batch tick parity
        rustBackend.addHealPool(mob, false, 12f);
        javaBackend.addHealPool(mob, false, 12f);

        long[] hi = {p1.getMostSignificantBits(), mob.getMostSignificantBits()};
        long[] lo = {p1.getLeastSignificantBits(), mob.getLeastSignificantBits()};
        float[] hp = {40f, 20f};
        float[] maxHp = {40f, 20f};
        boolean[] isPlayer = {true, false};

        float[] rDmgApply = new float[2];
        float[] rHealApply = new float[2];
        float[] rDmgPool = new float[2];
        float[] rHealPool = new float[2];

        float[] jDmgApply = new float[2];
        float[] jHealApply = new float[2];
        float[] jDmgPool = new float[2];
        float[] jHealPool = new float[2];

        rustBackend.tickBatch(20L, 2, hi, lo, hp, maxHp, isPlayer, rDmgApply, rHealApply, rDmgPool, rHealPool);
        javaBackend.tickBatch(20L, 2, hi, lo, hp, maxHp, isPlayer, jDmgApply, jHealApply, jDmgPool, jHealPool);

        assertArrayEquals(jDmgApply, rDmgApply, 1e-4f);
        assertArrayEquals(jHealApply, rHealApply, 1e-4f);
        assertArrayEquals(jDmgPool, rDmgPool, 1e-4f);
        assertArrayEquals(jHealPool, rHealPool, 1e-4f);

        // Snapshot checksum parity
        PoolBackend.PoolSnapshot snapRust = rustBackend.exportSnapshot(p1);
        PoolBackend.PoolSnapshot snapJava = javaBackend.exportSnapshot(p1);
        assertEquals(snapJava.damagePool(), snapRust.damagePool(), 1e-4f);
        assertEquals(snapJava.healPool(), snapRust.healPool(), 1e-4f);
        assertEquals(snapJava.checksum(), snapRust.checksum());

        assertFalse(rustBackend.importSnapshot(p1, true, snapRust.damagePool(), snapRust.healPool(), snapRust.checksum() ^ 1L, true));
        assertTrue(rustBackend.importSnapshot(p1, true, snapRust.damagePool(), snapRust.healPool(), snapRust.checksum(), true));
    }

    @Test
    @DisplayName("Randomized stress parity across 200 mixed combat, heal, guard, and tick operations")
    void testRandomizedParity() {
        Random rng = new Random(20261203L);
        UUID id = UUID.randomUUID();
        PoolPolicy policy = PoolPolicy.builder()
                .sanitizeEnabled(true)
                .deferRatio(0.35f)
                .damageDrainRate(0.20f)
                .damageDrainFloor(1.0f)
                .damageDrainInterval(5)
                .healDrainRate(0.25f)
                .healDrainFloor(0.5f)
                .healDrainInterval(5)
                .emergencyHealRatio(0.75f)
                .fullHpMode(PoolPolicy.FullHpMode.DECAY)
                .fullHpDecayRate(0.10f)
                .allowNeutralize(true)
                .damageCapPerHit(150f)
                .blacklistCapPerHit(45f)
                .build();

        for (PoolBackend b : both) {
            b.setPolicy(id, true, policy);
            b.addRule(PoolBackend.TIER_BLACKLIST_WASH, PoolBackend.KIND_MOD_NAMESPACE, "bad");
            b.addRule(PoolBackend.TIER_WHITELIST, PoolBackend.KIND_DAMAGE_TYPE_ID, "good:true");
        }

        String[] dtypes = {"minecraft:mob_attack", "bad:nuke", "good:true", "tprt:damage_pool"};
        long[] hi = {id.getMostSignificantBits()};
        long[] lo = {id.getLeastSignificantBits()};
        boolean[] isP = {true};
        float[] hpArr = {15f};
        float[] maxHpArr = {20f};
        float[] rDA = new float[1], rHA = new float[1], rDP = new float[1], rHP = new float[1];
        float[] jDA = new float[1], jHA = new float[1], jDP = new float[1], jHP = new float[1];

        for (int step = 1; step <= 200; step++) {
            int op = rng.nextInt(4);
            float curHp = 1.0f + rng.nextFloat() * 19.0f;
            if (op == 0) {
                String dt = dtypes[rng.nextInt(dtypes.length)];
                float amt = rng.nextFloat() * 100.0f;
                int rs = rustBackend.internSource(dt, "", "", "");
                int js = javaBackend.internSource(dt, "", "", "");
                assertDamageOutcomesEqual(
                        rustBackend.processIncomingDamage(id, rs, amt, curHp, 20f, true, false),
                        javaBackend.processIncomingDamage(id, js, amt, curHp, 20f, true, false)
                );
            } else if (op == 1) {
                float heal = rng.nextFloat() * 20.0f;
                PoolBackend.HealOutcome rh = rustBackend.processIncomingHeal(id, heal, curHp, 20f, 0.3f, 0.8f, true);
                PoolBackend.HealOutcome jh = javaBackend.processIncomingHeal(id, heal, curHp, 20f, 0.3f, 0.8f, true);
                assertEquals(jh.passthroughHeal(), rh.passthroughHeal(), 1e-3f);
                assertEquals(jh.storedToPool(), rh.storedToPool(), 1e-3f);
                assertEquals(jh.damagePool(), rh.damagePool(), 1e-3f);
                assertEquals(jh.healPool(), rh.healPool(), 1e-3f);
            } else if (op == 2) {
                float targetHp = Math.max(0f, curHp - rng.nextFloat() * 15f);
                int rs = rustBackend.internSource("", "", "", rng.nextBoolean() ? "bad.Pkg" : "net.minecraft.Foo");
                int js = javaBackend.internSource("", "", "", rng.nextBoolean() ? "bad.Pkg" : "net.minecraft.Foo");
                // Use identical caller string for deterministic parity
                String caller = rng.nextBoolean() ? "bad.Pkg" : "net.minecraft.Foo";
                rs = rustBackend.internSource("", "", "", caller);
                js = javaBackend.internSource("", "", "", caller);
                PoolBackend.SetHealthOutcome rg = rustBackend.processSetHealthGuard(id, rs, curHp, targetHp, 20f, true);
                PoolBackend.SetHealthOutcome jg = javaBackend.processSetHealthGuard(id, js, curHp, targetHp, 20f, true);
                assertEquals(jg.action(), rg.action());
                assertEquals(jg.damagePool(), rg.damagePool(), 1e-3f);
            } else {
                hpArr[0] = curHp;
                rustBackend.tickBatch(step * 5L, 1, hi, lo, hpArr, maxHpArr, isP, rDA, rHA, rDP, rHP);
                javaBackend.tickBatch(step * 5L, 1, hi, lo, hpArr, maxHpArr, isP, jDA, jHA, jDP, jHP);
                assertArrayEquals(jDA, rDA, 1e-3f);
                assertArrayEquals(jHA, rHA, 1e-3f);
                assertArrayEquals(jDP, rDP, 1e-3f);
                assertArrayEquals(jHP, rHP, 1e-3f);
            }
        }
    }

    private static void assertDamageOutcomesEqual(PoolBackend.DamageOutcome rust, PoolBackend.DamageOutcome java) {
        assertEquals(java.flags(), rust.flags(), "flags mismatch");
        assertEquals(java.passthrough(), rust.passthrough(), 1e-3f, "passthrough mismatch");
        assertEquals(java.deferred(), rust.deferred(), 1e-3f, "deferred mismatch");
        assertEquals(java.neutralized(), rust.neutralized(), 1e-3f, "neutralized mismatch");
        assertEquals(java.damagePool(), rust.damagePool(), 1e-3f, "damagePool mismatch");
        assertEquals(java.healPool(), rust.healPool(), 1e-3f, "healPool mismatch");
    }
}
