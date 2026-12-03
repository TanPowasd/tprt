package org.mylove.tprt.perf.cache;

import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.living.LivingEquipmentChangeEvent;
import net.minecraftforge.event.entity.living.MobEffectEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.jetbrains.annotations.Nullable;
import org.mylove.tprt.Tprt;
import org.mylove.tprt.hooks.curio.TprtCurioHooks;
import org.mylove.tprt.registries.ModBuffRegistry;
import slimeknights.tconstruct.library.modifiers.ModifierEntry;
import slimeknights.tconstruct.library.modifiers.ModifierId;
import slimeknights.tconstruct.library.tools.item.IModifiable;
import slimeknights.tconstruct.library.tools.nbt.ToolStack;
import top.theillusivec4.curios.api.CuriosApi;
import top.theillusivec4.curios.api.SlotContext;
import top.theillusivec4.curios.api.event.CurioChangeEvent;
import top.theillusivec4.curios.api.type.inventory.ICurioStacksHandler;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

/**
 * Event-driven & dirty-flag entity state cache for TPRT hot paths.
 * <p>
 * Eliminates repeated per-tick capability lookups ({@code CuriosApi.getCuriosInventory}),
 * {@code ToolStack.from} NBT parsing, and full-world mob effect scans by tracking dirty state via
 * {@link CurioChangeEvent}, {@link LivingEquipmentChangeEvent}, {@link MobEffectEvent}, and
 * {@link EntityLeaveLevelEvent}. Server and client caches are strictly separated to avoid crosstalk
 * in singleplayer integrated servers.
 */
@Mod.EventBusSubscriber(modid = Tprt.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class TprtEntityStateCache {

    private static final EquipmentSlot[] ARMOR_SLOTS = {
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET
    };

    public static final int CURIO_MASK_ANY = -1;
    public static final int CURIO_MASK_TICK = 1 << 0;
    public static final int CURIO_MASK_PROJ_LAUNCH = 1 << 1;
    public static final int CURIO_MASK_PROJ_DAMAGE = 1 << 2;
    public static final int CURIO_MASK_DMG_TARGET_PRE = 1 << 3;
    public static final int CURIO_MASK_TAKE_DMG_PRE = 1 << 4;
    public static final int CURIO_MASK_DMG_TARGET_POST = 1 << 5;
    public static final int CURIO_MASK_TAKE_DMG_POST = 1 << 6;
    public static final int CURIO_MASK_TAKE_HEAL = 1 << 7;
    public static final int CURIO_MASK_LOOTING = 1 << 8;

    public static final class CurioSlotRecord {
        public final String identifier;
        public final int index;
        public final ItemStack stack;
        public final boolean hasCurioTick;
        public final boolean isCosmetic;
        public final int hookMask;
        public final SlotContext slotContext;
        @Nullable
        final Tag lastModifiersTag;

        CurioSlotRecord(
                LivingEntity owner,
                String identifier,
                int index,
                ItemStack stack,
                int hookMask,
                boolean isCosmetic,
                @Nullable Tag lastModifiersTag
        ) {
            this.identifier = identifier;
            this.index = index;
            this.stack = stack;
            this.hookMask = hookMask;
            this.hasCurioTick = (hookMask & CURIO_MASK_TICK) != 0;
            this.isCosmetic = isCosmetic;
            this.slotContext = new SlotContext(identifier, owner, index, isCosmetic, true);
            this.lastModifiersTag = lastModifiersTag;
        }
    }

    private static final class CurioEntityEntry {
        WeakReference<LivingEntity> ownerRef;
        volatile boolean dirty = true;
        volatile boolean hasAnyModifiableCurio = false;
        volatile boolean hasTickCurio = false;
        volatile int combinedHookMask = 0;
        volatile List<CurioSlotRecord> slots = List.of();
        long lastRebuildTick = Long.MIN_VALUE;

        CurioEntityEntry(LivingEntity entity) {
            this.ownerRef = new WeakReference<>(entity);
        }
    }

    private static final class ArmorModifierEntry {
        WeakReference<LivingEntity> ownerRef;
        volatile boolean dirty = true;
        final ItemStack[] lastStacks = {ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY};
        @Nullable
        final Tag[] lastModifierTags = new Tag[4];
        Map<ModifierId, Integer> totalLevels = Map.of();

        ArmorModifierEntry(LivingEntity entity) {
            this.ownerRef = new WeakReference<>(entity);
        }
    }

    private static final Map<UUID, CurioEntityEntry> SERVER_CURIO_CACHE = new ConcurrentHashMap<>();
    private static final Map<UUID, CurioEntityEntry> CLIENT_CURIO_CACHE = new ConcurrentHashMap<>();
    private static final Map<UUID, ArmorModifierEntry> SERVER_ARMOR_CACHE = new ConcurrentHashMap<>();
    private static final Set<UUID> ACTIVE_GIRIG_PRO_ENTITIES = ConcurrentHashMap.newKeySet();

    // Telemetry counters
    private static final LongAdder CURIO_TICK_SKIPS = new LongAdder();
    private static final LongAdder CURIO_TICK_DISPATCHES = new LongAdder();
    private static final LongAdder CURIO_CACHE_REBUILDS = new LongAdder();
    private static final LongAdder ARMOR_CACHE_HITS = new LongAdder();
    private static final LongAdder ARMOR_CACHE_REBUILDS = new LongAdder();
    private static final LongAdder BUFF_TICK_SKIPS = new LongAdder();

    private TprtEntityStateCache() {
    }

    // ==================== Event Listeners ====================

    @SubscribeEvent
    public static void onCurioChange(CurioChangeEvent event) {
        LivingEntity entity = event.getEntity();
        if (entity == null) return;
        Map<UUID, CurioEntityEntry> cache = curioCacheFor(entity);
        CurioEntityEntry entry = cache.get(entity.getUUID());
        if (entry != null) {
            entry.dirty = true;
        }
    }

    @SubscribeEvent
    public static void onEquipmentChange(LivingEquipmentChangeEvent event) {
        LivingEntity entity = event.getEntity();
        if (entity == null || entity.level().isClientSide) return;
        if (event.getSlot().getType() == EquipmentSlot.Type.ARMOR) {
            ArmorModifierEntry armor = SERVER_ARMOR_CACHE.get(entity.getUUID());
            if (armor != null) {
                armor.dirty = true;
            }
        }
    }

    @SubscribeEvent
    public static void onMobEffectAdded(MobEffectEvent.Added event) {
        LivingEntity entity = event.getEntity();
        if (entity == null || entity.level().isClientSide) return;
        if (event.getEffectInstance().getEffect() == ModBuffRegistry.MYL_GIRIG_PRO.get()) {
            ACTIVE_GIRIG_PRO_ENTITIES.add(entity.getUUID());
        }
    }

    @SubscribeEvent
    public static void onMobEffectRemoved(MobEffectEvent.Remove event) {
        LivingEntity entity = event.getEntity();
        if (entity == null || entity.level().isClientSide) return;
        if (event.getEffect() == ModBuffRegistry.MYL_GIRIG_PRO.get()) {
            ACTIVE_GIRIG_PRO_ENTITIES.remove(entity.getUUID());
        }
    }

    @SubscribeEvent
    public static void onMobEffectExpired(MobEffectEvent.Expired event) {
        LivingEntity entity = event.getEntity();
        if (entity == null || entity.level().isClientSide) return;
        if (event.getEffectInstance() != null
                && event.getEffectInstance().getEffect() == ModBuffRegistry.MYL_GIRIG_PRO.get()) {
            ACTIVE_GIRIG_PRO_ENTITIES.remove(entity.getUUID());
        }
    }

    @SubscribeEvent
    public static void onEntityLeaveLevel(EntityLeaveLevelEvent event) {
        if (!(event.getEntity() instanceof LivingEntity entity)) return;
        UUID id = entity.getUUID();
        if (event.getLevel().isClientSide) {
            CurioEntityEntry clientEntry = CLIENT_CURIO_CACHE.get(id);
            if (clientEntry != null && clientEntry.ownerRef.get() == entity) {
                CLIENT_CURIO_CACHE.remove(id, clientEntry);
            }
        } else {
            CurioEntityEntry serverCurio = SERVER_CURIO_CACHE.get(id);
            if (serverCurio != null && serverCurio.ownerRef.get() == entity) {
                SERVER_CURIO_CACHE.remove(id, serverCurio);
            }
            ArmorModifierEntry serverArmor = SERVER_ARMOR_CACHE.get(id);
            if (serverArmor != null && serverArmor.ownerRef.get() == entity) {
                SERVER_ARMOR_CACHE.remove(id, serverArmor);
            }
            ACTIVE_GIRIG_PRO_ENTITIES.remove(id);
        }
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        clearAll();
    }

    public static void clearAll() {
        SERVER_CURIO_CACHE.clear();
        CLIENT_CURIO_CACHE.clear();
        SERVER_ARMOR_CACHE.clear();
        ACTIVE_GIRIG_PRO_ENTITIES.clear();
    }

    // ==================== Curio Cache Queries ====================

    private static Map<UUID, CurioEntityEntry> curioCacheFor(LivingEntity entity) {
        return entity.level().isClientSide ? CLIENT_CURIO_CACHE : SERVER_CURIO_CACHE;
    }

    /**
     * Returns cached modifiable curio records for {@code entity}, rebuilding only on first sight,
     * {@link CurioChangeEvent}, or periodic safety check when active. Non-player entities with no
     * modifiable curios are short-circuited in O(1) without calling {@code CuriosApi.getCuriosInventory}.
     */
    public static List<CurioSlotRecord> getCurioSlots(LivingEntity entity, boolean tickOnly) {
        return getCurioSlotsForMask(entity, tickOnly ? CURIO_MASK_TICK : CURIO_MASK_ANY);
    }

    /**
     * Hook-bitmask filtered query: returns cached curio records only if at least one slot carries
     * a hook matching {@code requiredHookMask}, short-circuiting unrelated combat/heal/tick events in O(1).
     */
    public static List<CurioSlotRecord> getCurioSlotsForMask(LivingEntity entity, int requiredHookMask) {
        if (entity == null || !entity.isAlive() || requiredHookMask == 0) {
            return List.of();
        }
        Map<UUID, CurioEntityEntry> cache = curioCacheFor(entity);
        CurioEntityEntry entry = cache.get(entity.getUUID());
        long now = entity.level().getGameTime();

        if (entry == null || entry.ownerRef.get() != entity) {
            entry = new CurioEntityEntry(entity);
            cache.put(entity.getUUID(), entry);
        }

        boolean isTick = requiredHookMask == CURIO_MASK_TICK;
        if (entry.dirty) {
            rebuildCurioEntry(entity, entry, now);
        } else if (!entry.hasAnyModifiableCurio) {
            if (isTick) {
                CURIO_TICK_SKIPS.increment();
            }
            return List.of();
        } else if (Math.abs(now - entry.lastRebuildTick) >= 20L) {
            if (needsCurioRefresh(entry)) {
                rebuildCurioEntry(entity, entry, now);
            } else {
                entry.lastRebuildTick = now;
            }
        }

        if ((entry.combinedHookMask & requiredHookMask) == 0) {
            if (isTick) {
                CURIO_TICK_SKIPS.increment();
            }
            return List.of();
        }
        if (isTick) {
            CURIO_TICK_DISPATCHES.increment();
        }
        return entry.slots;
    }

    private static boolean needsCurioRefresh(CurioEntityEntry entry) {
        for (CurioSlotRecord rec : entry.slots) {
            if (rec.stack.isEmpty()) {
                return true;
            }
            Tag currentModTag = rec.stack.hasTag() ? rec.stack.getTag().get("tic_modifiers") : null;
            if (currentModTag != rec.lastModifiersTag) {
                return true;
            }
        }
        return false;
    }

    private static void rebuildCurioEntry(LivingEntity entity, CurioEntityEntry entry, long gameTime) {
        CURIO_CACHE_REBUILDS.increment();
        entry.dirty = false;
        entry.lastRebuildTick = gameTime;

        List<CurioSlotRecord> collected = null;
        int combinedMask = 0;

        var opt = CuriosApi.getCuriosInventory(entity).resolve();
        if (opt.isPresent()) {
            var handler = opt.get();
            for (Map.Entry<String, ICurioStacksHandler> slotEntry : handler.getCurios().entrySet()) {
                String id = slotEntry.getKey();
                boolean cosmetic = id.toLowerCase(Locale.ROOT).contains("cosmetic");
                ICurioStacksHandler stacks = slotEntry.getValue();
                int slotCount = stacks.getSlots();
                for (int i = 0; i < slotCount; i++) {
                    ItemStack stack = stacks.getStacks().getStackInSlot(i);
                    if (stack.isEmpty() || !(stack.getItem() instanceof IModifiable) || !ToolStack.isInitialized(stack)) {
                        continue;
                    }
                    ToolStack tool = ToolStack.from(stack);
                    if (tool.isBroken()) {
                        continue;
                    }
                    int slotMask = 0;
                    for (ModifierEntry mod : tool.getModifierList()) {
                        var hooks = mod.getModifier().getHooks();
                        if (hooks.hasHook(TprtCurioHooks.CURIO_TICK)) slotMask |= CURIO_MASK_TICK;
                        if (hooks.hasHook(TprtCurioHooks.CURIO_PROJECTILE_LAUNCH)) slotMask |= CURIO_MASK_PROJ_LAUNCH;
                        if (hooks.hasHook(TprtCurioHooks.CURIO_PROJECTILE_DAMAGE)) slotMask |= CURIO_MASK_PROJ_DAMAGE;
                        if (hooks.hasHook(TprtCurioHooks.CURIO_DAMAGE_TARGET_PRE)) slotMask |= CURIO_MASK_DMG_TARGET_PRE;
                        if (hooks.hasHook(TprtCurioHooks.CURIO_TAKE_DAMAGE_PRE)) slotMask |= CURIO_MASK_TAKE_DMG_PRE;
                        if (hooks.hasHook(TprtCurioHooks.CURIO_DAMAGE_TARGET_POST)) slotMask |= CURIO_MASK_DMG_TARGET_POST;
                        if (hooks.hasHook(TprtCurioHooks.CURIO_TAKE_DAMAGE_POST)) slotMask |= CURIO_MASK_TAKE_DMG_POST;
                        if (hooks.hasHook(TprtCurioHooks.CURIO_TAKE_HEAL)) slotMask |= CURIO_MASK_TAKE_HEAL;
                        if (hooks.hasHook(TprtCurioHooks.CURIO_LOOTING)) slotMask |= CURIO_MASK_LOOTING;
                    }
                    combinedMask |= slotMask;
                    if (collected == null) {
                        collected = new ArrayList<>(4);
                    }
                    Tag modTag = stack.hasTag() ? stack.getTag().get("tic_modifiers") : null;
                    collected.add(new CurioSlotRecord(entity, id, i, stack, slotMask, cosmetic, modTag));
                }
            }
        }

        if (collected == null || collected.isEmpty()) {
            entry.slots = List.of();
            entry.hasAnyModifiableCurio = false;
            entry.hasTickCurio = false;
            entry.combinedHookMask = 0;
        } else {
            entry.slots = List.copyOf(collected);
            entry.hasAnyModifiableCurio = true;
            entry.combinedHookMask = combinedMask;
            entry.hasTickCurio = (combinedMask & CURIO_MASK_TICK) != 0;
        }
    }

    public static void recordCurioTickSkip() {
        CURIO_TICK_SKIPS.increment();
    }

    // ==================== Armor Modifier Level Cache ====================

    /**
     * Fast cached lookup for summed armor modifier levels across the 4 armor slots.
     * Avoids calling {@code ToolStack.from} every tick when armor items & modifier tags are unchanged.
     */
    public static int getArmorModifierLevel(LivingEntity entity, ModifierId modifierId) {
        if (entity == null || modifierId == null || entity.level().isClientSide) {
            return 0;
        }
        // Zero-allocation fast path when entity wears no Tinkers armor at all
        boolean anyModifiable = false;
        for (EquipmentSlot slot : ARMOR_SLOTS) {
            ItemStack st = entity.getItemBySlot(slot);
            if (!st.isEmpty() && st.getItem() instanceof IModifiable) {
                anyModifiable = true;
                break;
            }
        }
        if (!anyModifiable) {
            ARMOR_CACHE_HITS.increment();
            return 0;
        }

        ArmorModifierEntry cached = SERVER_ARMOR_CACHE.get(entity.getUUID());
        if (cached == null || cached.ownerRef.get() != entity) {
            cached = new ArmorModifierEntry(entity);
            SERVER_ARMOR_CACHE.put(entity.getUUID(), cached);
        }

        boolean stale = cached.dirty;
        if (!stale) {
            for (int i = 0; i < ARMOR_SLOTS.length; i++) {
                ItemStack current = entity.getItemBySlot(ARMOR_SLOTS[i]);
                if (current != cached.lastStacks[i]) {
                    stale = true;
                    break;
                }
                Tag modTag = current.hasTag() ? current.getTag().get("tic_modifiers") : null;
                if (modTag != cached.lastModifierTags[i]) {
                    stale = true;
                    break;
                }
            }
        }

        if (stale) {
            rebuildArmorSnapshot(entity, cached);
        } else {
            ARMOR_CACHE_HITS.increment();
        }
        return cached.totalLevels.getOrDefault(modifierId, 0);
    }

    private static void rebuildArmorSnapshot(LivingEntity entity, ArmorModifierEntry entry) {
        ARMOR_CACHE_REBUILDS.increment();
        Map<ModifierId, Integer> levels = null;
        for (int i = 0; i < ARMOR_SLOTS.length; i++) {
            ItemStack stack = entity.getItemBySlot(ARMOR_SLOTS[i]);
            entry.lastStacks[i] = stack;
            entry.lastModifierTags[i] = stack.hasTag() ? stack.getTag().get("tic_modifiers") : null;
            if (stack.isEmpty() || !(stack.getItem() instanceof IModifiable) || !ToolStack.isInitialized(stack)) {
                continue;
            }
            ToolStack tool = ToolStack.from(stack);
            if (tool.isBroken()) {
                continue;
            }
            for (ModifierEntry mod : tool.getModifierList()) {
                if (mod.getLevel() > 0) {
                    if (levels == null) {
                        levels = new HashMap<>(8);
                    }
                    levels.merge(mod.getId(), mod.getLevel(), Integer::sum);
                }
            }
        }
        entry.totalLevels = levels == null ? Map.of() : levels;
        entry.dirty = false;
    }

    // ==================== Potion Active Tracking ====================

    public static boolean mayHaveGirigPro(LivingEntity entity) {
        if (ACTIVE_GIRIG_PRO_ENTITIES.isEmpty()) {
            BUFF_TICK_SKIPS.increment();
            return false;
        }
        if (!ACTIVE_GIRIG_PRO_ENTITIES.contains(entity.getUUID())) {
            BUFF_TICK_SKIPS.increment();
            return false;
        }
        return true;
    }

    public static void clearGirigProTracking(LivingEntity entity) {
        if (entity != null) {
            ACTIVE_GIRIG_PRO_ENTITIES.remove(entity.getUUID());
        }
    }

    // ==================== Telemetry Snapshot ====================

    public record TelemetrySnapshot(
            long curioTickSkips,
            long curioTickDispatches,
            long curioCacheRebuilds,
            long armorCacheHits,
            long armorCacheRebuilds,
            long buffTickSkips,
            int trackedServerCurios,
            int trackedServerArmor,
            int trackedGirigEntities
    ) {}

    public static TelemetrySnapshot snapshotTelemetry() {
        return new TelemetrySnapshot(
                CURIO_TICK_SKIPS.sum(),
                CURIO_TICK_DISPATCHES.sum(),
                CURIO_CACHE_REBUILDS.sum(),
                ARMOR_CACHE_HITS.sum(),
                ARMOR_CACHE_REBUILDS.sum(),
                BUFF_TICK_SKIPS.sum(),
                SERVER_CURIO_CACHE.size(),
                SERVER_ARMOR_CACHE.size(),
                ACTIVE_GIRIG_PRO_ENTITIES.size()
        );
    }

    public static void resetTelemetry() {
        CURIO_TICK_SKIPS.reset();
        CURIO_TICK_DISPATCHES.reset();
        CURIO_CACHE_REBUILDS.reset();
        ARMOR_CACHE_HITS.reset();
        ARMOR_CACHE_REBUILDS.reset();
        BUFF_TICK_SKIPS.reset();
    }
}
