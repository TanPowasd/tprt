package org.mylove.tprt.p0;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.LightLayer;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.mylove.tprt.hooks.curio.TprtCurioEvents;
import org.mylove.tprt.hooks.curio.TprtCurioHooks;
import org.mylove.tprt.utils.ModListUtil;
import slimeknights.tconstruct.library.modifiers.ModifierHooks;
import slimeknights.tconstruct.library.tools.stat.ModifierStatsBuilder;
import slimeknights.tconstruct.library.tools.stat.ToolStats;
import top.theillusivec4.curios.api.SlotContext;

import java.util.*;

import static org.mylove.tprt.p0.EquippedTrait.*;

@GameTestHolder("tprt")
@PrefixGameTestTemplate(false)
public class AccessoryGameplayTests {
    @GameTest(template = "p0", batch = "p6-curio")
    public static void changeTickAndLight(GameTestHelper h) throws Exception {
        try (var f = new HudFixture(h.getLevel(), 1)) {
            var p = f.player;
            TprtCurioEvents.onCurioChange(f.replace(0, HudFixture.item("blood_of_hydra")));
            var regen = p.getEffect(MobEffects.REGENERATION);
            h.assertTrue(regen != null && regen.getAmplifier() == 2, "hydra amplification");
            TprtCurioEvents.onCurioChange(f.replace(0, HudFixture.item("the_shining_sun")));
            h.assertTrue(!p.hasEffect(MobEffects.REGENERATION), "removed hydra");
            var pos = p.getOnPos().above();
            int light = Math.max(p.level().getBrightness(LightLayer.SKY, pos) - p.level().getSkyDarken(),
                    p.level().getBrightness(LightLayer.BLOCK, pos)) + 1;
            var victim = new Cow(EntityType.COW, h.getLevel());
            var source = p.damageSources().playerAttack(p);
            var hurt = new LivingHurtEvent(victim, source, 12);
            TprtCurioEvents.onLivingHurt(hurt);
            h.assertTrue(hurt.getAmount() == 12 * (1.15f + .1f * Math.max(0, light - 11)), "sun multiplier");
            if (loaded("unreal_image")) {
                TprtCurioEvents.onCurioChange(f.replace(0, HudFixture.item("unreal_image")));
                p.tickCount = 99;
                TprtCurioEvents.onLivingTick(new LivingEvent.LivingTickEvent(p));
                h.assertTrue(p.hasEffect(MobEffects.INVISIBILITY) && !p.hasEffect(MobEffects.DAMAGE_RESISTANCE), "invisibility cadence");
                p.tickCount++;
                TprtCurioEvents.onLivingTick(new LivingEvent.LivingTickEvent(p));
                h.assertTrue(p.getEffect(MobEffects.DAMAGE_RESISTANCE).getDuration() == 60, "resistance at 100");
                TprtCurioEvents.onCurioChange(f.replace(0, ItemStack.EMPTY));
                h.assertTrue(!p.hasEffect(MobEffects.INVISIBILITY) && !p.hasEffect(MobEffects.DAMAGE_RESISTANCE),
                        "unreal cleanup");
            }
        }
        h.succeed();
    }

    @GameTest(template = "p0", batch = "p6-boundary")
    public static void overlimitSlotAndDuplicateEvents(GameTestHelper h) throws Exception {
        boolean tagged = Boolean.getBoolean("tprt.p6.charmTag");
        try (var f = new HudFixture(h.getLevel(), 2, UUID.randomUUID(), "tinker_charm")) {
            for (int i = 0; i < 2; i++) TprtCurioEvents.onCurioChange(f.replace(i, HudFixture.item("overlimit")));
            var p = f.player;
            var target = new Cow(EntityType.COW, h.getLevel());
            var cause = p.damageSources().playerAttack(p);
            var pre = new LivingHurtEvent(target, cause, 10);
            TprtCurioEvents.onLivingHurt(pre);
            TprtCurioEvents.onLivingHurt(pre);
            h.assertTrue(pre.getAmount() == (tagged ? 11.5f : 10), "slot filter or duplicate pre " + pre.getAmount());
            var post = new LivingDamageEvent(target, cause, 10);
            TprtCurioEvents.onLivingDamage(post);
            TprtCurioEvents.onLivingDamage(post);
            if (tagged) {
                var effect = net.minecraftforge.registries.ForgeRegistries.MOB_EFFECTS.getValue(
                        org.mylove.tprt.Tprt.getResource("overlimit_progress"));
                h.assertTrue(effect != null && !p.hasEffect(effect), "P5 excludes wearer-attributed sources from charging");
                var incoming = p.damageSources().mobAttack(target);
                var hurt = new LivingHurtEvent(p, incoming, 10);
                TprtCurioEvents.onLivingHurt(hurt);
                TprtCurioEvents.onLivingHurt(hurt);
                h.assertTrue(hurt.getAmount() == 9, "duplicate defense " + hurt.getAmount());
                var damage = new LivingDamageEvent(p, incoming, hurt.getAmount());
                TprtCurioEvents.onLivingDamage(damage);
                TprtCurioEvents.onLivingDamage(damage);
                h.assertTrue(p.getEffect(effect) != null && p.getEffect(effect).getAmplifier() == 1,
                        "full health should contribute two stacks exactly once");
            }
            TprtCurioEvents.onCurioChange(f.replace(0, ItemStack.EMPTY));
            TprtCurioEvents.onCurioChange(f.replace(1, ItemStack.EMPTY));
            var off = new LivingHurtEvent(target, cause, 10);
            TprtCurioEvents.onLivingHurt(off);
            h.assertTrue(off.getAmount() == 10, "detached overlimit");
        }
        h.succeed();
    }

    @GameTest(template = "p0", batch = "p6-furnace")
    public static void furnaceTemperatureAndStacking(GameTestHelper h) throws Exception {
        if (loaded("furnace_core")) {
            boolean tagged = Boolean.getBoolean("tprt.p6.charmTag");
            try (var f = new HudFixture(h.getLevel(), 2, UUID.randomUUID(), "tinker_charm")) {
                for (int i = 0; i < 2; i++) f.replace(i, HudFixture.item("furnace_core"));
                var player = f.player;
                var source = player.damageSources().playerAttack(player);
                var target = new Cow(EntityType.COW, h.getLevel());
                var cold = new LivingHurtEvent(target, source, 10);
                TprtCurioEvents.onLivingHurt(cold);
                h.assertTrue(cold.getAmount() == 10, "cold furnace");
                player.setSecondsOnFire(2);
                var hot = new LivingHurtEvent(target, source, 10);
                TprtCurioEvents.onLivingHurt(hot);
                TprtCurioEvents.onLivingHurt(hot);
                h.assertTrue(hot.getAmount() == (tagged ? 12 : 10), "furnace filter or duplicate " + hot.getAmount());
                player.clearFire();
            }
        }
        h.succeed();
    }

    @GameTest(template = "p0", batch = "p6-material")
    public static void materialTradeoffs(GameTestHelper h) {
        if (ModListUtil.CALoaded) {
            var casting = hold(h, "machine_iron_casting");
            var stats = new ArrayList<Double>();
            casting.entry().getHook(ModifierHooks.ATTRIBUTES).addAttributes(casting.tool(), casting.entry(),
                    EquipmentSlot.MAINHAND, (a, m) -> {
                        if (a == Attributes.ARMOR || a == Attributes.MOVEMENT_SPEED) {
                            h.assertTrue(m.getOperation() == AttributeModifier.Operation.MULTIPLY_TOTAL, "casting mode");
                            stats.add(m.getAmount());
                        }
                    });
            h.assertTrue(stats.equals(List.of((double) .2f, (double) -.15f)), "casting tradeoff " + stats);

            var surge = hold(h.makeMockSurvivalPlayer(), "soul_surge", 2);
            var values = new ArrayList<Double>();
            surge.entry().getHook(TprtCurioHooks.CURIO_ATTRIBUTE).modifyCurioAttribute(surge.tool(), surge.entry(),
                    new SlotContext("charm", surge.player(), 0, false, true), UUID.randomUUID(), (a, m) -> {
                        if (a == Attributes.ATTACK_DAMAGE) values.add(m.getAmount());
                    });
            h.assertTrue(values.equals(List.of(.2)), "soul surge");

            var strong = hold(h, "strong_but_pliable");
            var builder = ModifierStatsBuilder.builder();
            ToolStats.DURABILITY.add(builder, 1000);
            float original = builder.getStat(ToolStats.DURABILITY);
            float attack = builder.getStat(ToolStats.ATTACK_DAMAGE);
            strong.entry().getHook(ModifierHooks.TOOL_STATS).addToolStats(strong.tool(), strong.entry(), builder);
            h.assertTrue(builder.getStat(ToolStats.DURABILITY) == original + 500, "durability "
                    + original + " -> " + builder.getStat(ToolStats.DURABILITY));
            float expected = attack + (float) (.75 * (Math.log10(original) * Math.pow(original, 1.2) / (6 * original + 1000)));
            h.assertTrue(Math.abs(builder.getStat(ToolStats.ATTACK_DAMAGE) - expected) < .00001f, "durability conversion");
        }
        if (loaded("dark_condensation")) {
            var dark = hold(h, "dark_condensation");
            for (int damage : new int[]{5, 6}) {
                var builder = ModifierStatsBuilder.builder();
                ToolStats.ATTACK_DAMAGE.add(builder, damage - builder.getStat(ToolStats.ATTACK_DAMAGE));
                ToolStats.ATTACK_SPEED.add(builder, 4 - builder.getStat(ToolStats.ATTACK_SPEED));
                dark.entry().getHook(ModifierHooks.TOOL_STATS).addToolStats(dark.tool(), dark.entry(), builder);
                float x = (float) Math.log10(damage + 5);
                h.assertTrue(builder.getStat(ToolStats.ATTACK_SPEED) == (damage > 5 ? -4 * x : 4)
                        && builder.getMultiplier(ToolStats.ATTACK_SPEED) == 1,
                        "raw attack speed at " + damage);
                h.assertTrue(builder.build().get(ToolStats.ATTACK_SPEED) == (damage > 5 ? 0 : 4),
                        "final attack speed at " + damage);
            }
        }
        h.succeed();
    }
}
