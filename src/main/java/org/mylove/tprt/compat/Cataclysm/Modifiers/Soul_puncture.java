package org.mylove.tprt.compat.Cataclysm.Modifiers;

import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import org.mylove.tprt.hooks.Arrowmodifier;
import org.mylove.tprt.perf.ops.TprtNativeOps;
import slimeknights.tconstruct.library.modifiers.ModifierEntry;
import slimeknights.tconstruct.library.tools.nbt.IToolStackView;
import slimeknights.tconstruct.library.tools.nbt.ModDataNBT;
import slimeknights.tconstruct.library.tools.nbt.ModifierNBT;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * 灵魂穿刺 (Soul_puncture)
 * <p>
 * 原有效果: 命中时箭矢基础伤害 ×1.75, 并按词条等级增加穿透。<br>
 * 新增效果:
 * <ol>
 *     <li><b>50% 概率无视无敌帧</b>: 命中瞬间 (伤害结算之前) 清掉目标的无敌帧, 这一箭按满额结算;</li>
 *     <li><b>弹道修正式追踪</b>: 飞行途中把箭的朝向逐步修正到准心附近的生物身上;</li>
 *     <li><b>同一支箭对同一个单位只结算一次</b>: 重复命中会被整个取消 (箭穿过去), 也不会再被追踪拉回来。</li>
 * </ol>
 *
 * <b>转向模型</b> (离目标越远转角越大、箭速越快转角越大):
 * <pre>
 *   每 tick 转角 = min(还需要转的角度, 基准角 × 距离系数 × 速度系数)
 *   距离系数 = clamp(箭到目标的距离 / 8, 0.4, 2.5)
 *   速度系数 = clamp(箭速(格/tick) / 2, 0.5, 1.75)
 *   基准角   = 8°
 * </pre>
 * 即: 目标越远、箭飞得越快, 单 tick 允许转的角度就越大 (硬上限 26°); 但转向永远只朝目标方向转、
 * 不会转过头, 而且速度大小保持不变 (伤害与普通箭一致)。箭模型的朝向由原版 {@code AbstractArrow#tick}
 * 按速度重算并做 20% 插值, 所以即使某一 tick 转角较大, 视觉上仍是平滑弧线而不是折线急转。
 */
public class Soul_puncture extends Arrowmodifier {

    /* ===================== 原有数值 ===================== */

    /** 命中伤害倍率 */
    private static final double DAMAGE_MULTIPLIER = 1.0D;

    /* ===================== 无敌帧 ===================== */

    /** 无视无敌帧的概率 */
    private static final float IFRAME_IGNORE_CHANCE = 1.0F;

    /* ===================== 追踪判定 ===================== */

    /** 准心周围的判定半角 (度): 只有落在这个锥形里的生物才会被追踪 */
    private static final double AIM_CONE = 22.0D;
    /** 玩家到目标的最大距离 (格) */
    private static final double TRACK_RANGE = 32.0D;
    /** 目标与箭飞行方向的最大夹角 (度): 保证目标在箭的前方 */
    private static final double MAX_FLIGHT_ANGLE = 75.0D;

    /* ===================== 转向模型 ===================== */

    /** 基准转角 (度/tick): 距离与速度都在基准值时的单 tick 转角 */
    private static final double TURN_BASE_DEGREES = 8.0D;
    /** 距离系数基准: 距离达到这个值时系数为 1, 更远则系数更大 */
    private static final double TURN_DISTANCE_REFERENCE = 8.0D;
    /** 距离系数下限 / 上限 */
    private static final double TURN_DISTANCE_MIN_FACTOR = 0.4D;
    private static final double TURN_DISTANCE_MAX_FACTOR = 2.5D;
    /** 速度系数基准: 箭速达到这个值 (格/tick) 时系数为 1, 更快则系数更大 */
    private static final double TURN_SPEED_REFERENCE = 2.0D;
    /** 速度系数下限 / 上限 */
    private static final double TURN_SPEED_MIN_FACTOR = 0.5D;
    private static final double TURN_SPEED_MAX_FACTOR = 1.75D;
    /** 单 tick 转角硬上限 (度) */
    private static final double TURN_MAX_DEGREES = 26.0D;

    /* ===================== 其它 ===================== */

    /** 对目标移动的预判比例 (0 = 不预判 / 1 = 完全预判) */
    private static final double LEAD_FACTOR = 0.5D;
    /** 与目标近于这个距离就不再修正, 避免绕着目标转圈 */
    private static final double MIN_CORRECT_DISTANCE = 1.2D;
    /** 箭速低于这个值就认为已经停下 (插在地上/掉落), 不再修正 */
    private static final double MIN_SPEED = 0.05D;

    @Override
    public boolean havenolevel() {
        return true;
    }

    /* ============================================================
     *  命中: 同一支箭对同一单位只结算一次 + 原有加成 + 50% 无视无敌帧
     * ============================================================ */

    @Override
    public boolean onProjectileHitEntity(ModifierNBT modifiers, ModDataNBT persistentData, ModifierEntry modifier, Projectile projectile, EntityHitResult hit, LivingEntity attacker, LivingEntity target) {
        if (target != null && recordHit(projectile, target)) {
            return true;
        }
        // 等价于 Arrow 接口的默认实现: 命中交给 arrowhurt 处理
        if (target != null && attacker != null && projectile instanceof AbstractArrow arrow) {
            this.arrowhurt(modifiers, persistentData, modifier.getLevel(), projectile, hit, arrow, attacker, target);
        }
        return false;
    }

    @Override
    public void arrowhurt(ModifierNBT modifiers, ModDataNBT persistentData, int level, Projectile projectile, EntityHitResult hit, AbstractArrow arrow, LivingEntity attacker, LivingEntity target) {
        if (target != null) {
            arrow.setBaseDamage(arrow.getBaseDamage() * DAMAGE_MULTIPLIER);
            arrow.setPierceLevel((byte) (arrow.getPierceLevel() + level));
            // 这一步跑在 hurt() 之前 (匠魂的 PROJECTILE_HIT 挂在 ProjectileImpactEvent 上),
            // 所以清掉无敌帧之后, 这一箭会走完整伤害分支而不是被无敌帧吃掉。
            if (target.getRandom().nextFloat() < IFRAME_IGNORE_CHANCE) {
                target.invulnerableTime = 0;
            }
        }
    }

    /* ============================================================
     *  发射: 登记这支出膛的箭
     * ============================================================ */

    @Override
    public void onTinkerArrowShoot(IToolStackView tool, int level, LivingEntity shooter, Projectile projectile, AbstractArrow arrow, ModDataNBT namespacedNBT, boolean primary) {
        org.mylove.tprt.common.SoulArrowVisuals.mark(arrow);
        trackArrow(shooter, arrow);
    }

    public static void trackArrow(LivingEntity shooter, AbstractArrow arrow) {
        SoulArrowTracking.trackArrow(shooter, arrow);
    }

    public static boolean recordHit(Projectile projectile, LivingEntity target) {
        return SoulArrowTracking.recordHit(projectile, target);
    }

    public static void transferTracking(AbstractArrow original, AbstractArrow replacement) {
        SoulArrowTracking.transferTracking(original, replacement);
    }

    /* ============================================================
     *  飞行: 每个游戏刻做一次弹道修正
     * ============================================================ */

    public void onInventoryTick(IToolStackView tool, ModifierEntry modifier, Level world, LivingEntity holder, int itemSlot, boolean isSelected, boolean isCorrectSlot, ItemStack stack) {
        tickTracked(world, holder);
    }

    public static void tickTracked(Level world, LivingEntity holder) {
        SoulArrowTracking.tick(world, holder, Soul_puncture::correct);
    }

    /** 弹道修正: 只改方向, 不改速度大小; 距离越远、速度越快, 单 tick 允许的转角越大 */
    private static void correct(AbstractArrow arrow, Player player, Set<UUID> alreadyHit) {
        Vec3 velocity = arrow.getDeltaMovement();
        double speed = velocity.length();
        if (speed < MIN_SPEED) {
            // 已经停下 (插在地上/掉落)
            return;
        }
        Vec3 arrowPos = arrow.position();
        Vec3 currentDir = velocity.scale(1.0D / speed);
        LivingEntity target = findAimTarget(player, arrowPos, currentDir, alreadyHit);
        if (target == null) {
            return;
        }

        // 瞄准点 = 生物身体中心 + 一部分预判量
        Vec3 aim = target.position().add(0.0D, target.getBbHeight() * 0.5D, 0.0D);
        double distance = arrowPos.distanceTo(aim);
        if (distance < MIN_CORRECT_DISTANCE) {
            // 已经很近了, 再修正反而会绕着目标转
            return;
        }
        Vec3 lead = target.getDeltaMovement().scale(distance / speed * LEAD_FACTOR);
        Vec3 desired = aim.add(lead).subtract(arrowPos);
        if (desired.lengthSqr() < 1.0E-6D) {
            return;
        }
        desired = desired.normalize();

        // 距离越远 → 系数越大; 箭速越快 → 系数越大
        double distanceFactor = Mth.clamp(distance / TURN_DISTANCE_REFERENCE, TURN_DISTANCE_MIN_FACTOR, TURN_DISTANCE_MAX_FACTOR);
        double speedFactor = Mth.clamp(speed / TURN_SPEED_REFERENCE, TURN_SPEED_MIN_FACTOR, TURN_SPEED_MAX_FACTOR);
        double maxTurn = Math.min(TURN_MAX_DEGREES, TURN_BASE_DEGREES * distanceFactor * speedFactor);

        // 朝目标方向转, 最多 maxTurn 度, 且不会转过头
        Vec3 newDir = turnTowards(currentDir, desired, maxTurn);
        arrow.setDeltaMovement(newDir.scale(speed));
        // 同步速度给客户端: 否则客户端还按原来的直线速度算箭的朝向, 看起来会“横着飞”
        arrow.hurtMarked = true;
    }

    /** 把单位向量 from 朝 to 最多转 maxDegrees 度 (绕 from×to 轴旋转, 保持单位长度) */
    private static Vec3 turnTowards(Vec3 from, Vec3 to, double maxDegrees) {
        double remaining = angleBetween(from, to);
        if (remaining < 1.0E-3D) {
            return to;
        }
        double turn = Math.min(remaining, maxDegrees);
        if (turn <= 0.0D) {
            return from;
        }
        Vec3 axis = from.cross(to);
        if (axis.lengthSqr() < 1.0E-8D) {
            // 正好反向: 任取一条垂直轴, 避免除零
            axis = from.cross(new Vec3(0.0D, 1.0D, 0.0D));
            if (axis.lengthSqr() < 1.0E-8D) {
                axis = from.cross(new Vec3(1.0D, 0.0D, 0.0D));
            }
        }
        axis = axis.normalize();
        double radians = Math.toRadians(turn);
        double cos = Math.cos(radians);
        double sin = Math.sin(radians);
        // 罗德里格斯旋转: v' = v·cosθ + (k×v)·sinθ + k·(k·v)·(1-cosθ)
        return from.scale(cos)
                .add(axis.cross(from).scale(sin))
                .add(axis.scale(axis.dot(from) * (1.0D - cos)))
                .normalize();
    }

    /** 在准心附近挑一个最值得追的生物 (已经命中过的排除掉, 免得把箭又拉回去) */
    private static LivingEntity findAimTarget(Player player, Vec3 arrowPos, Vec3 flightDir, Set<UUID> hitEntities) {
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getLookAngle();
        AABB area = player.getBoundingBox().inflate(TRACK_RANGE);
        List<LivingEntity> candidates = player.level().getEntitiesOfClass(LivingEntity.class, area,
                e -> e != player && e.isAlive() && !e.isSpectator() && !e.isAlliedTo(player) && !hitEntities.contains(e.getUUID()));
        int n = candidates.size();
        if (n == 0) {
            return null;
        }

        TprtNativeOps.SpatialScratch scratch = TprtNativeOps.scratch(n);
        for (int i = 0; i < n; i++) {
            LivingEntity candidate = candidates.get(i);
            scratch.setPoint(i, candidate.getX(), candidate.getY() + candidate.getBbHeight() * 0.5D, candidate.getZ());
        }
        int bestIdx = TprtNativeOps.aimConeBest(
                n,
                scratch,
                eye.x, eye.y, eye.z,
                look.x, look.y, look.z,
                Math.cos(Math.toRadians(AIM_CONE)),
                arrowPos.x, arrowPos.y, arrowPos.z,
                flightDir.x, flightDir.y, flightDir.z,
                Math.cos(Math.toRadians(MAX_FLIGHT_ANGLE)),
                TRACK_RANGE
        );
        return bestIdx >= 0 ? candidates.get(bestIdx) : null;
    }

    /** 两个单位向量的夹角 (度) */
    private static double angleBetween(Vec3 a, Vec3 b) {
        return Math.toDegrees(Math.acos(Mth.clamp(a.dot(b), -1.0D, 1.0D)));
    }
}
