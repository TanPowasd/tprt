package org.mylove.tprt.Modifiers.special;

import com.ssakura49.sakuratinker.generic.BaseModifier;
import slimeknights.tconstruct.library.modifiers.ModifierEntry;
import slimeknights.tconstruct.library.tools.context.ToolAttackContext;
import slimeknights.tconstruct.library.tools.nbt.IToolStackView;

/// 破伤风（stainless_steel 的默认 trait）。
///
/// [!] 匠魂的 MELEE_DAMAGE 是"链式覆盖"语义：MeleeDamageModifierHook$AllMerger 会把上一个个钩子的
/// 返回值当作下一个的输入，最终返回值就是本次近战伤害。因此本方法**必须**把传入的 damage 原样返回；
/// 原先 return 0 会让任何带不锈钢材料的武器近战伤害恒为 0。
///
/// 破伤风本身的效果尚未实现（原先的队列从未被读取，且在单例 modifier 上无界增长、强引用实体），
/// 这里只保留"不改变伤害"的最小实现，待效果设计完成后再补。
public class tetanus extends BaseModifier {
    @Override
    public boolean isNoLevels() {
        return false;
    }

    @Override
    public float getMeleeDamage(IToolStackView tool, ModifierEntry modifier, ToolAttackContext context, float baseDamage, float damage) {
        return damage;
    }
}
