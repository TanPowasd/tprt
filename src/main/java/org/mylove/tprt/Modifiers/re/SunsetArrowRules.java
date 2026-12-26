package org.mylove.tprt.Modifiers.re;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import static org.mylove.tprt.Modifiers.re.even_as_the_sun_sets.ARROWS_PER_EXTRA_SWORD;
import static org.mylove.tprt.Modifiers.re.even_as_the_sun_sets.BONUS_PIERCE_LEVEL;
import static org.mylove.tprt.Modifiers.re.even_as_the_sun_sets.MAX_REFILL_HOVER;
import static org.mylove.tprt.Modifiers.re.even_as_the_sun_sets.MAX_SWORD_STRIKES;
import static org.mylove.tprt.Modifiers.re.even_as_the_sun_sets.RECALL_DAMAGE_RATIO;

/** Arrow counts, damage and geometry. Only the modifier may consume arrows, mark targets or repair a tool. */
final class SunsetArrowRules {
    private SunsetArrowRules() {}

    static int pierceLevel(int current) {
        return Math.min(127, Math.max(0, current) + BONUS_PIERCE_LEVEL);
    }

    static int swordStrikes(int unleashedCount) {
        return Math.min(MAX_SWORD_STRIKES, 1 + (unleashedCount / ARROWS_PER_EXTRA_SWORD));
    }

    static int refillCount(int combatWaymarkCount) {
        return combatWaymarkCount > 0 ? Math.min(MAX_REFILL_HOVER, (combatWaymarkCount + 1) / 2) : 0;
    }

    static float recallDamage(float storedDamage) {
        return Math.max(2.0f, storedDamage * RECALL_DAMAGE_RATIO);
    }

    static float arrowDamage(double baseDamage, double speed) {
        return Math.max(1.0f, (float) (baseDamage * speed));
    }

    static float toolDamage(float projDmg, float vel, double speed) {
        double speedRatio = Mth.clamp(speed / Math.max(0.5D, vel * 3.0D), 0.25D, 1.25D);
        return Math.max(2.0f, (float) (projDmg * vel * 3.0D * speedRatio));
    }

    static Vec3 waymarkOffset(Vec3 fromPos, Vec3 position, float width, int index, int total) {
        Vec3 dir = position.subtract(fromPos);
        Vec3 horiz = new Vec3(dir.x, 0.0D, dir.z);
        if (horiz.lengthSqr() < 1.0E-4D) {
            horiz = new Vec3(1.0D, 0.0D, 0.0D);
        } else {
            horiz = horiz.normalize();
        }
        float spreadAngle = total > 1 ? ((index - (total - 1) * 0.5f) * 0.28f) : 0.0f;
        Vec3 rotated = horiz.yRot(spreadAngle);
        double behindDist = Math.max(2.2D, width + 1.8D);
        return rotated.scale(behindDist);
    }

    static Vec3 hoverPosition(Vec3 position, int index, int total, long gameTime) {
        double baseAngle = (gameTime * 0.08D) + (2.0D * Math.PI * index / Math.max(1, total));
        double radius = 1.15D;
        double yOffset = 1.15D + 0.18D * Math.sin(gameTime * 0.12D + index);
        return position.add(
                Math.cos(baseAngle) * radius,
                yOffset,
                Math.sin(baseAngle) * radius);
    }

    static double distanceToSegment(Vec3 p, Vec3 a, Vec3 b) {
        Vec3 ab = b.subtract(a);
        double lenSq = ab.lengthSqr();
        if (lenSq < 1.0E-6D) return p.distanceTo(a);
        double t = Mth.clamp(p.subtract(a).dot(ab) / lenSq, 0.0D, 1.0D);
        Vec3 proj = a.add(ab.scale(t));
        return p.distanceTo(proj);
    }
}
