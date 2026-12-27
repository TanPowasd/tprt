package org.mylove.tprt.p0;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.mylove.tprt.Modifiers.melee.BlazeforgedTraitData;
import org.mylove.tprt.Tprt;
import org.mylove.tprt.utils.ModListUtil;
import slimeknights.tconstruct.library.modifiers.ModifierHooks;
import slimeknights.tconstruct.library.modifiers.ModifierId;
import slimeknights.tconstruct.library.tools.nbt.ModDataNBT;
import slimeknights.tconstruct.library.tools.nbt.ToolStack;
import slimeknights.tconstruct.tools.TinkerTools;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.mylove.tprt.p0.EquippedTrait.hold;

@GameTestHolder("tprt")
@PrefixGameTestTemplate(false)
public class RangedGameplayTests {
    static EquippedTrait bow(Player p, String... names) {
        var tool = LiveContracts.weapon(TinkerTools.longbow.get());
        for (var name : names) tool.addModifier(new ModifierId("tprt", name), 1);
        p.setItemInHand(InteractionHand.MAIN_HAND, tool.createStack());
        var held = ToolStack.from(p.getMainHandItem());
        return new EquippedTrait(held, held.getModifiers().getEntry(new ModifierId("tprt", names[0])), p);
    }

    private static void fire(EquippedTrait bow, Arrow arrow, boolean primary) {
        bow.entry().getHook(ModifierHooks.PROJECTILE_LAUNCH).onProjectileLaunch(bow.tool(), bow.entry(),
                bow.player(), arrow, arrow, new ModDataNBT(), primary);
    }

    @GameTest(template = "p0", batch = "p6-flames")
    public static void fireStacksAndSnapshot(GameTestHelper h) {
        var p = h.makeMockSurvivalPlayer();
        var sword = hold(p, "kindled_rebirth", 1);
        var target = new Cow(EntityType.COW, h.getLevel());
        h.assertTrue(sword.damage(target, 10) == 10, "empty fire stack");
        var now = p.level().getGameTime();
        BlazeforgedTraitData.addPoint(sword.tool(), now);
        h.assertTrue(sword.damage(target, 10) == 10.5f, "melee burn point");
        var bow = bow(p, "flame_ignition", "ranged_kindled_rebirth");
        for (int i = 0; i < 4; i++) BlazeforgedTraitData.addPoint(bow.tool(), now);
        var shot = new Arrow(h.getLevel(), p);
        shot.setBaseDamage(5);
        fire(bow, shot, true);
        var ranged = bow.tool().getModifiers().getEntry(new ModifierId("tprt", "ranged_kindled_rebirth"));
        fire(new EquippedTrait(bow.tool(), ranged, p), shot, false);
        var stamp = shot.getPersistentData().getCompound("tprt:flame_shot");
        h.assertTrue(p.isOnFire() && stamp.getBoolean("Aura") && stamp.getBoolean("Burning")
                && p.getUUID().equals(stamp.getUUID("Owner")) && stamp.getFloat("Bonus") == .2f
                && Math.abs(shot.getBaseDamage() - 6) < .00001, "fire launch " + stamp);
        p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        var detached = new Arrow(h.getLevel(), p);
        fire(bow, detached, false);
        h.assertTrue(!detached.getPersistentData().contains("tprt:flame_shot"), "detached launch");
        h.succeed();
    }

    @GameTest(template = "p0", batch = "p6-multishot")
    public static void oneGreedSnapshotForThreeArrows(GameTestHelper h) {
        var player = h.makeMockSurvivalPlayer();
        var bow = bow(player, "ranged_greed");
        var ammo = new ItemStack(Items.ARROW, 3);
        UUID shot = null;
        for (int i = 0; i < 3; i++) {
            var arrow = new Arrow(h.getLevel(), player);
            arrow.setBaseDamage(5);
            var entry = bow.entry();
            entry.getHook(ModifierHooks.PROJECTILE_LAUNCH).onProjectileLaunch(bow.tool(), entry, player,
                    ammo, arrow, arrow, new ModDataNBT(), i == 1);
            var payload = arrow.getPersistentData().getCompound("tprt:ranged_greed_shot");
            if (shot == null) shot = payload.getUUID("Shot");
            h.assertTrue(shot.equals(payload.getUUID("Shot")) && player.getUUID().equals(payload.getUUID("Owner"))
                    && payload.getBoolean("OwnerFull") && arrow.getBaseDamage() == 6, "multishot " + i);
            player.setHealth(10);
            fire(bow, arrow, true);
            h.assertTrue(arrow.getBaseDamage() == 6, "duplicate launch");
        }
        var unsupported = new Arrow(h.getLevel(), player);
        fire(bow, unsupported, false);
        h.assertTrue(unsupported.getPersistentData().getBoolean("tprt:ranged_greed_unsupported")
                && !unsupported.getPersistentData().contains("tprt:ranged_greed_shot"), "unrelated secondary");
        h.succeed();
    }

    public static final class Spawns implements AutoCloseable {
        final List<Entity> entities = new ArrayList<>();
        Spawns() { MinecraftForge.EVENT_BUS.register(this); }
        @SubscribeEvent public void spawned(EntityJoinLevelEvent event) { entities.add(event.getEntity()); }
        @Override public void close() {
            MinecraftForge.EVENT_BUS.unregister(this);
            entities.forEach(Entity::discard);
        }
    }

    @GameTest(template = "p0", batch = "p6-shards")
    public static void voidScatterAndLaserCharge(GameTestHelper h) {
        if (!ModListUtil.CALoaded) { h.succeed(); return; }
        try (var owner = new ServerPlayerFixture(h)) {
            var p = owner.player;
            var scatter = bow(p, "void_scatter");
            var shot = new Arrow(h.getLevel(), p);
            var target = new Cow(EntityType.COW, h.getLevel());
            target.setPos(p.position());
            try (var spawns = new Spawns()) {
                scatter.entry().getHook(ModifierHooks.PROJECTILE_HIT).onProjectileHitEntity(scatter.tool().getModifiers(),
                        new ModDataNBT(), scatter.entry(), shot, new EntityHitResult(target), p, target);
                h.assertTrue(!shot.isRemoved() && spawns.entities.isEmpty(), "legacy hit overload");
                boolean cancelled = scatter.entry().getHook(ModifierHooks.PROJECTILE_HIT).onProjectileHitEntity(
                        scatter.tool().getModifiers(), new ModDataNBT(), scatter.entry(), shot,
                        new EntityHitResult(target), p, target, true);
                h.assertTrue(!cancelled && shot.isRemoved() && spawns.entities.size() == 17,
                        "shard count " + spawns.entities.size());
            }
            var mech = bow(p, "mechanical_star_range");
            p.setShiftKeyDown(true);
            var key = Tprt.getResource("mech_charge");
            try (var spawns = new Spawns()) {
                var arrow = new Arrow(h.getLevel(), p);
                mech.tool().getPersistentData().putInt(key, 7);
                fire(mech, arrow, true);
                mech.tool().getPersistentData().putInt(key, 16);
                fire(mech, arrow, false);
                h.assertTrue(!arrow.isRemoved() && spawns.entities.isEmpty(), "low charge or secondary created beam");
                fire(mech, arrow, true);
                var next = new Arrow(h.getLevel(), p);
                fire(mech, next, true);
                h.assertTrue(arrow.isRemoved() && !next.isRemoved() && spawns.entities.size() == 1
                        && mech.tool().getPersistentData().getInt(key) == 8, "laser consumption or cooldown");
            }
        }
        h.succeed();
    }
}
