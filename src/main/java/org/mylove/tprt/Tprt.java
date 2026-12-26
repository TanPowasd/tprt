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
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import org.mylove.tprt.client.TprtClientConfig;
import org.mylove.tprt.compat.OptionalIntegrations;
import org.mylove.tprt.network.PacketHandler;
import org.mylove.tprt.pool.PoolConfig;
import org.mylove.tprt.pool.PoolEngine;
import org.mylove.tprt.registries.CoreRegistries;
import org.slf4j.Logger;

@Mod(Tprt.MODID)
public class Tprt {
    public static final String MODID = "tprt";
    private static final Logger LOGGER = LogUtils.getLogger();

    public Tprt(FMLJavaModLoadingContext context) {
        IEventBus modEventBus = context.getModEventBus();
        // Forge locks packet registration before common setup.
        PacketHandler.init();
        context.registerConfig(ModConfig.Type.COMMON, PoolConfig.SPEC, "tprt-pool.toml");
        context.registerConfig(ModConfig.Type.CLIENT, TprtClientConfig.SPEC, "tprt-client.toml");
        PoolEngine.backend();

        CoreRegistries.register(modEventBus);
        MinecraftForge.EVENT_BUS.register(this);
        modEventBus.addListener(this::addCreative);
        OptionalIntegrations.register(modEventBus, LOGGER);
    }

    public static ResourceLocation getResource(String name) {
        return ResourceLocation.fromNamespaceAndPath(MODID, name);
    }

    private void addCreative(BuildCreativeModeTabContentsEvent event) {
        if(event.getTabKey()==CreativeModeTabs.INGREDIENTS){
        }
    }

    @SubscribeEvent
    public void onServerStarting(ServerStartingEvent event) {

    }

    @Mod.EventBusSubscriber(modid = MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static class ClientModEvents {
        @SubscribeEvent
        public static void onClientSetup(FMLClientSetupEvent event) {

        }
    }
}
