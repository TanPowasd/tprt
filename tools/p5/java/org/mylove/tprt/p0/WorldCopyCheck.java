package org.mylove.tprt.p0;

import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.storage.PlayerDataStorage;
import org.mylove.tprt.common.chtholly.ChthollyDataKeys;
import org.mylove.tprt.pool.EntityPoolManager;
import org.mylove.tprt.pool.PoolEngine;
import slimeknights.tconstruct.library.tools.nbt.ToolStack;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.UUID;

/** Only run in the disposable --universe created by world.gradle. Never write to the source save. */
final class WorldCopyCheck {
    private static final long UNTIL = 9_876_543_210L;

    static void replay(GameTestHelper h, CompoundTag data, CompoundTag expected, CompoundTag output) throws Exception {
        var server = h.getLevel().getServer();
        Path source = Path.of(System.getProperty("tprt.p5.save")).toRealPath();
        Path dest = Path.of(System.getProperty("tprt.p5.world")).toRealPath();
        h.assertTrue(!dest.startsWith(source) && server.getWorldPath(LevelResource.ROOT).toRealPath().equals(dest),
                "server did not load the disposable copy");
        var settings = data.getCompound("WorldGenSettings");
        h.assertTrue(settings.contains("seed", Tag.TAG_LONG) && server.overworld().getSeed() == settings.getLong("seed")
                && server.overworld().getGameTime() >= data.getLong("Time"), "wrong world seed or time");
        var field = MinecraftServer.class.getDeclaredField("playerDataStorage");
        field.setAccessible(true);
        var storage = (PlayerDataStorage) field.get(server);
        var files = server.getWorldPath(LevelResource.PLAYER_DATA_DIR).toRealPath();
        h.assertTrue(files.startsWith(dest), "unexpected player storage location");
        var original = new ListTag();
        var results = new ListTag();
        for (int i = 0; i < 2; i++) {
            var id = new UUID(0x545052545035L, 2001 + i);
            var file = files.resolve(id + ".dat");
            h.assertTrue(!Files.exists(file), "existing test UUID");
            if (expected == null) {
                try (var f = new HudFixture(h.getLevel(), 0, id)) {
                    var stack = HudFixture.item("seniorious", i == 0 ? "damage_buffer" : "vital_reservoir");
                    ChthollyDataKeys.putLong(ToolStack.from(stack).getPersistentData(), ChthollyDataKeys.SN_SWITCH_UNTIL, UNTIL);
                    f.player.setItemInHand(InteractionHand.MAIN_HAND, stack);
                    EntityPoolManager.onPlayerLogin(f.player);
                    if (i == 0) EntityPoolManager.addDamagePool(f.player, 7.25f);
                    else EntityPoolManager.addHealPool(f.player, 9.75f);
                    EntityPoolManager.onPlayerLogout(f.player);
                    storage.save(f.player);
                }
            } else {
                var record = expected.getList("Seeded", Tag.TAG_COMPOUND).getCompound(i);
                try (var out = Files.newOutputStream(file, StandardOpenOption.CREATE_NEW)) {
                    NbtIo.writeCompressed(record, out);
                }
            }
            try (var in = Files.newInputStream(file)) {
                original.add(NbtIo.readCompressed(in));
            }
            for (int pass = 0; pass < 2; pass++) {
                try (var f = new HudFixture(h.getLevel(), 0, id)) {
                    var p = f.player;
                    h.assertTrue(storage.load(p) != null && id.equals(p.getUUID()), "disk read " + i);
                    EntityPoolManager.onPlayerLogin(p);
                    var state = PoolEngine.backend().getPools(id);
                    h.assertTrue(state.damagePool() == (i == 0 ? 7.25f : 0) && state.healPool() == (i == 0 ? 0 : 9.75f),
                            "wrong player or pool balance " + i);
                    var stack = p.getMainHandItem();
                    var modData = ToolStack.from(stack).getPersistentData();
                    h.assertTrue(Long.toString(UNTIL).equals(modData.getString(ChthollyDataKeys.SN_SWITCH_UNTIL)),
                            "lost timer value or type " + i);
                    EntityPoolManager.onPlayerLogout(p);
                    long checksum = p.getPersistentData().getLong("tprt_pool_checksum");
                    storage.save(p);
                    var row = new CompoundTag();
                    row.put("Tool", stack.save(new CompoundTag()));
                    try (var in = Files.newInputStream(file)) {
                        var saved = NbtIo.readCompressed(in).getCompound("ForgeData");
                        h.assertTrue(saved.contains("tprt_pool_checksum", Tag.TAG_LONG)
                                && saved.getLong("tprt_pool_checksum") == checksum
                                && saved.getFloat("tprt_pool_damage") == state.damagePool()
                                && saved.getFloat("tprt_pool_heal") == state.healPool(), "disk state " + i);
                        row.putLong("Checksum", checksum);
                    }
                    if (pass == 0) results.add(row);
                    else h.assertTrue(row.equals(results.getCompound(i)), "second disk read drift " + i);
                }
            }
        }
        output.put("Seeded", original);
        output.put("Disk", results);
        System.out.println("[P5 world] directory, seed and time checked, players=2, reads=4, imported=" + (expected != null));
    }
}
