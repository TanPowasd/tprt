package org.mylove.tprt.p0;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.mylove.tprt.Tprt;
import org.mylove.tprt.utils.ModListUtil;
import slimeknights.tconstruct.library.modifiers.ModifierHooks;
import slimeknights.tconstruct.library.modifiers.hook.interaction.GeneralInteractionModifierHook;
import slimeknights.tconstruct.library.modifiers.hook.interaction.InteractionSource;

import java.util.List;

import static org.mylove.tprt.p0.EquippedTrait.*;

@GameTestHolder("tprt")
@PrefixGameTestTemplate(false)
public class InteractionGameplayTests {
    private static GeneralInteractionModifierHook interaction(EquippedTrait trait) {
        return trait.entry().getHook(ModifierHooks.GENERAL_INTERACT);
    }

    private static InteractionResult use(EquippedTrait trait, InteractionSource from) {
        return interaction(trait).onToolUse(trait.tool(), trait.entry(), trait.player(), InteractionHand.MAIN_HAND, from);
    }

    private static void release(EquippedTrait trait, int used) {
        var hook = interaction(trait);
        hook.onStoppedUsing(trait.tool(), trait.entry(), trait.player(), hook.getUseDuration(trait.tool(), trait.entry()) - used);
    }

    @GameTest(template = "p0", batch = "p6-hurl")
    public static void hurlRangeAndAutomaticDraw(GameTestHelper h) {
        for (int elapsed : new int[]{9, 10, 15, 20, 21}) {
            try (var owner = new ServerPlayerFixture(h)) {
                var p = owner.player;
                var trait = hold(p, "break_the_path", 1);
                h.assertTrue(use(trait, InteractionSource.RIGHT_CLICK) == InteractionResult.PASS, "standing hurl");
                p.setShiftKeyDown(true);
                h.assertTrue(use(trait, InteractionSource.RIGHT_CLICK) == InteractionResult.CONSUME, "sneaking hurl");
                release(trait, elapsed);
                var tag = trait.tool().getPersistentData().getCompound(Tprt.getResource("phantom_hurl_flight"));
                h.assertTrue(p.getCooldowns().isOnCooldown(trait.tool().getItem()) == (elapsed >= 10), "hurl cooldown");
                if (elapsed < 10) h.assertTrue(tag.isEmpty(), "short hurl");
                else {
                    double factor = Math.min(1, (elapsed - 10) / 10.0);
                    h.assertTrue(Math.abs(tag.getDouble("sp") - (.8 + 1.6 * factor)) < 1e-9
                            && tag.getDouble("rg") == 8 + 32 * factor, "hurl interpolation " + elapsed);
                }
            }
        }
        try (var owner = new ServerPlayerFixture(h)) {
            var p = owner.player;
            var trait = RangedGameplayTests.bow(p, "automation");
            p.startUsingItem(InteractionHand.MAIN_HAND);
            trait.tool().getPersistentData().putInt(GeneralInteractionModifierHook.KEY_DRAWTIME, 20);
            p.elapsedUse(19);
            trait.tick(true, true);
            h.assertTrue(p.isUsingItem(), "released before full draw");
            p.elapsedUse(20);
            trait.tick(true, true);
            h.assertTrue(!p.isUsingItem(), "did not release at full draw");
        }
        h.succeed();
    }

    @GameTest(template = "p0", batch = "p6-held")
    public static void heldRightClickAndRelease(GameTestHelper h) {
        if (!ModListUtil.CALoaded) { h.succeed(); return; }
        for (var name : List.of("soul_render", "bulwark_of_the_flame", "gauntlet_of_guard",
                "meat_shredder", "the_incinerator", "thunder")) {
            try (var owner = new ServerPlayerFixture(h)) {
                var p = owner.player;
                var trait = hold(p, name, 1);
                var action = interaction(trait);
                h.assertTrue(use(trait, InteractionSource.LEFT_CLICK) == InteractionResult.PASS && !p.isUsingItem(), name + " left");
                h.assertTrue(action.getUseDuration(trait.tool(), trait.entry()) == 72000
                        && use(trait, InteractionSource.RIGHT_CLICK) == InteractionResult.CONSUME
                        && GeneralInteractionModifierHook.getActiveModifier(trait.tool()).getId().equals(trait.entry().getId()),
                        name + " active modifier");
                switch (name) {
                    case "soul_render", "bulwark_of_the_flame" -> {
                        p.setDeltaMovement(Vec3.ZERO);
                        release(trait, 0);
                        h.assertTrue(p.getDeltaMovement().lengthSqr() == 0, "unexpected dash");
                        boolean shield = name.equals("bulwark_of_the_flame");
                        p.setShiftKeyDown(shield);
                        release(trait, shield ? 4 : 20);
                        var motion = p.getDeltaMovement();
                        h.assertTrue(Math.abs(motion.horizontalDistance() - 2) < .0001 && motion.z > 0,
                                name + " dash " + motion);
                    }
                    case "gauntlet_of_guard" -> {
                        var mob = new Cow(EntityType.COW, h.getLevel());
                        mob.setPos(p.position().add(3, 0, 0));
                        h.assertTrue(h.getLevel().addFreshEntity(mob), "gauntlet target");
                        try {
                            action.onUsingTick(trait.tool(), trait.entry(), p, 71990);
                            h.assertTrue(mob.getHealth() < mob.getMaxHealth() && mob.getDeltaMovement().x < 0, "guard pull");
                        } finally {
                            mob.discard();
                        }
                    }
                    case "meat_shredder" -> {
                        action.onUsingTick(trait.tool(), trait.entry(), p, 72000);
                        release(trait, 1);
                    }
                    case "thunder" -> {
                        try (var spawns = new RangedGameplayTests.Spawns()) {
                            release(trait, 10);
                            h.assertTrue(spawns.entities.isEmpty(), "short lightning spear");
                            release(trait, 60);
                            h.assertTrue(spawns.entities.size() == 1 && p.getCooldowns().isOnCooldown(trait.tool().getItem()),
                                    "charged lightning spear");
                        }
                    }
                    case "the_incinerator" -> {
                        var pos = p.blockPosition().south(2).below();
                        var previous = p.level().getBlockState(pos);
                        h.assertTrue(previous.isAir(), "incinerator space occupied");
                        try (var spawns = new RangedGameplayTests.Spawns()) {
                            p.level().setBlockAndUpdate(pos, Blocks.STONE.defaultBlockState());
                            release(trait, 19);
                            h.assertTrue(spawns.entities.isEmpty(), "short flame strike");
                            release(trait, 20);
                            var effects = spawns.entities.stream().map(e -> e.getClass().getSimpleName()).toList();
                            h.assertTrue(effects.equals(List.of("Flame_Strike_Entity", "ScreenShake_Entity")),
                                    "strike followed by camera effect " + effects);
                        } finally {
                            p.level().setBlockAndUpdate(pos, previous);
                        }
                    }
                }
            }
        }
        h.succeed();
    }

    @GameTest(template = "p0", batch = "p6-summon")
    public static void meleeSoundsAndSummons(GameTestHelper h) {
        try (var owner = new ServerPlayerFixture(h)) {
            var p = owner.player;
            var target = new Cow(EntityType.COW, h.getLevel()) {
                @Override public void playSound(net.minecraft.sounds.SoundEvent sound, float volume, float pitch) {
                    p.lastSound = sound;
                }
            };
            target.setPos(p.position().add(0, 0, 2));
            hold(p, "infinite_dropping", 1).after(target, 1);
            h.assertTrue(p.lastSound == SoundEvents.HONEY_BLOCK_FALL, "honey impact sound");
            if (ModListUtil.CALoaded) {
                p.lastSound = null;
                hold(p, "infernal_forge", 1).after(target, 1);
                h.assertTrue(p.lastSound != null, "hammer impact sound");
                try (var spawns = new RangedGameplayTests.Spawns()) {
                    var spear = hold(p, "ancient_spear", 1);
                    p.charged(false);
                    spear.after(target, 1);
                    h.assertTrue(spawns.entities.isEmpty(), "spear before charge");
                    p.charged(true);
                    spear.after(target, 1);
                    h.assertTrue(spawns.entities.size() == 1, "charged spear");
                }
                try (var spawns = new RangedGameplayTests.Spawns()) {
                    var storm = hold(p, "ancient_sandstorm", 1);
                    storm.after(target, 1);
                    storm.after(target, 1);
                    var ready = storm.tool().getPersistentData().getCompound(Tprt.getResource("ancient_sandstorm_ready_at"));
                    h.assertTrue(spawns.entities.size() == 2 && ready.getLong("ready_at") == p.level().getGameTime() + 40,
                            "paired storms or cooldown");
                }
            }
        }
        h.succeed();
    }

    @GameTest(template = "p0", batch = "p6-farm")
    public static void farmOnGroundOnly(GameTestHelper h) {
        if (loaded("flourishing")) {
            try (var owner = new ServerPlayerFixture(h)) {
                var p = owner.player;
                var trait = hold(p, "flourishing", 1);
                var block = p.blockPosition();
                var level = h.getLevel();
                var old = level.getBlockState(block);
                var below = level.getBlockState(block.below());
                h.assertTrue(old.isAir() && below.isAir(), "occupied farm");
                try {
                    level.setBlockAndUpdate(block.below(), Blocks.FARMLAND.defaultBlockState());
                    level.setBlockAndUpdate(block, Blocks.WHEAT.defaultBlockState());
                    var hook = trait.entry().getHook(ModifierHooks.BOOT_WALK);
                    p.setOnGround(false);
                    hook.onWalk(trait.tool(), trait.entry(), p, block.north(), block);
                    h.assertTrue(level.getBlockState(block).getValue(CropBlock.AGE) == 0, "farm in midair");
                    p.setOnGround(true);
                    hook.onWalk(trait.tool(), trait.entry(), p, block.north(), block);
                    h.assertTrue(level.getBlockState(block).getValue(CropBlock.AGE) > 0, "grounded crop did not grow");
                } finally {
                    level.setBlockAndUpdate(block, old);
                    level.setBlockAndUpdate(block.below(), below);
                }
            }
        }
        h.succeed();
    }
}
