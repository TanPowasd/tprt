package org.mylove.tprt.Modifiers.re;

import io.redspace.ironsspellbooks.api.magic.MagicData;
import io.redspace.ironsspellbooks.api.registry.AttributeRegistry;
import io.redspace.ironsspellbooks.network.SyncManaPacket;
import io.redspace.ironsspellbooks.setup.PacketDistributor;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.player.Player;
import org.mylove.tprt.common.chtholly.ChthollyCombatHelper;
import org.mylove.tprt.utils.ModListUtil;

import static org.mylove.tprt.Modifiers.re.elegy_of_world_end.MAX_MANA_RESTORE_RATIO;

/** Damage, rewards and visuals. The caller removes a detonating mark before invoking these effects. */
final class ElegyEffects {
    private ElegyEffects() {}

    /**
     * 终末引爆: 一次性结算 100% 已存余音伤害的跨模组纯粹真伤, 并按引爆量回复玩家生命值与法力值
     */
    static void detonateEchoMark(Player player, LivingEntity target, ElegyMark mark) {
        if (mark.storedDamage() <= 0.0f) return;

        float detonateDamage = mark.detonationDamage();
        if (target.isAlive() && !target.isDeadOrDying()) {
            ChthollyCombatHelper.dealPureDamage(player, target, detonateDamage);
            spawnDetonateEffects(target);
        }

        rewardOwnerOnDetonate(player, detonateDamage);
    }

    static void rewardOwnerOnDetonate(Player player, float detonateDamage) {
        float healAmount = ElegyMark.healReward(detonateDamage);
        if (healAmount > 0.0f && player.isAlive()) {
            player.heal(healAmount);
        }

        if (ModListUtil.ISSLoaded && player.isAlive()) {
            float manaAmount = ElegyMark.manaReward(detonateDamage);
            IssManaBridge.restoreMana(player, manaAmount, MAX_MANA_RESTORE_RATIO);
        }
    }

    static void spawnMarkImprintParticles(LivingEntity target) {
        if (!(target.level() instanceof ServerLevel serverLevel)) return;
        double cx = target.getX();
        double cy = target.getY() + target.getBbHeight() * 0.6;
        double cz = target.getZ();
        serverLevel.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, cx, cy, cz, 12, 0.35, 0.35, 0.35, 0.03);
        serverLevel.sendParticles(ParticleTypes.END_ROD, cx, cy, cz, 8, 0.3, 0.3, 0.3, 0.02);
        serverLevel.playSound(null, cx, cy, cz, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 0.9f, 1.25f);
    }

    static void spawnPulseParticles(LivingEntity target) {
        if (!(target.level() instanceof ServerLevel serverLevel)) return;
        double cx = target.getX();
        double cy = target.getY() + target.getBbHeight() * 0.5;
        double cz = target.getZ();
        serverLevel.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, cx, cy, cz, 8, 0.3, 0.3, 0.3, 0.02);
        serverLevel.sendParticles(ParticleTypes.NOTE, cx, cy + 0.6, cz, 3, 0.25, 0.15, 0.25, 0.5);
    }

    private static void spawnDetonateEffects(LivingEntity target) {
        if (!(target.level() instanceof ServerLevel serverLevel)) return;
        double cx = target.getX();
        double cy = target.getY() + target.getBbHeight() * 0.5;
        double cz = target.getZ();
        serverLevel.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, cx, cy, cz, 24, 0.45, 0.45, 0.45, 0.08);
        serverLevel.sendParticles(ParticleTypes.FLAME, cx, cy, cz, 18, 0.45, 0.45, 0.45, 0.06);
        serverLevel.sendParticles(ParticleTypes.END_ROD, cx, cy, cz, 16, 0.4, 0.4, 0.4, 0.06);
        serverLevel.playSound(null, cx, cy, cz, SoundEvents.BELL_RESONATE, SoundSource.PLAYERS, 1.0f, 1.35f);
    }

    /** Iron's Spellbooks 法力恢复软桥接 (仅在 ISSLoaded 时调用, 避免硬依赖类加载崩溃) */
    private static final class IssManaBridge {
        static void restoreMana(Player player, float rawManaRestore, float maxRatioCap) {
            try {
                MagicData magicData = MagicData.getPlayerMagicData(player);
                if (magicData == null) return;
                float maxMana = 100.0f;
                AttributeInstance maxManaAttr = player.getAttribute(AttributeRegistry.MAX_MANA.get());
                if (maxManaAttr != null && maxManaAttr.getValue() > 0) {
                    maxMana = (float) maxManaAttr.getValue();
                }
                float nextMana = ElegyMark.restoredMana(magicData.getMana(), rawManaRestore, maxMana, maxRatioCap);
                magicData.setMana(nextMana);
                // 修复: 同步服务端法力值到客户端，避免客户端法力条不同步与无法施法假象
                if (player instanceof ServerPlayer serverPlayer) {
                    PacketDistributor.sendToPlayer(serverPlayer, new SyncManaPacket(magicData));
                }
            } catch (Throwable ignored) {
            }
        }
    }
}
