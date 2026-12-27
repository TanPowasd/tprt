import java.lang.management.ManagementFactory;
import java.util.*;
import java.util.function.BiPredicate;
import com.sun.management.ThreadMXBean;

/** Exercise the actual client subscriber and queue against synthetic levels and delayed entity spawns. */
public final class QueueReplay {
    // @queue

    @interface SubscribeEvent {}
    record SoulArrowVisualPacket(int entityId, UUID uuid) {}
    record AbstractArrow(UUID getUUID) {}

    static class Minecraft {
        static final Minecraft INSTANCE = new Minecraft();
        static Minecraft getInstance() { return INSTANCE; }
        ClientLevel level;
        boolean paused;
        boolean isPaused() { return paused; }
    }

    static class TickEvent {
        enum Phase { START, END }
        record ClientTickEvent(Phase phase) {}
    }

    static class SoulArrowTrail {
        static void tick(ClientLevel level) {
            trails++;
            recordEvent(-2);
        }
    }

    static class ClientLevel {
        Object[] entities = new Object[4200];
        Object getEntity(int index) {
            lookups++;
            recordEvent(index);
            return entities[index];
        }
    }

    static class SoulArrowVisuals {
        static void mark(AbstractArrow arrow) {
            marks++;
            recordEvent(arrow.getUUID().hashCode());
        }
    }

    static long digest;
    static int trails, lookups, marks;
    static volatile long sink;
    static boolean trace;
    static final TickEvent.ClientTickEvent START = new TickEvent.ClientTickEvent(TickEvent.Phase.START);
    static final TickEvent.ClientTickEvent END = new TickEvent.ClientTickEvent(TickEvent.Phase.END);

    static void recordEvent(int value) {
        if (trace) System.out.println(value);
        digest = 31 * digest + value;
    }

    static void changeWorld(ClientLevel level) {
        Minecraft.INSTANCE.level = level;
        SoulArrowVisualClient.tick(START);
        SoulArrowVisualClient.tick(END);
    }

    static void delayed() {
        trace = true;
        var random = new SplittableRandom(99625);
        for (int dimension = 0; dimension < 5; dimension++) {
            changeWorld(null);
            var level = new ClientLevel();
            changeWorld(level);
            for (int tick = 0; tick < 232; tick++) {
                Minecraft.INSTANCE.paused = tick % 9 == 0;
                for (int i = 0; i < 4; i++) {
                    int slot = random.nextInt(128);
                    var id = new UUID(dimension, slot);
                    switch (random.nextInt(6)) {
                        case 0 -> level.entities[slot] = new AbstractArrow(id);
                        case 1 -> level.entities[slot] = new AbstractArrow(new UUID(dimension + 1, slot));
                        case 2 -> level.entities[slot] = null;
                        case 3 -> level.entities[slot] = new Object();
                        default -> SoulArrowVisualClient.accept(new SoulArrowVisualPacket(slot, id));
                    }
                }
                recordEvent(-1);
                SoulArrowVisualClient.tick(START);
                SoulArrowVisualClient.tick(END);
            }
        }
        System.out.println("lookups " + lookups + " marks " + marks + " trails " + trails);
    }

    public static void main(String[] args) {
        if (args[0].equals("trace")) {
            delayed();
            return;
        }
        var bean = ManagementFactory.getPlatformMXBean(ThreadMXBean.class);
        if (!bean.isThreadAllocatedMemoryEnabled()) bean.setThreadAllocatedMemoryEnabled(true);
        long thread = Thread.currentThread().getId();
        for (int n : new int[]{16, 128, 4096}) {
            for (int sample = -15; sample < 31; sample++) {
                changeWorld(new ClientLevel());
                for (int i = 0; i < n; i++) {
                    SoulArrowVisualClient.accept(new SoulArrowVisualPacket(i, new UUID(0, i)));
                }
                int before = lookups;
                long start = System.nanoTime();
                long allocated = bean.getThreadAllocatedBytes(thread);
                for (int tick = 0; tick < 101; tick++) SoulArrowVisualClient.tick(END);
                allocated = bean.getThreadAllocatedBytes(thread) - allocated;
                long ns = System.nanoTime() - start;
                if (lookups - before != 100 * n || marks != 0) throw new AssertionError("retry count");
                sink = digest;
                if (sample >= 0) System.out.println(n + "," + sample + "," + ns + "," + allocated + "," + digest);
            }
        }
    }
}
