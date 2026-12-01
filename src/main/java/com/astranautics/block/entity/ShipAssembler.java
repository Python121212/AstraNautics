package com.astranautics.block.entity;

import com.astranautics.AstraNautics;
import com.astranautics.block.PhysicsSwitchBlock;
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

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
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
    public record Result(@Nullable PhysicsShip ship, int blocks, Reason reason, int arg, String detail,
                         int pieces) {
        /** Single-piece result. */
        public Result(@Nullable PhysicsShip ship, int blocks, Reason reason, int arg, String detail) {
            this(ship, blocks, reason, arg, detail, 1);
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

        // Glue is applied to ordinary blocks before the build is physical, so the bonds that
        // define this contraption live in the level's store, not on an entity yet.
        GlueStore glue = GlueStore.get(level);

        Set<BlockPos> found;
        try {
            found = floodFill(level, switchPos, backPos, front, radius, maxBlocks, glue);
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
        final BlockPos corner = new BlockPos(minX, minY, minZ);

        // Two piles of blocks are two ships, even when the switch is what joined them: the same
        // rule the split-on-damage path uses. Without this, a switch standing between two
        // structures would hand back a single body spanning a hole.
        List<Set<BlockPos>> parts;
        try {
            parts = pieces(found, switchPos, backPos, glue.all());
        } catch (Exception exception) {
            AstraNautics.LOGGER.error("[astranautics] splitting the structure at {} failed", switchPos, exception);
            parts = List.of(found);
        }
        Set<BlockPos> primaryPart = parts.stream()
                .filter(part -> part.contains(switchPos))
                .findFirst().orElse(parts.get(0));

        // Glue that ends up inside a hull now belongs to the hull. It is taken out of the world
        // store so the marker stops drawing bonds where the blocks no longer are, and it is put
        // back when the hull is dissolved (PhysicsShip#dissolve).
        Set<HullGraph.Bond> carried = new LinkedHashSet<>();
        for (Set<BlockPos> part : parts) {
            carried.addAll(HullGraph.retain(glue.all(), part));
        }

        PhysicsShip primaryShip = null;
        Set<BlockPos> taken = new LinkedHashSet<>();
        int spawned = 0;

        for (Set<BlockPos> part : parts) {
            Map<BlockPos, BlockState> localVoxels = new LinkedHashMap<>();
            Map<BlockPos, CompoundTag> blockEntityData = new LinkedHashMap<>();
            for (BlockPos pos : part) {
                BlockPos local = pos.subtract(corner);
                localVoxels.put(local, level.getBlockState(pos));

                // Chests / signs / machines keep their contents while the hull is physical.
                // One block from another mod that refuses to serialise must not abort the whole
                // assembly, so its data is dropped and everything else still goes.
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
                            "the physics_ship entity type is missing", parts.size());
                }
                ship.initialise(structure, worldCenter);
                ship.setBlockEntityData(blockEntityData);

                // The piece keeps the glue that is on it, in hull-local coordinates: that is what
                // holds it together when blocks are blown out of it later.
                Set<HullGraph.Bond> localBonds = new LinkedHashSet<>();
                for (HullGraph.Bond bond : HullGraph.retain(glue.all(), part)) {
                    localBonds.add(HullGraph.Bond.of(bond.a().subtract(corner), bond.b().subtract(corner)));
                }
                ship.adoptGlue(localBonds);
            } catch (Exception exception) {
                // Never let a broken structure take the server thread down with it.
                AstraNautics.LOGGER.error("[astranautics] building the ship entity around {} failed",
                        switchPos, exception);
                continue;
            }

            try {
                if (!level.addFreshEntity(ship)) {
                    continue;
                }
            } catch (Exception exception) {
                AstraNautics.LOGGER.error("[astranautics] spawning the ship around {} failed",
                        switchPos, exception);
                continue;
            }

            spawned++;
            taken.addAll(part);
            if (part == primaryPart || primaryShip == null) {
                primaryShip = ship;
            }
        }

        if (spawned == 0 || primaryShip == null) {
            return new Result(null, found.size(), Reason.SPAWN_REFUSED, 0,
                    "the server refused to spawn the ship entity", parts.size());
        }

        for (HullGraph.Bond bond : carried) {
            glue.remove(bond);
        }

        // Remove the source blocks only after the entities exist, and only the blocks that
        // actually became a ship. The switch goes last: removing the block that owns the block
        // entity we are ticking is the least invasive when it happens at the very end.
        for (BlockPos pos : taken) {
            if (!pos.equals(switchPos)) {
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2 | 16);
            }
        }
        if (taken.contains(switchPos)) {
            level.setBlock(switchPos, Blocks.AIR.defaultBlockState(), 2 | 16);
        }

        String detail = taken.size() + " blocks assembled"
                + (spawned > 1 ? " in " + spawned + " pieces" : "");
        return new Result(primaryShip, taken.size(), Reason.OK, taken.size(), detail, spawned);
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
            return floodFill(level, switchPos, backPos, front, radius, maxBlocks,
                    GlueStore.get(level)).size();
        } catch (Exception exception) {
            AstraNautics.LOGGER.error("[astranautics] preview around {} failed", switchPos, exception);
            return 0;
        }
    }

    /** Flood fill without glue: what a plain face-contact search would find. */
    private static Set<BlockPos> floodFill(ServerLevel level, BlockPos switchPos, BlockPos backPos,
                                           Direction front, int radius, int maxBlocks) {
        return floodFill(level, switchPos, backPos, front, radius, maxBlocks, null);
    }

    /**
     * Flood fill that also follows glue.
     *
     * <p>Face contact alone would stop at a gap, so a build that is held together by glue across
     * a hole would come out as two hulls - or, worse, the far part would not be assembled at all
     * and would be left in the world. Every cell that joins the hull pulls its glued partners in
     * with it, which is exactly the original rule: the glued blocks are the contraption.</p>
     *
     * @param glue the level's glue, or {@code null} to ignore glue
     */
    private static Set<BlockPos> floodFill(ServerLevel level, BlockPos switchPos, BlockPos backPos,
                                           Direction front, int radius, int maxBlocks,
                                           GlueStore glue) {
        // Every cell is looked at from up to six neighbours; a block lookup plus a collision
        // shape is not free, so each answer is remembered for this assembly only.
        Map<BlockPos, Boolean> cache = new HashMap<>();
        java.util.function.Predicate<BlockPos> passable = pos -> {
            BlockPos key = pos.immutable();
            return cache.computeIfAbsent(key, at -> behind(switchPos, front, at)
                    && isAssemblable(level, at)
                    && !isForeignSwitch(level, at, switchPos));
        };
        double radiusSq = (double) radius * radius;
        Set<BlockPos> found = flood(Set.of(backPos), switchPos, radius, maxBlocks, passable);
        if (found.isEmpty()) {
            return found;
        }

        // Glue bridges gaps: pull in the bonded partner of every cell that joined, then keep
        // flooding from there until nothing new comes in.
        if (glue != null) {
            Set<BlockPos> frontier = new LinkedHashSet<>();
            for (BlockPos cell : found) {
                frontier.addAll(glue.partnersOf(cell));
            }
            while (!frontier.isEmpty() && found.size() < maxBlocks) {
                Set<BlockPos> seeds = new LinkedHashSet<>();
                for (BlockPos partner : frontier) {
                    if (found.contains(partner) || partner.distSqr(switchPos) > radiusSq) {
                        continue;
                    }
                    BlockPos key = partner.immutable();
                    if (cache.computeIfAbsent(key, at -> behind(switchPos, front, at)
                            && isAssemblable(level, at)
                            && !isForeignSwitch(level, at, switchPos))) {
                        seeds.add(key);
                    }
                }
                if (seeds.isEmpty()) {
                    break;
                }
                Set<BlockPos> grew = flood(seeds, switchPos, radius, maxBlocks - found.size(), passable);
                if (!found.addAll(grew)) {
                    break;
                }
                frontier = new LinkedHashSet<>();
                for (BlockPos cell : grew) {
                    frontier.addAll(glue.partnersOf(cell));
                }
            }
        }

        // The switch itself is part of the structure: it is detached from the world together
        // with the blocks, so nothing is left floating behind.
        found.add(switchPos);
        return found;
    }

    /**
     * Splits what the fill found into one ship per connected piece.
     *
     * <p>The switch cell is <b>not</b> allowed to join pieces: a switch standing in a gap touches
     * both piles, and that must not weld them back into one body. It belongs to the piece on its
     * back side (or the biggest piece when the back neighbour was not part of the hull), which is
     * also the piece that keeps the switch after assembly - the switch is inside the hull, so it
     * travels with it.</p>
     *
     * <p>Pure and level-free on purpose: this is the rule the screenshot case depends on.</p>
     */
    static List<Set<BlockPos>> pieces(Set<BlockPos> found, BlockPos switchPos, BlockPos backPos) {
        return pieces(found, switchPos, backPos, List.of());
    }

    /**
     * {@link #pieces(Set, BlockPos, BlockPos)} with glue: two parts that do not touch but are
     * glued together are one contraption, which is the whole point of gluing a build before it is
     * assembled.
     */
    static List<Set<BlockPos>> pieces(Set<BlockPos> found, BlockPos switchPos, BlockPos backPos,
                                      java.util.Collection<HullGraph.Bond> bonds) {
        Set<BlockPos> cells = new LinkedHashSet<>(found);
        cells.remove(switchPos);

        List<Set<BlockPos>> parts = new ArrayList<>();
        if (!cells.isEmpty()) {
            parts.addAll(HullGraph.components(cells, bonds));
        }
        if (!found.contains(switchPos)) {
            return parts;
        }

        Set<BlockPos> owner = null;
        for (Set<BlockPos> part : parts) {
            if (part.contains(backPos)) {
                owner = part;
                break;
            }
        }
        if (owner == null) {
            if (parts.isEmpty()) {
                parts.add(new LinkedHashSet<>());
            }
            owner = parts.get(0);
        }
        owner.add(switchPos);
        return parts;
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
     * Face flood fill over the same neighbourhood {@link HullGraph} uses, without a level: the
     * caller decides which positions may be entered. Kept pure so the "only the back face joins"
     * rule can be unit tested.
     *
     * <p>Only blocks that share a face join. Anything with no block between it and the build is a
     * separate contraption with its own physics; glue is what bridges a gap.</p>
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
            for (BlockPos offset : HullGraph.FACES) {
                cursor.set(pos.getX() + offset.getX(), pos.getY() + offset.getY(),
                        pos.getZ() + offset.getZ());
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
