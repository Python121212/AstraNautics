package com.astranautics.item;

import com.astranautics.block.ModBlocks;
import com.astranautics.block.PropellerBlock;
import com.astranautics.block.SteamEngineBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * The ship a blank blueprint puts down: a finished, ready-to-sail test vessel.
 *
 * <p>It is a 7 x 13 wooden boat with two blocks of freeboard, a stone and iron keel (heavy on
 * purpose, so mass, ballast and buoyancy can be tested - but light enough that the boat floats
 * with a dry deck), a steam engine stoked and set to full
 * throttle, a shaft and a four-sail propeller at the stern - so it <b>moves</b> the moment it is
 * placed - and a physics switch on the ballast floor to turn it back into blocks.</p>
 *
 * <p>The engine's state lives in the hull, not in a block entity, so the design carries its own
 * block-entity tag: {@code Throttle = 4} and a long burn. Nothing has to be stoked by hand.</p>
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

    /** The built-in boat: 7 wide, 13 long, engine aft, ballast along the floor. */
    public static Design engineShip() {
        Map<BlockPos, BlockState> voxels = new LinkedHashMap<>();
        Set<BlockPos> glue = new LinkedHashSet<>();
        Map<BlockPos, CompoundTag> data = new LinkedHashMap<>();

        BlockState planks = Blocks.OAK_PLANKS.defaultBlockState();
        BlockState stone = Blocks.STONE.defaultBlockState();
        BlockState iron = Blocks.IRON_BLOCK.defaultBlockState();
        BlockState sail = ModBlocks.SAIL.get().defaultBlockState();

        // Propeller bay in the stern: the engine sits inside, its shaft comes out through the
        // transom and the propeller hangs on the end of it.
        BlockPos propeller = new BlockPos(3, 1, 0);
        BlockPos shaft = new BlockPos(3, 1, 1);
        BlockPos engine = new BlockPos(3, 1, 2);

        // Floor.
        for (int x = 0; x < WIDTH; x++) {
            for (int z = 0; z < LENGTH; z++) {
                BlockPos floor = new BlockPos(x, 0, z);
                voxels.put(floor, planks);
                glue.add(floor);
            }
        }

        // Two blocks of freeboard, with a gap for the propeller at the stern.
        for (int y = 1; y <= 2; y++) {
            for (int x = 0; x < WIDTH; x++) {
                for (int z = 0; z < LENGTH; z++) {
                    boolean hullSide = x == 0 || x == WIDTH - 1 || z == 0 || z == LENGTH - 1;
                    if (!hullSide) {
                        continue;
                    }
                    if (z == 0 && x == propeller.getX()) {
                        continue;
                    }
                    BlockPos pos = new BlockPos(x, y, z);
                    voxels.put(pos, planks);
                    glue.add(pos);
                }
            }
        }

        // Sails: they have to touch the propeller, and they buy thrust (four sails = 2.8x).
        voxels.put(new BlockPos(2, 1, 0), sail);
        voxels.put(new BlockPos(4, 1, 0), sail);
        voxels.put(new BlockPos(2, 2, 0), sail);
        voxels.put(new BlockPos(4, 2, 0), sail);

        // The drivetrain, along Z: propeller (its facing is the thrust direction) <- shaft -> engine.
        voxels.put(propeller, ModBlocks.PROPELLER.get().defaultBlockState()
                .setValue(PropellerBlock.FACING, Direction.SOUTH)
                .setValue(PropellerBlock.POWERED, Boolean.TRUE));
        voxels.put(shaft, ModBlocks.SHAFT.get().defaultBlockState()
                .setValue(RotatedPillarBlock.AXIS, Direction.Axis.Z));
        voxels.put(engine, ModBlocks.STEAM_ENGINE.get().defaultBlockState()
                .setValue(RotatedPillarBlock.AXIS, Direction.Axis.Z)
                .setValue(SteamEngineBlock.LIT, Boolean.TRUE));

        // Heavy keel: one row of stone along the centre line, two blocks of iron forward. It is
        // deliberately heavy - mass, ballast and waterline are what the test ship is for - but a
        // full slab of stone made the whole boat heavier than the water it can push aside, and it
        // went straight to the bottom. Stone is 2.2 and iron 6.0 against water's 1.0, so a row is
        // enough to feel it while the boat still floats with a dry deck.
        for (int z = 3; z < LENGTH - 2; z++) {
            voxels.put(new BlockPos(WIDTH / 2, 1, z), stone);
        }
        voxels.put(new BlockPos(WIDTH / 2, 1, LENGTH - 2), iron);

        // A switch on the ballast floor: right-click it and the hull goes back to blocks.
        voxels.put(new BlockPos(3, 2, 6), ModBlocks.PHYSICS_SWITCH.get().defaultBlockState());

        // Stoked and at full throttle, so it sails off on its own.
        CompoundTag engineTag = new CompoundTag();
        engineTag.putInt("Throttle", SteamEngineBlock.MAX_THROTTLE);
        engineTag.putInt("Burn", 24000);
        data.put(engine, engineTag);

        return new Design(voxels, glue, data,
                "message.astranautics.blueprint.test_ship");
    }
}
