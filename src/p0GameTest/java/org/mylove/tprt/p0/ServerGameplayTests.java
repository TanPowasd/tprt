package org.mylove.tprt.p0;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingFallEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.registries.ForgeRegistries;
import org.mylove.tprt.Tprt;
import org.mylove.tprt.common.modifier.LanceWallBreak;
import org.mylove.tprt.registries.item.ItemsRegistry;
import org.mylove.tprt.utils.ModListUtil;
import slimeknights.tconstruct.library.modifiers.ModifierId;
import slimeknights.tconstruct.library.tools.nbt.ToolStack;

import java.util.UUID;

import static org.mylove.tprt.p0.ArmorGameplayTests.Worn.wear;
import static org.mylove.tprt.p0.EquippedTrait.*;

@GameTestHolder("tprt")
@PrefixGameTestTemplate(false)
public class ServerGameplayTests {
    @GameTest(template = "p0", batch = "p6-charge")
    public static void lanceTunnelAndMountedRamp(GameTestHelper h) throws Exception {
        try (var owner = new ServerPlayerFixture(h)) {
            var player = owner.player;
            var level = h.getLevel();
            var lance = LiveContracts.weapon(ItemsRegistry.LANCE.get());
            var forward = new Vec3(0, 0, 1);
            var wall = BlockPos.containing(player.getEyePosition()).south(2);
            var pos = wall.east();
            var first = level.getBlockState(wall);
            var second = level.getBlockState(pos);
            h.assertTrue(first.isAir() && second.isAir(), "test space occupied");
            var speed = player.getAttribute(Attributes.MOVEMENT_SPEED);
            var slow = UUID.fromString("2b7d64c1-8f2a-4b7e-9d31-6c5a0e4f8b12");
            try {
                level.setBlockAndUpdate(wall, Blocks.DIRT.defaultBlockState());
                level.setBlockAndUpdate(pos, Blocks.OBSIDIAN.defaultBlockState());
                var stack = lance.createStack();
                player.setItemInHand(InteractionHand.MAIN_HAND, stack);
                LanceWallBreak.tick(lance, player, stack, forward);
                h.assertTrue(level.getBlockState(wall).is(Blocks.DIRT), "broke wall without modifier");
                lance.addModifier(new ModifierId("tprt", "wall_breaker"), 1);
                stack = lance.createStack();
                player.setItemInHand(InteractionHand.MAIN_HAND, stack);
                LanceWallBreak.tick(lance, player, stack, forward);
                h.assertTrue(level.getBlockState(wall).isAir() && level.getBlockState(pos).is(Blocks.OBSIDIAN),
                        "hardness predicate");
                h.assertTrue(speed.getModifier(slow) != null && speed.getModifier(slow).getAmount() < 0, "missing slow");
                LanceWallBreak.tick(lance, player, stack, forward);
                h.assertTrue(speed.getModifier(slow) == null, "slow persisted after excavation");
            } finally {
                level.setBlockAndUpdate(wall, first);
                level.setBlockAndUpdate(pos, second);
                LanceWallBreak.clear(player);
            }

            var boost = UUID.fromString("9c3fa084-e767-49bc-935a-56f0645d765b");
            var mount = new Cow(EntityType.COW, level);
            var update = Class.forName("org.mylove.tprt.common.modifier.ThunderousMomentumModifier")
                    .getDeclaredMethod("update", net.minecraft.world.entity.player.Player.class, long.class);
            update.setAccessible(true);
            player.startRiding(mount, true);
            for (int elapsed : new int[]{0, 1, 20, 40, 41}) {
                update.invoke(null, player, (long) elapsed);
                double expected = .5 * Math.min(40, elapsed) / 40;
                for (var entity : new net.minecraft.world.entity.LivingEntity[]{player, mount}) {
                    var mod = entity.getAttribute(Attributes.MOVEMENT_SPEED).getModifier(boost);
                    h.assertTrue(expected == 0 ? mod == null : mod != null && mod.getAmount() == expected,
                            "ramp " + elapsed);
                }
            }
            player.stopRiding();
            update.invoke(null, player, 10L);
            h.assertTrue(mount.getAttribute(Attributes.MOVEMENT_SPEED).getModifier(boost) == null, "mount retained boost");
            update.invoke(null, player, 0L);
            h.assertTrue(speed.getModifier(boost) == null, "ramp did not clear");
        }
        h.succeed();
    }

    @GameTest(template = "p0", batch = "p6-server")
    public static void armorTicksAndWeather(GameTestHelper h) throws Exception {
        try (var owner = new ServerPlayerFixture(h)) {
            var player = owner.player;
            if (ModListUtil.CALoaded) {
                try (var armor = wear(player, "monstrous", 1)) {
                    player.tickCount = 10;
                    player.setHealth(11);
                    armor.inventoryTick();
                    h.assertTrue(!player.hasEffect(MobEffects.REGENERATION), "berserk above half health");
                    player.setHealth(10);
                    armor.inventoryTick();
                    h.assertTrue(player.hasEffect(MobEffects.REGENERATION)
                            && player.getPersistentData().getLong("tprt_monstrous_cd") == player.level().getGameTime() + 350,
                            "berserk boundary");
                }
                try (var armor = wear(player, "tide_walker", 1)) {
                    var fall = new LivingFallEvent(player, 12, 1);
                    MinecraftForge.EVENT_BUS.post(fall);
                    h.assertTrue(fall.isCanceled(), "tide walker fall");
                }
                var fall = new LivingFallEvent(player, 12, 1);
                MinecraftForge.EVENT_BUS.post(fall);
                h.assertTrue(!fall.isCanceled(), "stale fall protection");
            }
            if (loaded("tide_guardian")) {
                try (var armor = wear(player, "tide_guardian", 1)) {
                    player.tickCount = 19;
                    armor.inventoryTick();
                    h.assertTrue(!player.hasEffect(MobEffects.WATER_BREATHING), "early water breathing");
                    player.tickCount++;
                    armor.inventoryTick();
                    h.assertTrue(player.getEffect(MobEffects.WATER_BREATHING).getDuration() == 40, "water breathing");
                }
            }
        }
        h.succeed();
    }

    @GameTest(template = "p0", batch = "p6-revive")
    public static void chargesAndRevive(GameTestHelper h) throws Exception {
        if (!ModListUtil.CALoaded) { h.succeed(); return; }
        try (var fixture = new ServerPlayerFixture(h)) {
            var p = fixture.player;
            var src = p.damageSources().mobAttack(new Cow(EntityType.COW, h.getLevel()));
            try (var armor = wear(p, "storm_incarnation_arm", 1)) {
                p.wet = false;
                var dry = new LivingDamageEvent(p, src, 7);
                MinecraftForge.EVENT_BUS.post(dry);
                h.assertTrue(dry.getAmount() == 5, "dry reduction " + dry.getAmount());
                p.wet = true;
                var wet = new LivingDamageEvent(p, src, 8);
                MinecraftForge.EVENT_BUS.post(wet);
                h.assertTrue(wet.getAmount() == 5, "wet reduction " + wet.getAmount());
                p.wet = null;
                for (int n = 1; n <= 6; n++) {
                    var attack = new LivingAttackEvent(p, src, 4);
                    MinecraftForge.EVENT_BUS.post(attack);
                    h.assertTrue(attack.isCanceled() == (n <= 5), "shield charge " + n);
                }
            }
            try (var armor = wear(p, "undead_revive", 1)) {
                var key = Tprt.getResource("undead_revive_cooldown");
                var death = new LivingDeathEvent(p, src);
                MinecraftForge.EVENT_BUS.post(death);
                h.assertTrue(death.isCanceled() && p.getHealth() == 4 && p.invulnerableTime == 100
                        && armor.tool().getPersistentData().getInt(key) == 7200, "revive state");
                armor.inventoryTick();
                var next = new LivingDeathEvent(p, src);
                MinecraftForge.EVENT_BUS.post(next);
                h.assertTrue(!next.isCanceled() && armor.tool().getPersistentData().getInt(key) == 7199,
                        "double revive during cooldown");
            }
        }
        h.succeed();
    }

    @GameTest(template = "p0", batch = "p6-inventory")
    public static void inventoryCadenceAndControl(GameTestHelper h) {
        var first = hold(h, "oxidation");
        var second = hold(h, "oxidation");
        var k = Tprt.getResource("oxg_in_tprt_modifier_oxidation");
        // The original modifier shares a 60-call counter across tools. Do not give each tool a new timer.
        int initial = first.tool().getPersistentData().getInt(k) + second.tool().getPersistentData().getInt(k);
        for (int i = 0; i < 60; i++) (i % 2 == 0 ? first : second).tick(false, false);
        h.assertTrue(first.tool().getPersistentData().getInt(k) + second.tool().getPersistentData().getInt(k)
                == initial + 1, "shared oxidation cadence");
        if (ModListUtil.CALoaded) {
            var power = hold(h, "void_power");
            var inventory = power.player().getInventory();
            var stone = ForgeRegistries.ITEMS.getValue(ResourceLocation.parse("cataclysm:void_stone"));
            h.assertTrue(stone != null && stone != Items.AIR, "missing void stone");
            inventory.setItem(3, new ItemStack(stone, 4));
            var field = Tprt.getResource("void_power");
            power.tool().getPersistentData().putInt(field, 90);
            power.player().tickCount = 9;
            power.tick(true, true);
            power.player().tickCount = 10;
            power.tick(false, false);
            h.assertTrue(inventory.getItem(3).getCount() == 4, "wrong void intake tick or slot");
            power.tick(true, true);
            power.tick(true, true);
            h.assertTrue(inventory.getItem(3).getCount() == 3 && power.tool().getPersistentData().getInt(field) == 100,
                    "inclusive void intake cap");
        }
        h.succeed();
    }
}
