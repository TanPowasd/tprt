package org.mylove.tprt.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.mylove.tprt.Tprt;
import org.mylove.tprt.common.SoulArrowVisuals;
import org.mylove.tprt.network.SoulArrowVisualPacket;

@Mod.EventBusSubscriber(modid = Tprt.MODID, value = Dist.CLIENT)
public final class SoulArrowVisualClient {
    private static final PendingArrowVisuals<ClientLevel> QUEUE = new PendingArrowVisuals<>(SoulArrowVisualClient::apply);

    private SoulArrowVisualClient() {}

    public static void accept(SoulArrowVisualPacket packet) {
        QUEUE.accept(Minecraft.getInstance().level, packet);
    }

    private static boolean apply(ClientLevel level, SoulArrowVisualPacket packet) {
        if (level.getEntity(packet.entityId()) instanceof AbstractArrow arrow
                && arrow.getUUID().equals(packet.uuid())) {
            SoulArrowVisuals.mark(arrow);
            return true;
        }
        return false;
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        ClientLevel level = Minecraft.getInstance().level;
        QUEUE.select(level);
        if (level == null) return;
        if (org.mylove.tprt.utils.ModListUtil.CALoaded && !Minecraft.getInstance().isPaused()) {
            SoulArrowTrail.tick(level);
        }
        QUEUE.retry();
    }
}
