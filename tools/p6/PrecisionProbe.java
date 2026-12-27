import java.util.*;
import java.util.function.Consumer;

/**
 * Compile the unchanged class body with a controllable clock and a single optional item key.
 * No Forge registry mutations, no world, no game or third-party classes on this class path.
 */
public final class PrecisionProbe {
    // @modifier

    static class TprtAllInOneModifier { public boolean isNoLevels() { return false; } }
    interface IToolStackView {}
    interface ModifierEntry {}
    record ResourceLocation(String namespace, String key) {
        static ResourceLocation fromNamespaceAndPath(String ns, String key) { return new ResourceLocation(ns, key); }
    }
    static class Item {}
    record ItemStack(Item item) { boolean is(Item other) { return item == other; } }
    static class ForgeRegistries {
        static final ForgeRegistries ITEMS = new ForgeRegistries();
        Item sword;
        Item getValue(ResourceLocation key) {
            check(key.equals(new ResourceLocation("sakuratinker", "swift_sword")), "wrong lookup");
            return sword;
        }
    }
    static class System {
        static long now = 12345;
        static long currentTimeMillis() { return now; }
    }
    enum Attributes { ATTACK_DAMAGE }
    enum EventPriority { NORMAL }
    static class Level { boolean isClientSide; }
    static class LivingEntity {
        private final UUID id = UUID.randomUUID();
        final ItemStack[] hands = {new ItemStack(new Item()), new ItemStack(new Item())};
        ItemStack getItemInHand(int hand) { return hands[hand]; }
        UUID getUUID() { return id; }
    }
    static class Player extends LivingEntity {
        double power;
        final Level level = new Level();
        Level level() { return level; }
        double getAttributeValue(Attributes attribute) { return power; }
    }
    record ToolAttackContext(LivingEntity getAttacker, int getHand, LivingEntity getLivingTarget) {
        Player getPlayerAttacker() { return getAttacker instanceof Player p ? p : null; }
    }
    record Source(LivingEntity getEntity) {}
    static class LivingDamageEvent {
        final LivingEntity target;
        final Source source;
        float amount;
        LivingDamageEvent(LivingEntity target, LivingEntity owner, float amount) {
            this.target = target;
            this.source = new Source(owner);
            this.amount = amount;
        }
        LivingEntity getEntity() { return target; }
        Source getSource() { return source; }
        float getAmount() { return amount; }
        void setAmount(float amount) { this.amount = amount; }
    }
    static class MinecraftForge {
        static final MinecraftForge EVENT_BUS = new MinecraftForge();
        Consumer<LivingDamageEvent> handler;
        void addListener(EventPriority priority, boolean canceled, Class<LivingDamageEvent> type,
                         Consumer<LivingDamageEvent> callback) {
            check(!canceled && handler == null, "subscription");
            handler = callback;
        }
    }
    static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
    }

    static float hit(LivingEntity owner, int hand, LivingEntity target, float amount) {
        return new Precision_stab().getMeleeDamage(null, null, new ToolAttackContext(owner, hand, target), 99, amount);
    }
    static float finish(LivingEntity owner, LivingEntity target, float amount) {
        var event = new LivingDamageEvent(target, owner, amount);
        MinecraftForge.EVENT_BUS.handler.accept(event);
        return event.getAmount();
    }

    public static void main(String[] args) {
        var a = new Player();
        var b = new Player();
        var mob = new LivingEntity();
        var target = new LivingEntity();
        var swift = new Item();
        a.hands[1] = b.hands[0] = mob.hands[0] = new ItemStack(swift);
        a.power = 120;
        b.power = 40;
        check(hit(a, 1, target, 1) == 1, "missing registry entry");
        ForgeRegistries.ITEMS.sword = swift;
        check(hit(a, 0, target, 1) == 1 && hit(mob, 0, target, 1) == 1, "wrong hand or non-player");
        check(hit(a, 1, null, 1) == 12 && finish(a, target, 1) == 1, "no living target");
        a.level.isClientSide = true;
        check(hit(a, 1, target, 2) == 12 && finish(a, target, 1) == 1, "client must not persist");
        a.level.isClientSide = false;
        a.power = 0;
        check(hit(a, 1, target, -1) == -1, "zero attack");
        a.power = 120;
        check(hit(a, 1, target, 2) == 12, "attack power times 0.1");
        System.now += 1000;
        check(finish(mob, target, 1) == 1 && finish(b, target, 2) == 2, "other sources");
        check(finish(a, target, 1) == 12 && finish(a, target, 1) == 1, "1000 ms and single use");
        check(hit(a, 1, target, 15) == 15 && finish(a, target, 3) == 12, "after mitigation");
        hit(a, 1, target, 9);
        check(finish(a, target, 18) == 18 && finish(a, target, 1) == 1, "never lower final damage");
        hit(a, 1, target, 2);
        hit(b, 0, target, 1);
        check(finish(a, target, 1) == 1 && finish(b, target, 1) == 4, "last hit owns the record");
        hit(a, 1, target, 1);
        System.now += 1001;
        check(finish(a, target, 1) == 1, "expired at 1001 ms");
        for (int i = 0; i < 31; i++) hit(a, 1, new LivingEntity(), 1);
        check(Precision_stab.PENDING_FLOORS.size() == 32, "early cleanup");
        System.now += 1001;
        hit(b, 0, target, 1);
        check(Precision_stab.PENDING_FLOORS.size() == 1 && finish(b, target, 1) == 4, "cleanup at 32");
        java.lang.System.out.println("P6 precision: item and clock doubles, 10% floor, 1000/1001 ms and cleanup passed");
    }
}
