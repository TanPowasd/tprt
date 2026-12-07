package org.mylove.tprt.compat.IronsSpellBooks;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;

/**
 * Irons' decoding of {@code irons_spellbooks:upgrade_data} throws when the compound is empty
 * ({@code BaseMapCodec} yields {@code Optional.of(null)} on an empty map). Some mods write that
 * empty tag onto curios that never used an upgrade orb, which crashes Curios' attribute pass.
 *
 * <p>An empty upgrade compound carries no information, so dropping it is lossless. Only called
 * for our own curios/tools; we never write the tag ourselves.
 */
public final class SpellUpgradeTagGuard {
    private static final String UPGRADE_DATA = "irons_spellbooks:upgrade_data";

    private SpellUpgradeTagGuard() {
    }

    /** Removes the tag only when it is present and structurally empty. */
    public static void stripEmptyUpgradeData(ItemStack stack) {
        if (stack.isEmpty()) return;
        CompoundTag tag = stack.getTag();
        if (tag == null || !tag.contains(UPGRADE_DATA, Tag.TAG_COMPOUND)) return;
        CompoundTag data = tag.getCompound(UPGRADE_DATA);
        if (data.isEmpty()) tag.remove(UPGRADE_DATA);
        if (tag.isEmpty()) stack.setTag(null);
    }
}
