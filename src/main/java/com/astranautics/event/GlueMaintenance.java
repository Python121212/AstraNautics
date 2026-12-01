package com.astranautics.event;

import com.astranautics.AstraNautics;
import com.astranautics.item.GlueItem;
import com.astranautics.item.ModItems;
import com.astranautics.physics.GlueStore;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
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
            GlueStore.get(level).removeCells(java.util.Set.of(event.getPos()));
        }
    }

    /**
     * Left-click with glue on a glued block takes that range off again - the original's removal
     * gesture, and it costs no durability.
     *
     * <p>The click is cancelled on both sides: with glue in hand the player is scraping, not
     * mining, so the block must not start breaking and the hull must not be punched.</p>
     */
    @SubscribeEvent
    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        Player player = event.getEntity();
        ItemStack held = player.getItemInHand(event.getHand());
        if (!held.is(ModItems.GLUE.get())) {
            return;
        }
        BlockPos pos = event.getPos();
        if (event.getLevel() instanceof ServerLevel level) {
            if (!GlueStore.get(level).isGluedAt(pos)) {
                // Nothing glued here: the click is an ordinary swing, so mining still works with
                // the glue in hand.
                return;
            }
            event.setCanceled(true);
            GlueItem.scrape(level, player, pos);
            return;
        }
        if (clientGlued.test(pos)) {
            event.setCanceled(true);
        }
    }

    /** Client-only probe for "is this block glued", installed at client setup. */
    private static java.util.function.Predicate<BlockPos> clientGlued = pos -> false;

    public static void setClientGlued(java.util.function.Predicate<BlockPos> check) {
        clientGlued = check == null ? pos -> false : check;
    }
}
