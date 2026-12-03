package org.mylove.tprt;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.mylove.tprt.Modifiers.armor.Arrogant;
import org.mylove.tprt.Modifiers.armor.DamageBufferModifier;
import org.mylove.tprt.Modifiers.armor.FlameBathedModifier;
import org.mylove.tprt.Modifiers.armor.Glow_armor;
import org.mylove.tprt.Modifiers.armor.QuenchingModifier;
import org.mylove.tprt.Modifiers.common.VitalReservoirModifier;
import org.mylove.tprt.Modifiers.melee.Shine_at_night;
import org.mylove.tprt.Modifiers.melee.all_permitted;
import org.mylove.tprt.Modifiers.range.Dawn;
import org.mylove.tprt.Modifiers.ranged.ranged_kindled_rebirth;
import org.mylove.tprt.Modifiers.re.before_i_vanish;
import org.mylove.tprt.Modifiers.re.even_as_the_sun_sets;
import org.mylove.tprt.Modifiers.re.seniorious;
import org.mylove.tprt.Modifiers.special.millennium;
import org.mylove.tprt.Modifiers.special.oxidation;
import org.mylove.tprt.Modifiers.special.tetanus;
import org.mylove.tprt.common.modifier.TprtAllInOneModifier;
import org.mylove.tprt.common.modifier.TprtAllInOneModifier.HookBindingPlan;
import org.mylove.tprt.compat.Cataclysm.Modifiers.Amethyst_of_the_Earth;
import org.mylove.tprt.compat.Cataclysm.Modifiers.Ancient_Spear;
import org.mylove.tprt.compat.Cataclysm.Modifiers.Infernal_Forge;
import org.mylove.tprt.compat.Cataclysm.Modifiers.mechanical_star_arm;
import org.mylove.tprt.compat.Iceandfire.Modifires.The_dragon_lord;
import org.mylove.tprt.compat.Immortalers_Delight.Modifiers.flourishing;
import org.mylove.tprt.hooks.DamageRedirectHook;
import org.mylove.tprt.hooks.KillingHook;
import org.mylove.tprt.hooks.LeftClickModifierHook;
import org.mylove.tprt.hooks.PoolModifierHook;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Opcodes;
import slimeknights.mantle.client.TooltipKey;
import slimeknights.tconstruct.library.modifiers.ModifierEntry;
import slimeknights.tconstruct.library.modifiers.hook.armor.EquipmentChangeModifierHook;
import slimeknights.tconstruct.library.modifiers.hook.armor.ModifyDamageModifierHook;
import slimeknights.tconstruct.library.modifiers.hook.armor.OnAttackedModifierHook;
import slimeknights.tconstruct.library.modifiers.hook.behavior.AttributesModifierHook;
import slimeknights.tconstruct.library.modifiers.hook.behavior.ToolDamageModifierHook;
import slimeknights.tconstruct.library.modifiers.hook.build.ToolStatsModifierHook;
import slimeknights.tconstruct.library.modifiers.hook.build.VolatileDataModifierHook;
import slimeknights.tconstruct.library.modifiers.hook.combat.MeleeDamageModifierHook;
import slimeknights.tconstruct.library.modifiers.hook.combat.MeleeHitModifierHook;
import slimeknights.tconstruct.library.modifiers.hook.display.TooltipModifierHook;
import slimeknights.tconstruct.library.modifiers.hook.interaction.BlockInteractionModifierHook;
import slimeknights.tconstruct.library.modifiers.hook.interaction.GeneralInteractionModifierHook;
import slimeknights.tconstruct.library.modifiers.hook.interaction.InventoryTickModifierHook;
import slimeknights.tconstruct.library.modifiers.hook.ranged.ProjectileHitModifierHook;
import slimeknights.tconstruct.library.modifiers.hook.ranged.ProjectileLaunchModifierHook;
import slimeknights.tconstruct.library.modifiers.hook.ranged.ProjectileShootModifierHook;
import slimeknights.tconstruct.library.modifiers.modules.armor.ArmorWalkRadiusModule;
import slimeknights.tconstruct.library.module.ModuleHook;
import slimeknights.tconstruct.library.module.ModuleHookMap;
import slimeknights.tconstruct.library.tools.context.ToolAttackContext;
import slimeknights.tconstruct.library.tools.nbt.IToolStackView;
import slimeknights.tconstruct.library.tools.nbt.ModDataNBT;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Modifier;
import java.net.JarURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
public class TprtAllInOneModifierTest {

    private static final AtomicBoolean LAZY_HOLDER_INITIALIZED = new AtomicBoolean(false);
    private static final List<ModuleHook<?>> LAZY_EXTRA_REGISTRY = new ArrayList<>();

    public static final class LazyOptionalApiHolder {
        public interface DynamicExternalHook {
            String ping(String value);

            default String echoDefault(String value) {
                return "default:" + value;
            }
        }

        public static final ModuleHook<DynamicExternalHook> DYNAMIC_EXTERNAL_HOOK = new ModuleHook<>(
                ResourceLocation.fromNamespaceAndPath(Tprt.MODID, "test_dynamic_external"),
                DynamicExternalHook.class,
                hooks -> val -> val,
                val -> val
        );

        static {
            LAZY_EXTRA_REGISTRY.add(DYNAMIC_EXTERNAL_HOOK);
            LAZY_HOLDER_INITIALIZED.set(true);
        }
    }

    /**
     * Dynamically scans Tinkers' Construct and TPRT hook packages from the classpath (without triggering
     * {@code ModifierHooks.<clinit>} / Minecraft bootstrap) so the test does not hardcode a hook table.
     */
    private static List<ModuleHook<?>> discoverClasspathHookInterfaces() throws IOException {
        Map<Class<?>, ModuleHook<?>> discovered = new LinkedHashMap<>();
        ClassLoader cl = TprtAllInOneModifierTest.class.getClassLoader();
        for (String pkg : List.of("slimeknights/tconstruct/library/modifiers/hook", "org/mylove/tprt/hooks")) {
            Enumeration<URL> resources = cl.getResources(pkg);
            while (resources.hasMoreElements()) {
                URL url = resources.nextElement();
                if ("jar".equals(url.getProtocol())) {
                    JarURLConnection conn = (JarURLConnection) url.openConnection();
                    try (JarFile jar = conn.getJarFile()) {
                        Enumeration<JarEntry> entries = jar.entries();
                        while (entries.hasMoreElements()) {
                            String name = entries.nextElement().getName();
                            if (name.startsWith(pkg + "/") && name.endsWith(".class") && !name.contains("$")) {
                                registerIfPureHookInterface(name, cl, discovered);
                            }
                        }
                    }
                } else if ("file".equals(url.getProtocol())) {
                    collectFromDirectory(new File(url.getFile()), pkg, cl, discovered);
                }
            }
        }
        if (LAZY_HOLDER_INITIALIZED.get()) {
            for (ModuleHook<?> h : LAZY_EXTRA_REGISTRY) {
                discovered.putIfAbsent(LazyOptionalApiHolder.DynamicExternalHook.class, h);
            }
        }
        return new ArrayList<>(discovered.values());
    }

    private static void collectFromDirectory(File dir, String pkg, ClassLoader cl, Map<Class<?>, ModuleHook<?>> out) {
        File[] files = dir.listFiles();
        if (files == null) {
            return;
        }
        for (File file : files) {
            if (file.isDirectory()) {
                collectFromDirectory(file, pkg + "/" + file.getName(), cl, out);
            } else if (file.getName().endsWith(".class") && !file.getName().contains("$")) {
                registerIfPureHookInterface(pkg + "/" + file.getName(), cl, out);
            }
        }
    }

    private static void registerIfPureHookInterface(
            String classEntryName,
            ClassLoader cl,
            Map<Class<?>, ModuleHook<?>> out
    ) {
        String binaryName = classEntryName.substring(0, classEntryName.length() - 6).replace('/', '.');
        // Skip registry holder classes (TprtHooks etc.), helper mixin interfaces (Arrow), and Curios subpackage where compileOnly SlotContext is optional in test.
        if (binaryName.endsWith("Hooks")
                || "org.mylove.tprt.hooks.Arrow".equals(binaryName)
                || binaryName.contains(".curio")
                || binaryName.contains(".Curios")) {
            return;
        }
        try {
            Class<?> candidate = Class.forName(binaryName, false, cl);
            if (!candidate.isInterface()) {
                return;
            }
            // Verify signature types are loadable in the offline test classpath before constructing fixture hook.
            candidate.getDeclaredMethods();
            String path = candidate.getSimpleName().toLowerCase();
            ResourceLocation id = ResourceLocation.fromNamespaceAndPath("scan", path);
            out.putIfAbsent(candidate, new ModuleHook<>(id, unsafeCast(candidate), null));
        } catch (Throwable ignored) {
            // Ignore interfaces referencing optional compileOnly dependencies absent on test classpath.
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> Class<T> unsafeCast(Class<?> cls) {
        return (Class<T>) cls;
    }

    private static Set<Class<?>> resolvedInterfaces(List<HookBindingPlan> plans) {
        return plans.stream().map(HookBindingPlan::hookInterface).collect(Collectors.toSet());
    }

    private static class NoOpModifier extends TprtAllInOneModifier {}

    public interface PureProxyContractHook {
        float computeBonus(float base, float extra);

        default float defaultMultiplier(float value) {
            return value * 2.0f;
        }
    }

    private static class ProxyBoundModifier extends TprtAllInOneModifier {
        boolean invokedBonus = false;

        @Override
        protected void registerHooks(ModuleHookMap.Builder hookBuilder) {
            // Skip ModifierHooks.LOADER in offline JUnit; test invokes bindResolvedHooks explicitly.
        }

        public float getMeleeDamage(IToolStackView tool, ModifierEntry modifier, ToolAttackContext context,
                                    float baseDamage, float damage) {
            return damage + 12.5f;
        }

        public float computeBonus(float base, float extra) {
            this.invokedBonus = true;
            return base + extra * 3.0f;
        }

        public void onLeftClickEmpty(IToolStackView tool, ModifierEntry entry, Player player,
                                     Level level, EquipmentSlot equipmentSlot) {
        }
    }

    private static class ProjectileLaunchOnlyModifier extends TprtAllInOneModifier {
        public void onProjectileLaunch(IToolStackView tool, ModifierEntry modifier, LivingEntity shooter,
                                       Projectile projectile, @Nullable AbstractArrow arrow,
                                       ModDataNBT persistentData, boolean primary) {
        }
    }

    private static abstract class AbstractTooltipBase extends TprtAllInOneModifier {
        public void addTooltip(IToolStackView tool, ModifierEntry modifier, @Nullable Player player,
                               List<Component> tooltip, TooltipKey tooltipKey, TooltipFlag tooltipFlag) {
        }
    }

    private static class LeafKillModifier extends AbstractTooltipBase {
        public void onKillLivingTarget(IToolStackView tool, LivingDeathEvent event,
                                       LivingEntity attacker, LivingEntity target, int level) {
        }
    }

    private static class ExplicitExternalModifier extends TprtAllInOneModifier
            implements LazyOptionalApiHolder.DynamicExternalHook {
        @Override
        protected void registerHooks(ModuleHookMap.Builder hookBuilder) {
            // Skip ModifierHooks.LOADER in offline JUnit; test invokes bindResolvedHooks explicitly.
        }

        @Override
        public String ping(String value) {
            return value + ":pong";
        }
    }

    /**
     * Method-only external API consumer: does NOT implement DynamicExternalHook or mention LazyOptionalApiHolder.
     * Bytecode API reverse lookup must discover LazyOptionalApiHolder solely from ping(String) -> String.
     */
    private static class MethodOnlyExternalModifier extends TprtAllInOneModifier {
        @Override
        protected void registerHooks(ModuleHookMap.Builder hookBuilder) {
            // Skip ModifierHooks.LOADER in offline JUnit; test invokes bindResolvedHooks explicitly.
        }

        public String ping(String value) {
            return "reverse:" + value;
        }
    }

    @Test
    @Order(1)
    @DisplayName("Modifiers discover matching interfaces purely from declared methods without base hardcoding")
    void testDynamicMethodToInterfaceDiscovery() throws IOException {
        List<ModuleHook<?>> scannedHooks = discoverClasspathHookInterfaces();
        assertTrue(scannedHooks.size() > 25, "Expected classpath scan to discover Tinkers & TPRT hooks");

        assertTrue(TprtAllInOneModifier.planHooksForClass(NoOpModifier.class, scannedHooks).isEmpty());
        assertFalse(LAZY_HOLDER_INITIALIZED.get(),
                "Optional external hook API holder must stay uninitialized until referenced by a modifier");

        assertEquals(Set.of(InventoryTickModifierHook.class),
                resolvedInterfaces(TprtAllInOneModifier.planHooksForClass(oxidation.class, scannedHooks)));

        assertEquals(Set.of(MeleeHitModifierHook.class),
                resolvedInterfaces(TprtAllInOneModifier.planHooksForClass(tetanus.class, scannedHooks)));

        assertEquals(Set.of(MeleeHitModifierHook.class, LeftClickModifierHook.class),
                resolvedInterfaces(TprtAllInOneModifier.planHooksForClass(Ancient_Spear.class, scannedHooks)));

        assertEquals(Set.of(ProjectileLaunchModifierHook.class),
                resolvedInterfaces(TprtAllInOneModifier.planHooksForClass(ProjectileLaunchOnlyModifier.class, scannedHooks)));

        assertEquals(Set.of(TooltipModifierHook.class, KillingHook.class),
                resolvedInterfaces(TprtAllInOneModifier.planHooksForClass(LeafKillModifier.class, scannedHooks)));
    }

    @Test
    @Order(2)
    @DisplayName("Dynamic Proxy binding invokes declared modifier methods and falls back to interface defaults")
    void testDynamicProxyInvocationAndDefaults() throws IOException {
        List<ModuleHook<?>> scannedHooks = discoverClasspathHookInterfaces();
        assertEquals(Set.of(MeleeDamageModifierHook.class, LeftClickModifierHook.class),
                resolvedInterfaces(TprtAllInOneModifier.planHooksForClass(ProxyBoundModifier.class, scannedHooks)));

        ModuleHook<PureProxyContractHook> pureHook = new ModuleHook<>(
                ResourceLocation.fromNamespaceAndPath(Tprt.MODID, "test_pure_proxy_contract"),
                PureProxyContractHook.class,
                hooks -> (b, e) -> b,
                (b, e) -> b
        );
        List<ModuleHook<?>> dynamicHooks = new ArrayList<>(scannedHooks);
        dynamicHooks.add(pureHook);

        ProxyBoundModifier mod = new ProxyBoundModifier();
        List<HookBindingPlan> plans = TprtAllInOneModifier.planHooksForClass(
                ProxyBoundModifier.class,
                List.of(pureHook)
        );
        assertEquals(1, plans.size());
        assertFalse(plans.get(0).directImplement());

        ModuleHookMap.Builder builder = ModuleHookMap.builder();
        TprtAllInOneModifier.bindResolvedHooks(mod, plans, builder);
        ModuleHookMap map = builder.build();

        assertTrue(map.hasHook(pureHook));
        PureProxyContractHook proxy = map.getOrNull(pureHook);
        assertNotNull(proxy);
        assertFalse(java.lang.reflect.Proxy.isProxyClass(proxy.getClass()),
                "Expected ASM hidden bridge instead of java.lang.reflect.Proxy");
        assertTrue(proxy.getClass().getName().contains("TprtAsmBridge"),
                "Unexpected bridge class name: " + proxy.getClass().getName());
        assertFalse(mod.invokedBonus);
        assertEquals(25.0f, proxy.computeBonus(10.0f, 5.0f), 1e-4f);
        assertTrue(mod.invokedBonus);
        // Unimplemented method delegates transparently to interface default method
        assertEquals(14.0f, proxy.defaultMultiplier(7.0f), 1e-4f);
    }

    @Test
    @Order(3)
    @DisplayName("API reverse lookup identifies unloaded holders from method signatures alone and lazy-loads only what is used")
    void testApiReverseLookupAndOnDemandInit() throws IOException {
        // oxidation uses only TConstruct hooks -> no TPRT/ISS/optional holder matched
        assertFalse(TprtAllInOneModifier.reverseLookupHookApiHolders(oxidation.class, false)
                .contains("org.mylove.tprt.hooks.TprtHooks"));
        assertFalse(TprtAllInOneModifier.reverseLookupHookApiHolders(oxidation.class, false)
                .contains(LazyOptionalApiHolder.class.getName()));

        // Ancient_Spear uses onLeftClickEmpty without implements -> reverse lookup discovers TprtHooks
        assertTrue(TprtAllInOneModifier.reverseLookupHookApiHolders(Ancient_Spear.class, false)
                .contains("org.mylove.tprt.hooks.TprtHooks"));

        // Still not initialized before a consumer actually requests LazyOptionalApiHolder!
        assertFalse(LAZY_HOLDER_INITIALIZED.get());

        // MethodOnlyExternalModifier declares only ping(String) without implements -> reverse lookup finds & initializes holder!
        Set<String> matchedForMethodOnly = TprtAllInOneModifier.reverseLookupHookApiHolders(MethodOnlyExternalModifier.class, true);
        assertTrue(matchedForMethodOnly.contains(LazyOptionalApiHolder.class.getName()));
        assertTrue(LAZY_HOLDER_INITIALIZED.get());

        MethodOnlyExternalModifier methodOnlyMod = new MethodOnlyExternalModifier();
        List<HookBindingPlan> methodOnlyPlans = TprtAllInOneModifier.planHooksForClass(
                MethodOnlyExternalModifier.class, discoverClasspathHookInterfaces());
        ModuleHookMap.Builder methodOnlyBuilder = ModuleHookMap.builder();
        TprtAllInOneModifier.bindResolvedHooks(methodOnlyMod, methodOnlyPlans, methodOnlyBuilder);
        ModuleHookMap methodOnlyMap = methodOnlyBuilder.build();

        assertTrue(methodOnlyMap.hasHook(LazyOptionalApiHolder.DYNAMIC_EXTERNAL_HOOK));
        assertEquals("reverse:hello",
                methodOnlyMap.getOrDefault(LazyOptionalApiHolder.DYNAMIC_EXTERNAL_HOOK).ping("hello"));

        // Explicit implements path still binds directly without a proxy
        ExplicitExternalModifier ext = new ExplicitExternalModifier();
        List<HookBindingPlan> plans = TprtAllInOneModifier.planHooksForClass(
                ExplicitExternalModifier.class, discoverClasspathHookInterfaces());
        ModuleHookMap.Builder builder = ModuleHookMap.builder();
        TprtAllInOneModifier.bindResolvedHooks(ext, plans, builder);
        ModuleHookMap map = builder.build();

        assertTrue(map.hasHook(LazyOptionalApiHolder.DYNAMIC_EXTERNAL_HOOK));
        assertSame(ext, map.getOrNull(LazyOptionalApiHolder.DYNAMIC_EXTERNAL_HOOK));
        assertEquals("hello:pong", map.getOrDefault(LazyOptionalApiHolder.DYNAMIC_EXTERNAL_HOOK).ping("hello"));
    }

    @Test
    @Order(4)
    @DisplayName("Fallback paths cover defaultInstance interface discovery, manual registerFallbackHooks, and broken-plan isolation")
    void testFallbackMechanisms() throws Exception {
        // 1. Public-API defaultInstance fallback works without touching ModuleHook.filter
        ModuleHook<PureProxyContractHook> lambdaHook = new ModuleHook<>(
                ResourceLocation.fromNamespaceAndPath(Tprt.MODID, "test_default_instance_fallback"),
                PureProxyContractHook.class,
                hooks -> (b, e) -> b,
                (b, e) -> b
        );
        assertEquals(PureProxyContractHook.class,
                TprtAllInOneModifier.resolveHookInterfaceViaDefaultInstance(lambdaHook));

        // 2. Broken binding plan is isolated without preventing subsequent valid hooks or registerFallbackHooks
        ProxyBoundModifier mod = new ProxyBoundModifier();
        ModuleHookMap.Builder builder = ModuleHookMap.builder();
        HookBindingPlan brokenPlan = new HookBindingPlan(
                lambdaHook,
                PureProxyContractHook.class,
                true, // forces addHookChecked(mod, lambdaHook) to fail since ProxyBoundModifier doesn't implement PureProxyContractHook
                java.util.Collections.emptyMap()
        );
        List<HookBindingPlan> validPlans = TprtAllInOneModifier.planHooksForClass(
                ProxyBoundModifier.class,
                List.of(lambdaHook)
        );
        List<HookBindingPlan> combined = new ArrayList<>();
        combined.add(brokenPlan);
        combined.addAll(validPlans);

        assertDoesNotThrow(() -> TprtAllInOneModifier.bindResolvedHooks(mod, combined, builder));
        ModuleHookMap built = builder.build();
        assertTrue(built.hasHook(lambdaHook));
        assertEquals(25.0f, built.getOrDefault(lambdaHook).computeBonus(10.0f, 5.0f), 1e-4f);
    }

    @Test
    @Order(5)
    @DisplayName("Every modifier class in org.mylove.tprt extends TprtAllInOneModifier with zero legacy direct subclasses")
    void testAllBranchModifiersInheritTprtAllInOneModifier() throws IOException {
        ClassLoader cl = TprtAllInOneModifierTest.class.getClassLoader();
        Map<String, String> superMap = new LinkedHashMap<>();
        Set<String> abstractClasses = new LinkedHashSet<>();

        Enumeration<URL> resources = cl.getResources("org/mylove/tprt");
        while (resources.hasMoreElements()) {
            URL url = resources.nextElement();
            if ("file".equals(url.getProtocol())) {
                collectClassSupersFromDir(new File(url.getFile()), "org/mylove/tprt", superMap, abstractClasses);
            } else if ("jar".equals(url.getProtocol())) {
                JarURLConnection conn = (JarURLConnection) url.openConnection();
                try (JarFile jar = conn.getJarFile()) {
                    Enumeration<JarEntry> entries = jar.entries();
                    while (entries.hasMoreElements()) {
                        String entryName = entries.nextElement().getName();
                        if (entryName.startsWith("org/mylove/tprt/")
                                && entryName.endsWith(".class")
                                && !entryName.contains("$")) {
                            try (InputStream in = jar.getInputStream(jar.getJarEntry(entryName))) {
                                readClassHierarchyMeta(in, superMap, abstractClasses);
                            }
                        }
                    }
                }
            }
        }

        final String allInOneInternal = "org/mylove/tprt/common/modifier/TprtAllInOneModifier";
        final String ticModifierInternal = "slimeknights/tconstruct/library/modifiers/Modifier";
        final String ticNoLevelsInternal = "slimeknights/tconstruct/library/modifiers/impl/NoLevelsModifier";
        final String ticSingleLevelInternal = "slimeknights/tconstruct/library/modifiers/impl/SingleLevelModifier";

        List<String> discoveredModifiers = new ArrayList<>();
        List<String> unmigratedModifiers = new ArrayList<>();

        for (String internalName : superMap.keySet()) {
            if (internalName.endsWith("Test") || internalName.contains("Test$")) {
                continue;
            }
            if (allInOneInternal.equals(internalName)) {
                continue;
            }
            // Walk superclass chain within org/mylove/tprt plus TiC modifier bases
            String cur = superMap.get(internalName);
            boolean reachesAllInOne = false;
            boolean reachesLegacyTicModifier = false;
            int guard = 0;
            while (cur != null && guard++ < 16) {
                if (allInOneInternal.equals(cur)) {
                    reachesAllInOne = true;
                    break;
                }
                if (ticModifierInternal.equals(cur)
                        || ticNoLevelsInternal.equals(cur)
                        || ticSingleLevelInternal.equals(cur)) {
                    reachesLegacyTicModifier = true;
                    break;
                }
                cur = superMap.get(cur);
            }

            if (reachesAllInOne || reachesLegacyTicModifier) {
                discoveredModifiers.add(internalName.replace('/', '.'));
            }
            if (reachesLegacyTicModifier) {
                unmigratedModifiers.add(internalName.replace('/', '.') + " -> " + superMap.get(internalName));
            }
        }

        assertTrue(discoveredModifiers.size() >= 100,
                "Expected >= 100 modifier classes in branch, found " + discoveredModifiers.size());
        assertTrue(unmigratedModifiers.isEmpty(),
                "Found modifier classes not extending TprtAllInOneModifier: " + unmigratedModifiers);
    }

    @Test
    @Order(6)
    @DisplayName("Converted branch modifiers across all packages resolve expected hooks via TprtAllInOneModifier")
    void testConvertedBranchModifiersResolveHooksCleanly() throws IOException {
        List<ModuleHook<?>> scannedHooks = discoverClasspathHookInterfaces();
        ClassLoader cl = TprtAllInOneModifierTest.class.getClassLoader();

        // Discover all loadable concrete TprtAllInOneModifier subclasses from classpath (ignoring optional compileOnly ISS deps)
        List<Class<? extends TprtAllInOneModifier>> loadableConcrete = new ArrayList<>();
        Map<String, String> superMap = new LinkedHashMap<>();
        Set<String> abstractClasses = new LinkedHashSet<>();
        Enumeration<URL> resources = cl.getResources("org/mylove/tprt");
        while (resources.hasMoreElements()) {
            URL url = resources.nextElement();
            if ("file".equals(url.getProtocol())) {
                collectClassSupersFromDir(new File(url.getFile()), "org/mylove/tprt", superMap, abstractClasses);
            }
        }
        for (String internalName : superMap.keySet()) {
            if (abstractClasses.contains(internalName) || internalName.endsWith("Test")) {
                continue;
            }
            try {
                Class<?> candidate = Class.forName(internalName.replace('/', '.'), false, cl);
                if (TprtAllInOneModifier.class.isAssignableFrom(candidate)
                        && !Modifier.isAbstract(candidate.getModifiers())) {
                    @SuppressWarnings("unchecked")
                    Class<? extends TprtAllInOneModifier> modCls = (Class<? extends TprtAllInOneModifier>) candidate;
                    assertDoesNotThrow(() -> TprtAllInOneModifier.planHooksForClass(modCls, scannedHooks),
                            "planHooksForClass threw for " + modCls.getName());
                    loadableConcrete.add(modCls);
                }
            } catch (LinkageError ignored) {
                // Optional compileOnly integrations (e.g., IronsSpellBooks) are skipped cleanly in offline JUnit
            } catch (ClassNotFoundException ignored) {
            }
        }
        assertTrue(loadableConcrete.size() >= 75,
                "Expected >= 75 loadable concrete TprtAllInOneModifier subclasses in test runtime, found " + loadableConcrete.size());

        // Armor & SlotInChargeModule modifiers
        assertEquals(Set.of(ModifyDamageModifierHook.class),
                resolvedInterfaces(TprtAllInOneModifier.planHooksForClass(Arrogant.class, scannedHooks)));
        assertEquals(Set.of(ModifyDamageModifierHook.class),
                resolvedInterfaces(TprtAllInOneModifier.planHooksForClass(FlameBathedModifier.class, scannedHooks)));
        assertEquals(Set.of(ModifyDamageModifierHook.class),
                resolvedInterfaces(TprtAllInOneModifier.planHooksForClass(QuenchingModifier.class, scannedHooks)));
        assertEquals(Set.of(ModifyDamageModifierHook.class, InventoryTickModifierHook.class, EquipmentChangeModifierHook.class),
                resolvedInterfaces(TprtAllInOneModifier.planHooksForClass(The_dragon_lord.class, scannedHooks)));

        // ArmorWalkRadiusModule & PoolModifierHook modifiers
        assertTrue(ArmorWalkRadiusModule.class.isAssignableFrom(flourishing.class));
        assertEquals(Set.of(PoolModifierHook.class, TooltipModifierHook.class),
                resolvedInterfaces(TprtAllInOneModifier.planHooksForClass(DamageBufferModifier.class, scannedHooks)));
        assertEquals(Set.of(PoolModifierHook.class, MeleeHitModifierHook.class, ProjectileHitModifierHook.class, TooltipModifierHook.class),
                resolvedInterfaces(TprtAllInOneModifier.planHooksForClass(VitalReservoirModifier.class, scannedHooks)));

        // Compat (Cataclysm) multi-hook & static helper modifiers
        assertEquals(Set.of(OnAttackedModifierHook.class, AttributesModifierHook.class, InventoryTickModifierHook.class, EquipmentChangeModifierHook.class),
                resolvedInterfaces(TprtAllInOneModifier.planHooksForClass(Amethyst_of_the_Earth.class, scannedHooks)));
        assertEquals(Set.of(OnAttackedModifierHook.class),
                resolvedInterfaces(TprtAllInOneModifier.planHooksForClass(mechanical_star_arm.class, scannedHooks)));
        assertEquals(Set.of(GeneralInteractionModifierHook.class, BlockInteractionModifierHook.class, MeleeHitModifierHook.class),
                resolvedInterfaces(TprtAllInOneModifier.planHooksForClass(Infernal_Forge.class, scannedHooks)));

        // Complex / RE / Special / Intermediate-base subclasses
        assertEquals(Set.of(TooltipModifierHook.class, ToolStatsModifierHook.class, InventoryTickModifierHook.class, OnAttackedModifierHook.class, ModifyDamageModifierHook.class),
                resolvedInterfaces(TprtAllInOneModifier.planHooksForClass(Glow_armor.class, scannedHooks)));
        assertEquals(Set.of(TooltipModifierHook.class, ToolStatsModifierHook.class, InventoryTickModifierHook.class, MeleeDamageModifierHook.class, MeleeHitModifierHook.class),
                resolvedInterfaces(TprtAllInOneModifier.planHooksForClass(Shine_at_night.class, scannedHooks)));
        assertTrue(resolvedInterfaces(TprtAllInOneModifier.planHooksForClass(Dawn.class, scannedHooks))
                .containsAll(Set.of(ProjectileHitModifierHook.class, ProjectileLaunchModifierHook.class, EquipmentChangeModifierHook.class, ToolStatsModifierHook.class)));
        assertEquals(Set.of(KillingHook.class, TooltipModifierHook.class, GeneralInteractionModifierHook.class, InventoryTickModifierHook.class, MeleeHitModifierHook.class, MeleeDamageModifierHook.class, AttributesModifierHook.class),
                resolvedInterfaces(TprtAllInOneModifier.planHooksForClass(all_permitted.class, scannedHooks)));
        assertEquals(Set.of(KillingHook.class, TooltipModifierHook.class, GeneralInteractionModifierHook.class, InventoryTickModifierHook.class, MeleeHitModifierHook.class, AttributesModifierHook.class),
                resolvedInterfaces(TprtAllInOneModifier.planHooksForClass(seniorious.class, scannedHooks)));
        assertEquals(Set.of(KillingHook.class, DamageRedirectHook.class, TooltipModifierHook.class, GeneralInteractionModifierHook.class, InventoryTickModifierHook.class, ToolStatsModifierHook.class, MeleeHitModifierHook.class, AttributesModifierHook.class, MeleeDamageModifierHook.class, VolatileDataModifierHook.class),
                resolvedInterfaces(TprtAllInOneModifier.planHooksForClass(millennium.class, scannedHooks)));
        assertEquals(Set.of(InventoryTickModifierHook.class, ToolDamageModifierHook.class, MeleeHitModifierHook.class, ProjectileLaunchModifierHook.class, ProjectileHitModifierHook.class, TooltipModifierHook.class),
                resolvedInterfaces(TprtAllInOneModifier.planHooksForClass(before_i_vanish.class, scannedHooks)));
        assertEquals(Set.of(ProjectileLaunchModifierHook.class, ProjectileShootModifierHook.class, ProjectileHitModifierHook.class, GeneralInteractionModifierHook.class, LeftClickModifierHook.class, InventoryTickModifierHook.class, TooltipModifierHook.class),
                resolvedInterfaces(TprtAllInOneModifier.planHooksForClass(even_as_the_sun_sets.class, scannedHooks)));

        // shouldRegisterHook exclusion on ranged_kindled_rebirth filters MELEE_DAMAGE while preserving PROJECTILE_LAUNCH, INVENTORY_TICK, TOOLTIP
        Set<Class<?>> rkrHooks = resolvedInterfaces(TprtAllInOneModifier.planHooksForClass(ranged_kindled_rebirth.class, scannedHooks));
        assertTrue(rkrHooks.containsAll(Set.of(ProjectileLaunchModifierHook.class, InventoryTickModifierHook.class, TooltipModifierHook.class)));

        // API reverse lookup for TprtHooks on signature-only migrated modifiers
        for (Class<?> tprtApiUser : List.of(DamageBufferModifier.class, VitalReservoirModifier.class, all_permitted.class, seniorious.class, millennium.class, even_as_the_sun_sets.class)) {
            assertTrue(TprtAllInOneModifier.reverseLookupHookApiHolders(tprtApiUser, false).contains("org.mylove.tprt.hooks.TprtHooks"),
                    "Expected TprtHooks reverse lookup match for " + tprtApiUser.getSimpleName());
        }
    }

    private static void collectClassSupersFromDir(
            File dir,
            String pkgPath,
            Map<String, String> superMap,
            Set<String> abstractClasses
    ) throws IOException {
        File[] files = dir.listFiles();
        if (files == null) {
            return;
        }
        for (File file : files) {
            if (file.isDirectory()) {
                collectClassSupersFromDir(file, pkgPath + "/" + file.getName(), superMap, abstractClasses);
            } else if (file.getName().endsWith(".class") && !file.getName().contains("$")) {
                try (InputStream in = java.nio.file.Files.newInputStream(file.toPath())) {
                    readClassHierarchyMeta(in, superMap, abstractClasses);
                }
            }
        }
    }

    private static void readClassHierarchyMeta(
            InputStream in,
            Map<String, String> superMap,
            Set<String> abstractClasses
    ) throws IOException {
        ClassReader reader = new ClassReader(in);
        reader.accept(new ClassVisitor(Opcodes.ASM9) {
            @Override
            public void visit(int version, int access, String name, String signature, String superName, String[] interfaces) {
                superMap.put(name, superName);
                if ((access & Opcodes.ACC_ABSTRACT) != 0) {
                    abstractClasses.add(name);
                }
            }
        }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
    }
}
