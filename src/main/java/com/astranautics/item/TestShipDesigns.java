package com.astranautics.item;

import com.astranautics.block.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * The ship a blank blueprint puts down: a finished, ready-to-use test vessel.
 *
 * <p>It is a 7 x 13 wooden boat with two blocks of freeboard and a stone and iron keel - heavy on
 * purpose, so mass, ballast and buoyancy can be tested, but light enough that the boat floats with
 * a dry deck - and a physics switch on the deck to turn it back into blocks. There is no engine and
 * no propeller any more: the mod only makes structures physical, so the boat is pushed about by
 * hand (a short left-click) or by whatever the player adds to it.</p>
 */
public final class TestShipDesigns {
    /**
     * The design: hull-local voxels, the cells that are glued, per-cell block entity data, and the
     * translation key of the ship's name.
     */
    public record Design(Map<BlockPos, BlockState> voxels, Set<BlockPos> glue,
                         Map<BlockPos, CompoundTag> data, String nameKey) {
    }

    /** Hull size. */
    public static final int WIDTH = 7;
    public static final int LENGTH = 13;

    private TestShipDesigns() {
    }

    /** The built-in boat: 7 wide, 13 long, ballast along the floor. */
    public static Design engineShip() {
        Map<BlockPos, BlockState> voxels = new LinkedHashMap<>();
        Set<BlockPos> glue = new LinkedHashSet<>();
        Map<BlockPos, CompoundTag> data = new LinkedHashMap<>();

        BlockState planks = Blocks.OAK_PLANKS.defaultBlockState();
        BlockState stone = Blocks.STONE.defaultBlockState();
        BlockState iron = Blocks.IRON_BLOCK.defaultBlockState();

        // Floor.
        for (int x = 0; x < WIDTH; x++) {
            for (int z = 0; z < LENGTH; z++) {
                BlockPos floor = new BlockPos(x, 0, z);
                voxels.put(floor, planks);
                glue.add(floor);
            }
        }

        // Two blocks of freeboard all the way round.
        for (int y = 1; y <= 2; y++) {
            for (int x = 0; x < WIDTH; x++) {
                for (int z = 0; z < LENGTH; z++) {
                    boolean hullSide = x == 0 || x == WIDTH - 1 || z == 0 || z == LENGTH - 1;
                    if (!hullSide) {
                        continue;
                    }
                    BlockPos pos = new BlockPos(x, y, z);
                    voxels.put(pos, planks);
                    glue.add(pos);
                }
            }
        }

        // Heavy keel: one row of stone along the centre line, one block of iron forward. It is
        // deliberately heavy - mass, ballast and waterline are what the test ship is for - but a
        // full slab of stone made the whole boat heavier than the water it can push aside, and it
        // went straight to the bottom. Stone is 2.2 and iron 6.0 against water's 1.0, so a row is
        // enough to feel it while the boat still floats with a dry deck.
        for (int z = 3; z < LENGTH - 2; z++) {
            voxels.put(new BlockPos(WIDTH / 2, 1, z), stone);
        }
        voxels.put(new BlockPos(WIDTH / 2, 1, LENGTH - 2), iron);

        // A switch on deck: right-click it and the hull goes back to blocks.
        voxels.put(new BlockPos(3, 3, 6), ModBlocks.PHYSICS_SWITCH.get().defaultBlockState());

        return new Design(voxels, glue, data,
                "message.astranautics.blueprint.test_ship");
    }
}
