package org.mylove.tprt.compat.Cataclysm.Modifiers;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Shared shot history for Soul Puncture and Cursed Spirit Arrow. Flight correction expires
 * before hit history. Entity replacement transfers the same record, including both deadlines.
 */
final class SoulArrowTracking {
    private SoulArrowTracking() {}

    @FunctionalInterface
    interface Guidance {
        void correct(AbstractArrow arrow, Player player, Set<UUID> alreadyHit);
    }

    /** 单支箭最长追踪 (转向) 时间 (tick) */
    private static final int MAX_TRACK_TICKS = 100;
    /** 追踪状态最长保留时间 (tick): 远大于滞空时间, 只作兜底清理;
     *  这段时间内“同一支箭对同一单位只结算一次”的判定始终有效 */
    private static final int STATE_LIFETIME = 600;

    /** 正在追踪的箭: 箭 UUID → 追踪状态 */
    private static final Map<UUID, Tracking> TRACKED = new HashMap<>();

    /** Shared homing registration; registering a shot twice must not reset its state. */
    static void trackArrow(LivingEntity shooter, AbstractArrow arrow) {
        if (!(shooter.level() instanceof ServerLevel serverLevel) || !(shooter instanceof Player player)) {
            return;
        }
        long now = serverLevel.getGameTime();
        // 顺手清掉过期/已经消失的记录
        TRACKED.entrySet().removeIf(entry -> entry.getValue().isDone(now));
        TRACKED.putIfAbsent(arrow.getUUID(), new Tracking(player.getUUID(), arrow, now + MAX_TRACK_TICKS, now + STATE_LIFETIME));
    }

    static boolean recordHit(Projectile projectile, LivingEntity target) {
        Tracking tracking = TRACKED.get(projectile.getUUID());
        return tracking != null && !tracking.hitEntities.add(target.getUUID());
    }

    /** Keep the same shot, deadlines and hit history when the entity is replaced. */
    static void transferTracking(AbstractArrow original, AbstractArrow replacement) {
        Tracking tracking = TRACKED.remove(original.getUUID());
        if (tracking != null) {
            tracking.arrow = replacement;
            TRACKED.put(replacement.getUUID(), tracking);
        }
    }

    static void tick(Level world, LivingEntity holder, Guidance guidance) {
        if (TRACKED.isEmpty() || !(world instanceof ServerLevel serverLevel) || !(holder instanceof Player player)) {
            return;
        }
        long now = serverLevel.getGameTime();
        Iterator<Map.Entry<UUID, Tracking>> iterator = TRACKED.entrySet().iterator();
        while (iterator.hasNext()) {
            Tracking tracking = iterator.next().getValue();
            // 只处理自己射出去的箭 (工具可能被别的玩家/生物持有)
            if (!tracking.ownerId.equals(player.getUUID())) {
                continue;
            }
            AbstractArrow arrow = tracking.arrow;
            if (tracking.isDone(now)) {
                iterator.remove();
                continue;
            }
            // 同一个游戏刻只修正一次 (背包里可能有多件带此词条的工具在 tick)
            if (tracking.lastArrowTick == arrow.tickCount) {
                continue;
            }
            // 箭已经插在地上/掉落时位置几乎不再变化, 直接结束追踪
            Vec3 pos = arrow.position();
            if (tracking.lastPos != null && tracking.lastPos.distanceToSqr(pos) < 0.0004D) {
                iterator.remove();
                continue;
            }
            tracking.lastArrowTick = arrow.tickCount;
            tracking.lastPos = pos;
            // 追踪只在前 MAX_TRACK_TICKS 内生效; 之后状态继续留着做“同一单位只打一次”的判定
            if (now <= tracking.homingUntil
                    && !(arrow instanceof org.mylove.tprt.compat.Cataclysm.entity.TprtCursedSandstormArrow)) {
                // Sandstorms own their delayed, fixed-target steering. Keep hit history only.
                guidance.correct(arrow, player, tracking.hitEntities);
            }
        }
    }

    /** 一支在追踪中的箭 */
    private static final class Tracking {
        private final UUID ownerId;
        private AbstractArrow arrow;
        /** 转向生效截止时间 (游戏刻) */
        private final long homingUntil;
        /** 状态清理截止时间 (游戏刻) */
        private final long expireAt;
        /** 这支箭已经命中过的单位, 用于保证同一单位只结算一次 */
        private final Set<UUID> hitEntities = new HashSet<>();
        private int lastArrowTick = -1;
        private Vec3 lastPos;

        private Tracking(UUID ownerId, AbstractArrow arrow, long homingUntil, long expireAt) {
            this.ownerId = ownerId;
            this.arrow = arrow;
            this.homingUntil = homingUntil;
            this.expireAt = expireAt;
        }

        private boolean isDone(long now) {
            return now > expireAt || arrow.isRemoved() || !arrow.isAlive();
        }
    }
}
