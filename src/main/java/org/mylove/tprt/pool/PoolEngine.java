package org.mylove.tprt.pool;

import com.mojang.logging.LogUtils;
import org.slf4j.Logger;

/**
 * Global singleton facade for the TPRT Damage/Recovery Pool & Sanitization engine.
 * Selects the Rust JNI native backend when available, transparently falling back
 * to {@link JavaFallbackPoolBackend} on unsupported platforms.
 */
public final class PoolEngine {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static volatile PoolBackend instance;

    private PoolEngine() {
    }

    public static PoolBackend backend() {
        PoolBackend current = instance;
        if (current != null) {
            return current;
        }
        synchronized (PoolEngine.class) {
            if (instance == null) {
                boolean nativeReady = NativeLibraryLoader.ensureLoaded();
                instance = nativeReady ? new NativePoolBridge() : new JavaFallbackPoolBackend();
                LOGGER.info("[TPRT Pool] Initialized backend '{}' ({})",
                        instance.backendName(), NativeLibraryLoader.getStatusReason());
            }
            return instance;
        }
    }

    public static boolean isNativeActive() {
        return backend().isNative();
    }
}
