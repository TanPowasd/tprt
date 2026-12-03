package org.mylove.tprt.common.modifier;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.mylove.tprt.utils.ModListUtil;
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
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Pure dynamic All-in-One modifier base class for TPRT.
 * <p>
 * This class deliberately declares <strong>no hardcoded hook interfaces or external mod APIs</strong>.
 * At modifier registration time, it inspects the concrete subclass's declared methods (and any
 * explicitly implemented interfaces), queries {@link ModifierHooks#LOADER} for the matching
 * {@link ModuleHook} interfaces, and binds only what the modifier actually uses:
 * <ul>
 *     <li>If the subclass explicitly implements a hook interface, {@code this} is registered directly.</li>
 *     <li>If the subclass simply declares a matching hook method (for example {@code afterMeleeHit},
 *     {@code onInventoryTick}, {@code onCurioTick}, or {@code onCast}) without writing {@code implements}
 *     or {@code registerHooks}, a lightweight {@link Proxy} + {@link MethodHandle} bridge is bound to
 *     invoke that method, while any unimplemented methods on the same interface cleanly delegate to
 *     interface {@code default} methods or {@link ModuleHook#getDefaultInstance()}.</li>
 * </ul>
 */
public abstract class TprtAllInOneModifier extends Modifier {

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
            ensureKnownHookRegistriesInitialized(collectAllInterfaces(modifierClass));
            return planHooksForClass(modifierClass, ModifierHooks.LOADER.getValues(), hook -> true);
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

    @Override
    protected void registerHooks(ModuleHookMap.@NotNull Builder hookBuilder) {
        super.registerHooks(hookBuilder);
        bindResolvedHooks(this, BINDING_PLAN_CACHE.get(this.getClass()), hookBuilder);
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
            Object target = plan.createHookTarget(modifier);
            hookBuilder.addHookChecked(target, plan.hook());
        }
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

        Set<Class<?>> subclassInterfaces = collectInterfacesBelowBase(modifierClass);
        initializeEnclosingHolders(subclassInterfaces);

        Map<MethodSignature, Method> declaredMethods = collectCandidateMethodsBelowBase(modifierClass);
        List<HookBindingPlan> plans = new ArrayList<>();

        for (ModuleHook<?> hook : availableHooks) {
            if (!hookFilter.test(hook)) {
                continue;
            }

            Class<?> hookInterface = getRawFilter(hook);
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

    // ==================== Registry Lazy Loading ====================

    private static void ensureKnownHookRegistriesInitialized(Set<Class<?>> subclassInterfaces) {
        ModifierHooks.init();
        ClassLoader cl = TprtAllInOneModifier.class.getClassLoader();
        tryInitializeClass("org.mylove.tprt.hooks.TprtHooks", cl);
        tryInitializeClass("org.mylove.tprt.hooks.curio.TprtCurioHooks", cl);
        if (isIronsSpellbooksLoaded()) {
            tryInitializeClass("org.mylove.tprt.compat.IronsSpellBooks.hooks.TprtIssHooks", cl);
        }
        initializeEnclosingHolders(subclassInterfaces);
    }

    private static boolean isIronsSpellbooksLoaded() {
        try {
            return ModListUtil.ISSLoaded;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Initializes enclosing hook-registry classes only when a modifier subclass explicitly references
     * a nested hook interface (or during dynamic resolution).
     */
    public static void initializeEnclosingHolders(Set<Class<?>> interfaces) {
        for (Class<?> iface : interfaces) {
            Class<?> enclosing = iface.getEnclosingClass();
            while (enclosing != null) {
                try {
                    Class.forName(enclosing.getName(), true, iface.getClassLoader());
                } catch (Throwable ignored) {
                    // Optional dependency holder missing or unavailable at runtime.
                }
                enclosing = enclosing.getEnclosingClass();
            }
        }
    }

    private static void tryInitializeClass(String className, ClassLoader loader) {
        try {
            Class.forName(className, true, loader);
        } catch (Throwable ignored) {
            // Optional API absent in this runtime environment.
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
            for (Method m : c.getDeclaredMethods()) {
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

    private static List<Method> collectAllVirtualInterfaceMethods(Class<?> hookInterface) {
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

    private static Set<Class<?>> collectAllInterfaces(Class<?> type) {
        Set<Class<?>> result = new LinkedHashSet<>();
        Deque<Class<?>> queue = new ArrayDeque<>();
        for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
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
     */
    public record HookBindingPlan(
            ModuleHook<?> hook,
            Class<?> hookInterface,
            boolean directImplement,
            Map<Method, Method> methodBindings
    ) {
        public Object createHookTarget(TprtAllInOneModifier modifier) {
            if (directImplement) {
                return modifier;
            }
            Map<Method, MethodHandle> handles = new HashMap<>(methodBindings.size());
            for (Map.Entry<Method, Method> entry : methodBindings.entrySet()) {
                handles.put(entry.getKey(), bindHandle(modifier, entry.getValue()));
            }
            Object fallbackDefault = hook.getDefaultInstance();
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
