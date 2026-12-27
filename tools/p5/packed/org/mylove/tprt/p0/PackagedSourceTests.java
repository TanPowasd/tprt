package org.mylove.tprt.p0;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.mylove.tprt.Tprt;
import org.mylove.tprt.pool.EntityPoolManager;
import org.mylove.tprt.common.modifier.TprtAllInOneModifier;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

@GameTestHolder("tprt")
@PrefixGameTestTemplate(false)
public class PackagedSourceTests {
    @GameTest(template = "p0")
    public static void classesAndResourcesFromReleaseJar(GameTestHelper h) throws Exception {
        var work = Path.of(System.getProperty("tprt.p5.packed"));
        for (Class<?> type : new Class<?>[]{Tprt.class, EntityPoolManager.class, TprtAllInOneModifier.class}) {
            var name = type.getName().replace('.', '/') + ".class";
            var source = type.getResource("/" + name);
            h.assertTrue(source != null && source.toString().replace('\\', '/').contains("p5/packed/"),
                    "unexpected class origin " + source);
            try (var stream = source.openStream()) {
                h.assertTrue(Arrays.equals(Files.readAllBytes(work.resolve("classes").resolve(name)), stream.readAllBytes()),
                        "class did not come from remapped JAR " + name);
            }
        }
        for (String name : new String[]{"assets/tprt/lang/zh_cn.json", "tprt.mixins.json", "tprt.refmap.json"}) {
            try (var stream = Tprt.class.getResourceAsStream("/" + name)) {
                h.assertTrue(stream != null && Arrays.equals(stream.readAllBytes(),
                        Files.readAllBytes(work.resolve("resources").resolve(name))), "packaged data drift " + name);
            }
        }
        h.succeed();
    }
}
