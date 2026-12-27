package org.mylove.tprt.p0;

import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.entity.projectile.SpectralArrow;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.mylove.tprt.Tprt;
import org.mylove.tprt.common.SoulArrowVisuals;
import org.mylove.tprt.compat.Cataclysm.Modifiers.Soul_puncture;
import org.mylove.tprt.compat.Cataclysm.entity.TprtCursedSandstormArrow;
import org.mylove.tprt.compat.Cataclysm.entity.TprtPhantomArrow;
import org.mylove.tprt.network.SoulArrowVisualPacket;
import org.mylove.tprt.utils.ModListUtil;
import slimeknights.tconstruct.library.modifiers.ModifierEntry;
import slimeknights.tconstruct.library.modifiers.ModifierHooks;
import slimeknights.tconstruct.library.modifiers.ModifierId;
import slimeknights.tconstruct.library.tools.capability.EntityModifierCapability;
import slimeknights.tconstruct.library.tools.capability.PersistentDataCapability;
import slimeknights.tconstruct.library.tools.nbt.ModDataNBT;
import slimeknights.tconstruct.library.tools.nbt.ModifierNBT;
import slimeknights.tconstruct.library.tools.nbt.ToolStack;

import java.util.ArrayList;
import java.util.List;

@GameTestHolder("tprt")
@PrefixGameTestTemplate(false)
public class ArrowChainTests {
    private static final String SOUL = "soul_puncture", PHANTOM = "cursed_spirit_arrow", STORM = "cursed_sandstorm";

    private static Player archer(GameTestHelper h) {
        var p = h.makeMockPlayer();
        var pos = h.absolutePos(new BlockPos(2, 1, 2));
        p.moveTo(pos.getX() + .5, pos.getY() + 70, pos.getZ() + .5, 0, 0);
        return p;
    }

    private static ModifierEntry entry(String name, int level) {
        return new ModifierEntry(new ModifierId("tprt", name), level);
    }

    private static boolean hit(ModifierEntry entry, ModifierNBT mods, AbstractArrow arrow, Player p, LivingEntity target) {
        return entry.getHook(ModifierHooks.PROJECTILE_HIT).onProjectileHitEntity(mods, new ModDataNBT(),
                entry, arrow, new EntityHitResult(target), p, target);
    }

    private static void steering(GameTestHelper h) {
        var p = archer(h);
        PriorityWorldTests.positionObserver(h, p, 28);
        var from = p.getEyePosition();
        var shot = new Arrow(h.getLevel(), p);
        var enemy = h.spawn(EntityType.HUSK, h.relativeVec(from.add(2, 0, 8)));
        enemy.setNoAi(true);
        enemy.setPos(from.x + 2, from.y - enemy.getBbHeight() * .5, from.z + 8);
        enemy.setDeltaMovement(Vec3.ZERO);
        try {
            shot.setPos(from);
            shot.setDeltaMovement(0, 0, 2);
            shot.hurtMarked = false;
            Soul_puncture.trackArrow(p, shot);
            Soul_puncture.tickTracked(h.getLevel(), archer(h));
            h.assertTrue(!shot.hurtMarked && shot.getDeltaMovement().x == 0, "steering by another player");
            Soul_puncture.tickTracked(h.getLevel(), p);
            Vec3 turned = shot.getDeltaMovement();
            double degrees = Math.toDegrees(Math.atan2(turned.x, turned.z));
            h.assertTrue(shot.hurtMarked && Math.abs(turned.length() - 2) < 1e-10
                    && Math.abs(degrees - Math.sqrt(68)) < 1e-7, "turn angle or speed " + turned);
            Soul_puncture.tickTracked(h.getLevel(), p);
            h.assertTrue(turned.equals(shot.getDeltaMovement()), "two turns on the same arrow tick");
            Soul_puncture.recordHit(shot, enemy);
            shot.tickCount++;
            shot.setPos(from.add(0, 0, 1));
            shot.hurtMarked = false;
            Soul_puncture.tickTracked(h.getLevel(), p);
            h.assertTrue(!shot.hurtMarked && turned.equals(shot.getDeltaMovement()), "steered back to old victim");
        } finally {
            enemy.discard();
            shot.discard();
            Soul_puncture.tickTracked(h.getLevel(), p);
        }
    }

    @GameTest(template = "p0", batch = "p8-impact")
    public static void combinedHitsAndIndependentFlight(GameTestHelper h) {
        if (!ModListUtil.CALoaded) { h.succeed(); return; }
        var level = h.getLevel();
        var p = archer(h);
        steering(h);
        var stranger = archer(h);
        var arrow = new Arrow(level, p);
        var next = new Arrow(level, p);
        var target = h.spawn(EntityType.HUSK, 1, 1, 1);
        var other = h.spawn(EntityType.HUSK, 1, 1, 1);
        var soul = entry(SOUL, 2);
        var ghost = entry(PHANTOM, 1);
        var both = new ModifierNBT(List.of(ghost, soul));
        var solo = new ModifierNBT(List.of(ghost));
        try {
            arrow.setBaseDamage(6.125);
            arrow.setPierceLevel((byte) 3);
            target.invulnerableTime = 11;
            Soul_puncture.trackArrow(p, arrow);
            h.assertTrue(!hit(ghost, both, arrow, p, target) && !hit(soul, both, arrow, p, target), "first hit vetoed");
            h.assertTrue(target.invulnerableTime == 0 && arrow.getBaseDamage() == 6.125 && arrow.getPierceLevel() == 5,
                    "retain actual 1.0 multiplier, iframe reset and additive piercing");
            target.invulnerableTime = 17;
            Soul_puncture.trackArrow(p, arrow);
            h.assertTrue(hit(soul, both, arrow, p, target) && !hit(ghost, both, arrow, p, target)
                    && target.invulnerableTime == 17 && arrow.getPierceLevel() == 5, "same-shot replay");
            Soul_puncture.transferTracking(arrow, next);
            h.assertTrue(!Soul_puncture.recordHit(arrow, target) && !Soul_puncture.recordHit(arrow, target),
                    "old entity still tracked");
            h.assertTrue(hit(ghost, solo, next, p, target) && !hit(ghost, solo, next, p, other)
                    && hit(ghost, solo, next, p, other), "lost history or target identity");
            next.setPos(p.getEyePosition());
            next.setDeltaMovement(0, 0, 2);
            next.tickCount = 1;
            Soul_puncture.tickTracked(level, p);
            Soul_puncture.tickTracked(level, p);
            next.tickCount++;
            Soul_puncture.tickTracked(level, stranger);
            h.assertTrue(Soul_puncture.recordHit(next, target), "wrong owner or duplicate tick removed tracking");
            Soul_puncture.tickTracked(level, p);
            h.assertTrue(!Soul_puncture.recordHit(next, target), "stationary shot retained");
        } finally {
            arrow.discard();
            next.discard();
            target.discard();
            other.discard();
            Soul_puncture.tickTracked(level, p);
        }
        h.succeed();
    }

    public static final class Spawns {
        final List<TprtPhantomArrow> attempted = new ArrayList<>();
        int deny;
        @SubscribeEvent(priority = EventPriority.HIGHEST)
        public void observe(EntityJoinLevelEvent event) {
            if (event.getEntity() instanceof TprtPhantomArrow a) {
                attempted.add(a);
                if (deny == attempted.size()) event.setCanceled(true);
            }
        }
    }

    private static void launch(GameTestHelper h, boolean storm, boolean reversed, int deny) {
        var p = archer(h);
        var original = new SpectralArrow(h.getLevel(), p);
        var target = h.spawn(EntityType.HUSK, 1, 1, 1);
        var listener = new Spawns();
        listener.deny = deny;
        var velocity = new Vec3(0, 0, 13);
        var id = original.getUUID();
        var key = Tprt.getResource("p8_payload");
        var ghost = entry(PHANTOM, 1);
        var sand = entry(STORM, 1);
        var entries = !storm ? List.of(ghost) : reversed ? List.of(sand, ghost) : List.of(ghost, sand);
        var mods = new ModifierNBT(entries);
        var tool = ToolStack.from(HudFixture.item(PHANTOM));
        original.setBaseDamage(6.125);
        original.setKnockback(4);
        original.setCritArrow(true);
        original.setNoGravity(true);
        original.pickup = AbstractArrow.Pickup.ALLOWED;
        original.setDeltaMovement(velocity);
        original.getPersistentData().putBoolean("tprt:soul_arrow_visual", true);
        original.getCapability(EntityModifierCapability.CAPABILITY).orElseThrow(IllegalStateException::new).setModifiers(mods);
        var payload = PersistentDataCapability.getOrWarn(original);
        payload.putInt(key, 987);
        MinecraftForge.EVENT_BUS.register(listener);
        try {
            for (var e : entries) {
                e.getHook(ModifierHooks.PROJECTILE_LAUNCH).onProjectileLaunch(tool, e, p, original, original, payload, true);
            }
            h.assertTrue(!Soul_puncture.recordHit(original, target), "unexpected initial hit");
            boolean inserted = h.getLevel().addFreshEntity(original);
            h.assertTrue(listener.attempted.size() == (storm && deny != 1 ? 3 : 1), "replacement count");
            if (deny == 1) {
                h.assertTrue(inserted && original.isAlive() && h.getLevel().getEntity(id) == original
                        && Soul_puncture.recordHit(original, target), "lost original when spawn denied");
                return;
            }
            h.assertTrue(!inserted && original.isRemoved(), "original still active");
            for (int i = 0; i < listener.attempted.size(); i++) {
                var a = listener.attempted.get(i);
                if (i + 1 == deny) {
                    h.assertTrue(h.getLevel().getEntity(a.getUUID()) == null, "denied side inserted");
                    continue;
                }
                boolean center = i == 0;
                h.assertTrue((a instanceof TprtCursedSandstormArrow) == storm && a.getUUID().equals(id) == center
                        && h.getLevel().getEntity(a.getUUID()) == a && a.getOwner() == p, "identity or owner");
                h.assertTrue(a.getBaseDamage() == 6.125 && a.getPierceLevel() == 1 && a.getKnockback() == 4
                        && a.isNoGravity() && a.isCritArrow(), "launch payload applied twice or lost");
                h.assertTrue(a.pickup == (center ? AbstractArrow.Pickup.ALLOWED : AbstractArrow.Pickup.DISALLOWED),
                        "recoverable ammunition duplicated");
                h.assertTrue(!a.getPersistentData().getBoolean("tprt:replace_with_phantom_arrow")
                        && !a.getPersistentData().getBoolean("tprt:replace_with_cursed_sandstorm")
                        && SoulArrowVisuals.isMarked(a) != storm, "recursive replacement or wrong visual");
                h.assertTrue(PersistentDataCapability.getOrWarn(a).getInt(key) == 987
                        && EntityModifierCapability.getOrEmpty(a).getLevel(ghost.getId()) == 1, "TC data");
                var saved = a.saveWithoutId(new CompoundTag());
                h.assertTrue(saved.getInt("TprtSpectralDuration") == 200, "spectral metadata");
                if (storm) {
                    Vec3 expected = velocity.normalize().scale(.2);
                    if (!center) {
                        float rotation = (i == 1 ? 15 : -15) * ((float) Math.PI / 180.0F);
                        // Vanilla yRot uses a lookup table. The side shot normalizes the rotated velocity again.
                        expected = expected.yRot(rotation).normalize().scale(.2);
                    }
                    h.assertTrue(saved.getBoolean("StormInitialized") && saved.getDouble("StormLaunchSpeed") == 13
                            && a.getDeltaMovement().distanceTo(expected) < 1e-12, "storm speed or side angle " + i);
                } else h.assertTrue(a.getDeltaMovement().equals(velocity), "load clipped launch velocity");
                h.assertTrue(Soul_puncture.recordHit(a, target) == center && Soul_puncture.recordHit(a, target),
                        "center/side hit history ownership");
            }
        } finally {
            MinecraftForge.EVENT_BUS.unregister(listener);
            listener.attempted.forEach(AbstractArrow::discard);
            original.discard();
            target.discard();
            Soul_puncture.tickTracked(h.getLevel(), p);
        }
    }

    @GameTest(template = "p0", batch = "p8-launch")
    public static void replacementPrioritySideShotsAndVeto(GameTestHelper h) {
        if (ModListUtil.CALoaded) {
            launch(h, false, false, 0);
            launch(h, true, false, 0);
            launch(h, true, true, 0);
            launch(h, false, false, 1);
            launch(h, true, false, 1);
            launch(h, true, true, 2);
        }
        h.succeed();
    }

    @GameTest(template = "p0", batch = "p9-tracking")
    public static void lateTrackerReceivesOnlyItsMarkedArrow(GameTestHelper h) throws Exception {
        try (var a = new HudFixture(h.getLevel(), 0); var b = new HudFixture(h.getLevel(), 0)) {
            var arrow = new Arrow(h.getLevel(), a.player);
            try {
                SoulArrowVisuals.onStartTracking(new PlayerEvent.StartTracking(a.player, arrow));
                h.assertTrue(a.packets.isEmpty(), "unmarked visual sent");
                SoulArrowVisuals.mark(arrow);
                SoulArrowVisuals.mark(arrow);
                for (var f : List.of(a, b)) {
                    SoulArrowVisuals.onStartTracking(new PlayerEvent.StartTracking(f.player, arrow));
                    h.assertTrue(f.packets.size() == 1, "tracking data duplicated or dropped");
                    var buf = new FriendlyByteBuf(Unpooled.wrappedBuffer(f.packets.remove(0)));
                    try {
                        h.assertTrue(buf.readVarInt() == 1 && new SoulArrowVisualPacket(buf).equals(new SoulArrowVisualPacket(arrow))
                                && !buf.isReadable(), "visual payload or recipient");
                    } finally {
                        buf.release();
                    }
                    h.assertTrue(a.packets.isEmpty() && b.packets.isEmpty(), "wrong recipient");
                }
            } finally {
                arrow.discard();
            }
        }
        h.succeed();
    }
}
