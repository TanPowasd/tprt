package org.mylove.tprt.Modifiers.melee;

import org.mylove.tprt.common.modifier.TprtPolishModifier;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.NotNull;
import slimeknights.tconstruct.library.modifiers.ModifierEntry;
import slimeknights.tconstruct.library.tools.context.ToolAttackContext;
import slimeknights.tconstruct.library.tools.nbt.IToolContext;
import slimeknights.tconstruct.library.tools.nbt.IToolStackView;
import slimeknights.tconstruct.library.tools.stat.ModifierStatsBuilder;

import java.util.UUID;

public class Shine_at_night extends TprtPolishModifier {

    UUID uuid = UUID.fromString("9709563e-f02b-47e2-8c05-9dfc14689e46");

    public void addToolStats(IToolContext context, ModifierEntry modifier, ModifierStatsBuilder builder) {
        POLISH_STAT.add(builder, 25*modifier.getLevel());
    }

    public float getMeleeDamage(IToolStackView iToolStackView, ModifierEntry modifierEntry, ToolAttackContext context, float baseDamage, float damage) {
        LivingEntity entity=context.getLivingTarget();
        LivingEntity attacker=context.getAttacker();
        double x = 1f;
        if (entity != null && attacker instanceof Player){
            if (getPolish(iToolStackView) > 100 || iToolStackView.getStats().get(POLISH_STAT) > 100){
                x = 1 + (0.25 * (2 + modifierEntry.getLevel()));
            }
        }
        return (float) (damage * x);
    }

    public void onInventoryTick(IToolStackView iToolStackView, ModifierEntry modifierEntry, Level world, LivingEntity livingEntity, int i, boolean b, boolean b1, ItemStack itemStack) {
        if (world.isClientSide || !(livingEntity instanceof Player player)) return;
        if (player.tickCount % 20 != 0) return;
        int x = getPolish(iToolStackView);
        if (x > 100){
            this.addPolish(iToolStackView, modifierEntry, -25);
        }
    }

    public void afterMeleeHit(IToolStackView tool, ModifierEntry modifier, ToolAttackContext context, float damageDealt) {
        LivingEntity entity=context.getLivingTarget();
        LivingEntity attacker=context.getAttacker();
        if (entity != null && attacker instanceof Player){
            this.addPolish(tool, modifier, 5 + 5 * modifier.getLevel());
        }
    }
}
