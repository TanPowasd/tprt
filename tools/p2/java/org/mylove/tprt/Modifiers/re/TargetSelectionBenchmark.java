package org.mylove.tprt.Modifiers.re;

import com.google.gson.GsonBuilder;
import com.sun.management.ThreadMXBean;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.mylove.tprt.common.chtholly.ChthollyCombatHelper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Test-only. No attack, damage or spell is performed during measurement. */
@GameTestHolder("tprt")
@PrefixGameTestTemplate(false)
public class TargetSelectionBenchmark {
    private static final int WARMUP = 10;
    private static final int ROUNDS = 21;
    private static final int LOAD = 64;
    private static final int QUERIES = 64;
    private static final String[] VARIANTS = {"sort", "repeatSort", "scan"};
    private static volatile int sink;
    private final GameTestHelper helper;
    private final Player player;
    private final ThreadMXBean memory;
    private final long threadId = Thread.currentThread().getId();
    private final List<Map<String,Object>> samples = new ArrayList<>();
    private final Random random = new Random(0x54505254L);

    public TargetSelectionBenchmark() {
        // The Forge test holder needs no instance state; the active run uses the other constructor.
        helper = null;
        player = null;
        memory = null;
    }

    private TargetSelectionBenchmark(GameTestHelper h) {
        helper = h;
        player = h.makeMockPlayer();
        var origin = h.absolutePos(new BlockPos(2,1,2));
        player.moveTo(origin.getX() + .5, origin.getY(), origin.getZ() + .5);
        memory = ManagementFactory.getPlatformMXBean(ThreadMXBean.class);
        if (memory == null || !memory.isThreadAllocatedMemorySupported()) {
            throw new IllegalStateException("This benchmark requires allocation counters");
        }
        if (!memory.isThreadAllocatedMemoryEnabled()) memory.setThreadAllocatedMemoryEnabled(true);
    }

    private LivingEntity select(List<LivingEntity> candidates, boolean slash, boolean scan) {
        if (candidates.isEmpty()) return null;
        if (scan) {
            return slash ? TargetSelection.forSlash(player, candidates) : TargetSelection.forGuard(player, candidates);
        }
        if (slash) {
            candidates.sort(Comparator.<LivingEntity, Boolean>comparing(
                    e -> !(e instanceof Mob mob && mob.getTarget() == player))
                    .thenComparingDouble(player::distanceToSqr));
        } else {
            candidates.sort(Comparator.comparingDouble(player::distanceToSqr));
        }
        return candidates.get(0);
    }

    private void measureSelection(List<LivingEntity> candidates, boolean slash) {
        int n = candidates.size();
        int calls = Math.min(4096, 16384 / Math.max(1, n));
        var input = new ArrayList<ArrayList<LivingEntity>>(calls);
        for (int i = 0; i < calls; i++) input.add(new ArrayList<>(candidates));
        for (int round = -WARMUP; round < ROUNDS; round++) {
            // Identical shuffled input for both sort trials and the scan. List preparation is untimed.
            var order = new ArrayList<>(candidates);
            Collections.shuffle(order, random);
            var expected = select(new ArrayList<>(order), slash, false);
            helper.assertTrue(select(order, slash, true) == expected, "winner differs at N=" + n);
            for (int arm = 0; arm < 3; arm++) {
                int variant = Math.floorMod(round + arm, 3);
                for (var list : input) Collections.copy(list, order);
                int check = 0;
                long startBytes = memory.getThreadAllocatedBytes(threadId);
                long start = System.nanoTime();
                for (int i = 0; i < calls; i++) {
                    var winner = select(input.get(i), slash, variant == 2);
                    check += winner == null ? 0 : winner.getId();
                }
                long nanos = System.nanoTime() - start;
                long bytes = memory.getThreadAllocatedBytes(threadId) - startBytes;
                sink = check;
                helper.assertTrue(check == (expected == null ? 0 : expected.getId() * calls), "inconsistent selection");
                if (round >= 0) samples.add(Map.of("task", slash ? "slash" : "guard", "n", n,
                        "round", round, "arm", VARIANTS[variant], "nanos", nanos, "bytes", bytes, "calls", calls));
            }
        }
    }

    private final List<Zombie> crowd = new ArrayList<>();
    private static final int TICKS = 180;
    private int previousTick = -1;
    private int arm = -1;

    private void crowdTick(int index) {
        var level = helper.getLevel();
        var server = level.getServer();
        int now = server.getTickCount();
        if (previousTick >= 0 && index > 0) {
            helper.assertTrue(now == previousTick + 1, "server tick skipped");
            samples.add(Map.of("task", "serverTick", "n", LOAD, "round", (index-1)/3,
                    "arm", VARIANTS[arm], "nanos", server.tickTimes[previousTick % server.tickTimes.length], "calls", 1));
        }
        if (index == TICKS * 3) {
            crowd.forEach(Zombie::discard);
            writeReport();
            helper.succeed();
            return;
        }
        // Rotate order, not just A/B/A/B, to avoid pairing with every third or every tenth tick.
        int round = Math.floorDiv(index, 3);
        arm = Math.floorMod(index + round, 3);
        previousTick = now;
        long startBytes = memory.getThreadAllocatedBytes(threadId);
        long start = System.nanoTime();
        int check = 0;
        for (int j = 0; j < QUERIES; j++) {
            boolean slash = (j & 1) == 0;
            double radius = slash ? before_i_vanish.AUTO_SLASH_RADIUS : even_as_the_sun_sets.GUARD_RADIUS;
            var box = player.getBoundingBox().inflate(radius, 3, radius);
            var list = level.getEntitiesOfClass(LivingEntity.class, box, e ->
                    ChthollyCombatHelper.isValidHostileTarget(player, e) && e instanceof Enemy);
            if (list.size() != LOAD) helper.fail("crowd changed: " + list.size());
            check += select(list, slash, arm == 2).getId();
        }
        long nanos = System.nanoTime() - start;
        long bytes = memory.getThreadAllocatedBytes(threadId) - startBytes;
        sink = check;
        if (index >= 0) samples.add(Map.of("task", "worldQuery", "n", LOAD, "round", round,
                "arm", VARIANTS[arm], "nanos", nanos, "bytes", bytes, "calls", QUERIES));
        helper.runAfterDelay(1, () -> crowdTick(index+1));
    }

    private void writeReport() {
        var out = Path.of(System.getProperty("tprt.p0.report")).getParent().resolveSibling("p2/timings.json");
        try {
            Files.createDirectories(out.getParent());
            Files.writeString(out, new GsonBuilder().create().toJson(samples));
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    @GameTest(template = "p0", batch = "p2-measure", timeoutTicks = 900)
    public static void timeTargeting(GameTestHelper h) {
        var test = new TargetSelectionBenchmark(h);
        var all = new ArrayList<LivingEntity>();
        // 8x8 stationary group inside the test box. Further entities are used only by the list tests.
        for (int i = 0; i < 256; i++) {
            var mob = new Zombie(h.getLevel());
            mob.setNoAi(true);
            mob.setNoGravity(true);
            mob.setInvulnerable(true);
            mob.setPersistenceRequired();
            mob.setSilent(true);
            mob.moveTo(test.player.getX() + (i % 8 - 3.5) * .61, test.player.getY(),
                    test.player.getZ() + (i / 8 % 8 - 3.5) * .61);
            if (i % 4 == 0) mob.setTarget(test.player);
            all.add(mob);
            if (i < LOAD) {
                h.getLevel().addFreshEntity(mob);
                test.crowd.add(mob);
            }
        }
        // Exercise both comparators and both single-pass paths before measuring tiny inputs.
        for (int n : new int[]{0,1,8,64,256,8}) {
            test.measureSelection(all.subList(0,n), false);
            test.measureSelection(all.subList(0,n), true);
        }
        test.samples.clear();
        for (int n : new int[]{0,1,8,64,256}) {
            test.measureSelection(all.subList(0,n), false);
            test.measureSelection(all.subList(0,n), true);
        }
        h.runAfterDelay(1, () -> test.crowdTick(-60));
    }
}
