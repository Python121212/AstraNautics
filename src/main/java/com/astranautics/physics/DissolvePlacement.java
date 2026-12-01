package com.astranautics.physics;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Collection;
import java.util.function.Predicate;

/**
 * Where a disassembled hull's blocks may go.
 *
 * <p>Taking a ship apart must give the ship back, not a pile of dropped items and a hole in the
 * ground. A cell is clear when it is air or a fluid: fluids are displaced by the block that lands
 * in them, while anything else - stone, planks, but also grass, flowers, snow, rails and torches -
 * is something the player placed and does not want destroyed.</p>
 *
 * <p>When some cells are blocked, the whole structure is lifted a few blocks instead of dropping
 * those cells: the shape survives, and a build standing on grass ends up in the air just above it
 * rather than flattening the grass.</p>
 */
public final class DissolvePlacement {
    /** How far a structure may be lifted to find room for all of it. */
    public static final int MAX_LIFT = 8;

    private DissolvePlacement() {
    }

    /** True when a block can be put here without destroying what is already in the cell. */
    public static boolean clear(BlockState state) {
        return state.isAir() || !state.getFluidState().isEmpty();
    }

    /**
     * The smallest lift that makes every target clear.
     *
     * @return the lift, 0 when the structure fits where it is, or {@code -1} when it does not fit
     *         even lifted by {@link #MAX_LIFT} (the caller then places what it can)
     */
    public static int lift(Collection<BlockPos> targets, Predicate<BlockPos> clearAt) {
        if (targets.isEmpty()) {
            return 0;
        }
        for (int lift = 0; lift <= MAX_LIFT; lift++) {
            boolean all = true;
            for (BlockPos target : targets) {
                if (!clearAt.test(target.above(lift))) {
                    all = false;
                    break;
                }
            }
            if (all) {
                return lift;
            }
        }
        return -1;
    }
}
