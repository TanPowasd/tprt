package org.mylove.tprt.Modifiers.exclusive;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import slimeknights.tconstruct.library.modifiers.ModifierEntry;
import slimeknights.tconstruct.library.tools.context.ToolAttackContext;
import slimeknights.tconstruct.library.tools.nbt.IToolStackView;

import org.mylove.tprt.common.modifier.TprtAllInOneModifier;
public class reaper extends TprtAllInOneModifier {
    @Override
    public boolean isNoLevels() {
        return true;
    }

    public float getMeleeDamage(IToolStackView tool, ModifierEntry modifier, ToolAttackContext context, float baseDamage, float damage) {
        LivingEntity attacker = context.getPlayerAttacker();
        LivingEntity target = context.getLivingTarget();
        if(attacker!=null && target != null){
            return 1.50f*damage;
        }
        return damage;
    }

    public void afterMeleeHit(IToolStackView tool, ModifierEntry modifier, ToolAttackContext context,float damage) {
        LivingEntity living = context.getAttacker();
        if (living instanceof Player player) {
                player.heal((float) (0.75* (double) damage));
        }
    }
}
