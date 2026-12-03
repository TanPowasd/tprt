package org.mylove.tprt.compat.IronsSpellBooks.Modifiers;

import io.redspace.ironsspellbooks.api.registry.AttributeRegistry;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.NotNull;
import org.mylove.tprt.registries.TagsRegistry;
import slimeknights.tconstruct.library.modifiers.ModifierEntry;
import slimeknights.tconstruct.library.tools.context.ToolAttackContext;
import slimeknights.tconstruct.library.tools.nbt.IToolContext;
import slimeknights.tconstruct.library.tools.nbt.IToolStackView;
import slimeknights.tconstruct.library.tools.stat.ModifierStatsBuilder;
import slimeknights.tconstruct.library.tools.stat.ToolStats;

import org.mylove.tprt.common.modifier.TprtAllInOneModifier;
public class human_turpentine extends TprtAllInOneModifier {
    @Override
    public boolean isNoLevels() {
        return true;
    }

    public void addToolStats(IToolContext context, ModifierEntry modifier, ModifierStatsBuilder builder) {
        if(context.hasTag(TagsRegistry.ItemsTag.sickle))
        {
            ToolStats.ATTACK_DAMAGE.multiply(builder, 2.50);
            ToolStats.ATTACK_SPEED.multiply(builder, 1.75);
        }
    }

    public float getMeleeDamage(IToolStackView tool, ModifierEntry modifier, ToolAttackContext context, float baseDamage, float damage) {
        return 1.25f*damage;
    }

    public void afterMeleeHit(IToolStackView tool, ModifierEntry modifier, ToolAttackContext context, float damageDealt){
        LivingEntity target= context.getLivingTarget();
        Player attacker=context.getPlayerAttacker();
        AttributeInstance X = null;
        AttributeInstance Y = null;
        if (attacker != null) {
            X = attacker.getAttribute(AttributeRegistry.SPELL_POWER.get());
            Y = attacker.getAttribute(AttributeRegistry.ENDER_SPELL_POWER.get());
        }
        if (attacker != null && target != null) {
            if (X != null && Y != null) {
                X.getValue();
                Y.getValue();
            }
            if (context.getLivingTarget() != null) {
                context.getLivingTarget().invulnerableTime = 0;
                if (X != null && Y != null) {
                    double x = Math.sqrt(X.getValue()+3);
                    double y = Math.sqrt(Y.getValue()+3);
                    {
                        {;
                            context.getLivingTarget().hurt(context.getLivingTarget().damageSources().dragonBreath(), (float) (15 * x * y));
                            context.getLivingTarget().setLastHurtByMob(context.getAttacker());
                        }
                    }
                }
            }
        }
    }
}
