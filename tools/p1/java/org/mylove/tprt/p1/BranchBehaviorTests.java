package org.mylove.tprt.p1;

import com.google.gson.GsonBuilder;
import io.redspace.ironsspellbooks.api.events.ModifySpellLevelEvent;
import io.redspace.ironsspellbooks.api.item.UpgradeData;
import io.redspace.ironsspellbooks.api.item.curios.AffinityData;
import io.redspace.ironsspellbooks.api.registry.SpellRegistry;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.mylove.tprt.Modifiers.curio.FurnaceCoreModifier;
import org.mylove.tprt.compat.IronsSpellBooks.IssCompat;
import org.mylove.tprt.hooks.curio.TprtCurioHooks;
import org.mylove.tprt.registries.item.ItemsRegistry;
import slimeknights.tconstruct.library.materials.MaterialRegistry;
import slimeknights.tconstruct.library.materials.definition.MaterialId;
import slimeknights.tconstruct.library.materials.definition.MaterialVariant;
import slimeknights.tconstruct.library.modifiers.ModifierEntry;
import slimeknights.tconstruct.library.modifiers.ModifierHooks;
import slimeknights.tconstruct.library.modifiers.ModifierId;
import slimeknights.tconstruct.library.tools.context.ToolAttackContext;
import slimeknights.tconstruct.library.tools.nbt.MaterialNBT;
import slimeknights.tconstruct.library.tools.nbt.ToolStack;
import top.theillusivec4.curios.api.SlotContext;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

@GameTestHolder("tprt")
@PrefixGameTestTemplate(false)
public class BranchBehaviorTests {
    private static final String UPGRADE = "irons_spellbooks:upgrade_data";
    private static final String AFFINITY = "irons_spellbooks:affinity_data";

    private record Sample(ToolStack tool, ModifierEntry entry, ItemStack stack) {}

    private static Sample sample(String name, int level) {
        var wood = MaterialVariant.of(MaterialRegistry.getMaterial(new MaterialId("tconstruct:wood")));
        var item = ItemsRegistry.anchor_sword.get();
        var tool = ToolStack.createTool(item, item.getToolDefinition(), new MaterialNBT(Collections.nCopies(4, wood)));
        var id = new ModifierId("tprt", name);
        tool.addModifier(id, level);
        var stack = tool.createStack();
        var live = ToolStack.from(stack);
        return new Sample(live, live.getModifiers().getEntry(id), stack);
    }

    private static void finish(GameTestHelper h, String key, Object results) throws IOException {
        var dir = Path.of(System.getProperty("tprt.p0.report")).getParent().resolveSibling("p1");
        Files.writeString(dir.resolve(key + ".json"), new GsonBuilder().setPrettyPrinting().create().toJson(results) + "\n");
        h.succeed();
    }

    @GameTest(template = "p0")
    public static void furnacePreview(GameTestHelper h) throws IOException {
        var item = sample("furnace_core", 1);
        var current = item.entry.getHook(TprtCurioHooks.CURIO_ATTRIBUTE);
        var reference = new ReferenceFurnace();
        var results = new TreeMap<String,String>();
        var uuid = new UUID(1,2);
        for (String name : List.of("unworn", "cosmetic", "noWearer")) {
            var slot = new SlotContext("tinker_charm", name.equals("unworn") ? h.makeMockPlayer() : null,
                    0, name.equals("cosmetic"), true);
            reference.modifyCurioAttribute(item.tool, item.entry, slot, uuid, (a,b) -> h.fail("master preview attribute"));
            String observed = "no attributes";
            try {
                current.modifyCurioAttribute(item.tool, item.entry, slot, uuid, (a,b) -> h.fail("experimental preview attribute"));
            } catch (NullPointerException ex) {
                // Record only the known active(null) failure; this is not a requirement to keep throwing.
                if (!name.equals("noWearer") || Arrays.stream(ex.getStackTrace()).noneMatch(t ->
                        t.getClassName().equals(FurnaceCoreModifier.class.getName()) && t.getMethodName().equals("active"))) throw ex;
                observed = "NullPointerException in active(null)";
            }
            results.put(name + ".experimental", observed);
            results.put(name + ".masterMethod", "no attributes");
        }
        finish(h, "furnace", results);
    }

    private static String readUpgrades(ItemStack stack) {
        // Inspect the codec's negative result before CodecHelper.getOrThrow logs a deliberate
        // malformed input as a new server error. Valid data still uses the public reader.
        if (stack.hasTag() && stack.getTag().contains(UPGRADE, Tag.TAG_COMPOUND)) {
            var parsed = UpgradeData.CODEC.parse(NbtOps.INSTANCE, stack.getTag().getCompound(UPGRADE).copy());
            if (parsed.error().isPresent()) return parsed.error().get().message();
        }
        return "count=" + UpgradeData.getUpgradeData(stack.copy()).getTotalUpgrades();
    }

    @GameTest(template = "p0")
    public static void upgradeTagShapes(GameTestHelper h) throws IOException {
        var player = h.makeMockPlayer();
        var ctx = new SlotContext("curio", player, 0, false, true);
        var rows = new ArrayList<Object>();
        for (String shape : List.of("absent", "empty", "valid", "nonempty", "wrong-type")) {
            var item = sample("fortune_curio", 1);
            var root = item.stack.getOrCreateTag();
            root.putString("unrelated", "preserved");
            if (shape.equals("empty")) root.put(UPGRADE, new CompoundTag());
            if (shape.equals("valid")) UpgradeData.set(item.stack, new UpgradeData(Map.of(), "charm"));
            if (shape.equals("nonempty")) {
                var data = new CompoundTag();
                data.putInt("level", 3);
                root.put(UPGRADE, data);
            }
            if (shape.equals("wrong-type")) root.putString(UPGRADE, "legacy");
            var original = root.copy();
            var other = item.stack.copy();
            item.entry.getHook(TprtCurioHooks.CURIO_EQUIPMENT_CHANGE)
                    .onCurioEquip(item.tool, item.entry, ctx, player, ItemStack.EMPTY, item.stack);
            h.assertTrue(original.equals(item.stack.getTag()), "equip changed " + shape);
            item.entry.getHook(TprtCurioHooks.CURIO_TICK).onCurioTick(item.tool, item.entry, ctx, player, item.stack);
            h.assertTrue(original.equals(item.stack.getTag()), "tick changed " + shape);
            SpellUpgradeTagGuard.stripEmptyUpgradeData(other);
            SpellUpgradeTagGuard.stripEmptyUpgradeData(other);
            var expected = original.copy();
            if (shape.equals("empty")) expected.remove(UPGRADE);
            h.assertTrue(expected.equals(other.getTag()), "guard damaged " + shape);
            var observation = new TreeMap<String,Object>();
            observation.put("shape", shape);
            observation.put("experimentalUnchanged", true);
            observation.put("masterGuardRemoved", !original.equals(expected));
            if (shape.equals("empty") || shape.equals("absent") || shape.equals("valid")) {
                String actual = readUpgrades(item.stack);
                String guarded = readUpgrades(other);
                observation.put("experimentalRead", actual);
                observation.put("masterGuardRead", guarded);
                h.assertTrue("count=0".equals(guarded), "clean upgrade read: " + guarded);
                if (shape.equals("empty")) {
                    h.assertTrue(actual.contains("No key upgrades") && actual.contains("No key slot"), "empty compound: " + actual);
                } else {
                    h.assertTrue(actual.equals(guarded), "unexpected " + shape + " read");
                    if (shape.equals("valid")) {
                        h.assertTrue(root.contains(UPGRADE, Tag.TAG_COMPOUND) && !root.getCompound(UPGRADE).isEmpty(),
                                "missing real upgrade fixture");
                    }
                }
            }
            rows.add(observation);
        }
        var single = new ItemStack(Items.STICK);
        single.getOrCreateTag().put(UPGRADE, new CompoundTag());
        SpellUpgradeTagGuard.stripEmptyUpgradeData(single);
        h.assertFalse(single.hasTag(), "orphan empty root");
        rows.add(Map.of("onlyEmptyCompound", "master guard cleared root"));
        finish(h, "tags", rows);
    }

    private static void lightningTick(Sample item, Player player, boolean master) {
        var ctx = new SlotContext("curio", player, 0, false, true);
        if (master) new ReferenceLightning().onCurioTick(item.tool, item.entry, ctx, player, item.stack);
        else item.entry.getHook(TprtCurioHooks.CURIO_TICK).onCurioTick(item.tool, item.entry, ctx, player, item.stack);
    }

    @GameTest(template = "p0")
    public static void lightningAffinity(GameTestHelper h) throws IOException {
        var player = h.makeMockPlayer();
        var spell = SpellRegistry.CHARGE_SPELL.get();
        var rows = new ArrayList<Object>();
        for (boolean master : new boolean[]{false, true}) {
            var ownerless = sample("lightning_upgrade", 2);
            lightningTick(ownerless, null, master);
            h.assertTrue(AffinityData.hasAffinityData(ownerless.stack) == !master, "null wearer path");
            var item = sample("lightning_upgrade", 2);
            var tag = item.stack.getOrCreateTag();
            tag.put(UPGRADE, new CompoundTag());
            tag.putString("unrelated", "preserved");
            lightningTick(item, player, master);
            h.assertTrue(tag.contains(UPGRADE, Tag.TAG_COMPOUND) == !master, "empty upgrade tag");
            h.assertTrue(AffinityData.getAffinityData(item.stack).getBonusFor(spell) == 2, "level 2");
            var old = item.stack.getTag().get(AFFINITY);
            h.assertTrue(old != null, "no affinity compound");
            lightningTick(item, player, master);
            var next = item.stack.getTag().get(AFFINITY);
            h.assertTrue(old.equals(next), "repeated tick changed the affinity value");
            h.assertTrue((old == next) == master, "unexpected same-level NBT reuse");
            AffinityData.setAffinityData(item.stack, spell, 1);
            lightningTick(item, player, master);
            h.assertTrue(AffinityData.getAffinityData(item.stack).getBonusFor(spell) == 2, "stale level");
            AffinityData.set(item.stack, new AffinityData(Map.of(spell.getSpellResource(), 2,
                    SpellRegistry.FIREBALL_SPELL.get().getSpellResource(), 1)));
            h.assertTrue(AffinityData.getAffinityData(item.stack).affinityData().size() == 2, "two-affinity fixture");
            lightningTick(item, player, master);
            var finalData = AffinityData.getAffinityData(item.stack);
            h.assertTrue(finalData.affinityData().size() == 1 && finalData.getBonusFor(spell) == 2,
                    "multi-affinity replaced incorrectly");
            h.assertTrue("preserved".equals(item.stack.getTag().getString("unrelated")), "unrelated NBT lost");
            rows.add(Map.of("variant", master ? "masterMethod" : "experimental",
                    "writesWithoutWearer", AffinityData.hasAffinityData(ownerless.stack),
                    "reusedSameLevelTag", old == next, "upgradedFromOne", true,
                    "retainedEmptyUpgrade", item.stack.getTag().contains(UPGRADE),
                    "remainingAffinities", finalData.affinityData().size()));
        }
        finish(h, "lightning", rows);
    }

    private record ChargeResult(boolean masterMethod, float maxHp, float initialHp, float initialAbsorption,
                                float damage, float absorptionAfter, int amplifier, int duration, int firstSpell, int nextSpell) {}

    private static int cast(Player player, boolean master) {
        var event = new ModifySpellLevelEvent(SpellRegistry.CHARGE_SPELL.get(), player, 3, 3);
        if (master) ReferenceCharge.onModifySpellLevel(event);
        else MinecraftForge.EVENT_BUS.post(event);
        return event.getLevel();
    }

    private static ChargeResult detonate(GameTestHelper h, boolean master, float maxHp, float hp, boolean shield) {
        var player = h.makeMockPlayer();
        player.getAttribute(Attributes.MAX_HEALTH).setBaseValue(maxHp);
        player.setHealth(hp);
        if (shield) player.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, 800, 2));
        else player.setAbsorptionAmount(1);
        float before = player.getAbsorptionAmount();
        var target = new Zombie(h.getLevel());
        var item = sample("source_charge", 1);
        var reference = new ReferenceCharge();
        var charge = IssCompat.SOURCE_CHARGE.get();
        var echo = IssCompat.SOURCE_ECHO.get();
        float initial = target.getHealth();
        for (int n = 1; n <= 6; n++) {
            var context = ToolAttackContext.attacker(player).target(target).hand(InteractionHand.MAIN_HAND)
                    .baseDamage(1).cooldown(1).build();
            float damage = master ? reference.getMeleeDamage(item.tool, item.entry, context, 1, 1)
                    : item.entry.getHook(ModifierHooks.MELEE_DAMAGE).getMeleeDamage(item.tool, item.entry, context, 1, 1);
            h.assertTrue(damage == 1, "source charge changed the base hit");
            if (n == 6) {
                var event = new LivingDamageEvent(target, h.getLevel().damageSources().playerAttack(player), damage);
                if (master) ReferenceCharge.onLivingDamage(event);
                else MinecraftForge.EVENT_BUS.post(event);
            }
            if (master) reference.afterMeleeHit(item.tool, item.entry, context, damage);
            else item.entry.getHook(ModifierHooks.MELEE_HIT).afterMeleeHit(item.tool, item.entry, context, damage);
            if (n < 6) {
                h.assertTrue(player.hasEffect(charge) && player.getEffect(charge).getAmplifier() == n - 1
                        && player.getEffect(charge).getDuration() == 600 && !player.hasEffect(echo), "charge " + n);
                h.assertTrue(player.getAbsorptionAmount() == before && target.getHealth() == initial, "premature effect");
            }
        }
        h.assertTrue(!player.hasEffect(charge) && player.hasEffect(echo)
                && player.getEffect(echo).getDuration() == 200, "echo missing or residual charge");
        var effect = player.getEffect(MobEffects.ABSORPTION);
        var after = player.getAbsorptionAmount();
        int first = cast(player, master);
        int second = cast(player, master);
        h.assertTrue(!player.hasEffect(echo) && first == 5 && second == 3,
                "spell levels after echo " + first + " then " + second);
        return new ChargeResult(master, maxHp, hp, before, initial - target.getHealth(), after,
                effect == null ? -1 : effect.getAmplifier(), effect == null ? 0 : effect.getDuration(), first, second);
    }

    @GameTest(template = "p0")
    public static void chargeBoundaries(GameTestHelper h) throws IOException {
        var rows = new ArrayList<ChargeResult>();
        // Literal expectations distinguish the strict half-HP branch and upward rounding.
        for (var c : new int[][]{{20,9,1},{20,10,0},{20,11,0},{21,10,2},{21,11,1},{20,9,2,1}}) {
            boolean shield = c.length == 4;
            var current = detonate(h, false, c[0], c[1], shield);
            var reference = detonate(h, true, c[0], c[1], shield);
            h.assertTrue(current.damage == 2f && current.damage == reference.damage, "detonation damage " + current + " / " + reference);
            h.assertTrue(current.absorptionAfter == current.initialAbsorption
                    && current.amplifier == (shield ? 2 : -1) && current.duration == (shield ? 800 : 0),
                    "experimental absorption " + current);
            h.assertTrue(reference.amplifier == c[2] && reference.duration == (shield ? 800 : 600),
                    "master effect " + reference);
            h.assertTrue(reference.absorptionAfter == reference.initialAbsorption + (shield ? 0 : (c[2] + 1) * 4),
                    "master absorption amount " + reference);
            rows.add(current);
            rows.add(reference);
        }
        finish(h, "charge", rows);
    }
}
