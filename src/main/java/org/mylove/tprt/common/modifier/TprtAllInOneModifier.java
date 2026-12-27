package org.mylove.tprt.common.modifier;

import com.mojang.logging.LogUtils;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.objectweb.asm.Type;
import slimeknights.tconstruct.library.modifiers.Modifier;
import slimeknights.tconstruct.library.modifiers.ModifierHooks;
import slimeknights.tconstruct.library.module.ModuleHook;
import slimeknights.tconstruct.library.module.ModuleHookMap;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.net.URL;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/**
 * Pure dynamic All-in-One modifier base class for TPRT with both Hook and API reverse lookup.
 * <p>
 * Neither hook interfaces nor external hook-registry holder classes are hardcoded here. At registration time:
 * <ol>
 *     <li><strong>API Reverse Lookup</strong> scans mod/API bytecode metadata (without classloading or
 *     triggering static initializers) to index which unloaded hook-registry classes declare
 *     {@link ModuleHook} fields and which Java interfaces/methods they expose. Only the API holder classes
 *     whose hooks or methods are actually used by a modifier subclass are initialized on demand.</li>
 *     <li><strong>Hook Reverse Lookup</strong> queries {@link ModifierHooks#LOADER} and matches the modifier's
 *     implemented interfaces or declared methods to their {@link ModuleHook} contracts.</li>
 *     <li><strong>Dynamic Binding</strong> registers {@code this} directly for explicit interface implementations,
 *     or binds a hidden ASM bridge (with a {@link Proxy} fallback) for standalone methods while
 *     delegating unimplemented methods to interface {@code default} methods or {@link ModuleHook#getDefaultInstance()}.</li>
 * </ol>
 */
public abstract class TprtAllInOneModifier extends Modifier {

    private static final Logger LOGGER = LogUtils.getLogger();

    /**
     * Secondary Tinkers hooks that share the exact same Java interface as another primary hook.
     * Skipped by default so a single method declaration does not fire twice on both hooks; subclasses
     * may opt in by overriding {@link #shouldRegisterHook(ModuleHook)}.
     */
    private static final Set<ResourceLocation> SECONDARY_SHARED_HOOK_IDS = Set.of(
            ResourceLocation.fromNamespaceAndPath("tconstruct", "modify_hurt"),
            ResourceLocation.fromNamespaceAndPath("tconstruct", "monster_melee_damage"),
            ResourceLocation.fromNamespaceAndPath("tconstruct", "validate_upgrade"),
            ResourceLocation.fromNamespaceAndPath("tconstruct", "projectile_hit_client"),
            ResourceLocation.fromNamespaceAndPath("tconstruct", "projectile_thrown")
    );

    @Nullable
    private static final Field MODULE_HOOK_FILTER_FIELD = resolveModuleHookFilterField();

    private static final MethodHandles.Lookup LOOKUP = MethodHandles.lookup();

    private static final ClassValue<List<HookBindingPlan>> BINDING_PLAN_CACHE = new ClassValue<>() {
        @Override
        protected List<HookBindingPlan> computeValue(Class<?> modifierClass) {
            ModifierHooks.init();
            reverseLookupAndInitHookApis(modifierClass, true);
            Collection<ModuleHook<?>> registered = ModifierHooks.LOADER.getValues();
            List<HookBindingPlan> plans = planHooksForClass(modifierClass, registered, hook -> true);

            Map<MethodSignature, Method> candidateMethods = collectCandidateMethodsBelowBase(modifierClass);
            if (plans.isEmpty() && !candidateMethods.isEmpty()) {
                // Fallback for exotic Jar-in-Jar / custom URL classloaders where bytecode scanning found no package URLs:
                // probe TPRT's own hook holders lazily and retry once.
                if (tryInitializeKnownTprtFallbackHolders(modifierClass.getClassLoader())) {
                    plans = planHooksForClass(modifierClass, ModifierHooks.LOADER.getValues(), hook -> true);
                }
            }
            warnOnNearMissHookMethods(modifierClass, ModifierHooks.LOADER.getValues(), candidateMethods, plans);
            return plans;
        }
    };

    /**
     * Override to {@code true} for single-level modifiers whose Roman numeral level should be hidden.
     */
    public boolean isNoLevels() {
        return false;
    }

    @Override
    public @NotNull Component getDisplayName(int level) {
        return this.isNoLevels() ? super.getDisplayName() : super.getDisplayName(level);
    }

    /**
     * Filter called during {@link #registerHooks(ModuleHookMap.Builder)} for every dynamically matched hook.
     * Defaults to skipping duplicate secondary hooks in {@link #SECONDARY_SHARED_HOOK_IDS}.
     */
    protected boolean shouldRegisterHook(ModuleHook<?> hook) {
        return !SECONDARY_SHARED_HOOK_IDS.contains(hook.getId());
    }

    /**
     * Explicit manual fallback hook registration called after dynamic auto-binding.
     * Subclasses rarely need this, but can override it as a deterministic safety net for custom hooks
     * or if dynamic resolution needs supplemental registrations.
     */
    protected void registerFallbackHooks(ModuleHookMap.@NotNull Builder hookBuilder) {
    }

    @Override
    protected void registerHooks(ModuleHookMap.@NotNull Builder hookBuilder) {
        super.registerHooks(hookBuilder);
        try {
            bindResolvedHooks(this, BINDING_PLAN_CACHE.get(this.getClass()), hookBuilder);
        } catch (Throwable t) {
            LOGGER.error("[TPRT AllInOne] Dynamic hook resolution failed for {}, falling back to registerFallbackHooks",
                    this.getClass().getName(), t);
        }
        registerFallbackHooks(hookBuilder);
    }

    /**
     * Returns the raw hooks dynamically discovered for this modifier's runtime class.
     */
    public final List<ModuleHook<?>> getDiscoveredAutoHooks() {
        return BINDING_PLAN_CACHE.get(this.getClass()).stream()
                .<ModuleHook<?>>map(HookBindingPlan::hook)
                .toList();
    }

    /**
     * Binds discovered hook plans for {@code modifier} into {@code hookBuilder}, honoring
     * {@link #shouldRegisterHook(ModuleHook)}.
     */
    public static void bindResolvedHooks(
            TprtAllInOneModifier modifier,
            List<HookBindingPlan> plans,
            ModuleHookMap.Builder hookBuilder
    ) {
        for (HookBindingPlan plan : plans) {
            if (!modifier.shouldRegisterHook(plan.hook())) {
                continue;
            }
            try {
                Object target = plan.createHookTarget(modifier);
                hookBuilder.addHookChecked(target, plan.hook());
            } catch (Throwable t) {
                LOGGER.error("[TPRT AllInOne] Failed to bind hook {} on {}; skipping this hook cleanly",
                        plan.hook().getId(), modifier.getClass().getName(), t);
            }
        }
    }

    /**
     * Reverse-looks up which unloaded API / hook-registry holder classes define hooks used by
     * {@code modifierClass}, without initializing unrelated optional APIs.
     *
     * @param initializeMatched if {@code true}, initializes the matched holder classes so their
     *                          {@link ModuleHook} fields register into {@link ModifierHooks#LOADER}.
     * @return immutable set of binary holder class names matched for {@code modifierClass}.
     */
    public static Set<String> reverseLookupHookApiHolders(Class<?> modifierClass, boolean initializeMatched) {
        return reverseLookupAndInitHookApis(modifierClass, initializeMatched);
    }

    /**
     * Pure dynamic discovery entry point: inspects {@code modifierClass}'s declared methods and explicit
     * interfaces against {@code availableHooks} and builds binding plans without requiring the base class
     * to pre-declare any hook interfaces.
     */
    public static List<HookBindingPlan> planHooksForClass(
            Class<?> modifierClass,
            Iterable<? extends ModuleHook<?>> availableHooks
    ) {
        return planHooksForClass(modifierClass, availableHooks, hook -> !SECONDARY_SHARED_HOOK_IDS.contains(hook.getId()));
    }

    /**
     * Pure dynamic discovery entry point with custom hook filtering.
     */
    public static List<HookBindingPlan> planHooksForClass(
            Class<?> modifierClass,
            Iterable<? extends ModuleHook<?>> availableHooks,
            Predicate<ModuleHook<?>> hookFilter
    ) {
        if (modifierClass == TprtAllInOneModifier.class || !TprtAllInOneModifier.class.isAssignableFrom(modifierClass)) {
            return Collections.emptyList();
        }

        Map<MethodSignature, Method> declaredMethods = collectCandidateMethodsBelowBase(modifierClass);
        Set<Class<?>> subclassInterfaces = collectInterfacesBelowBase(modifierClass);
        List<HookBindingPlan> plans = new ArrayList<>();

        for (ModuleHook<?> hook : availableHooks) {
            if (!hookFilter.test(hook)) {
                continue;
            }

            Class<?> hookInterface = resolveHookInterface(hook, subclassInterfaces);
            if (hookInterface == null || !hookInterface.isInterface()) {
                continue;
            }

            if (hookInterface.isAssignableFrom(modifierClass)) {
                plans.add(new HookBindingPlan(hook, hookInterface, true, Collections.emptyMap()));
                continue;
            }

            if (declaredMethods.isEmpty()) {
                continue;
            }

            Map<Method, Method> methodBindings = matchHookMethods(hookInterface, declaredMethods);
            if (!methodBindings.isEmpty()) {
                plans.add(new HookBindingPlan(hook, hookInterface, false, Collections.unmodifiableMap(methodBindings)));
            }
        }

        return Collections.unmodifiableList(plans);
    }

    // ==================== Bytecode API Reverse Lookup (Zero Eager Loading) ====================

    private static Set<String> reverseLookupAndInitHookApis(Class<?> modifierClass, boolean initializeMatched) {
        if (modifierClass == TprtAllInOneModifier.class || !TprtAllInOneModifier.class.isAssignableFrom(modifierClass)) {
            return Collections.emptySet();
        }

        ClassLoader cl = modifierClass.getClassLoader();
        Set<Class<?>> subclassInterfaces = collectInterfacesBelowBase(modifierClass);
        Map<MethodSignature, Method> declaredMethods = collectCandidateMethodsBelowBase(modifierClass);

        Set<String> packagesToScan = collectApiSearchPackages(modifierClass, subclassInterfaces, declaredMethods);
        for (String pkg : packagesToScan) {
            HookApiIndex.ensurePackageIndexed(pkg, cl);
        }

        Set<String> matchedHolders = new LinkedHashSet<>();

        // 1. Direct nested interfaces explicitly implemented by the subclass -> enclosing holders.
        for (Class<?> iface : subclassInterfaces) {
            collectEnclosingNames(iface, matchedHolders);
            HookApiIndex.collectHoldersForInterface(iface.getName().replace('.', '/'), matchedHolders);
        }

        // 2. Method signature & referenced API parameter types reverse lookup via bytecode metadata.
        for (Method method : declaredMethods.values()) {
            collectEnclosingNames(method.getReturnType(), matchedHolders);
            for (Class<?> paramType : method.getParameterTypes()) {
                collectEnclosingNames(paramType, matchedHolders);
            }
            String jvmParamDesc = buildParameterDescriptor(method);
            HookApiIndex.collectHoldersForMethod(method.getName(), jvmParamDesc, matchedHolders);
        }

        if (initializeMatched && !matchedHolders.isEmpty()) {
            for (String holderBinaryName : matchedHolders) {
                tryInitializeClass(holderBinaryName, cl);
            }
        }

        return Collections.unmodifiableSet(matchedHolders);
    }

    private static Set<String> collectApiSearchPackages(
            Class<?> modifierClass,
            Set<Class<?>> subclassInterfaces,
            Map<MethodSignature, Method> declaredMethods
    ) {
        Set<String> packages = new LinkedHashSet<>();
        addPackageRoot(packages, TprtAllInOneModifier.class.getPackageName());
        addPackageRoot(packages, modifierClass.getPackageName());
        for (Class<?> iface : subclassInterfaces) {
            addNonCorePackage(packages, iface);
        }
        for (Method m : declaredMethods.values()) {
            addNonCorePackage(packages, m.getReturnType());
            for (Class<?> param : m.getParameterTypes()) {
                addNonCorePackage(packages, param);
            }
        }
        return packages;
    }

    private static void addPackageRoot(Set<String> out, String packageName) {
        if (packageName == null || packageName.isEmpty()) {
            return;
        }
        String[] parts = packageName.split("\\.");
        int depth = Math.min(3, parts.length);
        StringBuilder path = new StringBuilder();
        for (int i = 0; i < depth; i++) {
            if (i > 0) path.append('/');
            path.append(parts[i]);
        }
        out.add(path.toString());
    }

    private static void addNonCorePackage(Set<String> out, Class<?> type) {
        Class<?> unwrapped = type;
        while (unwrapped.isArray()) {
            unwrapped = unwrapped.getComponentType();
        }
        if (unwrapped.isPrimitive()) {
            return;
        }
        String pkg = unwrapped.getPackageName();
        if (pkg.isEmpty()
                || pkg.startsWith("java.")
                || pkg.startsWith("javax.")
                || pkg.startsWith("net.minecraft.")
                || pkg.startsWith("net.minecraftforge.")
                || pkg.startsWith("com.mojang.")
                || pkg.startsWith("slimeknights.")) {
            return;
        }
        addPackageRoot(out, pkg);
    }

    private static void collectEnclosingNames(Class<?> type, Set<String> out) {
        Class<?> current = type;
        while (current.isArray()) {
            current = current.getComponentType();
        }
        Class<?> enclosing = current.getEnclosingClass();
        while (enclosing != null) {
            out.add(enclosing.getName());
            enclosing = enclosing.getEnclosingClass();
        }
    }

    private static String buildParameterDescriptor(Method method) {
        StringBuilder sb = new StringBuilder("(");
        for (Class<?> param : method.getParameterTypes()) {
            sb.append(Type.getDescriptor(param));
        }
        sb.append(')');
        return sb.toString();
    }

    private static void tryInitializeClass(String className, ClassLoader loader) {
        try {
            Class.forName(className, true, loader);
        } catch (Throwable ignored) {
            // Optional API absent or not applicable in this runtime environment.
        }
    }

    private static boolean tryInitializeKnownTprtFallbackHolders(ClassLoader cl) {
        int before = ModifierHooks.LOADER.getValues().size();
        tryInitializeClass("org.mylove.tprt.hooks.TprtHooks", cl);
        tryInitializeClass("org.mylove.tprt.hooks.curio.TprtCurioHooks", cl);
        try {
            if (org.mylove.tprt.utils.ModListUtil.ISSLoaded) {
                tryInitializeClass("org.mylove.tprt.compat.IronsSpellBooks.hooks.TprtIssHooks", cl);
            }
        } catch (Throwable ignored) {
        }
        return ModifierHooks.LOADER.getValues().size() > before;
    }

    private static void warnOnNearMissHookMethods(
            Class<?> modifierClass,
            Iterable<? extends ModuleHook<?>> availableHooks,
            Map<MethodSignature, Method> declaredMethods,
            List<HookBindingPlan> matchedPlans
    ) {
        if (declaredMethods.isEmpty()) {
            return;
        }
        Set<MethodSignature> boundUserSigs = new HashSet<>();
        for (HookBindingPlan plan : matchedPlans) {
            if (plan.directImplement()) {
                for (Method ifaceMethod : collectAllVirtualInterfaceMethods(plan.hookInterface())) {
                    boundUserSigs.add(new MethodSignature(ifaceMethod.getName(), ifaceMethod.getParameterTypes()));
                }
            }
            for (Method boundImpl : plan.methodBindings().values()) {
                boundUserSigs.add(new MethodSignature(boundImpl.getName(), boundImpl.getParameterTypes()));
            }
        }
        // Methods already defined on TprtAllInOneModifier / Modifier (e.g. getDisplayName(int)) are base overrides, not near-misses.
        for (Class<?> base = TprtAllInOneModifier.class; base != null && base != Object.class; base = base.getSuperclass()) {
            for (Method m : base.getDeclaredMethods()) {
                if (!java.lang.reflect.Modifier.isStatic(m.getModifiers())) {
                    boundUserSigs.add(new MethodSignature(m.getName(), m.getParameterTypes()));
                }
            }
        }

        // Index known hook method names -> candidate interfaces only for methods NOT already bound.
        Map<String, Set<String>> knownHookMethods = new HashMap<>();
        for (ModuleHook<?> hook : availableHooks) {
            Class<?> hookIface = resolveHookInterface(hook, Collections.emptySet());
            if (hookIface == null || !hookIface.isInterface()) {
                continue;
            }
            for (Method m : getOwnVirtualMethods(hookIface)) {
                knownHookMethods.computeIfAbsent(m.getName(), k -> new LinkedHashSet<>())
                        .add(hook.getId() + " (" + hookIface.getSimpleName() + ")");
            }
        }

        for (Method candidate : declaredMethods.values()) {
            MethodSignature sig = new MethodSignature(candidate.getName(), candidate.getParameterTypes());
            if (boundUserSigs.contains(sig)) {
                continue;
            }
            Set<String> expectedHooks = knownHookMethods.get(candidate.getName());
            if (expectedHooks != null && !expectedHooks.isEmpty()) {
                LOGGER.warn(
                        "[TPRT AllInOne] Modifier {} declares method '{}{}' matching known hook name(s) {} "
                                + "but with incompatible parameter/return types; check signature or use registerFallbackHooks.",
                        modifierClass.getName(), candidate.getName(), buildParameterDescriptor(candidate), expectedHooks
                );
            }
        }
    }

    // ==================== Reflection Method Matching & Proxy Binding ====================

    private static Map<Method, Method> matchHookMethods(
            Class<?> hookInterface,
            Map<MethodSignature, Method> declaredMethods
    ) {
        Map<Method, Method> matched = new HashMap<>();

        // Check newly introduced contract methods on this interface first so sub-interfaces
        // (such as ProjectileLaunchModifierHook) do not match via super-interface bridges alone.
        for (Method hookMethod : getOwnVirtualMethods(hookInterface)) {
            Method impl = findCompatibleImplementation(hookMethod, declaredMethods);
            if (impl != null) {
                matched.put(hookMethod, impl);
            }
        }

        // If hookInterface declares NO own new methods (marker extension), fall back to all virtual methods.
        if (matched.isEmpty() && getOwnVirtualMethods(hookInterface).isEmpty()) {
            for (Method hookMethod : collectAllVirtualInterfaceMethods(hookInterface)) {
                Method impl = findCompatibleImplementation(hookMethod, declaredMethods);
                if (impl != null) {
                    matched.put(hookMethod, impl);
                }
            }
        }

        return matched;
    }

    @Nullable
    private static Method findCompatibleImplementation(
            Method hookMethod,
            Map<MethodSignature, Method> declaredMethods
    ) {
        Method candidate = declaredMethods.get(new MethodSignature(hookMethod.getName(), hookMethod.getParameterTypes()));
        if (candidate == null) {
            return null;
        }
        return isReturnTypeCompatible(hookMethod.getReturnType(), candidate.getReturnType()) ? candidate : null;
    }

    private static boolean isReturnTypeCompatible(Class<?> expected, Class<?> actual) {
        if (expected == actual) {
            return true;
        }
        return !expected.isPrimitive() && !actual.isPrimitive() && expected.isAssignableFrom(actual);
    }

    private static Map<MethodSignature, Method> collectCandidateMethodsBelowBase(Class<?> modifierClass) {
        Map<MethodSignature, Method> methods = new LinkedHashMap<>();
        for (Class<?> c = modifierClass;
             c != null && c != TprtAllInOneModifier.class && c != Modifier.class && c != Object.class;
             c = c.getSuperclass()) {
            Method[] declared;
            try {
                declared = c.getDeclaredMethods();
            } catch (LinkageError | SecurityException ex) {
                LOGGER.warn("[TPRT AllInOne] Could not inspect declared methods on {} cleanly: {}",
                        c.getName(), ex.toString());
                continue;
            }
            for (Method m : declared) {
                int mod = m.getModifiers();
                if (java.lang.reflect.Modifier.isStatic(mod)
                        || java.lang.reflect.Modifier.isPrivate(mod)
                        || m.isSynthetic()
                        || m.isBridge()) {
                    continue;
                }
                // Subclass declarations win over intermediate superclasses (putIfAbsent walks child -> parent).
                methods.putIfAbsent(new MethodSignature(m.getName(), m.getParameterTypes()), m);
            }
        }
        return methods;
    }

    private static List<Method> getOwnVirtualMethods(Class<?> hookInterface) {
        Set<MethodSignature> inherited = new LinkedHashSet<>();
        Deque<Class<?>> queue = new ArrayDeque<>(Arrays.asList(hookInterface.getInterfaces()));
        while (!queue.isEmpty()) {
            Class<?> parent = queue.poll();
            for (Method m : parent.getDeclaredMethods()) {
                if (isVirtualContractMethod(m)) {
                    inherited.add(new MethodSignature(m.getName(), m.getParameterTypes()));
                }
            }
            Collections.addAll(queue, parent.getInterfaces());
        }

        List<Method> own = new ArrayList<>();
        for (Method m : hookInterface.getDeclaredMethods()) {
            if (!isVirtualContractMethod(m)) {
                continue;
            }
            if (!inherited.contains(new MethodSignature(m.getName(), m.getParameterTypes()))) {
                own.add(m);
            }
        }
        return own;
    }

    static List<Method> collectAllVirtualInterfaceMethods(Class<?> hookInterface) {
        Map<MethodSignature, Method> all = new LinkedHashMap<>();
        Deque<Class<?>> queue = new ArrayDeque<>();
        queue.add(hookInterface);
        while (!queue.isEmpty()) {
            Class<?> current = queue.poll();
            for (Method m : current.getDeclaredMethods()) {
                if (isVirtualContractMethod(m)) {
                    all.putIfAbsent(new MethodSignature(m.getName(), m.getParameterTypes()), m);
                }
            }
            Collections.addAll(queue, current.getInterfaces());
        }
        return new ArrayList<>(all.values());
    }

    private static boolean isVirtualContractMethod(Method m) {
        int mod = m.getModifiers();
        return !java.lang.reflect.Modifier.isStatic(mod) && !m.isSynthetic() && !m.isBridge();
    }

    private static Set<Class<?>> collectInterfacesBelowBase(Class<?> modifierClass) {
        Set<Class<?>> result = new LinkedHashSet<>();
        Deque<Class<?>> queue = new ArrayDeque<>();
        for (Class<?> c = modifierClass;
             c != null && c != TprtAllInOneModifier.class && c != Modifier.class && c != Object.class;
             c = c.getSuperclass()) {
            for (Class<?> iface : c.getInterfaces()) {
                if (result.add(iface)) {
                    queue.add(iface);
                }
            }
        }
        while (!queue.isEmpty()) {
            Class<?> iface = queue.poll();
            for (Class<?> parent : iface.getInterfaces()) {
                if (result.add(parent)) {
                    queue.add(parent);
                }
            }
        }
        return result;
    }

    /**
     * Resolves the Java contract interface of a {@link ModuleHook} with a 3-layer fallback:
     * 1) reflection on {@code ModuleHook.filter},
     * 2) public-API inspection of {@code hook.getDefaultInstance()} interfaces validated by {@link ModuleHook#supportsHook(Class)},
     * 3) candidate interfaces from the modifier class validated by {@link ModuleHook#supportsHook(Class)}.
     */
    @Nullable
    public static Class<?> resolveHookInterface(ModuleHook<?> hook, Set<Class<?>> candidateInterfaces) {
        Class<?> raw = getRawFilter(hook);
        if (raw != null) {
            return raw;
        }
        Class<?> viaDefault = resolveHookInterfaceViaDefaultInstance(hook);
        if (viaDefault != null) {
            return viaDefault;
        }
        Class<?> best = null;
        for (Class<?> iface : candidateInterfaces) {
            if (iface.isInterface() && hook.supportsHook(iface)) {
                if (best == null || best.isAssignableFrom(iface)) {
                    best = iface;
                }
            }
        }
        return best;
    }

    /**
     * Public-API fallback resolving a {@link ModuleHook}'s interface without touching private fields.
     */
    @Nullable
    public static Class<?> resolveHookInterfaceViaDefaultInstance(ModuleHook<?> hook) {
        Object defaultInstance = hook.getDefaultInstance();
        if (defaultInstance == null) {
            return null;
        }
        Class<?> best = null;
        Deque<Class<?>> queue = new ArrayDeque<>(Arrays.asList(defaultInstance.getClass().getInterfaces()));
        Set<Class<?>> visited = new HashSet<>();
        while (!queue.isEmpty()) {
            Class<?> iface = queue.poll();
            if (!visited.add(iface)) {
                continue;
            }
            if (iface.isInterface() && hook.supportsHook(iface)) {
                if (best == null || best.isAssignableFrom(iface)) {
                    best = iface;
                }
            }
            Collections.addAll(queue, iface.getInterfaces());
        }
        return best;
    }

    @Nullable
    private static Class<?> getRawFilter(ModuleHook<?> hook) {
        if (MODULE_HOOK_FILTER_FIELD == null) {
            return null;
        }
        try {
            return (Class<?>) MODULE_HOOK_FILTER_FIELD.get(hook);
        } catch (Throwable ignored) {
            return null;
        }
    }

    @Nullable
    private static Field resolveModuleHookFilterField() {
        try {
            Field f = ModuleHook.class.getDeclaredField("filter");
            f.setAccessible(true);
            return f;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static MethodHandle bindHandle(Object target, Method method) {
        try {
            method.setAccessible(true);
            return LOOKUP.unreflect(method).bindTo(target);
        } catch (IllegalAccessException e) {
            try {
                MethodHandles.Lookup privateLookup = MethodHandles.privateLookupIn(method.getDeclaringClass(), LOOKUP);
                return privateLookup.unreflect(method).bindTo(target);
            } catch (IllegalAccessException ex) {
                throw new IllegalStateException("Failed to bind dynamic hook method " + method, ex);
            }
        }
    }

    /**
     * Cached resolution plan describing how a concrete modifier binds to a specific {@link ModuleHook}.
     * Generates a strongly-typed ASM hidden bridge class (zero Proxy / boxing overhead on hot paths),
     * falling back to {@link Proxy} + {@link MethodHandle} only if bytecode definition is unavailable.
     */
    public record HookBindingPlan(
            ModuleHook<?> hook,
            Class<?> hookInterface,
            boolean directImplement,
            Map<Method, Method> methodBindings
    ) {
        private static final Map<BridgeKey, MethodHandle> ASM_BRIDGE_CTORS = new ConcurrentHashMap<>();

        private record BridgeKey(Class<?> modifierClass, Class<?> hookInterface, Map<Method, Method> bindings) {}

        public Object createHookTarget(TprtAllInOneModifier modifier) {
            if (directImplement) {
                return modifier;
            }
            Object fallbackDefault = hook.getDefaultInstance();
            Object typedFallback = hookInterface.isInstance(fallbackDefault) ? fallbackDefault : null;
            try {
                BridgeKey key = new BridgeKey(modifier.getClass(), hookInterface, methodBindings);
                MethodHandle ctor = ASM_BRIDGE_CTORS.computeIfAbsent(key, k ->
                        HookBridgeCompiler.compile(LOOKUP, k.modifierClass(), k.hookInterface(), hook,
                                k.bindings(), typedFallback != null));
                return ctor.invoke(modifier, typedFallback);
            } catch (Throwable asmFailure) {
                LOGGER.debug("[TPRT AllInOne] ASM hidden bridge unavailable for {} -> {}, falling back to Proxy",
                        modifier.getClass().getName(), hookInterface.getSimpleName(), asmFailure);
            }
            return createProxyTarget(modifier, fallbackDefault);
        }

        private Object createProxyTarget(TprtAllInOneModifier modifier, @Nullable Object fallbackDefault) {
            Map<Method, MethodHandle> handles = new HashMap<>(methodBindings.size());
            for (Map.Entry<Method, Method> entry : methodBindings.entrySet()) {
                handles.put(entry.getKey(), bindHandle(modifier, entry.getValue()));
            }
            return Proxy.newProxyInstance(
                    hookInterface.getClassLoader(),
                    new Class<?>[]{ hookInterface },
                    (proxy, invokedMethod, args) -> {
                        MethodHandle directHandle = handles.get(invokedMethod);
                        if (directHandle != null) {
                            return directHandle.invokeWithArguments(args == null ? new Object[0] : args);
                        }
                        if (invokedMethod.getDeclaringClass() == Object.class) {
                            return handleObjectMethod(proxy, modifier, invokedMethod, args);
                        }
                        if (invokedMethod.isDefault()) {
                            return InvocationHandler.invokeDefault(proxy, invokedMethod, args == null ? new Object[0] : args);
                        }
                        if (fallbackDefault != null) {
                            return invokedMethod.invoke(fallbackDefault, args == null ? new Object[0] : args);
                        }
                        throw new UnsupportedOperationException(
                                "Modifier " + modifier.getClass().getName()
                                        + " bound to " + hook.getId()
                                        + " does not implement required method " + invokedMethod.getName());
                    }
            );
        }

        private static Object handleObjectMethod(Object proxy, Object owner, Method m, @Nullable Object[] args) {
            return switch (m.getName()) {
                case "toString" -> "TprtDynamicHookProxy[" + owner.getClass().getSimpleName() + "]";
                case "hashCode" -> System.identityHashCode(proxy);
                case "equals" -> args != null && args.length == 1 && proxy == args[0];
                default -> null;
            };
        }
    }

    private record MethodSignature(String name, Class<?>[] parameterTypes) {
        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof MethodSignature that)) return false;
            return name.equals(that.name) && Arrays.equals(parameterTypes, that.parameterTypes);
        }

        @Override
        public int hashCode() {
            int h = name.hashCode();
            h = 31 * h + Arrays.hashCode(parameterTypes);
            return h;
        }
    }
}
