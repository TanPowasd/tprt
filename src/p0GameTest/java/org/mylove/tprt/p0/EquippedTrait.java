package org.mylove.tprt.p0;

import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import slimeknights.tconstruct.library.modifiers.ModifierEntry;
import slimeknights.tconstruct.library.modifiers.ModifierHooks;
import slimeknights.tconstruct.library.modifiers.ModifierId;
import slimeknights.tconstruct.library.modifiers.ModifierManager;
import slimeknights.tconstruct.library.tools.context.ToolAttackContext;
import slimeknights.tconstruct.library.tools.nbt.ToolStack;
import slimeknights.tconstruct.tools.TinkerTools;

/** Use actual hook bindings and the held stack, including its persistent tool data. */
record EquippedTrait(ToolStack tool, ModifierEntry entry, Player player) {
    static boolean loaded(String name) {
        var id = new ModifierId("tprt", name);
        return ModifierManager.INSTANCE.getAllValues().anyMatch(m -> m.getId().equals(id));
    }

    static EquippedTrait hold(Player player, String name, int level) {
        var tool = LiveContracts.weapon(TinkerTools.sword.get());
        var id = new ModifierId("tprt", name);
        tool.addModifier(id, level);
        player.setItemInHand(InteractionHand.MAIN_HAND, tool.createStack());
        var held = ToolStack.from(player.getMainHandItem());
        var entry = held.getModifiers().getEntry(id);
        if (entry == null || entry.getLevel() != level) throw new AssertionError("missing " + id);
        return new EquippedTrait(held, entry, player);
    }

    static EquippedTrait hold(GameTestHelper h, String name) {
        return hold(h.makeMockSurvivalPlayer(), name, 1);
    }

    ToolAttackContext attack(LivingEntity target) {
        return ToolAttackContext.attacker(player).target(target).hand(InteractionHand.MAIN_HAND)
                .baseDamage(10).cooldown(1).build();
    }

    float damage(LivingEntity target, float original) {
        return entry.getHook(ModifierHooks.MELEE_DAMAGE).getMeleeDamage(tool, entry, attack(target), original, original);
    }

    void after(LivingEntity target, float dealt) {
        entry.getHook(ModifierHooks.MELEE_HIT).afterMeleeHit(tool, entry, attack(target), dealt);
    }

    void tick(boolean selected, boolean equipped) {
        ItemStack held = player.getMainHandItem();
        entry.getHook(ModifierHooks.INVENTORY_TICK).onInventoryTick(tool, entry, player.level(), player,
                player.getInventory().selected, selected, equipped, held);
    }
}
