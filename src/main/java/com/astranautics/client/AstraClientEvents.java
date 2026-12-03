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

    /**
     * {@code /astranautics cperf} - what drawing the hulls costs per frame.
     *
     * <p>Client-only, because the numbers exist only on the side that draws.</p>
     */
    @SubscribeEvent
    public static void registerClientCommands(net.minecraftforge.client.event.RegisterClientCommandsEvent event) {
        event.getDispatcher().register(net.minecraft.commands.Commands.literal("astranautics")
                .then(net.minecraft.commands.Commands.literal("cperf").executes(context -> {
                    net.minecraft.network.chat.Component line = net.minecraft.network.chat.Component.literal(
                            String.format(java.util.Locale.ROOT,
                                    "AstraNautics client: %.3f ms per hull per frame (peak %.3f), "
                                            + "%d blocks in the last hull drawn, %d hull-frames",
                                    ClientPerfStats.averageMs(), ClientPerfStats.peakMs(),
                                    ClientPerfStats.lastVoxels(), ClientPerfStats.hullFrames()))
                            .withStyle(net.minecraft.ChatFormatting.AQUA);
                    context.getSource().sendSuccess(() -> line, false);
                    return 1;
                })));
    }

    @SubscribeEvent
    public static void clientSetup(net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent event) {
        // Left-clicking with glue on a glued block peels the glue instead of mining: the client
        // has to know which blocks are glued to swallow exactly those clicks.
        com.astranautics.event.GlueMaintenance.setClientGlued(ClientGlueData::isGlued);
    }
}
