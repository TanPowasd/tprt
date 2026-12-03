package org.mylove.tprt.pool;

import java.util.UUID;

/**
 * Unified backend abstraction for the Damage Pool, Recovery Pool, and Anti-MS
 * source sanitization ledger. Implemented by both the Rust JNI native library
 * and a behavior-identical pure-Java fallback.
 */
public interface PoolBackend {

    int TIER_NORMAL = 0;
    int TIER_WHITELIST = 1;
    int TIER_BLACKLIST_WASH = 2;
    int TIER_BLACKLIST_IMMUNE = 3;

    int KIND_DAMAGE_TYPE_ID = 0;
    int KIND_MOD_NAMESPACE = 1;
    int KIND_SOURCE_CLASS = 2;
    int KIND_ATTACKER_ID = 3;
    int KIND_CALLER_PACKAGE = 4;

    int FLAG_PASSTHROUGH = 1 << 0;
    int FLAG_CANCEL_ORIGINAL = 1 << 1;
    int FLAG_SANITIZED_DROP = 1 << 2;
    int FLAG_BLACKLIST_WASHED = 1 << 3;
    int FLAG_NEUTRALIZED = 1 << 4;
    int FLAG_EMERGENCY_HEALED = 1 << 5;

    int GUARD_ALLOW = 0;
    int GUARD_REVERT_ONLY = 1;
    int GUARD_REVERT_AND_WASH = 2;

    record PoolLevels(float damagePool, float healPool, float externalBridgePool) {
    }

    record PoolDeltaOutcome(float neutralized, float damagePool, float healPool) {
    }

    record DamageOutcome(
            int flags,
            float passthrough,
            float deferred,
            float neutralized,
            float damagePool,
            float healPool
    ) {
        public boolean shouldPassthrough() {
            return (flags & FLAG_PASSTHROUGH) != 0;
        }

        public boolean shouldCancelOriginal() {
            return (flags & FLAG_CANCEL_ORIGINAL) != 0;
        }

        public boolean wasSanitizedDrop() {
            return (flags & FLAG_SANITIZED_DROP) != 0;
        }

        public boolean wasBlacklistWashed() {
            return (flags & FLAG_BLACKLIST_WASHED) != 0;
        }
    }

    record SetHealthOutcome(
            int action,
            float targetHp,
            float washed,
            float neutralized,
            float damagePool,
            float healPool
    ) {
    }

    record HealOutcome(
            float passthroughHeal,
            float storedToPool,
            float neutralized,
            float damagePool,
            float healPool
    ) {
    }

    record PoolSnapshot(float damagePool, float healPool, long checksum) {
    }

    String backendName();

    boolean isNative();

    void setGlobalSanitizeForPlayers(boolean enabled);

    void resetRules();

    void addRule(int tier, int kind, String pattern);

    int internSource(String damageType, String sourceClass, String attackerId, String callerPackage);

    int classifySource(int sourceId);

    void setPolicy(UUID entityId, boolean isPlayer, PoolPolicy policy);

    PoolLevels getPools(UUID entityId);

    PoolDeltaOutcome addDamagePool(UUID entityId, boolean isPlayer, float amount);

    PoolDeltaOutcome addHealPool(UUID entityId, boolean isPlayer, float amount);

    void setExternalBridgePool(UUID entityId, boolean isPlayer, float amount);

    void beginToken(UUID entityId);

    void endToken(UUID entityId);

    void clearEntity(UUID entityId);

    void clearAll();

    DamageOutcome processIncomingDamage(
            UUID entityId,
            int sourceId,
            float rawAmount,
            float currentHp,
            float maxHp,
            boolean isPlayer,
            boolean bypassAll
    );

    SetHealthOutcome processSetHealthGuard(
            UUID entityId,
            int callerSourceId,
            float oldHp,
            float newHp,
            float maxHp,
            boolean isPlayer
    );

    HealOutcome processIncomingHeal(
            UUID entityId,
            float rawAmount,
            float currentHp,
            float maxHp,
            float directToPoolRatio,
            float overflowToPoolRatio,
            boolean isPlayer
    );

    void tickBatch(
            long currentTick,
            int count,
            long[] uuidHi,
            long[] uuidLo,
            float[] hp,
            float[] maxHp,
            boolean[] isPlayer,
            float[] outDamageToApply,
            float[] outHealToApply,
            float[] outDamagePool,
            float[] outHealPool
    );

    PoolSnapshot exportSnapshot(UUID entityId);

    boolean importSnapshot(
            UUID entityId,
            boolean isPlayer,
            float damagePool,
            float healPool,
            long checksum,
            boolean verifyChecksum
    );
}
