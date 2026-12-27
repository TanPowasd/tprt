package org.mylove.tprt.Modifiers.re;

import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;
import org.mylove.tprt.registries.ModifierIds;
import slimeknights.tconstruct.library.modifiers.ModifierEntry;
import slimeknights.tconstruct.library.modifiers.ModifierId;
import slimeknights.tconstruct.library.tools.item.IModifiable;
import slimeknights.tconstruct.library.tools.nbt.ToolStack;

/** Presence queries only. Hooks and level calculations still use the full ToolStack. */
enum ChthollyCarrier {
    CHARM(ModifierIds.happiest_girl_in_the_world),
    ELEGY(ModifierIds.elegy_of_world_end),
    SUNSET(ModifierIds.even_as_the_sun_sets);

    private final String name;

    ChthollyCarrier(ModifierId id) {
        name = id.toString();
    }

    boolean isPresentOn(ItemStack stack) {
        if (stack.isEmpty() || !(stack.getItem() instanceof IModifiable) || !ToolStack.isInitialized(stack)
                || ToolStack.from(stack).isBroken()) {
            return false;
        }
        // Read the live list even within one tick. A slot or tag reference can outlive an in-place edit.
        var tag = stack.getTag();
        if (tag == null || !(tag.get(ToolStack.TAG_MODIFIERS) instanceof ListTag entries)
                || entries.getElementType() != Tag.TAG_COMPOUND) {
            return false;
        }
        // All three IDs require the explicit tprt namespace. Let TConstruct validate matching entries,
        // including incremental upgrades. An invalid duplicate must not hide a later positive level.
        for (int i = 0; i < entries.size(); i++) {
            var entry = entries.getCompound(i);
            if (name.equals(entry.getString(ModifierEntry.TAG_MODIFIER))
                    && ModifierEntry.readFromNBT(entry).getLevel() > 0) {
                return true;
            }
        }
        return false;
    }
}
