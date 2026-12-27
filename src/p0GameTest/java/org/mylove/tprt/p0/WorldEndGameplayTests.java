package org.mylove.tprt.p0;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.mylove.tprt.Modifiers.exclusive.Precision_stab;
import org.mylove.tprt.Modifiers.re.what_do_you_do_at_the_end_of_the_world;
import slimeknights.tconstruct.library.tools.nbt.ToolStack;

import java.util.UUID;

import static org.mylove.tprt.Modifiers.re.what_do_you_do_at_the_end_of_the_world.getHudSnapshot;

@GameTestHolder("tprt")
@PrefixGameTestTemplate(false)
public class WorldEndGameplayTests {
    @GameTest(template = "p0", batch = "p6-floor")
    public static void oneHitFloorOnlyForMatchingAttacker(GameTestHelper h) throws Exception {
        // No SakuraTinker item is registered here. Exercise the second stage with an explicit hit record.
        var remember = Precision_stab.class.getDeclaredMethod("remember", UUID.class, UUID.class, float.class);
        remember.setAccessible(true);
        var a = h.makeMockSurvivalPlayer();
        var b = h.makeMockSurvivalPlayer();
        var target = new Cow(EntityType.COW, h.getLevel());
        var first = new LivingDamageEvent(target, a.damageSources().playerAttack(a), 1);
        var other = new LivingDamageEvent(target, b.damageSources().playerAttack(b), 1);
        var next = new LivingDamageEvent(target, a.damageSources().playerAttack(a), 1);
        remember.invoke(null, target.getUUID(), a.getUUID(), 6f);
        MinecraftForge.EVENT_BUS.post(other);
        MinecraftForge.EVENT_BUS.post(first);
        MinecraftForge.EVENT_BUS.post(next);
        h.assertTrue(other.getAmount() == 1 && first.getAmount() == 6 && next.getAmount() == 1, "floor owner or reuse");
        h.succeed();
    }

    @GameTest(template = "p0", batch = "p8-rewind")
    public static void anchorRewindAndSlotIdentity(GameTestHelper h) throws Exception {
        var type = what_do_you_do_at_the_end_of_the_world.class;
        var damage = type.getDeclaredMethod("onLivingDamage", LivingDamageEvent.class);
        var tick = type.getDeclaredMethod("onPlayerTick", TickEvent.PlayerTickEvent.class);
        damage.setAccessible(true);
        tick.setAccessible(true);
        try (var f = new HudFixture(h.getLevel(), 2);
             var worn = ArmorGameplayTests.Worn.wear(f.player, "what_do_you_do_at_the_end_of_the_world", 1)) {
            var p = f.player;
            var level = h.getLevel();
            var origin = h.absolutePos(new BlockPos(2, 1, 2));
            var pos = new Vec3(origin.getX() + .5, level.getMaxBuildHeight() - 30, origin.getZ() + .5);
            p.moveTo(pos.x, pos.y, pos.z, 0, 0);
            p.setHealth(20);
            p.getFoodData().setFoodLevel(17);
            p.getFoodData().setSaturation(4);
            var hand = new ItemStack(Items.IRON_SWORD);
            hand.setDamageValue(12);
            p.setItemInHand(InteractionHand.MAIN_HAND, hand);
            p.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.IRON_PICKAXE));
            var charm = HudFixture.item("dwarf_power");
            var spare = HudFixture.item("fortune_curio");
            ToolStack.from(charm).setDamage(5);
            ToolStack.from(spare).setDamage(9);
            f.replace(0, charm);
            f.replace(1, spare);
            h.assertTrue(getHudSnapshot(p).totalLevel() == 1 && getHudSnapshot(p).phase() == 1, "initial armor");
            var source = p.damageSources().generic();
            var kill = new LivingDamageEvent(p, p.damageSources().genericKill(), 100);
            damage.invoke(null, kill);
            h.assertTrue(kill.getAmount() == 100 && getHudSnapshot(p).phase() == 1, "kill bypass");
            for (int i = 0; i < 3; i++) {
                var event = new LivingDamageEvent(p, source, 100);
                damage.invoke(null, event);
                float expected = new float[]{10, 5, 4}[i];
                h.assertTrue(event.getAmount() == expected, "damage " + i + " " + event.getAmount());
                p.setHealth(p.getHealth() - event.getAmount());
                var hud = getHudSnapshot(p);
                h.assertTrue(hud.phase() == (i == 2 ? 3 : 2) && hud.poolTenths() == new int[]{0, 50, 110}[i],
                        "phase " + i + " " + hud);
            }
            h.assertTrue(p.getHealth() == 1 && getHudSnapshot(p).berserkSec() == 6, "lethal intercept");
            hand.setDamageValue(51);
            var swapped = new ItemStack(Items.DIAMOND_SWORD);
            swapped.setDamageValue(39);
            p.setItemInHand(InteractionHand.OFF_HAND, swapped);
            ToolStack.from(charm).setDamage(30);
            ToolStack.from(spare).setDamage(2);
            p.getFoodData().setFoodLevel(5);
            p.getFoodData().setSaturation(1);
            p.addEffect(new MobEffectInstance(MobEffects.POISON, 500));
            p.setPos(pos.add(5, 0, 0));
            var block = BlockPos.containing(pos);
            var old = level.getBlockState(block);
            h.assertTrue(old.isAir(), "anchor area occupied");
            try {
                level.setBlockAndUpdate(block, Blocks.STONE.defaultBlockState());
                var end = new TickEvent.PlayerTickEvent(TickEvent.Phase.END, p);
                for (int i = 0; i < 119; i++) tick.invoke(null, end);
                h.assertTrue(getHudSnapshot(p).phase() == 3 && hand.getDamageValue() == 51, "early rewind");
                tick.invoke(null, end);
                var hud = getHudSnapshot(p);
                h.assertTrue(hud.phase() == 1 && hud.cdSec() == 60 && hud.poolTenths() == 0 && p.getHealth() == 10,
                        "rewind state " + hud + " hp=" + p.getHealth());
                h.assertTrue(hand.getDamageValue() == 12 && swapped.getDamageValue() == 39
                        && ToolStack.from(charm).getDamage() == 5 && ToolStack.from(spare).getDamage() == 2,
                        "wrong slot identity or repairs reverted");
                h.assertTrue(p.getFoodData().getFoodLevel() == 17 && p.getFoodData().getSaturationLevel() == 4
                        && !p.hasEffect(MobEffects.POISON) && p.invulnerableTime >= 40, "rewind supplies");
                h.assertTrue(p.position().distanceTo(pos.add(0, 1, 0)) < .00001, "blocked anchor " + p.position());
            } finally {
                level.setBlockAndUpdate(block, old);
            }
        }
        h.succeed();
    }
}
