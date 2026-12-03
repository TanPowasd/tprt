package org.mylove.tprt.compat.Immortalers_Delight.Modifiers;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.NotNull;
import slimeknights.tconstruct.library.modifiers.ModifierEntry;
import slimeknights.tconstruct.library.tools.context.ToolAttackContext;
import slimeknights.tconstruct.library.tools.nbt.IToolStackView;

import java.util.UUID;

import org.mylove.tprt.common.modifier.TprtAllInOneModifier;
public class  gas_poison extends TprtAllInOneModifier {
    UUID uuid = UUID.fromString("d2ab3741-d1ad-4e3e-1145-f37f1aac9cf1");
    public static MobEffect getEffect(){
        ResourceLocation effectId=ResourceLocation.fromNamespaceAndPath("immortalers_delight","gas_poison");
        return ForgeRegistries.MOB_EFFECTS.getValue(effectId);
    }
    public void afterMeleeHit(@NotNull IToolStackView tool, @NotNull ModifierEntry entry, ToolAttackContext context, float damageDealt) {
        if (!(context.getTarget() instanceof LivingEntity target)) return;
        MobEffect effect = getEffect();
        MobEffectInstance instance = target.getEffect(effect);
        if (instance != null) {
            int amplifier = instance.getAmplifier();
            int newAmplifier = amplifier + 1;
            boolean ambient = instance.isAmbient();
            boolean visible = instance.isVisible();
            boolean showIcon = instance.showIcon();
            if (newAmplifier >= entry.getLevel()) {
                newAmplifier = entry.getLevel()-1;
            }
            MobEffectInstance newEffect = new MobEffectInstance(
                    effect,
                    100,
                    newAmplifier,
                    ambient,
                    visible,
                    showIcon);
            target.addEffect(newEffect);
        } else {
            target.addEffect(new MobEffectInstance(getEffect(), 100));
        }
    }
}
