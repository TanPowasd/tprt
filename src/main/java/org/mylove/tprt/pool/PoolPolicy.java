package org.mylove.tprt.pool;

/**
 * Per-entity runtime policy governing damage source sanitization, deferral into the
 * Damage Pool, Recovery Pool drain cadence, full-HP handling, and mutual cancellation.
 */
public final class PoolPolicy {

    public enum FullHpMode {
        PAUSE(0),
        DRAIN_OVERFLOW(1),
        DECAY(2);

        public final int id;

        FullHpMode(int id) {
            this.id = id;
        }

        public static FullHpMode fromId(int id) {
            return switch (id) {
                case 1 -> DRAIN_OVERFLOW;
                case 2 -> DECAY;
                default -> PAUSE;
            };
        }
    }

    private final boolean sanitizeEnabled;
    private final float deferRatio;
    private final float damageDrainRate;
    private final float damageDrainFloor;
    private final int damageDrainInterval;
    private final float healDrainRate;
    private final float healDrainFloor;
    private final int healDrainInterval;
    private final float emergencyHealRatio;
    private final FullHpMode fullHpMode;
    private final float fullHpDecayRate;
    private final boolean allowNeutralize;
    private final float damageCapPerHit;
    private final float blacklistCapPerHit;

    private PoolPolicy(Builder builder) {
        this.sanitizeEnabled = builder.sanitizeEnabled;
        this.deferRatio = sanitizeUnit(builder.deferRatio, 0.0f);
        this.damageDrainRate = sanitizeUnit(builder.damageDrainRate, 0.20f);
        this.damageDrainFloor = sanitizeNonNegative(builder.damageDrainFloor, 1.0f);
        this.damageDrainInterval = Math.max(1, builder.damageDrainInterval);
        this.healDrainRate = sanitizeUnit(builder.healDrainRate, 0.20f);
        this.healDrainFloor = sanitizeNonNegative(builder.healDrainFloor, 0.5f);
        this.healDrainInterval = Math.max(1, builder.healDrainInterval);
        this.emergencyHealRatio = sanitizeUnit(builder.emergencyHealRatio, 1.0f);
        this.fullHpMode = builder.fullHpMode != null ? builder.fullHpMode : FullHpMode.PAUSE;
        this.fullHpDecayRate = sanitizeUnit(builder.fullHpDecayRate, 0.05f);
        this.allowNeutralize = builder.allowNeutralize;
        this.damageCapPerHit = sanitizeNonNegative(builder.damageCapPerHit, 0.0f);
        this.blacklistCapPerHit = sanitizeNonNegative(builder.blacklistCapPerHit, 0.0f);
    }

    public static PoolPolicy defaults() {
        return new Builder().build();
    }

    public static Builder builder() {
        return new Builder();
    }

    public boolean isSanitizeEnabled() {
        return sanitizeEnabled;
    }

    public float getDeferRatio() {
        return deferRatio;
    }

    public float getDamageDrainRate() {
        return damageDrainRate;
    }

    public float getDamageDrainFloor() {
        return damageDrainFloor;
    }

    public int getDamageDrainInterval() {
        return damageDrainInterval;
    }

    public float getHealDrainRate() {
        return healDrainRate;
    }

    public float getHealDrainFloor() {
        return healDrainFloor;
    }

    public int getHealDrainInterval() {
        return healDrainInterval;
    }

    public float getEmergencyHealRatio() {
        return emergencyHealRatio;
    }

    public FullHpMode getFullHpMode() {
        return fullHpMode;
    }

    public float getFullHpDecayRate() {
        return fullHpDecayRate;
    }

    public boolean isAllowNeutralize() {
        return allowNeutralize;
    }

    public float getDamageCapPerHit() {
        return damageCapPerHit;
    }

    public float getBlacklistCapPerHit() {
        return blacklistCapPerHit;
    }

    private static float sanitizeUnit(float v, float fallback) {
        if (!Float.isFinite(v)) {
            return fallback;
        }
        return Math.max(0.0f, Math.min(1.0f, v));
    }

    private static float sanitizeNonNegative(float v, float fallback) {
        return Float.isFinite(v) && v >= 0.0f ? v : fallback;
    }

    public static final class Builder {
        private boolean sanitizeEnabled = false;
        private float deferRatio = 0.0f;
        private float damageDrainRate = 0.20f;
        private float damageDrainFloor = 1.0f;
        private int damageDrainInterval = 20;
        private float healDrainRate = 0.20f;
        private float healDrainFloor = 0.5f;
        private int healDrainInterval = 20;
        private float emergencyHealRatio = 1.0f;
        private FullHpMode fullHpMode = FullHpMode.PAUSE;
        private float fullHpDecayRate = 0.05f;
        private boolean allowNeutralize = true;
        private float damageCapPerHit = 0.0f;
        private float blacklistCapPerHit = 0.0f;

        public Builder sanitizeEnabled(boolean sanitizeEnabled) {
            this.sanitizeEnabled = sanitizeEnabled;
            return this;
        }

        public Builder deferRatio(float deferRatio) {
            this.deferRatio = deferRatio;
            return this;
        }

        public Builder damageDrainRate(float damageDrainRate) {
            this.damageDrainRate = damageDrainRate;
            return this;
        }

        public Builder damageDrainFloor(float damageDrainFloor) {
            this.damageDrainFloor = damageDrainFloor;
            return this;
        }

        public Builder damageDrainInterval(int damageDrainInterval) {
            this.damageDrainInterval = damageDrainInterval;
            return this;
        }

        public Builder healDrainRate(float healDrainRate) {
            this.healDrainRate = healDrainRate;
            return this;
        }

        public Builder healDrainFloor(float healDrainFloor) {
            this.healDrainFloor = healDrainFloor;
            return this;
        }

        public Builder healDrainInterval(int healDrainInterval) {
            this.healDrainInterval = healDrainInterval;
            return this;
        }

        public Builder emergencyHealRatio(float emergencyHealRatio) {
            this.emergencyHealRatio = emergencyHealRatio;
            return this;
        }

        public Builder fullHpMode(FullHpMode fullHpMode) {
            this.fullHpMode = fullHpMode;
            return this;
        }

        public Builder fullHpDecayRate(float fullHpDecayRate) {
            this.fullHpDecayRate = fullHpDecayRate;
            return this;
        }

        public Builder allowNeutralize(boolean allowNeutralize) {
            this.allowNeutralize = allowNeutralize;
            return this;
        }

        public Builder damageCapPerHit(float damageCapPerHit) {
            this.damageCapPerHit = damageCapPerHit;
            return this;
        }

        public Builder blacklistCapPerHit(float blacklistCapPerHit) {
            this.blacklistCapPerHit = blacklistCapPerHit;
            return this;
        }

        public PoolPolicy build() {
            return new PoolPolicy(this);
        }
    }
}
