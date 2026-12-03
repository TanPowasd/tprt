package org.mylove.tprt.hooks;

import net.minecraft.world.entity.LivingEntity;
import org.mylove.tprt.pool.PoolPolicy;
import slimeknights.tconstruct.library.modifiers.ModifierEntry;
import slimeknights.tconstruct.library.tools.nbt.IToolStackView;

import java.util.Collection;

/**
 * Tinkers' Construct hook allowing armor, held tools, and Curios modifiers to configure
 * an entity's Damage Pool & Recovery Pool policy and heal routing behavior.
 */
public interface PoolModifierHook {

    /**
     * Mutable aggregation context passed across all active {@link PoolModifierHook} instances
     * on an entity to build its effective {@link PoolPolicy} and healing routing ratios.
     */
    final class PoolAggregationContext {
        public boolean sanitizeEnabled;
        public float deferRatio;
        public float damageDrainRate = 0.20f;
        public float damageDrainFloor = 1.0f;
        public int damageDrainInterval = 20;
        public float healDrainRate = 0.20f;
        public float healDrainFloor = 0.5f;
        public int healDrainInterval = 20;
        public float emergencyHealRatio = 0.0f;
        public PoolPolicy.FullHpMode fullHpMode = PoolPolicy.FullHpMode.PAUSE;
        public float fullHpDecayRate = 0.05f;
        public boolean allowNeutralize = true;
        public float damageCapPerHit = 0.0f;
        public float blacklistCapPerHit = 0.0f;

        public float directHealToPoolRatio = 0.0f;
        public float overflowHealToPoolRatio = 0.0f;
        public boolean hasPoolModifier = false;

        public PoolPolicy toPolicy() {
            return PoolPolicy.builder()
                    .sanitizeEnabled(sanitizeEnabled)
                    .deferRatio(Math.min(0.85f, Math.max(0.0f, deferRatio)))
                    .damageDrainRate(damageDrainRate)
                    .damageDrainFloor(damageDrainFloor)
                    .damageDrainInterval(damageDrainInterval)
                    .healDrainRate(healDrainRate)
                    .healDrainFloor(healDrainFloor)
                    .healDrainInterval(healDrainInterval)
                    .emergencyHealRatio(Math.min(1.0f, Math.max(0.0f, emergencyHealRatio)))
                    .fullHpMode(fullHpMode)
                    .fullHpDecayRate(fullHpDecayRate)
                    .allowNeutralize(allowNeutralize)
                    .damageCapPerHit(damageCapPerHit)
                    .blacklistCapPerHit(blacklistCapPerHit)
                    .build();
        }
    }

    default void contributePoolPolicy(
            IToolStackView tool,
            ModifierEntry modifier,
            LivingEntity entity,
            PoolAggregationContext context
    ) {
    }

    record AllMerge(Collection<PoolModifierHook> modules) implements PoolModifierHook {
        @Override
        public void contributePoolPolicy(
                IToolStackView tool,
                ModifierEntry modifier,
                LivingEntity entity,
                PoolAggregationContext context
        ) {
            for (PoolModifierHook module : modules) {
                module.contributePoolPolicy(tool, modifier, entity, context);
            }
        }
    }
}
