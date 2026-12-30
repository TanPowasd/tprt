package org.mylove.tprt.p0;

import com.google.gson.Gson;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Husk;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.io.IOException;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Compare the two native implementations in one actual level. Only read-only targeting is repeated. */
@GameTestHolder("tprt")
@PrefixGameTestTemplate(false)
public class PairedWorld {
    private static final String BASE = "org.mylove.tprt.";
    private static final String SOUL = BASE + "compat.Cataclysm.Modifiers.Soul_puncture";
    private static final int WARM = 64, SAMPLES = 121;

    // Both JARs contain byte-identical Soul_puncture classes. Use a second copy of the mapped class
    // to resolve the other build's JNI bridge, while keeping the same Minecraft entities and queries.
    static final class Other extends URLClassLoader {
        Other(Path jar) throws IOException {
            super(new URL[]{jar.toUri().toURL()}, PairedWorld.class.getClassLoader());
        }

        @Override public URL getResource(String name) {
            return name.startsWith("natives/") ? findResource(name) : super.getResource(name);
        }

        @Override protected synchronized Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            var type = findLoadedClass(name);
            if (type == null) {
                if (name.startsWith(SOUL)) {
                    String entry = name.replace('.', '/') + ".class";
                    try (var input = getParent().getResourceAsStream(entry)) {
                        if (input == null) throw new ClassNotFoundException(name);
                        var bytes = input.readAllBytes();
                        type = defineClass(name, bytes, 0, bytes.length);
                    } catch (IOException ex) {
                        throw new ClassNotFoundException(name, ex);
                    }
                } else if (name.startsWith(BASE + "perf.ops.") || name.startsWith(BASE + "pool.NativeLibraryLoader")
                        || name.startsWith(BASE + "pool.NativePoolBridge")) {
                    type = findClass(name);
                } else return super.loadClass(name, resolve);
            }
            if (resolve) resolveClass(type);
            return type;
        }
    }

    static final class Target {
        final MethodHandle find;
        final Object metric;

        Target(ClassLoader loader) throws Exception {
            var ops = loader.loadClass(BASE + "perf.ops.NativeOpsBridge");
            if (!ops.getMethod("getCapabilityFlags").invoke(null).equals(15)) throw new AssertionError("backend");
            var op = loader.loadClass(BASE + "perf.ops.TprtNativeOps").getField("AIM_CONE_BEST").get(null);
            metric = op.getClass().getMethod("metrics").invoke(op);
            var method = loader.loadClass(SOUL).getDeclaredMethod("findAimTarget",
                    Player.class, Vec3.class, Vec3.class, Set.class);
            method.setAccessible(true);
            find = MethodHandles.lookup().unreflect(method);
        }

        long value(String name) throws Exception {
            return (long) metric.getClass().getMethod(name).invoke(metric);
        }

        long measure(int calls, Player p, Vec3 eye, Vec3 flight, Set<UUID> hits, Husk expected) throws Throwable {
            long start = System.nanoTime();
            for (int i = 0; i < calls; i++) {
                var selected = (LivingEntity) find.invokeExact(p, eye, flight, hits);
                if (selected != expected) throw new AssertionError("wrong winner");
            }
            return System.nanoTime() - start;
        }
    }

    @GameTest(template = "p0", batch = "p5-pair", timeoutTicks = 600)
    public static void paired(GameTestHelper h) throws Throwable {
        boolean candidate = PairedWorld.class.getResource("/org/mylove/tprt/pool/PoolTickBatch.class") != null;
        h.assertTrue(candidate == Boolean.getBoolean("tprt.p5.candidate"), "wrong host");
        // P6 and P7 both contain the P5 batch class. The P7 driver verifies the two native
        // library hashes independently before comparing them under alternating hosts.
        if (System.getProperty("tprt.p7.host") != null) candidate = Boolean.getBoolean("tprt.p7.host");
        Player player = h.makeMockPlayer();
        var at = h.absolutePos(new BlockPos(2, 1, 2));
        player.moveTo(at.getX() + .5, at.getY() + 64, at.getZ() + .5, 0, 0);
        boolean p7 = System.getProperty("tprt.p7.host") != null;
        if (p7) PriorityWorldTests.positionObserver(h, player, 96);
        var eye = player.getEyePosition();
        var flight = new Vec3(0, 0, 1);
        Set<UUID> hits = Set.of();
        var entities = new ArrayList<Husk>();
        var rows = new ArrayList<long[]>();
        try (var other = new Other(Path.of(System.getProperty("tprt.p5.other")))) {
            if (System.getProperty("tprt.p7.host") != null) MovingArrowProfile.movingQueries(h, other);
            var host = new Target(PairedWorld.class.getClassLoader());
            var peer = new Target(other);
            h.assertTrue(host.metric != peer.metric, "JNI operations not isolated");
            var a = candidate ? peer : host;
            var b = candidate ? host : peer;
            for (int n : new int[]{12, 32, 64, 128, 256, 512}) {
                for (int i = entities.size(); i < n; i++) {
                    var mob = new Husk(EntityType.HUSK, h.getLevel());
                    mob.setUUID(new UUID(0x545052545035L, i));
                    mob.setNoAi(true);
                    mob.setSilent(true);
                    // Keep the P7 samples in a single ticking chunk even at the edge of a test area.
                    double z = i == 0 ? 2 : i % 4 == 0 ? (p7 ? -1 : -3) : 5 + i % (p7 ? 8 : 10);
                    mob.moveTo(player.getX() + (i == 0 ? 0 : (i % 9 - 4) * .2),
                            eye.y - mob.getBbHeight() * .5, player.getZ() + z, 0, 0);
                    h.assertTrue(h.getLevel().addFreshEntity(mob), "spawn " + i);
                    entities.add(mob);
                    if (p7) h.assertTrue(mob.chunkPosition().equals(player.chunkPosition())
                            && h.getLevel().getEntity(mob.getUUID()) == mob, "target not visible " + i);
                }
                int calls = 32768 / n;
                long beforeA = a.value("nativeCalls"), beforeB = b.value("nativeCalls");
                var winner = entities.get(0);
                for (int r = -WARM; r < SAMPLES; r++) {
                    boolean oldFirst = (r & 1) == 0;
                    long first = (oldFirst ? a : b).measure(calls, player, eye, flight, hits, winner);
                    long second = (oldFirst ? b : a).measure(calls, player, eye, flight, hits, winner);
                    if (r >= 0) rows.add(new long[]{n, r, calls, oldFirst ? first : second, oldFirst ? second : first});
                }
                int total = (WARM + SAMPLES) * calls;
                long callsA = a.value("nativeCalls") - beforeA, callsB = b.value("nativeCalls") - beforeB;
                long countA = a.value("lastBatchSize"), countB = b.value("lastBatchSize");
                h.assertTrue(callsA == total && callsB == total, "expected calls " + total + " got " + callsA + "/" + callsB);
                h.assertTrue(countA == n && countB == n, "expected candidates " + n + " got " + countA + "/" + countB);
            }
        } finally {
            entities.forEach(Husk::discard);
        }
        Files.writeString(Path.of(System.getProperty("tprt.p5.scene")), new Gson().toJson(
                Map.of("candidate", candidate, "warmup", WARM, "samples", rows)));
        h.succeed();
    }
}
