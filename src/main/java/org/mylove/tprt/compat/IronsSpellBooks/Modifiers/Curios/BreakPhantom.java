package org.mylove.tprt.compat.IronsSpellBooks.Modifiers.Curios;

import org.mylove.tprt.compat.IronsSpellBooks.hooks.TprtIssHooks;
import org.mylove.tprt.compat.IronsSpellBooks.hooks.TprtIssHooks.SpellAttackContext;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.NotNull;
import org.mylove.tprt.common.modifier.modifierModule.CuriosModifier;
import slimeknights.tconstruct.library.modifiers.ModifierEntry;
import slimeknights.tconstruct.library.tools.nbt.IToolStackView;

import static net.minecraft.world.effect.MobEffects.INVISIBILITY;

public class BreakPhantom extends CuriosModifier {

    public boolean isNoLevels() {
        return true;
    }

    public int getSpellLevel(IToolStackView iToolStackView, ModifierEntry modifierEntry, SpellAttackContext context, int baseLevel, int currentLevel) {
        LivingEntity entity = context.getAttacker();
        if(entity instanceof Player player && player.hasEffect(INVISIBILITY)){
            currentLevel = currentLevel + 2;
            player.removeEffect(INVISIBILITY);
        }
        return currentLevel;
    }
}
