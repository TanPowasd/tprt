package org.mylove.tprt.client;

import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import org.mylove.tprt.Tprt;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Pure detection + TitleScreen trigger for the CurseForge-compliant SakuraTinker guide screen.
 * Checks whether any of the 4 optional SakuraTinker suite modules is missing on first TitleScreen entry,
 * without ever downloading or altering external JARs automatically.
 */
public final class SakuraTinkerGuideHelper {

    public record ModuleInfo(String modId, String titleKey, String hintKey, String defaultUrl) {
    }

    public record ModuleStatus(ModuleInfo info, boolean loaded, String resolvedUrl) {
    }

    public static final List<ModuleInfo> MODULES = List.of(
            new ModuleInfo(
                    "sakura_library",
                    "gui.tprt.sakura_guide.mod.sakura_library.name",
                    "gui.tprt.sakura_guide.mod.sakura_library.hint",
                    TprtClientConfig.DEFAULT_SAKURA_LIBRARY_URL
            ),
            new ModuleInfo(
                    "sakuratinker",
                    "gui.tprt.sakura_guide.mod.sakuratinker.name",
                    "gui.tprt.sakura_guide.mod.sakuratinker.hint",
                    TprtClientConfig.DEFAULT_SAKURA_CORE_URL
            ),
            new ModuleInfo(
                    "sakuratinker_materials",
                    "gui.tprt.sakura_guide.mod.sakuratinker_materials.name",
                    "gui.tprt.sakura_guide.mod.sakuratinker_materials.hint",
                    TprtClientConfig.DEFAULT_SAKURA_MATERIALS_URL
            ),
            new ModuleInfo(
                    "sakuratinker_tools",
                    "gui.tprt.sakura_guide.mod.sakuratinker_tools.name",
                    "gui.tprt.sakura_guide.mod.sakuratinker_tools.hint",
                    TprtClientConfig.DEFAULT_SAKURA_TOOLS_URL
            )
    );

    private static boolean promptedThisSession = false;

    private SakuraTinkerGuideHelper() {
    }

    public static List<ModuleStatus> inspectModules() {
        return inspectModules(
                id -> ModList.get().isLoaded(id),
                info -> TprtClientConfig.getModuleUrl(info.modId(), info.defaultUrl())
        );
    }

    public static List<ModuleStatus> inspectModules(
            Predicate<String> loadedPredicate,
            Function<ModuleInfo, String> urlResolver
    ) {
        List<ModuleStatus> result = new ArrayList<>(MODULES.size());
        for (ModuleInfo info : MODULES) {
            boolean loaded = loadedPredicate.test(info.modId());
            String url = urlResolver.apply(info);
            if (url == null || url.isBlank()) {
                url = info.defaultUrl();
            }
            result.add(new ModuleStatus(info, loaded, url.trim()));
        }
        return List.copyOf(result);
    }

    public static boolean hasMissingModule(List<ModuleStatus> statuses) {
        for (ModuleStatus status : statuses) {
            if (!status.loaded()) {
                return true;
            }
        }
        return false;
    }

    public static int countMissingModules(List<ModuleStatus> statuses) {
        int missing = 0;
        for (ModuleStatus status : statuses) {
            if (!status.loaded()) {
                missing++;
            }
        }
        return missing;
    }

    public static boolean shouldOpenGuideOnTitleScreen(
            boolean alreadyPromptedThisSession,
            boolean configEnabled,
            List<ModuleStatus> statuses
    ) {
        return !alreadyPromptedThisSession && configEnabled && hasMissingModule(statuses);
    }

    @Mod.EventBusSubscriber(modid = Tprt.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
    public static final class ClientEvents {
        private ClientEvents() {
        }

        @SubscribeEvent
        public static void onScreenOpening(ScreenEvent.Opening event) {
            if (promptedThisSession) {
                return;
            }
            if (Boolean.getBoolean("tprt.runLiveSelfTest")) {
                return;
            }
            if (!(event.getNewScreen() instanceof TitleScreen titleScreen)) {
                return;
            }
            if (event.getCurrentScreen() instanceof SakuraTinkerGuideScreen) {
                return;
            }
            List<ModuleStatus> statuses = inspectModules();
            if (!shouldOpenGuideOnTitleScreen(promptedThisSession, TprtClientConfig.shouldShowSakuraGuide(), statuses)) {
                return;
            }
            promptedThisSession = true;
            event.setNewScreen(new SakuraTinkerGuideScreen(titleScreen, statuses));
        }
    }
}
