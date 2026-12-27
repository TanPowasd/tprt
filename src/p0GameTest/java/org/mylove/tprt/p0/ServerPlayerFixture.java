package org.mylove.tprt.p0;

import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;

import java.util.UUID;

/** For hooks which deliberately exclude Forge FakePlayer. No socket, account or player file is created. */
final class ServerPlayerFixture implements AutoCloseable {
    static final class TestPlayer extends ServerPlayer {
        SoundEvent lastSound;
        Boolean wet;

        @Override public boolean isInWaterOrRain() {
            return wet == null ? super.isInWaterOrRain() : wet;
        }

        TestPlayer(ServerLevel level) {
            super(level.getServer(), level, new GameProfile(UUID.randomUUID(), "TPRTTest"));
        }

        void elapsedUse(int ticks) {
            useItemRemaining = getUseItem().getUseDuration() - ticks;
        }

        void charged(boolean ready) {
            attackStrengthTicker = ready ? 100 : 0;
        }

        @Override public void playSound(SoundEvent sound, float volume, float pitch) {
            lastSound = sound;
        }
    }

    final TestPlayer player;

    ServerPlayerFixture(GameTestHelper h) {
        var level = h.getLevel();
        player = new TestPlayer(level);
        var sink = new Connection(PacketFlow.SERVERBOUND) {
            @Override public void send(Packet<?> packet) {}
        };
        player.connection = new ServerGamePacketListenerImpl(level.getServer(), sink, player);
        var pos = h.absolutePos(new BlockPos(2, 1, 2));
        player.moveTo(pos.getX() + .5, level.getMaxBuildHeight() - 24, pos.getZ() + .5, 0, 0);
    }

    @Override public void close() {
        player.stopUsingItem();
        player.stopRiding();
        MinecraftForge.EVENT_BUS.post(new PlayerEvent.PlayerLoggedOutEvent(player));
        MinecraftForge.EVENT_BUS.post(new EntityLeaveLevelEvent(player, player.level()));
    }
}
