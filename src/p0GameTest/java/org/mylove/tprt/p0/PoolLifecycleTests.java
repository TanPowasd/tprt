package org.mylove.tprt.p0;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.Tag;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.mylove.tprt.pool.EntityPoolManager;
import org.mylove.tprt.pool.PoolBackend;
import org.mylove.tprt.pool.PoolConfig;
import org.mylove.tprt.pool.PoolEngine;
import org.mylove.tprt.pool.PoolEvents;
import org.mylove.tprt.pool.PoolHudSyncManager;
import org.mylove.tprt.pool.PoolPolicy;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

@GameTestHolder("tprt")
@PrefixGameTestTemplate(false)
public class PoolLifecycleTests {
    private record Drain(UUID id, float damage, float heal, boolean token) {}

    public static final class Listener {
        private final List<Drain> events = new ArrayList<>();
        boolean replayLastTick;

        @SubscribeEvent public void onDrain(PoolEvents.PoolDrainEvent event) {
            var e = event.getEntity();
            events.add(new Drain(e.getUUID(), event.getDamageDrained(), event.getHealDrained(),
                    EntityPoolManager.hasActiveToken(e)));
            if (replayLastTick) {
                replayLastTick = false;
                EntityPoolManager.tickAllEntities(123);
            }
        }
    }

    private static void checkHud(GameTestHelper h, HudFixture f, int tick, int dmg, int heal) {
        f.player.tickCount = tick;
        PoolHudSyncManager.onPlayerTick(new TickEvent.PlayerTickEvent(TickEvent.Phase.END, f.player));
        byte[] expected = {3, 1, (byte) dmg, (byte) heal, 0};
        h.assertTrue(f.packets.size() == 1 && Arrays.equals(expected, f.packets.remove(0)),
                "mixed HUD recipient or payload at " + tick);
    }

    @GameTest(template = "p0", batch = "p5-pool")
    public static void twoPlayersDrainOnceAndLogoutIndependently(GameTestHelper h) throws Exception {
        var backend = PoolEngine.backend();
        var listener = new Listener();
        var policy = PoolPolicy.builder().allowNeutralize(false).damageDrainInterval(3).healDrainInterval(2)
                .damageDrainRate(0).damageDrainFloor(.75f).healDrainRate(0).healDrainFloor(1.25f)
                .fullHpMode(PoolPolicy.FullHpMode.DRAIN_OVERFLOW).build();
        try (var first = new HudFixture(h.getLevel(), 0); var second = new HudFixture(h.getLevel(), 0)) {
            var p = first.player;
            var q = second.player;
            var a = p.getUUID();
            var b = q.getUUID();
            EntityPoolManager.onPlayerLogin(p);
            EntityPoolManager.onPlayerLogin(q);
            backend.setPolicy(a, true, policy);
            backend.setPolicy(b, true, policy);
            backend.addDamagePool(a, true, 4.5f);
            backend.addHealPool(a, true, 5.25f);
            backend.addHealPool(b, true, 6.75f);
            MinecraftForge.EVENT_BUS.register(listener);
            try {
                EntityPoolManager.tickAllEntities(120);
                EntityPoolManager.tickAllEntities(120);
                EntityPoolManager.tickAllEntities(121);
                var events = listener.events;
                h.assertTrue(events.size() == 2 && events.contains(new Drain(a, .75f, 1.25f, false))
                        && events.contains(new Drain(b, 0, 1.25f, false)), "drain ownership or duplicate " + events);
                h.assertTrue(backend.getPools(a).equals(new PoolBackend.PoolLevels(3.75f, 4, 0)), "first pool balance");
                h.assertTrue(backend.getPools(b).equals(new PoolBackend.PoolLevels(0, 5.5f, 0)), "second pool balance");
                checkHud(h, first, 1, 38, 40);
                checkHud(h, second, 1, 0, 55);
                EntityPoolManager.onPlayerLogout(q);
                PoolHudSyncManager.onPlayerLogout(new PlayerEvent.PlayerLoggedOutEvent(q));
                h.assertTrue(backend.getPools(b).healPool() == 0 && q.getPersistentData().getFloat("tprt_pool_heal") == 5.5f,
                        "logout must save then clear");
                EntityPoolManager.tickAllEntities(122);
                listener.replayLastTick = true;
                EntityPoolManager.tickAllEntities(123);
                h.assertTrue(!listener.replayLastTick && events.size() == 4 && events.get(2).equals(new Drain(a, 0, 1.25f, false))
                        && events.get(3).equals(new Drain(a, .75f, 0, false)), "intervals or stale row " + events);
                checkHud(h, first, 4, 30, 28);
                EntityPoolManager.onPlayerLogin(q);
                checkHud(h, second, 2, 0, 55);
                h.assertTrue(backend.getPools(b).healPool() == 5.5f && backend.getPools(a).damagePool() == 3,
                        "a reconnect affected another player's pools");
            } finally {
                MinecraftForge.EVENT_BUS.unregister(listener);
            }
        }
        h.succeed();
    }

    @GameTest(template = "p0", batch = "p5-pool")
    public static void cloneAndDeathRespectOldKeysAndIdentity(GameTestHelper h) throws Exception {
        var id = UUID.randomUUID();
        try (var old = new HudFixture(h.getLevel(), 0, id); var next = new HudFixture(h.getLevel(), 0, id)) {
            var backend = PoolEngine.backend();
            var data = next.player.getPersistentData();
            data.putString("p5_other", "kept");
            EntityPoolManager.onPlayerLogin(old.player);
            backend.addDamagePool(id, true, 15.25f);
            EntityPoolManager.onPlayerClone(old.player, next.player, false);
            h.assertTrue(data.contains("tprt_pool_checksum", Tag.TAG_LONG) && data.getFloat("tprt_pool_damage") == 15.25f
                    && backend.getPools(id).damagePool() == 15.25f, "non-death clone");
            EntityPoolManager.onPlayerClone(old.player, next.player, true);
            h.assertTrue(backend.getPools(id).equals(new PoolBackend.PoolLevels(0, 0, 0))
                    && !data.contains("tprt_pool_damage") && !data.contains("tprt_pool_heal")
                    && !data.contains("tprt_pool_checksum") && data.getString("p5_other").equals("kept"), "death clone");
        }
        h.succeed();
    }

    @GameTest(template = "p0", batch = "p5-pool")
    public static void poolPolicyFromRealSlotsAndBatchGrowth(GameTestHelper h) throws Exception {
        try (var f = new HudFixture(h.getLevel(), 1)) {
            var p = f.player;
            var backend = PoolEngine.backend();
            var item = HudFixture.item("damage_buffer", "vital_reservoir");
            f.replace(0, item);
            EntityPoolManager.refreshPolicyNow(p);
            // The original cache only exposes accessories with at least one matching Curios hook.
            h.assertTrue(EntityPoolManager.isProtectedFast(p) == PoolConfig.isGlobalSanitizeForPlayers(),
                    "pool-only accessory changed the original hook mask behavior");
            f.replace(0, HudFixture.item("dwarf_power", "damage_buffer", "vital_reservoir"));
            EntityPoolManager.refreshPolicyNow(p);
            h.assertTrue(EntityPoolManager.isProtectedFast(p), "missing accessory pool hook");
            f.replace(0, ItemStack.EMPTY);
            p.setItemInHand(InteractionHand.OFF_HAND, item);
            EntityPoolManager.refreshPolicyNow(p);
            h.assertTrue(EntityPoolManager.isProtectedFast(p), "missing off-hand policy");
            p.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
            EntityPoolManager.refreshPolicyNow(p);
            h.assertTrue(EntityPoolManager.isProtectedFast(p) == PoolConfig.isGlobalSanitizeForPlayers(), "stale policy");
            var group = new ArrayList<net.minecraft.world.entity.monster.Husk>();
            var policy = PoolPolicy.builder().damageDrainInterval(1).damageDrainRate(0).damageDrainFloor(.25f).build();
            try {
                for (int i = 0; i < 67; i++) {
                    var mob = h.spawn(EntityType.HUSK, 1, 1, 1);
                    mob.setNoAi(true);
                    group.add(mob);
                    EntityPoolManager.refreshPolicyNow(mob);
                    backend.setPolicy(mob.getUUID(), false, policy);
                    backend.addDamagePool(mob.getUUID(), false, 1 + i);
                }
                EntityPoolManager.tickAllEntities(501);
                for (int i = 0; i < group.size(); i++) {
                    var mob = group.get(i);
                    h.assertTrue(backend.getPools(mob.getUUID()).damagePool() == i + .75f, "batch row " + i);
                    if (i % 3 != 0) mob.discard();
                }
                EntityPoolManager.tickAllEntities(502);
                for (int i = 0; i < group.size(); i++) {
                    h.assertTrue(backend.getPools(group.get(i).getUUID()).damagePool() == (i % 3 == 0 ? i + .5f : 0),
                            "removed, shifted or stale row " + i);
                }
            } finally {
                group.forEach(mob -> { EntityPoolManager.onEntityDeath(mob); mob.discard(); });
            }
        }
        h.succeed();
    }
}
