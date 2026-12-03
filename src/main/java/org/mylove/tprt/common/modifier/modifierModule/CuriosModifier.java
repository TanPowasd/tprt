package org.mylove.tprt.common.modifier.modifierModule;

import net.minecraft.network.chat.Component;
import net.minecraft.server.packs.PackType;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingHealEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.mylove.tprt.hooks.curio.TprtCurioHooks;
import slimeknights.tconstruct.library.modifiers.Modifier;
import slimeknights.tconstruct.library.modifiers.ModifierEntry;
import slimeknights.tconstruct.library.module.ModuleHookMap;
import slimeknights.tconstruct.library.tools.nbt.IToolStackView;
import slimeknights.tconstruct.library.tools.nbt.ModDataNBT;
import slimeknights.tconstruct.library.tools.nbt.ModifierNBT;
import top.theillusivec4.curios.api.SlotContext;

import java.util.UUID;
import java.util.function.BiConsumer;

public abstract class CuriosModifier extends Modifier implements
        TprtCurioHooks.CurioFortuneModifierHook,
        TprtCurioHooks.CurioEquipmentChangeModifierHook,
        TprtCurioHooks.CurioInventoryTickModifierHook,
        TprtCurioHooks.CurioLootingModifierHook,
        TprtCurioHooks.CurioAttributeModifierHook,
        TprtCurioHooks.CurioTakeHealModifierHook,
        TprtCurioHooks.CurioTakeDamagePreModifierHook,
        TprtCurioHooks.CurioTakeDamagePostModifierHook,
        TprtCurioHooks.CurioProjectileLaunchModifierHook,
        TprtCurioHooks.CurioDamageTargetPreModifierHook,
        TprtCurioHooks.CurioDamageTargetPostModifierHook,
        TprtCurioHooks.CurioProjectileDamageModifierHook {

    @Override
    protected void registerHooks(ModuleHookMap.@NotNull Builder builder) {
        super.registerHooks(builder);
        builder.addHook(this,
                TprtCurioHooks.CURIO_FORTUNE,
                TprtCurioHooks.CURIO_EQUIPMENT_CHANGE,
                TprtCurioHooks.CURIO_TICK,
                TprtCurioHooks.CURIO_LOOTING,
                TprtCurioHooks.CURIO_ATTRIBUTE,
                TprtCurioHooks.CURIO_TAKE_HEAL,
                TprtCurioHooks.CURIO_TAKE_DAMAGE_PRE,
                TprtCurioHooks.CURIO_TAKE_DAMAGE_POST,
                TprtCurioHooks.CURIO_PROJECTILE_LAUNCH,
                TprtCurioHooks.CURIO_DAMAGE_TARGET_PRE,
                TprtCurioHooks.CURIO_DAMAGE_TARGET_POST,
                TprtCurioHooks.CURIO_PROJECTILE_DAMAGE);
    }

    public boolean isNoLevels() {
        return false;
    }

    @Override
    public int getPriority() {
        return 100;
    }

    @Override
    public @NotNull Component getDisplayName(int level) {
        return this.isNoLevels() ? super.getDisplayName() : super.getDisplayName(level);
    }

    @Override
    public void onCurioEquip(IToolStackView curio, ModifierEntry entry, SlotContext context, LivingEntity entity, ItemStack prevStack, ItemStack stack) {
    }

    @Override
    public void onCurioTick(IToolStackView curio, ModifierEntry entry, SlotContext context, LivingEntity entity, ItemStack stack) {
    }

    @Override
    public int onCurioUpdateFortune(IToolStackView iToolStackView, ModifierEntry modifierEntry, SlotContext slotContext, LootContext lootContext, ItemStack itemStack, int i) {
        return 0;
    }

    @Override
    public void onCurioUnequip(IToolStackView curio, ModifierEntry entry, SlotContext context, LivingEntity entity, ItemStack newStack, ItemStack stack) {
    }

    @Override
    public int onCurioUpdateLooting(IToolStackView iToolStackView, ModifierEntry modifierEntry, SlotContext slotContext, DamageSource damageSource, LivingEntity livingEntity, ItemStack itemStack, int i) {
        return 0;
    }

    @Override
    public void modifyCurioAttribute(IToolStackView curio, ModifierEntry entry, SlotContext context, UUID uuid, BiConsumer<Attribute, AttributeModifier> consumer) {
    }

    @Override
    public void onCurioTakeHeal(IToolStackView curio, ModifierEntry entry, LivingHealEvent event, LivingEntity entity) {
    }

    public void onCurioBreakSpeed(IToolStackView curio, ModifierEntry entry, PlayerEvent.BreakSpeed event, Player player) {
    }

    @Override
    public void onCurioDamageTargetPost(IToolStackView curio, ModifierEntry entry, LivingDamageEvent event, LivingEntity attacker, LivingEntity target) {
    }

    @Override
    public void onCurioProjectileLaunch(IToolStackView curio, ModifierEntry entry, LivingEntity shooter, Projectile projectile, @Nullable AbstractArrow arrow, ModDataNBT persistentData) {
    }

    @Override
    public float getProjectileDamage(ModDataNBT persistentData, ModifierEntry entry, ModifierNBT modifiers, @NotNull Projectile projectile, @Nullable AbstractArrow arrow, @Nullable LivingEntity attacker, @NotNull Entity target, float baseDamage, float damage) {
        return damage;
    }

    @Override
    public void onCurioTakeDamagePost(IToolStackView curio, ModifierEntry entry, LivingDamageEvent event, LivingEntity entity, DamageSource source) {
    }

    public void onCurioToKillTarget(IToolStackView curio, ModifierEntry entry, LivingDeathEvent event, LivingEntity attacker, LivingEntity target) {
    }

    @Override
    public void onCurioTakeDamagePre(IToolStackView curio, ModifierEntry entry, LivingHurtEvent event, LivingEntity entity, DamageSource source) {
    }

    @Override
    public void onDamageTargetPre(IToolStackView curio, ModifierEntry entry, LivingHurtEvent event, LivingEntity attacker, LivingEntity target) {
    }

    @Override
    public void clearCache(@NotNull PackType packType) {
        super.clearCache(packType);
    }
}
