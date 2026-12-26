package org.mylove.tprt.Modifiers.re;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.RandomAccess;
import java.util.function.BiPredicate;
import java.util.function.ToDoubleBiFunction;

/** Choose from the filtered world query without changing its encounter order. */
final class TargetSelection {
    private TargetSelection() {}

    @Nullable
    static LivingEntity forSlash(Player player, List<LivingEntity> candidates) {
        return nearest(player, candidates, Player::distanceToSqr,
                (owner, entity) -> entity instanceof Mob mob && mob.getTarget() == owner);
    }

    @Nullable
    static LivingEntity forGuard(Player player, List<LivingEntity> candidates) {
        return nearest(player, candidates, Player::distanceToSqr, null);
    }

    // Passing the origin explicitly keeps both callbacks non-capturing across hotbar ticks.
    @Nullable
    static <P, T> T nearest(P origin, List<T> candidates, ToDoubleBiFunction<P, T> distanceSquared,
                            @Nullable BiPredicate<P, T> preferred) {
        int size = candidates.size();
        if (size < 2) return size == 0 ? null : candidates.get(0);
        return scan(origin, candidates, distanceSquared, preferred);
    }

    private static <P, T> T scan(P origin, List<T> candidates, ToDoubleBiFunction<P, T> distanceSquared,
                                 @Nullable BiPredicate<P, T> preferred) {
        // Game queries return array-backed lists. Also keep sequential lists linear.
        var cursor = candidates instanceof RandomAccess ? null : candidates.iterator();
        T best = cursor == null ? candidates.get(0) : cursor.next();
        boolean bestPreferred = preferred != null && preferred.test(origin, best);
        double bestDistance = distanceSquared.applyAsDouble(origin, best);
        for (int i = 1, size = candidates.size(); i < size; i++) {
            T candidate = cursor == null ? candidates.get(i) : cursor.next();
            boolean priority = preferred != null && preferred.test(origin, candidate);
            if (bestPreferred && !priority) continue;
            double distance = distanceSquared.applyAsDouble(origin, candidate);
            // A strictly better key replaces the winner. Ties keep the first candidate, as in stable sort.
            if (priority != bestPreferred || Double.compare(distance, bestDistance) < 0) {
                best = candidate;
                bestDistance = distance;
                bestPreferred = priority;
            }
        }
        return best;
    }
}
