package org.mylove.tprt.client;

import org.mylove.tprt.network.SoulArrowVisualPacket;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiPredicate;

/** Client-thread queue for a visual message that arrived before its arrow. One queue per active world. */
final class PendingArrowVisuals<L> {
    private static final int CAPACITY = 4096;
    private static final int RETRIES = 100;

    private static final class Pending {
        final SoulArrowVisualPacket packet;
        int remaining = RETRIES;

        Pending(SoulArrowVisualPacket packet) {
            this.packet = packet;
        }
    }

    private final Map<UUID, Pending> pending = new HashMap<>();
    private final BiPredicate<L, SoulArrowVisualPacket> apply;
    private L current;

    PendingArrowVisuals(BiPredicate<L, SoulArrowVisualPacket> apply) {
        this.apply = apply;
    }

    void select(L level) {
        if (current != level) {
            pending.clear();
            current = level;
        }
    }

    void accept(L level, SoulArrowVisualPacket packet) {
        if (level == null) return;
        select(level);
        // Preserve the original full-queue behavior, including retransmissions for an existing UUID.
        if (!apply.test(level, packet) && pending.size() < CAPACITY) {
            pending.put(packet.uuid(), new Pending(packet));
        }
    }

    void retry() {
        if (pending.isEmpty()) return;
        var iterator = pending.values().iterator();
        while (iterator.hasNext()) {
            Pending entry = iterator.next();
            if (apply.test(current, entry.packet) || --entry.remaining == 0) {
                iterator.remove();
            }
        }
    }
}
