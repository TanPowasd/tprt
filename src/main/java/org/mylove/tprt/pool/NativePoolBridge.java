package org.mylove.tprt.pool;

import java.util.UUID;

/**
 * Zero-allocation JNI bridge to the Rust `tprt_pool` native library.
 * All native method names and signatures must stay strictly aligned with
 * `native/tprt_pool/src/lib.rs`.
 */
public final class NativePoolBridge implements PoolBackend {

    private static final ThreadLocal<float[]> SCRATCH_5 = ThreadLocal.withInitial(() -> new float[5]);
    private static final ThreadLocal<long[]> SCRATCH_1_LONG = ThreadLocal.withInitial(() -> new long[1]);

    // ===== JNI Native Declarations =====

    static native int nativeGetAbiVersion();

    static native void nativeSetGlobalSanitize(boolean enabled);

    static native void nativeResetRules();

    static native void nativeAddRule(int tier, int kind, String pattern);

    static native int nativeInternSource(String damageType, String sourceClass, String attackerId, String callerPkg);

    static native int nativeClassifySource(int sourceId);

    static native void nativeSetPolicy(
            long uuidHi,
            long uuidLo,
            boolean isPlayer,
            boolean sanitizeEnabled,
            float deferRatio,
            float damageDrainRate,
            float damageDrainFloor,
            int damageDrainInterval,
            float healDrainRate,
            float healDrainFloor,
            int healDrainInterval,
            float emergencyHealRatio,
            int fullHpMode,
            float fullHpDecayRate,
            boolean allowNeutralize,
            float damageCapPerHit,
            float blacklistCapPerHit
    );

    static native void nativeGetPools(long uuidHi, long uuidLo, float[] outPools);

    static native void nativeAddDamagePool(long uuidHi, long uuidLo, boolean isPlayer, float amount, float[] outResult);

    static native void nativeAddHealPool(long uuidHi, long uuidLo, boolean isPlayer, float amount, float[] outResult);

    static native void nativeSetExternalBridgePool(long uuidHi, long uuidLo, boolean isPlayer, float amount);

    static native void nativeBeginToken(long uuidHi, long uuidLo);

    static native void nativeEndToken(long uuidHi, long uuidLo);

    static native void nativeClearEntity(long uuidHi, long uuidLo);

    static native void nativeClearAll();

    static native int nativeProcessIncomingDamage(
            long uuidHi,
            long uuidLo,
            int sourceId,
            float rawAmount,
            float currentHp,
            float maxHp,
            boolean isPlayer,
            boolean bypassAll,
            float[] outFloats
    );

    static native int nativeProcessSetHealthGuard(
            long uuidHi,
            long uuidLo,
            int callerSourceId,
            float oldHp,
            float newHp,
            float maxHp,
            boolean isPlayer,
            float[] outFloats
    );

    static native void nativeProcessIncomingHeal(
            long uuidHi,
            long uuidLo,
            float rawAmount,
            float currentHp,
            float maxHp,
            float directToPoolRatio,
            float overflowToPoolRatio,
            boolean isPlayer,
            float[] outFloats
    );

    static native void nativeTickBatch(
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

    static native void nativeExportSnapshot(long uuidHi, long uuidLo, float[] outFloats, long[] outChecksum);

    static native boolean nativeImportSnapshot(
            long uuidHi,
            long uuidLo,
            boolean isPlayer,
            float dmg,
            float heal,
            long checksum,
            boolean verifyChecksum
    );

    // ===== PoolBackend Implementation =====

    @Override
    public String backendName() {
        return "rust-jni";
    }

    @Override
    public boolean isNative() {
        return true;
    }

    @Override
    public void setGlobalSanitizeForPlayers(boolean enabled) {
        nativeSetGlobalSanitize(enabled);
    }

    @Override
    public void resetRules() {
        nativeResetRules();
    }

    @Override
    public void addRule(int tier, int kind, String pattern) {
        nativeAddRule(tier, kind, pattern != null ? pattern : "");
    }

    @Override
    public int internSource(String damageType, String sourceClass, String attackerId, String callerPackage) {
        return nativeInternSource(
                nonNull(damageType),
                nonNull(sourceClass),
                nonNull(attackerId),
                nonNull(callerPackage)
        );
    }

    @Override
    public int classifySource(int sourceId) {
        return nativeClassifySource(sourceId);
    }

    @Override
    public void setPolicy(UUID entityId, boolean isPlayer, PoolPolicy policy) {
        PoolPolicy p = policy != null ? policy : PoolPolicy.defaults();
        nativeSetPolicy(
                entityId.getMostSignificantBits(),
                entityId.getLeastSignificantBits(),
                isPlayer,
                p.isSanitizeEnabled(),
                p.getDeferRatio(),
                p.getDamageDrainRate(),
                p.getDamageDrainFloor(),
                p.getDamageDrainInterval(),
                p.getHealDrainRate(),
                p.getHealDrainFloor(),
                p.getHealDrainInterval(),
                p.getEmergencyHealRatio(),
                p.getFullHpMode().id,
                p.getFullHpDecayRate(),
                p.isAllowNeutralize(),
                p.getDamageCapPerHit(),
                p.getBlacklistCapPerHit()
        );
    }

    @Override
    public PoolLevels getPools(UUID entityId) {
        float[] out = SCRATCH_5.get();
        nativeGetPools(entityId.getMostSignificantBits(), entityId.getLeastSignificantBits(), out);
        return new PoolLevels(out[0], out[1], out[2]);
    }

    @Override
    public PoolDeltaOutcome addDamagePool(UUID entityId, boolean isPlayer, float amount) {
        float[] out = SCRATCH_5.get();
        nativeAddDamagePool(entityId.getMostSignificantBits(), entityId.getLeastSignificantBits(), isPlayer, amount, out);
        return new PoolDeltaOutcome(out[0], out[1], out[2]);
    }

    @Override
    public PoolDeltaOutcome addHealPool(UUID entityId, boolean isPlayer, float amount) {
        float[] out = SCRATCH_5.get();
        nativeAddHealPool(entityId.getMostSignificantBits(), entityId.getLeastSignificantBits(), isPlayer, amount, out);
        return new PoolDeltaOutcome(out[0], out[1], out[2]);
    }

    @Override
    public void setExternalBridgePool(UUID entityId, boolean isPlayer, float amount) {
        nativeSetExternalBridgePool(entityId.getMostSignificantBits(), entityId.getLeastSignificantBits(), isPlayer, amount);
    }

    @Override
    public void beginToken(UUID entityId) {
        nativeBeginToken(entityId.getMostSignificantBits(), entityId.getLeastSignificantBits());
    }

    @Override
    public void endToken(UUID entityId) {
        nativeEndToken(entityId.getMostSignificantBits(), entityId.getLeastSignificantBits());
    }

    @Override
    public void clearEntity(UUID entityId) {
        nativeClearEntity(entityId.getMostSignificantBits(), entityId.getLeastSignificantBits());
    }

    @Override
    public void clearAll() {
        nativeClearAll();
    }

    @Override
    public DamageOutcome processIncomingDamage(
            UUID entityId,
            int sourceId,
            float rawAmount,
            float currentHp,
            float maxHp,
            boolean isPlayer,
            boolean bypassAll
    ) {
        float[] out = SCRATCH_5.get();
        int flags = nativeProcessIncomingDamage(
                entityId.getMostSignificantBits(),
                entityId.getLeastSignificantBits(),
                sourceId,
                rawAmount,
                currentHp,
                maxHp,
                isPlayer,
                bypassAll,
                out
        );
        return new DamageOutcome(flags, out[0], out[1], out[2], out[3], out[4]);
    }

    @Override
    public SetHealthOutcome processSetHealthGuard(
            UUID entityId,
            int callerSourceId,
            float oldHp,
            float newHp,
            float maxHp,
            boolean isPlayer
    ) {
        float[] out = SCRATCH_5.get();
        int action = nativeProcessSetHealthGuard(
                entityId.getMostSignificantBits(),
                entityId.getLeastSignificantBits(),
                callerSourceId,
                oldHp,
                newHp,
                maxHp,
                isPlayer,
                out
        );
        return new SetHealthOutcome(action, out[0], out[1], out[2], out[3], out[4]);
    }

    @Override
    public HealOutcome processIncomingHeal(
            UUID entityId,
            float rawAmount,
            float currentHp,
            float maxHp,
            float directToPoolRatio,
            float overflowToPoolRatio,
            boolean isPlayer
    ) {
        float[] out = SCRATCH_5.get();
        nativeProcessIncomingHeal(
                entityId.getMostSignificantBits(),
                entityId.getLeastSignificantBits(),
                rawAmount,
                currentHp,
                maxHp,
                directToPoolRatio,
                overflowToPoolRatio,
                isPlayer,
                out
        );
        return new HealOutcome(out[0], out[1], out[2], out[3], out[4]);
    }

    @Override
    public void tickBatch(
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
    ) {
        nativeTickBatch(
                currentTick,
                count,
                uuidHi,
                uuidLo,
                hp,
                maxHp,
                isPlayer,
                outDamageToApply,
                outHealToApply,
                outDamagePool,
                outHealPool
        );
    }

    @Override
    public PoolSnapshot exportSnapshot(UUID entityId) {
        float[] out = SCRATCH_5.get();
        long[] sum = SCRATCH_1_LONG.get();
        nativeExportSnapshot(entityId.getMostSignificantBits(), entityId.getLeastSignificantBits(), out, sum);
        return new PoolSnapshot(out[0], out[1], sum[0]);
    }

    @Override
    public boolean importSnapshot(
            UUID entityId,
            boolean isPlayer,
            float damagePool,
            float healPool,
            long checksum,
            boolean verifyChecksum
    ) {
        return nativeImportSnapshot(
                entityId.getMostSignificantBits(),
                entityId.getLeastSignificantBits(),
                isPlayer,
                damagePool,
                healPool,
                checksum,
                verifyChecksum
        );
    }

    private static String nonNull(String s) {
        return s != null ? s : "";
    }
}
