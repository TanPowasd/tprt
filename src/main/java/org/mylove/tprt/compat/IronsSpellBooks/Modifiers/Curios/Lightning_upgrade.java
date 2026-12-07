package org.mylove.tprt.compat.IronsSpellBooks.Modifiers.Curios;

import io.redspace.ironsspellbooks.api.item.curios.AffinityData;
import io.redspace.ironsspellbooks.api.registry.SpellRegistry;
import io.redspace.ironsspellbooks.api.spells.AbstractSpell;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.mylove.tprt.common.modifier.modifierModule.CuriosModifier;
import slimeknights.tconstruct.library.modifiers.ModifierEntry;
import slimeknights.tconstruct.library.tools.nbt.IToolStackView;
import top.theillusivec4.curios.api.SlotContext;


public class Lightning_upgrade extends CuriosModifier {
    @Override
    public void onCurioTick(IToolStackView curio, ModifierEntry entry, SlotContext context, LivingEntity entity, ItemStack stack) {
        if (entity == null || entity.level().isClientSide) return;
        org.mylove.tprt.compat.IronsSpellBooks.SpellUpgradeTagGuard.stripEmptyUpgradeData(stack);
        // Only write when the stored affinity actually differs; never recreate NBT every tick.
        AffinityData current = AffinityData.getAffinityData(stack);
        AbstractSpell charge = SpellRegistry.CHARGE_SPELL.get();
        int target = entry.getLevel();
        if (current != null && current.hasBonusFor(charge) && current.getBonusFor(charge) == target
                && current.affinityData().size() == 1) {
            return;
        }
        AffinityData.setAffinityData(stack, charge, target);
    }
}
