package org.mylove.tprt.Modifiers.armor;

import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.mylove.tprt.hooks.PoolModifierHook;
import org.mylove.tprt.hooks.TprtHooks;
import org.mylove.tprt.pool.EntityPoolManager;
import org.mylove.tprt.pool.PoolBackend;
import org.mylove.tprt.pool.PoolSyncData;
import slimeknights.mantle.client.TooltipKey;
import slimeknights.tconstruct.library.modifiers.Modifier;
import slimeknights.tconstruct.library.modifiers.ModifierEntry;
import slimeknights.tconstruct.library.modifiers.ModifierHooks;
import slimeknights.tconstruct.library.modifiers.hook.display.TooltipModifierHook;
import slimeknights.tconstruct.library.module.ModuleHookMap;
import slimeknights.tconstruct.library.tools.nbt.IToolStackView;

import java.util.List;

/**
 * Armor defense modifier ("余震缓释 / Damage Buffer"):
 * Enables damage source sanitization & bypass guards, defers 15% per level (up to 75%)
 * of incoming damage into the Damage Pool, and slows pool drain as total level grows.
 */
public class DamageBufferModifier extends Modifier implements PoolModifierHook, TooltipModifierHook {

    public static final float DEFER_PER_LEVEL = 0.15f;
    public static final float MAX_DEFER_RATIO = 0.75f;
    public static final float BASE_DRAIN_RATE = 0.20f;
    public static final float DRAIN_REDUCTION_PER_LEVEL = 0.015f;
    public static final float MIN_DRAIN_RATE = 0.10f;

    @Override
    protected void registerHooks(ModuleHookMap.@NotNull Builder hookBuilder) {
        super.registerHooks(hookBuilder);
        hookBuilder.addHook(this, TprtHooks.POOL_HOOK, ModifierHooks.TOOLTIP);
    }

    @Override
    public void contributePoolPolicy(
            IToolStackView tool,
            ModifierEntry modifier,
            LivingEntity entity,
            PoolAggregationContext context
    ) {
        int lvl = Math.max(1, modifier.getLevel());
        context.hasPoolModifier = true;
        context.sanitizeEnabled = true;
        context.deferRatio = Math.min(MAX_DEFER_RATIO, context.deferRatio + DEFER_PER_LEVEL * lvl);

        float pieceDrain = Math.max(MIN_DRAIN_RATE, BASE_DRAIN_RATE - DRAIN_REDUCTION_PER_LEVEL * lvl);
        context.damageDrainRate = Math.min(context.damageDrainRate, pieceDrain);
    }

    @Override
    public void addTooltip(
            @NotNull IToolStackView tool,
            @NotNull ModifierEntry modifier,
            @Nullable Player player,
            @NotNull List<Component> tooltip,
            @NotNull TooltipKey tooltipKey,
            net.minecraft.world.item.@NotNull TooltipFlag tooltipFlag
    ) {
        int lvl = Math.max(1, modifier.getLevel());
        float deferPct = Math.min(MAX_DEFER_RATIO, DEFER_PER_LEVEL * lvl) * 100.0f;
        tooltip.add(Component.translatable("tooltip.tprt.damage_buffer.defer", String.format("%.0f", deferPct)));

        if (player != null) {
            float dmgPool = player.level().isClientSide
                    ? PoolSyncData.getClient().damagePool()
                    : getServerPool(player).damagePool();
            if (dmgPool > 0.05f) {
                tooltip.add(Component.translatable("tooltip.tprt.damage_buffer.pool", String.format("%.1f", dmgPool)));
            }
        }
    }

    private static PoolBackend.PoolLevels getServerPool(Player player) {
        return EntityPoolManager.getPools(player);
    }
}
