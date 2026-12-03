package org.mylove.tprt.common.modifier;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.TooltipFlag;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.mylove.tprt.Tprt;
import slimeknights.mantle.client.TooltipKey;
import slimeknights.tconstruct.library.modifiers.Modifier;
import slimeknights.tconstruct.library.modifiers.ModifierEntry;
import slimeknights.tconstruct.library.modifiers.ModifierHooks;
import slimeknights.tconstruct.library.modifiers.hook.display.TooltipModifierHook;
import slimeknights.tconstruct.library.module.ModuleHookMap;
import slimeknights.tconstruct.library.tools.nbt.IToolStackView;
import slimeknights.tconstruct.library.tools.stat.FloatToolStat;
import slimeknights.tconstruct.library.tools.stat.ToolStatId;
import slimeknights.tconstruct.library.tools.stat.ToolStats;

import java.util.List;

/** Standalone TPRT polish base modifier and tool stat, replacing external SakuraTinker PolishModifier. */
public abstract class TprtPolishModifier extends Modifier implements TooltipModifierHook {
    public static final ResourceLocation POLISH_KEY = Tprt.getResource("polish");
    public static final FloatToolStat POLISH_STAT = ToolStats.register(
            new FloatToolStat(new ToolStatId(Tprt.MODID, "polish"), 0xFFE5C158, 0.0f, 0.0f, 100000.0f)
    );

    @Override
    protected void registerHooks(ModuleHookMap.@NotNull Builder hookBuilder) {
        super.registerHooks(hookBuilder);
        hookBuilder.addHook(this, ModifierHooks.TOOLTIP);
    }

    public int getPolish(IToolStackView tool) {
        if (tool == null) return 0;
        return Math.max(0, tool.getPersistentData().getInt(POLISH_KEY));
    }

    public void setPolish(IToolStackView tool, int value) {
        if (tool == null) return;
        int cap = Math.max(0, Math.round(tool.getStats().get(POLISH_STAT)));
        int clamped = cap > 0 ? Math.min(cap, Math.max(0, value)) : Math.max(0, value);
        tool.getPersistentData().putInt(POLISH_KEY, clamped);
    }

    public void addPolish(IToolStackView tool, ModifierEntry entry, int delta) {
        setPolish(tool, getPolish(tool) + delta);
    }

    @Override
    public void addTooltip(IToolStackView tool, ModifierEntry modifier, @Nullable Player player,
                           List<Component> tooltip, TooltipKey key, TooltipFlag flag) {
        int cap = Math.round(tool.getStats().get(POLISH_STAT));
        if (cap > 0) {
            tooltip.add(Component.literal("抛光: " + getPolish(tool) + " / " + cap)
                    .withStyle(ChatFormatting.GOLD));
        }
    }
}
