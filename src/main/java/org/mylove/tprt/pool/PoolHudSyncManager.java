package org.mylove.tprt.pool;

import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.mylove.tprt.Tprt;
import org.mylove.tprt.network.PacketHandler;
import org.mylove.tprt.network.PoolHudSyncPacket;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Sends delta S2C updates of the player's Damage Pool & Recovery Pool to the client HUD.
 */
@Mod.EventBusSubscriber(modid = Tprt.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class PoolHudSyncManager {

    private static final int SYNC_INTERVAL_TICKS = 4;
    private static final Map<UUID, PoolSyncData> LAST_SENT = new ConcurrentHashMap<>();

    private PoolHudSyncManager() {
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.player.level().isClientSide) {
            return;
        }
        if (!(event.player instanceof ServerPlayer player)) {
            return;
        }

        UUID uuid = player.getUUID();
        boolean first = !LAST_SENT.containsKey(uuid);
        if (!first && player.tickCount % SYNC_INTERVAL_TICKS != 0) {
            return;
        }

        PoolBackend.PoolLevels levels = PoolEngine.backend().getPools(uuid);
        boolean active = EntityPoolManager.isProtectedFast(player)
                || levels.damagePool() > 0.05f
                || levels.healPool() > 0.05f;

        PoolSyncData snapshot = new PoolSyncData(
                active,
                Math.round(Math.max(0.0f, levels.damagePool()) * 10.0f),
                Math.round(Math.max(0.0f, levels.healPool()) * 10.0f),
                Math.round(Math.max(0.0f, levels.externalBridgePool()) * 10.0f)
        );

        PoolSyncData prev = LAST_SENT.get(uuid);
        if (!snapshot.equals(prev)) {
            LAST_SENT.put(uuid, snapshot);
            PacketHandler.sendToPlayer(new PoolHudSyncPacket(snapshot), player);
        }
    }

    @SubscribeEvent
    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!event.getEntity().level().isClientSide) {
            LAST_SENT.remove(event.getEntity().getUUID());
        }
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        LAST_SENT.clear();
    }
}
