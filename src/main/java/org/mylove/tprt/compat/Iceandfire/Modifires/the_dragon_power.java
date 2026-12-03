package org.mylove.tprt.compat.Iceandfire.Modifires;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import slimeknights.tconstruct.library.modifiers.ModifierEntry;
import slimeknights.tconstruct.library.tools.context.ToolAttackContext;
import slimeknights.tconstruct.library.tools.nbt.IToolStackView;

import java.util.UUID;

import org.mylove.tprt.common.modifier.TprtAllInOneModifier;
public class the_dragon_power extends TprtAllInOneModifier {
    @Override
    public boolean isNoLevels() {
        return true;
    }

    UUID uuid = UUID.fromString("d6ab3741-d1ad-4e3e-1145-f37f1aac9cf5");
    public float getMeleeDamage(IToolStackView tool, ModifierEntry modifier, ToolAttackContext context, float baseDamage, float damage) {
        LivingEntity entity=context.getLivingTarget();
        LivingEntity attacker=context.getAttacker();
        double bl=1.0f;
        if(entity != null && attacker instanceof Player){
            double MaxA_H=attacker.getMaxHealth();
            //double bl=1;
            if(MaxA_H<=200.0f){
                bl+=((double) (int) MaxA_H /10)*0.2f;
            }
            else{
                bl=4;
                MaxA_H-=200;
                int powL= (int) (MaxA_H/10);
                bl=bl*Math.pow(1.2,powL);
                if (bl>=10000){
                    bl = 10000;
                }
            }
        }
        return (float) (damage*bl);
    }
}
