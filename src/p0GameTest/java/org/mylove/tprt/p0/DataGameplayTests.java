package org.mylove.tprt.p0;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.registries.ForgeRegistries;
import org.mylove.tprt.Tprt;
import slimeknights.tconstruct.library.modifiers.ModifierEntry;
import slimeknights.tconstruct.library.modifiers.ModifierHooks;
import slimeknights.tconstruct.library.modifiers.ModifierId;
import slimeknights.tconstruct.library.modifiers.ModifierManager;
import slimeknights.tconstruct.library.tools.capability.inventory.ToolInventoryCapability;
import slimeknights.tconstruct.library.tools.context.EquipmentChangeContext;
import slimeknights.tconstruct.library.tools.context.ToolHarvestContext;
import slimeknights.tconstruct.library.tools.nbt.ToolStack;
import slimeknights.tconstruct.tools.TinkerTools;

import java.io.IOException;
import java.util.*;

@GameTestHolder("tprt")
@PrefixGameTestTemplate(false)
public class DataGameplayTests {
    private static List<JsonObject> modules(GameTestHelper h, String id) throws IOException {
        var path = Tprt.getResource("tinkering/modifiers/" + id + ".json");
        var resource = h.getLevel().getServer().getResourceManager().getResource(path);
        if (resource.isEmpty()) return List.of();
        try (var reader = resource.get().openAsReader()) {
            var array = JsonParser.parseReader(reader).getAsJsonObject().getAsJsonArray("modules");
            if (array == null) return List.of();
            return array.asList().stream().map(e -> e.getAsJsonObject()).toList();
        }
    }

    private static List<ModifierId> active() {
        return ModifierManager.INSTANCE.getAllValues().map(m -> m.getId())
                .filter(id -> id.getNamespace().equals("tprt")).sorted().toList();
    }

    private record Grant(Attribute attribute, AttributeModifier.Operation operation, float amount) {
        Grant(Attribute attribute, AttributeModifier modifier) {
            this(attribute, modifier.getOperation(), (float) modifier.getAmount());
        }
    }

    @GameTest(template = "p0", batch = "p6-data")
    public static void sixEquipmentSlotsAndRemoval(GameTestHelper h) throws Exception {
        var checked = new TreeSet<String>();
        try (var fixture = new HudFixture(h.getLevel(), 0)) {
            var player = fixture.player;
            for (var id : active()) {
                var attributes = modules(h, id.getPath()).stream().filter(m ->
                        "tconstruct:attribute".equals(m.get("type").getAsString())).toList();
                if (attributes.isEmpty()) continue;
                checked.add(id.getPath());
                for (int n : new int[]{1, 2}) {
                    var tool = LiveContracts.weapon(TinkerTools.sword.get());
                    tool.addModifier(id, n);
                    var entry = tool.getModifiers().getEntry(id);
                    for (var slot : EquipmentSlot.values()) {
                        checkSlot(h, player, tool, entry, slot, attributes);
                    }
                }
            }
        }
        System.out.println("[P6 slots] " + checked);
        h.assertTrue(checked.contains("fear_nothing") && checked.contains("heart_of_life"), "no core attributes");
        h.succeed();
    }

    private static void checkSlot(GameTestHelper h, Player player, ToolStack tool, ModifierEntry entry,
                                  EquipmentSlot slot, List<JsonObject> modules) {
        String name = entry.getId() + " " + slot + " @" + entry.getLevel();
        var expected = new ArrayList<Grant>();
        var before = new HashMap<Attribute, Set<AttributeModifier>>();
        for (var module : modules) {
            var attribute = ForgeRegistries.ATTRIBUTES.getValue(ResourceLocation.parse(module.get("attribute").getAsString()));
            var instance = player.getAttribute(Objects.requireNonNull(attribute));
            if (instance != null) before.put(attribute, Set.copyOf(instance.getModifiers()));
            if (module.getAsJsonArray("slots").asList().stream().noneMatch(s -> slot.getName().equals(s.getAsString()))) continue;
            float amount = module.has("flat") ? module.get("flat").getAsFloat() : 0;
            if (module.has("each_level")) amount += module.get("each_level").getAsFloat() * entry.getLevel();
            var operation = AttributeModifier.Operation.valueOf(module.get("operation").getAsString().toUpperCase(Locale.ROOT));
            expected.add(new Grant(attribute, operation, amount));
        }
        var stack = tool.createStack();
        var equipment = entry.getHook(ModifierHooks.EQUIPMENT_CHANGE);
        var actual = new ArrayList<Grant>();
        entry.getHook(ModifierHooks.ATTRIBUTES).addAttributes(tool, entry, slot, (a, m) -> actual.add(new Grant(a, m)));
        equipment.onEquip(tool, entry, new EquipmentChangeContext(player, slot, ItemStack.EMPTY, stack));
        try {
            for (var e : before.entrySet()) {
                for (var mod : player.getAttribute(e.getKey()).getModifiers()) {
                    if (!e.getValue().contains(mod)) actual.add(new Grant(e.getKey(), mod));
                }
            }
            var unmatched = new ArrayList<>(actual);
            for (var grant : expected) h.assertTrue(unmatched.remove(grant), name + " expected " + expected + " got " + actual);
            h.assertTrue(unmatched.isEmpty(), name + " extra " + unmatched);
        } finally {
            equipment.onUnequip(tool, entry, new EquipmentChangeContext(player, slot, stack, ItemStack.EMPTY));
        }
        before.forEach((key, set) -> h.assertTrue(player.getAttribute(key).getModifiers().equals(set), name + " leaked"));
    }

    @GameTest(template = "p0", batch = "p6-build")
    public static void statAndSlotEffects(GameTestHelper h) throws Exception {
        var checked = new TreeSet<String>();
        for (var id : active()) {
            var ms = modules(h, id.getPath());
            var slots = ms.stream().filter(m -> m.get("type").getAsString().equals("tconstruct:modifier_slot")).toList();
            boolean stats = ms.stream().anyMatch(m -> m.get("type").getAsString().equals("tconstruct:stat_boost"));
            if (slots.isEmpty() && !stats) continue;
            checked.add(id.getPath());
            for (int count : new int[]{1, 2}) {
                var plain = LiveContracts.weapon(TinkerTools.sword.get());
                var tool = plain.copy();
                if (id.getPath().equals("tank_expansion")) {
                    var tank = new ModifierId("tconstruct", "tank");
                    plain.addModifier(tank, 3);
                    tool.addModifier(tank, 3);
                }
                tool.addModifier(id, count);
                var before = plain.createStack().getOrCreateTag().getCompound(ToolStack.TAG_VOLATILE_MOD_DATA);
                var after = tool.createStack().getOrCreateTag().getCompound(ToolStack.TAG_VOLATILE_MOD_DATA);
                for (var slot : slots) {
                    var key = slot.get("name").getAsString();
                    int expected = slot.get("count").getAsInt() * count;
                    h.assertTrue(after.getInt(key) - before.getInt(key) == expected, id + " slot " + key);
                }
                if (stats) {
                    h.assertTrue(!plain.getStats().serializeToNBT().equals(tool.getStats().serializeToNBT()),
                            id + " stat boost did not affect tool");
                }
                tool.removeModifier(id, count);
                h.assertTrue(plain.getStats().serializeToNBT().equals(tool.getStats().serializeToNBT())
                        && before.equals(tool.createStack().getOrCreateTag().getCompound(ToolStack.TAG_VOLATILE_MOD_DATA)),
                        id + " stat or slot survived removal");
            }
        }
        System.out.println("[P6 builds] " + checked);
        h.assertTrue(checked.contains("gild") && checked.contains("advanced_sharpness"), "missing build coverage");
        h.succeed();
    }

    @GameTest(template = "p0", batch = "p6-utility")
    public static void quiverAndHarvestFilters(GameTestHelper h) throws Exception {
        for (boolean crossbow : new boolean[]{false, true}) {
            var tool = LiveContracts.weapon(crossbow ? TinkerTools.crossbow.get() : TinkerTools.longbow.get());
            tool.addModifier(new ModifierId("tprt", "bulk_quiver"), 1);
            var items = new ToolInventoryCapability(() -> tool);
            h.assertTrue(items.getSlots() == 5 && items.getSlotLimit(0) == 64, "quiver size");
            h.assertTrue(items.isItemValid(0, new ItemStack(Items.ARROW))
                    && !items.isItemValid(0, new ItemStack(Items.DIRT))
                    && items.isItemValid(0, new ItemStack(Items.FIREWORK_ROCKET)) == crossbow, "quiver filter");
            h.assertTrue(items.insertItem(0, new ItemStack(Items.ARROW, 3), false).isEmpty()
                    && items.extractItem(0, 2, false).getCount() == 2 && items.getStackInSlot(0).getCount() == 1,
                    "quiver counts");
        }

        var tool = LiveContracts.weapon(TinkerTools.kama.get());
        var id = new ModifierId("tprt", "excellent_harvest");
        if (!active().contains(id)) { h.succeed(); return; }
        tool.addModifier(id, 1);
        var entry = tool.getModifiers().getEntry(id);
        try (var f = new HudFixture(h.getLevel(), 0)) {
            var player = f.player;
            player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, tool.createStack());
            for (var block : List.of(Blocks.MELON, Blocks.WHEAT, Blocks.STONE)) {
                var pos = h.absolutePos(new BlockPos(1, 1, 1));
                var harvest = new ToolHarvestContext(h.getLevel(), player, block.defaultBlockState(), pos, Direction.UP, true, true);
                var enchants = new HashMap<Enchantment, Integer>();
                var cycle = entry.getHook(ModifierHooks.BLOCK_HARVEST);
                var bonus = entry.getHook(ModifierHooks.ENCHANTMENTS);
                cycle.startHarvest(tool, entry, harvest);
                try {
                    bonus.updateEnchantments(tool, entry, enchants);
                    h.assertTrue(enchants.getOrDefault(Enchantments.BLOCK_FORTUNE, 0) == (block == Blocks.STONE ? 0 : 5),
                            "harvest " + block + " " + enchants);
                } finally {
                    cycle.finishHarvest(tool, entry, harvest, 1);
                }
                h.assertTrue(bonus.updateEnchantmentLevel(tool, entry, Enchantments.BLOCK_FORTUNE, 0) == 0,
                        "fortune persisted after harvest");
            }
        }
        h.succeed();
    }
}
