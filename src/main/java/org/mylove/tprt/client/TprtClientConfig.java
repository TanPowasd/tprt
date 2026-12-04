package org.mylove.tprt.client;

import net.minecraftforge.common.ForgeConfigSpec;

/**
 * Client-side preferences for TPRT (stored in config/tprt-client.toml).
 */
public final class TprtClientConfig {

    public static final ForgeConfigSpec SPEC;

    public static final ForgeConfigSpec.BooleanValue SHOW_SAKURA_TINKER_GUIDE;
    public static final ForgeConfigSpec.ConfigValue<String> SAKURA_LIBRARY_URL;
    public static final ForgeConfigSpec.ConfigValue<String> SAKURA_TINKER_CORE_URL;
    public static final ForgeConfigSpec.ConfigValue<String> SAKURA_TINKER_MATERIALS_URL;
    public static final ForgeConfigSpec.ConfigValue<String> SAKURA_TINKER_TOOLS_URL;

    public static final String DEFAULT_SAKURA_LIBRARY_URL = "https://www.curseforge.com/minecraft/mc-mods/sakura-library";
    public static final String DEFAULT_SAKURA_CORE_URL = "https://www.curseforge.com/minecraft/mc-mods/sakuratinker-core";
    public static final String DEFAULT_SAKURA_MATERIALS_URL = "https://www.curseforge.com/minecraft/mc-mods/sakuratinker-materials";
    public static final String DEFAULT_SAKURA_TOOLS_URL = "https://www.curseforge.com/minecraft/mc-mods/sakuratinker-tools";

    static {
        ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();

        b.push("sakuraTinkerGuide");
        SHOW_SAKURA_TINKER_GUIDE = b
                .comment("Show a one-time TitleScreen guide when any optional SakuraTinker suite mod is missing. TPRT does NOT auto-download or auto-enable external mods.")
                .define("showSakuraTinkerGuide", true);
        SAKURA_LIBRARY_URL = b
                .comment("CurseForge or info page URL for sakura_library.")
                .define("sakuraLibraryUrl", DEFAULT_SAKURA_LIBRARY_URL);
        SAKURA_TINKER_CORE_URL = b
                .comment("CurseForge or info page URL for sakuratinker (SakuraTinker-Core).")
                .define("sakuraTinkerCoreUrl", DEFAULT_SAKURA_CORE_URL);
        SAKURA_TINKER_MATERIALS_URL = b
                .comment("CurseForge or info page URL for sakuratinker_materials (SakuraTinker-Materials).")
                .define("sakuraTinkerMaterialsUrl", DEFAULT_SAKURA_MATERIALS_URL);
        SAKURA_TINKER_TOOLS_URL = b
                .comment("CurseForge or info page URL for sakuratinker_tools (SakuraTinker-Tools).")
                .define("sakuraTinkerToolsUrl", DEFAULT_SAKURA_TOOLS_URL);
        b.pop();

        SPEC = b.build();
    }

    private TprtClientConfig() {
    }

    public static boolean shouldShowSakuraGuide() {
        return !SPEC.isLoaded() || SHOW_SAKURA_TINKER_GUIDE.get();
    }

    public static void setShowSakuraGuide(boolean enabled) {
        if (SPEC.isLoaded()) {
            SHOW_SAKURA_TINKER_GUIDE.set(enabled);
            SPEC.save();
        }
    }

    public static String getModuleUrl(String modId, String fallbackUrl) {
        if (!SPEC.isLoaded()) {
            return fallbackUrl;
        }
        String configured = switch (modId) {
            case "sakura_library" -> SAKURA_LIBRARY_URL.get();
            case "sakuratinker" -> SAKURA_TINKER_CORE_URL.get();
            case "sakuratinker_materials" -> SAKURA_TINKER_MATERIALS_URL.get();
            case "sakuratinker_tools" -> SAKURA_TINKER_TOOLS_URL.get();
            default -> fallbackUrl;
        };
        return (configured == null || configured.isBlank()) ? fallbackUrl : configured.trim();
    }
}
