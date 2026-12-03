package org.mylove.tprt.pool;

import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.eventbus.api.Cancelable;
import net.minecraftforge.eventbus.api.Event;

/**
 * Forge lifecycle events emitted by {@link EntityPoolManager} so non-Tinkers mechanics,
 * curios, potions, or compat modules can observe and customize pool behavior.
 */
public final class PoolEvents {

    private PoolEvents() {
    }

    /**
     * Fired after the backend evaluates incoming damage for a protected entity.
     * Cancelable: canceling blocks the original hit completely.
     */
    @Cancelable
    public static final class DamageInterceptEvent extends Event {
        private final LivingEntity entity;
        private final DamageSource source;
        private final PoolBackend.DamageOutcome outcome;

        public DamageInterceptEvent(LivingEntity entity, DamageSource source, PoolBackend.DamageOutcome outcome) {
            this.entity = entity;
            this.source = source;
            this.outcome = outcome;
        }

        public LivingEntity getEntity() {
            return entity;
        }

        public DamageSource getSource() {
            return source;
        }

        public PoolBackend.DamageOutcome getOutcome() {
            return outcome;
        }
    }

    /** Fired when the Damage Pool and Recovery Pool neutralize a non-zero amount 1:1. */
    public static final class PoolNeutralizedEvent extends Event {
        private final LivingEntity entity;
        private final float neutralizedAmount;
        private final float remainingDamagePool;
        private final float remainingHealPool;

        public PoolNeutralizedEvent(
                LivingEntity entity,
                float neutralizedAmount,
                float remainingDamagePool,
                float remainingHealPool
        ) {
            this.entity = entity;
            this.neutralizedAmount = neutralizedAmount;
            this.remainingDamagePool = remainingDamagePool;
            this.remainingHealPool = remainingHealPool;
        }

        public LivingEntity getEntity() {
            return entity;
        }

        public float getNeutralizedAmount() {
            return neutralizedAmount;
        }

        public float getRemainingDamagePool() {
            return remainingDamagePool;
        }

        public float getRemainingHealPool() {
            return remainingHealPool;
        }
    }

    /** Fired during batch tick when an entity drains from either pool. */
    public static final class PoolDrainEvent extends Event {
        private final LivingEntity entity;
        private final float damageDrained;
        private final float healDrained;

        public PoolDrainEvent(LivingEntity entity, float damageDrained, float healDrained) {
            this.entity = entity;
            this.damageDrained = damageDrained;
            this.healDrained = healDrained;
        }

        public LivingEntity getEntity() {
            return entity;
        }

        public float getDamageDrained() {
            return damageDrained;
        }

        public float getHealDrained() {
            return healDrained;
        }
    }
}
