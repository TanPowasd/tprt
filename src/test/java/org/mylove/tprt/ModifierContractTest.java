package org.mylove.tprt;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonParser;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;
import org.mylove.tprt.common.modifier.TprtAllInOneModifier;
import org.mylove.tprt.compat.IronsSpellBooks.hooks.TprtIssHooks;
import org.mylove.tprt.hooks.curio.TprtCurioHooks;
import slimeknights.tconstruct.library.module.ModuleHook;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/** All direct registrations, including optional signatures, without loading a Minecraft world. */
class ModifierContractTest {
    @Test void everyRegisteredClassResolvesTheSameHookPlan() throws Exception {
        var gson = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
        var catalog = JsonParser.parseString(Files.readString(Path.of("tools/p0/contracts.json")))
                .getAsJsonObject().getAsJsonObject("modifiers");
        var available = new ArrayList<>(TprtAllInOneModifierTest.discoverClasspathHookInterfaces());
        for (var owner : List.of(TprtCurioHooks.class, TprtIssHooks.class)) {
            for (var hook : owner.getDeclaredClasses()) {
                if (hook.isInterface()) {
                    hook.getDeclaredMethods(); // no silent skip for missing optional types
                    available.add(new ModuleHook<>(ResourceLocation.fromNamespaceAndPath("scan",
                            hook.getSimpleName().toLowerCase(Locale.ROOT)), hook, null));
                }
            }
        }
        var plans = new TreeMap<String, List<String>>();
        for (var entry : catalog.entrySet()) {
            String id = entry.getKey();
            var info = entry.getValue().getAsJsonObject();
            if (!info.has("java")) continue;
            if ("breaking_through".equals(id)) {
                assertEquals("slimeknights.tconstruct.library.modifiers.Modifier", info.get("java").getAsString());
                plans.put(id, List.of("marker"));
                continue;
            }
            String cls = "org.mylove.tprt." + info.get("source").getAsString()
                    .replace(".java", "").replace('/', '.');
            var target = Class.forName(cls, false, getClass().getClassLoader());
            assertTrue(TprtAllInOneModifier.class.isAssignableFrom(target), id);
            var output = new ArrayList<String>();
            for (var plan : TprtAllInOneModifier.planHooksForClass(target, available)) {
                String name = plan.hookInterface().getName();
                if (plan.directImplement()) output.add(name + " [direct]");
                else plan.methodBindings().forEach((api, impl) ->
                        output.add(name + "." + api.getName() + org.objectweb.asm.Type.getMethodDescriptor(api)
                                + " -> " + impl.getName()));
            }
            Collections.sort(output);
            plans.put(id, output);
        }
        assertEquals(116, plans.size());
        var actual = gson.toJsonTree(plans).getAsJsonObject();
        Path report = Path.of("build/p0/hooks.json");
        Files.createDirectories(report.getParent());
        Files.writeString(report, gson.toJson(actual) + "\n");
        var ref = JsonParser.parseString(Files.readString(Path.of("tools/p0/hooks.json"))).getAsJsonObject();
        assertEquals(ref.keySet(), actual.keySet());
        for (String id : ref.keySet()) assertEquals(ref.get(id), actual.get(id), "Hook plan: tprt:" + id);
    }
}
