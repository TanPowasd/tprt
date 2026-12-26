package org.mylove.tprt.Modifiers.re;

import net.minecraft.util.Mth;

import static org.mylove.tprt.Modifiers.re.happiest_girl_in_the_world.BENEFICIAL_DURATION_MULTIPLIER;
import static org.mylove.tprt.Modifiers.re.happiest_girl_in_the_world.FINALE_ATK_TRUE_DMG_RATIO;
import static org.mylove.tprt.Modifiers.re.happiest_girl_in_the_world.FINALE_SHIELD_TRUE_DMG_RATIO;
import static org.mylove.tprt.Modifiers.re.happiest_girl_in_the_world.FOOD_SHIELD_PER_NUTRITION;
import static org.mylove.tprt.Modifiers.re.happiest_girl_in_the_world.HEAL_AMPLIFY_BONUS;
import static org.mylove.tprt.Modifiers.re.happiest_girl_in_the_world.MAX_RESISTANCE_AMPLIFIER;
import static org.mylove.tprt.Modifiers.re.happiest_girl_in_the_world.MAX_UPGRADED_AMPLIFIER;
import static org.mylove.tprt.Modifiers.re.happiest_girl_in_the_world.MIN_FOOD_SHIELD_RATIO;
import static org.mylove.tprt.Modifiers.re.happiest_girl_in_the_world.MIN_SHIELD_FOR_FINALE_RATIO;
import static org.mylove.tprt.Modifiers.re.happiest_girl_in_the_world.UPGRADE_EFFECT_MIN_HP_RATIO;

/** Arithmetic for the charm. Event cancellation, absorption ownership and effect writes stay in the modifier. */
final class ShieldRules {
    private ShieldRules() {}

    static float boostedHealing(float amount) {
        return amount * (1.0f + HEAL_AMPLIFY_BONUS);
    }

    // Finishing food and observing a hunger increase have different minimums.
    static float mealRatio(int nutrition) {
        return Math.max(MIN_FOOD_SHIELD_RATIO, nutrition * FOOD_SHIELD_PER_NUTRITION);
    }

    static float hungerGainRatio(int gainedFood) {
        return gainedFood * FOOD_SHIELD_PER_NUTRITION;
    }

    static int effectDuration(int rawDuration) {
        return Mth.clamp(Math.round(rawDuration * BENEFICIAL_DURATION_MULTIPLIER), rawDuration, 72000);
    }

    static int effectAmplifier(int original, boolean resistance, float health, float maxHealth) {
        int limit = resistance ? MAX_RESISTANCE_AMPLIFIER : MAX_UPGRADED_AMPLIFIER;
        if (health >= maxHealth * UPGRADE_EFFECT_MIN_HP_RATIO && original < limit) {
            return Math.min(limit, original + 1);
        }
        return original;
    }

    static float afterGain(float shield, float gain, float cap) {
        // Lower caps on a new source must not erase a stronger existing shield.
        float maxAllowed = Math.max(shield, cap);
        return Math.min(maxAllowed, shield + gain);
    }

    static boolean canStartFinale(float peak, float maxHealth, int cooldownTicks, int finaleTicks) {
        return peak >= maxHealth * MIN_SHIELD_FOR_FINALE_RATIO && cooldownTicks <= 0 && finaleTicks <= 0;
    }

    static float finaleDamage(float attack, float bonusShield) {
        return attack * FINALE_ATK_TRUE_DMG_RATIO + bonusShield * FINALE_SHIELD_TRUE_DMG_RATIO;
    }
}
