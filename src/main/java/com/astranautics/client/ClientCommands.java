package com.astranautics.client;

import com.astranautics.AstraNautics;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterClientCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Locale;

/**
 * {@code /astranautics cperf} - what drawing the hulls costs per frame.
 *
 * <p>Client-only, because these numbers exist only on the side that draws. It lives on the game bus
 * (not the mod bus) because {@link RegisterClientCommandsEvent} is a game event; putting it next to
 * the mod-bus listeners made Forge refuse to load the whole mod.</p>
 */
@Mod.EventBusSubscriber(modid = AstraNautics.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class ClientCommands {
    private ClientCommands() {
    }

    @SubscribeEvent
    public static void register(RegisterClientCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("astranautics")
                .then(Commands.literal("cperf").executes(context -> {
                    Component line = Component
                            .literal(String.format(Locale.ROOT,
                                    "AstraNautics client: %.3f ms per hull per frame (peak %.3f), "
                                            + "%d blocks in the last hull drawn, %d hull-frames",
                                    ClientPerfStats.averageMs(), ClientPerfStats.peakMs(),
                                    ClientPerfStats.lastVoxels(), ClientPerfStats.hullFrames()))
                            .withStyle(ChatFormatting.AQUA);
                    context.getSource().sendSuccess(() -> line, false);
                    return 1;
                })));
    }
}
