package org.mylove.tprt.p0;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.*;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.objectweb.asm.Opcodes.*;

/** Inspect compiled registration paths without initializing optional mods in the test JVM. */
class BootstrapOrderTest {
    private static final String ROOT = "org/mylove/tprt/";
    private static final String GATES = "compat/OptionalIntegrations";

    private static MethodNode method(String path, String name) throws IOException {
        try (var in = BootstrapOrderTest.class.getResourceAsStream("/" + ROOT + path + ".class")) {
            assertNotNull(in, path);
            var cls = new ClassNode();
            new ClassReader(in).accept(cls, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            return cls.methods.stream().filter(m -> m.name.equals(name)).findFirst().orElseThrow();
        }
    }

    private static String simple(String owner) {
        return owner.substring(owner.lastIndexOf('/') + 1);
    }

    /** Capture the receiver of each registration, and the actual method bound by each listener. */
    private static List<String> actions(String owner, String methodName) throws IOException {
        var trace = new ArrayList<String>();
        String receiver = null;
        for (var insn : method(owner, methodName).instructions) {
            if (insn instanceof FieldInsnNode f && f.getOpcode() == GETSTATIC) receiver = f.name;
            if (insn instanceof LdcInsnNode c && c.cst instanceof Type t) receiver = t.getClassName();
            if (insn instanceof InvokeDynamicInsnNode d) {
                for (Object arg : d.bsmArgs) if (arg instanceof Handle h) receiver = h.getName();
            }
            if (insn instanceof MethodInsnNode call) {
                switch (call.name) {
                    case "init", "backend", "registerEvents" -> trace.add(simple(call.owner) + "." + call.name);
                    case "registerConfig" -> trace.add("config " + ((LdcInsnNode)call.getPrevious()).cst);
                    case "register" -> trace.add(call.getOpcode() == INVOKESTATIC ? simple(call.owner) : receiver);
                    case "addListener" -> trace.add("listen " + receiver);
                }
            }
        }
        return trace;
    }

    @Test void coreBootstrap() throws IOException {
        assertEquals(List.of("PacketHandler.init", "config tprt-pool.toml", "config tprt-client.toml",
                "PoolEngine.backend", "CoreRegistries", "EVENT_BUS", "listen addCreative", "OptionalIntegrations"),
                actions("Tprt", "<init>"));
        assertEquals(List.of("ModFluids","TprtModCreativeTabs","ItemsRegistry","Modblocks","ModBuffRegistry",
                "listen commonSetup","ModifierRegistry","ModEntities","SOUNDS"),
                actions("registries/CoreRegistries", "register"));
    }

    @Test void optionalRegistrationsAreGuardedAndOrdered() throws IOException {
        var gates = new ArrayList<String>();
        String flag = null;
        LabelNode end = null;
        for (var insn : method(GATES, "register").instructions) {
            if (insn == end) {
                flag = null;
                end = null;
            }
            if (insn instanceof FieldInsnNode f && f.owner.equals(ROOT + "utils/ModListUtil")) {
                assertNull(flag, "nested dependency gate");
                flag = f.name;
                var jump = assertInstanceOf(JumpInsnNode.class, f.getNext());
                assertEquals(IFEQ, jump.getOpcode());
                end = jump.label;
            }
            if (insn instanceof MethodInsnNode call && call.owner.startsWith(ROOT + "compat/")) {
                assertNotNull(flag, "unguarded integration " + call.owner);
                assertEquals("register", call.name);
                gates.add(flag + " " + call.owner.substring(ROOT.length()));
            }
        }
        assertNull(flag);
        assertEquals(List.of(
                "ISSLoaded compat/IronsSpellBooks/IssCompat",
                "IDLoaded compat/Immortalers_Delight/Immortalers_Delight_Compat",
                "GTLoaded compat/Goety/GoetyCompat",
                "CALoaded compat/Cataclysm/CataclysmCompat",
                "IceandfireLoaded compat/Iceandfire/Iceandfire_Compat",
                "CloudertinkerLoaded compat/Cloudertinker/CTCompat",
                "CreateLoaded compat/Create/CreateCompat"), gates);
        var expected = List.of(
                List.of("Iss_MODIFIERS","Iss_MODEFFECTS","ISS_ENTITIES","listen onEntityAttributes","ISS_FLUIDS","ISS_ITEMS",
                        "org.mylove.tprt.compat.IronsSpellBooks.hooks.TprtIssEvents"),
                List.of("Id_MODIFIERS","ID_ITEMS"),
                List.of("Goety_MODIFIERS"),
                List.of("Cataclysm_MODIFIERS","CATACLYSM_RECIPE_SERIALIZERS","CATACLYSM_ENTITIES",
                        "CursedSpiritArrowModifier.registerEvents","Cataclysm_MODEFFECTS","CATACLYSM_ITEMS","CATACLYSM_FLUIDS"),
                List.of("Iceandfire_MODIFIERS","ICEANDFIRE_ITEMS","ICEANDFIRE_FLUIDS"),
                List.of("CT_MODIFIERS"),
                List.of("CREATE_MODIFIERS","CREATE_ITEMS","CREATE_FLUIDS"));
        for (int i = 0; i < gates.size(); i++) {
            assertEquals(expected.get(i), actions(gates.get(i).split(" ")[1], "register"), gates.get(i));
        }
    }
}
