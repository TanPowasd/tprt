package org.mylove.tprt.client;

import org.junit.jupiter.api.Test;
import org.mylove.tprt.network.SoulArrowVisualPacket;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class PendingArrowVisualsTest {
    private static final UUID FIRST = new UUID(0, 1);
    private static final UUID SECOND = new UUID(0, 2);
    private final Map<Integer, UUID> world = new HashMap<>();
    private final List<SoulArrowVisualPacket> delivered = new ArrayList<>();
    private int lookups;
    private final PendingArrowVisuals<Map<Integer, UUID>> queue = new PendingArrowVisuals<>((level, packet) -> {
        lookups++;
        if (!packet.uuid().equals(level.get(packet.entityId()))) return false;
        delivered.add(packet);
        return true;
    });

    @Test void lastRetryCanStillMatchButAnExpiredIdNeverMarksAnotherArrow() {
        var first = new SoulArrowVisualPacket(10, FIRST);
        var other = new SoulArrowVisualPacket(20, SECOND);
        queue.accept(world, first);
        queue.accept(world, other);
        world.put(10, SECOND);
        for (int i = 0; i < 99; i++) queue.retry();
        assertTrue(delivered.isEmpty());
        world.put(10, FIRST);
        queue.retry();
        world.put(20, SECOND);
        queue.retry();
        assertEquals(List.of(first), delivered);
        assertEquals(202, lookups);
    }

    @Test void duplicateBeforeCapacityRenewsTheDeadlineAndSwitchingWorldDropsTheQueue() {
        queue.accept(null, new SoulArrowVisualPacket(12, FIRST));
        assertEquals(0, lookups);
        queue.accept(world, new SoulArrowVisualPacket(12, FIRST));
        for (int i = 0; i < 97; i++) queue.retry();
        var redirected = new SoulArrowVisualPacket(13, FIRST);
        queue.accept(world, redirected);
        world.put(12, FIRST);
        for (int i = 0; i < 5; i++) queue.retry();
        world.put(13, FIRST);
        queue.retry();
        queue.accept(world, new SoulArrowVisualPacket(21, SECOND));
        var copy = new HashMap<>(world);
        queue.select(copy);
        copy.put(21, SECOND);
        queue.retry();
        assertEquals(List.of(redirected), delivered);
        queue.accept(copy, new SoulArrowVisualPacket(22, SECOND));
        queue.select(null);
        queue.retry();
        assertEquals(List.of(redirected), delivered);
    }

    @Test void fullQueueRetainsTheOldIdAndStillAllowsAlreadySpawnedEntities() {
        for (int i = 0; i < 4096; i++) queue.accept(world, new SoulArrowVisualPacket(i, new UUID(0, i)));
        queue.accept(world, new SoulArrowVisualPacket(5000, FIRST));
        queue.accept(world, new SoulArrowVisualPacket(5001, new UUID(0, 5001)));
        world.put(1, FIRST);
        world.put(5000, FIRST);
        world.put(5001, new UUID(0, 5001));
        var visible = new SoulArrowVisualPacket(5002, new UUID(0, 5002));
        world.put(5002, visible.uuid());
        queue.accept(world, visible);
        queue.retry();
        assertEquals(List.of(visible, new SoulArrowVisualPacket(1, FIRST)), delivered);
    }
}
