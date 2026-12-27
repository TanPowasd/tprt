package org.mylove.tprt.network;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Last transmitted value per recipient. Each HUD owns its stream and its invalidation policy. */
public final class HudSyncStream<T> {
    private final int interval;
    private final Map<UUID, T> lastSent = new ConcurrentHashMap<>();

    public HudSyncStream(int interval) {
        if (interval < 1) throw new IllegalArgumentException("interval");
        this.interval = interval;
    }

    public boolean due(UUID recipient, int tick) {
        return tick % interval == 0 || !lastSent.containsKey(recipient);
    }

    /** Record before sending, matching the existing behavior on synchronous reentry. */
    public boolean changed(UUID recipient, T snapshot) {
        if (snapshot.equals(lastSent.get(recipient))) return false;
        lastSent.put(recipient, snapshot);
        return true;
    }

    public void forget(UUID recipient) {
        lastSent.remove(recipient);
    }

    public void clear() {
        lastSent.clear();
    }
}
