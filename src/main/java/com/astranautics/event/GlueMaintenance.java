package com.astranautics.event;

import com.astranautics.AstraNautics;
import com.astranautics.physics.GlueStore;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Keeps the world's glue honest when blocks are destroyed.
 *
 * <p>Glue is painted on blocks before a build is physical, so it is stored per level. A block that
 * is gone cannot be glued to anything: when the player breaks one, its glue is dropped. Without
 * this the {@code GlueStore} would keep growing and the marker would draw glue on nothing.</p>
 *
 * <p>The other half of the cleanup lives elsewhere: glue that goes into a hull moves to the hull at
 * assembly and comes back when the hull is dissolved, and the client refuses to draw a glued cell
 * that is not a block.</p>
 */
@Mod.EventBusSubscriber(modid = AstraNautics.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class GlueMaintenance {
    private GlueMaintenance() {
    }

    @SubscribeEvent
    public static void onBlockBroken(BlockEvent.BreakEvent event) {
        if (event.getLevel() instanceof ServerLevel level) {
            GlueStore.get(level).remove(event.getPos());
        }
    }
}
