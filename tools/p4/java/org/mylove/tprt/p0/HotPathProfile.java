package org.mylove.tprt.p0;

import com.google.gson.Gson;
import com.sun.management.ThreadMXBean;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.event.entity.living.LivingHealEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.mylove.tprt.common.chtholly.ChthollyHudSyncManager;
import org.mylove.tprt.hooks.curio.TprtCurioEvents;
import org.mylove.tprt.perf.cache.TprtEntityStateCache;
import org.mylove.tprt.pool.PoolEngine;
import org.mylove.tprt.pool.PoolHudSyncManager;
import org.mylove.tprt.pool.PoolPolicy;
import slimeknights.tconstruct.library.tools.nbt.ToolStack;

import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

@GameTestHolder("tprt")
@PrefixGameTestTemplate(false)
public class HotPathProfile {
    private final ThreadMXBean memory = ManagementFactory.getPlatformMXBean(ThreadMXBean.class);
    private final List<Map<String, Object>> samples = new ArrayList<>();
    private final List<Map<String, Object>> fixtures = new ArrayList<>();

    private void measure(String name, int size, int calls, Runnable operation) {
        long id = Thread.currentThread().getId();
        for (int round = -18; round < 31; round++) {
            for (int trial = 0; trial < 2; trial++) {
                long before = memory.getThreadAllocatedBytes(id);
                long start = System.nanoTime();
                for (int i = 0; i < calls; i++) operation.run();
                long time = System.nanoTime() - start;
                long bytes = memory.getThreadAllocatedBytes(id) - before;
                if (round >= 0) samples.add(Map.of("task", name, "size", size, "round", round,
                        "arm", (round + trial) % 2, "ns", time, "bytes", bytes, "calls", calls));
            }
        }
    }

    static HudFixture loadout(GameTestHelper h, int size, int index) throws ReflectiveOperationException {
        var fixture = new HudFixture(h.getLevel(), Math.max(1, size), new UUID(0x54505254L, 1000 + index));
        if (size > 0) {
            var stack = HudFixture.item("endless_life", "down_to_the_bone", "strengthen_for_charm_endurance",
                    "strengthen_for_charm_ranged", "fortune_curio", "dwarf_power");
            for (int i = 0; i < size; i++) fixture.replace(i, stack.copy());
            for (int i = 0; i < (size == 1 ? 1 : 9); i++) fixture.player.getInventory().setItem(i, stack.copy());
        }
        return fixture;
    }

    private void profilePlayer(GameTestHelper h, int size) throws Exception {
        try (var fixture = loadout(h, size, size)) {
            var player = fixture.player;
            var tick = new LivingEvent.LivingTickEvent(player);
            var target = new Zombie(h.getLevel());
            var hurt = new LivingHurtEvent(target, h.getLevel().damageSources().playerAttack(player), 4f);
            var heal = new LivingHealEvent(player, 4f);
            var end = new TickEvent.PlayerTickEvent(TickEvent.Phase.END, player);
            player.tickCount = 4;
            var before = TprtEntityStateCache.snapshotTelemetry();
            var slots = TprtEntityStateCache.getCurioSlots(player, false);
            h.assertTrue(slots.size() == size, "Unexpected Curios inventory " + slots.size() + "/" + size);
            int entries = slots.stream().mapToInt(s -> ToolStack.from(s.stack).getModifierList().size()).sum();
            int calls = size == 0 ? 2048 : size == 1 ? 256 : 64;
            measure("curioTick", size, calls, () -> TprtCurioEvents.onLivingTick(tick));
            measure("curioHurt", size, calls, () -> {
                hurt.setAmount(4f);
                TprtCurioEvents.onLivingHurt(hurt);
            });
            measure("curioHeal", size, calls, () -> {
                heal.setAmount(4f);
                TprtCurioEvents.onLivingHeal(heal);
            });
            h.assertTrue(hurt.getAmount() == 4f + 2 * size, "missing damage effect " + hurt.getAmount());
            measure("chthollyHud", size, calls, () -> ChthollyHudSyncManager.onPlayerTick(end));
            measure("poolHud", size, calls, () -> PoolHudSyncManager.onPlayerTick(end));
            h.assertTrue(fixture.packets.size() == 2, "HUD resend " + fixture.packets.size());
            var after = TprtEntityStateCache.snapshotTelemetry();
            TprtEntityStateCache.onEntityLeaveLevel(new net.minecraftforge.event.entity.EntityLeaveLevelEvent(target, h.getLevel()));
            fixtures.add(Map.of("slots", size, "visitedPerEvent", entries, "damage", hurt.getAmount(),
                    "heal", heal.getAmount(), "rebuilds", after.curioCacheRebuilds() - before.curioCacheRebuilds(),
                    "packets", fixture.packets.stream().map(HexFormat.of()::formatHex).toList()));
        }
    }

    private void profilePool(int n, String task) {
        var ledger = PoolEngine.backend();
        var ids = new UUID[n];
        var hi = new long[n];
        var lo = new long[n];
        var hp = new float[n];
        var player = new boolean[n];
        var outputs = new float[4][n];
        var policy = PoolPolicy.builder().damageDrainRate(0).damageDrainFloor(1).damageDrainInterval(1)
                .healDrainRate(0).healDrainFloor(1).healDrainInterval(1)
                .fullHpMode(PoolPolicy.FullHpMode.DRAIN_OVERFLOW).build();
        int calls = Math.max(16, 2048 / n);
        long[] tick = {0};
        try {
            for (int i = 0; i < n; i++) {
                ids[i] = new UUID(0x54505254, i + 1);
                hi[i] = ids[i].getMostSignificantBits();
                lo[i] = ids[i].getLeastSignificantBits();
                hp[i] = 20;
                ledger.setPolicy(ids[i], false, policy);
                if (task.equals("drain")) ledger.addDamagePool(ids[i], false, 1000000);
                if (task.equals("overflow")) ledger.addHealPool(ids[i], false, 1000000);
            }
            measure(task, n, calls, () -> ledger.tickBatch(++tick[0], n, hi, lo, hp, hp, player,
                    outputs[0], outputs[1], outputs[2], outputs[3]));
            for (int i = 0; i < n; i++) {
                if (outputs[0][i] != (task.equals("drain") ? 1 : 0)
                        || outputs[1][i] != (task.equals("overflow") ? 1 : 0)) {
                    throw new AssertionError("unexpected pool outcome " + task);
                }
            }
        } finally {
            for (var id : ids) if (id != null) ledger.clearEntity(id);
        }
    }

    @GameTest(template = "p0", batch = "p4-profile", timeoutTicks = 600)
    public static void profile(GameTestHelper h) throws Exception {
        var profile = new HotPathProfile();
        if (!profile.memory.isThreadAllocatedMemoryEnabled()) profile.memory.setThreadAllocatedMemoryEnabled(true);
        for (int n : new int[]{0, 1, 8}) profile.profilePlayer(h, n);
        for (int n : new int[]{1, 32, 256}) {
            for (var state : List.of("idle", "drain", "overflow")) profile.profilePool(n, state);
        }
        var file = Path.of(System.getProperty("tprt.p0.report")).getParent().resolveSibling("p4/profile.json");
        Files.writeString(file, new Gson().toJson(Map.of("native", PoolEngine.isNativeActive(),
                "fixtures", profile.fixtures, "samples", profile.samples)));
        h.succeed();
    }
}
