package org.mylove.tprt.p0;

import com.google.gson.Gson;
import com.sun.management.ThreadMXBean;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Husk;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.mylove.tprt.perf.ops.NativeOpsBridge;
import org.mylove.tprt.perf.ops.TprtNativeOps;
import org.mylove.tprt.pool.EntityPoolManager;
import org.mylove.tprt.pool.PoolEngine;
import org.mylove.tprt.pool.PoolEvents;
import org.mylove.tprt.pool.PoolPolicy;

import java.lang.invoke.MethodHandles;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Synchronous Forge server-thread probes. Each batch runs in a fixed world without advancing physics. */
@GameTestHolder("tprt")
@PrefixGameTestTemplate(false)
public class SceneProfile {
    private static final int WARM = 48, SAMPLES = 81;
    private static final long PREFIX = 0x545052545035L;
    private static final float STEP = 1f / 4096;
    private final ThreadMXBean memory = ManagementFactory.getPlatformMXBean(ThreadMXBean.class);
    private final List<Map<String, Object>> samples = new ArrayList<>();
    private final List<Integer> events = new ArrayList<>();
    private int drained;
    private long tick;

    @FunctionalInterface interface Operation { void run() throws Throwable; }

    private int measure(String key, int n, int calls, Operation action) throws Throwable {
        long id = Thread.currentThread().getId();
        for (int i = -WARM; i < SAMPLES; i++) {
            long before = memory.getThreadAllocatedBytes(id);
            long start = System.nanoTime();
            for (int k = 0; k < calls; k++) action.run();
            long ns = System.nanoTime() - start;
            long bytes = memory.getThreadAllocatedBytes(id) - before;
            if (i >= 0) samples.add(Map.of("task", key + "/" + n, "round", i,
                    "ns", ns, "bytes", bytes, "calls", calls));
        }
        return calls * (WARM + SAMPLES);
    }

    @SubscribeEvent public void count(PoolEvents.PoolDrainEvent event) {
        var id = event.getEntity().getUUID();
        if (id.getMostSignificantBits() == PREFIX) {
            boolean damage = id.getLeastSignificantBits() % 2 == 0;
            if (event.getDamageDrained() != (damage ? STEP : 0) || event.getHealDrained() != (damage ? 0 : STEP)) {
                throw new AssertionError("event amount");
            }
            drained++;
        }
    }

    private void pools(GameTestHelper h, List<Husk> mobs) throws Throwable {
        var backend = PoolEngine.backend();
        int n = mobs.size();
        for (var mob : mobs) EntityPoolManager.refreshPolicyNow(mob);
        drained = 0;
        measure("idle", n, 8192 / n, () -> EntityPoolManager.tickAllEntities(++tick));
        h.assertTrue(drained == 0, "empty pool event");
        var policy = PoolPolicy.builder().damageDrainRate(0).damageDrainFloor(STEP).damageDrainInterval(1)
                .healDrainRate(0).healDrainFloor(STEP).healDrainInterval(1)
                .fullHpMode(PoolPolicy.FullHpMode.DRAIN_OVERFLOW).build();
        for (int i = 0; i < n; i++) {
            var id = mobs.get(i).getUUID();
            backend.setPolicy(id, false, policy);
            if (i % 2 == 0) backend.addDamagePool(id, false, 32);
            else backend.addHealPool(id, false, 32);
        }
        int calls = measure("drain", n, 1024 / n, () -> EntityPoolManager.tickAllEntities(++tick));
        h.assertTrue(drained == calls * n, "expected " + calls * n + " events, got " + drained);
        events.add(drained);
        for (int i = 0; i < n; i++) {
            var row = backend.getPools(mobs.get(i).getUUID());
            h.assertTrue((i % 2 == 0 ? row.damagePool() : row.healPool()) == 32 - STEP * calls, "balance " + i);
            EntityPoolManager.onEntityDeath(mobs.get(i));
        }
    }

    private void probe(GameTestHelper h) throws Throwable {
        var owner = Class.forName("org.mylove.tprt.compat.Cataclysm.Modifiers.Soul_puncture");
        var method = owner.getDeclaredMethod("findAimTarget", Player.class, Vec3.class, Vec3.class, Set.class);
        method.setAccessible(true);
        var target = MethodHandles.lookup().unreflect(method);
        Player p = h.makeMockPlayer();
        var pos = h.absolutePos(new BlockPos(2, 1, 2));
        p.moveTo(pos.getX() + .5, pos.getY() + 64, pos.getZ() + .5, 0, 0);
        boolean p7 = System.getProperty("tprt.p7.host") != null;
        if (p7) PriorityWorldTests.positionObserver(h, p, 96);
        var eye = p.getEyePosition();
        var flight = new Vec3(0, 0, 1);
        Set<UUID> hits = Set.of();
        var mobs = new ArrayList<Husk>();
        var metric = TprtNativeOps.AIM_CONE_BEST.metrics();
        MinecraftForge.EVENT_BUS.register(this);
        try {
            for (int n : new int[]{12, 32, 64, 128, 256, 512}) {
                for (int i = mobs.size(); i < n; i++) {
                    var mob = new Husk(EntityType.HUSK, h.getLevel());
                    mob.setUUID(new UUID(PREFIX, i));
                    mob.setNoAi(true);
                    mob.setSilent(true);
                    // Keep the P7 samples in a single ticking chunk even at the edge of a test area.
                    double z = i == 0 ? 2 : i % 4 == 0 ? (p7 ? -1 : -3) : 5 + i % (p7 ? 8 : 10);
                    mob.moveTo(p.getX() + (i == 0 ? 0 : (i % 9 - 4) * .2),
                            eye.y - mob.getBbHeight() * .5, p.getZ() + z, 0, 0);
                    h.assertTrue(h.getLevel().addFreshEntity(mob), "spawn " + i);
                    mobs.add(mob);
                    if (p7) h.assertTrue(mob.chunkPosition().equals(p.chunkPosition())
                            && h.getLevel().getEntity(mob.getUUID()) == mob, "target not visible " + i);
                }
                var first = mobs.get(0);
                long before = metric.nativeCalls();
                int calls = measure("homing", n, 16384 / n, () -> {
                    var selected = (LivingEntity) target.invokeExact(p, eye, flight, hits);
                    if (selected != first) throw new AssertionError("changed target " + n);
                });
                h.assertTrue(metric.lastBatchSize() == n && metric.nativeCalls() - before == calls,
                        "foreign candidates or unexpected backend " + n + "/" + metric.lastBatchSize());
                if (n == 32 || n == 256) pools(h, mobs);
            }
        } finally {
            MinecraftForge.EVENT_BUS.unregister(this);
            mobs.forEach(mob -> { EntityPoolManager.onEntityDeath(mob); mob.discard(); });
        }
    }

    @GameTest(template = "p0", batch = "p5-scenes", timeoutTicks = 600)
    public static void scene(GameTestHelper h) throws Throwable {
        var test = new SceneProfile();
        boolean candidate = SceneProfile.class.getResource("/org/mylove/tprt/pool/PoolTickBatch.class") != null;
        h.assertTrue(candidate == Boolean.getBoolean("tprt.p5.candidate"), "wrong build");
        if (System.getProperty("tprt.p7.host") != null) candidate = Boolean.getBoolean("tprt.p7.host");
        h.assertTrue(PoolEngine.isNativeActive() && NativeOpsBridge.getCapabilityFlags() == 15
                && TprtNativeOps.getMode() == TprtNativeOps.ExecutionMode.AUTO, "wrong backend");
        if (!test.memory.isThreadAllocatedMemoryEnabled()) test.memory.setThreadAllocatedMemoryEnabled(true);
        test.probe(h);
        Files.writeString(Path.of(System.getProperty("tprt.p7.pools", System.getProperty("tprt.p5.scene"))), new Gson().toJson(
                Map.of("candidate", candidate, "warmup", WARM, "samples", test.samples, "drains", test.events)));
        h.succeed();
    }
}
