package com.astranautics.block.entity;

import com.astranautics.AstraNautics;
import com.astranautics.block.PhysicsSwitchBlock;
import com.astranautics.entity.ModEntities;
import com.astranautics.entity.PhysicsShip;
import com.astranautics.physics.ShipStructure;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Detaches a connected blob of blocks around a physics assembler and turns it into
 * a {@link PhysicsShip}.
 *
 * <p>Only the blocks behind the switch join: the switch has a front (the lever face the player
 * looks at) and a back (the face it was placed against), and the flood fill starts at the back
 * neighbour alone. That is what Create: Aeronautics' physics assembler does with "itself and the
 * block directly below itself", and it means two separate structures that merely stand side by
 * side end up as two ships instead of one.</p>
 *
 * <p>Every block is allowed into a structure, including creative-only blocks such
 * as bedrock and blocks with a block entity (chest, command block, ...). Only air,
 * blocks without a collision shape (flowers, torches, fluids) and the mod's own
 * controller blocks are skipped. The contents of block entities are not preserved
 * when the structure is detached.</p>
 */
public final class ShipAssembler {
    private ShipAssembler() {
    }

    /** Why an assembly attempt returned the ship (or not). Translated for the player. */
    public enum Reason {
        NONE,
        OK,
        EMPTY,
        /** Nothing to attach to on the switch's back face. */
        NO_BACK,
        NO_ENTITY,
        SPAWN_REFUSED,
        EXCEPTION
    }

    /**
     * Outcome of an assembly attempt, used for the game logic, the chat feedback and
     * the diagnostics command.
     *
     * @param arg extra number for the message (the search radius for {@link Reason#EMPTY})
     * @param detail English debug text for the log / status line
     */
    public record Result(@Nullable PhysicsShip ship, int blocks, Reason reason, int arg, String detail) {
        public boolean ok() {
            return this.ship != null;
        }

        public Component message() {
            MutableComponent text = switch (this.reason) {
                case NONE -> Component.translatable("message.astranautics.reason.none");
                case OK -> Component.translatable(
                        "message.astranautics.physics_switch.assembled", this.blocks);
                case EMPTY -> Component.translatable("message.astranautics.reason.empty", this.arg);
                case NO_BACK -> Component.translatable("message.astranautics.reason.no_back");
                case NO_ENTITY -> Component.translatable("message.astranautics.reason.no_entity");
                case SPAWN_REFUSED -> Component.translatable("message.astranautics.reason.spawn_refused");
                case EXCEPTION -> Component.translatable("message.astranautics.reason.exception", this.detail);
            };
            ChatFormatting color = switch (this.reason) {
                case OK -> ChatFormatting.AQUA;
                case NONE -> ChatFormatting.GRAY;
                default -> ChatFormatting.RED;
            };
            return text.withStyle(color);
        }
    }

    public static Result assemble(ServerLevel level, BlockPos switchPos, int radius, int maxBlocks) {
        return assemble(level, switchPos, Direction.NORTH, radius, maxBlocks);
    }

    /**
     * Assembles the blocks hanging off the switch's back face.
     *
     * @param front the lever face; the hull is on its opposite
     */
    public static Result assemble(ServerLevel level, BlockPos switchPos, Direction front,
                                  int radius, int maxBlocks) {
        BlockPos backPos = switchPos.relative(front.getOpposite());
        if (!isAssemblable(level, backPos)) {
            return new Result(null, 0, Reason.NO_BACK, 0,
                    "nothing with a collision shape on the back face (front = " + front + ")");
        }

        Set<BlockPos> found;
        try {
            found = floodFill(level, switchPos, backPos, front, radius, maxBlocks);
        } catch (Exception exception) {
            AstraNautics.LOGGER.error("[astranautics] scanning the structure around {} failed", switchPos, exception);
            return exception(exception);
        }

        if (found.isEmpty()) {
            return new Result(null, 0, Reason.EMPTY, radius,
                    "no connected blocks with a collision shape within " + radius + " blocks");
        }

        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;
        for (BlockPos pos : found) {
            minX = Math.min(minX, pos.getX());
            minY = Math.min(minY, pos.getY());
            minZ = Math.min(minZ, pos.getZ());
        }
        BlockPos corner = new BlockPos(minX, minY, minZ);

        Map<BlockPos, BlockState> localVoxels = new LinkedHashMap<>();
        Map<BlockPos, CompoundTag> blockEntityData = new LinkedHashMap<>();
        for (BlockPos pos : found) {
            BlockPos local = pos.subtract(corner);
            localVoxels.put(local, level.getBlockState(pos));

            // Chests / signs / machines keep their contents while the hull is physical.
            BlockEntity blockEntity = level.getBlockEntity(pos);
            if (blockEntity != null && !(blockEntity instanceof PhysicsSwitchBlockEntity)) {
                CompoundTag data = blockEntity.saveWithoutMetadata();
                if (!data.isEmpty()) {
                    blockEntityData.put(local, data);
                }
            }
        }

        ShipStructure structure;
        PhysicsShip ship;
        Vector3d worldCenter;
        try {
            structure = ShipStructure.of(localVoxels);
            Vector3d centerOfMass = structure.getCenterOfMass();
            worldCenter = new Vector3d(
                    corner.getX() + centerOfMass.x,
                    corner.getY() + centerOfMass.y,
                    corner.getZ() + centerOfMass.z);

            ship = ModEntities.PHYSICS_SHIP.get().create(level);
            if (ship == null) {
                return new Result(null, found.size(), Reason.NO_ENTITY, 0,
                        "the physics_ship entity type is missing");
            }
            ship.initialise(structure, worldCenter);
            ship.setBlockEntityData(blockEntityData);
        } catch (Exception exception) {
            // Never let a broken structure take the server thread down with it.
            AstraNautics.LOGGER.error("[astranautics] building the ship entity around {} failed", switchPos, exception);
            return exception(exception);
        }

        try {
            if (!level.addFreshEntity(ship)) {
                return new Result(null, found.size(), Reason.SPAWN_REFUSED, 0,
                        "the server refused to spawn the ship entity");
            }
        } catch (Exception exception) {
            AstraNautics.LOGGER.error("[astranautics] spawning the ship around {} failed", switchPos, exception);
            return exception(exception);
        }

        // Remove the source blocks only after the entity exists. The switch goes last:
        // removing the block that owns the block entity we are ticking is the least
        // invasive when it happens at the very end of the call.
        for (BlockPos pos : found) {
            if (!pos.equals(switchPos)) {
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2 | 16);
            }
        }
        if (found.contains(switchPos)) {
            level.setBlock(switchPos, Blocks.AIR.defaultBlockState(), 2 | 16);
        }

        return new Result(ship, found.size(), Reason.OK, found.size(),
                found.size() + " blocks assembled");
    }

    private static Result exception(Exception exception) {
        String detail = exception.getClass().getSimpleName()
                + (exception.getMessage() == null ? "" : ": " + exception.getMessage());
        return new Result(null, 0, Reason.EXCEPTION, 0, detail);
    }

    /** How many blocks a structure would contain, without touching the world. */
    public static int preview(ServerLevel level, BlockPos switchPos, int radius, int maxBlocks) {
        return preview(level, switchPos, Direction.NORTH, radius, maxBlocks);
    }

    /** Preview of {@link #assemble(ServerLevel, BlockPos, Direction, int, int)}. */
    public static int preview(ServerLevel level, BlockPos switchPos, Direction front,
                              int radius, int maxBlocks) {
        BlockPos backPos = switchPos.relative(front.getOpposite());
        if (!isAssemblable(level, backPos)) {
            return 0;
        }
        try {
            return floodFill(level, switchPos, backPos, front, radius, maxBlocks).size();
        } catch (Exception exception) {
            AstraNautics.LOGGER.error("[astranautics] preview around {} failed", switchPos, exception);
            return 0;
        }
    }

    private static Set<BlockPos> floodFill(ServerLevel level, BlockPos switchPos, BlockPos backPos,
                                           Direction front, int radius, int maxBlocks) {
        Set<BlockPos> found = flood(Set.of(backPos), switchPos, radius, maxBlocks,
                pos -> behind(switchPos, front, pos)
                        && isAssemblable(level, pos)
                        && !isForeignSwitch(level, pos, switchPos));
        if (found.isEmpty()) {
            return found;
        }
        // The switch itself is part of the structure: it is detached from the world together
        // with the blocks, so nothing is left floating behind.
        found.add(switchPos);
        return found;
    }

    /**
     * True when a cell is on the switch's back side: the plane of the switch itself and
     * everything behind it. The lever face is the front, and nothing on that side ever becomes
     * part of the hull, so a structure that wraps around the switch is cut at the switch.
     */
    static boolean behind(BlockPos switchPos, Direction front, BlockPos pos) {
        Direction back = front.getOpposite();
        int dx = pos.getX() - switchPos.getX();
        int dy = pos.getY() - switchPos.getY();
        int dz = pos.getZ() - switchPos.getZ();
        return dx * back.getStepX() + dy * back.getStepY() + dz * back.getStepZ() >= 0;
    }

    /**
     * Another switch never joins the hull: every hull carries the switch that built it, and
     * swallowing the neighbour's would leave it pointing at a block that is no longer there.
     */
    private static boolean isForeignSwitch(ServerLevel level, BlockPos pos, BlockPos ownSwitch) {
        return !pos.equals(ownSwitch)
                && level.getBlockState(pos).getBlock() instanceof PhysicsSwitchBlock;
    }

    /**
     * Face-connected flood fill, without a level: the caller decides which positions may be
     * entered. Kept pure so the "only the back face joins" rule can be unit tested.
     *
     * <p>The seeds are <em>not</em> checked with {@code passable}: a caller that only knows the
     * back neighbour has already established that it is part of the hull.</p>
     *
     * @param origin limits the search to {@code radius} blocks around this position
     */
    static Set<BlockPos> flood(Set<BlockPos> seeds, BlockPos origin, int radius, int maxBlocks,
                               java.util.function.Predicate<BlockPos> passable) {
        Set<BlockPos> visited = new LinkedHashSet<>();
        Deque<BlockPos> queue = new ArrayDeque<>(seeds);
        double radiusSq = (double) radius * radius;

        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        while (!queue.isEmpty() && visited.size() < maxBlocks) {
            BlockPos pos = queue.poll();
            if (!visited.add(pos)) {
                continue;
            }
            for (Direction direction : Direction.values()) {
                cursor.setWithOffset(pos, direction);
                if (visited.contains(cursor) || cursor.distSqr(origin) > radiusSq) {
                    continue;
                }
                if (passable.test(cursor)) {
                    // Copy: MutableBlockPos is reused for the next neighbour.
                    queue.add(cursor.immutable());
                }
            }
        }

        return visited;
    }

    /**
     * Everything is physical: no block-entity check, no hardness check. Only blocks
     * the simulation cannot represent are skipped.
     */
    public static boolean isAssemblable(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (state.isAir()) {
            return false;
        }
        VoxelShape shape = state.getCollisionShape(level, pos);
        return !shape.isEmpty();
    }
}
