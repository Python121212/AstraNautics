package com.astranautics.client;

import com.astranautics.AstraNautics;
import com.astranautics.entity.ModEntities;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = AstraNautics.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class AstraClientEvents {
    private AstraClientEvents() {
    }

    @SubscribeEvent
    public static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(ModEntities.PHYSICS_SHIP.get(), PhysicsShipRenderer::new);
    }

    @SubscribeEvent
    public static void clientSetup(net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent event) {
        // Left-clicking with glue on a glued block peels the glue instead of mining: the client
        // has to know which blocks are glued to swallow exactly those clicks.
        com.astranautics.event.GlueMaintenance.setClientGlued(ClientGlueData::isGlued);
    }
}
