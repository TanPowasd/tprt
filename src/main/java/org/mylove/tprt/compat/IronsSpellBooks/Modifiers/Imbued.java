package org.mylove.tprt.compat.IronsSpellBooks.Modifiers;

import io.redspace.ironsspellbooks.api.spells.ISpellContainer;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.NotNull;
import org.mylove.tprt.common.modifier.TprtAllInOneModifier;
import slimeknights.tconstruct.library.modifiers.ModifierEntry;
import slimeknights.tconstruct.library.tools.context.EquipmentChangeContext;
import slimeknights.tconstruct.library.tools.item.armor.ModifiableArmorItem;
import slimeknights.tconstruct.library.tools.nbt.IToolStackView;

public class Imbued extends TprtAllInOneModifier {

    @Override
    public boolean isNoLevels() {
        return true;
    }

    public void onEquip(@NotNull IToolStackView tool, @NotNull ModifierEntry modifier, EquipmentChangeContext context) {
        ItemStack item = context.getReplacement();
        if (!ISpellContainer.isSpellContainer(item)) {
            var container = ISpellContainer.create(modifier.getLevel(), true, item.getItem() instanceof ModifiableArmorItem);
            ISpellContainer.set(item, container);
        }
    }
}
