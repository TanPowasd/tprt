package org.mylove.tprt.common.modifier;

/**
 * Arithmetic shared by the two armor-stealing weapons. Each weapon supplies its own tuning
 * and owns all NBT, cooldowns, attribute UUIDs and event timing.
 */
public record StolenPowerRules(float minimumQuality, float transferBase, double exponent,
                               float transferCap, int maxStep, float comboBonus) {
    public float quality(float armor, float toughness, float attack, float maxHealth) {
        float hpFactor = Math.min(200.0f, Math.max(0.0f, maxHealth - 20.0f) * 0.05f);
        return Math.max(minimumQuality, armor + toughness * 1.5f + attack + hpFactor);
    }

    public float transferRate(float quality) {
        if (quality <= 0.0f) {
            quality = minimumQuality;
        }
        float rate = transferBase * (float) Math.pow(quality, exponent);
        if (transferCap > 0.0f && rate > transferCap) {
            return transferCap;
        }
        return rate;
    }

    public int cost(int storedStep) {
        int step = Math.min(storedStep, maxStep);
        return 1 << step;
    }

    public float comboDamage(float swingDamage, float realConsume, float rate, int combo) {
        return swingDamage * realConsume * rate * (1.0f + combo * comboBonus);
    }
}
