package org.mylove.tprt.Modifiers.re;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.mylove.tprt.Modifiers.re.elegy_of_world_end.ElegyHudSnapshot;
import org.mylove.tprt.common.chtholly.ChthollyCombatHelper;

import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Runtime storage is scoped first by caster, then by target. Never trigger rewards while holding an entry. */
final class ElegyMarks {
    /** 每个玩家当前维持的挽歌余音目标表 (Player UUID -> (Target UUID -> ElegyMark)) */
    private final Map<UUID, Map<UUID, ElegyMark>> byOwner = new ConcurrentHashMap<>();

    void clear() {
        byOwner.clear();
    }

    void forget(Player player) {
        byOwner.remove(player.getUUID());
    }

    void store(Player attacker, LivingEntity target, DamageSource source, float dealt) {
        Map<UUID, ElegyMark> marks = byOwner.computeIfAbsent(attacker.getUUID(), k -> new ConcurrentHashMap<>());
        ElegyMark mark = marks.get(target.getUUID());

        // 若目标尚未带有「挽歌余音」, 可由法术/魔法伤害或手持终末挽歌载体（激光枪/炼金手套/暗黑魔杖等）直接烙印
        if (mark == null) {
            boolean canImprint = elegy_of_world_end.canImprint(source, attacker);
            if (!canImprint) return;
            mark = new ElegyMark(target.getUUID());
            marks.put(target.getUUID(), mark);
            ElegyEffects.spawnMarkImprintParticles(target);
        }

        // 余音存在期间, 玩家对该目标造成的一切伤害 (法术/近战/远程/召唤物) 均将 40% 存入余音
        // 伤害累积交由 onPlayerTick 与余音共振统一判定斩杀与引爆，避免在 LivingDamageEvent 中过早预判引爆导致面对锁血/阶段保护 Boss 时空爆
        mark.store(dealt);
    }

    void tick(Player player, ServerLevel serverLevel) {
        Map<UUID, ElegyMark> marks = byOwner.get(player.getUUID());
        if (marks == null || marks.isEmpty()) return;

        if (!elegy_of_world_end.isWearingOrHoldingElegy(player) || !player.isAlive()) {
            marks.clear();
            return;
        }

        Iterator<Map.Entry<UUID, ElegyMark>> it = marks.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, ElegyMark> entry = it.next();
            ElegyMark mark = entry.getValue();
            Entity entity = serverLevel.getEntity(mark.targetUuid());
            LivingEntity target = ChthollyCombatHelper.resolveLivingTarget(entity);
            if (target == null || !target.isAlive() || target.isDeadOrDying()) {
                it.remove();
                continue;
            }

            mark.advanceTick();

            // 斩杀线实时检测: 目标当前生命值 ≤ 已存余音伤害时立即全额引爆
            if (mark.storedDamage() > 0.0f && target.getHealth() <= mark.storedDamage()) {
                it.remove();
                ElegyEffects.detonateEchoMark(player, target, mark);
                continue;
            }

            // 5 秒到期: 一次性全额引爆
            if (mark.expired()) {
                it.remove();
                ElegyEffects.detonateEchoMark(player, target, mark);
                continue;
            }

            // 每满 1 秒 (20 ticks): 触发一次 30% 已存伤害的余音共振纯粹真伤
            if (mark.pulseDue()) {
                float pulseDamage = mark.consumePulse();
                ChthollyCombatHelper.dealPureDamage(player, target, pulseDamage);
                ElegyEffects.spawnPulseParticles(target);

                // 共振后若目标跌入斩杀线则立即触发终末引爆
                if (target.isAlive() && !target.isDeadOrDying() && target.getHealth() <= mark.storedDamage()) {
                    it.remove();
                    ElegyEffects.detonateEchoMark(player, target, mark);
                }
            }
        }
    }

    void onDeath(LivingEntity dead) {
        if (dead instanceof Player deadPlayer) {
            byOwner.remove(deadPlayer.getUUID());
        }

        if (!(dead.level() instanceof ServerLevel serverLevel)) return;
        MinecraftServer server = serverLevel.getServer();
        UUID deadId = dead.getUUID();

        // 若带余音的目标死亡, 仍为施法者（支持跨维度）返还余音已存伤害对应的生命与法力回温
        for (Map.Entry<UUID, Map<UUID, ElegyMark>> entry : byOwner.entrySet()) {
            ElegyMark removed = entry.getValue().remove(deadId);
            if (removed != null && removed.storedDamage() > 0.0f) {
                ServerPlayer owner = server.getPlayerList().getPlayer(entry.getKey());
                if (owner != null && owner.isAlive()) {
                    ElegyEffects.rewardOwnerOnDetonate(owner, removed.detonationDamage());
                }
            }
        }
    }

    ElegyHudSnapshot snapshot(Player player, boolean equipped) {
        Map<UUID, ElegyMark> marks = byOwner.get(player.getUUID());
        if (!equipped || marks == null || marks.isEmpty()) {
            return new ElegyHudSnapshot(equipped, 0, 0, 0);
        }
        int activeCount = marks.size();
        float maxStored = 0.0f;
        int maxRemainTicks = 0;
        for (ElegyMark mark : marks.values()) {
            if (mark.storedDamage() > maxStored) {
                maxStored = mark.storedDamage();
            }
            if (mark.remainingTicks() > maxRemainTicks) {
                maxRemainTicks = mark.remainingTicks();
            }
        }
        return new ElegyHudSnapshot(
                true,
                activeCount,
                Math.round(maxStored * 10.0f),
                (maxRemainTicks + 19) / 20
        );
    }
}
