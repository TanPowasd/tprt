package org.mylove.tprt;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mylove.tprt.client.SakuraTinkerGuideHelper;
import org.mylove.tprt.client.SakuraTinkerGuideHelper.ModuleStatus;
import org.mylove.tprt.client.TprtClientConfig;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

public class SakuraTinkerGuideHelperTest {

    @Test
    @DisplayName("Detects all 4 split SakuraTinker modules and opens guide only when any module is missing")
    void testModuleInspectionAndTriggerRule() {
        assertEquals(4, SakuraTinkerGuideHelper.MODULES.size());

        List<ModuleStatus> noneLoaded = SakuraTinkerGuideHelper.inspectModules(
                Set.<String>of()::contains,
                info -> info.defaultUrl()
        );
        assertEquals(4, SakuraTinkerGuideHelper.countMissingModules(noneLoaded));
        assertTrue(SakuraTinkerGuideHelper.hasMissingModule(noneLoaded));
        assertTrue(SakuraTinkerGuideHelper.shouldOpenGuideOnTitleScreen(false, true, noneLoaded));

        List<ModuleStatus> partialLoaded = SakuraTinkerGuideHelper.inspectModules(
                Set.of("sakura_library", "sakuratinker", "sakuratinker_materials")::contains,
                info -> info.defaultUrl()
        );
        assertEquals(1, SakuraTinkerGuideHelper.countMissingModules(partialLoaded));
        assertTrue(SakuraTinkerGuideHelper.hasMissingModule(partialLoaded));
        assertTrue(SakuraTinkerGuideHelper.shouldOpenGuideOnTitleScreen(false, true, partialLoaded));
        assertFalse(SakuraTinkerGuideHelper.shouldOpenGuideOnTitleScreen(true, true, partialLoaded));
        assertFalse(SakuraTinkerGuideHelper.shouldOpenGuideOnTitleScreen(false, false, partialLoaded));

        List<ModuleStatus> allLoaded = SakuraTinkerGuideHelper.inspectModules(
                Set.of("sakura_library", "sakuratinker", "sakuratinker_materials", "sakuratinker_tools")::contains,
                info -> info.defaultUrl()
        );
        assertEquals(0, SakuraTinkerGuideHelper.countMissingModules(allLoaded));
        assertFalse(SakuraTinkerGuideHelper.hasMissingModule(allLoaded));
        assertFalse(SakuraTinkerGuideHelper.shouldOpenGuideOnTitleScreen(false, true, allLoaded));
    }

    @Test
    @DisplayName("Default CurseForge URLs, mods.toml optional entries, and lang translations are present and valid")
    void testMetadataAndLocalizationsComplete() throws Exception {
        assertTrue(TprtClientConfig.DEFAULT_SAKURA_LIBRARY_URL.startsWith("https://www.curseforge.com/minecraft/mc-mods/"));
        assertTrue(TprtClientConfig.DEFAULT_SAKURA_CORE_URL.startsWith("https://www.curseforge.com/minecraft/mc-mods/"));
        assertTrue(TprtClientConfig.DEFAULT_SAKURA_MATERIALS_URL.startsWith("https://www.curseforge.com/minecraft/mc-mods/"));
        assertTrue(TprtClientConfig.DEFAULT_SAKURA_TOOLS_URL.startsWith("https://www.curseforge.com/minecraft/mc-mods/"));

        String modsToml = Files.readString(Path.of("src/main/resources/META-INF/mods.toml"), StandardCharsets.UTF_8);
        for (String id : List.of("sakura_library", "sakuratinker", "sakuratinker_materials", "sakuratinker_tools")) {
            assertTrue(modsToml.contains("modId=\"" + id + "\""), "Missing optional dependency in mods.toml: " + id);
        }

        List<String> requiredKeys = List.of(
                "gui.tprt.sakura_guide.title",
                "gui.tprt.sakura_guide.subtitle",
                "gui.tprt.sakura_guide.note",
                "gui.tprt.sakura_guide.status.loaded",
                "gui.tprt.sakura_guide.status.missing",
                "gui.tprt.sakura_guide.btn.open_page",
                "gui.tprt.sakura_guide.btn.installed",
                "gui.tprt.sakura_guide.btn.open_all_missing",
                "gui.tprt.sakura_guide.btn.skip",
                "gui.tprt.sakura_guide.btn.dont_show_again",
                "gui.tprt.sakura_guide.confirm_all.title",
                "gui.tprt.sakura_guide.confirm_all.body",
                "gui.tprt.sakura_guide.confirm_all.yes"
        );
        for (String langFile : List.of("zh_cn.json", "en_us.json")) {
            String raw = Files.readString(Path.of("src/main/resources/assets/tprt/lang/" + langFile), StandardCharsets.UTF_8);
            JsonObject obj = JsonParser.parseString(raw).getAsJsonObject();
            for (String key : requiredKeys) {
                assertTrue(obj.has(key), "Missing translation key " + key + " in " + langFile);
            }
            for (var mod : SakuraTinkerGuideHelper.MODULES) {
                assertTrue(obj.has(mod.titleKey()), "Missing title key " + mod.titleKey() + " in " + langFile);
                assertTrue(obj.has(mod.hintKey()), "Missing hint key " + mod.hintKey() + " in " + langFile);
            }
        }
    }
}
