package org.mylove.tprt.common.modifier;

import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;
import slimeknights.tconstruct.library.module.ModuleHook;
import slimeknights.tconstruct.library.module.ModuleHookMap;

import java.lang.reflect.Proxy;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class HookBridgeContractTest {
    public interface Wide {
        double mix(long time, double weight, String[] labels, int count);
        int missing(int base);
        default int repeat(int base) { return missing(base) * 2; }
    }

    interface Local {
        int local(int x);
        default int twice(int x) { return local(x) + local(x); }
    }

    private static class Parent extends TprtAllInOneModifier {
        @Override protected void registerHooks(ModuleHookMap.Builder builder) {}
        public double mix(long time, double weight, String[] labels, int count) { return -1; }
    }

    private static final class Child extends Parent {
        int calls;
        @Override public double mix(long time, double weight, String[] labels, int count) {
            calls++;
            return time + weight * count + labels.length;
        }
        public int local(int x) { return x + ++calls; }
    }

    @Test void cachedHiddenConstructorKeepsDelegateAndFallbackPerBinding() {
        var a = new Child();
        var b = new Child();
        Class<?> previous = null;
        for (int bonus : new int[]{7, 19}) {
            var fallback = new Wide() {
                @Override public double mix(long t, double w, String[] labels, int n) { return -2; }
                @Override public int missing(int base) { return base + bonus; }
            };
            var hook = new ModuleHook<>(ResourceLocation.fromNamespaceAndPath("tprt", "wide_" + bonus),
                    Wide.class, ignored -> fallback, fallback);
            var plans = TprtAllInOneModifier.planHooksForClass(Child.class, List.of(hook));
            assertEquals(1, plans.size());
            var target = (Wide) plans.get(0).createHookTarget(bonus == 7 ? a : b);
            assertTrue(target.getClass().isHidden());
            if (previous != null) assertSame(previous, target.getClass());
            previous = target.getClass();
            assertEquals(21.75, target.mix(16L, 1.25, new String[]{"a", "b"}, 3));
            assertEquals(2 * (4 + bonus), target.repeat(4));
        }
        assertEquals(1, a.calls);
        assertEquals(1, b.calls);
    }

    @Test void nonPublicInterfaceUsesProxyAndDefaultKeepsItsReceiver() {
        var hook = new ModuleHook<>(ResourceLocation.fromNamespaceAndPath("tprt", "local_p5"),
                Local.class, ignored -> value -> -1, value -> -2);
        var plan = TprtAllInOneModifier.planHooksForClass(Child.class, List.of(hook)).get(0);
        var owner = new Child();
        var target = (Local) plan.createHookTarget(owner);
        assertTrue(Proxy.isProxyClass(target.getClass()));
        assertEquals(17, target.twice(7));
        assertEquals(2, owner.calls);
        assertEquals(target, target);
        assertNotEquals(target, plan.createHookTarget(owner));
        assertEquals(System.identityHashCode(target), target.hashCode());
        assertEquals("TprtDynamicHookProxy[Child]", target.toString());
    }
}
