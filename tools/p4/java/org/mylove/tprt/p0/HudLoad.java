package org.mylove.tprt.p0;

import com.google.gson.Gson;
import com.sun.management.ThreadMXBean;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.mylove.tprt.common.chtholly.ChthollyHudSyncManager;
import org.mylove.tprt.perf.cache.TprtEntityStateCache;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Map;

/** One invocation per simulated player and game tick, with the actual four-tick server throttle. */
@GameTestHolder("tprt")
@PrefixGameTestTemplate(false)
public class HudLoad {
    private static final boolean LONG = Boolean.getBoolean("tprt.p4.sustained");
    private static final int WARMUP = LONG ? 2400 : 120;
    private static final int COUNT = LONG ? 6000 : 360;
    private static final int PLAYERS = 64;
    private static final byte[] EMPTY = HexFormat.of().parseHex("0200010000000000000000000000000000000000");
    private static final byte[] WORN = HexFormat.of().parseHex("0200010000000100000000010000000000000000");

    private final ThreadMXBean memory = ManagementFactory.getPlatformMXBean(ThreadMXBean.class);
    private final long thread = Thread.currentThread().getId();
    private final HudFixture[] fixtures = new HudFixture[PLAYERS];
    private final TickEvent.PlayerTickEvent[] ticks = new TickEvent.PlayerTickEvent[PLAYERS];
    private final ItemStack[] swaps = new ItemStack[PLAYERS];
    private final boolean[] sent = new boolean[PLAYERS];
    private final long[] hudNanos = new long[COUNT];
    private final long[] hudBytes = new long[COUNT];
    private final long[] serverNanos = new long[COUNT];
    private int previous;
    private int packets;
    private long gcStart;
    private long start;

    @GameTest(template = "p0", batch = "p4-load", timeoutTicks = 10000)
    public static void sustainedHud(GameTestHelper h) throws Exception {
        boolean reference = Boolean.getBoolean("tprt.p4.reference");
        boolean helperLoaded = HudLoad.class.getClassLoader()
                .getResource("org/mylove/tprt/Modifiers/re/ChthollyCarrier.class") != null;
        h.assertTrue(reference != helperLoaded, "benchmark did not load the requested implementation");
        var load = new HudLoad();
        if (!load.memory.isThreadAllocatedMemoryEnabled()) load.memory.setThreadAllocatedMemoryEnabled(true);
        for (int i = 0; i < PLAYERS; i++) {
            // 16 empty, 16 light, 16 full, 16 full with a swap every second.
            var f = HotPathProfile.loadout(h, i < 16 ? 0 : i < 32 ? 1 : 8, 64 + i);
            load.fixtures[i] = f;
            load.ticks[i] = new TickEvent.PlayerTickEvent(TickEvent.Phase.END, f.player);
            if (i >= 48) load.swaps[i] = HudFixture.item("dwarf_power", "happiest_girl_in_the_world", "elegy_of_world_end");
        }
        h.runAfterDelay(1, () -> load.tick(h, 0));
    }

    private void tick(GameTestHelper h, int index) {
        var server = h.getLevel().getServer();
        int now = server.getTickCount();
        int row = index - WARMUP;
        if (index > 0) h.assertTrue(now == previous + 1, "skipped server tick");
        if (row > 0) serverNanos[row - 1] = server.tickTimes[previous % server.tickTimes.length];
        if (row == COUNT) {
            finish(h);
            return;
        }
        previous = now;
        if (row == 0) {
            gcStart = collections();
            start = System.nanoTime();
        }
        boolean active = index / 20 % 2 != 0;
        for (int i = 0; i < PLAYERS; i++) {
            var f = fixtures[i];
            f.player.tickCount = index + i;
            if (index != 0 && index % 20 == 0 && i >= 48) {
                swaps[i] = f.replace(7, swaps[i]).getFrom();
            }
        }
        long allocation = memory.getThreadAllocatedBytes(thread);
        long begin = System.nanoTime();
        for (var event : ticks) ChthollyHudSyncManager.onPlayerTick(event);
        long elapsed = System.nanoTime() - begin;
        long bytes = memory.getThreadAllocatedBytes(thread) - allocation;
        if (row >= 0) {
            hudNanos[row] = elapsed;
            hudBytes[row] = bytes;
        }
        for (int i = 0; i < PLAYERS; i++) {
            var f = fixtures[i];
            boolean worn = i >= 48 && active;
            if (index == 0 || (f.player.tickCount % 4 == 0 && worn != sent[i])) {
                h.assertTrue(f.packets.size() == 1 && Arrays.equals(f.packets.get(0), worn ? WORN : EMPTY),
                        "missing or wrong payload for player " + i + " tick " + index);
                f.packets.clear();
                sent[i] = worn;
                if (row >= 0) packets++;
            }
            if (!f.packets.isEmpty()) h.fail("unexpected HUD packet");
        }
        h.runAfterDelay(1, () -> tick(h, index + 1));
    }

    private static long collections() {
        return ManagementFactory.getGarbageCollectorMXBeans().stream().mapToLong(gc -> gc.getCollectionCount()).sum();
    }

    private void finish(GameTestHelper h) {
        long elapsed = System.nanoTime() - start;
        long gc = collections() - gcStart;
        // Other entities enter and leave the world during this load test. Measure only this synchronous teardown.
        int before = TprtEntityStateCache.snapshotTelemetry().trackedServerCurios();
        for (var f : fixtures) f.close();
        int removed = before - TprtEntityStateCache.snapshotTelemetry().trackedServerCurios();
        h.assertTrue(removed == PLAYERS, "expected 64 cache removals, got " + removed);
        h.assertTrue(packets == COUNT / 20 * 16, "packet cadence");
        var file = Path.of(System.getProperty("tprt.p0.report")).getParent().resolveSibling("p4/ticks.json");
        try {
            Files.writeString(file, new Gson().toJson(Map.of("reference", Boolean.getBoolean("tprt.p4.reference"),
                    "warmup", WARMUP, "players", PLAYERS, "measuredNanos", elapsed, "collections", gc,
                    "hudNanos", hudNanos, "hudBytes", hudBytes, "serverNanos", serverNanos,
                    "packets", packets, "packetBytes", packets * EMPTY.length)));
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
        h.succeed();
    }
}
