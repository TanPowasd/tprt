package org.mylove.tprt.pool;

import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingHealEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;
import org.mylove.tprt.Modifiers.re.happiest_girl_in_the_world;
import org.mylove.tprt.Modifiers.re.what_do_you_do_at_the_end_of_the_world;
import org.mylove.tprt.hooks.PoolModifierHook;
import org.mylove.tprt.hooks.TprtHooks;
import org.mylove.tprt.perf.cache.TprtEntityStateCache;
import org.mylove.tprt.registries.ModDamageSource;
import slimeknights.tconstruct.library.modifiers.ModifierEntry;
import slimeknights.tconstruct.library.tools.item.IModifiable;
import slimeknights.tconstruct.library.tools.nbt.IToolStackView;
import slimeknights.tconstruct.library.tools.nbt.ToolStack;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Runtime coordinator bridging Minecraft/Forge combat & lifecycle events with
 * {@link PoolEngine#backend()} (Rust JNI native ledger or pure-Java fallback).
 */
public final class EntityPoolManager {

    private static final String NBT_DAMAGE_POOL = "tprt_pool_damage";
    private static final String NBT_HEAL_POOL = "tprt_pool_heal";
    private static final String NBT_CHECKSUM = "tprt_pool_checksum";

    private static final EquipmentSlot[] POLICY_SLOTS = {
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET,
            EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND
    };

    private static final StackWalker STACK_WALKER = StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);
    private static final ThreadLocal<Boolean> APPLYING_POOL_HEAL = ThreadLocal.withInitial(() -> false);
    private static final ThreadLocal<Boolean> APPLYING_POOL_DAMAGE = ThreadLocal.withInitial(() -> false);

    private static final class EntityRuntimeMeta {
        final UUID uuid;
        WeakReference<LivingEntity> ref;
        boolean isPlayer;
        boolean protectedActive;
        float directHealToPoolRatio;
        float overflowHealToPoolRatio;
        float lastTrackedHealth = -1.0f;
        float lastTrackedMaxHealth = -1.0f;
        long lastPolicyTick = Long.MIN_VALUE;
        volatile boolean policyDirty = true;
        int localTokenDepth = 0;

        EntityRuntimeMeta(LivingEntity entity) {
            this.uuid = entity.getUUID();
            this.ref = new WeakReference<>(entity);
            this.isPlayer = entity instanceof Player;
        }
    }

    private record SourceTuple(String damageType, String sourceClass, String attackerId) {
    }

    private static final Map<UUID, EntityRuntimeMeta> TRACKED = new ConcurrentHashMap<>();
    private static final Map<SourceTuple, Integer> SOURCE_CACHE = new ConcurrentHashMap<>();
    private static final Map<String, Integer> CALLER_CACHE = new ConcurrentHashMap<>();

    // Reusable batch tick buffers (server thread only)
    private static long[] batchHi = new long[32];
    private static long[] batchLo = new long[32];
    private static float[] batchHp = new float[32];
    private static float[] batchMaxHp = new float[32];
    private static boolean[] batchIsPlayer = new boolean[32];
    private static float[] batchDmgApply = new float[32];
    private static float[] batchHealApply = new float[32];
    private static float[] batchDmgPool = new float[32];
    private static float[] batchHealPool = new float[32];
    private static final List<LivingEntity> BATCH_ENTITIES = new ArrayList<>(32);

    private EntityPoolManager() {
    }

    // ============================================================
    //  Public API for Modifiers / Compat / Diagnostics
    // ============================================================

    public static PoolBackend.PoolLevels getPools(LivingEntity entity) {
        if (entity == null) {
            return new PoolBackend.PoolLevels(0.0f, 0.0f, 0.0f);
        }
        return PoolEngine.backend().getPools(entity.getUUID());
    }

    public static PoolBackend.PoolDeltaOutcome addDamagePool(LivingEntity entity, float amount) {
        if (entity == null || entity.level().isClientSide) {
            return new PoolBackend.PoolDeltaOutcome(0f, 0f, 0f);
        }
        ensureTracked(entity);
        PoolBackend.PoolDeltaOutcome out = PoolEngine.backend().addDamagePool(entity.getUUID(), entity instanceof Player, amount);
        if (out.neutralized() > 0.0f) {
            MinecraftForge.EVENT_BUS.post(new PoolEvents.PoolNeutralizedEvent(entity, out.neutralized(), out.damagePool(), out.healPool()));
        }
        return out;
    }

    public static PoolBackend.PoolDeltaOutcome addHealPool(LivingEntity entity, float amount) {
        if (entity == null || entity.level().isClientSide) {
            return new PoolBackend.PoolDeltaOutcome(0f, 0f, 0f);
        }
        ensureTracked(entity);
        PoolBackend.PoolDeltaOutcome out = PoolEngine.backend().addHealPool(entity.getUUID(), entity instanceof Player, amount);
        if (out.neutralized() > 0.0f) {
            MinecraftForge.EVENT_BUS.post(new PoolEvents.PoolNeutralizedEvent(entity, out.neutralized(), out.damagePool(), out.healPool()));
        }
        return out;
    }

    public static boolean isProtectedFast(@Nullable LivingEntity entity) {
        if (entity == null || entity.level().isClientSide) {
            return false;
        }
        EntityRuntimeMeta meta = TRACKED.get(entity.getUUID());
        if (meta != null) {
            return meta.protectedActive;
        }
        return entity instanceof Player && PoolConfig.isGlobalSanitizeForPlayers();
    }

    public static boolean hasActiveToken(@Nullable LivingEntity entity) {
        if (entity == null) {
            return false;
        }
        EntityRuntimeMeta meta = TRACKED.get(entity.getUUID());
        return meta != null && meta.localTokenDepth > 0;
    }

    public static void beginInternalToken(@Nullable LivingEntity entity) {
        if (entity == null || entity.level().isClientSide) {
            return;
        }
        EntityRuntimeMeta meta = TRACKED.get(entity.getUUID());
        if (meta == null && !(entity instanceof Player && PoolConfig.isGlobalSanitizeForPlayers())) {
            return;
        }
        if (meta == null) {
            meta = ensureTracked(entity);
        }
        meta.localTokenDepth++;
        PoolEngine.backend().beginToken(entity.getUUID());
    }

    public static void endInternalToken(@Nullable LivingEntity entity) {
        if (entity == null || entity.level().isClientSide) {
            return;
        }
        EntityRuntimeMeta meta = TRACKED.get(entity.getUUID());
        if (meta == null || meta.localTokenDepth <= 0) {
            return;
        }
        meta.localTokenDepth--;
        PoolEngine.backend().endToken(entity.getUUID());
    }

    public static void clearServerState() {
        TRACKED.clear();
        SOURCE_CACHE.clear();
        CALLER_CACHE.clear();
        BATCH_ENTITIES.clear();
        PoolEngine.backend().clearAll();
        PoolConfig.syncRulesToBackend();
    }

    // ============================================================
    //  Policy Aggregation
    // ============================================================

    public static void refreshPolicyNow(LivingEntity entity) {
        if (entity == null || entity.level().isClientSide) {
            return;
        }
        EntityRuntimeMeta meta = TRACKED.computeIfAbsent(entity.getUUID(), id -> new EntityRuntimeMeta(entity));
        meta.ref = new WeakReference<>(entity);
        aggregateAndPushPolicy(entity, meta, entity.level().getGameTime());
    }

    public static void markPolicyDirty(LivingEntity entity) {
        if (entity == null || entity.level().isClientSide) {
            return;
        }
        EntityRuntimeMeta meta = TRACKED.get(entity.getUUID());
        if (meta != null) {
            meta.policyDirty = true;
        }
    }

    private static EntityRuntimeMeta ensureTracked(LivingEntity entity) {
        EntityRuntimeMeta meta = TRACKED.computeIfAbsent(entity.getUUID(), id -> new EntityRuntimeMeta(entity));
        meta.ref = new WeakReference<>(entity);
        long gameTime = entity.level().getGameTime();
        if (meta.policyDirty || meta.lastPolicyTick == Long.MIN_VALUE || Math.abs(gameTime - meta.lastPolicyTick) >= 100L) {
            aggregateAndPushPolicy(entity, meta, gameTime);
        }
        return meta;
    }

    private static void aggregateAndPushPolicy(LivingEntity entity, EntityRuntimeMeta meta, long gameTime) {
        meta.lastPolicyTick = gameTime;
        meta.policyDirty = false;
        PoolModifierHook.PoolAggregationContext ctx = new PoolModifierHook.PoolAggregationContext();

        for (EquipmentSlot slot : POLICY_SLOTS) {
            ItemStack stack = entity.getItemBySlot(slot);
            if (stack.isEmpty() || !(stack.getItem() instanceof IModifiable) || !ToolStack.isInitialized(stack)) {
                continue;
            }
            ToolStack tool = ToolStack.from(stack);
            if (tool.isBroken()) {
                continue;
            }
            for (ModifierEntry mod : tool.getModifierList()) {
                mod.getHook(TprtHooks.POOL_HOOK).contributePoolPolicy(tool, mod, entity, ctx);
            }
        }

        List<TprtEntityStateCache.CurioSlotRecord> curioSlots = TprtEntityStateCache.getCurioSlots(entity, false);
        for (int i = 0, size = curioSlots.size(); i < size; i++) {
            TprtEntityStateCache.CurioSlotRecord rec = curioSlots.get(i);
            if (rec.isCosmetic) {
                continue;
            }
            ItemStack stack = rec.stack;
            if (stack.isEmpty() || !(stack.getItem() instanceof IModifiable) || !ToolStack.isInitialized(stack)) {
                continue;
            }
            ToolStack tool = ToolStack.from(stack);
            if (tool.isBroken()) {
                continue;
            }
            for (ModifierEntry mod : tool.getModifierList()) {
                mod.getHook(TprtHooks.POOL_HOOK).contributePoolPolicy(tool, mod, entity, ctx);
            }
        }

        boolean isPlayer = entity instanceof Player;
        if (!ctx.hasPoolModifier && isPlayer && PoolConfig.isGlobalSanitizeForPlayers()) {
            ctx.sanitizeEnabled = true;
            ctx.deferRatio = PoolConfig.getGlobalDefaultDeferRatio();
        }
        if (ctx.blacklistCapPerHit <= 0.0f) {
            ctx.blacklistCapPerHit = PoolConfig.getDefaultBlacklistCap();
        }

        meta.protectedActive = ctx.sanitizeEnabled;
        meta.directHealToPoolRatio = Math.max(0.0f, Math.min(1.0f, ctx.directHealToPoolRatio));
        meta.overflowHealToPoolRatio = Math.max(0.0f, Math.min(1.0f, ctx.overflowHealToPoolRatio));

        PoolEngine.backend().setPolicy(entity.getUUID(), isPlayer, ctx.toPolicy());

        if (entity instanceof Player player) {
            float extPool = what_do_you_do_at_the_end_of_the_world.getHudSnapshot(player).poolTenths() / 10.0f;
            PoolEngine.backend().setExternalBridgePool(entity.getUUID(), true, extPool);
        }
    }

    // ============================================================
    //  Event Handlers: Sanitize, Defer, Heal, and Guard
    // ============================================================

    public static void handleLivingAttack(LivingAttackEvent event) {
        LivingEntity entity = event.getEntity();
        if (entity == null || entity.level().isClientSide || event.isCanceled()) {
            return;
        }
        DamageSource source = event.getSource();
        if (source == null || source.is(ModDamageSource.TPRT_DAMAGE_POOL) || source.is(DamageTypes.GENERIC_KILL)) {
            return;
        }
        if (!isProtectedFast(entity) && !hasActivePools(entity)) {
            return;
        }

        float raw = event.getAmount();
        if (!Float.isFinite(raw) || raw <= 0.0f) {
            event.setCanceled(true);
            return;
        }

        int sourceId = internDamageSource(source);
        int tier = PoolEngine.backend().classifySource(sourceId);
        if (tier == PoolBackend.TIER_WHITELIST) {
            return;
        }

        if (tier == PoolBackend.TIER_BLACKLIST_IMMUNE || tier == PoolBackend.TIER_BLACKLIST_WASH) {
            ensureTracked(entity);
            PoolBackend.DamageOutcome out = PoolEngine.backend().processIncomingDamage(
                    entity.getUUID(),
                    sourceId,
                    raw,
                    entity.getHealth(),
                    entity.getMaxHealth(),
                    entity instanceof Player,
                    false
            );
            PoolEvents.DamageInterceptEvent custom = new PoolEvents.DamageInterceptEvent(entity, source, out);
            MinecraftForge.EVENT_BUS.post(custom);
            event.setCanceled(true);
            if (out.neutralized() > 0.0f) {
                MinecraftForge.EVENT_BUS.post(new PoolEvents.PoolNeutralizedEvent(
                        entity, out.neutralized(), out.damagePool(), out.healPool()));
            }
        }
    }

    public static void handleLivingHurt(LivingHurtEvent event) {
        LivingEntity entity = event.getEntity();
        if (entity == null || entity.level().isClientSide || event.isCanceled()) {
            return;
        }
        if (!isProtectedFast(entity)) {
            return;
        }
        if (!Float.isFinite(event.getAmount()) || event.getAmount() <= 0.0f) {
            event.setAmount(0.0f);
            event.setCanceled(true);
        }
    }

    public static void handleLivingDamage(LivingDamageEvent event) {
        LivingEntity entity = event.getEntity();
        if (entity == null || entity.level().isClientSide || event.isCanceled()) {
            return;
        }
        DamageSource source = event.getSource();
        if (source == null || source.is(ModDamageSource.TPRT_DAMAGE_POOL)) {
            return;
        }
        if (APPLYING_POOL_DAMAGE.get()) {
            return;
        }
        if (!isProtectedFast(entity) && !hasActivePools(entity)) {
            return;
        }

        EntityRuntimeMeta meta = ensureTracked(entity);
        boolean bypassAll = source.is(DamageTypes.GENERIC_KILL)
                || (entity instanceof Player p && (p.isCreative() || p.isSpectator()));
        int sourceId = internDamageSource(source);

        PoolBackend.DamageOutcome out = PoolEngine.backend().processIncomingDamage(
                entity.getUUID(),
                sourceId,
                event.getAmount(),
                entity.getHealth(),
                entity.getMaxHealth(),
                entity instanceof Player,
                bypassAll
        );

        PoolEvents.DamageInterceptEvent intercept = new PoolEvents.DamageInterceptEvent(entity, source, out);
        if (MinecraftForge.EVENT_BUS.post(intercept) || out.shouldCancelOriginal() || out.passthrough() <= 0.0f) {
            event.setAmount(0.0f);
            event.setCanceled(true);
            meta.lastTrackedHealth = entity.getHealth();
        } else {
            event.setAmount(out.passthrough());
            meta.lastTrackedHealth = Math.max(0.0f, entity.getHealth() - out.passthrough());
        }

        if (out.neutralized() > 0.0f) {
            MinecraftForge.EVENT_BUS.post(new PoolEvents.PoolNeutralizedEvent(
                    entity, out.neutralized(), out.damagePool(), out.healPool()));
        }
    }

    public static void handleLivingHeal(LivingHealEvent event) {
        LivingEntity entity = event.getEntity();
        if (entity == null || entity.level().isClientSide || event.isCanceled()) {
            return;
        }
        if (APPLYING_POOL_HEAL.get()) {
            return;
        }
        if (!isProtectedFast(entity)) {
            return;
        }

        EntityRuntimeMeta meta = ensureTracked(entity);
        if (meta.directHealToPoolRatio <= 0.0f && meta.overflowHealToPoolRatio <= 0.0f) {
            meta.lastTrackedHealth = Math.min(entity.getMaxHealth(), entity.getHealth() + Math.max(0.0f, event.getAmount()));
            return;
        }

        PoolBackend.HealOutcome out = PoolEngine.backend().processIncomingHeal(
                entity.getUUID(),
                event.getAmount(),
                entity.getHealth(),
                entity.getMaxHealth(),
                meta.directHealToPoolRatio,
                meta.overflowHealToPoolRatio,
                entity instanceof Player
        );

        if (out.passthroughHeal() <= 0.0f) {
            event.setAmount(0.0f);
            event.setCanceled(true);
        } else {
            event.setAmount(out.passthroughHeal());
        }

        meta.lastTrackedHealth = Math.min(entity.getMaxHealth(), entity.getHealth() + out.passthroughHeal());
        if (out.neutralized() > 0.0f) {
            MinecraftForge.EVENT_BUS.post(new PoolEvents.PoolNeutralizedEvent(
                    entity, out.neutralized(), out.damagePool(), out.healPool()));
        }
    }

    // ============================================================
    //  Mixin Guards: setHealth & die & DataAccessor Fallback
    // ============================================================

    /**
     * Evaluates a direct {@link LivingEntity#setHealth(float)} call.
     *
     * @return {@code true} if the call should be canceled by the Mixin.
     */
    public static boolean interceptSetHealth(LivingEntity entity, float newHealth) {
        if (entity == null || entity.level().isClientSide || !isProtectedFast(entity)) {
            return false;
        }
        if (hasActiveToken(entity)) {
            return false;
        }
        float oldHealth = entity.getHealth();
        if (Float.isFinite(newHealth) && newHealth >= oldHealth) {
            EntityRuntimeMeta meta = TRACKED.get(entity.getUUID());
            if (meta != null) {
                meta.lastTrackedHealth = newHealth;
            }
            return false;
        }

        String caller = resolveExternalCaller();
        int callerId = internCaller(caller);
        EntityRuntimeMeta meta = ensureTracked(entity);

        PoolBackend.SetHealthOutcome out = PoolEngine.backend().processSetHealthGuard(
                entity.getUUID(),
                callerId,
                oldHealth,
                newHealth,
                entity.getMaxHealth(),
                entity instanceof Player
        );

        if (out.action() == PoolBackend.GUARD_ALLOW) {
            meta.lastTrackedHealth = newHealth;
            return false;
        }

        meta.lastTrackedHealth = oldHealth;
        if (out.neutralized() > 0.0f) {
            MinecraftForge.EVENT_BUS.post(new PoolEvents.PoolNeutralizedEvent(
                    entity, out.neutralized(), out.damagePool(), out.healPool()));
        }
        return true;
    }

    /**
     * Evaluates an unexpected {@link LivingEntity#die(DamageSource)} call.
     *
     * @return {@code true} if the forced {@code die()} should be canceled.
     */
    public static boolean interceptDie(LivingEntity entity, @Nullable DamageSource source) {
        if (entity == null || entity.level().isClientSide || !isProtectedFast(entity)) {
            return false;
        }
        if (entity.getHealth() <= 0.0f || hasActiveToken(entity)) {
            return false;
        }
        if (source != null && source.is(DamageTypes.GENERIC_KILL)) {
            return false;
        }

        String caller = resolveExternalCaller();
        int sourceId = source != null
                ? internDamageSourceWithCaller(source, caller)
                : internCaller(caller);
        int tier = PoolEngine.backend().classifySource(sourceId);
        return tier != PoolBackend.TIER_WHITELIST;
    }

    // ============================================================
    //  Server Batch Tick
    // ============================================================

    public static void tickAllEntities(long serverGameTick) {
        if (TRACKED.isEmpty()) {
            return;
        }

        BATCH_ENTITIES.clear();
        Iterator<Map.Entry<UUID, EntityRuntimeMeta>> it = TRACKED.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, EntityRuntimeMeta> mapEntry = it.next();
            EntityRuntimeMeta meta = mapEntry.getValue();
            LivingEntity entity = meta.ref.get();
            if (entity == null || entity.isRemoved() || !entity.isAlive()) {
                if (!meta.isPlayer) {
                    PoolEngine.backend().clearEntity(meta.uuid);
                    it.remove();
                }
                continue;
            }

            if (entity.level().getGameTime() - meta.lastPolicyTick >= 10L) {
                aggregateAndPushPolicy(entity, meta, entity.level().getGameTime());
            }

            // Secondary fallback for mods mutating SynchedEntityData DATA_HEALTH_ID directly without calling setHealth()
            detectDirectDataHealthTamper(entity, meta);

            BATCH_ENTITIES.add(entity);
        }

        int count = BATCH_ENTITIES.size();
        if (count == 0) {
            return;
        }
        ensureBatchCapacity(count);

        for (int i = 0; i < count; i++) {
            LivingEntity e = BATCH_ENTITIES.get(i);
            UUID id = e.getUUID();
            batchHi[i] = id.getMostSignificantBits();
            batchLo[i] = id.getLeastSignificantBits();
            batchHp[i] = e.getHealth();
            batchMaxHp[i] = e.getMaxHealth();
            batchIsPlayer[i] = e instanceof Player;
        }

        PoolEngine.backend().tickBatch(
                serverGameTick,
                count,
                batchHi,
                batchLo,
                batchHp,
                batchMaxHp,
                batchIsPlayer,
                batchDmgApply,
                batchHealApply,
                batchDmgPool,
                batchHealPool
        );

        for (int i = 0; i < count; i++) {
            LivingEntity entity = BATCH_ENTITIES.get(i);
            if (!entity.isAlive() || entity.isRemoved()) {
                continue;
            }
            float dmg = batchDmgApply[i];
            float heal = batchHealApply[i];
            EntityRuntimeMeta meta = TRACKED.get(entity.getUUID());

            if (heal > 0.0f) {
                APPLYING_POOL_HEAL.set(true);
                try {
                    entity.heal(heal);
                    if (meta != null) {
                        meta.lastTrackedHealth = entity.getHealth();
                    }
                    if (entity instanceof Player player) {
                        happiest_girl_in_the_world.notifyInternalHealthChange(player, entity.getHealth());
                    }
                } finally {
                    APPLYING_POOL_HEAL.remove();
                }
            }

            if (dmg > 0.0f && entity.isAlive()) {
                APPLYING_POOL_DAMAGE.set(true);
                beginInternalToken(entity);
                try {
                    entity.hurt(createPoolDamageSource(entity.level()), dmg);
                    if (meta != null) {
                        meta.lastTrackedHealth = entity.getHealth();
                    }
                    if (entity instanceof Player player) {
                        happiest_girl_in_the_world.notifyInternalHealthChange(player, entity.getHealth());
                    }
                } finally {
                    endInternalToken(entity);
                    APPLYING_POOL_DAMAGE.remove();
                }
            }

            if (dmg > 0.0f || heal > 0.0f) {
                MinecraftForge.EVENT_BUS.post(new PoolEvents.PoolDrainEvent(entity, dmg, heal));
            }
        }
    }

    private static void detectDirectDataHealthTamper(LivingEntity entity, EntityRuntimeMeta meta) {
        float currentHp = entity.getHealth();
        float maxHp = Math.max(1.0f, entity.getMaxHealth());
        if (meta.lastTrackedMaxHealth > 0.0f && maxHp < meta.lastTrackedMaxHealth - 0.05f) {
            meta.lastTrackedHealth = Math.min(meta.lastTrackedHealth, maxHp);
        }
        meta.lastTrackedMaxHealth = maxHp;

        if (!meta.protectedActive || meta.lastTrackedHealth <= 0.0f) {
            meta.lastTrackedHealth = currentHp;
            return;
        }

        if (currentHp < meta.lastTrackedHealth - 0.05f) {
            int unknownCaller = internCaller("");
            PoolBackend.SetHealthOutcome out = PoolEngine.backend().processSetHealthGuard(
                    entity.getUUID(),
                    unknownCaller,
                    meta.lastTrackedHealth,
                    currentHp,
                    maxHp,
                    entity instanceof Player
            );
            if (out.action() != PoolBackend.GUARD_ALLOW) {
                beginInternalToken(entity);
                try {
                    entity.setHealth(meta.lastTrackedHealth);
                } finally {
                    endInternalToken(entity);
                }
            } else {
                meta.lastTrackedHealth = currentHp;
            }
        } else {
            meta.lastTrackedHealth = currentHp;
        }
    }

    // ============================================================
    //  Player Lifecycle & Persistence
    // ============================================================

    public static void onPlayerLogin(ServerPlayer player) {
        if (player == null) {
            return;
        }
        loadFromPlayerNbt(player);
        refreshPolicyNow(player);
    }

    public static void onPlayerLogout(Player player) {
        if (player == null || player.level().isClientSide) {
            return;
        }
        saveToPlayerNbt(player);
        TRACKED.remove(player.getUUID());
        PoolEngine.backend().clearEntity(player.getUUID());
    }

    public static void onPlayerClone(Player oldPlayer, Player newPlayer, boolean wasDeath) {
        if (oldPlayer == null || newPlayer == null || newPlayer.level().isClientSide) {
            return;
        }
        if (wasDeath) {
            PoolEngine.backend().clearEntity(oldPlayer.getUUID());
            PoolEngine.backend().clearEntity(newPlayer.getUUID());
            CompoundTag pers = newPlayer.getPersistentData();
            pers.remove(NBT_DAMAGE_POOL);
            pers.remove(NBT_HEAL_POOL);
            pers.remove(NBT_CHECKSUM);
            TRACKED.remove(oldPlayer.getUUID());
            TRACKED.remove(newPlayer.getUUID());
        } else {
            saveToPlayerNbt(oldPlayer);
            CompoundTag oldTag = oldPlayer.getPersistentData();
            CompoundTag newTag = newPlayer.getPersistentData();
            newTag.putFloat(NBT_DAMAGE_POOL, oldTag.getFloat(NBT_DAMAGE_POOL));
            newTag.putFloat(NBT_HEAL_POOL, oldTag.getFloat(NBT_HEAL_POOL));
            newTag.putLong(NBT_CHECKSUM, oldTag.getLong(NBT_CHECKSUM));
            loadFromPlayerNbt(newPlayer);
            refreshPolicyNow(newPlayer);
        }
    }

    public static void onEntityDeath(LivingEntity entity) {
        if (entity == null || entity.level().isClientSide) {
            return;
        }
        PoolEngine.backend().clearEntity(entity.getUUID());
        TRACKED.remove(entity.getUUID());
        if (entity instanceof Player player) {
            CompoundTag pers = player.getPersistentData();
            pers.remove(NBT_DAMAGE_POOL);
            pers.remove(NBT_HEAL_POOL);
            pers.remove(NBT_CHECKSUM);
        }
    }

    public static void saveToPlayerNbt(Player player) {
        if (player == null || player.level().isClientSide) {
            return;
        }
        PoolBackend.PoolSnapshot snap = PoolEngine.backend().exportSnapshot(player.getUUID());
        CompoundTag tag = player.getPersistentData();
        tag.putFloat(NBT_DAMAGE_POOL, snap.damagePool());
        tag.putFloat(NBT_HEAL_POOL, snap.healPool());
        tag.putLong(NBT_CHECKSUM, snap.checksum());
    }

    public static void loadFromPlayerNbt(Player player) {
        if (player == null || player.level().isClientSide) {
            return;
        }
        CompoundTag tag = player.getPersistentData();
        if (!tag.contains(NBT_DAMAGE_POOL) && !tag.contains(NBT_HEAL_POOL)) {
            return;
        }
        float dmg = tag.getFloat(NBT_DAMAGE_POOL);
        float heal = tag.getFloat(NBT_HEAL_POOL);
        long checksum = tag.getLong(NBT_CHECKSUM);
        boolean verify = PoolConfig.isVerifyNbtChecksum();
        PoolEngine.backend().importSnapshot(player.getUUID(), true, dmg, heal, checksum, verify);
    }

    // ============================================================
    //  Internals
    // ============================================================

    private static boolean hasActivePools(LivingEntity entity) {
        PoolBackend.PoolLevels levels = PoolEngine.backend().getPools(entity.getUUID());
        return levels.damagePool() > 0.0f || levels.healPool() > 0.0f;
    }

    private static DamageSource createPoolDamageSource(Level level) {
        return new DamageSource(
                level.registryAccess()
                        .registryOrThrow(Registries.DAMAGE_TYPE)
                        .getHolderOrThrow(ModDamageSource.TPRT_DAMAGE_POOL)
        );
    }

    private static int internDamageSource(DamageSource source) {
        String dt = source.typeHolder().unwrapKey()
                .map(k -> k.location().toString())
                .orElseGet(source::getMsgId);
        String cls = source.getClass().getName();
        Entity attacker = source.getEntity();
        String aid = "";
        if (attacker != null) {
            ResourceLocation key = ForgeRegistries.ENTITY_TYPES.getKey(attacker.getType());
            if (key != null) {
                aid = key.toString();
            }
        }
        SourceTuple tuple = new SourceTuple(dt, cls, aid);
        return SOURCE_CACHE.computeIfAbsent(tuple, t ->
                PoolEngine.backend().internSource(t.damageType(), t.sourceClass(), t.attackerId(), ""));
    }

    private static int internDamageSourceWithCaller(DamageSource source, String caller) {
        String dt = source.typeHolder().unwrapKey()
                .map(k -> k.location().toString())
                .orElseGet(source::getMsgId);
        String cls = source.getClass().getName();
        Entity attacker = source.getEntity();
        String aid = "";
        if (attacker != null) {
            ResourceLocation key = ForgeRegistries.ENTITY_TYPES.getKey(attacker.getType());
            if (key != null) {
                aid = key.toString();
            }
        }
        return PoolEngine.backend().internSource(dt, cls, aid, caller != null ? caller : "");
    }

    private static int internCaller(String caller) {
        String safe = caller != null ? caller : "";
        return CALLER_CACHE.computeIfAbsent(safe, c ->
                PoolEngine.backend().internSource("", "", "", c));
    }

    private static String resolveExternalCaller() {
        return STACK_WALKER.walk(frames -> frames
                .map(f -> f.getClassName() + "." + f.getMethodName())
                .filter(name -> !name.startsWith("org.mylove.tprt.pool.EntityPoolManager.")
                        && !name.startsWith("org.mylove.tprt.mixin.")
                        && !name.startsWith("java.lang.StackWalker"))
                .filter(name -> !name.startsWith("net.minecraft.world.entity.LivingEntity.setHealth")
                        && !name.startsWith("net.minecraft.world.entity.LivingEntity.die")
                        && !name.startsWith("net.minecraft.world.entity.LivingEntity.m_21153_")
                        && !name.startsWith("net.minecraft.world.entity.LivingEntity.m_6667_"))
                .findFirst()
                .orElse(""));
    }

    private static void ensureBatchCapacity(int required) {
        if (batchHi.length >= required) {
            return;
        }
        int next = Math.max(required, batchHi.length * 2);
        batchHi = new long[next];
        batchLo = new long[next];
        batchHp = new float[next];
        batchMaxHp = new float[next];
        batchIsPlayer = new boolean[next];
        batchDmgApply = new float[next];
        batchHealApply = new float[next];
        batchDmgPool = new float[next];
        batchHealPool = new float[next];
    }
}
