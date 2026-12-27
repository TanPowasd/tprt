package org.mylove.tprt.p0;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.mylove.tprt.utils.ModListUtil;

/** Keep all optional API references out of the holder loaded on a minimal dedicated server. */
@GameTestHolder("tprt")
@PrefixGameTestTemplate(false)
public class SpellGameplayTests {
    @GameTest(template = "p0", batch = "p6-schools")
    public static void schoolSelectionAndConsumables(GameTestHelper h) throws Exception {
        if (ModListUtil.ISSLoaded) SpellScenarios.schools(h);
        h.succeed();
    }

    @GameTest(template = "p0", batch = "p6-spellgear")
    public static void spellGearAndBookBonuses(GameTestHelper h) throws Exception {
        if (ModListUtil.ISSLoaded) SpellScenarios.gear(h);
        h.succeed();
    }

    @GameTest(template = "p0", batch = "p6-magic")
    public static void magicArrowAndFireMagic(GameTestHelper h) throws Exception {
        if (ModListUtil.ISSLoaded) SpellScenarios.magic(h);
        h.succeed();
    }

    @GameTest(template = "p0", batch = "p6-echo")
    public static void lastThreeSpells(GameTestHelper h) throws Exception {
        if (ModListUtil.ISSLoaded) SpellScenarios.echo(h);
        h.succeed();
    }

    @GameTest(template = "p0", batch = "p6-spellgreed")
    public static void bookChargeAndUnequip(GameTestHelper h) throws Exception {
        if (ModListUtil.ISSLoaded) SpellScenarios.book(h);
        else h.succeed();
    }
}
