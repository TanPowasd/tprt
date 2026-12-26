package org.mylove.tprt.registries;

import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import org.mylove.tprt.Tprt;
import org.mylove.tprt.common.modifier.modifierModule.TprtMultiCurioAttributeModule;
import org.mylove.tprt.registries.item.ItemsRegistry;
import slimeknights.tconstruct.library.modifiers.modules.ModifierModule;

/** Core registrations only. Optional mod classes must not be initialized from here. */
public final class CoreRegistries {
    private CoreRegistries() {}

    public static void register(IEventBus modEventBus) {
        ModFluids.register(modEventBus);
        TprtModCreativeTabs.register(modEventBus);
        ItemsRegistry.register(modEventBus);
        Modblocks.register(modEventBus);
        ModBuffRegistry.register(modEventBus);
        modEventBus.addListener(CoreRegistries::commonSetup);
        ModifierRegistry.register(modEventBus);
        ModEntities.register(modEventBus);
        ModSounds.SOUNDS.register(modEventBus);
    }

    private static void commonSetup(FMLCommonSetupEvent event) {
        event.enqueueWork(() -> ModifierModule.LOADER.register(
                Tprt.getResource("multi_curio_attribute"), TprtMultiCurioAttributeModule.LOADER));
    }
}
