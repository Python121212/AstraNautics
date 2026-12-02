package com.astranautics.item;

import com.astranautics.block.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * The ship a blank blueprint puts down: a finished, ready-to-sail test vessel.
 *
 * <p>It exists so the physics can be tried without building anything first - a 5x9 wooden boat
 * with a raised gunwale, a physics switch on the deck (right-click it to turn the hull back into
 * blocks) and glue along the floor so the hull stays one piece when a block is knocked out.</p>
 *
 * <p>Wood is lighter than water (planks are 0.6 against water's 1.0), so the boat floats; the
 * switch makes it the quickest way to check assembly, disassembly, buoyancy and the blueprint
 * item itself.</p>
 */
public final class TestShipDesigns {
    /** The design: hull-local voxels plus the cells that are glued. */
    public record Design(Map<BlockPos, BlockState> voxels, Set<BlockPos> glue) {
    }

    private TestShipDesigns() {
    }

    /** The built-in boat: 5 wide, 9 long, one plank floor, one block of freeboard, one switch. */
    public static Design boat() {
        Map<BlockPos, BlockState> voxels = new LinkedHashMap<>();
        Set<BlockPos> glue = new LinkedHashSet<>();

        BlockState planks = Blocks.OAK_PLANKS.defaultBlockState();
        for (int x = 0; x < 5; x++) {
            for (int z = 0; z < 9; z++) {
                BlockPos floor = new BlockPos(x, 0, z);
                voxels.put(floor, planks);
                // The floor is glued: knock a side block out and the boat still holds together.
                glue.add(floor);
            }
        }
        for (int x = 0; x < 5; x++) {
            for (int z = 0; z < 9; z++) {
                boolean gunwale = x == 0 || x == 4 || z == 0 || z == 8;
                if (gunwale) {
                    voxels.put(new BlockPos(x, 1, z), planks);
                }
            }
        }
        // A switch on the deck: the hull's own "back to blocks" control.
        voxels.put(new BlockPos(2, 1, 4), ModBlocks.PHYSICS_SWITCH.get().defaultBlockState());
        return new Design(voxels, glue);
    }
}
