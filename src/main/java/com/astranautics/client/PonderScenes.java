package com.astranautics.client;

import com.astranautics.item.ModItems;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;

/**
 * The little loops played on the ponder stage: each entry shows its block <em>being used</em>
 * rather than just sitting there, the way a ponder scene acts out a contraption.
 *
 * <p>A loop is {@link #CYCLE_MS} long and the screen feeds in the phase, so everything here is a
 * pure function of {@code t}: no state, no ticking, nothing to reset when the page is turned.</p>
 *
 * <p>Positions are in blocks, relative to the middle of the platform, with y up. Keep them inside
 * about one block of the centre or the scene starts hanging off the platform.</p>
 */
final class PonderScenes {
    static final long CYCLE_MS = 4000L;
    private static final double TAU = Math.PI * 2.0;

    /** One block in a scene: where it sits, and how far it is turned about each axis. */
    record Actor(BlockState state, double x, double y, double z, double yaw, double pitch, double roll) {
    }

    private PonderScenes() {
    }

    /** The blocks of one frame of the loop for an entry, never {@code null}. */
    static List<Actor> actors(String id, float t) {
        List<Actor> out = new ArrayList<>(6);
        double turn = t * 360.0;
        double wave = Math.sin(t * TAU);
        switch (id) {
            // The switch: physics on (the block beside it starts drifting and turning) and off
            // (it snaps back into place). That is the whole idea of the mod in one loop.
            case "physics_switch" -> {
                add(out, ModItems.PHYSICS_SWITCH.get(), -0.6D, 0.5D, 0.0D, 0.0D, 0.0D, 0.0D);
                double on = t < 0.55D ? t / 0.55D : 1.0D - (t - 0.55D) / 0.45D;
                add(out, Items.OAK_PLANKS, -0.6D + on * 0.9D, 0.5D + Math.abs(wave) * 0.35D * on, 0.0D,
                        on * 90.0D, 0.0D, turn * 2.0D * (1.0D - on));
            }
            // Glue: a three block bridge loses its middle and the halves drift apart, then the
            // bond pulls them back together. The user's ■■_■■ example, acted out.
            case "glue" -> {
                boolean broken = t > 0.35D && t < 0.72D;
                double drift = broken ? Math.min(1.0D, (t - 0.35D) * 5.0D) : 0.0D;
                double slide = broken ? Math.min(1.0D, (0.72D - t) * 5.0D) : 1.0D;
                if (!broken) {
                    add(out, Items.IRON_BLOCK, 0.0D, 0.5D, 0.0D, 0.0D, 0.0D, 0.0D);
                }
                double gap = broken ? 0.55D + drift * 0.75D : 0.55D + slide * 0.75D;
                add(out, Items.IRON_BLOCK, -gap, 0.5D, 0.0D, 0.0D, 0.0D, 0.0D);
                add(out, Items.IRON_BLOCK, gap, 0.5D, 0.0D, 0.0D, 0.0D, 0.0D);
            }
            default -> {
                // No script for this entry: leave the stage empty and let the screen fall back
                // to the item's own model.
            }
        }
        return out;
    }

    private static void add(List<Actor> out, Item item, double x, double y, double z,
                            double yaw, double pitch, double roll) {
        BlockState state = state(item);
        if (state != null) {
            out.add(new Actor(state, x, y, z, yaw, pitch, roll));
        }
    }

    private static void add(List<Actor> out, BlockState state, double x, double y, double z,
                            double yaw, double pitch, double roll) {
        if (state != null) {
            out.add(new Actor(state, x, y, z, yaw, pitch, roll));
        }
    }

    private static BlockState state(Item item) {
        return item instanceof BlockItem blockItem ? blockItem.getBlock().defaultBlockState() : null;
    }
}
