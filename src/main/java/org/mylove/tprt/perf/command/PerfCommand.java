package org.mylove.tprt.perf.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.mylove.tprt.Tprt;
import org.mylove.tprt.perf.cache.TprtEntityStateCache;
import org.mylove.tprt.perf.ops.NativeOpsBridge;
import org.mylove.tprt.perf.ops.TprtNativeOps;
import org.mylove.tprt.pool.PoolEngine;

import java.util.Locale;
import java.util.Random;

/**
 * Runtime diagnostics and control command:
 * {@code /tprt perf status | mode <auto|native|java> | threshold <opId> <n> | bench [batch] [iters] | reset}
 */
@Mod.EventBusSubscriber(modid = Tprt.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class PerfCommand {

    private PerfCommand() {
    }

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
        dispatcher.register(
                Commands.literal("tprt")
                        .then(Commands.literal("perf")
                                .requires(src -> src.hasPermission(0))
                                .then(Commands.literal("status")
                                        .executes(ctx -> showStatus(ctx.getSource())))
                                .then(Commands.literal("mode")
                                        .then(Commands.argument("mode", StringArgumentType.word())
                                                .executes(ctx -> setMode(ctx.getSource(), StringArgumentType.getString(ctx, "mode")))))
                                .then(Commands.literal("threshold")
                                        .then(Commands.argument("opId", StringArgumentType.string())
                                                .then(Commands.argument("value", IntegerArgumentType.integer(1, 10000))
                                                        .executes(ctx -> setThreshold(
                                                                ctx.getSource(),
                                                                StringArgumentType.getString(ctx, "opId"),
                                                                IntegerArgumentType.getInteger(ctx, "value"))))))
                                .then(Commands.literal("bench")
                                        .executes(ctx -> runBench(ctx.getSource(), 128, 2000))
                                        .then(Commands.argument("batch", IntegerArgumentType.integer(4, 16384))
                                                .executes(ctx -> runBench(
                                                        ctx.getSource(),
                                                        IntegerArgumentType.getInteger(ctx, "batch"),
                                                        2000))
                                                .then(Commands.argument("iters", IntegerArgumentType.integer(10, 50000))
                                                        .executes(ctx -> runBench(
                                                                ctx.getSource(),
                                                                IntegerArgumentType.getInteger(ctx, "batch"),
                                                                IntegerArgumentType.getInteger(ctx, "iters"))))))
                                .then(Commands.literal("reset")
                                        .executes(ctx -> resetMetrics(ctx.getSource()))))
        );
    }

    private static int showStatus(CommandSourceStack src) {
        src.sendSuccess(() -> Component.literal("[TPRT Perf] Backend=" + PoolEngine.backend().backendName()
                + " | OpsEngine=" + NativeOpsBridge.describeCapabilities()
                + " | Mode=" + TprtNativeOps.getMode().name())
                .withStyle(ChatFormatting.AQUA), false);

        for (TprtNativeOps.OperatorHandle op : TprtNativeOps.listOperators()) {
            var m = op.metrics();
            long avgNativeNs = m.nativeCalls() > 0 ? m.nativeNanos() / m.nativeCalls() : 0;
            long avgJavaNs = m.javaCalls() > 0 ? m.javaNanos() / m.javaCalls() : 0;
            src.sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
                    " - %s (threshold=%d): total=%d, native=%d (~%d ns), java=%d (~%d ns), lastBatch=%d",
                    op.id(), op.nativeThreshold(), m.totalCalls(),
                    m.nativeCalls(), avgNativeNs, m.javaCalls(), avgJavaNs, m.lastBatchSize()))
                    .withStyle(ChatFormatting.GRAY), false);
        }

        var c = TprtEntityStateCache.snapshotTelemetry();
        src.sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
                "[TPRT Cache] curioTickSkips=%d, curioTickRuns=%d, curioRebuilds=%d (tracked=%d) | armorHits=%d, armorRebuilds=%d (tracked=%d) | buffSkips=%d (active=%d)",
                c.curioTickSkips(), c.curioTickDispatches(), c.curioCacheRebuilds(), c.trackedServerCurios(),
                c.armorCacheHits(), c.armorCacheRebuilds(), c.trackedServerArmor(),
                c.buffTickSkips(), c.trackedGirigEntities()))
                .withStyle(ChatFormatting.GREEN), false);
        return 1;
    }

    private static int setMode(CommandSourceStack src, String modeName) {
        TprtNativeOps.ExecutionMode next = TprtNativeOps.ExecutionMode.parse(modeName);
        TprtNativeOps.setMode(next);
        src.sendSuccess(() -> Component.literal("[TPRT Perf] Ops execution mode -> " + next.name())
                .withStyle(ChatFormatting.YELLOW), false);
        return 1;
    }

    private static int setThreshold(CommandSourceStack src, String opId, int threshold) {
        TprtNativeOps.OperatorHandle handle = TprtNativeOps.get(opId);
        if (handle == null) {
            src.sendFailure(Component.literal("[TPRT Perf] Unknown operator: " + opId));
            return 0;
        }
        handle.setNativeThreshold(threshold);
        src.sendSuccess(() -> Component.literal("[TPRT Perf] " + opId + " native threshold -> " + threshold)
                .withStyle(ChatFormatting.YELLOW), false);
        return 1;
    }

    private static int runBench(CommandSourceStack src, int batch, int iters) {
        Random rng = new Random(42L);
        TprtNativeOps.SpatialScratch scratch = TprtNativeOps.scratch(batch);
        double[] px = scratch.px;
        double[] py = scratch.py;
        double[] pz = scratch.pz;
        int[] out = scratch.indices;
        for (int i = 0; i < batch; i++) {
            double x = (rng.nextDouble() - 0.5) * 32.0;
            double y = (rng.nextDouble() - 0.5) * 16.0;
            double z = rng.nextDouble() * 32.0;
            px[i] = x;
            py[i] = y;
            pz[i] = z;
            scratch.setPoint(i, x, y, z);
        }
        double cosLimit = Math.cos(Math.atan2(6.0, 24.0));

        // Warmup
        for (int i = 0; i < 100; i++) {
            TprtNativeOps.coneFilterIndicesJava(batch, px, py, pz, 0, 0, 0, 0, 0, 1, 0.5, 24.0, cosLimit, out);
        }

        long jStart = System.nanoTime();
        int jCheck = 0;
        for (int i = 0; i < iters; i++) {
            jCheck ^= TprtNativeOps.coneFilterIndicesJava(batch, px, py, pz, 0, 0, 0, 0, 0, 1, 0.5, 24.0, cosLimit, out);
        }
        long jElapsed = System.nanoTime() - jStart;

        String nativeReport;
        if (NativeOpsBridge.isAvailable()) {
            boolean useDirect = NativeOpsBridge.isDirectOpsAvailable();
            for (int i = 0; i < 100; i++) {
                if (useDirect) {
                    TprtNativeOps.coneFilterIndicesNativeDirect(batch, scratch, 0, 0, 0, 0, 0, 1, 0.5, 24.0, cosLimit);
                } else {
                    TprtNativeOps.coneFilterIndicesNativeDirect(batch, px, py, pz, 0, 0, 0, 0, 0, 1, 0.5, 24.0, cosLimit, out);
                }
            }
            long nStart = System.nanoTime();
            int nCheck = 0;
            for (int i = 0; i < iters; i++) {
                nCheck ^= useDirect
                        ? TprtNativeOps.coneFilterIndicesNativeDirect(batch, scratch, 0, 0, 0, 0, 0, 1, 0.5, 24.0, cosLimit)
                        : TprtNativeOps.coneFilterIndicesNativeDirect(batch, px, py, pz, 0, 0, 0, 0, 0, 1, 0.5, 24.0, cosLimit, out);
            }
            long nElapsed = System.nanoTime() - nStart;
            double speedup = (double) jElapsed / Math.max(1L, nElapsed);
            nativeReport = String.format(Locale.ROOT,
                    "Native (%s): %d ns/op (%.2fx vs Java, checksumMatch=%s)",
                    NativeOpsBridge.describeCapabilities(), nElapsed / iters, speedup, (nCheck == jCheck));
        } else {
            nativeReport = "Native unavailable (" + NativeOpsBridge.describeCapabilities() + ")";
        }

        final String finalNative = nativeReport;
        final long jPerOp = jElapsed / iters;
        src.sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
                "[TPRT Bench] batch=%d, iters=%d | Java: %d ns/op | %s",
                batch, iters, jPerOp, finalNative)).withStyle(ChatFormatting.GOLD), false);
        return 1;
    }

    private static int resetMetrics(CommandSourceStack src) {
        TprtNativeOps.resetAllMetrics();
        TprtEntityStateCache.resetTelemetry();
        src.sendSuccess(() -> Component.literal("[TPRT Perf] Metrics cleared.")
                .withStyle(ChatFormatting.GRAY), false);
        return 1;
    }
}
