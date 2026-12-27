package org.mylove.tprt.pool;

import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.mylove.tprt.Tprt;
import org.mylove.tprt.network.HudSyncStream;
import org.mylove.tprt.network.PacketHandler;
import org.mylove.tprt.network.PoolHudSyncPacket;

import java.util.UUID;

/**
 * Sends delta S2C updates of the player's Damage Pool & Recovery Pool to the client HUD.
 */
@Mod.EventBusSubscriber(modid = Tprt.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class PoolHudSyncManager {

    private static final int SYNC_INTERVAL_TICKS = 4;
    private static final HudSyncStream<PoolSyncData> STREAM = new HudSyncStream<>(SYNC_INTERVAL_TICKS);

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
        if (!STREAM.due(uuid, player.tickCount)) {
            return;
        }

        PoolBackend.PoolLevels levels = PoolEngine.backend().getPools(uuid);
        boolean active = EntityPoolManager.isProtectedFast(player)
                || levels.damagePool() > 0.05f
                || levels.healPool() > 0.05f;

        int damage = Math.round(Math.max(0.0f, levels.damagePool()) * 10.0f);
        int heal = Math.round(Math.max(0.0f, levels.healPool()) * 10.0f);
        int external = Math.round(Math.max(0.0f, levels.externalBridgePool()) * 10.0f);
        // The empty value is immutable. Test the encoded fields too: .05 rounds to 1 while inactive.
        PoolSyncData snapshot = !active && damage == 0 && heal == 0 && external == 0
                ? PoolSyncData.EMPTY : new PoolSyncData(active, damage, heal, external);

        if (STREAM.changed(uuid, snapshot)) {
            PacketHandler.sendToPlayer(new PoolHudSyncPacket(snapshot), player);
        }
    }

    @SubscribeEvent
    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!event.getEntity().level().isClientSide) {
            STREAM.forget(event.getEntity().getUUID());
        }
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        STREAM.clear();
    }
}
