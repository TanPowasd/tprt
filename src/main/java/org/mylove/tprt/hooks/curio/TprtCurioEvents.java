package org.mylove.tprt.hooks.curio;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.event.entity.living.LivingHealEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.living.LootingLevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.mylove.tprt.Tprt;
import org.mylove.tprt.perf.cache.TprtEntityStateCache;
import slimeknights.tconstruct.library.modifiers.ModifierEntry;
import slimeknights.tconstruct.library.tools.nbt.ToolStack;
import top.theillusivec4.curios.api.SlotContext;
import top.theillusivec4.curios.api.event.CurioAttributeModifierEvent;
import top.theillusivec4.curios.api.event.CurioChangeEvent;

/**
 * Forge + CuriosApi event bridge that drives TPRT Curio modifier hooks
 * without requiring tinkercuriolib.
 */
@Mod.EventBusSubscriber(modid = Tprt.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class TprtCurioEvents {
    private TprtCurioEvents() {}

    @SubscribeEvent
    public static void onCurioAttributes(CurioAttributeModifierEvent event) {
        SlotContext ctx = event.getSlotContext();
        if (ctx == null || ctx.cosmetic()) return;
        ItemStack stack = event.getItemStack();
        ToolStack tool = CurioDispatch.active(stack);
        if (tool == null) return;
        for (ModifierEntry entry : tool.getModifierList()) {
            entry.getHook(TprtCurioHooks.CURIO_ATTRIBUTE)
                    .modifyCurioAttribute(tool, entry, ctx, event.getUuid(), event::addModifier);
        }
    }

    @SubscribeEvent
    public static void onCurioChange(CurioChangeEvent event) {
        LivingEntity entity = event.getEntity();
        if (entity == null) return;
        SlotContext ctx = new SlotContext(event.getIdentifier(), entity, event.getSlotIndex(), false, true);
        ItemStack from = event.getFrom();
        ToolStack prevTool = CurioDispatch.initialized(from);
        if (prevTool != null) {
            for (ModifierEntry entry : prevTool.getModifierList()) {
                entry.getHook(TprtCurioHooks.CURIO_EQUIPMENT_CHANGE)
                        .onCurioUnequip(prevTool, entry, ctx, entity, event.getTo(), from);
            }
        }
        ItemStack to = event.getTo();
        ToolStack nextTool = CurioDispatch.initialized(to);
        if (nextTool != null) {
            for (ModifierEntry entry : nextTool.getModifierList()) {
                entry.getHook(TprtCurioHooks.CURIO_EQUIPMENT_CHANGE)
                        .onCurioEquip(nextTool, entry, ctx, entity, from, to);
            }
        }
    }

    @SubscribeEvent
    public static void onLivingTick(LivingEvent.LivingTickEvent event) {
        CurioDispatch.forEach(event.getEntity(), TprtEntityStateCache.CURIO_MASK_TICK, (ctx, stack, tool, entry) ->
                entry.getHook(TprtCurioHooks.CURIO_TICK)
                        .onCurioTick(tool, entry, ctx, event.getEntity(), stack));
    }

    @SubscribeEvent
    public static void onProjectileJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() || !(event.getEntity() instanceof Projectile proj)) return;
        if (!(proj.getOwner() instanceof LivingEntity shooter)) return;
        AbstractArrow arrow = proj instanceof AbstractArrow a ? a : null;
        CurioDispatch.forEach(shooter, TprtEntityStateCache.CURIO_MASK_PROJ_LAUNCH, (ctx, stack, tool, entry) ->
                entry.getHook(TprtCurioHooks.CURIO_PROJECTILE_LAUNCH)
                        .onCurioProjectileLaunch(tool, entry, shooter, proj, arrow, tool.getPersistentData()));
    }

    @SubscribeEvent
    public static void onLivingHurt(LivingHurtEvent event) {
        CurioCombat.beforeDamage(event);
    }

    @SubscribeEvent
    public static void onLivingDamage(LivingDamageEvent event) {
        CurioCombat.afterDamage(event);
    }

    @SubscribeEvent
    public static void onLivingHeal(LivingHealEvent event) {
        CurioDispatch.forEach(event.getEntity(), TprtEntityStateCache.CURIO_MASK_TAKE_HEAL, (ctx, stack, tool, entry) ->
                entry.getHook(TprtCurioHooks.CURIO_TAKE_HEAL)
                        .onCurioTakeHeal(tool, entry, event, event.getEntity()));
    }

    @SubscribeEvent
    public static void onLootingLevel(LootingLevelEvent event) {
        if (event.getDamageSource() == null || !(event.getDamageSource().getEntity() instanceof LivingEntity attacker)) return;
        int[] bonus = {0};
        CurioDispatch.forEach(attacker, TprtEntityStateCache.CURIO_MASK_LOOTING, (ctx, stack, tool, entry) ->
                bonus[0] += entry.getHook(TprtCurioHooks.CURIO_LOOTING)
                        .onCurioUpdateLooting(tool, entry, ctx, event.getDamageSource(), event.getEntity(), stack, event.getLootingLevel()));
        if (bonus[0] > 0) {
            event.setLootingLevel(event.getLootingLevel() + bonus[0]);
        }
    }
}
