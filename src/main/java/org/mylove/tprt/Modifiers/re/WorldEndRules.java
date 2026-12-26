package org.mylove.tprt.Modifiers.re;

import net.minecraft.util.Mth;

import static org.mylove.tprt.Modifiers.re.what_do_you_do_at_the_end_of_the_world.BASE_DAMAGE_REDUCTION;
import static org.mylove.tprt.Modifiers.re.what_do_you_do_at_the_end_of_the_world.BERSERK_ATTACK_SPEED_BONUS;
import static org.mylove.tprt.Modifiers.re.what_do_you_do_at_the_end_of_the_world.BERSERK_DAMAGE_BONUS;
import static org.mylove.tprt.Modifiers.re.what_do_you_do_at_the_end_of_the_world.BERSERK_DURATION_TICKS;
import static org.mylove.tprt.Modifiers.re.what_do_you_do_at_the_end_of_the_world.BERSERK_LIFESTEAL_RATIO;
import static org.mylove.tprt.Modifiers.re.what_do_you_do_at_the_end_of_the_world.BERSERK_MOVE_SPEED_BONUS;
import static org.mylove.tprt.Modifiers.re.what_do_you_do_at_the_end_of_the_world.DEFER_RATIO;
import static org.mylove.tprt.Modifiers.re.what_do_you_do_at_the_end_of_the_world.DRAIN_RATIO_PER_STEP;
import static org.mylove.tprt.Modifiers.re.what_do_you_do_at_the_end_of_the_world.MIN_DRAIN_PER_STEP;
import static org.mylove.tprt.Modifiers.re.what_do_you_do_at_the_end_of_the_world.MISSING_HP_EXTRA_REDUCTION;
import static org.mylove.tprt.Modifiers.re.what_do_you_do_at_the_end_of_the_world.REWIND_BURST_MAX_HP_RATIO;
import static org.mylove.tprt.Modifiers.re.what_do_you_do_at_the_end_of_the_world.REWIND_BURST_POOL_BASE;
import static org.mylove.tprt.Modifiers.re.what_do_you_do_at_the_end_of_the_world.REWIND_BURST_POOL_PER_LEVEL;
import static org.mylove.tprt.Modifiers.re.what_do_you_do_at_the_end_of_the_world.REWIND_COOLDOWN_TICKS;
import static org.mylove.tprt.Modifiers.re.what_do_you_do_at_the_end_of_the_world.SECOND_QUESTION_HP_RATIO;
import static org.mylove.tprt.Modifiers.re.what_do_you_do_at_the_end_of_the_world.SINGLE_HIT_CAP_RATIO;
import static org.mylove.tprt.Modifiers.re.what_do_you_do_at_the_end_of_the_world.SURVIVE_COOLDOWN_TICKS;
import static org.mylove.tprt.Modifiers.re.what_do_you_do_at_the_end_of_the_world.SURVIVE_SHIELD_BASE_RATIO;
import static org.mylove.tprt.Modifiers.re.what_do_you_do_at_the_end_of_the_world.SURVIVE_SHIELD_PER_LEVEL;

/** Level curves and arithmetic only. The modifier controls event order, anchors and deferred damage. */
final class WorldEndRules {
    private WorldEndRules() {}

    static float getBaseDamageReduction(int level) {
        int extra = Math.max(0, level - 1);
        return Mth.clamp(BASE_DAMAGE_REDUCTION + 0.03f * extra, BASE_DAMAGE_REDUCTION, 0.45f);
    }

    static float getMissingHpExtraReduction(int level) {
        int extra = Math.max(0, level - 1);
        return Mth.clamp(MISSING_HP_EXTRA_REDUCTION + 0.04f * extra, MISSING_HP_EXTRA_REDUCTION, 0.60f);
    }

    static float getSingleHitCapRatio(int level) {
        int extra = Math.max(0, level - 1);
        return Mth.clamp(SINGLE_HIT_CAP_RATIO - 0.04f * extra, 0.20f, SINGLE_HIT_CAP_RATIO);
    }

    static float getSecondQuestionHpRatio(int level) {
        int extra = Math.max(0, level - 1);
        return Mth.clamp(SECOND_QUESTION_HP_RATIO + 0.03f * extra, SECOND_QUESTION_HP_RATIO, 0.75f);
    }

    static float getDeferRatio(int level) {
        int extra = Math.max(0, level - 1);
        return Mth.clamp(DEFER_RATIO + 0.04f * extra, DEFER_RATIO, 0.80f);
    }

    static float getDrainRatioPerStep(int level) {
        int extra = Math.max(0, level - 1);
        return Mth.clamp(DRAIN_RATIO_PER_STEP - 0.015f * extra, 0.08f, DRAIN_RATIO_PER_STEP);
    }

    static int getBerserkDurationTicks(int level) {
        int extra = Math.max(0, level - 1);
        return Mth.clamp(BERSERK_DURATION_TICKS + 10 * extra, BERSERK_DURATION_TICKS, 240);
    }

    static float getBerserkDamageBonus(int level) {
        int extra = Math.max(0, level - 1);
        return Mth.clamp(BERSERK_DAMAGE_BONUS + 0.05f * extra, BERSERK_DAMAGE_BONUS, 0.90f);
    }

    static float getBerserkLifestealRatio(int level) {
        int extra = Math.max(0, level - 1);
        return Mth.clamp(BERSERK_LIFESTEAL_RATIO + 0.05f * extra, BERSERK_LIFESTEAL_RATIO, 0.90f);
    }

    static float getBerserkAttackSpeedBonus(int level) {
        int extra = Math.max(0, level - 1);
        return Mth.clamp(BERSERK_ATTACK_SPEED_BONUS + 0.05f * extra, BERSERK_ATTACK_SPEED_BONUS, 0.90f);
    }

    static float getBerserkMoveSpeedBonus(int level) {
        int extra = Math.max(0, level - 1);
        return Mth.clamp(BERSERK_MOVE_SPEED_BONUS + 0.03f * extra, BERSERK_MOVE_SPEED_BONUS, 0.50f);
    }

    static int getSurviveCooldownTicks(int level) {
        int extra = Math.max(0, level - 1);
        return Math.max(240, SURVIVE_COOLDOWN_TICKS - 40 * extra);
    }

    static int getRewindCooldownTicks(int level) {
        int extra = Math.max(0, level - 1);
        return Math.max(480, REWIND_COOLDOWN_TICKS - 80 * extra);
    }

    static float getSurviveShieldRatio(int level) {
        return Mth.clamp(SURVIVE_SHIELD_BASE_RATIO + SURVIVE_SHIELD_PER_LEVEL * Math.max(1, level), 0.24f, 0.60f);
    }

    static float getRewindBurstPoolMult(int level) {
        return Mth.clamp(REWIND_BURST_POOL_BASE + REWIND_BURST_POOL_PER_LEVEL * Math.max(1, level), 1.00f, 2.00f);
    }

    // Both the ordinary event and direct-health-drop path pass the health before the hit.
    static float mitigatedDamage(float raw, float health, float maxHealth, int level) {
        float missingRatio = Mth.clamp(1.0f - health / maxHealth, 0.0f, 1.0f);
        float reduction = Mth.clamp(
                getBaseDamageReduction(level) + missingRatio * getMissingHpExtraReduction(level),
                0.0f, 0.90f);
        float amount = raw * (1.0f - reduction);
        return Math.min(amount, maxHealth * getSingleHitCapRatio(level));
    }

    static float drain(float pool, int level) {
        float drainRatio = getDrainRatioPerStep(level);
        return Math.min(pool, Math.max(MIN_DRAIN_PER_STEP, pool * drainRatio));
    }

    static float rewindBurst(float clearedPool, float maxHealth, int level) {
        return Math.max(0.0f, clearedPool) * getRewindBurstPoolMult(level)
                + maxHealth * REWIND_BURST_MAX_HP_RATIO;
    }
}
