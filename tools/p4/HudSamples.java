import jdk.jfr.consumer.RecordedEvent;
import jdk.jfr.consumer.RecordingFile;

import java.nio.file.Path;
import java.util.Set;

/** Count stack samples, never bytes or elapsed time. Includes warmup and steady ticks. */
class HudSamples {
    private static final Set<String> QUERIES = Set.of("hasElegyModifier", "hasHappiestGirlModifier", "hasSunSetsModifier");

    private static final class Counts {
        int hud;
        int fullDecode;
        int queryDecode;

        void accept(RecordedEvent event) {
            var stack = event.getStackTrace();
            if (stack == null) return;
            boolean load = false, sync = false, query = false, decoded = false;
            for (var frame : stack.getFrames()) {
                if (!frame.isJavaFrame()) continue;
                var method = frame.getMethod();
                var type = method.getType().getName();
                var name = method.getName();
                load |= type.equals("org.mylove.tprt.p0.HudLoad") && name.equals("tick");
                sync |= type.equals("org.mylove.tprt.common.chtholly.ChthollyHudSyncManager") && name.equals("onPlayerTick");
                query |= type.startsWith("org.mylove.tprt.Modifiers.re.") && QUERIES.contains(name);
                decoded |= type.equals("slimeknights.tconstruct.library.tools.nbt.ModifierNBT") && name.equals("readFromNBT");
            }
            if (load && sync) {
                hud++;
                if (decoded) fullDecode++;
                if (decoded && query) queryDecode++;
            }
        }

        void print(String kind) {
            if (hud == 0) throw new IllegalStateException("No HUD samples for " + kind);
            System.out.printf("%s  HUD=%d  fullDecode=%d  queryDecode=%d%n", kind, hud, fullDecode, queryDecode);
        }
    }

    public static void main(String[] files) throws Exception {
        if (files.length == 0) throw new IllegalArgumentException("Expected one or more JFR files");
        for (String file : files) {
            var execution = new Counts();
            var allocations = new Counts();
            try (var recording = new RecordingFile(Path.of(file))) {
                while (recording.hasMoreEvents()) {
                    var event = recording.readEvent();
                    var kind = event.getEventType().getName();
                    boolean cpu = kind.equals("jdk.ExecutionSample");
                    if (!cpu && !kind.equals("jdk.ObjectAllocationSample")) continue;
                    var thread = cpu ? event.getThread("sampledThread") : event.getThread();
                    if (thread != null && "Server thread".equals(thread.getJavaName())) {
                        (cpu ? execution : allocations).accept(event);
                    }
                }
            }
            System.out.println(file);
            execution.print("execution");
            allocations.print("allocation");
        }
    }
}
