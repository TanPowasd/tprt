package org.mylove.tprt.Modifiers.special;

import com.ssakura49.sakuratinker.generic.BaseModifier;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.mylove.tprt.Tprt;
import slimeknights.tconstruct.library.modifiers.ModifierEntry;
import slimeknights.tconstruct.library.tools.nbt.IToolStackView;
import slimeknights.tconstruct.library.tools.stat.ToolStats;

public class oxidation extends BaseModifier {
    private static final ResourceLocation OXIDATION_VALUE = ResourceLocation.fromNamespaceAndPath(Tprt.MODID, "oxg_in_tprt_modifier_oxidation");
    private static final ResourceLocation OXIDATION_TICKS = ResourceLocation.fromNamespaceAndPath(Tprt.MODID, "oxg_in_tprt_modifier_oxidation_ticks");

    @Override
    public boolean isNoLevels() {
        return true;
    }

    @Override
    public void modifierOnInventoryTick(IToolStackView tool, ModifierEntry modifier, Level level, LivingEntity holder, int itemSlot, boolean isSelected, boolean isCorrectSlot, ItemStack itemStack) {
        int oxidation = tool.getPersistentData().getInt(OXIDATION_VALUE);
        // 氧化值最多为已损失耐久的 1/3（原先 nowDurable 恒为 0，实际算成了当前耐久）
        float maxDurability = tool.getStats().get(ToolStats.DURABILITY);
        int lostDurability = Math.max(0, (int) (maxDurability - tool.getCurrentDurability()));
        int cap = lostDurability / 3;
        if (oxidation > cap) {
            oxidation = cap;
        }
        // 计时器放进工具持久数据；modifier 实例是单例，用实例字段会在所有玩家/工具间串数据
        int ticks = tool.getPersistentData().getInt(OXIDATION_TICKS) + 1;
        if (ticks % 60 == 0) {
            oxidation++;
            ticks = 0;
        }
        tool.getPersistentData().putInt(OXIDATION_TICKS, ticks);
        tool.getPersistentData().putInt(OXIDATION_VALUE, oxidation);
    }
}
