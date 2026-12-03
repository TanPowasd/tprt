package org.mylove.tprt.compat.IronsSpellBooks.hooks;

import io.redspace.ironsspellbooks.api.events.ModifySpellLevelEvent;
import io.redspace.ironsspellbooks.api.events.SpellPreCastEvent;
import io.redspace.ironsspellbooks.api.util.Utils;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import slimeknights.tconstruct.library.modifiers.ModifierEntry;
import slimeknights.tconstruct.library.tools.item.IModifiable;
import slimeknights.tconstruct.library.tools.nbt.ToolStack;
import top.theillusivec4.curios.api.CuriosApi;
import top.theillusivec4.curios.api.type.inventory.ICurioStacksHandler;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/** Registered on the Forge bus only when Iron's Spellbooks is loaded. */
public final class TprtIssEvents {
    private TprtIssEvents() {}

    private static List<ItemStack> collectModifiableCasterGear(LivingEntity entity) {
        if (entity == null) return List.of();
        List<ItemStack> list = new ArrayList<>();
        Set<ItemStack> seen = Collections.newSetFromMap(new IdentityHashMap<>());

        if (entity instanceof Player player) {
            ItemStack book = Utils.getPlayerSpellbookStack(player);
            if (book != null && !book.isEmpty() && book.getItem() instanceof IModifiable && ToolStack.isInitialized(book) && seen.add(book)) {
                list.add(book);
            }
        }
        ItemStack main = entity.getMainHandItem();
        if (!main.isEmpty() && main.getItem() instanceof IModifiable && ToolStack.isInitialized(main) && seen.add(main)) {
            list.add(main);
        }
        ItemStack off = entity.getOffhandItem();
        if (!off.isEmpty() && off.getItem() instanceof IModifiable && ToolStack.isInitialized(off) && seen.add(off)) {
            list.add(off);
        }
        CuriosApi.getCuriosInventory(entity).ifPresent(handler -> {
            for (ICurioStacksHandler slot : handler.getCurios().values()) {
                for (int i = 0; i < slot.getSlots(); i++) {
                    ItemStack cur = slot.getStacks().getStackInSlot(i);
                    if (!cur.isEmpty() && cur.getItem() instanceof IModifiable && ToolStack.isInitialized(cur) && seen.add(cur)) {
                        list.add(cur);
                    }
                }
            }
        });
        return list;
    }

    @SubscribeEvent
    public static void onModifySpellLevel(ModifySpellLevelEvent event) {
        LivingEntity caster = event.getEntity();
        if (caster == null || event.getSpell() == null) return;
        TprtIssHooks.SpellAttackContext ctx = new TprtIssHooks.SpellAttackContext(caster, event.getSpell().getSchoolType());
        int current = event.getLevel();
        int base = event.getBaseLevel();
        for (ItemStack stack : collectModifiableCasterGear(caster)) {
            ToolStack tool = ToolStack.from(stack);
            if (tool.isBroken()) continue;
            for (ModifierEntry entry : tool.getModifierList()) {
                current = entry.getHook(TprtIssHooks.SPELL_LEVEL).getSpellLevel(tool, entry, ctx, base, current);
            }
        }
        event.setLevel(current);
    }

    @SubscribeEvent
    public static void onSpellPreCast(SpellPreCastEvent event) {
        Player player = event.getEntity();
        if (player == null) return;
        TprtIssHooks.SpellAttackContext ctx = new TprtIssHooks.SpellAttackContext(player, event.getSchoolType());
        for (ItemStack stack : collectModifiableCasterGear(player)) {
            ToolStack tool = ToolStack.from(stack);
            if (tool.isBroken()) continue;
            for (ModifierEntry entry : tool.getModifierList()) {
                entry.getHook(TprtIssHooks.ON_SPELL_CAST).onCast(tool, entry, ctx, event.getCastSource());
            }
        }
    }
}
