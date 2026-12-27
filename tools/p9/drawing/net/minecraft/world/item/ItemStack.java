package net.minecraft.world.item;

/** Only loaded by p9DrawingTest. GuiGraphics never accesses this sentinel when recording HUD labels. */
public final class ItemStack {
    public static final ItemStack EMPTY = new ItemStack();

    private ItemStack() {}
}
