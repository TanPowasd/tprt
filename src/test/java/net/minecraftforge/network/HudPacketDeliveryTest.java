package net.minecraftforge.network;

import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mylove.tprt.client.TprtDestinyHud;
import org.mylove.tprt.common.chtholly.ChthollySyncData;
import org.mylove.tprt.network.ChthollyHudSyncPacket;
import org.mylove.tprt.network.PoolHudSyncPacket;
import org.mylove.tprt.pool.PoolSyncData;

import java.util.ArrayDeque;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;

/** Forge's Context constructor is package-private. This test-only receiver controls when client work runs. */
class HudPacketDeliveryTest {
    private static final class Receiver extends NetworkEvent.Context {
        private final ArrayDeque<Runnable> queue = new ArrayDeque<>();

        Receiver() {
            super(null, NetworkDirection.PLAY_TO_CLIENT, (channel, buffer) -> fail("unexpected reply"));
        }

        @Override
        public CompletableFuture<Void> enqueueWork(Runnable work) {
            return CompletableFuture.runAsync(work, queue::add);
        }

        void deliver() {
            assertTrue(getPacketHandled());
            assertEquals(1, queue.size());
            queue.remove().run();
        }
    }

    @AfterEach void clear() {
        PoolSyncData.clearClient();
        ChthollySyncData.clearClient();
    }

    @Test void clientHandlersApplyDecodedSnapshotsOnlyOnQueuedWork() {
        TprtDestinyHud.onClientLogin(null);
        var hud = new ChthollySyncData(3, 2, 5, 0, 9, true, 52, 52, 0, 3,
                true, 2, 127, 5, 1, 15, 2, 12, "剑");
        var pools = new PoolSyncData(true, 128, 1, 0);
        var first = new Receiver();
        var second = new Receiver();
        var wire = new FriendlyByteBuf(Unpooled.buffer());
        try {
            new ChthollyHudSyncPacket(hud).encode(wire);
            new PoolHudSyncPacket(pools).encode(wire);
            ChthollyHudSyncPacket.handle(new ChthollyHudSyncPacket(wire), () -> first);
            PoolHudSyncPacket.handle(new PoolHudSyncPacket(wire), () -> second);
            assertFalse(wire.isReadable());
        } finally {
            wire.release();
        }
        assertEquals(ChthollySyncData.EMPTY, ChthollySyncData.getClient());
        assertEquals(PoolSyncData.EMPTY, PoolSyncData.getClient());
        first.deliver();
        assertEquals(hud, ChthollySyncData.getClient());
        assertEquals(PoolSyncData.EMPTY, PoolSyncData.getClient());
        second.deliver();
        assertEquals(hud, ChthollySyncData.getClient());
        assertEquals(pools, PoolSyncData.getClient());
        var reset = new Receiver();
        ChthollyHudSyncPacket.handle(new ChthollyHudSyncPacket(ChthollySyncData.EMPTY), () -> reset);
        reset.deliver();
        assertEquals(ChthollySyncData.EMPTY, ChthollySyncData.getClient());
        assertEquals(pools, PoolSyncData.getClient());
    }

    @Test void bothLoginAndLogoutClearTheTwoClientSnapshots() {
        for (boolean login : new boolean[]{true, false}) {
            ChthollySyncData.setClient(new ChthollySyncData(3, 2, 5, 0, 9, true, 52, 52, 0, 3,
                    true, 2, 127, 5, 1, 15, 2, 12, "剑"));
            PoolSyncData.setClient(new PoolSyncData(true, 127, 128, 0));
            if (login) TprtDestinyHud.onClientLogin(null);
            else TprtDestinyHud.onClientLogout(null);
            assertEquals(ChthollySyncData.EMPTY, ChthollySyncData.getClient());
            assertEquals(PoolSyncData.EMPTY, PoolSyncData.getClient());
        }
    }
}
