package org.mylove.tprt.p0;

import com.google.gson.Gson;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Husk;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.UUID;

/** Observe actual server queries at multiple flight positions, with a previously hit target excluded. */
final class MovingArrowProfile {
    private static final int WARM = 64, ROUNDS = 121;
    private record Flight(Vec3 start, Vec3 direction, LivingEntity winner) {}

    private static void library(ClassLoader loader, String expected) throws Exception {
        try (var file = loader.getResourceAsStream(System.getProperty("tprt.p7.library"))) {
            if (file == null) throw new AssertionError("native resource missing");
            String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(file.readAllBytes()));
            if (!hash.equals(System.getProperty(expected))) throw new AssertionError("unexpected library for " + expected);
        }
    }

    private static long measure(PairedWorld.Target t, Player p, Flight[] flights, Set<UUID> hit, int calls)
            throws Throwable {
        long start = System.nanoTime();
        for (int i = 0; i < calls; i++) {
            Flight f = flights[i & 15];
            var found = (LivingEntity) t.find.invokeExact(p, f.start, f.direction, hit);
            if (found != f.winner) throw new AssertionError("wrong target at flight " + (i & 15));
        }
        return System.nanoTime() - start;
    }

    static void movingQueries(GameTestHelper h, PairedWorld.Other peer) throws Throwable {
        var level = h.getLevel();
        var player = h.makeMockPlayer();
        PriorityWorldTests.positionObserver(h, player, 96);
        var eye = player.getEyePosition();
        boolean candidate = Boolean.getBoolean("tprt.p7.host");
        var host = MovingArrowProfile.class.getClassLoader();
        var mobs = new ArrayList<Husk>();
        var rows = new ArrayList<long[]>();
        var winners = new ArrayList<Long>();
        var rng = new SplittableRandom(74287);
        try {
            library(host, "tprt.p7.hostHash");
            library(peer, "tprt.p7.peerHash");
            var old = new PairedWorld.Target(candidate ? peer : host);
            var next = new PairedWorld.Target(candidate ? host : peer);
            h.assertTrue(old.metric != next.metric, "shared native path");
            for (int n : new int[]{12, 32, 64, 128, 256, 512}) {
                for (int i = mobs.size(); i <= n; i++) {
                    var mob = new Husk(EntityType.HUSK, level);
                    mob.setUUID(new UUID(0x545052545037L, i));
                    mob.setNoAi(true);
                    mob.setSilent(true);
                    double z = i == 0 ? 2 : i % 7 == 0 ? -1 : rng.nextDouble(3, 12);
                    double dx = i == 0 ? 0 : i % 3 == 0 ? rng.nextDouble(-6, 6) : z * rng.nextDouble(-.23, .23);
                    double dy = i == 0 ? 0 : rng.nextDouble(-1, 1);
                    mob.moveTo(eye.x + dx, eye.y + dy - mob.getBbHeight() * .5, eye.z + z, 0, 0);
                    h.assertTrue(level.addFreshEntity(mob), "spawn " + i);
                    mobs.add(mob);
                }
                var hit = Set.of(mobs.get(0).getUUID());
                var flights = new Flight[16];
                for (int i = 0; i < flights.length; i++) {
                    Vec3 start = eye.add(.25 * (i % 4 - 1), -.1, i * .4);
                    Vec3 direction = new Vec3(.1 * (i % 5 - 2), .02, 1).normalize();
                    var expected = (LivingEntity) old.find.invokeExact(player, start, direction, hit);
                    h.assertTrue(expected != null && !hit.contains(expected.getUUID()), "lost usable target");
                    winners.add(expected.getUUID().getLeastSignificantBits());
                    flights[i] = new Flight(start, direction, expected);
                }
                long beforeOld = old.value("nativeCalls"), beforeNew = next.value("nativeCalls");
                int calls = 32768 / n;
                for (int r = -WARM; r < ROUNDS; r++) {
                    boolean aFirst = (r & 1) == 0;
                    long a = measure(aFirst ? old : next, player, flights, hit, calls);
                    long b = measure(aFirst ? next : old, player, flights, hit, calls);
                    if (r >= 0) rows.add(new long[]{n, r, calls, aFirst ? a : b, aFirst ? b : a});
                }
                int total = (WARM + ROUNDS) * calls;
                h.assertTrue(old.value("nativeCalls") - beforeOld == total && next.value("nativeCalls") - beforeNew == total
                        && old.value("lastBatchSize") == n && next.value("lastBatchSize") == n, "backend or count " + n);
            }
        } finally {
            mobs.forEach(Husk::discard);
        }
        Files.writeString(Path.of(System.getProperty("tprt.p7.moving")), new Gson().toJson(
                Map.of("candidate", candidate, "warmup", WARM, "samples", rows, "winners", winners)));
        h.succeed();
    }
}
