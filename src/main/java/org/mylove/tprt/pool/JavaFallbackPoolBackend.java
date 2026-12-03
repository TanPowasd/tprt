package org.mylove.tprt.pool;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Pure-Java fallback implementation of {@link PoolBackend} mirroring the exact
 * semantics of `native/tprt_pool` (`rules.rs` + `ledger.rs`) for platforms
 * without a bundled native binary.
 */
public final class JavaFallbackPoolBackend implements PoolBackend {

    private static final String INTERNAL_POOL_DAMAGE_TYPE = "tprt:damage_pool";
    private static final long CHECKSUM_SALT = 0x9E3779B97F4A7C15L;

    private record SourceKey(String damageType, String sourceClass, String attackerId, String callerPkg) {
    }

    private static final class InternedSource {
        final SourceKey key;
        int tier;

        InternedSource(SourceKey key, int tier) {
            this.key = key;
            this.tier = tier;
        }
    }

    private record RuleEntry(int tier, int kind, String pattern) {
    }

    private static final class PoolEntry {
        double damagePool;
        double healPool;
        double externalBridgePool;
        PoolPolicy policy = PoolPolicy.defaults();
        int tokenDepth;
        boolean isPlayer;
        long lastDmgTick;
        long lastHealTick;
    }

    private final List<RuleEntry> rules = new ArrayList<>();
    private final Map<SourceKey, Integer> internMap = new HashMap<>();
    private final List<InternedSource> sources = new ArrayList<>();
    private final Map<UUID, PoolEntry> entities = new HashMap<>();
    private boolean globalSanitizeForPlayers = false;

    @Override
    public String backendName() {
        return "java-fallback";
    }

    @Override
    public boolean isNative() {
        return false;
    }

    @Override
    public synchronized void setGlobalSanitizeForPlayers(boolean enabled) {
        this.globalSanitizeForPlayers = enabled;
    }

    @Override
    public synchronized void resetRules() {
        rules.clear();
        recomputeAllTiers();
    }

    @Override
    public synchronized void addRule(int tier, int kind, String pattern) {
        if (pattern == null) {
            return;
        }
        String norm = pattern.trim().toLowerCase(Locale.ROOT);
        if (norm.isEmpty()) {
            return;
        }
        if (tier != TIER_WHITELIST && tier != TIER_BLACKLIST_WASH && tier != TIER_BLACKLIST_IMMUNE) {
            return;
        }
        if (kind < KIND_DAMAGE_TYPE_ID || kind > KIND_CALLER_PACKAGE) {
            return;
        }
        rules.add(new RuleEntry(tier, kind, norm));
        recomputeAllTiers();
    }

    @Override
    public synchronized int internSource(String damageType, String sourceClass, String attackerId, String callerPackage) {
        SourceKey key = new SourceKey(
                normalize(damageType),
                normalize(sourceClass),
                normalize(attackerId),
                normalize(callerPackage)
        );
        Integer existing = internMap.get(key);
        if (existing != null) {
            return existing;
        }
        int tier = evaluateTier(key);
        int id = sources.size() + 1;
        sources.add(new InternedSource(key, tier));
        internMap.put(key, id);
        return id;
    }

    @Override
    public synchronized int classifySource(int sourceId) {
        if (sourceId <= 0 || sourceId > sources.size()) {
            return TIER_NORMAL;
        }
        return sources.get(sourceId - 1).tier;
    }

    @Override
    public synchronized void setPolicy(UUID entityId, boolean isPlayer, PoolPolicy policy) {
        PoolEntry entry = entities.computeIfAbsent(entityId, k -> new PoolEntry());
        entry.isPlayer = isPlayer;
        entry.policy = policy != null ? policy : PoolPolicy.defaults();
    }

    @Override
    public synchronized PoolLevels getPools(UUID entityId) {
        PoolEntry entry = entities.get(entityId);
        if (entry == null) {
            return new PoolLevels(0.0f, 0.0f, 0.0f);
        }
        return new PoolLevels((float) entry.damagePool, (float) entry.healPool, (float) entry.externalBridgePool);
    }

    @Override
    public synchronized PoolDeltaOutcome addDamagePool(UUID entityId, boolean isPlayer, float amount) {
        if (!Float.isFinite(amount) || amount <= 0.0f) {
            PoolLevels cur = getPools(entityId);
            return new PoolDeltaOutcome(0.0f, cur.damagePool(), cur.healPool());
        }
        PoolEntry entry = entities.computeIfAbsent(entityId, k -> new PoolEntry());
        entry.isPlayer = entry.isPlayer || isPlayer;
        entry.damagePool += amount;
        double neutralized = neutralizeEntry(entry);
        return new PoolDeltaOutcome((float) neutralized, (float) entry.damagePool, (float) entry.healPool);
    }

    @Override
    public synchronized PoolDeltaOutcome addHealPool(UUID entityId, boolean isPlayer, float amount) {
        if (!Float.isFinite(amount) || amount <= 0.0f) {
            PoolLevels cur = getPools(entityId);
            return new PoolDeltaOutcome(0.0f, cur.damagePool(), cur.healPool());
        }
        PoolEntry entry = entities.computeIfAbsent(entityId, k -> new PoolEntry());
        entry.isPlayer = entry.isPlayer || isPlayer;
        entry.healPool += amount;
        double neutralized = neutralizeEntry(entry);
        return new PoolDeltaOutcome((float) neutralized, (float) entry.damagePool, (float) entry.healPool);
    }

    @Override
    public synchronized void setExternalBridgePool(UUID entityId, boolean isPlayer, float amount) {
        double safe = sanitizeNonNegative(amount, 0.0f);
        PoolEntry entry = entities.get(entityId);
        if (entry != null) {
            entry.isPlayer = entry.isPlayer || isPlayer;
            entry.externalBridgePool = safe;
        } else if (safe > 0.0 || isPlayer) {
            PoolEntry created = new PoolEntry();
            created.isPlayer = isPlayer;
            created.externalBridgePool = safe;
            entities.put(entityId, created);
        }
    }

    @Override
    public synchronized void beginToken(UUID entityId) {
        PoolEntry entry = entities.computeIfAbsent(entityId, k -> new PoolEntry());
        entry.tokenDepth++;
    }

    @Override
    public synchronized void endToken(UUID entityId) {
        PoolEntry entry = entities.get(entityId);
        if (entry != null && entry.tokenDepth > 0) {
            entry.tokenDepth--;
        }
    }

    @Override
    public synchronized void clearEntity(UUID entityId) {
        entities.remove(entityId);
    }

    @Override
    public synchronized void clearAll() {
        entities.clear();
        rules.clear();
        internMap.clear();
        sources.clear();
    }

    @Override
    public synchronized DamageOutcome processIncomingDamage(
            UUID entityId,
            int sourceId,
            float rawAmount,
            float currentHp,
            float maxHp,
            boolean isPlayer,
            boolean bypassAll
    ) {
        if (!Float.isFinite(rawAmount) || rawAmount <= 0.0f) {
            PoolLevels cur = getPools(entityId);
            return new DamageOutcome(FLAG_CANCEL_ORIGINAL | FLAG_SANITIZED_DROP, 0.0f, 0.0f, 0.0f, cur.damagePool(), cur.healPool());
        }
        if (bypassAll) {
            PoolLevels cur = getPools(entityId);
            return new DamageOutcome(FLAG_PASSTHROUGH, rawAmount, 0.0f, 0.0f, cur.damagePool(), cur.healPool());
        }

        int tier = classifySource(sourceId);
        if (tier == TIER_WHITELIST) {
            PoolLevels cur = getPools(entityId);
            return new DamageOutcome(FLAG_PASSTHROUGH, rawAmount, 0.0f, 0.0f, cur.damagePool(), cur.healPool());
        }

        PoolEntry existing = entities.get(entityId);
        boolean isActive = (existing != null && existing.policy.isSanitizeEnabled())
                || (isPlayer && globalSanitizeForPlayers);

        if (tier == TIER_BLACKLIST_IMMUNE && (isActive || existing == null)) {
            PoolLevels cur = getPools(entityId);
            return new DamageOutcome(FLAG_CANCEL_ORIGINAL | FLAG_SANITIZED_DROP, 0.0f, 0.0f, 0.0f, cur.damagePool(), cur.healPool());
        }

        if (!isActive && tier == TIER_NORMAL) {
            PoolLevels cur = getPools(entityId);
            return new DamageOutcome(FLAG_PASSTHROUGH, rawAmount, 0.0f, 0.0f, cur.damagePool(), cur.healPool());
        }

        PoolEntry entry = entities.computeIfAbsent(entityId, k -> new PoolEntry());
        entry.isPlayer = entry.isPlayer || isPlayer;
        PoolPolicy policy = entry.policy;
        float safeMaxHp = Math.max(1.0f, sanitizeNonNegative(maxHp, 20.0f));

        double cleanAmount = rawAmount;
        int flags = 0;

        double effectiveDefer;
        if (tier == TIER_BLACKLIST_WASH) {
            double cap = policy.getBlacklistCapPerHit() > 0.0f
                    ? policy.getBlacklistCapPerHit()
                    : Math.max(20.0, safeMaxHp);
            cleanAmount = Math.min(cleanAmount, cap);
            flags |= FLAG_CANCEL_ORIGINAL | FLAG_BLACKLIST_WASHED;
            effectiveDefer = 1.0;
        } else {
            if (policy.getDamageCapPerHit() > 0.0f) {
                cleanAmount = Math.min(cleanAmount, policy.getDamageCapPerHit());
            }
            effectiveDefer = policy.getDeferRatio();
        }

        double deferred = cleanAmount * effectiveDefer;
        double passthrough = Math.max(0.0, cleanAmount - deferred);

        if (passthrough > 0.0 && policy.getEmergencyHealRatio() > 0.0f && entry.healPool > 0.0) {
            double maxEmergency = passthrough * policy.getEmergencyHealRatio();
            double absorbed = Math.min(maxEmergency, entry.healPool);
            if (absorbed > 0.0) {
                entry.healPool -= absorbed;
                passthrough -= absorbed;
                flags |= FLAG_EMERGENCY_HEALED;
            }
        }

        if (deferred > 0.0) {
            entry.damagePool += deferred;
        }

        double neutralized = neutralizeEntry(entry);
        if (neutralized > 0.0) {
            flags |= FLAG_NEUTRALIZED;
        }

        if (passthrough > 1e-6) {
            flags |= FLAG_PASSTHROUGH;
        } else {
            passthrough = 0.0;
            flags |= FLAG_CANCEL_ORIGINAL;
        }

        return new DamageOutcome(
                flags,
                (float) passthrough,
                (float) deferred,
                (float) neutralized,
                (float) entry.damagePool,
                (float) entry.healPool
        );
    }

    @Override
    public synchronized SetHealthOutcome processSetHealthGuard(
            UUID entityId,
            int callerSourceId,
            float oldHp,
            float newHp,
            float maxHp,
            boolean isPlayer
    ) {
        float safeOld = sanitizeNonNegative(oldHp, 0.0f);
        PoolEntry existing = entities.get(entityId);
        if (existing != null && existing.tokenDepth > 0) {
            PoolLevels cur = getPools(entityId);
            return new SetHealthOutcome(GUARD_ALLOW, newHp, 0.0f, 0.0f, cur.damagePool(), cur.healPool());
        }

        if (!Float.isFinite(newHp)) {
            PoolLevels cur = getPools(entityId);
            return new SetHealthOutcome(GUARD_REVERT_ONLY, safeOld, 0.0f, 0.0f, cur.damagePool(), cur.healPool());
        }

        if (newHp >= safeOld) {
            PoolLevels cur = getPools(entityId);
            return new SetHealthOutcome(GUARD_ALLOW, newHp, 0.0f, 0.0f, cur.damagePool(), cur.healPool());
        }

        boolean isActive = (existing != null && existing.policy.isSanitizeEnabled())
                || (isPlayer && globalSanitizeForPlayers);

        int tier = classifySource(callerSourceId);
        if (tier == TIER_WHITELIST || (!isActive && tier == TIER_NORMAL)) {
            PoolLevels cur = getPools(entityId);
            return new SetHealthOutcome(GUARD_ALLOW, newHp, 0.0f, 0.0f, cur.damagePool(), cur.healPool());
        }

        if (tier == TIER_BLACKLIST_IMMUNE) {
            PoolLevels cur = getPools(entityId);
            return new SetHealthOutcome(GUARD_REVERT_ONLY, safeOld, 0.0f, 0.0f, cur.damagePool(), cur.healPool());
        }

        double rawDrop = safeOld - Math.max(0.0f, newHp);
        PoolEntry entry = entities.computeIfAbsent(entityId, k -> new PoolEntry());
        entry.isPlayer = entry.isPlayer || isPlayer;
        PoolPolicy policy = entry.policy;
        double safeMaxHp = Math.max(1.0, sanitizeNonNegative(maxHp, 20.0f));

        double cap;
        if (tier == TIER_BLACKLIST_WASH) {
            cap = policy.getBlacklistCapPerHit() > 0.0f
                    ? policy.getBlacklistCapPerHit()
                    : Math.max(20.0, safeMaxHp);
        } else if (policy.getDamageCapPerHit() > 0.0f) {
            cap = policy.getDamageCapPerHit();
        } else {
            cap = Double.POSITIVE_INFINITY;
        }

        double washed = Math.max(0.0, Math.min(rawDrop, cap));
        entry.damagePool += washed;
        double neutralized = neutralizeEntry(entry);

        return new SetHealthOutcome(
                GUARD_REVERT_AND_WASH,
                safeOld,
                (float) washed,
                (float) neutralized,
                (float) entry.damagePool,
                (float) entry.healPool
        );
    }

    @Override
    public synchronized HealOutcome processIncomingHeal(
            UUID entityId,
            float rawAmount,
            float currentHp,
            float maxHp,
            float directToPoolRatio,
            float overflowToPoolRatio,
            boolean isPlayer
    ) {
        if (!Float.isFinite(rawAmount) || rawAmount <= 0.0f) {
            PoolLevels cur = getPools(entityId);
            return new HealOutcome(0.0f, 0.0f, 0.0f, cur.damagePool(), cur.healPool());
        }

        double directRatio = sanitizeUnit(directToPoolRatio, 0.0f);
        double overflowRatio = sanitizeUnit(overflowToPoolRatio, 0.0f);
        double safeHp = sanitizeNonNegative(currentHp, 0.0f);
        double safeMax = Math.max(1.0, sanitizeNonNegative(maxHp, 20.0f));

        double amount = rawAmount;
        double directToPool = amount * directRatio;
        double directHeal = Math.max(0.0, amount - directToPool);
        double overflow = Math.max(0.0, safeHp + directHeal - safeMax);
        double overflowStored = overflow * overflowRatio;
        double passthroughHeal = Math.max(0.0, directHeal - overflowStored);
        double totalStored = directToPool + overflowStored;

        if (totalStored <= 0.0 && !entities.containsKey(entityId)) {
            return new HealOutcome((float) passthroughHeal, 0.0f, 0.0f, 0.0f, 0.0f);
        }

        PoolEntry entry = entities.computeIfAbsent(entityId, k -> new PoolEntry());
        entry.isPlayer = entry.isPlayer || isPlayer;
        entry.healPool += totalStored;
        double neutralized = neutralizeEntry(entry);

        return new HealOutcome(
                (float) passthroughHeal,
                (float) totalStored,
                (float) neutralized,
                (float) entry.damagePool,
                (float) entry.healPool
        );
    }

    @Override
    public synchronized void tickBatch(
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
        int n = Math.min(count, Math.min(uuidHi.length, Math.min(uuidLo.length,
                Math.min(hp.length, Math.min(maxHp.length, Math.min(isPlayer.length,
                        Math.min(outDamageToApply.length, Math.min(outHealToApply.length,
                                Math.min(outDamagePool.length, outHealPool.length)))))))));

        for (int i = 0; i < n; i++) {
            outDamageToApply[i] = 0.0f;
            outHealToApply[i] = 0.0f;
            outDamagePool[i] = 0.0f;
            outHealPool[i] = 0.0f;

            UUID key = new UUID(uuidHi[i], uuidLo[i]);
            PoolEntry entry = entities.get(key);
            if (entry == null) {
                continue;
            }
            entry.isPlayer = entry.isPlayer || isPlayer[i];
            PoolPolicy policy = entry.policy;

            neutralizeEntry(entry);

            if (entry.damagePool > 0.0) {
                long interval = Math.max(1, policy.getDamageDrainInterval());
                if (entry.lastDmgTick == 0 || currentTick - entry.lastDmgTick >= interval) {
                    entry.lastDmgTick = currentTick;
                    double step = Math.min(
                            entry.damagePool,
                            Math.max(policy.getDamageDrainFloor(), entry.damagePool * policy.getDamageDrainRate())
                    );
                    entry.damagePool = Math.max(0.0, entry.damagePool - step);
                    if (entry.damagePool < 1e-4) {
                        entry.damagePool = 0.0;
                    }
                    outDamageToApply[i] = (float) step;
                }
            } else {
                entry.lastDmgTick = 0;
            }

            if (entry.healPool > 0.0) {
                long interval = Math.max(1, policy.getHealDrainInterval());
                if (entry.lastHealTick == 0 || currentTick - entry.lastHealTick >= interval) {
                    entry.lastHealTick = currentTick;
                    double safeHp = sanitizeNonNegative(hp[i], 0.0f);
                    double safeMax = Math.max(1.0, sanitizeNonNegative(maxHp[i], 20.0f));
                    double missing = Math.max(0.0, safeMax - safeHp);

                    if (missing <= 1e-4) {
                        if (policy.getFullHpMode() == PoolPolicy.FullHpMode.DRAIN_OVERFLOW) {
                            double step = Math.min(
                                    entry.healPool,
                                    Math.max(policy.getHealDrainFloor(), entry.healPool * policy.getHealDrainRate())
                            );
                            entry.healPool = Math.max(0.0, entry.healPool - step);
                            outHealToApply[i] = (float) step;
                        } else if (policy.getFullHpMode() == PoolPolicy.FullHpMode.DECAY) {
                            double decay = Math.min(entry.healPool, entry.healPool * policy.getFullHpDecayRate());
                            entry.healPool = Math.max(0.0, entry.healPool - decay);
                        }
                    } else {
                        double rawStep = Math.min(
                                entry.healPool,
                                Math.max(policy.getHealDrainFloor(), entry.healPool * policy.getHealDrainRate())
                        );
                        double step = policy.getFullHpMode() == PoolPolicy.FullHpMode.DRAIN_OVERFLOW
                                ? rawStep
                                : Math.min(rawStep, missing);
                        entry.healPool = Math.max(0.0, entry.healPool - step);
                        outHealToApply[i] = (float) step;
                    }

                    if (entry.healPool < 1e-4) {
                        entry.healPool = 0.0;
                    }
                }
            } else {
                entry.lastHealTick = 0;
            }

            outDamagePool[i] = (float) entry.damagePool;
            outHealPool[i] = (float) entry.healPool;

            if (!entry.isPlayer
                    && entry.damagePool <= 0.0
                    && entry.healPool <= 0.0
                    && entry.externalBridgePool <= 0.0
                    && !entry.policy.isSanitizeEnabled()
                    && entry.tokenDepth == 0) {
                entities.remove(key);
            }
        }
    }

    @Override
    public synchronized PoolSnapshot exportSnapshot(UUID entityId) {
        PoolLevels levels = getPools(entityId);
        long checksum = computeChecksum(entityId, levels.damagePool(), levels.healPool());
        return new PoolSnapshot(levels.damagePool(), levels.healPool(), checksum);
    }

    @Override
    public synchronized boolean importSnapshot(
            UUID entityId,
            boolean isPlayer,
            float damagePool,
            float healPool,
            long checksum,
            boolean verifyChecksum
    ) {
        float safeDmg = sanitizeNonNegative(damagePool, 0.0f);
        float safeHeal = sanitizeNonNegative(healPool, 0.0f);
        if (verifyChecksum && computeChecksum(entityId, safeDmg, safeHeal) != checksum) {
            return false;
        }
        PoolEntry entry = entities.computeIfAbsent(entityId, k -> new PoolEntry());
        entry.isPlayer = entry.isPlayer || isPlayer;
        entry.damagePool = safeDmg;
        entry.healPool = safeHeal;
        neutralizeEntry(entry);
        return true;
    }

    private void recomputeAllTiers() {
        for (InternedSource src : sources) {
            src.tier = evaluateTier(src.key);
        }
    }

    private int evaluateTier(SourceKey key) {
        if (INTERNAL_POOL_DAMAGE_TYPE.equals(key.damageType)) {
            return TIER_WHITELIST;
        }
        if (matchesTier(TIER_WHITELIST, key)) {
            return TIER_WHITELIST;
        }
        if (matchesTier(TIER_BLACKLIST_IMMUNE, key)) {
            return TIER_BLACKLIST_IMMUNE;
        }
        if (matchesTier(TIER_BLACKLIST_WASH, key)) {
            return TIER_BLACKLIST_WASH;
        }
        return TIER_NORMAL;
    }

    private boolean matchesTier(int targetTier, SourceKey key) {
        for (RuleEntry rule : rules) {
            if (rule.tier == targetTier && ruleMatches(rule, key)) {
                return true;
            }
        }
        return false;
    }

    private static boolean ruleMatches(RuleEntry rule, SourceKey key) {
        return switch (rule.kind) {
            case KIND_DAMAGE_TYPE_ID -> matchWildcardOrExact(rule.pattern, key.damageType);
            case KIND_MOD_NAMESPACE -> rule.pattern.equals(extractNamespace(key.damageType))
                    || rule.pattern.equals(extractNamespace(key.attackerId));
            case KIND_SOURCE_CLASS -> matchPrefixOrWildcard(rule.pattern, key.sourceClass);
            case KIND_ATTACKER_ID -> matchWildcardOrExact(rule.pattern, key.attackerId);
            case KIND_CALLER_PACKAGE -> matchPrefixOrWildcard(rule.pattern, key.callerPkg);
            default -> false;
        };
    }

    private static String extractNamespace(String id) {
        int idx = id.indexOf(':');
        return idx > 0 ? id.substring(0, idx) : null;
    }

    private static boolean matchWildcardOrExact(String pattern, String value) {
        if (value.isEmpty()) {
            return false;
        }
        if (pattern.endsWith("*")) {
            return value.startsWith(pattern.substring(0, pattern.length() - 1));
        }
        return value.equals(pattern);
    }

    private static boolean matchPrefixOrWildcard(String pattern, String value) {
        if (value.isEmpty()) {
            return false;
        }
        if (pattern.endsWith("*")) {
            return value.startsWith(pattern.substring(0, pattern.length() - 1));
        }
        return value.equals(pattern) || value.startsWith(pattern);
    }

    private static double neutralizeEntry(PoolEntry entry) {
        if (!entry.policy.isAllowNeutralize() || entry.damagePool <= 0.0 || entry.healPool <= 0.0) {
            return 0.0;
        }
        double neutralized = Math.min(entry.damagePool, entry.healPool);
        entry.damagePool = Math.max(0.0, entry.damagePool - neutralized);
        entry.healPool = Math.max(0.0, entry.healPool - neutralized);
        if (entry.damagePool < 1e-4) {
            entry.damagePool = 0.0;
        }
        if (entry.healPool < 1e-4) {
            entry.healPool = 0.0;
        }
        return neutralized;
    }

    private static String normalize(String s) {
        return s == null ? "" : s.trim().toLowerCase(Locale.ROOT);
    }

    private static float sanitizeUnit(float v, float fallback) {
        if (!Float.isFinite(v)) {
            return fallback;
        }
        return Math.max(0.0f, Math.min(1.0f, v));
    }

    private static float sanitizeNonNegative(float v, float fallback) {
        return Float.isFinite(v) && v >= 0.0f ? v : fallback;
    }

    public static long computeChecksum(UUID entityId, float dmg, float heal) {
        long h = CHECKSUM_SALT;
        h ^= entityId.getMostSignificantBits();
        h *= 0xBF58476D1CE4E5B9L;
        h ^= entityId.getLeastSignificantBits();
        h *= 0x94D049BB133111EBL;
        h ^= Integer.toUnsignedLong(Float.floatToRawIntBits(dmg));
        h *= 0xBF58476D1CE4E5B9L;
        h ^= Integer.toUnsignedLong(Float.floatToRawIntBits(heal));
        h ^= (h >>> 31);
        return h;
    }
}
