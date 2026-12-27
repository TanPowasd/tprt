package org.mylove.tprt.p0;

import com.google.gson.Gson;
import com.google.gson.JsonParser;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestRegistry;
import net.minecraft.gametest.framework.TestFunction;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import slimeknights.tconstruct.library.modifiers.ModifierManager;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** A route is evidence only together with the successful completion of the entire required suite. */
@GameTestHolder("tprt")
@PrefixGameTestTemplate(false)
public class ScenarioIndexTests {
    @GameTest(template = "p0", batch = "p6-routes")
    public static void everyLoadedIdHasRequiredScenarios(GameTestHelper h) throws Exception {
        var expectedWorld = System.getProperty("tprt.p6.worldDirectory");
        if (expectedWorld != null) {
            var root = h.getLevel().getServer().getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT);
            h.assertTrue(root.toRealPath().equals(Path.of(expectedWorld).toRealPath()), "reused test world");
        }
        var active = new TreeSet<String>();
        ModifierManager.INSTANCE.getAllValues().forEach(m -> {
            if (m.getId().getNamespace().equals("tprt")) active.add(m.getId().getPath());
        });
        var registered = GameTestRegistry.getAllTestFunctions().stream().filter(TestFunction::isRequired)
                .map(TestFunction::getTestName).map(s -> s.toLowerCase(Locale.ROOT)).toList();
        var evidence = new TreeMap<String, List<String>>();
        var isolated = Set.of("aqua_attr", "soul_convergence");
        var titles = Set.of("dawn", "enchantment", "phantom_hurl");
        var methods = new TreeSet<String>();
        try (var input = ScenarioIndexTests.class.getResourceAsStream("/p6/scenarios.json")) {
            var reference = JsonParser.parseReader(new InputStreamReader(Objects.requireNonNull(input),
                    StandardCharsets.UTF_8)).getAsJsonObject();
            h.assertTrue(reference.size() == 214 && reference.keySet().containsAll(active), "P6 route set");
            for (String id : reference.keySet()) {
                var row = reference.getAsJsonObject(id);
                var tests = row.getAsJsonArray("tests");
                h.assertTrue(tests.isEmpty() == titles.contains(id), "empty route " + id);
                if (!active.contains(id) && !isolated.contains(id)) continue;
                var names = new ArrayList<String>();
                for (var symbol : tests) {
                    String label = symbol.getAsString();
                    String name = label.substring(label.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
                    long count = registered.stream().filter(s -> s.equals(name) || s.endsWith("." + name)
                            || s.endsWith(":" + name)).count();
                    h.assertTrue(count == 1, "Missing or ambiguous required GameTest " + id + " / " + label);
                    names.add(label);
                    methods.add(label);
                }
                evidence.put(id, names);
            }
        }
        var base = Path.of(System.getProperty("tprt.p0.report"));
        var report = base.resolveSibling(base.getFileName().toString().replace(".json", "-actions.json"));
        Files.writeString(report, new Gson().toJson(Map.of("active", active, "isolated", new TreeSet<>(isolated),
                "evidence", evidence, "tagged", Boolean.getBoolean("tprt.p6.charmTag"))) + "\n");
        System.out.println("[P6 scenarios] active=" + active.size() + " methods=" + methods.size());
        h.succeed();
    }
}
