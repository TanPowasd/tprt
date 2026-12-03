package org.mylove.tprt.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;
import org.mylove.tprt.pool.PoolSyncData;

import java.util.function.Supplier;

/**
 * S2C delta packet syncing generic Damage Pool & Recovery Pool levels to the local player's HUD.
 */
public class PoolHudSyncPacket {

    private final PoolSyncData data;

    public PoolHudSyncPacket(PoolSyncData data) {
        this.data = data;
    }

    public PoolHudSyncPacket(FriendlyByteBuf buf) {
        boolean active = buf.readBoolean();
        int dmgTenths = buf.readVarInt();
        int healTenths = buf.readVarInt();
        int extTenths = buf.readVarInt();
        this.data = new PoolSyncData(active, dmgTenths, healTenths, extTenths);
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeBoolean(data.active());
        buf.writeVarInt(data.damagePoolTenths());
        buf.writeVarInt(data.healPoolTenths());
        buf.writeVarInt(data.externalBridgeTenths());
    }

    public static void handle(PoolHudSyncPacket msg, Supplier<NetworkEvent.Context> ctxSupplier) {
        NetworkEvent.Context ctx = ctxSupplier.get();
        ctx.enqueueWork(() -> PoolSyncData.setClient(msg.data));
        ctx.setPacketHandled(true);
    }
}
