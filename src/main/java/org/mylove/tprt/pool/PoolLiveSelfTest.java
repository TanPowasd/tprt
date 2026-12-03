package org.mylove.tprt.pool;

import com.mojang.logging.LogUtils;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLEnvironment;
import org.mylove.tprt.Tprt;
import org.mylove.tprt.registries.ModifierIds;
import org.mylove.tprt.registries.item.ItemsRegistry;
import org.slf4j.Logger;
import slimeknights.tconstruct.library.modifiers.ModifierManager;
import slimeknights.tconstruct.library.tools.nbt.ToolStack;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Automated in-world live self-test runner executed only when
 * {@code -Dtprt.runLiveSelfTest=true} is passed to the client/integrated server.
 */
@Mod.EventBusSubscriber(modid = Tprt.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class PoolLiveSelfTest {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final boolean ENABLED = Boolean.getBoolean("tprt.runLiveSelfTest");

    private static UUID activePlayerId = null;
    private static int stage = 0;
    private static int stageTicks = 0;
    private static Zombie zDrain = null;
    private static float zDrainHpBefore = 0.0f;
    private static float zDrainPoolBefore = 0.0f;
    private static final List<Zombie> CLEANUP = new ArrayList<>();

    private PoolLiveSelfTest() {
    }

    @SubscribeEvent
    public static void onPlayerLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!ENABLED || event.getEntity().level().isClientSide) {
            return;
        }
        if (event.getEntity() instanceof ServerPlayer player && activePlayerId == null) {
            activePlayerId = player.getUUID();
            stage = 1;
            stageTicks = 0;
            LOGGER.info("[TPRT LIVE SELF-TEST] Armed for player {}", player.getGameProfile().getName());
        }
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (!ENABLED || event.phase != TickEvent.Phase.END || stage <= 0 || event.getServer() == null) {
            return;
        }
        ServerPlayer player = event.getServer().getPlayerList().getPlayer(activePlayerId);
        if (player == null || !(player.level() instanceof ServerLevel level)) {
            return;
        }

        stageTicks++;
        try {
            if (stage == 1 && stageTicks >= 30) {
                runImmediateChecks(level, player);
                stage = 2;
                stageTicks = 0;
            } else if (stage == 2 && stageTicks >= 25) {
                verifyDrainAndStartHudSyncCheck(player);
                stage = 3;
                stageTicks = 0;
            } else if (stage == 3 && stageTicks >= 10) {
                verifyClientHudSyncAndFinish(player);
                stage = -1;
            }
        } catch (Throwable t) {
            LOGGER.error("[TPRT LIVE SELF-TEST] FAILED at stage {}: {}", stage, t.getMessage(), t);
            cleanupAll(player);
            stage = -1;
            stopClientIfApplicable();
        }
    }

    private static void runImmediateChecks(ServerLevel level, ServerPlayer player) {
        // 1. Native backend, config, and modifier registration
        check(PoolEngine.isNativeActive(),
                "Rust JNI backend must be active: " + NativeLibraryLoader.getStatusReason());
        check(PoolConfig.SPEC.isLoaded(), "PoolConfig must be loaded");
        check(ModifierManager.INSTANCE.contains(ModifierIds.damage_buffer),
                "tprt:damage_buffer must be registered");
        check(ModifierManager.INSTANCE.contains(ModifierIds.vital_reservoir),
                "tprt:vital_reservoir must be registered");
        LOGGER.info("[TPRT LIVE SELF-TEST] Check 1 PASSED: Rust JNI + Config + Modifiers active");

        // 2. Damage Buffer deferral (Lv.2 -> 30% of post-mitigation damage)
        zDrain = spawnProtectedZombie(level, player, 2, 0);
        zDrain.hurt(zDrain.damageSources().fall(), 10.0f);
        zDrainHpBefore = zDrain.getHealth();
        zDrainPoolBefore = EntityPoolManager.getPools(zDrain).damagePool();
        float hpLost = 20.0f - zDrainHpBefore;
        float totalPostMitigation = hpLost + zDrainPoolBefore;
        float observedDeferRatio = totalPostMitigation > 0.0f ? (zDrainPoolBefore / totalPostMitigation) : 0.0f;
        check(totalPostMitigation > 1.0f && Math.abs(observedDeferRatio - 0.30f) < 0.02f,
                "Expected 30% deferral ratio, got hpLost=" + hpLost + ", pool=" + zDrainPoolBefore + ", ratio=" + observedDeferRatio);
        LOGGER.info("[TPRT LIVE SELF-TEST] Check 2a PASSED: Deferral HP={} Pool={} (ratio={})",
                zDrainHpBefore, zDrainPoolBefore, observedDeferRatio);

        // 3. Mixin setHealth(0) and die() bypass guards
        Zombie zBypass = spawnProtectedZombie(level, player, 1, 0);
        zBypass.setHealth(0.0f);
        check(zBypass.isAlive(), "Zombie must survive unlicensed setHealth(0)");
        check(Math.abs(zBypass.getHealth() - 20.0f) < 0.1f,
                "Zombie HP must remain 20.0 after reverted setHealth(0), got " + zBypass.getHealth());
        float washed = EntityPoolManager.getPools(zBypass).damagePool();
        check(Math.abs(washed - 20.0f) < 0.25f,
                "Expected 20.0 washed into damage pool, got " + washed);
        zBypass.die(zBypass.damageSources().generic());
        check(zBypass.isAlive(), "Zombie must survive anomalous die()");
        LOGGER.info("[TPRT LIVE SELF-TEST] Check 3 PASSED: Mixin setHealth(0) & die() blocked, washed={}", washed);

        // 4. NaN sanitization & Blacklist wash
        Zombie zBlacklist = spawnProtectedZombie(level, player, 1, 0);
        PoolEngine.backend().addRule(
                PoolBackend.TIER_BLACKLIST_WASH,
                PoolBackend.KIND_DAMAGE_TYPE_ID,
                "minecraft:cramming"
        );
        try {
            zBlacklist.hurt(zBlacklist.damageSources().generic(), Float.NaN);
            check(Math.abs(zBlacklist.getHealth() - 20.0f) < 0.05f, "NaN damage must be dropped");
            check(EntityPoolManager.getPools(zBlacklist).damagePool() < 0.05f, "NaN must not enter pool");

            zBlacklist.hurt(zBlacklist.damageSources().cramming(), 9999.0f);
            check(Math.abs(zBlacklist.getHealth() - 20.0f) < 0.05f,
                    "Blacklisted hit must not deal direct HP damage");
            float blPool = EntityPoolManager.getPools(zBlacklist).damagePool();
            check(blPool > 15.0f && blPool <= 20.5f,
                    "Expected clamped blacklist damage (~20) in damage pool, got " + blPool);
            LOGGER.info("[TPRT LIVE SELF-TEST] Check 4 PASSED: NaN dropped & Blacklist clamped/washed pool={}", blPool);
        } finally {
            PoolConfig.syncRulesToBackend();
        }

        // 5. Vital Reservoir heal routing & 1:1 neutralization
        Zombie zHeal = spawnProtectedZombie(level, player, 1, 2);
        EntityPoolManager.addDamagePool(zHeal, 12.0f);
        EntityPoolManager.beginInternalToken(zHeal);
        try {
            zHeal.setHealth(15.0f);
        } finally {
            EntityPoolManager.endInternalToken(zHeal);
        }
        zHeal.heal(20.0f);
        PoolBackend.PoolLevels healLevels = EntityPoolManager.getPools(zHeal);
        check(healLevels.damagePool() < 0.05f,
                "Expected damage pool to be neutralized to 0, got " + healLevels.damagePool());
        check(healLevels.healPool() > 0.4f && healLevels.healPool() < 1.2f,
                "Expected ~0.75 remaining in heal pool, got " + healLevels.healPool());
        LOGGER.info("[TPRT LIVE SELF-TEST] Check 5 PASSED: Heal routing & 1:1 neutralization healPool={}", healLevels.healPool());
    }

    private static void verifyDrainAndStartHudSyncCheck(ServerPlayer player) {
        PoolBackend.PoolLevels afterDrain = EntityPoolManager.getPools(zDrain);
        check(afterDrain.damagePool() < zDrainPoolBefore,
                "Expected damage pool to drain over 25 ticks (before=" + zDrainPoolBefore + ", after=" + afterDrain.damagePool() + ")");
        check(zDrain.getHealth() < zDrainHpBefore,
                "Expected zombie HP to decrease from drained pool tick (before=" + zDrainHpBefore + ", after=" + zDrain.getHealth() + ")");
        LOGGER.info("[TPRT LIVE SELF-TEST] Check 2b PASSED: Batch tick drain HP={} Pool={}", zDrain.getHealth(), afterDrain.damagePool());

        // 6. Trigger S2C PoolHudSyncPacket to real player client
        EntityPoolManager.addHealPool(player, 15.5f);
    }

    private static void verifyClientHudSyncAndFinish(ServerPlayer player) {
        if (FMLEnvironment.dist == Dist.CLIENT) {
            float syncedHeal = PoolSyncData.getClient().healPool();
            check(syncedHeal > 10.0f && syncedHeal <= 15.6f,
                    "Expected client PoolSyncData.healPool in (10.0, 15.6], got " + syncedHeal);
            LOGGER.info("[TPRT LIVE SELF-TEST] Check 6 PASSED: S2C PoolHudSyncPacket client healPool={}", syncedHeal);
        }
        cleanupAll(player);
        LOGGER.info("[TPRT LIVE SELF-TEST] ALL 6 IN-WORLD CHECKS PASSED!");
        stopClientIfApplicable();
    }

    private static Zombie spawnProtectedZombie(ServerLevel level, ServerPlayer player, int bufferLvl, int reservoirLvl) {
        Zombie z = EntityType.ZOMBIE.create(level);
        check(z != null, "Failed to create Zombie");
        z.setPos(player.getX() + 2.0, player.getY(), player.getZ() + 2.0);
        z.setNoAi(true);
        z.setHealth(20.0f);
        ItemStack weapon = new ItemStack(ItemsRegistry.anchor_sword.get());
        ToolStack tool = ToolStack.from(weapon);
        tool.ensureHasData();
        if (bufferLvl > 0) {
            tool.addModifier(ModifierIds.damage_buffer, bufferLvl);
        }
        if (reservoirLvl > 0) {
            tool.addModifier(ModifierIds.vital_reservoir, reservoirLvl);
        }
        tool.rebuildStats();
        z.setItemSlot(EquipmentSlot.MAINHAND, weapon);
        level.addFreshEntity(z);
        EntityPoolManager.refreshPolicyNow(z);
        CLEANUP.add(z);
        return z;
    }

    private static void cleanupAll(ServerPlayer player) {
        for (Zombie z : CLEANUP) {
            if (z != null && !z.isRemoved()) {
                EntityPoolManager.onEntityDeath(z);
                z.discard();
            }
        }
        CLEANUP.clear();
        if (player != null) {
            PoolEngine.backend().clearEntity(player.getUUID());
        }
    }

    private static void stopClientIfApplicable() {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> ClientHelper::stop);
    }

    private static final class ClientHelper {
        static void stop() {
            net.minecraft.client.Minecraft.getInstance().execute(
                    () -> net.minecraft.client.Minecraft.getInstance().stop()
            );
        }
    }

    private static void check(boolean cond, String msg) {
        if (!cond) {
            throw new AssertionError(msg);
        }
    }
}
