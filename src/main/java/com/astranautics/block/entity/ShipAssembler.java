package com.astranautics.block.entity;

import com.astranautics.AstraNautics;
import com.astranautics.block.PhysicsSwitchBlock;
import com.astranautics.config.AstraConfig;
import com.astranautics.entity.ModEntities;
import com.astranautics.entity.PhysicsShip;
import com.astranautics.physics.GlueStore;
import com.astranautics.physics.HullGraph;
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

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Takes the blocks that belong to a physics assembler and turns them into a {@link PhysicsShip}.
 *
 * <p><b>The block behind the lever, plus whatever is glued to it.</b> That is the original's
 * workflow: paint the build with Super Glue, then pull the lever. With no glue at all the lever
 * makes exactly <b>one block</b> physical - you can then build onto it block by block. With glue,
 * every painted block chained to the block behind the lever joins in.</p>
 *
 * <p>The switch has a front (the lever face the player looks at) and a back (the face it was
 * placed against). Nothing on the front side joins, and another switch is never swallowed.</p>
 *
 * <p>Every block is allowed in, including creative-only blocks such as bedrock and blocks with a
 * block entity (chest, command block, ...). Only air, blocks without a collision shape (flowers,
 * torches, fluids), the mod's own controller blocks and blocks beyond the radius are skipped. The
 * contents of block entities travel with the hull. Glue painted inside the hull moves to the hull,
 * and comes back to the world when the hull is dissolved.</p>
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
    public record Result(@Nullable PhysicsShip ship, int blocks, Reason reason, int arg, String detail,
                         int pieces, int leftBehind) {
        /** Single-piece result. */
        public Result(@Nullable PhysicsShip ship, int blocks, Reason reason, int arg, String detail) {
            this(ship, blocks, reason, arg, detail, 1, 0);
        }

        public Result(@Nullable PhysicsShip ship, int blocks, Reason reason, int arg, String detail,
                      int pieces) {
            this(ship, blocks, reason, arg, detail, pieces, 0);
        }

        /** True when the build was bigger than the assembly window and part of it stayed. */
        public boolean incomplete() {
            return this.leftBehind > 0;
        }

        /**
         * Told after an assembly that could not take the whole build.
         *
         * <p>This is the answer to "the blocks did not disappear": they were outside the switch's
         * radius or past the block limit, so they never joined. Saying so beats leaving the player
         * to wonder why half of their ship is still standing in the world.</p>
         */
        public Component leftoverMessage() {
            return Component.translatable("message.astranautics.ship.left_behind", this.leftBehind,
                            AstraConfig.ASSEMBLY_RADIUS.get(), AstraConfig.MAX_BLOCKS.get())
                    .withStyle(ChatFormatting.YELLOW);
        }

        public boolean ok() {
            return this.ship != null;
        }

        public Component message() {
            MutableComponent text = switch (this.reason) {
                case NONE -> Component.translatable("message.astranautics.reason.none");
                case OK -> this.pieces > 1
                        ? Component.translatable(
                                "message.astranautics.physics_switch.assembled_pieces",
                                this.blocks, this.pieces)
                        : Component.translatable(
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
     * Assembles the block behind the switch and everything glued to it.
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

        // Glue is painted on ordinary blocks before the build is physical, so it lives in the
        // level's store until the lever is pulled.
        GlueStore glue = GlueStore.get(level);
        Set<BlockPos> painted = glue.all();

        Set<BlockPos> found;
        try {
            found = hullCells(level, switchPos, backPos, front, radius, maxBlocks, painted);
        } catch (Exception exception) {
            AstraNautics.LOGGER.error("[astranautics] scanning the structure around {} failed", switchPos, exception);
            return exception(exception);
        }

        if (found.isEmpty()) {
            return new Result(null, 0, Reason.EMPTY, radius,
                    "no blocks with a collision shape within " + radius + " blocks");
        }

        // What the build would have been without the assembly window: everything glued to the
        // switch, wherever it is. The difference is what the player sees left behind, and telling
        // them the number (plus the two config values) is the difference between "the mod is
        // broken" and "raise assemblyRadius".
        int leftBehind = 0;
        try {
            Set<BlockPos> wholeBuild = hullCells(switchPos, backPos, painted, Integer.MAX_VALUE,
                    pos -> behind(switchPos, front, pos)
                            && isAssemblable(level, pos)
                            && !isForeignSwitch(level, pos, switchPos));
            leftBehind = Math.max(0, wholeBuild.size() - found.size());
        } catch (Exception exception) {
            AstraNautics.LOGGER.warn("[astranautics] could not measure the untaken part of the build at {}",
                    switchPos, exception);
        }

        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;
        for (BlockPos pos : found) {
            minX = Math.min(minX, pos.getX());
            minY = Math.min(minY, pos.getY());
            minZ = Math.min(minZ, pos.getZ());
        }
        final BlockPos corner = new BlockPos(minX, minY, minZ);

        Map<BlockPos, BlockState> localVoxels = new LinkedHashMap<>();
        Map<BlockPos, CompoundTag> blockEntityData = new LinkedHashMap<>();
        for (BlockPos pos : found) {
            BlockPos local = pos.subtract(corner);
            localVoxels.put(local, level.getBlockState(pos));

            // Chests / signs / machines keep their contents while the hull is physical. One block
            // from another mod that refuses to serialise must not abort the whole assembly, so its
            // data is dropped and everything else still goes.
            BlockEntity blockEntity = level.getBlockEntity(pos);
            if (blockEntity != null && !(blockEntity instanceof PhysicsSwitchBlockEntity)) {
                try {
                    CompoundTag data = blockEntity.saveWithoutMetadata();
                    if (!data.isEmpty()) {
                        blockEntityData.put(local, data);
                    }
                } catch (Exception exception) {
                    AstraNautics.LOGGER.warn("[astranautics] could not save the block entity at {} ({})",
                            pos, blockEntity.getClass().getName(), exception);
                }
            }
        }

        // Glue that ends up inside the hull now belongs to the hull: it holds the hull together
        // when blocks are knocked out of it. It leaves the world store (so the marker stops
        // drawing it in mid-air) and is written back by PhysicsShip#dissolve.
        Set<BlockPos> hullGlue = HullGraph.retainGlue(painted, found);
        Set<BlockPos> localGlue = new LinkedHashSet<>();
        for (BlockPos cell : hullGlue) {
            localGlue.add(cell.subtract(corner));
        }

        PhysicsShip ship;
        try {
            ShipStructure structure = ShipStructure.of(localVoxels);
            Vector3d centerOfMass = structure.getCenterOfMass();
            Vector3d worldCenter = new Vector3d(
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
            ship.adoptGlue(localGlue);
        } catch (Exception exception) {
            // Never let a broken structure take the server thread down with it.
            AstraNautics.LOGGER.error("[astranautics] building the ship entity around {} failed",
                    switchPos, exception);
            return exception(exception);
        }

        try {
            if (!level.addFreshEntity(ship)) {
                return new Result(null, found.size(), Reason.SPAWN_REFUSED, 0,
                        "the server refused to spawn the ship entity");
            }
        } catch (Exception exception) {
            AstraNautics.LOGGER.error("[astranautics] spawning the ship around {} failed",
                    switchPos, exception);
            return exception(exception);
        }

        // Remove the source blocks only after the entity exists. The switch goes last: removing
        // the block that owns the block entity we are ticking is the least invasive at the end.
        for (BlockPos pos : found) {
            if (!pos.equals(switchPos)) {
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2 | 16);
            }
        }
        if (found.contains(switchPos)) {
            level.setBlock(switchPos, Blocks.AIR.defaultBlockState(), 2 | 16);
        }

        // A block that is both in the hull and still in the world is a duplicate: it can be mined
        // for a free item and it keeps the place the hull was taken from occupied. Sweep once and
        // say so in the log, so a block that refuses to go is visible instead of silently doubling.
        int stubborn = 0;
        for (BlockPos pos : found) {
            if (!level.getBlockState(pos).isAir()) {
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2 | 16);
                stubborn++;
            }
        }
        if (stubborn > 0) {
            AstraNautics.LOGGER.warn("[astranautics] {} block(s) stayed in the world after "
                    + "assembling at {}; removed on the second pass", stubborn, switchPos);
        }

        // The glue now lives on the hull. This is bookkeeping: if it ever fails, the world must not
        // keep the blocks in place (that would duplicate the hull), so it runs after the removal
        // and cannot take the assembly down with it.
        try {
            glue.removeCells(hullGlue);
        } catch (Exception exception) {
            AstraNautics.LOGGER.error("[astranautics] could not move the glue of the hull at {} "
                    + "out of the world store; the hull itself is fine", switchPos, exception);
        }

        // Anyone who was standing inside the build is now inside the ship: put them on the deck.
        int lifted = 0;
        try {
            lifted = ship.liftOutOccupants(level);
        } catch (Exception exception) {
            AstraNautics.LOGGER.error("[astranautics] could not move the entities out of the new hull "
                    + "at {}", switchPos, exception);
        }
        if (lifted > 0) {
            AstraNautics.LOGGER.info("[astranautics] moved {} entit(ies) out of the new hull at {}",
                    lifted, switchPos);
        }

        if (leftBehind > 0) {
            AstraNautics.LOGGER.warn("[astranautics] {} block(s) of the build at {} stayed in the world "
                            + "(assemblyRadius {}, maxBlocks {})", leftBehind, switchPos,
                    AstraConfig.ASSEMBLY_RADIUS.get(), AstraConfig.MAX_BLOCKS.get());
        }

        String detail = found.size() + " blocks assembled"
                + (hullGlue.isEmpty() ? " (no glue: one block)" : " (" + hullGlue.size() + " glued cells)");
        return new Result(ship, found.size(), Reason.OK, found.size(), detail, 1, leftBehind);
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
            return hullCells(level, switchPos, backPos, front, radius, maxBlocks,
                    GlueStore.get(level).all()).size();
        } catch (Exception exception) {
            AstraNautics.LOGGER.error("[astranautics] preview around {} failed", switchPos, exception);
            return 0;
        }
    }

    /** The hull around a switch: the block behind it, plus every glued cell chained to it. */
    private static Set<BlockPos> hullCells(ServerLevel level, BlockPos switchPos, BlockPos backPos,
                                           Direction front, int radius, int maxBlocks,
                                           Set<BlockPos> glued) {
        // A block lookup plus a collision shape is not free, so each answer is remembered for
        // this assembly only.
        Map<BlockPos, Boolean> cache = new HashMap<>();
        double radiusSq = (double) radius * radius;
        Predicate<BlockPos> allowed = pos -> {
            BlockPos key = pos.immutable();
            return cache.computeIfAbsent(key, at -> behind(switchPos, front, at)
                    && at.distSqr(switchPos) <= radiusSq
                    && isAssemblable(level, at)
                    && !isForeignSwitch(level, at, switchPos));
        };
        return hullCells(switchPos, backPos, glued, maxBlocks, allowed);
    }

    /**
     * Pure form of {@link #hullCells(ServerLevel, BlockPos, BlockPos, Direction, int, int, Set)}:
     * the seed is always taken (the caller has checked it), then the glue chain.
     *
     * <p>No glue means {@code found == {backPos, switchPos}} - one block, exactly like the original
     * "turn a single block into a physics contraption and build on it".</p>
     */
    static Set<BlockPos> hullCells(BlockPos switchPos, BlockPos backPos, Set<BlockPos> glued,
                                   int maxBlocks, Predicate<BlockPos> allowed) {
        Set<BlockPos> found = HullGraph.gluedCluster(backPos, glued, allowed, Math.max(1, maxBlocks - 1));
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
