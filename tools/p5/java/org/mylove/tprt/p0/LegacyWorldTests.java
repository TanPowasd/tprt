package org.mylove.tprt.p0;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.mylove.tprt.pool.EntityPoolManager;
import org.mylove.tprt.pool.PoolEngine;
import slimeknights.tconstruct.library.tools.nbt.ToolStack;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Read-only import of the embedded single-player record and separate player records, on the server thread. */
@GameTestHolder("tprt")
@PrefixGameTestTemplate(false)
public class LegacyWorldTests {
    private static CompoundTag read(Path path) throws IOException {
        try (var in = Files.newInputStream(path)) {
            return NbtIo.readCompressed(in);
        }
    }

    private static CompoundTag load(GameTestHelper h, CompoundTag record) throws Exception {
        var result = new CompoundTag();
        var id = record.getUUID("UUID");
        var backend = PoolEngine.backend();
        backend.clearEntity(id);
        try (var f = new HudFixture(h.getLevel(), 0, id)) {
            var p = f.player;
            p.load(record.copy());
            EntityPoolManager.onPlayerLogin(p);
            h.assertTrue(id.equals(p.getUUID()), "player identity changed");
            var pools = backend.getPools(id);
            EntityPoolManager.saveToPlayerNbt(p);
            var saved = p.saveWithoutId(new CompoundTag());
            var inventory = saved.getList("Inventory", Tag.TAG_COMPOUND);
            int tools = 0;
            for (int i = 0; i < inventory.size(); i++) {
                var stack = ItemStack.of(inventory.getCompound(i));
                if (stack.hasTag() && stack.getTag().contains(ToolStack.TAG_MODIFIERS)) {
                    tools++;
                    HudEquipmentTests.checkPresence(stack, "legacy inventory " + i);
                }
            }
            result.put("Inventory", inventory.copy());
            result.putInt("Tools", tools);
            var persist = saved.getCompound("ForgeData");
            for (String k : persist.getAllKeys()) {
                if (k.startsWith("tprt")) result.put(k, persist.get(k).copy());
            }
            h.assertTrue(result.contains("tprt_pool_checksum", Tag.TAG_LONG), "missing pool snapshot");
            backend.clearEntity(id);
            p.load(saved);
            EntityPoolManager.onPlayerLogin(p);
            var reopened = backend.getPools(id);
            h.assertTrue(pools.damagePool() == reopened.damagePool() && pools.healPool() == reopened.healPool(),
                    "pool state changed on second read");
            h.assertTrue(inventory.equals(p.saveWithoutId(new CompoundTag()).getList("Inventory", Tag.TAG_COMPOUND)),
                    "inventory changed on second read");
        }
        return result;
    }

    @GameTest(template = "p0", batch = "p5-replay")
    public static void legacyPlayerRecords(GameTestHelper h) throws Exception {
        var root = Path.of(System.getProperty("tprt.p5.save"));
        var data = read(root.resolve("level.dat")).getCompound("Data");
        var players = new ListTag();
        if (data.contains("Player", Tag.TAG_COMPOUND)) players.add(load(h, data.getCompound("Player")));
        if (Files.isDirectory(root.resolve("playerdata"))) {
            try (var files = Files.list(root.resolve("playerdata"))) {
                for (var file : files.filter(p -> p.toString().endsWith(".dat")).sorted().toList()) {
                    players.add(load(h, read(file)));
                }
            }
        }
        h.assertTrue(!players.isEmpty(), "no saved player records");
        var output = new CompoundTag();
        output.put("Players", players);
        String reference = System.getProperty("tprt.p5.expected");
        var expected = reference == null ? null : read(Path.of(reference));
        if (System.getProperty("tprt.p5.world") != null) WorldCopyCheck.replay(h, data, expected, output);
        var dest = Path.of(System.getProperty("tprt.p5.output"));
        try (var out = Files.newOutputStream(dest)) {
            NbtIo.writeCompressed(output, out);
        }
        if (expected != null) h.assertTrue(expected.equals(output), "old inventory or pool drift");
        System.out.println("[P5 replay] records=" + players.size() + ", tools per first record=" +
                players.getCompound(0).getInt("Tools") + ", compared=" + (reference != null));
        h.succeed();
    }
}
