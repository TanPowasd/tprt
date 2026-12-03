package org.mylove.tprt;

import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mylove.tprt.hooks.PoolModifierHook;
import org.mylove.tprt.network.PoolHudSyncPacket;
import org.mylove.tprt.pool.PoolConfig;
import org.mylove.tprt.pool.PoolPolicy;
import org.mylove.tprt.pool.PoolSyncData;

import static org.junit.jupiter.api.Assertions.*;

public class PoolIntegrationTest {

    @Test
    @DisplayName("Verify PoolAggregationContext policy clamping and safe unloaded PoolConfig defaults")
    void testAggregationContextAndConfigDefaults() {
        assertFalse(PoolConfig.isGlobalSanitizeForPlayers());
        assertFalse(PoolConfig.isVerifyNbtChecksum());
        assertEquals(0.35f, PoolConfig.getGlobalDefaultDeferRatio(), 1e-4f);
        assertEquals(0.0f, PoolConfig.getDefaultBlacklistCap(), 1e-4f);

        PoolModifierHook.PoolAggregationContext ctx = new PoolModifierHook.PoolAggregationContext();
        ctx.sanitizeEnabled = true;
        ctx.deferRatio = 1.50f;
        ctx.emergencyHealRatio = 2.0f;
        ctx.damageDrainRate = 0.14f;

        PoolPolicy policy = ctx.toPolicy();
        assertTrue(policy.isSanitizeEnabled());
        assertEquals(0.85f, policy.getDeferRatio(), 1e-4f);
        assertEquals(1.0f, policy.getEmergencyHealRatio(), 1e-4f);
        assertEquals(0.14f, policy.getDamageDrainRate(), 1e-4f);
    }

    @Test
    @DisplayName("Verify PoolHudSyncPacket FriendlyByteBuf encode/decode roundtrip")
    void testPoolHudSyncPacketRoundtrip() {
        PoolSyncData original = new PoolSyncData(true, 125, 430, 80);
        assertEquals(12.5f, original.damagePool(), 1e-4f);
        assertEquals(43.0f, original.healPool(), 1e-4f);
        assertEquals(8.0f, original.externalBridgePool(), 1e-4f);

        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        new PoolHudSyncPacket(original).encode(buf);
        PoolHudSyncPacket decoded = new PoolHudSyncPacket(buf);

        FriendlyByteBuf buf2 = new FriendlyByteBuf(Unpooled.buffer());
        decoded.encode(buf2);
        assertEquals(buf.writerIndex(), buf2.writerIndex());
    }
}
