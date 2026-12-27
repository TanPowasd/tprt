package org.mylove.tprt.p0;

import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.SmithingRecipe;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.living.ShieldBlockEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.registries.ForgeRegistries;
import org.mylove.tprt.Modifiers.melee.BlazeforgedTraitData;
import org.mylove.tprt.Modifiers.re.before_i_vanish;
import org.mylove.tprt.Modifiers.re.even_as_the_sun_sets;
import org.mylove.tprt.Modifiers.special.millennium;
import org.mylove.tprt.Tprt;
import org.mylove.tprt.common.ForgingProgress;
import org.mylove.tprt.common.modifier.LanceChargeModifier;
import org.mylove.tprt.hooks.PoolModifierHook;
import org.mylove.tprt.hooks.TprtHooks;
import org.mylove.tprt.hooks.curio.TprtCurioHooks;
import org.mylove.tprt.pool.EntityPoolManager;
import org.mylove.tprt.pool.PoolEngine;
import org.mylove.tprt.registries.ModBuffRegistry;
import org.mylove.tprt.registries.item.ItemsRegistry;
import slimeknights.tconstruct.library.modifiers.ModifierEntry;
import slimeknights.tconstruct.library.modifiers.ModifierHooks;
import slimeknights.tconstruct.library.modifiers.ModifierId;
import slimeknights.tconstruct.library.modifiers.hook.interaction.InteractionSource;
import slimeknights.tconstruct.library.tools.context.ToolAttackContext;
import slimeknights.tconstruct.library.tools.helper.ToolBuildHandler;
import slimeknights.tconstruct.library.tools.item.IModifiable;
import slimeknights.tconstruct.library.tools.nbt.ToolStack;

import java.util.UUID;

import static org.mylove.tprt.common.chtholly.ChthollyDataKeys.*;

@GameTestHolder("tprt")
@PrefixGameTestTemplate(false)
public class MechanicsTests {
    private static ToolStack sword() {
        return LiveContracts.weapon(ItemsRegistry.anchor_sword.get());
    }

    private static ModifierEntry equip(ToolStack tool, String name, int level) {
        var id = new ModifierId("tprt", name);
        tool.addModifier(id, level);
        return tool.getModifiers().getEntry(id);
    }

    private static ToolAttackContext hit(Player player, LivingEntity target) {
        return ToolAttackContext.attacker(player).target(target).hand(InteractionHand.MAIN_HAND)
                .baseDamage(10).cooldown(1).build();
    }

    // Only called by the extended profile. Missing optional types in the other profiles
    // must not prevent the test holder from loading.
    static void optionalEffects(GameTestHelper h) {
        var player = h.makeMockPlayer();
        var target = new Zombie(h.getLevel());
        var tool = sword();
        var dragon = equip(tool, "the_dragon_power", 1);
        int[] health = {20, 200, 201, 209, 210, 1000};
        float[] expected = {14, 50, 40, 40, 48, 100000};
        for (int i = 0; i < health.length; i++) {
            player.getAttribute(Attributes.MAX_HEALTH).setBaseValue(health[i]);
            float value = dragon.getHook(ModifierHooks.MELEE_DAMAGE).getMeleeDamage(tool, dragon, hit(player, target), 10, 10);
            h.assertTrue(Math.abs(value - expected[i]) < 0.0001, "dragon power at " + health[i] + ": " + value);
        }
        player.getAttribute(Attributes.MAX_HEALTH).setBaseValue(20);
        var glassTool = sword();
        var glass = equip(glassTool, "body_like_glass", 1);
        var outgoing = new LivingHurtEvent(target, h.getLevel().damageSources().playerAttack(player), 10);
        glass.getHook(TprtCurioHooks.CURIO_DAMAGE_TARGET_PRE).onDamageTargetPre(glassTool, glass, outgoing, player, target);
        h.assertTrue(outgoing.getAmount() == 13.5f, "glass outgoing");
        var incoming = new LivingHurtEvent(player, h.getLevel().damageSources().mobAttack(target), 10);
        glass.getHook(TprtCurioHooks.CURIO_TAKE_DAMAGE_PRE).onCurioTakeDamagePre(glassTool, glass, incoming, player, incoming.getSource());
        h.assertTrue(incoming.getAmount() == 20, "glass incoming penalty");
        var sourceTool = sword();
        var charge = equip(sourceTool, "source_charge", 1);
        var stacks = ForgeRegistries.MOB_EFFECTS.getValue(Tprt.getResource("source_charge"));
        var echo = ForgeRegistries.MOB_EFFECTS.getValue(Tprt.getResource("source_echo"));
        player.setHealth(9);
        player.setAbsorptionAmount(1);
        for (int n = 1; n <= 6; n++) {
            var ctx = hit(player, target);
            charge.getHook(ModifierHooks.MELEE_DAMAGE).getMeleeDamage(sourceTool, charge, ctx, 1, 1);
            if (n == 6) {
                MinecraftForge.EVENT_BUS.post(new LivingDamageEvent(target, h.getLevel().damageSources().playerAttack(player), 1));
            }
            charge.getHook(ModifierHooks.MELEE_HIT).afterMeleeHit(sourceTool, charge, ctx, 1);
            if (n <= 5) h.assertTrue(player.hasEffect(stacks) && player.getEffect(stacks).getAmplifier() == n - 1,
                    "source charge layer " + n);
        }
        h.assertTrue(!player.hasEffect(stacks) && player.hasEffect(echo), "sixth hit must consume all charges and grant echo");
        h.assertTrue(target.getHealth() < target.getMaxHealth(), "detonation did not reach target");
        h.assertTrue(player.getAbsorptionAmount() == 1 && !player.hasEffect(MobEffects.ABSORPTION),
                "experimental source_charge absorption changed");
    }

    @GameTest(template = "p0")
    public static void perfectBlockThroughForge(GameTestHelper h) {
        // This ID has both Java and JSON definitions. Its static Forge listener survives the JSON override.
        var shield = (IModifiable) ForgeRegistries.ITEMS.getValue(ResourceLocation.parse("tconstruct:plate_shield"));
        for (int ticks : new int[]{0, 4, 5}) {
            for (boolean equipped : new boolean[]{false, true}) {
                var tool = ToolBuildHandler.buildToolRandomMaterials(shield, net.minecraft.util.RandomSource.create(42));
                if (equipped) equip(tool, "tears_of_the_pearl_of_the_sea", 1);
                var stack = tool.createStack();
                var player = new Player(h.getLevel(), BlockPos.ZERO, 0, new GameProfile(UUID.randomUUID(), "P0")) {
                    @Override public boolean isSpectator() { return false; }
                    @Override public boolean isCreative() { return false; }
                    @Override public ItemStack getUseItem() { return stack; }
                    @Override public int getUseItemRemainingTicks() { return stack.getUseDuration() - ticks; }
                };
                var enemy = new Zombie(h.getLevel());
                player.setItemInHand(InteractionHand.MAIN_HAND, stack);
                player.setYRot(0);
                player.setXRot(0);
                enemy.moveTo(player.getX(), player.getY(), player.getZ() + 1);
                player.setAbsorptionAmount(3);
                var source = h.getLevel().damageSources().mobAttack(enemy);
                var event = new ShieldBlockEvent(player, source, 8);
                MinecraftForge.EVENT_BUS.post(event);
                h.assertFalse(event.isCanceled(), "front hit must pass the shield angle check");
                // The data-only entry remains without Cataclysm, but its Java listener must be absent.
                boolean active = !Boolean.getBoolean("tprt.p0.minimal") && equipped && ticks <= 4;
                h.assertTrue(player.getAbsorptionAmount() == (active ? 5f : 3f), "absorption at tick " + ticks
                        + " equipped=" + equipped + " actual=" + player.getAbsorptionAmount() + " canceled=" + event.isCanceled()
                        + " max=" + player.getMaxHealth() + " modifiable=" + stack.is(slimeknights.tconstruct.common.TinkerTags.Items.MODIFIABLE)
                        + " strength=" + player.hasEffect(MobEffects.DAMAGE_BOOST));
                h.assertTrue(player.hasEffect(MobEffects.DAMAGE_BOOST) == active &&
                        enemy.hasEffect(MobEffects.MOVEMENT_SLOWDOWN) == active, "block buffs " + ticks);
                if (active) {
                    h.assertTrue(player.getEffect(MobEffects.DAMAGE_BOOST).getDuration() == 200 &&
                            enemy.getEffect(MobEffects.MOVEMENT_SLOWDOWN).getAmplifier() == 2 &&
                            enemy.getDeltaMovement().z > 0, "duration, amplifier or knockback");
                }
            }
        }
        h.succeed();
    }

    @GameTest(template = "p0")
    public static void luckyStrikeBands(GameTestHelper h) {
        var player = h.makeMockPlayer();
        var target = new Zombie(h.getLevel());
        var tool = sword();
        var mod = equip(tool, "luck_strike", 2);
        for (int luck : new int[]{-1, 0, 1}) {
            player.getAttribute(Attributes.LUCK).setBaseValue(luck);
            float low = luck == 0 ? 4f : 6.5f;
            float high = luck == 0 ? 16f : 18.2f;
            // Do not require a random sample to contain both outcomes.
            for (int i = 0; i < 32; i++) {
                float result = mod.getHook(ModifierHooks.MELEE_DAMAGE).getMeleeDamage(tool, mod, hit(player, target), 10, 10);
                h.assertTrue(Math.abs(result - low) < .00001 || Math.abs(result - high) < .00001,
                        "changed luck band at " + luck + ": " + result);
            }
        }
        h.succeed();
    }

    @GameTest(template = "p0")
    public static void millenniumTiedRanks(GameTestHelper h) throws ReflectiveOperationException {
        // Several ranks intentionally share a threshold in the reference implementation.
        var rank = millennium.class.getDeclaredMethod("calculateRank", float.class);
        rank.setAccessible(true);
        float[] inputs = {-1, 0, Math.nextDown(63f), 63, Math.nextDown(630f), 630, Math.nextDown(6307f), 6307, Float.MAX_VALUE};
        String[] expected = {"E","E","E","D","D","SS","SS","SSS","INFINITE"};
        for (int i = 0; i < inputs.length; i++) {
            h.assertTrue(((Enum<?>) rank.invoke(null, inputs[i])).name().equals(expected[i]), "rank at " + inputs[i]);
        }
        h.succeed();
    }

    @GameTest(template = "p0")
    public static void polishThreshold(GameTestHelper h) {
        var player = h.makeMockPlayer();
        var target = new Zombie(h.getLevel());
        for (int lvl : new int[]{4, 5}) {
            var tool = sword();
            var mod = equip(tool, "shine_at_night", lvl);
            float result = mod.getHook(ModifierHooks.MELEE_DAMAGE).getMeleeDamage(tool, mod, hit(player, target), 10, 10);
            h.assertTrue(result == (lvl == 4 ? 10f : 27.5f), "polish cap threshold " + lvl + " got " + result);
        }
        h.succeed();
    }

    @GameTest(template = "p0", batch = "p2-priority")
    public static void targetingPriority(GameTestHelper h) throws ReflectiveOperationException {
        var player = h.makeMockPlayer();
        var origin = h.absolutePos(new BlockPos(2, 1, 1));
        player.moveTo(origin.getX() + .5, h.getLevel().getMaxBuildHeight() - 48, origin.getZ() + .5);
        var nearest = even_as_the_sun_sets.class.getDeclaredMethod("findNearestHostile", Player.class, double.class);
        nearest.setAccessible(true);
        var cow = h.spawn(EntityType.COW, 2, 1, 2);
        cow.setPos(cow.getX(), player.getY(), cow.getZ());
        var box = player.getBoundingBox().inflate(5, 3, 5);
        var living = h.getLevel().getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class, box);
        h.assertTrue(living.size() == 1 && living.get(0) == cow, "contaminated neutral fixture " + living);
        h.assertTrue(nearest.invoke(null, player, 3d) == null, "neutral target selected");
        var close = h.spawn(EntityType.ZOMBIE, 1, 1, 2);
        var other = h.spawn(EntityType.ZOMBIE, 3, 1, 2);
        var far = h.spawn(EntityType.ZOMBIE, 2, 1, 4);
        try {
            for (var mob : new Zombie[]{close, other, far}) mob.setPos(mob.getX(), player.getY(), mob.getZ());
            far.setTarget(player);
            h.assertTrue(nearest.invoke(null, player, 4d) == close, "lost first equal-distance target");
            var tool = sword();
            equip(tool, "before_i_vanish", 1);
            var stack = tool.createStack();
            player.getInventory().setItem(1, stack);
            h.assertTrue(before_i_vanish.isGuardianActive(player, stack), "guardian in hotbar");
            int oldTick = player.tickCount;
            player.tickCount = 20;
            var held = ToolStack.from(stack);
            var mod = held.getModifiers().getEntry(new ModifierId("tprt", "before_i_vanish"));
            mod.getHook(ModifierHooks.INVENTORY_TICK).onInventoryTick(held, mod, h.getLevel(), player,
                    1, false, false, stack);
            player.tickCount = oldTick;
            h.assertTrue(far.getHealth() < far.getMaxHealth() && close.getHealth() == close.getMaxHealth()
                    && other.getHealth() == other.getMaxHealth(), "guardian must prefer the pursuing mob");
            player.getInventory().selected = 1;
            h.assertFalse(before_i_vanish.isGuardianActive(player, stack), "main hand must not auto-attack");
        } finally {
            cow.discard();
            close.discard();
            other.discard();
            far.discard();
        }
        h.succeed();
    }

    @GameTest(template = "p0")
    public static void lancePiercingOrder(GameTestHelper h) {
        Player rider = h.makeMockSurvivalPlayer();
        BlockPos origin = h.absolutePos(new BlockPos(2, 1, 0));
        rider.moveTo(origin.getX() + .5, origin.getY(), origin.getZ() + .5);
        rider.yBodyRot = 0;
        rider.getAttribute(Attributes.ATTACK_DAMAGE).setBaseValue(5);
        var lance = LiveContracts.weapon(ItemsRegistry.LANCE.get());
        equip(lance, "breaking_through", 1);
        rider.setItemInHand(InteractionHand.MAIN_HAND, lance.createStack());
        var held = ToolStack.from(rider.getMainHandItem());
        var entry = held.getModifiers().getEntry(new ModifierId("tprt", "lance_charge"));
        var charge = (LanceChargeModifier) entry.getModifier();
        var first = h.spawn(EntityType.COW, 2, 1, 2);
        var second = h.spawn(EntityType.COW, 2, 1, 3);
        var side = h.spawn(EntityType.COW, 4, 1, 2);
        charge.onToolUse(held, entry, rider, InteractionHand.MAIN_HAND, InteractionSource.RIGHT_CLICK);
        try {
            charge.onUsingTick(held, entry, rider, 72000);
            h.assertTrue(held.getDamage() == 0 && first.getHealth() == first.getMaxHealth(), "standing hit");
            rider.setPos(rider.getX(), rider.getY(), rider.getZ() + .125);
            charge.onUsingTick(held, entry, rider, 71999);
            float d1 = first.getMaxHealth() - first.getHealth();
            float d2 = second.getMaxHealth() - second.getHealth();
            h.assertTrue(d1 > 0 && Math.abs(d2 - d1 * 1.2f) < .0001f, "piercing sequence " + d1 + ", " + d2);
            h.assertTrue(side.getHealth() == side.getMaxHealth(), "off-axis hit");
            int damage = held.getDamage();
            h.assertTrue(damage >= 20, "missing durability cost " + damage);
            first.invulnerableTime = second.invulnerableTime = 0;
            rider.setPos(rider.getX(), rider.getY(), rider.getZ() + .125);
            charge.onUsingTick(held, entry, rider, 71998);
            h.assertTrue(held.getDamage() == damage && first.getMaxHealth() - first.getHealth() == d1,
                    "duplicate hit in one charge");
        } finally {
            charge.onStoppedUsing(held, entry, rider, 71998);
            rider.stopUsingItem();
        }
        h.succeed();
    }

    @GameTest(template = "p0")
    public static void forgeEightTimes(GameTestHelper h) {
        var level = h.getLevel();
        var recipe = (SmithingRecipe) level.getRecipeManager()
                .byKey(Tprt.getResource("materials/tprt/forged_steel/forging")).orElseThrow();
        var steel = ForgeRegistries.ITEMS.getValue(ResourceLocation.parse("tconstruct:steel_ingot"));
        ItemStack current = new ItemStack(steel);
        current.setHoverName(Component.literal("P0"));
        current.getOrCreateTag().putInt("custom", 42);
        for (int n = 1; n <= 8; n++) {
            var input = new SimpleContainer(new ItemStack(steel), current, new ItemStack(Items.BLAZE_ROD));
            h.assertTrue(recipe.matches(input, level), "recipe missing at step " + n);
            var out = recipe.assemble(input, level.registryAccess());
            h.assertTrue(ForgingProgress.getProgress(current) == n - 1, "mutated input");
            h.assertTrue(out.is(n == 8 ? ItemsRegistry.FORGED_STEEL.get() : steel), "wrong output " + n);
            h.assertTrue(out.getCount() == 1 && out.getHoverName().getString().equals("P0")
                    && out.getTag().getInt("custom") == 42, "lost custom name/data");
            h.assertTrue(n == 8 ? !out.getTag().contains("tprt:forging")
                    : out.getTag().getInt("tprt:forging") == n, "progress " + n);
            current = out;
        }
        h.succeed();
    }

    @GameTest(template = "p0")
    public static void firePoints(GameTestHelper h) {
        var tool = sword();
        for (int i = 1; i <= 21; i++) {
            BlazeforgedTraitData.addPoint(tool, 500);
            h.assertTrue(BlazeforgedTraitData.rawPoints(tool) == Math.min(20, i), "wrong stack count " + i);
        }
        h.assertTrue(BlazeforgedTraitData.damageBonus(tool, 699) == 1f, "early expiry");
        h.assertTrue(BlazeforgedTraitData.displayPoints(tool, 700) == 0, "late expiry");
        h.assertTrue(BlazeforgedTraitData.rawPoints(tool) == 20, "tooltip mutated NBT");
        BlazeforgedTraitData.addPoint(tool, 700);
        h.assertTrue(BlazeforgedTraitData.rawPoints(tool) == 1, "expired stack reused");
        h.succeed();
    }

    @GameTest(template = "p0")
    public static void greedRecordsPreHitHealth(GameTestHelper h) {
        var tool = sword();
        var mod = equip(tool, "advanced_greed", 1);
        var attacker = h.makeMockPlayer();
        var target = new Zombie(h.getLevel());
        var effect = ModBuffRegistry.MYL_GIRIG_PRO.get();
        for (int i = 0; i < 7; i++) {
            var context = hit(attacker, target);
            float actual = mod.getHook(ModifierHooks.MELEE_DAMAGE).getMeleeDamage(tool, mod, context, 10, 10);
            float expected = new float[]{12,11,11.5f,12,12.5f,13,13}[i];
            h.assertTrue(Math.abs(actual - expected) < 1e-5, "greed attack " + i + ": " + actual);
            attacker.setHealth(10);
            target.setHealth(10);
            mod.getHook(ModifierHooks.MELEE_HIT).afterMeleeHit(tool, mod, context, 0);
            var buff = attacker.getEffect(effect);
            h.assertTrue(buff != null && buff.getDuration() == 80 && buff.getAmplifier() == Math.min(5, i + 1),
                    "wrong pre-hit snapshot or cap " + i);
        }
        h.succeed();
    }

    @GameTest(template = "p0")
    public static void vanishAtLastPoint(GameTestHelper h) {
        var tool = sword();
        var mod = equip(tool, "before_i_vanish", 1);
        var player = h.makeMockPlayer();
        var victim = new Zombie(h.getLevel());
        var data = tool.getPersistentData();
        var damage = mod.getHook(ModifierHooks.TOOL_DAMAGE);
        int max = tool.getCurrentDurability();
        long now = h.getLevel().getGameTime();
        h.assertTrue(damage.onDamageTool(tool, mod, max - 1, player) == max - 1
                && !data.contains(BV_VANISH_UNTIL), "activated before breaking");
        h.assertTrue(damage.onDamageTool(tool, mod, max, player) == max - 1, "lost final point");
        tool.setDamage(max - 1);
        h.assertTrue(getLong(data, BV_VANISH_UNTIL) == now + 300 && getLong(data, BV_CD_UNTIL) == now + 1200,
                "wrong grace or cooldown");
        h.assertTrue(damage.onDamageTool(tool, mod, 1, player) == 0, "damage during grace");
        for (int i = 1; i <= 6; i++) {
            mod.getHook(ModifierHooks.MELEE_HIT).afterMeleeHit(tool, mod, hit(player, victim), 1);
            if (i < 6) h.assertTrue(data.getInt(BV_VANISHING_HITS) == i && tool.getCurrentDurability() == 1, "early reforge");
        }
        h.assertTrue(!data.contains(BV_VANISH_UNTIL) && getLong(data, BV_CD_UNTIL) == now + 900, "timer after reforge");
        h.assertTrue(tool.getCurrentDurability() == 1 + Math.max(10, Math.round(max * .35f)), "wrong repair");
        h.assertTrue(damage.onDamageTool(tool, mod, max, player) == max, "activated twice");
        h.succeed();
    }

    @GameTest(template = "p0")
    public static void senioriousTenthHit(GameTestHelper h) {
        for (float fuel : new float[]{15,16,17}) {
            var tool = sword();
            var mod = equip(tool, "seniorious", 1);
            var player = h.makeMockPlayer();
            var target = new Zombie(h.getLevel());
            var data = tool.getPersistentData();
            data.putString(SN_MODE, "crimson");
            data.putInt(SN_COMBO, 9);
            data.putInt(SN_COMBO_TARGET_ID, target.getId());
            data.putInt(SN_CONSUME_STEP, 4);
            data.putFloat(SN_HEARTFIRE, fuel);
            mod.getHook(ModifierHooks.MELEE_HIT).afterMeleeHit(tool, mod, hit(player, target), 1);
            h.assertTrue("azure".equals(data.getString(SN_MODE)) && data.getInt(SN_COMBO) == 0, "mode after " + fuel);
            h.assertTrue(data.getInt(SN_STEAL_STACKS) == (fuel < 16 ? 0 : 5), "exact payment must open gate at " + fuel);
        }
        h.succeed();
    }

    @GameTest(template = "p0")
    public static void poolPolicyAndPlayerSave(GameTestHelper h) {
        var player = h.makeMockPlayer();
        var ctx = new PoolModifierHook.PoolAggregationContext();
        var tool = sword();
        for (String name : new String[]{"damage_buffer", "vital_reservoir"}) {
            var mod = equip(tool, name, 7);
            mod.getHook(TprtHooks.POOL_HOOK).contributePoolPolicy(tool, mod, player, ctx);
        }
        h.assertTrue(ctx.hasPoolModifier && ctx.sanitizeEnabled && ctx.deferRatio == .75f
                && ctx.damageDrainRate == .10f && ctx.directHealToPoolRatio == .5f
                && ctx.overflowHealToPoolRatio == 1 && ctx.emergencyHealRatio == 1, "pool policy caps");
        var backend = PoolEngine.backend();
        var id = player.getUUID();
        try {
            backend.addDamagePool(id, true, 12.5f);
            backend.addHealPool(id, true, 3.25f);
            // The two ledgers cancel one another at insertion, before serialization.
            var before = backend.getPools(id);
            h.assertTrue(before.damagePool() == 9.25f && before.healPool() == 0f, "pool neutralization " + before);
            EntityPoolManager.saveToPlayerNbt(player);
            var data = player.getPersistentData();
            h.assertTrue(data.contains("tprt_pool_damage", Tag.TAG_FLOAT)
                    && data.contains("tprt_pool_heal", Tag.TAG_FLOAT)
                    && data.contains("tprt_pool_checksum", Tag.TAG_LONG), "pool save types");
            backend.clearEntity(id);
            EntityPoolManager.loadFromPlayerNbt(player);
            var pools = backend.getPools(id);
            h.assertTrue(pools.equals(before), "pool round trip " + pools);
            backend.addHealPool(id, true, 10f);
            EntityPoolManager.saveToPlayerNbt(player);
            backend.clearEntity(id);
            EntityPoolManager.loadFromPlayerNbt(player);
            h.assertTrue(backend.getPools(id).healPool() == .75f, "heal surplus lost");
        } finally {
            backend.clearEntity(id);
        }
        h.succeed();
    }
}
