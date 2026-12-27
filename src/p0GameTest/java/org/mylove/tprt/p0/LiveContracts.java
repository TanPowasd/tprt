package org.mylove.tprt.p0;

import com.google.gson.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.IForgeRegistry;
import org.mylove.tprt.registries.item.ItemsRegistry;
import slimeknights.tconstruct.library.materials.MaterialRegistry;
import slimeknights.tconstruct.library.materials.definition.MaterialId;
import slimeknights.tconstruct.library.materials.definition.MaterialVariant;
import slimeknights.tconstruct.library.modifiers.Modifier;
import slimeknights.tconstruct.library.modifiers.ModifierEntry;
import slimeknights.tconstruct.library.modifiers.ModifierManager;
import slimeknights.tconstruct.library.tools.item.IModifiable;
import slimeknights.tconstruct.library.tools.nbt.MaterialNBT;
import slimeknights.tconstruct.library.tools.nbt.ToolStack;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Compare observable data only. Do not use implementation class names or JVM object IDs. */
final class LiveContracts {
    private static final Gson JSON = new GsonBuilder().disableHtmlEscaping().setPrettyPrinting().create();

    static ToolStack weapon(IModifiable item) {
        var wood = MaterialVariant.of(MaterialRegistry.getMaterial(new MaterialId("tconstruct:wood")));
        return ToolStack.createTool(item.asItem(), item.getToolDefinition(),
                new MaterialNBT(Collections.nCopies(4, wood)));
    }

    private static List<String> keys(IForgeRegistry<?> registry) {
        return registry.getKeys().stream().filter(LiveContracts::ours).map(ResourceLocation::getPath).sorted().toList();
    }

    private static boolean ours(ResourceLocation id) {
        return id.getNamespace().equals("tprt");
    }

    private static List<String> entries(List<ModifierEntry> entries) {
        return entries.stream().map(e -> e.getId() + "@" + e.getLevel()).toList();
    }

    static Map<String, Object> capture(ServerLevel level) {
        var result = new TreeMap<String, Object>();
        result.put("items", keys(ForgeRegistries.ITEMS));
        result.put("blocks", keys(ForgeRegistries.BLOCKS));
        result.put("fluids", keys(ForgeRegistries.FLUIDS));
        result.put("effects", keys(ForgeRegistries.MOB_EFFECTS));
        result.put("entities", keys(ForgeRegistries.ENTITY_TYPES));
        result.put("sounds", keys(ForgeRegistries.SOUND_EVENTS));
        result.put("serializers", keys(ForgeRegistries.RECIPE_SERIALIZERS));
        result.put("damageTypes", level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE)
                .keySet().stream().filter(LiveContracts::ours).map(ResourceLocation::getPath).sorted().toList());
        var recipes = new TreeMap<String, String>();
        level.getRecipeManager().getRecipes().forEach(r -> {
            if (ours(r.getId())) recipes.put(r.getId().getPath(), String.valueOf(ForgeRegistries.RECIPE_SERIALIZERS.getKey(r.getSerializer())));
        });
        result.put("recipes", recipes);
        var materials = new TreeMap<String, Object>();
        var registry = MaterialRegistry.getInstance();
        registry.getAllMaterials().forEach(m -> {
            var id = m.getIdentifier();
            if (!ours(id)) return;
            var traits = new TreeMap<String, List<String>>();
            traits.put("default", entries(registry.getDefaultTraits(id)));
            registry.getAllStats(id).forEach(stat -> traits.put(stat.getIdentifier().toString(),
                    entries(registry.getTraits(id, stat.getIdentifier()))));
            materials.put(id.getPath(), Map.of("tier", m.getTier(), "hidden", m.isHidden(),
                    "craftable", m.isCraftable(), "order", m.getSortOrder(), "traits", traits));
        });
        result.put("materials", materials);
        var mods = new TreeMap<String, Object>();
        ToolStack anchor = weapon(ItemsRegistry.anchor_sword.get());
        result.put("anchor", toolState(anchor));
        result.put("lance", toolState(weapon(ItemsRegistry.LANCE.get())));
        ModifierManager.INSTANCE.getAllValues().forEach(m -> {
            if (ours(m.getId())) {
                try {
                    mods.put(m.getId().getPath(), exercise(m, anchor));
                } catch (RuntimeException ex) {
                    throw new IllegalStateException("Tool lifecycle failed for " + m.getId(), ex);
                }
            }
        });
        result.put("modifiers", mods);
        return result;
    }

    private static Map<String, String> toolState(ToolStack tool) {
        var tag = tool.createStack().getOrCreateTag();
        return Map.of("stats", tool.getStats().serializeToNBT().toString(),
                "mult", tool.getMultipliers().serializeToNBT().toString(),
                "volatile", tag.getCompound(ToolStack.TAG_VOLATILE_MOD_DATA).toString(),
                "modifiers", entries(tool.getModifierList()).toString());
    }

    // Inject via ToolStack to test module execution even when a recipe disallows this particular tool.
    private static Map<String, Object> exercise(Modifier m, ToolStack base) {
        var row = new TreeMap<String, Object>();
        var id = m.getId();
        row.put("hooks", m.getHooks().getAllModules().keySet().stream().map(h -> h.getId().toString()).sorted().toList());
        row.put("priority", m.getPriority());
        row.put("tags", ModifierManager.getTagKeys(id).map(t -> t.location().toString()).sorted().toList());
        var original = toolState(base);
        for (int level : new int[]{1, 2}) {
            var tool = base.copy();
            tool.addModifier(id, level);
            var state = toolState(tool);
            var stack = tool.createStack();
            HudEquipmentTests.checkPresence(stack, id + " equipped @ " + level);
            var saved = ItemStack.of(stack.save(new CompoundTag()));
            HudEquipmentTests.checkPresence(saved, id + " reloaded @ " + level);
            var restored = ToolStack.from(saved);
            if (restored.getUpgrades().getLevel(id) != base.getUpgrades().getLevel(id) + level
                    || !state.equals(toolState(restored))) {
                throw new IllegalStateException(id + " changed during save/load @ " + level);
            }
            restored.removeModifier(id, level);
            HudEquipmentTests.checkPresence(restored.createStack(), id + " removed @ " + level);
            if (!original.equals(toolState(restored))) {
                throw new IllegalStateException(id + " changed the base tool after removal @ " + level);
            }
            var diff = new TreeMap<>(state);
            diff.entrySet().removeAll(original.entrySet());
            row.put("level" + level, diff);
        }
        return row;
    }

    private static JsonObject reference(String name) throws IOException {
        try (var in = LiveContracts.class.getResourceAsStream("/p0/" + name)) {
            if (in == null) throw new IOException("Missing reference " + name);
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    static void verify(ServerLevel level, boolean reloaded) throws IOException {
        var actual = JSON.toJsonTree(capture(level));
        String path = System.getProperty("tprt.p0.report");
        Path file = Path.of(reloaded ? path.replace(".json", "-reloaded.json") : path);
        Files.writeString(file, JSON.toJson(actual) + "\n");
        var expected = reference(Boolean.getBoolean("tprt.p0.minimal") ? "minimal.json"
                : Boolean.getBoolean("tprt.p0.extended") ? "extended.json" : "forge.json");
        if (Boolean.getBoolean("tprt.p0.forced")) {
            reference("forced-additions.json").entrySet().forEach(group ->
                    group.getValue().getAsJsonObject().entrySet().forEach(item ->
                            expected.getAsJsonObject(group.getKey()).add(item.getKey(), item.getValue())));
        }
        var changed = new ArrayList<String>();
        diff(expected, actual, "", changed);
        if (!changed.isEmpty()) {
            throw new IllegalStateException("P0 runtime mismatch " + changed.stream().limit(10).toList() + ". Actual: " + file);
        }
    }

    private static void diff(JsonElement ref, JsonElement actual, String path, List<String> changed) {
        if (Objects.equals(ref, actual)) return;
        if (ref != null && actual != null && ref.isJsonObject() && actual.isJsonObject()) {
            var before = ref.getAsJsonObject();
            var after = actual.getAsJsonObject();
            var keys = new TreeSet<>(before.keySet());
            keys.addAll(after.keySet());
            keys.forEach(k -> diff(before.get(k), after.get(k), path + "/" + k, changed));
        } else {
            changed.add(path);
        }
    }
}
