package org.mylove.tprt.p0;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.mylove.tprt.compat.Cataclysm.Modifiers.Soul_puncture;
import org.mylove.tprt.utils.ModListUtil;

/** Real server time, controlled flight positions. No sleeping, reflection or writes to the world clock. */
@GameTestHolder("tprt")
@PrefixGameTestTemplate(false)
public class FlightDeadlineTests {
    private static void sample(GameTestHelper h, Player player, Arrow shot, int age, boolean turns) {
        var level = h.getLevel();
        var pos = player.getEyePosition().add(0, 0, age - 100);
        var target = h.spawn(EntityType.HUSK, h.relativeVec(pos.add(2, 0, 8)));
        var control = new Arrow(level, player);
        try {
            target.setNoAi(true);
            target.setPos(pos.x + 2, pos.y - target.getBbHeight() * .5, pos.z + 8);
            target.setDeltaMovement(Vec3.ZERO);
            for (var arrow : new Arrow[]{shot, control}) {
                arrow.setPos(pos);
                arrow.setDeltaMovement(0, 0, 2);
                arrow.hurtMarked = false;
            }
            shot.tickCount = age;
            Soul_puncture.trackArrow(player, control);
            Soul_puncture.tickTracked(level, player);
            h.assertTrue(control.hurtMarked && control.getDeltaMovement().x > 0, "no target at " + age);
            h.assertTrue(shot.hurtMarked == turns && (turns
                    ? shot.getDeltaMovement().equals(control.getDeltaMovement())
                    : shot.getDeltaMovement().equals(new Vec3(0, 0, 2))), "turn at " + age);
        } finally {
            control.discard();
            target.discard();
            Soul_puncture.tickTracked(level, player);
        }
    }

    @GameTest(template = "p0", batch = "p8-flight", timeoutTicks = 660)
    public static void replacementKeepsBothDeadlines(GameTestHelper h) {
        if (!ModListUtil.CALoaded) { h.succeed(); return; }
        var level = h.getLevel();
        var player = h.makeMockPlayer();
        PriorityWorldTests.positionObserver(h, player, 96);
        var original = new Arrow(level, player);
        var replacement = new Arrow(level, player);
        var victim = new Cow(EntityType.COW, level);
        long start = level.getGameTime();
        Soul_puncture.trackArrow(player, original);
        h.assertTrue(!Soul_puncture.recordHit(original, victim), "first hit");
        h.runAfterDelay(99, () -> {
            h.assertTrue(level.getGameTime() == start + 99, "transfer time");
            Soul_puncture.transferTracking(original, replacement);
            Soul_puncture.trackArrow(player, replacement);
            original.discard();
            h.assertTrue(Soul_puncture.recordHit(replacement, victim), "transfer lost history");
        });
        for (int age : new int[]{100, 101}) {
            h.runAfterDelay(age, () -> {
                h.assertTrue(level.getGameTime() == start + age, "turn time " + age);
                sample(h, player, replacement, age, age == 100);
                h.assertTrue(Soul_puncture.recordHit(replacement, victim), "premature reset " + age);
            });
        }
        for (int age : new int[]{600, 601}) {
            h.runAfterDelay(age, () -> {
                h.assertTrue(level.getGameTime() == start + age, "history time " + age);
                replacement.tickCount = age;
                replacement.setPos(player.getEyePosition().add(0, 0, age - 598));
                Soul_puncture.tickTracked(level, player);
                h.assertTrue(Soul_puncture.recordHit(replacement, victim) == (age == 600), "history at " + age);
                if (age == 601) {
                    replacement.discard();
                    victim.discard();
                    System.out.println("[P8 flight] transfer=99 turns=100 stops=101 remembers=600 expires=601");
                    h.succeed();
                }
            });
        }
    }
}
