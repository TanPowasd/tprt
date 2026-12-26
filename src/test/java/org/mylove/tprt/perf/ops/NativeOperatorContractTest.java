package org.mylove.tprt.perf.ops;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.mylove.tprt.pool.NativeLibraryLoader;
import org.mylove.tprt.pool.PoolEngine;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mylove.tprt.perf.ops.TprtNativeOps.ExecutionMode.*;

/** Fixed v1 outputs, independent of both the Java implementation and the native implementation. */
class NativeOperatorContractTest {
    private static final String PROFILE = System.getProperty("tprt.contract.profile", "bundled");
    private static final boolean JAVA_ONLY = PROFILE.equals("java");
    private static final int GUARD = -777;
    private static JsonObject spec;
    private static JsonArray cases;

    @BeforeAll static void checkBackend() throws IOException {
        spec = JsonParser.parseString(Files.readString(Path.of("contracts/native/v1.json"))).getAsJsonObject();
        cases = JsonParser.parseString(Files.readString(Path.of("contracts/cases/operators-v1.json"))).getAsJsonArray();
        assertEquals(!JAVA_ONLY, PoolEngine.isNativeActive(), NativeLibraryLoader::getStatusReason);
        assertEquals(!JAVA_ONLY, NativeOpsBridge.isAvailable(), "unexpected fallback / ABI mismatch");
        int flags = NativeOpsBridge.getCapabilityFlags();
        System.out.println("P0 " + PROFILE + ": " + NativeOpsBridge.describeCapabilities() + ", flags=" + flags);
        if (JAVA_ONLY) {
            assertEquals(0, flags);
            assertFalse(NativeOpsBridge.isDirectOpsAvailable());
            return;
        }
        var bits = spec.getAsJsonObject("capabilityBits");
        assertEquals(spec.getAsJsonObject("versions").get("ops").getAsInt(), NativeOpsBridge.nativeGetOpsAbiVersion());
        int direct = bits.get("DIRECT").getAsInt();
        int c = bits.get("C").getAsInt();
        int cpu = bits.get("AVX2").getAsInt() | bits.get("FMA").getAsInt();
        assertEquals(direct, flags & direct);
        assertEquals(0, flags & ~(direct | c | cpu));
        if (PROFILE.equals("rust")) assertEquals(direct, flags, "C-free Rust test loaded a different library");
        if (PROFILE.equals("bundled") && Boolean.getBoolean("tprt.contract.requireC")) {
            assertEquals(c, flags & c, "expected linked C kernels");
        }
    }

    @TestFactory List<DynamicTest> sharedCases() {
        List<DynamicTest> tests = new ArrayList<>();
        for (var row : cases) {
            var v = row.getAsJsonObject();
            tests.add(DynamicTest.dynamicTest(PROFILE + "/" + v.get("name").getAsString(), () -> {
                var saved = TprtNativeOps.getMode();
                try {
                    for (var mode : TprtNativeOps.ExecutionMode.values()) {
                        TprtNativeOps.setMode(mode);
                        execute(v, false);
                        if (v.has("points")) execute(v, true);
                    }
                } finally {
                    TprtNativeOps.setMode(saved);
                }
            }));
        }
        return tests;
    }

    private static double[] numbers(JsonArray values) {
        return IntStream.range(0, values.size()).mapToDouble(i -> values.get(i).getAsDouble()).toArray();
    }

    private static void execute(JsonObject v, boolean direct) {
        String op = v.get("op").getAsString();
        var dispatcher = TprtNativeOps.get("tprt:" + op);
        var input = v.getAsJsonArray(v.has("points") ? "points" : "values");
        int n = input.size();
        var mode = TprtNativeOps.getMode();
        boolean useNative = !JAVA_ONLY && (mode == FORCE_NATIVE || mode == AUTO && n >= dispatcher.nativeThreshold());
        var metrics = dispatcher.metrics();
        long nativeBefore = metrics.nativeCalls(), javaBefore = metrics.javaCalls();
        var expected = v.get(useNative && v.has("nativeExpected") ? "nativeExpected" : "expected");
        String label = op + " " + mode + (direct ? " direct" : " array");
        var a = numbers(v.getAsJsonArray("args"));

        if (op.equals("batch_softcap_scale")) {
            float[] values = new float[n], out = new float[n + 1];
            Arrays.fill(out, GUARD);
            for (int i = 0; i < n; i++) values[i] = input.get(i).getAsFloat();
            float[] saved = values.clone();
            TprtNativeOps.batchSoftcapScale(n, values, (float)a[0], (float)a[1], (float)a[2], out);
            assertArrayEquals(saved, values, label + " changed input");
            assertEquals(n, expected.getAsJsonArray().size());
            for (int i = 0; i < n; i++) assertEquals(expected.getAsJsonArray().get(i).getAsFloat(), out[i], label + "[" + i + "]");
            assertEquals(GUARD, out[n], label + " trailing write");
        } else {
            var scratch = new TprtNativeOps.SpatialScratch();
            scratch.ensureCapacity(n + 1);
            double[] x = new double[n], y = new double[n], z = new double[n], ey = new double[n];
            int[] indices = new int[n + 1];
            Arrays.fill(indices, GUARD);
            for (int i = 0; i <= n; i++) scratch.directIndices.put(i, GUARD);
            for (int i = 0; i < n; i++) {
                double[] p = numbers(input.get(i).getAsJsonArray());
                x[i] = p[0]; y[i] = p[1]; z[i] = p[2]; ey[i] = p.length == 4 ? p[3] : -13;
                scratch.setPointWithEye(i, x[i], y[i], z[i], ey[i]);
            }
            switch (op) {
                case "cone_filter" -> {
                    int count = direct
                            ? TprtNativeOps.coneFilterIndices(n, scratch, a[0],a[1],a[2],a[3],a[4],a[5],a[6],a[7],a[8])
                            : TprtNativeOps.coneFilterIndices(n, x,y,z, a[0],a[1],a[2],a[3],a[4],a[5],a[6],a[7],a[8], indices);
                    var order = expected.getAsJsonArray();
                    assertEquals(order.size(), count, label);
                    for (int i = 0; i <= n; i++) {
                        assertEquals(i < count ? order.get(i).getAsInt() : GUARD,
                                direct ? scratch.indexAt(i) : indices[i], label + "[" + i + "]");
                    }
                }
                case "cone_best_prioritized" -> {
                    int selected = direct
                            ? TprtNativeOps.coneBestPrioritized(n, scratch, a[0],a[1],a[2],a[3],a[4],a[5],a[6],a[7],a[8],a[9],a[10])
                            : TprtNativeOps.coneBestPrioritized(n, x,y,z,ey, a[0],a[1],a[2],a[3],a[4],a[5],a[6],a[7],a[8],a[9],a[10]);
                    assertEquals(expected.getAsInt(), selected, label);
                }
                case "aim_cone_best" -> {
                    int selected = direct
                            ? TprtNativeOps.aimConeBest(n, scratch, a[0],a[1],a[2],a[3],a[4],a[5],a[6],a[7],a[8],a[9],a[10],a[11],a[12],a[13],a[14])
                            : TprtNativeOps.aimConeBest(n, x,y,z, a[0],a[1],a[2],a[3],a[4],a[5],a[6],a[7],a[8],a[9],a[10],a[11],a[12],a[13],a[14]);
                    assertEquals(expected.getAsInt(), selected, label);
                }
                default -> fail("Unrecognized operator " + op);
            }
            for (int i = 0; i < n; i++) {
                var p = input.get(i).getAsJsonArray();
                for (int j = 0; j < p.size(); j++) {
                    assertEquals(p.get(j).getAsDouble(), scratch.directDoubles.get(j * scratch.stride + i), label + " direct input");
                    assertEquals(p.get(j).getAsDouble(), (new double[]{x[i], y[i], z[i], ey[i]})[j], label + " array input");
                }
            }
        }
        assertEquals(useNative ? 1 : 0, metrics.nativeCalls() - nativeBefore, label + " native route");
        assertEquals(useNative ? 0 : 1, metrics.javaCalls() - javaBefore, label + " Java route");
    }

    @Test void dispatchAtThresholdAndTailSizes() {
        var previous = TprtNativeOps.getMode();
        try {
            TprtNativeOps.setMode(AUTO);
            for (var entry : spec.getAsJsonObject("operators").entrySet()) {
                String op = entry.getKey();
                int threshold = entry.getValue().getAsJsonObject().get("threshold").getAsInt();
                assertEquals(threshold, TprtNativeOps.get("tprt:" + op).nativeThreshold());
                for (int n : new int[]{1, 3, 4, 7, 8, threshold-1, threshold, threshold+1, 64, 65, 512}) {
                    var v = new JsonObject();
                    v.addProperty("op", op);
                    var inputs = new JsonArray();
                    var outputs = new JsonArray();
                    boolean scale = op.equals("batch_softcap_scale");
                    for (int i = 0; i < n; i++) {
                        if (scale) {
                            inputs.add(i * 4);
                            outputs.add(i);
                        } else {
                            var row = new JsonArray();
                            row.add(0); row.add(0); row.add(2);
                            if (op.equals("cone_best_prioritized")) row.add(0);
                            inputs.add(row);
                            outputs.add(i);
                        }
                    }
                    v.add(scale ? "values" : "points", inputs);
                    v.add("args", JsonParser.parseString(switch (op) {
                        case "cone_filter" -> "[0,0,0, 0,0,1, 1,3,1]";
                        case "cone_best_prioritized" -> "[0,0,0, 0,0,1, 1,3,1, 0.75,0.25]";
                        case "aim_cone_best" -> "[0,0,0, 0,0,1,1, 0,0,1, 0,0,1,1, 3]";
                        case "batch_softcap_scale" -> "[0.25,0,1024]";
                        default -> throw new AssertionError(op);
                    }));
                    if (scale || op.equals("cone_filter")) v.add("expected", outputs);
                    else v.addProperty("expected", 0);
                    execute(v, false);
                    if (!scale) execute(v, true);
                }
            }
        } finally {
            TprtNativeOps.setMode(previous);
        }
    }

    @Test void directBufferLayoutAcrossGrowth() {
        var layout = spec.getAsJsonObject("spatialScratch");
        var columns = layout.getAsJsonObject("columns");
        var s = new TprtNativeOps.SpatialScratch();
        assertEquals(layout.get("minimumStride").getAsInt(), s.stride);
        assertEquals("native", layout.get("byteOrder").getAsString());
        for (int n : new int[]{1,64,65,257,512}) {
            s.ensureCapacity(n);
            int stride = s.stride;
            assertTrue(stride >= n);
            assertEquals(0, stride % layout.get("strideMultiple").getAsInt());
            assertTrue(s.directBuffer.isDirect());
            assertEquals(0, s.directBuffer.alignmentOffset(0, layout.get("baseAlignmentBytes").getAsInt()));
            assertEquals(ByteOrder.nativeOrder(), s.directBuffer.order());
            assertEquals(stride * layout.get("bytesPerSlot").getAsInt(), s.directBuffer.capacity());
            int i = n - 1;
            s.setPointWithEye(i, 1.25, -2.5, 3.75, 4.125);
            String[] keys = {"x", "y", "z", "eyeY"};
            double[] values = {1.25, -2.5, 3.75, 4.125};
            for (int c = 0; c < keys.length; c++) {
                assertEquals(values[c], s.directBuffer.getDouble(stride * columns.get(keys[c]).getAsInt() + i * 8));
            }
            s.directBuffer.putInt(stride * columns.get("indices").getAsInt() + i * 4, 0xabcdef01);
            assertEquals(0xabcdef01, s.indexAt(i));
        }
    }

    @Test void emptyAndInvalidBuffersRespectV1Sentinels() {
        var ops = spec.getAsJsonObject("operators");
        int filter = ops.getAsJsonObject("cone_filter").get("empty").getAsInt();
        int best = ops.getAsJsonObject("cone_best_prioritized").get("empty").getAsInt();
        int aim = ops.getAsJsonObject("aim_cone_best").get("empty").getAsInt();
        var s = new TprtNativeOps.SpatialScratch();
        assertEquals(filter, TprtNativeOps.coneFilterIndices(0, s, 0,0,0,0,0,1,0,4,0));
        assertEquals(best, TprtNativeOps.coneBestPrioritized(0, s, 0,0,0,0,0,1,0,4,0,1,1));
        assertEquals(aim, TprtNativeOps.aimConeBest(0, s, 0,0,0,0,0,1,0,0,0,0,0,0,1,0,4));
        float[] untouched = {GUARD};
        TprtNativeOps.batchSoftcapScale(0, new float[0], 1, 0, 0, untouched);
        assertEquals(GUARD, untouched[0]);
        if (JAVA_ONLY) return;
        // Valid Java buffers with insufficient capacity, alignment, stride or direct capability.
        var misaligned = ByteBuffer.allocateDirect(73).position(1).slice();
        for (var buf : List.of(ByteBuffer.allocateDirect(71), misaligned, ByteBuffer.allocate(72), ByteBuffer.allocateDirect(72))) {
            int stride = buf.capacity() == 72 && buf.isDirect() && buf.alignmentOffset(0,8)==0 ? 1 : 2;
            for (int i = 0; i < buf.capacity(); i++) buf.put(i, (byte)0x55);
            assertEquals(filter, NativeOpsBridge.nativeConeFilterDirect(buf, stride, 2, 0,0,0,0,0,1,0,4,0));
            assertEquals(best, NativeOpsBridge.nativeConeBestPrioritizedDirect(buf, stride, 2, 0,0,0,0,0,1,0,4,0,1,1));
            assertEquals(aim, NativeOpsBridge.nativeAimConeBestDirect(buf, stride, 2, 0,0,0,0,0,1,0,0,0,0,0,0,1,0,4));
            for (int i = 0; i < buf.capacity(); i++) assertEquals((byte)0x55, buf.get(i));
        }
    }
}
