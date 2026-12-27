package org.mylove.tprt.pool;

import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.mylove.tprt.hooks.PoolModifierHook;
import org.mylove.tprt.hooks.TprtHooks;
import org.mylove.tprt.perf.cache.TprtEntityStateCache;
import slimeknights.tconstruct.library.modifiers.ModifierEntry;
import slimeknights.tconstruct.library.tools.item.IModifiable;
import slimeknights.tconstruct.library.tools.nbt.ToolStack;

/** Fold equipment hooks in their original order. Refresh and backend writes belong to EntityPoolManager. */
final class PoolPolicyCollector {
    private PoolPolicyCollector() {}

    private static final EquipmentSlot[] POLICY_SLOTS = {
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET,
            EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND
    };

    static PoolModifierHook.PoolAggregationContext collect(LivingEntity entity) {
        var ctx = new PoolModifierHook.PoolAggregationContext();
        for (EquipmentSlot slot : POLICY_SLOTS) {
            contribute(entity, entity.getItemBySlot(slot), ctx);
        }

        var curioSlots = TprtEntityStateCache.getCurioSlots(entity, false);
        for (int i = 0, size = curioSlots.size(); i < size; i++) {
            var rec = curioSlots.get(i);
            if (!rec.isCosmetic) contribute(entity, rec.stack, ctx);
        }

        boolean isPlayer = entity instanceof Player;
        if (!ctx.hasPoolModifier && isPlayer && PoolConfig.isGlobalSanitizeForPlayers()) {
            ctx.sanitizeEnabled = true;
            ctx.deferRatio = PoolConfig.getGlobalDefaultDeferRatio();
        }
        if (ctx.blacklistCapPerHit <= 0.0f) {
            ctx.blacklistCapPerHit = PoolConfig.getDefaultBlacklistCap();
        }
        return ctx;
    }

    private static void contribute(LivingEntity entity, ItemStack stack, PoolModifierHook.PoolAggregationContext ctx) {
        if (stack.isEmpty() || !(stack.getItem() instanceof IModifiable) || !ToolStack.isInitialized(stack)) {
            return;
        }
        ToolStack tool = ToolStack.from(stack);
        if (tool.isBroken()) {
            return;
        }
        for (ModifierEntry mod : tool.getModifierList()) {
            mod.getHook(TprtHooks.POOL_HOOK).contributePoolPolicy(tool, mod, entity, ctx);
        }
    }
}
