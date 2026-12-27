package org.mylove.tprt.p0;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.event.entity.living.LivingHealEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.mylove.tprt.Modifiers.re.elegy_of_world_end;
import org.mylove.tprt.Modifiers.re.even_as_the_sun_sets;
import org.mylove.tprt.Modifiers.re.happiest_girl_in_the_world;
import org.mylove.tprt.hooks.curio.TprtCurioEvents;
import org.mylove.tprt.perf.cache.TprtEntityStateCache;
import org.mylove.tprt.registries.ModifierIds;
import slimeknights.tconstruct.library.modifiers.ModifierEntry;
import slimeknights.tconstruct.library.modifiers.ModifierId;
import slimeknights.tconstruct.library.tools.item.IModifiable;
import slimeknights.tconstruct.library.tools.nbt.ToolStack;

import java.lang.reflect.Method;
import java.util.Objects;
import java.util.Random;
import java.util.UUID;

@GameTestHolder("tprt")
@PrefixGameTestTemplate(false)
public class HudEquipmentTests {
    private static final ModifierId CHARM = ModifierIds.happiest_girl_in_the_world;
    private static final ModifierId ELEGY = ModifierIds.elegy_of_world_end;
    private static final ModifierId SUNSET = ModifierIds.even_as_the_sun_sets;
    private record Query(ModifierId id, Method method) {}
    private static final Query[] QUERIES = {
            query(CHARM, happiest_girl_in_the_world.class, "hasHappiestGirlModifier"),
            query(ELEGY, elegy_of_world_end.class, "hasElegyModifier"),
            query(SUNSET, even_as_the_sun_sets.class, "hasSunSetsModifier")};

    // The exact ToolStack checks used before P4, independent of the production fast path.
    private static boolean reference(ItemStack stack, ModifierId id) {
        if (stack.isEmpty() || !(stack.getItem() instanceof IModifiable) || !ToolStack.isInitialized(stack)) {
            return false;
        }
        ToolStack tool = ToolStack.from(stack);
        return !tool.isBroken() && tool.getModifierLevel(id) > 0;
    }

    private static CompoundTag entry(String name, int level) {
        var result = new CompoundTag();
        result.putString(ModifierEntry.TAG_MODIFIER, name);
        result.putInt(ModifierEntry.TAG_LEVEL, level);
        return result;
    }

    private static Query query(ModifierId id, Class<?> type, String name) {
        try {
            var method = type.getDeclaredMethod(name, ItemStack.class);
            method.setAccessible(true);
            return new Query(id, method);
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException(name, ex);
        }
    }

    static void checkPresence(ItemStack stack, String stage) {
        var tag = stack.getTag();
        var before = tag == null ? null : tag.copy();
        for (var query : QUERIES) {
            try {
                if (reference(stack, query.id()) != (boolean) query.method().invoke(null, stack)) {
                    throw new IllegalStateException("presence differs for " + query.id() + " at " + stage);
                }
            } catch (ReflectiveOperationException ex) {
                throw new IllegalStateException(stage, ex);
            }
        }
        if (!Objects.equals(before, stack.getTag())) throw new IllegalStateException("mutated NBT at " + stage);
    }

    @GameTest(template = "p0")
    public static void equipmentMatchesToolStack(GameTestHelper h) {
        var base = HudFixture.item("endless_life");
        var random = new Random(0x54505254L);
        for (var query : QUERIES) {
            var id = query.id();
            var target = id.toString();
            var names = new String[]{target, id.getPath(), ":" + id.getPath(), "other:" + id.getPath(),
                    "tprt:" + id.getPath() + "x", "bad id", "", "tprt:endless_life"};
            int[] levels = {Integer.MIN_VALUE, -1, 0, 1, 2, Integer.MAX_VALUE};
            for (int n = 0; n < 256; n++) {
                var stack = base.copy();
                var tag = stack.getOrCreateTag();
                var list = new ListTag();
                tag.put(ToolStack.TAG_MODIFIERS, list);
                var match = entry(target, 1);
                list.add(match);
                switch (n) {
                    case 0 -> stack = ItemStack.EMPTY;
                    case 1 -> stack = new ItemStack(stack.getItem());
                    case 2 -> { stack = new ItemStack(Items.STICK); stack.setTag(tag); }
                    case 3 -> tag.remove(ToolStack.TAG_MODIFIERS);
                    case 4 -> tag.putString(ToolStack.TAG_MODIFIERS, target);
                    case 5 -> { list.clear(); list.add(net.minecraft.nbt.StringTag.valueOf(target)); }
                    case 6 -> list.clear();
                    case 7 -> tag.putBoolean(ToolStack.TAG_BROKEN, true);
                    case 8 -> match.remove(ModifierEntry.TAG_LEVEL);
                    case 9 -> match.putString(ModifierEntry.TAG_LEVEL, "1");
                    case 10 -> match.putDouble(ModifierEntry.TAG_LEVEL, .999);
                    case 11 -> match.putByte(ModifierEntry.TAG_LEVEL, (byte) 1);
                    case 12 -> match.putLong(ModifierEntry.TAG_LEVEL, 1L << 32);
                    case 13 -> { match.putInt("amount", 0); match.putInt("needed", 7); }
                    case 14 -> list.add(0, entry(target, 0));
                    case 15 -> list.add(0, entry(target, -1));
                    default -> {
                        list.clear();
                        int count = random.nextInt(17);
                        for (int i = 0; i < count; i++) {
                            list.add(entry(names[random.nextInt(names.length)], levels[random.nextInt(levels.length)]));
                        }
                    }
                }
                checkPresence(stack, target + " case " + n);
            }
        }
        h.succeed();
    }

    static void verifyWorn(GameTestHelper h, HudFixture fixture, boolean charm, boolean elegy) {
        var p = fixture.player;
        h.assertTrue(happiest_girl_in_the_world.isWearingCharm(p) == charm &&
                happiest_girl_in_the_world.getHudSnapshot(p).equipped() == charm, "shield state " + charm);
        h.assertTrue(elegy_of_world_end.isWearingOrHoldingElegy(p) == elegy &&
                elegy_of_world_end.getHudSnapshot(p).equipped() == elegy, "elegy state " + elegy);
    }

    @GameTest(template = "p0")
    public static void sameTickReplacementAndInPlaceEdits(GameTestHelper h) throws ReflectiveOperationException {
        var initial = TprtEntityStateCache.snapshotTelemetry().trackedServerCurios();
        try (var fixture = new HudFixture(h.getLevel(), 2)) {
            var p = fixture.player;
            var first = HudFixture.item("dwarf_power", "endless_life", CHARM.getPath());
            TprtCurioEvents.onCurioChange(fixture.replace(0, first));
            verifyWorn(h, fixture, true, false);
            h.assertTrue(p.hasEffect(MobEffects.DIG_SPEED), "equip callback");
            TprtCurioEvents.onLivingTick(new LivingEvent.LivingTickEvent(p));
            // Endless Life applies amplifier 2. The equipped charm then upgrades this beneficial effect.
            var regen = p.getEffect(MobEffects.REGENERATION);
            h.assertTrue(regen != null && regen.getAmplifier() == 3, "equipped tick callback " + regen);
            long builds = TprtEntityStateCache.snapshotTelemetry().curioCacheRebuilds();
            var list = first.getTag().getList(ToolStack.TAG_MODIFIERS, Tag.TAG_COMPOUND);
            var mutable = (CompoundTag) list.stream().filter(t -> ((CompoundTag) t).getString("name")
                    .equals(CHARM.toString())).findFirst().orElseThrow();
            mutable.putString("name", ELEGY.toString());
            verifyWorn(h, fixture, false, true);
            mutable.putInt("level", 0);
            verifyWorn(h, fixture, false, false);
            mutable.putInt("level", 2);
            first.getTag().putBoolean(ToolStack.TAG_BROKEN, true);
            verifyWorn(h, fixture, false, false);
            first.getTag().remove(ToolStack.TAG_BROKEN);
            verifyWorn(h, fixture, false, true);
            var copy = list.copy();
            copy.add(entry(CHARM.toString(), 2));
            first.getTag().put(ToolStack.TAG_MODIFIERS, copy);
            verifyWorn(h, fixture, true, true);
            h.assertTrue(TprtEntityStateCache.snapshotTelemetry().curioCacheRebuilds() == builds,
                    "same-tick reads forced slot rebuild");
            var next = HudFixture.item("dwarf_power", "strengthen_for_charm_endurance", ELEGY.getPath());
            TprtCurioEvents.onCurioChange(fixture.replace(0, next));
            verifyWorn(h, fixture, false, true);
            h.assertTrue(!p.hasEffect(MobEffects.REGENERATION) && p.hasEffect(MobEffects.DIG_SPEED),
                    "old unequip must precede new equip");
            fixture.replace(1, HudFixture.item("endless_life"));
            TprtCurioEvents.onLivingTick(new LivingEvent.LivingTickEvent(p));
            var unboosted = p.getEffect(MobEffects.REGENERATION);
            h.assertTrue(unboosted != null && unboosted.getAmplifier() == 2, "unboosted regeneration");
            fixture.replace(1, HudFixture.item("endless_life", CHARM.getPath()));
            verifyWorn(h, fixture, true, true);
            // Reversing the two multiplications at this input changes the final float by one ULP.
            var heal = new LivingHealEvent(p, .625f);
            TprtCurioEvents.onLivingHeal(heal);
            h.assertTrue(heal.getAmount() == (float) ((float) (.625 * 1.04) * 1.5), "two-slot healing order");
            TprtCurioEvents.onCurioChange(fixture.replace(0, ItemStack.EMPTY));
            TprtCurioEvents.onCurioChange(fixture.replace(1, ItemStack.EMPTY));
            verifyWorn(h, fixture, false, false);
            h.assertTrue(!p.hasEffect(MobEffects.DIG_SPEED), "final unequip");
        }
        h.assertTrue(initial == TprtEntityStateCache.snapshotTelemetry().trackedServerCurios(), "slot cache leaked");
        h.succeed();
    }

    @GameTest(template = "p0")
    public static void linkedSwordAndHands(GameTestHelper h) throws ReflectiveOperationException {
        try (var fixture = new HudFixture(h.getLevel(), 0)) {
            var p = fixture.player;
            var linked = HudFixture.item().setHoverName(Component.literal("剑"));
            var other = linked.copy().setHoverName(Component.literal("另一把"));
            var carrier = HudFixture.item(CHARM.getPath(), ELEGY.getPath(), SUNSET.getPath());
            p.setItemInHand(InteractionHand.OFF_HAND, linked);
            p.getInventory().setItem(1, other);
            long now = h.getLevel().getGameTime();
            for (int slot : new int[]{0, 8, 9}) {
                p.getInventory().setItem(slot, carrier);
                verifyWorn(h, fixture, slot == 0, slot == 0);
                var hud = even_as_the_sun_sets.getHudSnapshot(p, now);
                h.assertTrue(hud.linkedSword().equals(slot == 9 ? "" : "剑"), "carrier slot or tie " + slot);
                p.getInventory().setItem(slot, ItemStack.EMPTY);
            }
            p.setItemInHand(InteractionHand.OFF_HAND, carrier);
            verifyWorn(h, fixture, true, true);
            carrier.getTag().putBoolean(ToolStack.TAG_BROKEN, true);
            verifyWorn(h, fixture, false, false);
            h.assertTrue(even_as_the_sun_sets.getHudSnapshot(p, now).linkedSword().isEmpty(), "broken carrier");
        }
        h.succeed();
    }

    @GameTest(template = "p0", batch = "p4-cache", timeoutTicks = 80)
    public static void slotRefreshBoundary(GameTestHelper h) throws ReflectiveOperationException {
        var fixture = new HudFixture(h.getLevel(), 1);
        var p = fixture.player;
        var item = HudFixture.item("dwarf_power", CHARM.getPath());
        fixture.replace(0, item);
        var initial = TprtEntityStateCache.getCurioSlots(p, false);
        long start = h.getLevel().getGameTime();
        var replacement = new ListTag();
        replacement.add(entry("tprt:dwarf_power", 1));
        replacement.add(entry(ELEGY.toString(), 1));
        item.getTag().put(ToolStack.TAG_MODIFIERS, replacement);
        verifyWorn(h, fixture, false, true);
        h.runAfterDelay(19, () -> {
            h.assertTrue(h.getLevel().getGameTime() == start + 19
                    && TprtEntityStateCache.getCurioSlots(p, false) == initial, "early slot refresh");
            h.runAfterDelay(1, () -> {
                var refreshed = TprtEntityStateCache.getCurioSlots(p, false);
                h.assertTrue(h.getLevel().getGameTime() == start + 20 && refreshed != initial
                        && refreshed.size() == 1, "missing tag replacement refresh");
                replacement.getCompound(1).putString("name", CHARM.toString());
                verifyWorn(h, fixture, true, false);
                h.runAfterDelay(20, () -> {
                    try (fixture) {
                        h.assertTrue(h.getLevel().getGameTime() == start + 40
                                && TprtEntityStateCache.getCurioSlots(p, false) == refreshed,
                                "the existing periodic check compares tag identity");
                        verifyWorn(h, fixture, true, false);
                    }
                    h.succeed();
                });
            });
        });
    }

    @GameTest(template = "p0")
    public static void sameUuidAndRepairAfterRebuild(GameTestHelper h) throws ReflectiveOperationException {
        var id = UUID.randomUUID();
        try (var old = new HudFixture(h.getLevel(), 1, id); var current = new HudFixture(h.getLevel(), 1, id)) {
            old.replace(0, HudFixture.item("dwarf_power", CHARM.getPath()));
            var item = HudFixture.item("dwarf_power", ELEGY.getPath());
            current.replace(0, item);
            verifyWorn(h, old, true, false);
            verifyWorn(h, current, false, true);
            var slots = TprtEntityStateCache.getCurioSlots(current.player, false);
            TprtEntityStateCache.onEntityLeaveLevel(new EntityLeaveLevelEvent(old.player, h.getLevel()));
            h.assertTrue(TprtEntityStateCache.getCurioSlots(current.player, false) == slots
                    && slots.get(0).slotContext.entity() == current.player, "old leave removed new instance");
            item.getTag().putBoolean(ToolStack.TAG_BROKEN, true);
            current.replace(0, item);
            verifyWorn(h, current, false, false);
            item.getTag().remove(ToolStack.TAG_BROKEN);
            // A stack already excluded by a rebuild is invisible until a CurioChangeEvent invalidates the slot.
            verifyWorn(h, current, false, false);
            current.replace(0, item);
            verifyWorn(h, current, false, true);
        }
        h.succeed();
    }
}
