package org.mylove.tprt.Modifiers.range;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import slimeknights.tconstruct.library.modifiers.ModifierEntry;
import slimeknights.tconstruct.library.modifiers.hook.interaction.GeneralInteractionModifierHook;
import slimeknights.tconstruct.library.tools.helper.ModifierUtil;
import slimeknights.tconstruct.library.tools.nbt.IToolStackView;

import org.mylove.tprt.common.modifier.TprtAllInOneModifier;
public class Automation extends TprtAllInOneModifier {
    @Override
    public boolean isNoLevels() {
        return true;
    }


    public void onInventoryTick(IToolStackView iToolStackView, ModifierEntry modifier, Level world, LivingEntity entity, int in, boolean boo, boolean bo1, ItemStack stack) {
        if (!world.isClientSide&&entity.isUsingItem()&&entity.getUseItem()==stack){
            int X = ModifierUtil.getPersistentInt(stack, GeneralInteractionModifierHook.KEY_DRAWTIME, -1);
            if ((stack.getUseDuration() + (stack.getUseDuration()<2?1:0) - entity.getUseItemRemainingTicks()) / (float)X>=1){
                entity.releaseUsingItem();
            }
        }
    }
}
