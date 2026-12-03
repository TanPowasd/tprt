package org.mylove.tprt.compat.Goety.Modifiers;

import org.jetbrains.annotations.NotNull;
import slimeknights.tconstruct.library.modifiers.ModifierEntry;
import slimeknights.tconstruct.library.tools.nbt.IToolContext;
import slimeknights.tconstruct.library.tools.stat.INumericToolStat;
import slimeknights.tconstruct.library.tools.stat.ModifierStatsBuilder;
import slimeknights.tconstruct.library.tools.stat.ToolStatId;
import slimeknights.tconstruct.library.tools.stat.ToolStats;

import org.mylove.tprt.common.modifier.TprtAllInOneModifier;
public class Dark_Condensation extends TprtAllInOneModifier {
    @Override
    public boolean isNoLevels() {
        return true;
    }

    private static final ToolStatId SAKURA_SOUL_INCREASE = new ToolStatId("sakuratinker", "soul_increase");

    public void addToolStats(@NotNull IToolContext context, @NotNull ModifierEntry modifier, @NotNull ModifierStatsBuilder builder) {
        float x = builder.getStat(ToolStats.ATTACK_DAMAGE);
        double xx = x - 5;
        if (xx > 0) {
            float X = (float) Math.log10(x + 5);
            if (ToolStats.getToolStat(SAKURA_SOUL_INCREASE) instanceof INumericToolStat<?> soulStat) {
                soulStat.add(builder, 0.2 * X);
                soulStat.multiply(builder, X * X);
            } else {
                ToolStats.ATTACK_DAMAGE.multiply(builder, 1.0 + 0.15 * X);
            }
            ToolStats.ATTACK_SPEED.multiply(builder, -X);
        }
    }
}
