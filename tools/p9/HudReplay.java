import java.io.*;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import com.sun.management.ThreadMXBean;

/** Compile the real draw methods against a recording surface. No OpenGL context or running game needed. */
public final class HudReplay {
    // @renderer

    record Player(float getHealth, float getMaxHealth, float getAbsorptionAmount) {}

    static final class Mth {
        static int clamp(int v, int min, int max) {
            return Math.min(max, Math.max(min, v));
        }
        static float clamp(float v, float min, float max) {
            return Math.min(max, Math.max(min, v));
        }
    }

    static final class what_do_you_do_at_the_end_of_the_world {
        static float getSecondQuestionHpRatio(int level) {
            return Mth.clamp(.50f + .03f * Math.max(0, level - 1), .50f, .75f);
        }
    }

    record Component(String text) {
        static Component translatable(String key, Object... args) {
            return new Component(key + Arrays.toString(args));
        }
    }

    static final class Font {
        int factor;
        int width(String label) { return label.length() * factor; }
        int width(Component label) { return width(label.text()); }
    }

    static final class GuiGraphics {
        final PrintWriter out;
        long digest;
        int commands;
        int depth;
        GuiGraphics(PrintWriter out) { this.out = out; }
        void fill(int x1, int y1, int x2, int y2, int color) {
            if (out != null) out.println("box " + x1 + " " + y1 + " " + x2 + " " + y2 + " " + color);
            commands++;
            digest = digest * 31 + color + x1 * 7 + y1 + x2 * 19 + y2;
        }
        GuiGraphics pose() { return this; }
        void pushPose() { depth++; if (out != null) out.println("push"); }
        void scale(float x, float y, float z) { if (out != null) out.println("scale " + x + " " + y + " " + z); }
        void popPose() { depth--; if (out != null) out.println("pop"); }
        void drawString(Font font, Object label, int x, int y, int color, boolean shadow) {
            if (out != null) out.println("text " + label + " " + x + " " + y + " " + color + " " + shadow);
            commands++;
            digest = digest * 31 + label.hashCode() + color + x + y;
        }
    }

    static void sync(int mode) {
        int phase = mode < 3 ? mode + 1 : 1;
        ChthollySyncData.setClient(new ChthollySyncData(mode < 3 ? 2 : 0, phase, mode % 2 == 0 ? 35 : 0,
                59, 0, mode == 3, mode == 3 ? 48 : 0, 0, mode == 3 ? 61 : 0, 0, false, 0, 0, 0, 0, 0, 0, 0, ""));
        PoolSyncData.setClient(new PoolSyncData(mode >= 4 && mode != 9,
                mode == 4 || mode == 6 ? 198 : 0, mode == 5 || mode == 6 ? 22 : 0, 42));
    }

    static List<StatusEntry> entries(int n, int shift, int timer) {
        var rows = new ArrayList<StatusEntry>();
        for (int i = 0; i < n; i++) {
            int id = (i + shift) % 9;
            rows.add(new StatusEntry("effect." + id, Category.values()[i % 3],
                    Component.translatable("effect." + i), i % 4 == 0 ? null : "×" + i,
                    timer - i, (i - 1) * .2f, 0xff102030 + i * 13));
        }
        return rows;
    }

    static void trace(Path output) throws Exception {
        try (var log = new PrintWriter(Files.newBufferedWriter(output, StandardCharsets.UTF_8))) {
            var g = new GuiGraphics(log);
            var font = new Font();
            var draw = new Drawing();
            int frames = 0;
            for (var locale : List.of(Locale.US, Locale.GERMANY, Locale.forLanguageTag("ar-EG"))) {
                Locale.setDefault(Locale.Category.FORMAT, locale);
                for (int tick = 0; tick < 64; tick++) {
                    if (tick == 32) draw.clear();
                    var rows = entries(new int[]{0, 1, 7, 8, 10, 9, 2, 8}[tick / 8], tick / 13,
                            new int[]{61, 60, 59, 8, 4, 3, 1, 0}[tick % 8]);
                    for (int frame = 0; frame < 4; frame++) {
                        font.factor = 4 + frame;
                        sync((tick + frame) % 10);
                        float hp = new float[]{1, 6.6f, 10.6f, 24}[frame];
                        var player = new Player(hp, 20, frame == 3 ? 1.75f : 0f);
                        int now = tick % 32 + 10000;
                        log.println("frame " + frames++);
                        draw.renderTopDestinyBar(g, font, player, now, 320 + frame * 71);
                        if (rows.isEmpty()) draw.clear();
                        else draw.renderLeftStatusFeed(g, font, rows, now, 180 + frame * 80);
                        if (g.depth != 0) throw new AssertionError("pose leak");
                    }
                }
            }
            if (log.checkError()) throw new IOException("trace failed");
            System.out.println(frames + " frames, " + g.commands + " rectangles and labels");
        }
    }

    static volatile long sink;
    public static void main(String[] args) throws Exception {
        Locale.setDefault(Locale.US);
        if (!args[0].equals("bench")) {
            trace(Path.of(args[0]));
            return;
        }
        var memory = ManagementFactory.getPlatformMXBean(ThreadMXBean.class);
        if (!memory.isThreadAllocatedMemoryEnabled()) memory.setThreadAllocatedMemoryEnabled(true);
        long thread = Thread.currentThread().getId();
        var g = new GuiGraphics(null);
        var font = new Font();
        font.factor = 6;
        var draw = new Drawing();
        var player = new Player(10.6f, 20, 1.75f);
        for (int n : new int[]{1, 8}) {
            sync(6);
            List<List<StatusEntry>> snapshots = new ArrayList<>();
            for (int i = 0; i < 20; i++) snapshots.add(entries(n, 0, 90 - i));
            for (int run = -20; run < 41; run++) {
                long start = System.nanoTime();
                long before = memory.getThreadAllocatedBytes(thread);
                for (int f = 0; f < 480; f++) {
                    long tick = 10000L + (run + 20) * 80L + f / 6;
                    draw.renderTopDestinyBar(g, font, player, tick, 512);
                    draw.renderLeftStatusFeed(g, font, snapshots.get((int)(tick / 20 % 20)), tick, 360);
                }
                long bytes = memory.getThreadAllocatedBytes(thread) - before;
                long ns = System.nanoTime() - start;
                sink = g.digest;
                if (run >= 0) System.out.println(n + "," + run + "," + ns + "," + bytes + "," + sink);
            }
        }
    }
}
