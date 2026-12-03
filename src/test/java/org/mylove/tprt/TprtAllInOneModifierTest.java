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
import org.mylove.tprt.Modifiers.special.oxidation;
import org.mylove.tprt.Modifiers.special.tetanus;
import org.mylove.tprt.common.modifier.TprtAllInOneModifier;
import org.mylove.tprt.common.modifier.TprtAllInOneModifier.HookBindingPlan;
import org.mylove.tprt.compat.Cataclysm.Modifiers.Ancient_Spear;
import org.mylove.tprt.hooks.KillingHook;
import org.mylove.tprt.hooks.LeftClickModifierHook;
import slimeknights.mantle.client.TooltipKey;
import slimeknights.tconstruct.library.modifiers.ModifierEntry;
import slimeknights.tconstruct.library.modifiers.hook.combat.MeleeDamageModifierHook;
import slimeknights.tconstruct.library.modifiers.hook.combat.MeleeHitModifierHook;
import slimeknights.tconstruct.library.modifiers.hook.display.TooltipModifierHook;
import slimeknights.tconstruct.library.modifiers.hook.interaction.InventoryTickModifierHook;
import slimeknights.tconstruct.library.modifiers.hook.ranged.ProjectileLaunchModifierHook;
import slimeknights.tconstruct.library.module.ModuleHook;
import slimeknights.tconstruct.library.module.ModuleHookMap;
import slimeknights.tconstruct.library.tools.context.ToolAttackContext;
import slimeknights.tconstruct.library.tools.nbt.IToolStackView;
import slimeknights.tconstruct.library.tools.nbt.ModDataNBT;

import java.io.File;
import java.io.IOException;
import java.net.JarURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashMap;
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
        // Skip registry holder classes (TprtHooks etc.) and Curios subpackage where compileOnly SlotContext is optional in test.
        if (binaryName.endsWith("Hooks") || binaryName.contains(".curio") || binaryName.contains(".Curios")) {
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
}
