package org.mylove.tprt.p0;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.mylove.tprt.Modifiers.re.before_i_vanish;
import org.mylove.tprt.Modifiers.re.even_as_the_sun_sets;
import org.mylove.tprt.common.chtholly.ChthollyDataKeys;
import org.mylove.tprt.registries.item.ItemsRegistry;
import slimeknights.tconstruct.library.modifiers.ModifierEntry;
import slimeknights.tconstruct.library.modifiers.ModifierHooks;
import slimeknights.tconstruct.library.modifiers.ModifierId;
import slimeknights.tconstruct.library.tools.nbt.ModDataNBT;
import slimeknights.tconstruct.library.tools.nbt.ToolStack;

import java.lang.reflect.Method;

/** Black-box inputs shared by the original sort and the single-pass implementation. */
@GameTestHolder("tprt")
@PrefixGameTestTemplate(false)
public class TargetingTests {
    private static Player player(GameTestHelper h) {
        var player = h.makeMockPlayer();
        BlockPos origin = h.absolutePos(new BlockPos(2, 1, 2));
        player.moveTo(origin.getX() + .5, origin.getY(), origin.getZ() + .5);
        return player;
    }

    private static Zombie hostile(GameTestHelper h, int x, int z) {
        var mob = h.spawn(EntityType.ZOMBIE, x, 1, z);
        mob.setNoAi(true);
        mob.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(0);
        return mob;
    }

    private static ToolStack weapon(String name) {
        var tool = LiveContracts.weapon(ItemsRegistry.anchor_sword.get());
        tool.addModifier(new ModifierId("tprt", name), 1);
        return tool;
    }

    private static void slash(ServerLevel level, Player player, int tick) {
        player.tickCount = tick;
        var stack = player.getInventory().getItem(1);
        var tool = ToolStack.from(stack);
        var mod = tool.getModifiers().getEntry(new ModifierId("tprt", "before_i_vanish"));
        mod.getHook(ModifierHooks.INVENTORY_TICK).onInventoryTick(tool, mod, level, player, 1, false, false, stack);
    }

    @GameTest(template = "p0", batch = "p2-slash")
    public static void slashCadenceAndTie(GameTestHelper h) {
        for (int trial = 0; trial < 4; trial++) checkSlash(h, trial);
        h.succeed();
    }

    private static void checkSlash(GameTestHelper h, int trial) {
        Player player = player(h);
        var first = hostile(h, 1, 4);
        var second = hostile(h, 3, 4);
        var near = hostile(h, 2, 3);
        // Keep the real AABB query, target order, distances and damage. Separate it from other GameTest mobs.
        double y = h.getLevel().getMaxBuildHeight() - 32.0;
        player.setPos(player.getX(), y, player.getZ());
        for (var mob : new Zombie[]{first, second, near}) mob.setPos(mob.getX(), y, mob.getZ());
        var box = player.getBoundingBox().inflate(5, 3, 5);
        var candidates = h.getLevel().getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class,
                box, e -> e.isAlive() && !e.isRemoved());
        h.assertTrue(candidates.size() == 3 && candidates.contains(first) && candidates.contains(second)
                && candidates.contains(near), "unexpected slash candidates " + candidates);
        first.setTarget(player);
        second.setTarget(player);
        var stack = weapon("before_i_vanish").createStack();
        player.getInventory().setItem(1, stack);
        var start = first.getHealth();
        slash(h.getLevel(), player, 10);
        slash(h.getLevel(), player, 19);
        h.assertTrue(first.getHealth() == start && second.getHealth() == start && near.getHealth() == start,
                "ordinary slash fired early");
        slash(h.getLevel(), player, 20);
        float damage = start - first.getHealth();
        h.assertTrue(damage == 9.84f && second.getHealth() == start && near.getHealth() == start, "slash damage, priority or stable tie");
        h.assertTrue(first.getDeltaMovement().horizontalDistanceSqr() > 0, "lost slash knockback");
        h.assertTrue(player.getInventory().getItem(1) == stack && player.getMainHandItem().isEmpty(), "slot not restored");
        first.discard();
        second.discard();
        var data = ToolStack.from(stack).getPersistentData();
        long until = h.getLevel().getGameTime() + 300;
        ChthollyDataKeys.putLong(data, ChthollyDataKeys.BV_VANISH_UNTIL, until);
        slash(h.getLevel(), player, 29);
        h.assertTrue(near.getHealth() == start, "early grace hit");
        var remaining = h.getLevel().getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class,
                box, e -> e.isAlive() && !e.isRemoved());
        h.assertTrue(remaining.size() == 1 && remaining.get(0) == near, "unexpected grace candidates " + remaining);
        slash(h.getLevel(), player, 30);
        if (start - near.getHealth() != damage) {
            var observed = h.getLevel().getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class,
                    player.getBoundingBox().inflate(5, 3, 5)).stream()
                    .map(e -> e.getType().toString() + "@" + e.position() + "=" + e.getHealth()
                            + "/" + e.getArmorValue() + "/" + (e == near)).toList();
            System.out.println("[P6 diagnostic] trial=" + trial + " damage=" + damage + " grace=" + (start - near.getHealth())
                    + " time=" + h.getLevel().getGameTime() + " until=" + until + " actual="
                    + ChthollyDataKeys.getLong(data, ChthollyDataKeys.BV_VANISH_UNTIL)
                    + " at=" + player.position() + " live=" + observed + " broken=" + ToolStack.from(stack).isBroken());
        }
        h.assertTrue(start - near.getHealth() == damage, "grace damage or 10 tick interval");
        h.assertTrue(ChthollyDataKeys.getLong(data, ChthollyDataKeys.BV_VANISH_UNTIL) == until, "changed timer");
        h.assertTrue(before_i_vanish.PARRY_INTERVAL_TICKS == 4 && before_i_vanish.AUTO_SLASH_KNOCKBACK == .65f,
                "parry or slash values");
        System.out.println("[P2 slash] damage=" + damage + " grace=" + (start - near.getHealth()));
        near.discard();
    }

    @GameTest(template = "p0")
    public static void boxAndThreatBoundaries(GameTestHelper h) throws ReflectiveOperationException {
        Player player = player(h);
        Method nearest = even_as_the_sun_sets.class.getDeclaredMethod("findNearestHostile", Player.class, double.class);
        Method any = even_as_the_sun_sets.class.getDeclaredMethod("hasNearbyHostile", Player.class, double.class);
        nearest.setAccessible(true);
        any.setAccessible(true);
        h.spawn(EntityType.COW, 2, 1, 3);
        h.assertFalse((boolean)any.invoke(null, player, 6d), "neutral entity counted");
        var mob = hostile(h, 4, 4);
        // AABB corners can be farther than the nominal radius. Do not add a spherical cut.
        mob.setPos(player.getX()+4, player.getY(), player.getZ()+4);
        h.assertTrue(nearest.invoke(null, player, 4d) == mob, "lost corner candidate");
        mob.setPos(player.getX()+5, player.getY(), player.getZ());
        h.assertTrue(nearest.invoke(null, player, 4d) == null && (boolean)any.invoke(null, player, 6d),
                "guard and leap use different ranges");
        player.setOnGround(false);
        player.setYRot(0);
        player.setXRot(0);
        player.setDeltaMovement(Vec3.ZERO);
        launch(h, player);
        var leap = player.getDeltaMovement();
        h.assertTrue(leap.y == .44 && Math.abs(leap.z + .78) < 1e-6, "leap velocity " + leap);
        mob.setPos(player.getX()+7, player.getY(), player.getZ());
        h.assertFalse((boolean)any.invoke(null, player, 6d), "out-of-bounds threat");
        player.setDeltaMovement(Vec3.ZERO);
        launch(h, player);
        h.assertTrue(player.getDeltaMovement().equals(Vec3.ZERO), "leap without a nearby hostile");
        mob.discard();
        h.succeed();
    }

    static Arrow launch(GameTestHelper h, Player player) {
        var weapon = weapon("even_as_the_sun_sets");
        ModifierEntry mod = weapon.getModifiers().getEntry(new ModifierId("tprt", "even_as_the_sun_sets"));
        var arrow = new Arrow(h.getLevel(), player);
        arrow.setBaseDamage(2);
        arrow.setDeltaMovement(0, 0, 2);
        mod.getHook(ModifierHooks.PROJECTILE_LAUNCH).onProjectileLaunch(weapon, mod, player, arrow, arrow, new ModDataNBT(), true);
        return arrow;
    }

    @GameTest(template = "p0")
    public static void hoverArrowGuard(GameTestHelper h) {
        var player = player(h);
        player.setShiftKeyDown(true);
        var arrow = launch(h, player);
        player.setShiftKeyDown(false);
        h.assertTrue(arrow.getDeltaMovement().equals(Vec3.ZERO), "hover capture failed");
        checkGuard(h, player);
    }

    private static void checkGuard(GameTestHelper h, Player player) {
        long now = h.getLevel().getGameTime();
        if (now % 10 != 9) {
            h.runAfterDelay(1, () -> checkGuard(h, player));
            return;
        }
        var near = hostile(h, 2, 3);
        var pursuing = hostile(h, 4, 4);
        pursuing.setTarget(player);
        float hp = near.getHealth();
        even_as_the_sun_sets.tickArcherStateIfPresent(h.getLevel(), player);
        h.assertTrue(even_as_the_sun_sets.getHudSnapshot(player, now).hoverCount() == 1
                && near.getHealth() == hp, "early guard shot");
        h.runAfterDelay(1, () -> {
            long next = h.getLevel().getGameTime();
            h.assertTrue(next == now + 1, "missed next tick");
            even_as_the_sun_sets.tickArcherStateIfPresent(h.getLevel(), player);
            var hud = even_as_the_sun_sets.getHudSnapshot(player, next);
            h.assertTrue(hud.hoverCount() == 0 && hud.waymarkCount() == 1, "one arrow must yield one waymark");
            h.assertTrue(hp - near.getHealth() == 4f && pursuing.getHealth() == pursuing.getMaxHealth(),
                    "guard damage or nearest selection");
            h.assertTrue(near.getDeltaMovement().z > 0 && even_as_the_sun_sets.GUARD_KNOCKBACK == .85f,
                    "guard knockback direction");
            even_as_the_sun_sets.tickArcherStateIfPresent(h.getLevel(), player);
            h.assertTrue(even_as_the_sun_sets.getHudSnapshot(player, next).equals(hud), "duplicate guard in same tick");
            System.out.println("[P2 guard] damage=" + (hp - near.getHealth()) + " waymarks=" + hud.waymarkCount());
            h.succeed();
        });
    }
}
