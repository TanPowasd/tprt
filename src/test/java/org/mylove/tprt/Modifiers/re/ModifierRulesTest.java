package org.mylove.tprt.Modifiers.re;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import org.mylove.tprt.common.modifier.StolenPowerRules;
import slimeknights.tconstruct.library.tools.nbt.ModDataNBT;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mylove.tprt.common.chtholly.ChthollyDataKeys.*;

class ModifierRulesTest {
    @Test void damageReductionAndSingleHitCapStayInOrder() {
        // Replay the original float expressions independently of the extracted methods.
        for (int level : new int[]{0,1,2,3,4,8,12,20,100}) {
            int extra = Math.max(0,level-1);
            float base = Math.min(.45f,.15f+.03f*extra);
            float bonus = Math.min(.60f,.25f+.04f*extra);
            float cap = Math.max(.20f,.50f-.04f*extra);
            for (float health : new float[]{0,1,9.5f,10,15,20,21}) {
                float missing = Math.max(0f,Math.min(1f,1f-health/20f));
                float reduction = Math.min(.90f,base+missing*bonus);
                for (float raw : new float[]{0,.125f,1,8.25f,10,40,999}) {
                    float expected = Math.min(raw * (1f-reduction), 20f*cap);
                    assertEquals(Float.floatToRawIntBits(expected),
                            Float.floatToRawIntBits(WorldEndRules.mitigatedDamage(raw,health,20,level)));
                }
            }
        }
        assertEquals(.25f, WorldEndRules.drain(.25f, 1));
        assertEquals(1f, WorldEndRules.drain(3f, 1));
        assertEquals(8f, WorldEndRules.drain(100f, 100));
        assertEquals(6f, WorldEndRules.rewindBurst(-5f, 20f, 4));
        assertEquals(26f, WorldEndRules.rewindBurst(10f, 20f, 100));
    }

    @Test void charmHasDistinctFoodSourcesAndExactEffectBoundaries() {
        assertEquals(13f, ShieldRules.boostedHealing(10));
        assertEquals(.06f, ShieldRules.mealRatio(1));
        assertEquals(.03f, ShieldRules.hungerGainRatio(1));
        assertEquals(71998, ShieldRules.effectDuration(35999));
        assertEquals(72000, ShieldRules.effectDuration(36001));
        assertEquals(1, ShieldRules.effectAmplifier(1, true, Math.nextDown(10f), 20f));
        assertEquals(2, ShieldRules.effectAmplifier(1, true, 10f, 20f));
        assertEquals(2, ShieldRules.effectAmplifier(2, true, 20f, 20f));
        assertEquals(4, ShieldRules.effectAmplifier(3, false, 20f, 20f));
        assertEquals(6, ShieldRules.effectAmplifier(6, false, 20f, 20f));
        assertEquals(8f, ShieldRules.afterGain(8,1,6));
        assertEquals(10f, ShieldRules.afterGain(8,4,10));
        assertFalse(ShieldRules.canStartFinale(Math.nextDown(4f),20,0,0));
        assertTrue(ShieldRules.canStartFinale(4,20,0,0));
        assertFalse(ShieldRules.canStartFinale(4,20,1,0));
        assertFalse(ShieldRules.canStartFinale(4,20,0,1));
        assertEquals(8.5f, ShieldRules.finaleDamage(10,10));
    }

    @Test void weaponsKeepSeparateQualityAndConversionParameters() {
        for (boolean heartfire : new boolean[]{true,false}) {
            float floor = heartfire ? 8 : 5;
            float base = heartfire ? .0030f : .0025f;
            float combo = heartfire ? .18f : .15f;
            var rules = new StolenPowerRules(floor,base,.75,0,4,combo);
            assertEquals(floor, rules.quality(0,0,0,20));
            assertEquals(17f, rules.quality(10,2,4,20));
            assertEquals(217f, rules.quality(10,2,4,10000));
            for (float quality : new float[]{-1,0,1,5,8,17,173.5f,10000}) {
                float expected = base * (float)Math.pow(quality <= 0 ? floor : quality, .75);
                assertEquals(expected, rules.transferRate(quality));
                assertEquals(3.5f * 8 * expected * (1 + 10 * combo), rules.comboDamage(3.5f,8,expected,10));
            }
            int[] cost = {1,2,4,8,16,16,16};
            for (int n = 0; n < cost.length; n++) assertEquals(cost[n], rules.cost(n));
        }
    }

    @Test void projectileCleanupMustNotStartASecondToolCooldown() {
        long now = 4_000_000_000L;
        var tool = new ModDataNBT();
        var projectile = new ModDataNBT();
        VanishTimers.startGrace(tool, now);
        putLong(projectile, BV_VANISH_UNTIL, getLong(tool, BV_VANISH_UNTIL));
        projectile.putInt(BV_VANISHING_HITS, 5);
        assertEquals(300, VanishTimers.getGraceRemainingTicks(tool,now));
        assertEquals(0, VanishTimers.getCooldownRemainingTicks(tool,now));
        assertEquals(now+1200, getLong(tool,BV_CD_UNTIL));
        VanishTimers.finishGrace(tool,now+42);
        VanishTimers.clearGrace(projectile);
        assertFalse(projectile.contains(BV_CD_UNTIL));
        assertFalse(projectile.contains(BV_VANISHING_HITS));
        assertEquals(900, VanishTimers.getCooldownRemainingTicks(tool,now+42));
        assertFalse(VanishTimers.update(tool,now+942));
        assertFalse(tool.contains(BV_CD_UNTIL));
    }

    @Test void recallUsesOnlyCombatWaymarksAndRoundsUp() {
        assertEquals(3, SunsetArrowRules.pierceLevel(-1));
        assertEquals(127, SunsetArrowRules.pierceLevel(126));
        assertEquals(2f, SunsetArrowRules.recallDamage(1));
        assertEquals(8.5f, SunsetArrowRules.recallDamage(10));
        int[] refill = {0,1,1,2,2,3,3,4,4,4};
        int[] swings = {1,1,1,2,2,2,3,3,3,3};
        for (int i=0; i<refill.length; i++) {
            assertEquals(refill[i], SunsetArrowRules.refillCount(i));
            assertEquals(swings[i], SunsetArrowRules.swordStrikes(i));
        }
        assertEquals(1f, SunsetArrowRules.arrowDamage(.25, .5));
        assertEquals(4f, SunsetArrowRules.arrowDamage(2, 2));
        assertEquals(2f, SunsetArrowRules.toolDamage(1,1,0));
        assertEquals(7.5f, SunsetArrowRules.toolDamage(2,1,99));
    }

    @Test void geometryHandlesCollapsedSegmentsAndVerticalShots() {
        var end = new Vec3(3,0,0);
        assertEquals(3, SunsetArrowRules.distanceToSegment(end, Vec3.ZERO, Vec3.ZERO));
        assertEquals(4, SunsetArrowRules.distanceToSegment(new Vec3(1,4,0),Vec3.ZERO,end));
        assertEquals(5, SunsetArrowRules.distanceToSegment(new Vec3(6,4,0),Vec3.ZERO,end));
        var offset = SunsetArrowRules.waymarkOffset(Vec3.ZERO, new Vec3(0,3,0), .25f,0,1);
        assertEquals(2.2,offset.x,1e-8);
        assertEquals(0,offset.z,1e-8);
        assertEquals(new Vec3(1.15,1.15,0), SunsetArrowRules.hoverPosition(Vec3.ZERO,0,1,0));
    }

    @Test void echoPulseDoesNotSpendOrRefreshStoredDamage() {
        var mark = new ElegyMark(new UUID(1,2));
        var other = new ElegyMark(new UUID(1,3));
        mark.store(10);
        for (int i=1; i<=100; i++) {
            mark.advanceTick();
            assertEquals(i == 100,mark.expired());
            assertEquals(100-i,mark.remainingTicks());
            if (mark.expired()) break;
            assertEquals(i % 20 == 0,mark.pulseDue());
            if (mark.pulseDue()) assertEquals(1.2f,mark.consumePulse());
        }
        assertEquals(4,mark.detonationDamage());
        assertEquals(.8f,ElegyMark.healReward(4));
        assertEquals(15,ElegyMark.manaReward(4));
        assertEquals(35,ElegyMark.restoredMana(0,80,100,.35f));
        assertEquals(100,ElegyMark.restoredMana(98,15,100,.35f));
        assertEquals(100,other.remainingTicks());
        assertEquals(0,other.storedDamage());
    }
}
