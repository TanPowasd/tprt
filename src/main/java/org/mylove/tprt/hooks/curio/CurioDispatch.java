package org.mylove.tprt.hooks.curio;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import org.mylove.tprt.perf.cache.TprtEntityStateCache;
import slimeknights.tconstruct.library.modifiers.ModifierEntry;
import slimeknights.tconstruct.library.tools.item.IModifiable;
import slimeknights.tconstruct.library.tools.nbt.ToolStack;
import top.theillusivec4.curios.api.SlotContext;

import java.util.List;

/** A slot's cached mask selects the slot, not individual modifiers. Recheck live tool state on each visit. */
final class CurioDispatch {
    private CurioDispatch() {}

    // Equip/unequip must still see initialized broken items so they can clean up the previous state.
    @Nullable
    static ToolStack initialized(ItemStack stack) {
        if (stack.isEmpty() || !(stack.getItem() instanceof IModifiable) || !ToolStack.isInitialized(stack)) {
            return null;
        }
        return ToolStack.from(stack);
    }

    @Nullable
    static ToolStack active(ItemStack stack) {
        ToolStack tool = initialized(stack);
        return tool == null || tool.isBroken() ? null : tool;
    }

    @FunctionalInterface
    interface CurioVisitor {
        void accept(SlotContext context, ItemStack stack, ToolStack tool, ModifierEntry entry);
    }

    static void forEach(LivingEntity entity, int hookMask, CurioVisitor visitor) {
        if (entity == null || !entity.isAlive()) return;
        List<TprtEntityStateCache.CurioSlotRecord> slots = TprtEntityStateCache.getCurioSlotsForMask(entity, hookMask);
        if (slots.isEmpty()) return;

        for (int s = 0, size = slots.size(); s < size; s++) {
            TprtEntityStateCache.CurioSlotRecord rec = slots.get(s);
            if ((rec.hookMask & hookMask) == 0) continue;
            ItemStack stack = rec.stack;
            ToolStack tool = active(stack);
            if (tool == null) continue;
            SlotContext ctx = rec.slotContext;
            for (ModifierEntry entry : tool.getModifierList()) {
                visitor.accept(ctx, stack, tool, entry);
            }
        }
    }
}
