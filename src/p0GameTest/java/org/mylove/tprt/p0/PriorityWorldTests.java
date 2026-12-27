package org.mylove.tprt.p0;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.mylove.tprt.ModUsed.Visual_Inspection;
import org.mylove.tprt.perf.ops.NativeOpsBridge;
import org.mylove.tprt.perf.ops.TprtNativeOps;
import org.mylove.tprt.utils.ModListUtil;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Set;
import java.util.UUID;

import static org.mylove.tprt.perf.ops.TprtNativeOps.ExecutionMode.*;

@GameTestHolder("tprt")
@PrefixGameTestTemplate(false)
public class PriorityWorldTests {
    private static Method soulTarget() throws ReflectiveOperationException {
        var type = Class.forName("org.mylove.tprt.compat.Cataclysm.Modifiers.Soul_puncture");
        var method = type.getDeclaredMethod("findAimTarget", Player.class, Vec3.class, Vec3.class, Set.class);
        method.setAccessible(true);
        return method;
    }

    private static LivingEntity homing(Method method, Player p, Set<UUID> hit) throws ReflectiveOperationException {
        return (LivingEntity) method.invoke(null, p, p.getEyePosition(), new Vec3(0, 0, 1), hit);
    }

    // A generated test structure can precede its chunk becoming visible to entity queries.
    // Keep all offsets (-2..12 on Z, -0.4..2 on X) in one already ticking chunk.
    static void positionObserver(GameTestHelper h, Player player, int belowCeiling) {
        var level = h.getLevel();
        int y = level.getMaxBuildHeight() - belowCeiling;
        var origin = new ChunkPos(h.absolutePos(new BlockPos(2, 1, 2)));
        var chunk = origin;
        if (!level.isPositionEntityTicking(origin.getMiddleBlockPosition(y))) {
            chunk = ChunkPos.rangeClosed(origin, 12)
                    .filter(c -> level.isPositionEntityTicking(c.getMiddleBlockPosition(y)))
                    .min(java.util.Comparator.comparingInt(origin::getChessboardDistance))
                    .orElseThrow(() -> new IllegalStateException("no ticking test chunk"));
        }
        player.moveTo(chunk.getMinBlockX() + 8.5, y, chunk.getMinBlockZ() + 2.5, 0, 0);
        h.assertTrue(level.isPositionEntityTicking(player.blockPosition()), "test area not ticking");
        System.out.println("[P6 observer] ticking=true offset=" + origin.getChessboardDistance(chunk));
    }

    @GameTest(template = "p0", batch = "p5-targets")
    public static void realCandidateOrderAndAlreadyHitTargets(GameTestHelper h) throws Exception {
        var p = h.makeMockPlayer();
        positionObserver(h, p, 96);
        var targets = new ArrayList<LivingEntity>();
        var old = TprtNativeOps.getMode();
        Method soul = ModListUtil.CALoaded ? soulTarget() : null;
        boolean nativeOps = NativeOpsBridge.isDirectOpsAvailable();
        try {
            for (int n : new int[]{0, 1, 2, 11, 12, 13, 15, 16, 17, 31, 32, 63, 64, 65, 66, 67,
                    127, 128, 129, 130, 131, 256}) {
                while (targets.size() < n) {
                    int i = targets.size();
                    var mob = java.util.Objects.requireNonNull(EntityType.HUSK.create(h.getLevel()));
                    mob.setPersistenceRequired();
                    mob.setNoAi(true);
                    // Insert directly at the final position. The first two share coordinates.
                    mob.moveTo(p.getX() + (i < 2 ? 0 : (i % 5 - 2) * .2),
                            p.getEyeY() - mob.getBbHeight() * .5,
                            p.getZ() + (i < 2 ? 6 : i % 4 == 0 ? -2 : 8 + i % 5));
                    targets.add(mob);
                    h.assertTrue(mob.chunkPosition().equals(p.chunkPosition()) && h.getLevel().addFreshEntity(mob),
                            "failed to insert target " + i + " at " + mob.position());
                    h.assertTrue(h.getLevel().getEntity(mob.getUUID()) == mob,
                            "target not visible " + i + " at " + mob.position());
                }
                var ordered = h.getLevel().getEntitiesOfClass(LivingEntity.class, p.getBoundingBox().inflate(32),
                        e -> e != p && e.isAlive() && !e.isSpectator() && !e.isAlliedTo(p));
                h.assertTrue(ordered.size() == n && ordered.containsAll(targets),
                        "candidate set differs at " + n + "/" + ordered.size() + " near " + p.position());
                var expected = ordered.stream().filter(e -> e.getZ() == p.getZ() + 6).findFirst().orElse(null);
                TprtNativeOps.setMode(FORCE_JAVA);
                var priority = Visual_Inspection.getPrioritizedEntityInCone(p, 32, 8, .75, .25);
                h.assertTrue(priority == expected, "priority tie order at " + n);
                if (soul != null) h.assertTrue(homing(soul, p, Set.of()) == expected, "soul tie order " + n);
                for (var mode : new TprtNativeOps.ExecutionMode[]{AUTO, FORCE_NATIVE}) {
                    TprtNativeOps.setMode(mode);
                    var visualMetrics = TprtNativeOps.CONE_BEST_PRIORITIZED.metrics();
                    var soulMetrics = TprtNativeOps.AIM_CONE_BEST.metrics();
                    long visualCalls = visualMetrics.nativeCalls();
                    long soulCalls = soulMetrics.nativeCalls();
                    h.assertTrue(Visual_Inspection.getPrioritizedEntityInCone(p, 32, 8, .75, .25) == priority,
                            "visual target drift at " + n + " " + mode);
                    boolean force = mode == FORCE_NATIVE;
                    h.assertTrue(visualMetrics.nativeCalls() - visualCalls == (nativeOps && n > 0 && (force || n >= 16) ? 1 : 0),
                            "priority routing at " + n);
                    if (soul != null) {
                        h.assertTrue(homing(soul, p, Set.of()) == expected, "homing target drift at " + n);
                        h.assertTrue(soulMetrics.nativeCalls() - soulCalls == (nativeOps && n > 0 && (force || n >= 12) ? 1 : 0),
                                "homing routing at " + n);
                        if (n > 1) {
                            var other = expected == targets.get(0) ? targets.get(1) : targets.get(0);
                            h.assertTrue(homing(soul, p, Set.of(expected.getUUID())) == other, "homing re-hit " + n);
                        }
                    }
                }
            }
        } finally {
            TprtNativeOps.setMode(old);
            targets.forEach(LivingEntity::discard);
        }
        h.succeed();
    }
}
