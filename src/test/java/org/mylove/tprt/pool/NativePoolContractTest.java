package org.mylove.tprt.pool;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mylove.tprt.pool.PoolBackend.*;

/** Replay immutable inputs in an isolated ledger. Every result is checked before the next write. */
class NativePoolContractTest {
    private static final Gson JSON = new Gson();
    private PoolBackend backend;
    private JsonObject cases;
    private UUID[] ids;
    private PoolPolicy policy;
    private int source;

    @BeforeEach void setup() throws IOException {
        cases = JsonParser.parseString(Files.readString(Path.of("contracts/cases/pool-v1.json"))).getAsJsonObject();
        ids = JSON.fromJson(cases.get("entities"), UUID[].class);
        backend = PoolEngine.backend();
        boolean javaOnly = System.getProperty("tprt.contract.profile", "bundled").equals("java");
        assertEquals(!javaOnly, backend.isNative(), NativeLibraryLoader::getStatusReason);
        if (!javaOnly) {
            var spec = JsonParser.parseString(Files.readString(Path.of("contracts/native/v1.json"))).getAsJsonObject();
            assertEquals(spec.getAsJsonObject("versions").get("pool").getAsInt(), NativePoolBridge.nativeGetAbiVersion());
        }
        backend.clearAll();
        backend.resetRules();
        backend.setGlobalSanitizeForPlayers(false);
        source = backend.internSource("minecraft:mob_attack", "DamageSource", "minecraft:zombie", "game.Tick");
        var p = cases.getAsJsonObject("policy");
        policy = PoolPolicy.builder().sanitizeEnabled(true)
                .deferRatio(f(p,"deferRatio")).emergencyHealRatio(f(p,"emergency"))
                .damageCapPerHit(f(p,"damageCap")).blacklistCapPerHit(f(p,"blacklistCap"))
                .damageDrainRate(f(p,"damageRate")).damageDrainFloor(f(p,"damageFloor"))
                .damageDrainInterval(p.get("damageInterval").getAsInt())
                .healDrainRate(f(p,"healRate")).healDrainFloor(f(p,"healFloor"))
                .healDrainInterval(p.get("healInterval").getAsInt()).build();
        backend.setPolicy(ids[0], true, policy);
    }

    @AfterEach void cleanup() {
        if (backend != null) {
            backend.resetRules();
            backend.clearAll();
        }
    }

    private static float f(JsonObject o, String field) {
        return o.get(field).getAsFloat();
    }

    @Test void orderedTransactionsAndResultFields() {
        var id = ids[0];
        int step = 0;
        for (var raw : cases.getAsJsonArray("sequence")) {
            var x = raw.getAsJsonObject();
            String op = x.get("op").getAsString();
            var expected = JSON.fromJson(x.get("result"), float[].class);
            String label = backend.backendName() + " step " + (++step) + " " + op;
            switch (op) {
                case "addDamage", "addHeal" -> {
                    var delta = op.equals("addDamage") ? backend.addDamagePool(id, true, f(x,"amount"))
                            : backend.addHealPool(id, true, f(x,"amount"));
                    assertEquals(new PoolDeltaOutcome(expected[0], expected[1], expected[2]), delta, label);
                }
                case "bridge" -> {
                    backend.setExternalBridgePool(id, true, f(x,"amount"));
                    assertEquals(new PoolLevels(expected[0],expected[1],expected[2]), backend.getPools(id), label);
                }
                case "damage" -> assertEquals(new DamageOutcome((int)expected[0],expected[1],expected[2],expected[3],
                        expected[4],expected[5]), backend.processIncomingDamage(id, source, f(x,"amount"), f(x,"hp"),
                        f(x,"max"), true, false), label);
                case "guard" -> assertEquals(new SetHealthOutcome((int)expected[0],expected[1],expected[2],expected[3],
                        expected[4],expected[5]), backend.processSetHealthGuard(id, source, f(x,"hp"), f(x,"target"),
                        f(x,"max"), true), label);
                case "heal" -> assertEquals(new HealOutcome(expected[0],expected[1],expected[2],expected[3],expected[4]),
                        backend.processIncomingHeal(id, f(x,"amount"), f(x,"hp"), f(x,"max"), f(x,"direct"),
                                f(x,"overflow"), true), label);
                default -> fail("Unknown transaction " + op);
            }
            assertEquals(new PoolLevels(0,0,0), backend.getPools(ids[1]), label + " leaked into another UUID");
        }
    }

    @Test void isolatedBatchRowsAndTickBoundaries() {
        backend.setPolicy(ids[1], false, policy);
        backend.addDamagePool(ids[0], true, 16);
        backend.addHealPool(ids[1], false, 8);
        long[] hi = Arrays.stream(ids).mapToLong(UUID::getMostSignificantBits).toArray();
        long[] lo = Arrays.stream(ids).mapToLong(UUID::getLeastSignificantBits).toArray();
        String[] fields = {"damage", "heal", "damagePool", "healPool"};
        for (var raw : cases.getAsJsonArray("batch")) {
            var step = raw.getAsJsonObject();
            long tick = step.get("tick").getAsLong();
            float[][] outputs = new float[4][ids.length + 1];
            for (var out : outputs) Arrays.fill(out, -777);
            backend.tickBatch(tick, ids.length, hi, lo, JSON.fromJson(step.get("hp"), float[].class),
                    new float[]{20,30,40}, new boolean[]{true,false,false},
                    outputs[0], outputs[1], outputs[2], outputs[3]);
            for (int i = 0; i < fields.length; i++) {
                String label = "tick " + tick + " / " + fields[i];
                assertArrayEquals(JSON.fromJson(step.get(fields[i]), float[].class),
                        Arrays.copyOf(outputs[i], ids.length), label);
                assertEquals(-777f, outputs[i][ids.length], label + " trailing write");
            }
        }
    }

    @Test void snapshotsRoundTripAcrossIndependentLedgers() {
        var id = ids[0];
        backend.addDamagePool(id, true, 12.5f);
        backend.addHealPool(id, true, 3.25f);
        var snapshot = backend.exportSnapshot(id);
        assertEquals(9.25f, snapshot.damagePool());
        assertEquals(0f, snapshot.healPool());
        PoolBackend other = new JavaFallbackPoolBackend();
        assertTrue(other.importSnapshot(id, true, snapshot.damagePool(), snapshot.healPool(), snapshot.checksum(), true));
        assertEquals(snapshot, other.exportSnapshot(id));
        other.addHealPool(id, true, 10);
        var surplus = other.exportSnapshot(id);
        backend.clearEntity(id);
        assertEquals(new PoolLevels(0,0,0), backend.getPools(id));
        assertTrue(backend.importSnapshot(id, true, surplus.damagePool(), surplus.healPool(), surplus.checksum(), true));
        assertEquals(new PoolLevels(0,.75f,0), backend.getPools(id));
    }

    @Test void ruleReloadAndNestedTokens() {
        var id = ids[0];
        int cause = backend.internSource("p0:phase", "DamageSource", "p0:sample", "test.source");
        assertEquals(TIER_NORMAL, backend.classifySource(cause));
        backend.addRule(TIER_BLACKLIST_WASH, KIND_MOD_NAMESPACE, "p0");
        assertEquals(TIER_BLACKLIST_WASH, backend.classifySource(cause));
        backend.beginToken(id);
        backend.beginToken(id);
        backend.endToken(id);
        assertEquals(new SetHealthOutcome(GUARD_ALLOW,1,0,0,0,0),
                backend.processSetHealthGuard(id,cause,20,1,20,true));
        backend.endToken(id);
        assertEquals(new SetHealthOutcome(GUARD_REVERT_AND_WASH,20,12,0,12,0),
                backend.processSetHealthGuard(id,cause,20,1,20,true));
        backend.resetRules();
        assertEquals(TIER_NORMAL, backend.classifySource(cause));
    }
}
