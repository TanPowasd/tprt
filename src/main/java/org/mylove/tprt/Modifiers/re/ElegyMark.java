package org.mylove.tprt.Modifiers.re;

import net.minecraft.util.Mth;

import java.util.UUID;

import static org.mylove.tprt.Modifiers.re.elegy_of_world_end.DAMAGE_STORE_RATIO;
import static org.mylove.tprt.Modifiers.re.elegy_of_world_end.DETONATE_HEAL_RATIO;
import static org.mylove.tprt.Modifiers.re.elegy_of_world_end.DETONATE_MANA_RATIO;
import static org.mylove.tprt.Modifiers.re.elegy_of_world_end.DETONATE_TRUE_DAMAGE_RATIO;
import static org.mylove.tprt.Modifiers.re.elegy_of_world_end.ECHO_DURATION_TICKS;
import static org.mylove.tprt.Modifiers.re.elegy_of_world_end.ECHO_PULSE_INTERVAL_TICKS;
import static org.mylove.tprt.Modifiers.re.elegy_of_world_end.MIN_MANA_RESTORE;
import static org.mylove.tprt.Modifiers.re.elegy_of_world_end.PULSE_TRUE_DAMAGE_RATIO;

/** One target's echo. Entity validity, removal before detonation and rewards stay in the event handler. */
final class ElegyMark {
    private final UUID targetUuid;
    private int remainingTicks = ECHO_DURATION_TICKS;
    private int ticksSinceLastPulse;
    private float storedDamage;

    ElegyMark(UUID targetUuid) {
        this.targetUuid = targetUuid;
    }

    UUID targetUuid() { return targetUuid; }
    int remainingTicks() { return remainingTicks; }
    float storedDamage() { return storedDamage; }

    void store(float dealt) {
        float added = dealt * DAMAGE_STORE_RATIO;
        storedDamage += added;
    }

    void advanceTick() {
        remainingTicks--;
        ticksSinceLastPulse++;
    }

    boolean expired() { return remainingTicks <= 0; }

    boolean pulseDue() {
        return ticksSinceLastPulse >= ECHO_PULSE_INTERVAL_TICKS && storedDamage > 0.0f;
    }

    float consumePulse() {
        ticksSinceLastPulse = 0;
        return storedDamage * PULSE_TRUE_DAMAGE_RATIO;
    }

    float detonationDamage() {
        return storedDamage * DETONATE_TRUE_DAMAGE_RATIO;
    }

    static float healReward(float damage) {
        return damage * DETONATE_HEAL_RATIO;
    }

    static float manaReward(float damage) {
        return Math.max(MIN_MANA_RESTORE, damage * DETONATE_MANA_RATIO);
    }

    static float restoredMana(float current, float amount, float maxMana, float maxRatioCap) {
        float cappedRestore = Math.min(amount, maxMana * maxRatioCap);
        return Mth.clamp(current + cappedRestore, 0.0f, maxMana);
    }
}
