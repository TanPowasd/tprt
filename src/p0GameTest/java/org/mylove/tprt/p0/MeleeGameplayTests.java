package org.mylove.tprt.p0;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import slimeknights.tconstruct.TConstruct;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.registries.ForgeRegistries;
import org.mylove.tprt.Tprt;
import org.mylove.tprt.utils.ModListUtil;

import static org.mylove.tprt.p0.EquippedTrait.*;

@GameTestHolder("tprt")
@PrefixGameTestTemplate(false)
public class MeleeGameplayTests {
    private static Cow cow(GameTestHelper h) {
        var mob = new Cow(EntityType.COW, h.getLevel());
        mob.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100);
        mob.setHealth(100);
        return mob;
    }

    @GameTest(template = "p0", batch = "p6-melee")
    public static void playerDamageAndSideEffects(GameTestHelper h) {
        var target = cow(h);
        var echo = hold(h, "combat_echo");
        target.invulnerableTime = 15;
        echo.after(target, 0);
        h.assertTrue(target.getHealth() == 100 && target.invulnerableTime == 15, "zero echo");
        echo.after(target, 12);
        h.assertTrue(target.getHealth() == 94, "half echo " + target.getHealth());

        var scythe = hold(h, "reaper");
        scythe.player().setHealth(8);
        h.assertTrue(scythe.damage(target, 10) == 15, "reaper multiplier");
        scythe.after(target, 4);
        h.assertTrue(scythe.player().getHealth() == 11, "reaper must use dealt damage");
        var last = hold(h, "lastone");
        h.assertTrue(last.damage(target, 6) == 6 && target.getMaxHealth() == 94, "first max hp loss");
        last.damage(target, 2);
        h.assertTrue(target.getMaxHealth() == 92, "stacked max hp loss");
        var fire = hold(h, "self_ignition");
        fire.after(target, 1);
        h.assertTrue(fire.player().getRemainingFireTicks() == 100 && !target.isOnFire(), "self ignition recipient");
        if (loaded("human_turpentine")) {
            h.assertTrue(hold(h, "human_turpentine").damage(target, 8) == 10, "turpentine multiplier");
        }
        h.assertTrue(hold(h, "precision_stab").damage(target, .01f) == .01f, "floor on non-Swift Sword");
        h.succeed();
    }

    @GameTest(template = "p0", batch = "p6-effects")
    public static void stacksDurationAndPoisonConsumption(GameTestHelper h) {
        var target = cow(h);
        var tetanus = hold(h.makeMockSurvivalPlayer(), "tetanus", 2);
        tetanus.after(target, 1);
        for (var effect : new net.minecraft.world.effect.MobEffect[]{MobEffects.POISON, MobEffects.WEAKNESS}) {
            var applied = target.getEffect(effect);
            h.assertTrue(applied != null && applied.getDuration() == 400 && applied.getAmplifier() == 1, "tetanus");
        }
        var poison = hold(h, "quenching_poison");
        for (int i = 1; i <= 5; i++) {
            poison.after(target, 1);
            var effect = target.getEffect(MobEffects.POISON);
            h.assertTrue(effect.getDuration() == 400 + i * 200 && effect.getAmplifier() == Math.min(4, i + 1), "poison stack " + i);
        }
        var boom = hold(h, "poisonous_explosion");
        var cooldowns = boom.player().getCooldowns();
        boom.after(cow(h), 1);
        h.assertTrue(!cooldowns.isOnCooldown(boom.tool().getItem()), "unpoisoned trigger");
        boom.after(target, 1);
        h.assertTrue(!target.hasEffect(MobEffects.POISON) && cooldowns.isOnCooldown(boom.tool().getItem()), "poison detonation");
        target.addEffect(new MobEffectInstance(MobEffects.POISON, 40));
        boom.after(target, 1);
        h.assertTrue(target.hasEffect(MobEffects.POISON), "detonated twice during cooldown");

        if (loaded("gas_poison")) {
            var gas = hold(h.makeMockSurvivalPlayer(), "gas_poison", 2);
            var victim = cow(h);
            for (int n = 0; n < 3; n++) {
                gas.after(victim, 3);
                h.assertTrue(victim.getActiveEffects().size() == 1, "gas missing");
                var effect = victim.getActiveEffects().iterator().next();
                h.assertTrue(effect.getDuration() == 100 && effect.getAmplifier() == Math.min(1, n), "gas cap");
            }
        }
        if (loaded("light_the_fire")) {
            var light = hold(h, "light_the_fire");
            var victim = cow(h);
            for (int i = 0; i < 2; i++) {
                light.after(victim, 1);
                var effect = victim.getActiveEffects().iterator().next();
                h.assertTrue(effect.getDuration() == 200 && effect.getAmplifier() == i, "immolate stacks");
            }
        }
        if (loaded("the_gaze_of_the_cyclops")) {
            var victim = cow(h);
            var gaze = hold(h, "the_gaze_of_the_cyclops");
            // This TConstruct version reads per_level. The original JSON supplies each_level.
            // In the test server, pin the actual random roll and the number of draws without changing the JSON.
            long seed = 0x54505254L;
            var expected = new java.util.Random(seed);
            TConstruct.RANDOM.setSeed(seed);
            gaze.after(victim, 2);
            var weak = victim.getEffect(MobEffects.WEAKNESS);
            h.assertTrue(weak != null && weak.getDuration() == (int) (expected.nextFloat() * 200)
                    && weak.getAmplifier() == 2 && TConstruct.RANDOM.nextInt() == expected.nextInt(), "gaze " + weak);
        }
        h.succeed();
    }

    @GameTest(template = "p0", batch = "p6-catdamage")
    public static void armorThresholdsAndPowerInversion(GameTestHelper h) {
        if (!ModListUtil.CALoaded) { h.succeed(); return; }
        var target = cow(h);
        var wrath = hold(h, "wrath_of_flames");
        h.assertTrue(wrath.damage(target, 8) == 14, "zero armor");
        target.getAttribute(Attributes.ARMOR).setBaseValue(10);
        h.assertTrue(wrath.damage(target, 8) == 10, "positive armor");
        var mech = hold(h, "mechanical_star_att");
        h.assertTrue(mech.damage(target, 10) == 10, "unarmored attacker");
        mech.player().getAttribute(Attributes.ARMOR).setBaseValue(15);
        mech.player().getAttribute(Attributes.ARMOR_TOUGHNESS).setBaseValue(10);
        h.assertTrue(mech.damage(target, 10) == 13, "mechanical armor and toughness");
        var armed = hold(h, "void_armed");
        int[] values = {0, 1, 50, 51, 100};
        float[] expected = {10, 13, 13, 7.5f, 7.5f};
        for (int i = 0; i < values.length; i++) {
            armed.tool().getPersistentData().putInt(Tprt.getResource("void_power"), values[i]);
            h.assertTrue(armed.damage(target, 10) == expected[i], "void inversion at " + values[i]);
        }
        var amethyst = hold(h, "amethyst_protection");
        h.assertTrue(amethyst.damage(target, 10) == 10 && amethyst.damage(new Zombie(h.getLevel()), 10) == 12.5,
                "undead predicate");
        var storm = hold(h, "storm_incarnation_att");
        var weather = new Cow(EntityType.COW, h.getLevel()) {
            boolean wet;
            @Override public boolean isInWaterOrRain() { return wet; }
        };
        h.assertTrue(storm.damage(weather, 10) == 13.5f, "dry storm");
        weather.wet = true;
        h.assertTrue(storm.damage(weather, 10) == 18, "wet storm");
        h.assertTrue(hold(h, "cinder_slash").damage(target, 10) == 14, "cinder");
        hold(h, "burning_flames").after(target, 3);
        h.assertTrue(target.getRemainingFireTicks() == 4000
                && target.getAttribute(Attributes.ARMOR).getValue() == 9.5, "burn time or armor reduction");
        h.succeed();
    }

    @GameTest(template = "p0", batch = "p6-catstatus")
    public static void fearStacksAndWetness(GameTestHelper h) {
        if (!ModListUtil.CALoaded) { h.succeed(); return; }
        var target = cow(h);
        var fracture = hold(h, "dimension_fragmentation");
        fracture.after(target, 1);
        h.assertTrue(target.getMaxHealth() == 99, "dry fracture");
        var fear = hold(h, "breath_of_the_abyss");
        fear.after(target, 1);
        h.assertTrue(!target.getActiveEffects().isEmpty() && target.getHealth() < 99, "abyss fear");
        fracture.after(target, 1);
        h.assertTrue(target.getMaxHealth() == 96, "fear fracture");
        var spirit = hold(h, "cursed_spirit");
        for (int n = 0; n <= 2; n++) {
            spirit.after(target, 1);
            h.assertTrue(spirit.player().getActiveEffects().stream().anyMatch(e -> e.getDuration() == 200), "blade duration");
            h.assertTrue(spirit.player().getActiveEffects().iterator().next().getAmplifier() == n, "blade stack");
        }
        var tide = hold(h, "tidal_surge");
        var wetness = ForgeRegistries.MOB_EFFECTS.getValue(ResourceLocation.parse("cataclysm:wetness"));
        tide.player().getAttribute(Attributes.ATTACK_DAMAGE).setBaseValue(0);
        for (int n = 0; n <= 5; n++) {
            tide.after(target, 3);
            var wet = target.getEffect(wetness);
            h.assertTrue(wet != null && wet.getAmplifier() == Math.min(n, 4) && wet.getDuration() == 200, "wet stack");
        }
        h.succeed();
    }
}
