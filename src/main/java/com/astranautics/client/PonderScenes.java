package com.astranautics.client;

import com.astranautics.block.HotAirBurnerBlock;
import com.astranautics.block.ModBlocks;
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
    /** Height of a propeller hub, and the radius its blades swing at, in blocks. */
    private static final double HUB = 1.15D;
    private static final double BLADE = 0.95D;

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
            // A propeller with sails for blades, turning and pushing. The hub floats a block up
            // so the lowest blade still clears the deck.
            case "propeller" -> {
                double spin = turn * 3.0D;
                add(out, ModItems.PROPELLER.get(), 0.0D, HUB, -0.5D, 0.0D, 0.0D, 0.0D);
                for (int blade = 0; blade < 4; blade++) {
                    double angle = Math.toRadians(spin + blade * 90.0D);
                    add(out, ModItems.SAIL.get(),
                            Math.cos(angle) * BLADE, HUB + Math.sin(angle) * BLADE, -0.5D,
                            0.0D, 0.0D, spin);
                }
            }
            // The burner under a balloon: fire, then the envelopes lift.
            case "hot_air_burner" -> {
                double lift = 0.5D - 0.5D * Math.cos(t * TAU);
                boolean lit = t < 0.75D;
                add(out, ModBlocks.HOT_AIR_BURNER.get().defaultBlockState()
                        .setValue(HotAirBurnerBlock.LIT, lit), 0.0D, 0.5D, 0.0D, 0.0D, 0.0D, 0.0D);
                add(out, ModItems.BALLOON.get(), -0.4D, 1.35D + lift * 0.45D, 0.0D, 0.0D, 0.0D, 0.0D);
                add(out, ModItems.BALLOON.get(), 0.4D, 1.35D + (1.0D - lift) * 0.45D, 0.0D,
                        0.0D, 0.0D, 0.0D);
            }
            // Two balloons taking turns to rise: lift, not thrust.
            case "balloon" -> {
                add(out, ModItems.BALLOON.get(), -0.45D, 0.75D + wave * 0.22D, 0.0D, 0.0D, 0.0D, 0.0D);
                add(out, ModItems.BALLOON.get(), 0.45D, 0.75D - wave * 0.22D, 0.0D, 0.0D, 0.0D, 0.0D);
            }
            // The engine turns a shaft and a flywheel: the drive train in one glance.
            case "steam_engine" -> {
                add(out, ModItems.STEAM_ENGINE.get(), -0.5D, 0.5D, 0.0D, 0.0D, 0.0D, 0.0D);
                add(out, ModItems.SHAFT.get(), 0.45D, 0.5D, 0.0D, 0.0D, 0.0D, turn * 2.0D);
                add(out, ModItems.FLYWHEEL.get(), 0.45D, 1.4D, 0.0D, turn * 2.0D, 0.0D, 0.0D);
            }
            // Two shafts, turning together: rotation carries along the line.
            case "shaft" -> {
                add(out, ModItems.SHAFT.get(), -0.45D, 0.5D, 0.0D, 0.0D, 0.0D, turn * 2.0D);
                add(out, ModItems.SHAFT.get(), 0.45D, 0.5D, 0.0D, 0.0D, 0.0D, turn * 2.0D);
            }
            // Meshed cogwheels turn opposite ways.
            case "cogwheel" -> {
                add(out, ModItems.COGWHEEL.get(), -0.45D, 0.5D, 0.0D, turn * 2.0D, 0.0D, 0.0D);
                add(out, ModItems.COGWHEEL.get(), 0.45D, 0.5D, 0.0D, -turn * 2.0D, 0.0D, 0.0D);
            }
            // A flywheel taking the load off a cogwheel: it spins up and keeps going.
            case "flywheel" -> {
                double spin = t * t * 540.0D;
                add(out, ModItems.FLYWHEEL.get(), 0.0D, 0.6D, 0.0D, spin, 0.0D, 0.0D);
                add(out, ModItems.COGWHEEL.get(), 0.0D, 1.6D, 0.0D, spin, 0.0D, 0.0D);
            }
            // Yaw rotator: the block swings its axis, so the sail behind it steers the nose.
            case "yaw_rotator" -> {
                add(out, ModItems.YAW_ROTATOR.get(), 0.0D, 0.5D, 0.0D, wave * 40.0D, 0.0D, 0.0D);
                add(out, ModItems.SAIL.get(), 0.0D, 1.45D, 0.0D, wave * 40.0D, 0.0D, 0.0D);
            }
            // Pitch rotator: the same swing, about the other axis - the elevator.
            case "pitch_rotator" -> {
                add(out, ModItems.PITCH_ROTATOR.get(), 0.0D, 0.5D, 0.0D, 0.0D, wave * 35.0D, 0.0D);
                add(out, ModItems.SAIL.get(), 0.0D, 1.45D, 0.0D, 0.0D, wave * 35.0D, 0.0D);
            }
            // The anchor drops and the shaft stops: that is the whole point of it.
            case "anchor" -> {
                double drop = Math.min(1.0D, t / 0.45D);
                boolean landed = t >= 0.45D;
                add(out, ModItems.SHAFT.get(), 0.0D, 0.5D, 0.0D, 0.0D, 0.0D, landed ? 180.0D : turn * 2.0D);
                add(out, ModItems.ANCHOR.get(), 0.0D, 2.1D - drop * 1.55D, 0.0D, 0.0D, 0.0D, 0.0D);
            }
            // The hook lifts a hull - here a balloon, so the lift is visible.
            case "hook" -> {
                double lift = 0.5D - 0.5D * Math.cos(t * TAU);
                add(out, ModItems.HOOK.get(), 0.0D, 2.0D, 0.0D, 0.0D, 0.0D, 0.0D);
                add(out, ModItems.BALLOON.get(), 0.0D, 0.55D + lift * 0.75D, 0.0D, 0.0D, 0.0D, 0.0D);
            }
            // The switch: physics on (the shaft turns and drifts) then off (it snaps back).
            case "physics_switch" -> {
                add(out, ModItems.PHYSICS_SWITCH.get(), -0.6D, 0.5D, 0.0D, 0.0D, 0.0D, 0.0D);
                double on = t < 0.55D ? t / 0.55D : 1.0D - (t - 0.55D) / 0.45D;
                add(out, ModItems.SHAFT.get(), -0.6D + on * 0.9D, 0.5D + Math.abs(wave) * 0.35D * on, 0.0D,
                        on * 90.0D, 0.0D, turn * 2.0D * (1.0D - on));
            }
            // Sails piling up on a propeller: one, two, then four.
            case "sail" -> {
                int count = t < 0.34D ? 1 : t < 0.67D ? 2 : 4;
                add(out, ModItems.PROPELLER.get(), 0.0D, HUB, -0.5D, 0.0D, 0.0D, 0.0D);
                for (int blade = 0; blade < count; blade++) {
                    double angle = Math.toRadians(turn * 3.0D + blade * 90.0D);
                    add(out, ModItems.SAIL.get(),
                            Math.cos(angle) * BLADE, HUB + Math.sin(angle) * BLADE, -0.5D,
                            0.0D, 0.0D, turn * 3.0D);
                }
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
