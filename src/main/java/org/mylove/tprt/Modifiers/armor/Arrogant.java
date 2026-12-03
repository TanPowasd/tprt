package org.mylove.tprt.Modifiers.armor;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import org.jetbrains.annotations.NotNull;
import org.mylove.tprt.common.modifier.TprtAllInOneModifier;
import org.mylove.tprt.registries.ModifierIds;
import slimeknights.tconstruct.library.modifiers.ModifierEntry;
import slimeknights.tconstruct.library.modifiers.modules.technical.SlotInChargeModule;
import slimeknights.tconstruct.library.module.ModuleHookMap;
import slimeknights.tconstruct.library.tools.capability.TinkerDataCapability;
import slimeknights.tconstruct.library.tools.context.EquipmentContext;
import slimeknights.tconstruct.library.tools.nbt.IToolStackView;

public class Arrogant extends TprtAllInOneModifier {
    public static final TinkerDataCapability.TinkerDataKey<SlotInChargeModule.SlotInCharge> SLOT_IN_CHARGE = TinkerDataCapability.TinkerDataKey.of(ModifierIds.Arrogant);

    @Override
    protected void registerFallbackHooks(ModuleHookMap.@NotNull Builder builder) {
        builder.addModule(new SlotInChargeModule(SLOT_IN_CHARGE));
    }

    public float modifyDamageTaken(@NotNull IToolStackView tool, @NotNull ModifierEntry modifier,
            EquipmentContext context, @NotNull EquipmentSlot slotType, DamageSource source,
            float amount, boolean isDirectDamage) {
        if (!SlotInChargeModule.isInCharge(context.getTinkerData(), SLOT_IN_CHARGE, slotType)) return amount;
        int level = Math.max(0, Math.min(5,
                SlotInChargeModule.getLevel(context.getTinkerData(), SLOT_IN_CHARGE, slotType)));
        LivingEntity entity = context.getEntity();
        float health = entity.getHealth();
        float maxHealth = entity.getMaxHealth();
        float reduction = health >= maxHealth ? 0.08F : health >= maxHealth * 0.5F ? 0.06F : 0.03F;
        return amount * (1.0F - reduction * level);
    }
}
