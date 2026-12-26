package org.mylove.tprt.p0;

import com.google.gson.Gson;
import com.google.gson.JsonParser;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.mylove.tprt.Modifiers.re.before_i_vanish;
import org.mylove.tprt.Modifiers.re.elegy_of_world_end;
import org.mylove.tprt.Modifiers.re.happiest_girl_in_the_world;
import org.mylove.tprt.Modifiers.re.what_do_you_do_at_the_end_of_the_world;
import org.mylove.tprt.Tprt;
import org.mylove.tprt.common.chtholly.ChthollyDataKeys;
import org.mylove.tprt.registries.item.ItemsRegistry;
import org.mylove.tprt.utils.ModListUtil;
import slimeknights.tconstruct.library.modifiers.ModifierHooks;
import slimeknights.tconstruct.library.modifiers.ModifierId;
import slimeknights.tconstruct.library.tools.context.ToolAttackContext;
import slimeknights.tconstruct.library.tools.nbt.IToolStackView;
import slimeknights.tconstruct.library.tools.nbt.ToolStack;

import java.io.InputStreamReader;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.TreeMap;

@GameTestHolder("tprt")
@PrefixGameTestTemplate(false)
public class TraitBoundaryTests {
    private static ToolStack weapon(String name) {
        var tool = LiveContracts.weapon(ItemsRegistry.anchor_sword.get());
        tool.addModifier(new ModifierId("tprt", name), 1);
        return tool;
    }

    @GameTest(template = "p0")
    public static void optionalIntegrations(GameTestHelper h) {
        boolean minimal = Boolean.getBoolean("tprt.p0.minimal");
        boolean extended = Boolean.getBoolean("tprt.p0.extended");
        h.assertTrue(ModListUtil.CALoaded == !minimal, "Cataclysm profile");
        h.assertTrue(ModListUtil.ISSLoaded == extended && ModListUtil.IDLoaded == extended
                && ModListUtil.GTLoaded == extended && ModListUtil.IceandfireLoaded == extended
                && ModListUtil.CloudertinkerLoaded == extended && ModListUtil.CreateLoaded == extended,
                "wrong optional integrations for this profile");
        h.succeed();
    }

    @GameTest(template = "p0")
    public static void worldEndCurves(GameTestHelper h) throws Exception {
        // Compare every public level curve against the pre-extraction result, including float bits.
        var curves = new TreeMap<String, int[]>();
        int[] levels = {-1,0,1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16,20,32,100};
        for (var method : what_do_you_do_at_the_end_of_the_world.class.getDeclaredMethods()) {
            if (!Modifier.isPublic(method.getModifiers()) || !Modifier.isStatic(method.getModifiers())
                    || !method.getName().startsWith("get") || method.getParameterCount() != 1
                    || method.getParameterTypes()[0] != int.class) continue;
            int[] values = new int[levels.length];
            for (int i = 0; i < levels.length; i++) {
                Object value = method.invoke(null, levels[i]);
                values[i] = value instanceof Float f ? Float.floatToRawIntBits(f) : (int) value;
            }
            curves.put(method.getName(), values);
        }
        h.assertTrue(curves.size() == 15, "missing public level curve");
        curves.put("levels", levels);
        var actual = new Gson().toJsonTree(curves);
        Path path = Path.of(System.getProperty("tprt.p0.report")).resolveSibling("world-end-curves.json");
        Files.writeString(path, actual + "\n");
        try (var in = TraitBoundaryTests.class.getResourceAsStream("/p0/world-end-curves.json")) {
            if (in == null) throw new IllegalStateException("Missing pre-extraction curve reference");
            var ref = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            for (String key : ref.keySet()) h.assertTrue(ref.get(key).equals(actual.getAsJsonObject().get(key)), key);
        }
        h.succeed();
    }

    @GameTest(template = "p0")
    public static void separateStealState(GameTestHelper h) throws ReflectiveOperationException {
        Player owner = h.makeMockPlayer();
        for (String name : new String[]{"seniorious","all_permitted"}) {
            boolean heartfire = name.equals("seniorious");
            var tool = weapon(name);
            var entry = tool.getModifiers().getEntry(new ModifierId("tprt", name));
            var enemy = new Zombie(h.getLevel());
            enemy.getAttribute(Attributes.ARMOR).setBaseValue(10);
            enemy.getAttribute(Attributes.ARMOR_TOUGHNESS).setBaseValue(2);
            enemy.getAttribute(Attributes.ATTACK_DAMAGE).setBaseValue(4);
            String prefix = heartfire ? "sn_" : "ap_";
            for (int i = 1; i <= 6; i++) {
                var ctx = ToolAttackContext.attacker(owner).target(enemy).hand(InteractionHand.MAIN_HAND).baseDamage(3).build();
                entry.getHook(ModifierHooks.MELEE_HIT).afterMeleeHit(tool, entry, ctx, 3);
                var tag = tool.getPersistentData();
                int stacks = Math.min(5, i);
                h.assertTrue(tag.getInt(Tprt.getResource(prefix + "steal_stacks")) == stacks, name + " stack " + i);
                h.assertTrue(tag.getFloat(Tprt.getResource(prefix + "steal_quality")) == 17f, name + " quality");
                h.assertTrue(ChthollyDataKeys.getLong(tag,Tprt.getResource(prefix + "steal_until"))
                        == h.getLevel().getGameTime() + (heartfire ? 120 : 100), name + " duration");
                h.assertTrue(Math.abs(enemy.getAttributeValue(Attributes.ARMOR) - (10 - stacks * (heartfire ? .4 : .2))) < .0001,
                        name + " armor");
                h.assertTrue(tag.getFloat(heartfire ? ChthollyDataKeys.SN_HEARTFIRE : Tprt.getResource("ap_forbidden"))
                        == i * (heartfire ? 10f : 4f), name + " resource");
            }
            // Read through the actual modifier, so swapping the two configurations also fails.
            var type = entry.getModifier().getClass();
            var rate = type.getDeclaredMethod("transferRate", IToolStackView.class);
            var cost = type.getDeclaredMethod("currentConsume", IToolStackView.class);
            rate.setAccessible(true);
            cost.setAccessible(true);
            for (int quality : new int[]{0, 1, 17, 217}) {
                tool.getPersistentData().putFloat(Tprt.getResource(prefix + "steal_quality"), quality);
                float q = quality == 0 ? (heartfire ? 8 : 5) : quality;
                float expected = (heartfire ? .0030f : .0025f) * (float)Math.pow(q, .75);
                h.assertTrue((float)rate.invoke(null, tool) == expected, name + " transfer rate " + quality);
            }
            int[] costs = {1, 2, 4, 8, 16, 16};
            for (int step = 0; step < costs.length; step++) {
                tool.getPersistentData().putInt(Tprt.getResource(prefix + "consume_step"), step);
                h.assertTrue((int)cost.invoke(null, tool) == costs[step], name + " step " + step);
            }
        }
        h.succeed();
    }

    @GameTest(template = "p0")
    public static void legacyGraceAndCooldown(GameTestHelper h) {
        var tool = weapon("before_i_vanish");
        var entry = tool.getModifiers().getEntry(new ModifierId("tprt", "before_i_vanish"));
        var data = tool.getPersistentData();
        long now = h.getLevel().getGameTime();
        data.putInt(ChthollyDataKeys.LEGACY_BV_VANISHING_TICKS, 21);
        data.putInt(ChthollyDataKeys.LEGACY_BV_VANISHING_CD, 121);
        data.putBoolean(ChthollyDataKeys.LEGACY_BV_GUARDIAN_ACTIVE, true);
        var player = h.makeMockPlayer();
        for (int n = 0; n < 2; n++) {
            h.assertTrue(entry.getHook(ModifierHooks.TOOL_DAMAGE).onDamageTool(tool, entry, 1, player) == 0, "grace");
            h.assertTrue(!data.contains(ChthollyDataKeys.LEGACY_BV_VANISHING_TICKS)
                    && !data.contains(ChthollyDataKeys.LEGACY_BV_VANISHING_CD)
                    && !data.contains(ChthollyDataKeys.LEGACY_BV_GUARDIAN_ACTIVE), "legacy keys");
            h.assertTrue(before_i_vanish.getGraceRemainingSeconds(data, now) == 2
                    && before_i_vanish.getCooldownRemainingTicks(data, now) == 0
                    && before_i_vanish.isCooldownActive(data, now), "hidden cooldown during grace");
            h.assertTrue(before_i_vanish.getGraceRemainingTicks(data, now + 21) == 0
                    && before_i_vanish.getCooldownRemainingTicks(data, now + 21) == 100
                    && before_i_vanish.getCooldownRemainingSeconds(data, now + 121) == 0, "timer boundary");
        }
        h.succeed();
    }

    @GameTest(template = "p0")
    public static void echoPulse(GameTestHelper h) throws ReflectiveOperationException {
        var player = h.makeMockPlayer();
        var mob = h.spawn(EntityType.ZOMBIE, 2, 1, 2);
        player.setItemInHand(InteractionHand.MAIN_HAND, weapon("elegy_of_world_end").createStack());
        var damage = elegy_of_world_end.class.getDeclaredMethod("onLivingDamage", LivingDamageEvent.class);
        var tick = elegy_of_world_end.class.getDeclaredMethod("onPlayerTick", TickEvent.PlayerTickEvent.class);
        damage.setAccessible(true);
        tick.setAccessible(true);
        var event = new LivingDamageEvent(mob, h.getLevel().damageSources().playerAttack(player), 10f);
        var end = new TickEvent.PlayerTickEvent(TickEvent.Phase.END, player);
        damage.invoke(null, event);
        var hud = elegy_of_world_end.getHudSnapshot(player);
        h.assertTrue(hud.activeTargets() == 1 && hud.maxStoredTenths() == 40 && hud.remainSec() == 5, "initial mark " + hud);
        float hp = mob.getHealth();
        for (int n = 0; n < 19; n++) tick.invoke(null, end);
        h.assertTrue(mob.getHealth() == hp, "early pulse");
        tick.invoke(null, end);
        h.assertTrue(Math.abs(hp - mob.getHealth() - 1.2f) < 1e-5f, "pulse amount");
        for (int n = 20; n < 99; n++) tick.invoke(null, end);
        h.assertTrue(Math.abs(hp - mob.getHealth() - 4.8f) < 1e-4f, "four pulses before expiry");
        float previous = mob.getHealth();
        tick.invoke(null, end);
        h.assertTrue(Math.abs(previous - mob.getHealth() - 4f) < 1e-5f
                && elegy_of_world_end.getHudSnapshot(player).activeTargets() == 0, "expiry before fifth pulse");
        damage.invoke(null, event);
        h.assertTrue(elegy_of_world_end.getHudSnapshot(player).activeTargets() == 1, "second mark");
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        tick.invoke(null, end);
        player.setItemInHand(InteractionHand.MAIN_HAND, weapon("elegy_of_world_end").createStack());
        h.assertTrue(elegy_of_world_end.getHudSnapshot(player).activeTargets() == 0, "mark not cleared");
        h.succeed();
    }

    @GameTest(template = "p0")
    public static void externalAbsorption(GameTestHelper h) throws ReflectiveOperationException {
        var owner = happiest_girl_in_the_world.class;
        var stateType = Class.forName(owner.getName() + "$PlayerState");
        var constructor = stateType.getDeclaredConstructor();
        constructor.setAccessible(true);
        var state = constructor.newInstance();
        var shield = stateType.getDeclaredField("shield");
        var extra = stateType.getDeclaredField("externalExtraAbsorption");
        var peak = stateType.getDeclaredField("peakShield");
        var sync = owner.getDeclaredMethod("syncAbsorptionFromPlayer", Player.class, stateType);
        var add = owner.getDeclaredMethod("addShield", Player.class, stateType, float.class, float.class);
        for (var member : new java.lang.reflect.AccessibleObject[]{shield,extra,peak,sync,add}) member.setAccessible(true);
        var player = h.makeMockPlayer();
        add.invoke(null, player, state, 8f, 10f);
        add.invoke(null, player, state, 5f, 6f);
        h.assertTrue(player.getAbsorptionAmount() == 8f, "a smaller cap must not shrink the shield");
        for (int[] point : new int[][]{{25,20,5},{22,20,2},{13,13,0}}) {
            player.setAbsorptionAmount(point[0]);
            sync.invoke(null, player, state);
            h.assertTrue(shield.getFloat(state) == point[1] && extra.getFloat(state) == point[2]
                    && peak.getFloat(state) == 20, "absorption " + point[0]);
        }
        h.succeed();
    }
}
