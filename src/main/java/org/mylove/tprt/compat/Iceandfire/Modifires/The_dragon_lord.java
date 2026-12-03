package org.mylove.tprt.compat.Iceandfire.Modifires;

import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.NotNull;
import org.mylove.tprt.registries.ModifierIds;
import org.mylove.tprt.utils.ModifierLEVEL;
import slimeknights.tconstruct.library.modifiers.ModifierEntry;
import slimeknights.tconstruct.library.modifiers.ModifierHooks;
import slimeknights.tconstruct.library.modifiers.hook.armor.EquipmentChangeModifierHook;
import slimeknights.tconstruct.library.modifiers.hook.armor.ModifyDamageModifierHook;
import slimeknights.tconstruct.library.modifiers.hook.interaction.InventoryTickModifierHook;
import slimeknights.tconstruct.library.modifiers.impl.NoLevelsModifier;
import slimeknights.tconstruct.library.modifiers.modules.technical.SlotInChargeModule;
import slimeknights.tconstruct.library.module.ModuleHookMap;
import slimeknights.tconstruct.library.tools.capability.TinkerDataCapability;
import slimeknights.tconstruct.library.tools.context.EquipmentChangeContext;
import slimeknights.tconstruct.library.tools.context.EquipmentContext;
import slimeknights.tconstruct.library.tools.nbt.IToolStackView;

public class The_dragon_lord extends NoLevelsModifier implements ModifyDamageModifierHook, InventoryTickModifierHook, EquipmentChangeModifierHook {
    public static final TinkerDataCapability.TinkerDataKey<SlotInChargeModule.SlotInCharge> SLOT_IN_CHARGE = TinkerDataCapability.TinkerDataKey.of(ModifierIds.The_dragon_lord);
    private static final String DRAGON_FLY_TAG = "tprt_dragon_lord_fly";

    @Override
    protected void registerHooks(ModuleHookMap.@NotNull Builder hookBuilder) {
        super.registerHooks(hookBuilder);
        hookBuilder.addHook(this, ModifierHooks.MODIFY_DAMAGE, ModifierHooks.INVENTORY_TICK, ModifierHooks.EQUIPMENT_CHANGE);
        hookBuilder.addModule(new SlotInChargeModule(SLOT_IN_CHARGE));
    }

    @Override
    public float modifyDamageTaken(@NotNull IToolStackView tool, @NotNull ModifierEntry modifier, EquipmentContext context, @NotNull EquipmentSlot slotType, DamageSource source, float amount, boolean isDirectDamage) {
        if (!SlotInChargeModule.isInCharge(context.getTinkerData(), SLOT_IN_CHARGE, slotType)) {
            return amount;
        }
        LivingEntity entity =context.getEntity();
        LivingEntity attacker =null;
        if(source.getEntity() instanceof LivingEntity){
            attacker = (LivingEntity) source.getEntity();
        }
        if(attacker != null) {
            float x = entity.getMaxHealth();
            if (x <= 150){
                float y = x/(x+150);
                return amount*(1-y);
            }
            if (x > 150){
                double lnx = Math.log(x);
                double log5x = Math.log(x)/Math.log(5);
                double log10x = Math.log10(x);
                float y = (float) (0.5f + 0.2*(lnx*log5x)/(log10x+2.55));
                if (y<=0.996){
                    return amount*(1-y);
                }
                if (y>0.996){
                    return (float) (amount*(1-0.996));
                }
            }
        }
        return amount;
    }

    @Override
    public void onInventoryTick(@NotNull IToolStackView tool, @NotNull ModifierEntry modifier, net.minecraft.world.level.@NotNull Level world, @NotNull LivingEntity entity, int itemSlot, boolean isSelected, boolean isCorrectSlot, @NotNull ItemStack stack) {
        if (!world.isClientSide && entity instanceof Player player) {
            int level = ModifierLEVEL.getTotalArmorModifierlevel(entity, ModifierIds.The_dragon_lord);
            if (level > 0 && entity.getMaxHealth() >= 100) {
                if (!player.getAbilities().mayfly) {
                    player.getAbilities().mayfly = true;
                    player.onUpdateAbilities();
                }
                player.getPersistentData().putBoolean(DRAGON_FLY_TAG, true);
            } else {
                revokeDragonFlightIfGranted(player);
            }
        }
    }

    @Override
    public void onUnequip(@NotNull IToolStackView tool, @NotNull ModifierEntry modifier, @NotNull EquipmentChangeContext context) {
        if (!context.getLevel().isClientSide && context.getEntity() instanceof Player player) {
            int remaining = ModifierLEVEL.getTotalArmorModifierlevel(player, ModifierIds.The_dragon_lord);
            if (remaining <= 0 || player.getMaxHealth() < 100) {
                revokeDragonFlightIfGranted(player);
            }
        }
    }

    private static void revokeDragonFlightIfGranted(Player player) {
        if (player.getPersistentData().getBoolean(DRAGON_FLY_TAG)) {
            player.getPersistentData().remove(DRAGON_FLY_TAG);
            if (!player.isCreative() && !player.isSpectator()) {
                player.getAbilities().mayfly = false;
                player.getAbilities().flying = false;
                player.onUpdateAbilities();
            }
        }
    }
}
