package org.mylove.tprt;

import com.mojang.logging.LogUtils;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.event.server.ServerStartingEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import org.mylove.tprt.compat.Cataclysm.CataclysmCompat;

import org.mylove.tprt.compat.Create.CreateCompat;
import org.mylove.tprt.compat.Cloudertinker.CTCompat;
import org.mylove.tprt.compat.Goety.GoetyCompat;
import org.mylove.tprt.compat.Iceandfire.Iceandfire_Compat;
import org.mylove.tprt.compat.Immortalers_Delight.Immortalers_Delight_Compat;
import org.mylove.tprt.compat.IronsSpellBooks.IssCompat;
import org.mylove.tprt.registries.*;
import org.mylove.tprt.registries.item.ItemsRegistry;
import org.mylove.tprt.utils.ModListUtil;
import org.slf4j.Logger;

// The value here should match an entry in the META-INF/mods.toml file
@Mod(Tprt.MODID)
public class Tprt {

    // Define mod id in a common place for everything to reference
    public static final String MODID = "tprt";
    // Directly reference a slf4j logger
    private static final Logger LOGGER = LogUtils.getLogger();

    public Tprt(FMLJavaModLoadingContext context) {
//        IEventBus modEventBus = FMLJavaModLoadingContext.get().getModEventBus();
        IEventBus modEventBus = context.getModEventBus();
        // Create the channel and register packet codecs before Forge locks network registration.
        org.mylove.tprt.network.PacketHandler.init();
        context.registerConfig(net.minecraftforge.fml.config.ModConfig.Type.COMMON, org.mylove.tprt.pool.PoolConfig.SPEC, "tprt-pool.toml");
        context.registerConfig(net.minecraftforge.fml.config.ModConfig.Type.CLIENT, org.mylove.tprt.client.TprtClientConfig.SPEC, "tprt-client.toml");
        org.mylove.tprt.pool.PoolEngine.backend();
        ModFluids.register(modEventBus);
        TprtModCreativeTabs.register(modEventBus);
        ItemsRegistry.register(modEventBus);
        Modblocks.register(modEventBus);
        ModBuffRegistry.register(modEventBus);
        modEventBus.addListener(this::commonSetup);
        /*ModMagic.register(modEventBus);*/
        ModifierRegistry.register(modEventBus);
        ModEntities.register(modEventBus);
        org.mylove.tprt.registries.ModSounds.SOUNDS.register(modEventBus);
        MinecraftForge.EVENT_BUS.register(this);
        modEventBus.addListener(this::addCreative);

        if (ModListUtil.ISSLoaded) {
            IssCompat.Iss_MODIFIERS.register(modEventBus);
            IssCompat.Iss_MODEFFECTS.register(modEventBus);
            IssCompat.ISS_ENTITIES.register(modEventBus);
            modEventBus.addListener(IssCompat::onEntityAttributes);
            IssCompat.ISS_FLUIDS.register(modEventBus);
            IssCompat.ISS_ITEMS.register(modEventBus);
            MinecraftForge.EVENT_BUS.register(org.mylove.tprt.compat.IronsSpellBooks.hooks.TprtIssEvents.class);
            LOGGER.info("Found Iron's Spellbooks, integration initializing……");
        }
        if (ModListUtil.IDLoaded) {
            Immortalers_Delight_Compat.Id_MODIFIERS.register(modEventBus);
            Immortalers_Delight_Compat.ID_ITEMS.register(modEventBus);
            LOGGER.info("Found Immortalers Delight, integration initializing……");
        }
        if (ModListUtil.GTLoaded) {
            GoetyCompat.Goety_MODIFIERS.register(modEventBus);
            LOGGER.info("Found Goety, integration initializing……");
        }
        if (ModListUtil.CALoaded) {
            CataclysmCompat.Cataclysm_MODIFIERS.register(modEventBus);
            CataclysmCompat.CATACLYSM_RECIPE_SERIALIZERS.register(modEventBus);
            CataclysmCompat.CATACLYSM_ENTITIES.register(modEventBus);
            org.mylove.tprt.compat.Cataclysm.Modifiers.CursedSpiritArrowModifier.registerEvents();
            CataclysmCompat.Cataclysm_MODEFFECTS.register(modEventBus);
            CataclysmCompat.CATACLYSM_ITEMS.register(modEventBus);
            CataclysmCompat.CATACLYSM_FLUIDS.register(modEventBus);
            LOGGER.info("Found Cataclysm, integration initializing……");
        }
        if (ModListUtil.IceandfireLoaded) {
            Iceandfire_Compat.Iceandfire_MODIFIERS.register(modEventBus);
            Iceandfire_Compat.ICEANDFIRE_ITEMS.register(modEventBus);
            Iceandfire_Compat.ICEANDFIRE_FLUIDS.register(modEventBus);
            LOGGER.info("Found iceandfire, integration initializing……");
        }
        if (ModListUtil.CloudertinkerLoaded) {
            CTCompat.CT_MODIFIERS.register(modEventBus);
            LOGGER.info("Found cloudertinker, integration initializing……");
        }
        if (ModListUtil.CreateLoaded) {
            CreateCompat.CREATE_MODIFIERS.register(modEventBus);
            CreateCompat.CREATE_ITEMS.register(modEventBus);
            CreateCompat.CREATE_FLUIDS.register(modEventBus);
            LOGGER.info("Found Create, integration initializing……");
        }
    }

    public static ResourceLocation getResource(String name) {
        return ResourceLocation.fromNamespaceAndPath("tprt", name);
    }

    private void commonSetup(final FMLCommonSetupEvent event) {
        event.enqueueWork(() -> slimeknights.tconstruct.library.modifiers.modules.ModifierModule.LOADER.register(
                getResource("multi_curio_attribute"),
                org.mylove.tprt.common.modifier.modifierModule.TprtMultiCurioAttributeModule.LOADER
        ));
    }

    // Add the example block item to the building blocks tab
    private void addCreative(BuildCreativeModeTabContentsEvent event) {
        if(event.getTabKey()==CreativeModeTabs.INGREDIENTS){
        }
    }

    // You can use SubscribeEvent and let the Event Bus discover methods to call
    @SubscribeEvent
    public void onServerStarting(ServerStartingEvent event) {

    }

    // You can use EventBusSubscriber to automatically register all static methods in the class annotated with @SubscribeEvent
    @Mod.EventBusSubscriber(modid = MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static class ClientModEvents {
        @SubscribeEvent
        public static void onClientSetup(FMLClientSetupEvent event) {

        }
    }
}
