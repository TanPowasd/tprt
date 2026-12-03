package org.mylove.tprt.pool;

import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.config.ModConfigEvent;
import org.mylove.tprt.Tprt;

import java.util.List;

/**
 * Forge TOML configuration for Damage Pool, Recovery Pool, and Anti-MS sanitization rules.
 * Supports hot-reloading whitelist/blacklist patterns directly into {@link PoolEngine#backend()}.
 */
@Mod.EventBusSubscriber(modid = Tprt.MODID, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class PoolConfig {

    public static final ForgeConfigSpec SPEC;

    public static final ForgeConfigSpec.BooleanValue GLOBAL_SANITIZE_FOR_PLAYERS;
    public static final ForgeConfigSpec.BooleanValue VERIFY_NBT_CHECKSUM;
    public static final ForgeConfigSpec.DoubleValue GLOBAL_DEFAULT_DEFER_RATIO;
    public static final ForgeConfigSpec.DoubleValue DEFAULT_BLACKLIST_CAP;

    public static final ForgeConfigSpec.ConfigValue<List<? extends String>> WHITELIST_DAMAGE_TYPES;
    public static final ForgeConfigSpec.ConfigValue<List<? extends String>> WHITELIST_NAMESPACES;
    public static final ForgeConfigSpec.ConfigValue<List<? extends String>> WHITELIST_SOURCE_CLASSES;
    public static final ForgeConfigSpec.ConfigValue<List<? extends String>> WHITELIST_CALLER_PACKAGES;

    public static final ForgeConfigSpec.ConfigValue<List<? extends String>> BLACKLIST_WASH_DAMAGE_TYPES;
    public static final ForgeConfigSpec.ConfigValue<List<? extends String>> BLACKLIST_WASH_NAMESPACES;
    public static final ForgeConfigSpec.ConfigValue<List<? extends String>> BLACKLIST_WASH_SOURCE_CLASSES;
    public static final ForgeConfigSpec.ConfigValue<List<? extends String>> BLACKLIST_WASH_ATTACKER_IDS;
    public static final ForgeConfigSpec.ConfigValue<List<? extends String>> BLACKLIST_WASH_CALLER_PACKAGES;

    public static final ForgeConfigSpec.ConfigValue<List<? extends String>> BLACKLIST_IMMUNE_DAMAGE_TYPES;
    public static final ForgeConfigSpec.ConfigValue<List<? extends String>> BLACKLIST_IMMUNE_NAMESPACES;
    public static final ForgeConfigSpec.ConfigValue<List<? extends String>> BLACKLIST_IMMUNE_SOURCE_CLASSES;
    public static final ForgeConfigSpec.ConfigValue<List<? extends String>> BLACKLIST_IMMUNE_ATTACKER_IDS;
    public static final ForgeConfigSpec.ConfigValue<List<? extends String>> BLACKLIST_IMMUNE_CALLER_PACKAGES;

    static {
        ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();

        b.push("general");
        GLOBAL_SANITIZE_FOR_PLAYERS = b
                .comment("Enable damage source sanitization and setHealth/die bypass guards for ALL players even without pool modifiers.")
                .define("globalSanitizeForPlayers", false);
        VERIFY_NBT_CHECKSUM = b
                .comment("Verify checksum when restoring player pool values from NBT (set true for strict anti-tamper servers).")
                .define("verifyNbtChecksum", false);
        GLOBAL_DEFAULT_DEFER_RATIO = b
                .comment("Default damage-to-pool defer ratio [0.0..1.0] for players protected only by globalSanitizeForPlayers.")
                .defineInRange("globalDefaultDeferRatio", 0.35, 0.0, 1.0);
        DEFAULT_BLACKLIST_CAP = b
                .comment("Default per-hit damage cap for blacklisted hits washed into the Damage Pool (0 = use entity maxHealth, minimum 20).")
                .defineInRange("defaultBlacklistCap", 0.0, 0.0, 1_000_000.0);
        b.pop();

        b.push("whitelist");
        WHITELIST_DAMAGE_TYPES = b
                .comment("DamageType IDs (supports trailing *) allowed to bypass pool interception.")
                .defineListAllowEmpty("damageTypes",
                        List.of("tprt:damage_pool", "minecraft:generic_kill", "minecraft:out_of_world"),
                        o -> o instanceof String);
        WHITELIST_NAMESPACES = b
                .comment("Mod namespaces whose DamageTypes / attackers bypass pool interception.")
                .defineListAllowEmpty("namespaces", List.of(), o -> o instanceof String);
        WHITELIST_SOURCE_CLASSES = b
                .comment("DamageSource class name prefixes allowed to bypass pool interception.")
                .defineListAllowEmpty("sourceClasses", List.of(), o -> o instanceof String);
        WHITELIST_CALLER_PACKAGES = b
                .comment("Java caller package/class prefixes allowed to modify HP directly via setHealth.")
                .defineListAllowEmpty("callerPackages",
                        List.of("net.minecraft.world.entity.LivingEntity.actuallyHurt",
                                "net.minecraft.world.entity.LivingEntity.heal",
                                "net.minecraft.world.entity.LivingEntity.readAdditionalSaveData",
                                "net.minecraft.server.level.ServerPlayer.restoreFrom",
                                "org.mylove.tprt.pool.",
                                "org.mylove.tprt.Modifiers.re."),
                        o -> o instanceof String);
        b.pop();

        b.push("blacklist_wash");
        BLACKLIST_WASH_DAMAGE_TYPES = b
                .comment("Hostile DamageType IDs clamped and forcibly washed into the clean Damage Pool.")
                .defineListAllowEmpty("damageTypes", List.of(), o -> o instanceof String);
        BLACKLIST_WASH_NAMESPACES = b
                .comment("Hostile mod namespaces clamped and washed into the clean Damage Pool.")
                .defineListAllowEmpty("namespaces", List.of(), o -> o instanceof String);
        BLACKLIST_WASH_SOURCE_CLASSES = b
                .comment("Hostile DamageSource class prefixes washed into the clean Damage Pool.")
                .defineListAllowEmpty("sourceClasses", List.of(), o -> o instanceof String);
        BLACKLIST_WASH_ATTACKER_IDS = b
                .comment("Hostile attacker entity IDs whose hits are washed into the clean Damage Pool.")
                .defineListAllowEmpty("attackerIds", List.of(), o -> o instanceof String);
        BLACKLIST_WASH_CALLER_PACKAGES = b
                .comment("Java caller package prefixes whose direct setHealth/die calls are reverted and washed into the Damage Pool.")
                .defineListAllowEmpty("callerPackages", List.of(), o -> o instanceof String);
        b.pop();

        b.push("blacklist_immune");
        BLACKLIST_IMMUNE_DAMAGE_TYPES = b
                .comment("Hostile DamageType IDs completely blocked (0 damage).")
                .defineListAllowEmpty("damageTypes", List.of(), o -> o instanceof String);
        BLACKLIST_IMMUNE_NAMESPACES = b
                .comment("Hostile mod namespaces completely blocked (0 damage).")
                .defineListAllowEmpty("namespaces", List.of(), o -> o instanceof String);
        BLACKLIST_IMMUNE_SOURCE_CLASSES = b
                .comment("Hostile DamageSource class prefixes completely blocked (0 damage).")
                .defineListAllowEmpty("sourceClasses", List.of(), o -> o instanceof String);
        BLACKLIST_IMMUNE_ATTACKER_IDS = b
                .comment("Hostile attacker entity IDs completely blocked (0 damage).")
                .defineListAllowEmpty("attackerIds", List.of(), o -> o instanceof String);
        BLACKLIST_IMMUNE_CALLER_PACKAGES = b
                .comment("Java caller package prefixes whose direct setHealth/die calls are completely blocked.")
                .defineListAllowEmpty("callerPackages", List.of(), o -> o instanceof String);
        b.pop();

        SPEC = b.build();
    }

    private PoolConfig() {
    }

    @SubscribeEvent
    public static void onConfigLoad(ModConfigEvent.Loading event) {
        if (event.getConfig().getSpec() == SPEC) {
            syncRulesToBackend();
        }
    }

    @SubscribeEvent
    public static void onConfigReload(ModConfigEvent.Reloading event) {
        if (event.getConfig().getSpec() == SPEC) {
            syncRulesToBackend();
        }
    }

    public static boolean isGlobalSanitizeForPlayers() {
        return SPEC.isLoaded() && GLOBAL_SANITIZE_FOR_PLAYERS.get();
    }

    public static boolean isVerifyNbtChecksum() {
        return SPEC.isLoaded() && VERIFY_NBT_CHECKSUM.get();
    }

    public static float getGlobalDefaultDeferRatio() {
        return SPEC.isLoaded() ? GLOBAL_DEFAULT_DEFER_RATIO.get().floatValue() : 0.35f;
    }

    public static float getDefaultBlacklistCap() {
        return SPEC.isLoaded() ? DEFAULT_BLACKLIST_CAP.get().floatValue() : 0.0f;
    }

    public static void syncRulesToBackend() {
        if (!SPEC.isLoaded()) {
            return;
        }
        PoolBackend backend = PoolEngine.backend();
        backend.setGlobalSanitizeForPlayers(GLOBAL_SANITIZE_FOR_PLAYERS.get());
        backend.resetRules();

        registerList(backend, PoolBackend.TIER_WHITELIST, PoolBackend.KIND_DAMAGE_TYPE_ID, WHITELIST_DAMAGE_TYPES.get());
        registerList(backend, PoolBackend.TIER_WHITELIST, PoolBackend.KIND_MOD_NAMESPACE, WHITELIST_NAMESPACES.get());
        registerList(backend, PoolBackend.TIER_WHITELIST, PoolBackend.KIND_SOURCE_CLASS, WHITELIST_SOURCE_CLASSES.get());
        registerList(backend, PoolBackend.TIER_WHITELIST, PoolBackend.KIND_CALLER_PACKAGE, WHITELIST_CALLER_PACKAGES.get());

        registerList(backend, PoolBackend.TIER_BLACKLIST_WASH, PoolBackend.KIND_DAMAGE_TYPE_ID, BLACKLIST_WASH_DAMAGE_TYPES.get());
        registerList(backend, PoolBackend.TIER_BLACKLIST_WASH, PoolBackend.KIND_MOD_NAMESPACE, BLACKLIST_WASH_NAMESPACES.get());
        registerList(backend, PoolBackend.TIER_BLACKLIST_WASH, PoolBackend.KIND_SOURCE_CLASS, BLACKLIST_WASH_SOURCE_CLASSES.get());
        registerList(backend, PoolBackend.TIER_BLACKLIST_WASH, PoolBackend.KIND_ATTACKER_ID, BLACKLIST_WASH_ATTACKER_IDS.get());
        registerList(backend, PoolBackend.TIER_BLACKLIST_WASH, PoolBackend.KIND_CALLER_PACKAGE, BLACKLIST_WASH_CALLER_PACKAGES.get());

        registerList(backend, PoolBackend.TIER_BLACKLIST_IMMUNE, PoolBackend.KIND_DAMAGE_TYPE_ID, BLACKLIST_IMMUNE_DAMAGE_TYPES.get());
        registerList(backend, PoolBackend.TIER_BLACKLIST_IMMUNE, PoolBackend.KIND_MOD_NAMESPACE, BLACKLIST_IMMUNE_NAMESPACES.get());
        registerList(backend, PoolBackend.TIER_BLACKLIST_IMMUNE, PoolBackend.KIND_SOURCE_CLASS, BLACKLIST_IMMUNE_SOURCE_CLASSES.get());
        registerList(backend, PoolBackend.TIER_BLACKLIST_IMMUNE, PoolBackend.KIND_ATTACKER_ID, BLACKLIST_IMMUNE_ATTACKER_IDS.get());
        registerList(backend, PoolBackend.TIER_BLACKLIST_IMMUNE, PoolBackend.KIND_CALLER_PACKAGE, BLACKLIST_IMMUNE_CALLER_PACKAGES.get());
    }

    private static void registerList(PoolBackend backend, int tier, int kind, List<? extends String> patterns) {
        if (patterns == null) {
            return;
        }
        for (String p : patterns) {
            if (p != null && !p.isBlank()) {
                backend.addRule(tier, kind, p);
            }
        }
    }
}
