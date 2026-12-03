package org.mylove.tprt.compat.Cataclysm.Modifiers;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.NotNull;
import slimeknights.tconstruct.library.modifiers.ModifierEntry;
import slimeknights.tconstruct.library.tools.context.ToolAttackContext;
import slimeknights.tconstruct.library.tools.nbt.IToolStackView;

import java.util.UUID;

import org.mylove.tprt.common.modifier.TprtAllInOneModifier;
public class wrath_of_flames extends TprtAllInOneModifier {
    @Override
    public boolean isNoLevels() {
        return true;
    }

    UUID uuid = UUID.fromString("d2ab3741-d1ad-4e3e-1145-f37f1aac9cf1");

    @Override
    public int getPriority() {
        return 51;
    }

    public float getMeleeDamage(IToolStackView iToolStackView, ModifierEntry modifier, ToolAttackContext context, float baseDamage, float damage) {
        LivingEntity target = context.getLivingTarget();
        LivingEntity attacker = context.getAttacker();
        if (target != null && attacker instanceof Player) {
            float y = 1.25f;
            AttributeInstance attribute = target.getAttribute(Attributes.ARMOR);
            if (attribute != null && attribute.getValue() <= 0) {
                y = 1.75f;
            }
            return damage * y;
        }
        return damage;
    }
}
