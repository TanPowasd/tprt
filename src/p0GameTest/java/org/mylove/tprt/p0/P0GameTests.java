package org.mylove.tprt.p0;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.mylove.tprt.pool.PoolEngine;
import slimeknights.tconstruct.library.modifiers.ModifierManager;

@GameTestHolder("tprt")
@PrefixGameTestTemplate(false)
public class P0GameTests {
    @GameTest(template = "p0")
    public static void profileAndOptionalEffects(GameTestHelper helper) {
        helper.assertTrue(ModifierManager.INSTANCE.isModifiersRegistered()
                && ModifierManager.INSTANCE.isDynamicModifiersLoaded(), "Modifiers not fully loaded");
        if (Boolean.getBoolean("tprt.forceJavaPool")) {
            helper.assertFalse(PoolEngine.isNativeActive(), "Expected Java fallback");
        }
        if (Boolean.getBoolean("tprt.p0.extended")) MechanicsTests.optionalEffects(helper);
        helper.succeed();
    }

    @GameTest(template = "p0", batch = "reload", timeoutTicks = 600)
    public static void beforeAndAfterDatapackReload(GameTestHelper helper) throws Exception {
        // Forge may run the reload batch first. Both observations must be in this method.
        try (var fixture = new HudFixture(helper.getLevel(), 1)) {
            fixture.replace(0, HudFixture.item("dwarf_power", "happiest_girl_in_the_world", "elegy_of_world_end"));
            HudEquipmentTests.verifyWorn(helper, fixture, true, true);
            LiveContracts.verify(helper.getLevel(), false);
            var server = helper.getLevel().getServer();
            var reload = server.reloadResources(java.util.List.copyOf(server.getPackRepository().getSelectedIds()));
            server.managedBlock(reload::isDone);
            reload.join();
            LiveContracts.verify(helper.getLevel(), true);
            HudEquipmentTests.verifyWorn(helper, fixture, true, true);
        }
        helper.succeed();
    }
}
