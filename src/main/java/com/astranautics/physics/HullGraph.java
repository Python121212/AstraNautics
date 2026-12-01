package com.astranautics.physics;

import net.minecraft.core.BlockPos;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Which hull cells still hold together, and which glued cells belong to one contraption.
 *
 * <p>Create: Aeronautics glues a build with an area brush (Super Glue / Honey Glue). Glue is a
 * <b>set of cells</b>, not a list of pairs: every cell that was painted sticks to every other
 * painted cell within {@link #GLUE_REACH}. That gives two things this mod needs:</p>
 * <ul>
 *   <li><b>what gets assembled</b>: the assembler takes the block behind the lever and everything
 *       glued to it (a chain of glue cells). With no glue at all, that is one block;</li>
 *   <li><b>what stays one body</b>: once a hull is physical, glued cells still hold together when
 *       the blocks around them are knocked out.</li>
 * </ul>
 *
 * <p>Blocks that merely stand next to the build are not part of it, and touching corner to corner
 * is not a connection: two parts with no block between them are two bodies with their own
 * physics.</p>
 *
 * <p>Everything here is pure: no world, no entity, so it can be unit tested without a Minecraft
 * bootstrap.</p>
 */
public final class HullGraph {
    /** Face neighbours only: nothing in between means nothing to hold on to. */
    public static final BlockPos[] FACES = {
            new BlockPos(1, 0, 0), new BlockPos(-1, 0, 0),
            new BlockPos(0, 1, 0), new BlockPos(0, -1, 0),
            new BlockPos(0, 0, 1), new BlockPos(0, 0, -1)
    };

    /** How far apart two glued cells may be and still stick together. */
    public static final int GLUE_REACH = 4;

    /** Every offset within {@link #GLUE_REACH}, so a glue search is a plain neighbour scan. */
    private static final BlockPos[] REACH_OFFSETS = buildReachOffsets();

    private HullGraph() {
    }

    private static BlockPos[] buildReachOffsets() {
        List<BlockPos> offsets = new ArrayList<>();
        for (int dx = -GLUE_REACH; dx <= GLUE_REACH; dx++) {
            for (int dy = -GLUE_REACH; dy <= GLUE_REACH; dy++) {
                for (int dz = -GLUE_REACH; dz <= GLUE_REACH; dz++) {
                    if (dx != 0 || dy != 0 || dz != 0) {
                        offsets.add(new BlockPos(dx, dy, dz));
                    }
                }
            }
        }
        return offsets.toArray(new BlockPos[0]);
    }

    /** True when the two cells share a face. */
    public static boolean touches(BlockPos a, BlockPos b) {
        int dx = Math.abs(a.getX() - b.getX());
        int dy = Math.abs(a.getY() - b.getY());
        int dz = Math.abs(a.getZ() - b.getZ());
        return dx + dy + dz == 1;
    }

    /** True when two glued cells are close enough to stick to each other. */
    public static boolean withinReach(BlockPos a, BlockPos b) {
        int dx = Math.abs(a.getX() - b.getX());
        int dy = Math.abs(a.getY() - b.getY());
        int dz = Math.abs(a.getZ() - b.getZ());
        return Math.max(dx, Math.max(dy, dz)) <= GLUE_REACH;
    }

    /**
     * Splits the cells into connected pieces, largest first.
     *
     * <p>Two cells are connected when they share a face, or when both are glued and within
     * {@link #GLUE_REACH} of each other. Glue is what holds a hull together across a hole.</p>
     *
     * <p>The order matters to the caller: the biggest piece stays where it is and the smaller
     * ones break off as new bodies, so a hull that loses a corner keeps its entity id, its
     * passengers and its engine state.</p>
     */
    public static List<Set<BlockPos>> components(Set<BlockPos> cells, Set<BlockPos> glued) {
        Set<BlockPos> remaining = new LinkedHashSet<>(cells);
        List<Set<BlockPos>> pieces = new ArrayList<>();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

        while (!remaining.isEmpty()) {
            BlockPos seed = remaining.iterator().next();
            remaining.remove(seed);
            Set<BlockPos> piece = new HashSet<>();
            Deque<BlockPos> queue = new ArrayDeque<>();
            queue.add(seed);

            while (!queue.isEmpty()) {
                BlockPos cell = queue.poll();
                piece.add(cell);

                for (BlockPos offset : FACES) {
                    cursor.set(cell.getX() + offset.getX(), cell.getY() + offset.getY(),
                            cell.getZ() + offset.getZ());
                    BlockPos next = cursor.immutable();
                    if (remaining.remove(next)) {
                        queue.add(next);
                    }
                }
                if (glued.contains(cell)) {
                    for (BlockPos offset : REACH_OFFSETS) {
                        cursor.set(cell.getX() + offset.getX(), cell.getY() + offset.getY(),
                                cell.getZ() + offset.getZ());
                        BlockPos next = cursor.immutable();
                        if (glued.contains(next) && remaining.remove(next)) {
                            queue.add(next);
                        }
                    }
                }
            }
            pieces.add(piece);
        }

        pieces.sort(Comparator.comparingInt((Set<BlockPos> piece) -> piece.size()).reversed());
        return pieces;
    }

    /**
     * The hull a glue brush stroke builds: the seed (the block behind the lever) plus every glued
     * cell chained to it through other glued cells.
     *
     * <p>The seed counts as painted for the first step, so a build that was painted next to the
     * lever still comes in - the player does not have to remember to paint the block the lever sits
     * on. Nothing else is added: a build with no glue at all is exactly one block, which is the
     * original workflow (switch one block into physics, then build on top of it).</p>
     *
     * @param glued   the cells that were painted
     * @param allowed cells the hull may contain (behind the lever, a real block, in range)
     * @param budget  the maximum number of cells
     */
    public static Set<BlockPos> gluedCluster(BlockPos seed, Set<BlockPos> glued,
                                             java.util.function.Predicate<BlockPos> allowed,
                                             int budget) {
        Set<BlockPos> painted = new LinkedHashSet<>(glued);
        painted.add(seed);

        Set<BlockPos> found = new LinkedHashSet<>();
        Deque<BlockPos> queue = new ArrayDeque<>();
        queue.add(seed);
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

        while (!queue.isEmpty() && found.size() < budget) {
            BlockPos cell = queue.poll();
            if (!found.add(cell)) {
                continue;
            }
            for (BlockPos offset : REACH_OFFSETS) {
                if (found.size() >= budget) {
                    break;
                }
                cursor.set(cell.getX() + offset.getX(), cell.getY() + offset.getY(),
                        cell.getZ() + offset.getZ());
                BlockPos next = cursor.immutable();
                if (found.contains(next) || !painted.contains(next) || !allowed.test(next)) {
                    continue;
                }
                queue.add(next);
            }
        }
        return found;
    }

    /** True when the cells are all one piece (or there is nothing to break apart). */
    public static boolean connected(Set<BlockPos> cells, Set<BlockPos> glued) {
        return components(cells, glued).size() <= 1;
    }

    /** Cells of {@code cells} that are also glued - what a piece keeps when it breaks off. */
    public static Set<BlockPos> retainGlue(Collection<BlockPos> glued, Set<BlockPos> cells) {
        Set<BlockPos> kept = new LinkedHashSet<>();
        for (BlockPos cell : glued) {
            if (cells.contains(cell)) {
                kept.add(cell);
            }
        }
        return kept;
    }
}
