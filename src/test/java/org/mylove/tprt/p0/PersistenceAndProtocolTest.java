package org.mylove.tprt.p0;

import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;
import org.mylove.tprt.common.chtholly.ChthollyDataKeys;
import org.mylove.tprt.common.chtholly.ChthollySyncData;
import org.mylove.tprt.network.*;
import org.mylove.tprt.pool.PoolSyncData;
import slimeknights.tconstruct.library.tools.nbt.ModDataNBT;

import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;

class PersistenceAndProtocolTest {
    private static <T> void wire(T msg, String expected, BiConsumer<T, FriendlyByteBuf> encode,
                                 Function<FriendlyByteBuf, T> decode) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            encode.accept(msg, buf);
            assertEquals(expected, ByteBufUtil.hexDump(buf), "wire format");
            T restored = decode.apply(buf);
            assertEquals(0, buf.readableBytes(), "trailing bytes");
            buf.clear();
            encode.accept(restored, buf);
            assertEquals(expected, ByteBufUtil.hexDump(buf), "decode then encode");
        } finally {
            buf.release();
        }
    }

    @Test void fourMessageFormats() {
        wire(new PlayerLeftClickEmpty(), "", PlayerLeftClickEmpty::toByte, PlayerLeftClickEmpty::new);
        wire(new SoulArrowVisualPacket(300, UUID.fromString("12345678-9abc-def0-8123-456789abcdef")),
                "ac02123456789abcdef08123456789abcdef", SoulArrowVisualPacket::encode, SoulArrowVisualPacket::new);
        wire(new PoolHudSyncPacket(new PoolSyncData(true, 127, 128, 16384)),
                "017f8001808001", PoolHudSyncPacket::encode, PoolHudSyncPacket::new);
        var snapshot = new ChthollySyncData(300, 2, 127, 128, 1, true, 4, 5, 6, 7,
                false, 8, 9, 10, 3, 160, 4, 12, "剑");
        wire(new ChthollyHudSyncPacket(snapshot),
                "ac02027f80010101040506070008090a03a001040c03e58991",
                ChthollyHudSyncPacket::encode, ChthollyHudSyncPacket::new);
    }

    @Test void hudTruncatesAt64Characters() {
        var snapshot = new ChthollySyncData(0, 0, 0, 0, 0, false, 0, 0, 0, 0,
                false, 0, 0, 0, 0, 0, 0, 0, "a".repeat(64) + "b");
        wire(new ChthollyHudSyncPacket(snapshot), "00".repeat(18) + "40" + "61".repeat(64),
                ChthollyHudSyncPacket::encode, ChthollyHudSyncPacket::new);
    }

    @Test void timestampsKeepTheirStringRepresentationAndCleanExpiredValues() {
        var data = new ModDataNBT();
        var key = ChthollyDataKeys.BV_VANISH_UNTIL;
        assertEquals("tprt:vanish_grace_until", key.toString());
        assertEquals("tprt:vanish_grace_ticks", ChthollyDataKeys.LEGACY_BV_VANISHING_TICKS.toString());
        assertEquals("tprt:vanish_cooldown_ticks", ChthollyDataKeys.LEGACY_BV_VANISHING_CD.toString());
        ChthollyDataKeys.putLong(data, key, 4_000_000_123L);
        assertTrue(data.contains(key, Tag.TAG_STRING));
        assertEquals("4000000123", data.getString(key));
        assertEquals(4_000_000_123L, ChthollyDataKeys.getLong(data, key));
        data.putString(key, "broken");
        assertEquals(0, ChthollyDataKeys.getLong(data, key));
        ChthollyDataKeys.putLong(data, key, 0);
        assertFalse(data.contains(key));
        assertEquals(0, ChthollyDataKeys.getLong(data, key));
    }

    @Test void countdownRoundingAndOneSecondTolerance() {
        long now = 4_000_000_000L;
        for (int[] pair : new int[][]{{-1,0},{0,0},{1,1},{19,1},{20,1},{21,2},{300,15},{320,16},{321,0}}) {
            assertEquals(pair[1], ChthollyDataKeys.getRemainingSeconds(now, now + pair[0], 300), "ticks=" + pair[0]);
            assertEquals(pair[1] > 0 ? pair[0] : 0, ChthollyDataKeys.getRemainingTicks(now, now + pair[0], 300));
        }
    }
}
