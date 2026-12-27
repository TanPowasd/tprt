package org.mylove.tprt.p0;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.registries.ForgeRegistries;
import org.mylove.tprt.Tprt;
import org.mylove.tprt.utils.ModListUtil;
import slimeknights.tconstruct.library.modifiers.ModifierEntry;
import slimeknights.tconstruct.library.modifiers.ModifierHooks;
import slimeknights.tconstruct.library.modifiers.ModifierId;
import slimeknights.tconstruct.library.tools.context.EquipmentChangeContext;
import slimeknights.tconstruct.library.tools.context.EquipmentContext;
import slimeknights.tconstruct.library.tools.nbt.ToolStack;
import slimeknights.tconstruct.tools.TinkerTools;

import java.util.ArrayList;

import static net.minecraft.world.entity.EquipmentSlot.*;
import static org.mylove.tprt.p0.EquippedTrait.*;

@GameTestHolder("tprt")
@PrefixGameTestTemplate(false)
public class ArmorGameplayTests {
    record Worn(Player p, ItemStack stack, ToolStack tool, ModifierEntry entry) implements AutoCloseable {
        static Worn wear(Player p, String name, int level) {
            var base = LiveContracts.weapon(TinkerTools.plateArmor.get(ArmorItem.Type.CHESTPLATE));
            var id = new ModifierId("tprt", name);
            base.addModifier(id, level);
            var stack = base.createStack();
            p.setItemSlot(CHEST, stack);
            var tool = ToolStack.from(stack);
            var entry = tool.getModifiers().getEntry(id);
            entry.getHook(ModifierHooks.EQUIPMENT_CHANGE).onEquip(tool, entry,
                    new EquipmentChangeContext(p, CHEST, ItemStack.EMPTY, stack));
            return new Worn(p, stack, tool, entry);
        }

        float reduce(EquipmentSlot slot, DamageSource source) {
            return entry.getHook(ModifierHooks.MODIFY_DAMAGE).modifyDamageTaken(tool, entry,
                    new EquipmentContext(p), slot, source, 10, true);
        }

        void reflect(EquipmentSlot slot, DamageSource source, boolean direct) {
            entry.getHook(ModifierHooks.ON_ATTACKED).onAttacked(tool, entry, new EquipmentContext(p),
                    slot, source, 10, direct);
        }

        void inventoryTick() {
            entry.getHook(ModifierHooks.INVENTORY_TICK).onInventoryTick(tool, entry, p.level(), p, 38, false, true, stack);
        }

        @Override public void close() {
            p.setItemSlot(CHEST, ItemStack.EMPTY);
            entry.getHook(ModifierHooks.EQUIPMENT_CHANGE).onUnequip(tool, entry,
                    new EquipmentChangeContext(p, CHEST, stack, ItemStack.EMPTY));
        }
    }

    @GameTest(template = "p0", batch = "p6-armor")
    public static void bandsStacksAndExpiry(GameTestHelper h) throws Exception {
        try (var f = new HudFixture(h.getLevel(), 0)) {
            var p = f.player;
            var fire = p.damageSources().onFire();
            var normal = p.damageSources().generic();
            try (var w = Worn.wear(p, "arrogant", 2)) {
                float max = p.getMaxHealth();
                float[] health = {max, Math.nextDown(max), max / 2, Math.nextDown(max / 2)};
                float[] reduction = {.08f, .06f, .06f, .03f};
                for (int i = 0; i < health.length; i++) {
                    p.setHealth(health[i]);
                    float got = w.reduce(CHEST, normal);
                    h.assertTrue(got == 10 * (1 - reduction[i] * 2) && w.reduce(HEAD, normal) == 10,
                            "arrogant " + i + " got " + got);
                }
            }
            try (var w = Worn.wear(p, "flame_bathed", 1)) {
                h.assertTrue(w.reduce(CHEST, normal) == 10 && w.reduce(CHEST, fire) == 5
                        && w.reduce(HEAD, fire) == 10, "fire predicate or wrong slot");
            }
            try (var w = Worn.wear(p, "quenching", 5)) {
                var data = p.getPersistentData();
                long tick = p.level().getGameTime();
                data.putLong("tprt.quenching.until", tick + 1);
                for (int n : new int[]{0, 1, 10, 11}) {
                    data.putInt("tprt.quenching.stacks", n);
                    float expected = 10 * (1f - Math.min(.6f, .015f * 4 * Math.min(10, n)));
                    h.assertTrue(w.reduce(CHEST, normal) == expected, "quenching stacks " + n);
                }
                data.putLong("tprt.quenching.until", tick);
                h.assertTrue(w.reduce(CHEST, normal) == 10, "quenching expiry");
            }
            try (var w = Worn.wear(p, "glow_armor", 2)) {
                h.assertTrue(w.reduce(CHEST, normal) == 10, "inactive polish");
                p.addEffect(new MobEffectInstance(MobEffects.GLOWING, 30));
                w.tool.getPersistentData().putInt(Tprt.getResource("polish"), 99);
                h.assertTrue(w.reduce(CHEST, normal) == 7.5f, "polish 99");
                w.tool.getPersistentData().putInt(Tprt.getResource("polish"), 100);
                h.assertTrue(w.reduce(CHEST, normal) == 2.5f, "polish 100");
            }
        }
        h.succeed();
    }

    @GameTest(template = "p0", batch = "p6-counter")
    public static void directHitAndHealingGuards(GameTestHelper h) throws Exception {
        try (var f = new HudFixture(h.getLevel(), 0)) {
            var p = f.player;
            var attacker = new Cow(EntityType.COW, h.getLevel());
            var hit = p.damageSources().mobAttack(attacker);
            var nature = hold(p, "persistence_of_nature", 1);
            var defense = nature.entry().getHook(ModifierHooks.ON_ATTACKED);
            float line = p.getMaxHealth() * .75f;
            p.setHealth(Math.nextUp(line));
            defense.onAttacked(nature.tool(), nature.entry(), new EquipmentContext(p), MAINHAND, hit, 5, true);
            h.assertTrue(p.getHealth() == Math.nextUp(line), "triggered above 75%");
            p.setHealth(line);
            for (int i = 0; i < 2; i++) {
                defense.onAttacked(nature.tool(), nature.entry(), new EquipmentContext(p), MAINHAND, hit, 5, true);
                h.assertTrue(Math.abs(p.getHealth() - (line + 3 + .03 * (p.getMaxHealth() - line))) < .0001,
                        "healing at threshold or repeated heal");
            }
            if (loaded("lingering_infusion")) {
                try (var w = Worn.wear(p, "lingering_infusion", 1)) {
                    w.reflect(CHEST, hit, true);
                    h.assertTrue(!p.hasEffect(MobEffects.DAMAGE_RESISTANCE), "early resistance");
                    w.reflect(CHEST, hit, true);
                    h.assertTrue(p.getEffect(MobEffects.DAMAGE_RESISTANCE).getAmplifier() == 2, "missing resistance");
                }
            }
            if (loaded("mana_surge")) {
                try (var w = Worn.wear(p, "mana_surge", 1)) {
                    h.assertTrue(w.reduce(CHEST, hit) == 10, "uncharged surge");
                    p.addEffect(new MobEffectInstance(ForgeRegistries.MOB_EFFECTS.getValue(Tprt.getResource("source_charge")), 200, 1));
                    h.assertTrue(w.reduce(CHEST, hit) == 9, "two charge layers");
                }
                try (var w = Worn.wear(p, "flaming_torus", 1)) {
                    w.reflect(CHEST, hit, false);
                    h.assertTrue(attacker.getHealth() == attacker.getMaxHealth(), "indirect retaliation");
                    w.reflect(CHEST, hit, true);
                    h.assertTrue(attacker.getHealth() < attacker.getMaxHealth(), "missing retaliation");
                }
            }
        }
        h.succeed();
    }

    @GameTest(template = "p0", batch = "p6-catarmor")
    public static void armorSlotOwnership(GameTestHelper h) throws Exception {
        if (!ModListUtil.CALoaded) { h.succeed(); return; }
        try (var f = new HudFixture(h.getLevel(), 0)) {
            var p = f.player;
            var hit = p.damageSources().mobAttack(new Cow(EntityType.COW, h.getLevel()));
            try (var w = Worn.wear(p, "mechanical_star_arm", 1)) {
                w.reflect(HEAD, hit, true);
                h.assertTrue(p.getAbsorptionAmount() == 0, "wrong slot converted hit");
                w.reflect(CHEST, hit, true);
                h.assertTrue(p.getAbsorptionAmount() == 2, "20% absorption");
            }
            try (var w = Worn.wear(p, "ender_armor", 1)) {
                w.tool.getPersistentData().putInt(Tprt.getResource("void_power"), 0);
                h.assertTrue(w.reduce(CHEST, hit) == 10, "empty void charge");
                w.tool.getPersistentData().putInt(Tprt.getResource("void_power"), 1);
                h.assertTrue(w.reduce(CHEST, hit) == 7, "charged void armor");
            }
            try (var w = Worn.wear(p, "amethyst_of_the_earth", 2)) {
                var bonuses = new ArrayList<AttributeModifier>();
                w.entry.getHook(ModifierHooks.ATTRIBUTES).addAttributes(w.tool, w.entry, CHEST, (a, m) -> {
                    if (a == Attributes.KNOCKBACK_RESISTANCE) bonuses.add(m);
                });
                h.assertTrue(bonuses.size() == 1 && bonuses.get(0).getAmount() == .2, "amethyst knockback");
            }
            try (var w = Worn.wear(p, "soul_dodge", 4)) {
                h.assertTrue(w.reduce(HEAD, hit) == 10 && w.reduce(CHEST, p.damageSources().generic()) == 10,
                        "dodge without attacker or owner slot");
                for (int i = 0; i < 32; i++) {
                    float result = w.reduce(CHEST, hit);
                    h.assertTrue(result == 0 || result == 10, "dodge must be all-or-nothing");
                }
            }
            if (loaded("the_dragon_lord")) {
                try (var w = Worn.wear(p, "the_dragon_lord", 1)) {
                    p.getAttribute(Attributes.MAX_HEALTH).setBaseValue(150);
                    h.assertTrue(w.reduce(CHEST, hit) == 5 && w.reduce(HEAD, hit) == 10, "dragon lord 150");
                    p.getAttribute(Attributes.MAX_HEALTH).setBaseValue(151);
                    h.assertTrue(Math.abs(w.reduce(CHEST, hit) - .04f) < .0001f, "dragon lord above 150");
                    p.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100);
                    w.inventoryTick();
                    h.assertTrue(p.getAbilities().mayfly, "dragon flight");
                    p.getAttribute(Attributes.MAX_HEALTH).setBaseValue(99);
                    w.inventoryTick();
                    h.assertTrue(!p.getAbilities().mayfly, "flight cleanup");
                }
            }
        }
        h.succeed();
    }
}
