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
import slimeknights.tconstruct.library.tools.item.IModifiable;
import slimeknights.tconstruct.library.tools.nbt.ToolStack;
import top.theillusivec4.curios.api.SlotContext;
import top.theillusivec4.curios.api.event.CurioAttributeModifierEvent;
import top.theillusivec4.curios.api.event.CurioChangeEvent;

import java.util.List;

/**
 * Forge + CuriosApi event bridge that drives TPRT Curio modifier hooks
 * without requiring tinkercuriolib.
 */
@Mod.EventBusSubscriber(modid = Tprt.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class TprtCurioEvents {
    private TprtCurioEvents() {}

    @FunctionalInterface
    private interface CurioVisitor {
        void accept(SlotContext context, ItemStack stack, ToolStack tool, ModifierEntry entry);
    }

    private static void forEachCurioForMask(LivingEntity entity, int hookMask, CurioVisitor visitor) {
        if (entity == null || !entity.isAlive()) return;
        List<TprtEntityStateCache.CurioSlotRecord> slots = TprtEntityStateCache.getCurioSlotsForMask(entity, hookMask);
        if (slots.isEmpty()) return;

        for (int s = 0, size = slots.size(); s < size; s++) {
            TprtEntityStateCache.CurioSlotRecord rec = slots.get(s);
            if ((rec.hookMask & hookMask) == 0) continue;
            ItemStack stack = rec.stack;
            if (stack.isEmpty() || !(stack.getItem() instanceof IModifiable) || !ToolStack.isInitialized(stack)) {
                continue;
            }
            ToolStack tool = ToolStack.from(stack);
            if (tool.isBroken()) continue;
            SlotContext ctx = rec.slotContext;
            for (ModifierEntry entry : tool.getModifierList()) {
                visitor.accept(ctx, stack, tool, entry);
            }
        }
    }

    @SubscribeEvent
    public static void onCurioAttributes(CurioAttributeModifierEvent event) {
        SlotContext ctx = event.getSlotContext();
        if (ctx == null || ctx.cosmetic()) return;
        ItemStack stack = event.getItemStack();
        if (stack.isEmpty() || !(stack.getItem() instanceof IModifiable) || !ToolStack.isInitialized(stack)) return;
        ToolStack tool = ToolStack.from(stack);
        if (tool.isBroken()) return;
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
        if (!from.isEmpty() && from.getItem() instanceof IModifiable && ToolStack.isInitialized(from)) {
            ToolStack prevTool = ToolStack.from(from);
            for (ModifierEntry entry : prevTool.getModifierList()) {
                entry.getHook(TprtCurioHooks.CURIO_EQUIPMENT_CHANGE)
                        .onCurioUnequip(prevTool, entry, ctx, entity, event.getTo(), from);
            }
        }
        ItemStack to = event.getTo();
        if (!to.isEmpty() && to.getItem() instanceof IModifiable && ToolStack.isInitialized(to)) {
            ToolStack nextTool = ToolStack.from(to);
            for (ModifierEntry entry : nextTool.getModifierList()) {
                entry.getHook(TprtCurioHooks.CURIO_EQUIPMENT_CHANGE)
                        .onCurioEquip(nextTool, entry, ctx, entity, from, to);
            }
        }
    }

    @SubscribeEvent
    public static void onLivingTick(LivingEvent.LivingTickEvent event) {
        forEachCurioForMask(event.getEntity(), TprtEntityStateCache.CURIO_MASK_TICK, (ctx, stack, tool, entry) ->
                entry.getHook(TprtCurioHooks.CURIO_TICK)
                        .onCurioTick(tool, entry, ctx, event.getEntity(), stack));
    }

    @SubscribeEvent
    public static void onProjectileJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() || !(event.getEntity() instanceof Projectile proj)) return;
        if (!(proj.getOwner() instanceof LivingEntity shooter)) return;
        AbstractArrow arrow = proj instanceof AbstractArrow a ? a : null;
        forEachCurioForMask(shooter, TprtEntityStateCache.CURIO_MASK_PROJ_LAUNCH, (ctx, stack, tool, entry) ->
                entry.getHook(TprtCurioHooks.CURIO_PROJECTILE_LAUNCH)
                        .onCurioProjectileLaunch(tool, entry, shooter, proj, arrow, tool.getPersistentData()));
    }

    @SubscribeEvent
    public static void onLivingHurt(LivingHurtEvent event) {
        if (event.getSource().getDirectEntity() instanceof Projectile proj && proj.getOwner() instanceof LivingEntity shooter) {
            AbstractArrow arrow = proj instanceof AbstractArrow a ? a : null;
            float base = event.getAmount();
            float[] dmgBox = {base};
            forEachCurioForMask(shooter, TprtEntityStateCache.CURIO_MASK_PROJ_DAMAGE, (ctx, stack, tool, entry) ->
                    dmgBox[0] = entry.getHook(TprtCurioHooks.CURIO_PROJECTILE_DAMAGE)
                            .getProjectileDamage(tool.getPersistentData(), entry, tool.getModifiers(), proj, arrow, shooter, event.getEntity(), base, dmgBox[0]));
            event.setAmount(dmgBox[0]);
        }
        if (event.getSource().getEntity() instanceof LivingEntity attacker) {
            forEachCurioForMask(attacker, TprtEntityStateCache.CURIO_MASK_DMG_TARGET_PRE, (ctx, stack, tool, entry) ->
                    entry.getHook(TprtCurioHooks.CURIO_DAMAGE_TARGET_PRE)
                            .onDamageTargetPre(tool, entry, event, attacker, event.getEntity()));
        }
        forEachCurioForMask(event.getEntity(), TprtEntityStateCache.CURIO_MASK_TAKE_DMG_PRE, (ctx, stack, tool, entry) ->
                entry.getHook(TprtCurioHooks.CURIO_TAKE_DAMAGE_PRE)
                        .onCurioTakeDamagePre(tool, entry, event, event.getEntity(), event.getSource()));
    }

    @SubscribeEvent
    public static void onLivingDamage(LivingDamageEvent event) {
        if (event.getSource().getEntity() instanceof LivingEntity attacker) {
            forEachCurioForMask(attacker, TprtEntityStateCache.CURIO_MASK_DMG_TARGET_POST, (ctx, stack, tool, entry) ->
                    entry.getHook(TprtCurioHooks.CURIO_DAMAGE_TARGET_POST)
                            .onCurioDamageTargetPost(tool, entry, event, attacker, event.getEntity()));
        }
        forEachCurioForMask(event.getEntity(), TprtEntityStateCache.CURIO_MASK_TAKE_DMG_POST, (ctx, stack, tool, entry) ->
                entry.getHook(TprtCurioHooks.CURIO_TAKE_DAMAGE_POST)
                        .onCurioTakeDamagePost(tool, entry, event, event.getEntity(), event.getSource()));
    }

    @SubscribeEvent
    public static void onLivingHeal(LivingHealEvent event) {
        forEachCurioForMask(event.getEntity(), TprtEntityStateCache.CURIO_MASK_TAKE_HEAL, (ctx, stack, tool, entry) ->
                entry.getHook(TprtCurioHooks.CURIO_TAKE_HEAL)
                        .onCurioTakeHeal(tool, entry, event, event.getEntity()));
    }

    @SubscribeEvent
    public static void onLootingLevel(LootingLevelEvent event) {
        if (event.getDamageSource() == null || !(event.getDamageSource().getEntity() instanceof LivingEntity attacker)) return;
        int[] bonus = {0};
        forEachCurioForMask(attacker, TprtEntityStateCache.CURIO_MASK_LOOTING, (ctx, stack, tool, entry) ->
                bonus[0] += entry.getHook(TprtCurioHooks.CURIO_LOOTING)
                        .onCurioUpdateLooting(tool, entry, ctx, event.getDamageSource(), event.getEntity(), stack, event.getLootingLevel()));
        if (bonus[0] > 0) {
            event.setLootingLevel(event.getLootingLevel() + bonus[0]);
        }
    }
}
