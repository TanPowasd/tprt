package org.mylove.tprt.compat.Cataclysm.Modifiers;

import org.jetbrains.annotations.NotNull;
import slimeknights.tconstruct.library.modifiers.ModifierEntry;
import slimeknights.tconstruct.library.tools.nbt.IToolContext;
import slimeknights.tconstruct.library.tools.stat.ModifierStatsBuilder;
import slimeknights.tconstruct.library.tools.stat.ToolStats;

import org.mylove.tprt.common.modifier.TprtAllInOneModifier;
public class strong_but_pliable extends TprtAllInOneModifier {

    public void addToolStats(@NotNull IToolContext context, ModifierEntry modifier, ModifierStatsBuilder builder) {
        int x = modifier.getLevel();
        double X= Math.sqrt(x);
        float y= builder.getStat(ToolStats.DURABILITY);
        double LogY=Math.log10(y);
        double z=LogY*Math.pow(y,1.2)/(6*y+1000);
        ToolStats.ATTACK_DAMAGE.add(builder, 0.75*z * X);
        ToolStats.PROJECTILE_DAMAGE.add(builder, 0.6*z * X);
        ToolStats.ARMOR.add(builder, 1.5*z * X);
        ToolStats.DURABILITY.add(builder,500);
    }
}
