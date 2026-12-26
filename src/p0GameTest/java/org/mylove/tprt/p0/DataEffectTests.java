package org.mylove.tprt.p0;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.registries.ForgeRegistries;
import org.mylove.tprt.Tprt;
import org.mylove.tprt.common.modifier.modifierModule.TprtMultiCurioAttributeModule;
import org.mylove.tprt.hooks.curio.TprtCurioHooks;
import org.mylove.tprt.registries.item.ItemsRegistry;
import slimeknights.tconstruct.library.modifiers.ModifierEntry;
import slimeknights.tconstruct.library.modifiers.ModifierId;
import slimeknights.tconstruct.library.modifiers.ModifierManager;
import slimeknights.tconstruct.library.modifiers.modules.build.StatBoostModule;
import slimeknights.tconstruct.library.tools.stat.ModifierStatsBuilder;
import slimeknights.tconstruct.library.tools.stat.ToolStats;
import top.theillusivec4.curios.api.SlotContext;

import java.io.IOException;
import java.util.*;

@GameTestHolder("tprt")
@PrefixGameTestTemplate(false)
public class DataEffectTests {
    private static JsonObject module(GameTestHelper h, String name, String type) throws IOException {
        var id = Tprt.getResource("tinkering/modifiers/" + name + ".json");
        var resource = h.getLevel().getServer().getResourceManager().getResource(id);
        if (resource.isEmpty()) return null;
        try (var reader = resource.get().openAsReader()) {
            var modules = JsonParser.parseReader(reader).getAsJsonObject().getAsJsonArray("modules");
            if (modules != null) {
                for (var element : modules) {
                    if (type.equals(element.getAsJsonObject().get("type").getAsString())) return element.getAsJsonObject();
                }
            }
        }
        return null;
    }

    @GameTest(template = "p0")
    public static void activeCurioModifiers(GameTestHelper h) throws IOException {
        var tool = LiveContracts.weapon(ItemsRegistry.anchor_sword.get());
        var player = h.makeMockPlayer();
        int checked = 0;
        for (var modifier : ModifierManager.INSTANCE.getAllValues().filter(m -> m.getId().getNamespace().equals("tprt")).toList()) {
            var key = modifier.getId().getPath();
            var m = module(h, key, "tprt:multi_curio_attribute");
            if (m == null) continue;
            checked++;
            var expected = m.getAsJsonArray("attributes");
            Set<UUID> ids = new HashSet<>();
            for (int level : new int[]{1, 3}) {
                var entry = new ModifierEntry(modifier, level);
                for (int slot : new int[]{0, 1}) {
                    var results = new ArrayList<AttributeModifier>();
                    var attributes = new ArrayList<ResourceLocation>();
                    var hook = entry.getHook(TprtCurioHooks.CURIO_ATTRIBUTE);
                    hook.modifyCurioAttribute(tool, entry, new SlotContext("charm", player, slot, false, true),
                            new UUID(0, slot), (attr, value) -> {
                                attributes.add(ForgeRegistries.ATTRIBUTES.getKey(attr));
                                results.add(value);
                            });
                    h.assertTrue(results.size() == expected.size(), key + ": attribute count");
                    for (int i = 0; i < results.size(); i++) {
                        var row = expected.get(i).getAsJsonObject();
                        var value = results.get(i);
                        h.assertTrue(attributes.get(i).toString().equals(row.get("attribute").getAsString())
                                && value.getName().equals(m.get("name").getAsString())
                                && value.getAmount() == (double)(row.get("value").getAsFloat() * level)
                                && value.getOperation().name().equalsIgnoreCase(row.get("operation").getAsString()), key + ": attribute " + i);
                        h.assertTrue(level == 1 ? ids.add(value.getId()) : ids.contains(value.getId()), key + ": slot UUID");
                    }
                    hook.modifyCurioAttribute(tool, entry, new SlotContext("charm", player, slot, true, true),
                            new UUID(0, slot), (attr, value) -> h.fail(key + " applied in a cosmetic slot"));
                }
            }
        }
        h.assertTrue(checked == (Boolean.getBoolean("tprt.p0.extended") ? 34 : 12), "active attribute modules " + checked);
        h.succeed();
    }

    // These two optional registries are absent in this profile. Reuse the real JSON and
    // module loaders with a registered numeric stat/attribute in a private in-memory copy.
    // No fake mod, mod-loaded flag, production registration or data pack is added.
    @GameTest(template = "p0")
    public static void isolatedOptionalValues(GameTestHelper h) throws IOException {
        var aqua = module(h, "aqua_attr", "tprt:multi_curio_attribute");
        var soul = module(h, "soul_convergence", "tconstruct:stat_boost");
        var attr = aqua.getAsJsonArray("attributes").get(0).getAsJsonObject();
        h.assertTrue("traveloptics:aqua_spell_power".equals(attr.get("attribute").getAsString()), "aqua binding");
        h.assertTrue("sakuratinker:soul_power".equals(soul.get("stat").getAsString()), "soul binding");
        attr.addProperty("attribute", "minecraft:generic.luck");
        soul.addProperty("stat", "tconstruct:attack_damage");
        var bonus = TprtMultiCurioAttributeModule.LOADER.deserialize(aqua);
        var boost = StatBoostModule.LOADER.deserialize(soul);
        var tool = LiveContracts.weapon(ItemsRegistry.anchor_sword.get());
        var context = new SlotContext("charm", h.makeMockPlayer(), 0, false, true);
        for (int level : new int[]{1, 2, 5}) {
            var entry = new ModifierEntry(new ModifierId("tprt", "lance_charge"), level);
            var received = new ArrayList<AttributeModifier>();
            bonus.modifyCurioAttribute(tool, entry, context, new UUID(0, 0), (a, b) -> received.add(b));
            h.assertTrue(received.size() == 1 && received.get(0).getOperation() == AttributeModifier.Operation.MULTIPLY_TOTAL
                    && received.get(0).getAmount() == (double)(.1f * level), "aqua scaling " + level);
            var builder = ModifierStatsBuilder.builder();
            ToolStats.ATTACK_DAMAGE.add(builder, 10);
            boost.addToolStats(tool, entry, builder);
            float result = builder.build().get(ToolStats.ATTACK_DAMAGE);
            h.assertTrue(Math.abs(result - (10 + .8f * level)) < .0001, "soul scaling " + level + " got " + result);
        }
        h.succeed();
    }
}
