package org.mylove.tprt.p0;

import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingHealEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.mylove.tprt.common.chtholly.ChthollyHudSyncManager;
import org.mylove.tprt.common.chtholly.ChthollySyncData;
import org.mylove.tprt.network.ChthollyHudSyncPacket;
import org.mylove.tprt.network.PoolHudSyncPacket;
import org.mylove.tprt.pool.PoolEngine;
import org.mylove.tprt.pool.PoolHudSyncManager;
import org.mylove.tprt.pool.PoolSyncData;

@GameTestHolder("tprt")
@PrefixGameTestTemplate(false)
public class HudSyncTests {
    // Invoke the listeners in a fixed order. Check each stream independently of Forge subscriber ordering.
    private static void tick(GameTestHelper h, HudFixture f, int tick, Object... expected) {
        f.player.tickCount = tick;
        for (var phase : new TickEvent.Phase[]{TickEvent.Phase.START, TickEvent.Phase.END}) {
            var event = new TickEvent.PlayerTickEvent(phase, f.player);
            ChthollyHudSyncManager.onPlayerTick(event);
            PoolHudSyncManager.onPlayerTick(event);
            if (phase == TickEvent.Phase.START) h.assertTrue(f.packets.isEmpty(), "early HUD at " + tick);
        }
        h.assertTrue(f.packets.size() == expected.length, "tick " + tick + " messages " + f.packets.size()
                + " expected " + expected.length);
        for (var snapshot : expected) {
            var buf = new FriendlyByteBuf(Unpooled.wrappedBuffer(f.packets.remove(0)));
            try {
                boolean chtholly = snapshot instanceof ChthollySyncData;
                h.assertTrue(buf.readVarInt() == (chtholly ? 2 : 3), "channel discriminator at " + tick);
                Object packet = chtholly ? new ChthollyHudSyncPacket(buf) : new PoolHudSyncPacket(buf);
                var field = packet.getClass().getDeclaredField("data");
                field.setAccessible(true);
                Object decoded = field.get(packet);
                h.assertTrue(!buf.isReadable() && snapshot.equals(decoded),
                        "payload mismatch at " + tick + " got " + decoded + " expected " + snapshot);
                // Dedicated-server GameTests have no client executor. Apply the decoded snapshot directly.
                if (chtholly) ChthollySyncData.setClient((ChthollySyncData) decoded);
                else PoolSyncData.setClient((PoolSyncData) decoded);
            } catch (ReflectiveOperationException ex) {
                throw new AssertionError("HUD packet no longer exposes its snapshot", ex);
            } finally {
                buf.release();
            }
        }
    }

    @GameTest(template = "p0")
    public static void deltaAndLifecycle(GameTestHelper h) throws ReflectiveOperationException {
        try (var f = new HudFixture(h.getLevel(), 0)) {
            var p = f.player;
            var backend = PoolEngine.backend();
            var id = p.getUUID();
            tick(h, f, 1, ChthollySyncData.EMPTY, PoolSyncData.EMPTY);
            p.setItemInHand(InteractionHand.MAIN_HAND, HudFixture.item("happiest_girl_in_the_world",
                    "elegy_of_world_end", "even_as_the_sun_sets"));
            p.setItemInHand(InteractionHand.OFF_HAND, HudFixture.item().setHoverName(Component.literal("剑")));
            backend.addDamagePool(id, true, .05f);
            backend.setExternalBridgePool(id, true, 1.25f);
            tick(h, f, 2);
            tick(h, f, 3);
            h.assertTrue(ChthollySyncData.getClient().equals(ChthollySyncData.EMPTY), "early client change");
            var equipped = new ChthollySyncData(0, 1, 0, 0, 0, true, 0, 0, 0, 0,
                    true, 0, 0, 0, 0, 0, 0, 0, "剑");
            tick(h, f, 4, equipped, new PoolSyncData(false, 1, 0, 13));
            tick(h, f, 8);
            backend.addDamagePool(id, true, .01f);
            tick(h, f, 9);
            tick(h, f, 12, new PoolSyncData(true, 1, 0, 13));
            h.assertTrue(ChthollySyncData.getClient().equals(equipped), "pool update replaced equipment");
            p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            backend.clearEntity(id);
            tick(h, f, 13);
            tick(h, f, 16, ChthollySyncData.EMPTY, PoolSyncData.EMPTY);
            h.assertTrue(ChthollySyncData.getClient().equals(ChthollySyncData.EMPTY)
                    && PoolSyncData.getClient().equals(PoolSyncData.EMPTY), "client state left over");
            // The original pool HUD invalidates only on logout. Chtholly also resets on these three events.
            ChthollyHudSyncManager.onPlayerRespawn(new PlayerEvent.PlayerRespawnEvent(p, false));
            tick(h, f, 17, ChthollySyncData.EMPTY);
            ChthollyHudSyncManager.onPlayerDimensionChange(new PlayerEvent.PlayerChangedDimensionEvent(
                    p, Level.OVERWORLD, Level.NETHER));
            tick(h, f, 18, ChthollySyncData.EMPTY);
            ChthollyHudSyncManager.onPlayerLogin(new PlayerEvent.PlayerLoggedInEvent(p));
            tick(h, f, 19, ChthollySyncData.EMPTY);
            var logout = new PlayerEvent.PlayerLoggedOutEvent(p);
            ChthollyHudSyncManager.onPlayerLogout(logout);
            PoolHudSyncManager.onPlayerLogout(logout);
            tick(h, f, 21, ChthollySyncData.EMPTY, PoolSyncData.EMPTY);
            tick(h, f, 24);
        } finally {
            ChthollySyncData.clearClient();
            PoolSyncData.clearClient();
        }
        h.succeed();
    }

    @GameTest(template = "p0")
    public static void shieldBeforeAccessoryHealing(GameTestHelper h) throws ReflectiveOperationException {
        try (var f = new HudFixture(h.getLevel(), 1)) {
            var p = f.player;
            f.replace(0, HudFixture.item("happiest_girl_in_the_world", "endless_life"));
            p.setHealth(p.getMaxHealth());
            var event = new LivingHealEvent(p, 4f);
            MinecraftForge.EVENT_BUS.post(event);
            h.assertTrue(event.getAmount() == (float) (5.2f * 1.5), "healing changed " + event.getAmount());
            h.assertTrue(Math.abs(p.getAbsorptionAmount() - 5.2f) < .00001f,
                    "charm must see overflow before Curios healing " + p.getAbsorptionAmount());
            tick(h, f, 1, new ChthollySyncData(0, 1, 0, 0, 0, true, 52, 52, 0, 0,
                    false, 0, 0, 0, 0, 0, 0, 0, ""), PoolSyncData.EMPTY);
            f.replace(0, ItemStack.EMPTY);
            tick(h, f, 4, ChthollySyncData.EMPTY);
        } finally {
            ChthollySyncData.clearClient();
            PoolSyncData.clearClient();
        }
        h.succeed();
    }

    @GameTest(template = "p0", batch = "p9-recipients")
    public static void interleavedRecipientsAndSameUuidReconnect(GameTestHelper h) throws Exception {
        var fixtures = new HudFixture[16];
        var pool = PoolEngine.backend();
        var equipped = new ChthollySyncData(0, 1, 0, 0, 0, false, 0, 0, 0, 0,
                true, 0, 0, 0, 0, 0, 0, 0, "");
        try {
            for (int i = 0; i < fixtures.length; i++) {
                var f = fixtures[i] = new HudFixture(h.getLevel(), 0);
                if ((i & 1) == 0) f.player.setItemInHand(InteractionHand.MAIN_HAND, HudFixture.item("elegy_of_world_end"));
                var id = f.player.getUUID();
                pool.addDamagePool(id, true, i + 1);
                pool.setExternalBridgePool(id, true, i * .5f);
                tick(h, f, 1, (i & 1) == 0 ? equipped : ChthollySyncData.EMPTY,
                        new PoolSyncData(true, 10 * (i + 1), 0, 5 * i));
                pool.setExternalBridgePool(id, true, i * .5f + .25f);
                tick(h, f, 2);
            }
            // Interleave recipients, including a real change that rounds to the same transmitted value.
            for (int i = fixtures.length - 1; i >= 0; i--) {
                var f = fixtures[i];
                tick(h, f, 4, new PoolSyncData(true, 10 * (i + 1), 0, 5 * i + 3));
                pool.setExternalBridgePool(f.player.getUUID(), true, i * .5f + .26f);
                tick(h, f, 8);
                if (i % 3 == 0) {
                    ChthollyHudSyncManager.onPlayerDimensionChange(new PlayerEvent.PlayerChangedDimensionEvent(
                            f.player, net.minecraft.world.level.Level.OVERWORLD, net.minecraft.world.level.Level.NETHER));
                    tick(h, f, 9, (i & 1) == 0 ? equipped : ChthollySyncData.EMPTY);
                }
                tick(h, f, 12);
            }
            for (int i = 0; i < fixtures.length; i++) {
                var id = fixtures[i].player.getUUID();
                fixtures[i].close();
                fixtures[i] = null;
                try (var next = new HudFixture(h.getLevel(), 0, id)) {
                    tick(h, next, 3, ChthollySyncData.EMPTY, PoolSyncData.EMPTY);
                    tick(h, next, 4);
                }
            }
        } finally {
            for (var fixture : fixtures) if (fixture != null) fixture.close();
            ChthollySyncData.clearClient();
            PoolSyncData.clearClient();
        }
        h.succeed();
    }

    @GameTest(template = "p0", batch = "p4-guard")
    public static void storedArrowRunsBetweenPackets(GameTestHelper h) throws ReflectiveOperationException {
        var f = new HudFixture(h.getLevel(), 0);
        var p = f.player;
        var pos = h.absolutePos(new BlockPos(2, 1, 2));
        p.moveTo(pos.getX() + .5, pos.getY(), pos.getZ() + .5);
        // Store an arrow immediately before a guard check. The player never holds the bow.
        h.runAfterDelay(19 - h.getLevel().getGameTime() % 10, () -> {
            p.setShiftKeyDown(true);
            TargetingTests.launch(h, p);
            p.setShiftKeyDown(false);
            var target = h.spawn(EntityType.HUSK, 2, 1, 3);
            target.setNoAi(true);
            float hp = target.getHealth();
            var hover = new ChthollySyncData(0, 1, 0, 0, 0, false, 0, 0, 0, 0,
                    false, 0, 0, 0, 1, 15, 0, 0, "");
            tick(h, f, 1, hover, PoolSyncData.EMPTY);
            h.runAfterDelay(1, () -> {
                try (f) {
                    tick(h, f, 2);
                    h.assertTrue(hp - target.getHealth() == 4 && ChthollySyncData.getClient().equals(hover),
                            "guard must fire even on a tick without a packet");
                    // A second check at the same world time may send the new state but must not hit again.
                    tick(h, f, 4, new ChthollySyncData(0, 1, 0, 0, 0, false, 0, 0, 0, 0,
                            false, 0, 0, 0, 0, 0, 1, 12, ""));
                    h.assertTrue(hp - target.getHealth() == 4, "duplicate guard shot");
                } finally {
                    ChthollySyncData.clearClient();
                    PoolSyncData.clearClient();
                }
                h.succeed();
            });
        });
    }
}
