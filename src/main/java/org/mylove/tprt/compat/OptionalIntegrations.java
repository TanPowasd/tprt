package org.mylove.tprt.compat;

import net.minecraftforge.eventbus.api.IEventBus;
import org.mylove.tprt.compat.Cataclysm.CataclysmCompat;
import org.mylove.tprt.compat.Cloudertinker.CTCompat;
import org.mylove.tprt.compat.Create.CreateCompat;
import org.mylove.tprt.compat.Goety.GoetyCompat;
import org.mylove.tprt.compat.Iceandfire.Iceandfire_Compat;
import org.mylove.tprt.compat.Immortalers_Delight.Immortalers_Delight_Compat;
import org.mylove.tprt.compat.IronsSpellBooks.IssCompat;
import org.mylove.tprt.utils.ModListUtil;
import org.slf4j.Logger;

/** Access each integration only after its dependency check, in the original event-bus order. */
public final class OptionalIntegrations {
    private OptionalIntegrations() {}

    public static void register(IEventBus modEventBus, Logger logger) {
        if (ModListUtil.ISSLoaded) {
            IssCompat.register(modEventBus);
            logger.info("Found Iron's Spellbooks, integration initializing……");
        }
        if (ModListUtil.IDLoaded) {
            Immortalers_Delight_Compat.register(modEventBus);
            logger.info("Found Immortalers Delight, integration initializing……");
        }
        if (ModListUtil.GTLoaded) {
            GoetyCompat.register(modEventBus);
            logger.info("Found Goety, integration initializing……");
        }
        if (ModListUtil.CALoaded) {
            CataclysmCompat.register(modEventBus);
            logger.info("Found Cataclysm, integration initializing……");
        }
        if (ModListUtil.IceandfireLoaded) {
            Iceandfire_Compat.register(modEventBus);
            logger.info("Found iceandfire, integration initializing……");
        }
        if (ModListUtil.CloudertinkerLoaded) {
            CTCompat.register(modEventBus);
            logger.info("Found cloudertinker, integration initializing……");
        }
        if (ModListUtil.CreateLoaded) {
            CreateCompat.register(modEventBus);
            logger.info("Found Create, integration initializing……");
        }
    }
}
