package org.mylove.tprt.p0;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.event.entity.living.LivingHealEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.living.LootingLevelEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.mylove.tprt.Modifiers.re.elegy_of_world_end;
import org.mylove.tprt.hooks.curio.TprtCurioEvents;
import slimeknights.tconstruct.library.tools.nbt.ToolStack;

@GameTestHolder("tprt")
@PrefixGameTestTemplate(false)
public class CombatChainTests {
    @GameTest(template = "p0", batch = "p8-damage")
    public static void projectileThenAttackerThenDefender(GameTestHelper h) throws Exception {
        try (var first = new HudFixture(h.getLevel(), 3); var second = new HudFixture(h.getLevel(), 1)) {
            var a = first.player;
            var b = second.player;
            var arrow = new Arrow(h.getLevel(), a);
            var cause = a.damageSources().arrow(arrow, a);
            var flat = HudFixture.item("down_to_the_bone", "strengthen_for_charm_ranged");
            boolean glass = Boolean.getBoolean("tprt.p0.extended");
            var mult = glass ? HudFixture.item("body_like_glass", "strengthen_for_charm_ranged")
                    : HudFixture.item("strengthen_for_charm_ranged");
            float outgoing = glass ? 1.35f : 1;
            float incoming = glass ? 2 : 1;
            first.replace(0, flat);
            first.replace(1, mult);
            first.replace(2, HudFixture.item("fortune_curio"));
            if (glass) second.replace(0, HudFixture.item("body_like_glass"));
            var ranged = new LivingHurtEvent(b, cause, 10);
            TprtCurioEvents.onLivingHurt(ranged);
            float twice = (float) ((float) (10 * 1.04) * 1.04);
            h.assertTrue(ranged.getAmount() == (twice + 2) * outgoing * incoming, "ranged fold " + ranged.getAmount());
            var melee = new LivingHurtEvent(b, a.damageSources().playerAttack(a), 10);
            TprtCurioEvents.onLivingHurt(melee);
            h.assertTrue(melee.getAmount() == (10 + 2) * outgoing * incoming, "melee incorrectly used projectile hooks");
            var loot = new LootingLevelEvent(b, cause, 3);
            TprtCurioEvents.onLootingLevel(loot);
            h.assertTrue(loot.getLootingLevel() == 4, "looting lost its starting level");
            first.replace(0, mult);
            first.replace(1, flat);
            var swapped = new LivingHurtEvent(b, cause, 10);
            TprtCurioEvents.onLivingHurt(swapped);
            h.assertTrue(swapped.getAmount() == (twice * outgoing + 2) * incoming, "slot order after swap");
            flat.getOrCreateTag().putBoolean(ToolStack.TAG_BROKEN, true);
            second.replace(0, ItemStack.EMPTY);
            var broken = new LivingHurtEvent(b, cause, 10);
            TprtCurioEvents.onLivingHurt(broken);
            h.assertTrue(broken.getAmount() == (float) (10 * 1.04) * outgoing, "broken slot or stale defender");
            first.replace(0, ItemStack.EMPTY);
            var off = new LivingHurtEvent(b, cause, 10);
            TprtCurioEvents.onLivingHurt(off);
            h.assertTrue(off.getAmount() == 10, "empty attack retained bonus");
            arrow.discard();
        }
        h.succeed();
    }

    @GameTest(template = "p0", batch = "p8-equipment")
    public static void equipmentCleanupAndHealOrder(GameTestHelper h) throws Exception {
        try (var f = new HudFixture(h.getLevel(), 2)) {
            var p = f.player;
            TprtCurioEvents.onCurioChange(f.replace(0, HudFixture.item("dwarf_power")));
            h.assertTrue(p.hasEffect(MobEffects.DIG_SPEED), "haste not applied");
            TprtCurioEvents.onCurioChange(f.replace(0, HudFixture.item("endless_life")));
            h.assertTrue(!p.hasEffect(MobEffects.DIG_SPEED), "old haste survived replacement");
            f.replace(1, HudFixture.item("strengthen_for_charm_endurance"));
            TprtCurioEvents.onLivingTick(new LivingEvent.LivingTickEvent(p));
            var regen = p.getEffect(MobEffects.REGENERATION);
            h.assertTrue(regen != null && regen.getAmplifier() == 2, "regen level");
            var heal = new LivingHealEvent(p, 3.125f);
            TprtCurioEvents.onLivingHeal(heal);
            h.assertTrue(heal.getAmount() == (float) ((float) (3.125 * 1.5) * 1.04), "heal fold");
            TprtCurioEvents.onCurioChange(f.replace(0, ItemStack.EMPTY));
            TprtCurioEvents.onCurioChange(f.replace(1, ItemStack.EMPTY));
            h.assertTrue(!p.hasEffect(MobEffects.REGENERATION), "regen survived removal");
            var after = new LivingHealEvent(p, 3.125f);
            TprtCurioEvents.onLivingHeal(after);
            h.assertTrue(after.getAmount() == 3.125f, "stale heal modifier");
        }
        h.succeed();
    }

    @GameTest(template = "p0", batch = "p8-elegy")
    public static void independentMarksAndDetonation(GameTestHelper h) throws Exception {
        var tick = elegy_of_world_end.class.getDeclaredMethod("onPlayerTick", TickEvent.PlayerTickEvent.class);
        tick.setAccessible(true);
        var enemy = h.spawn(EntityType.HUSK, 2, 1, 2);
        enemy.setNoAi(true);
        try (var a = new HudFixture(h.getLevel(), 0); var b = new HudFixture(h.getLevel(), 0)) {
            var p = a.player;
            var q = b.player;
            for (var player : new net.minecraft.world.entity.player.Player[]{p, q}) {
                player.setItemInHand(InteractionHand.MAIN_HAND, HudFixture.item("elegy_of_world_end"));
                MinecraftForge.EVENT_BUS.post(new LivingDamageEvent(enemy, player.damageSources().playerAttack(player),
                        player == p ? 10 : 5));
            }
            h.assertTrue(elegy_of_world_end.getHudSnapshot(p).maxStoredTenths() == 40
                    && elegy_of_world_end.getHudSnapshot(q).maxStoredTenths() == 20, "cross-owner storage");
            q.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            tick.invoke(null, new TickEvent.PlayerTickEvent(TickEvent.Phase.END, q));
            q.setItemInHand(InteractionHand.MAIN_HAND, HudFixture.item("elegy_of_world_end"));
            h.assertTrue(elegy_of_world_end.getHudSnapshot(q).activeTargets() == 0, "unequip did not clear owner");
            var end = new TickEvent.PlayerTickEvent(TickEvent.Phase.END, p);
            float hp = enemy.getHealth();
            p.setHealth(12);
            for (int i = 1; i <= 100; i++) {
                tick.invoke(null, end);
                var hud = elegy_of_world_end.getHudSnapshot(p);
                if (i < 100) {
                    h.assertTrue(hud.activeTargets() == 1 && hud.maxStoredTenths() == 40
                            && hud.remainSec() == (119 - i) / 20, "timer or recursive mark at " + i);
                } else h.assertTrue(hud.activeTargets() == 0, "expired mark");
                if (i % 20 == 0) hp -= i == 100 ? 4 : 1.2f;
                h.assertTrue(Math.abs(enemy.getHealth() - hp) < .001f, "pulse " + i + " got " + enemy.getHealth());
            }
            tick.invoke(null, end);
            h.assertTrue(Math.abs(p.getHealth() - 12.8f) < .001f && Math.abs(enemy.getHealth() - hp) < .001f,
                    "reward or repeated detonation");
        } finally {
            enemy.discard();
        }
        h.succeed();
    }
}
