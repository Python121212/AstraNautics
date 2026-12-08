package com.astranautics;

import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import com.astranautics.registry.ModBlocks;
import com.astranautics.registry.ModItems;
import com.astranautics.registry.ModEntities;
import com.astranautics.network.ModNetwork;

@Mod(AstraNautics.MOD_ID)
public class AstraNautics {
    public static final String MOD_ID = "astranautics";

    public AstraNautics() {
        IEventBus modEventBus = FMLJavaModLoadingContext.get().getModEventBus();

        ModBlocks.REGISTER.register(modEventBus);
        ModItems.REGISTER.register(modEventBus);
        ModEntities.REGISTER.register(modEventBus);

        ModNetwork.init();

        MinecraftForge.EVENT_BUS.register(this);
    }
}
