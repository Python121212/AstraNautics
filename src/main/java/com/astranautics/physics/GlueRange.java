package com.astranautics.physics;

import net.minecraft.core.BlockPos;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.function.Predicate;

/**
 * One glue range: the box a player marked with a start click and an end click.
 *
 * <p>This is the original's Super Glue workflow (Create 0.5.x): hold the glue, right-click the
 * block that starts the range, right-click the block that ends it, and everything in that box
 * <b>that is connected to the start or the end block</b> is glued. Removing is a left click on the
 * range and costs no durability - only marking one does.</p>
 *
 * <p>A range keeps the cells it was resolved to, so the marker, the assembler and the removal all
 * work from the same set without recomputing a flood fill every time.</p>
 *
 * @param first the start block (the first right-click)
 * @param second the end block (the second right-click)
 * @param cells the blocks that were actually glued: inside the box and connected to an end
 */
public record GlueRange(BlockPos first, BlockPos second, Set<BlockPos> cells) {
    /** Largest box, in blocks, a single range may cover (64 x 64 x 64 is far past any build). */
    public static final int MAX_VOLUME = 32768;

    public GlueRange {
        first = first.immutable();
        second = second.immutable();
        cells = Set.copyOf(cells);
    }

    /** One glued block, as a range that covers exactly it (used when a hull is taken apart). */
    public static GlueRange single(BlockPos cell) {
        BlockPos at = cell.immutable();
        return new GlueRange(at, at, Set.of(at));
    }

    public int minX() {
        return Math.min(this.first.getX(), this.second.getX());
    }

    public int minY() {
        return Math.min(this.first.getY(), this.second.getY());
    }

    public int minZ() {
        return Math.min(this.first.getZ(), this.second.getZ());
    }

    public int maxX() {
        return Math.max(this.first.getX(), this.second.getX());
    }

    public int maxY() {
        return Math.max(this.first.getY(), this.second.getY());
    }

    public int maxZ() {
        return Math.max(this.first.getZ(), this.second.getZ());
    }

    /** True when the block is inside the selected box. */
    public boolean contains(BlockPos pos) {
        return pos.getX() >= this.minX() && pos.getX() <= this.maxX()
                && pos.getY() >= this.minY() && pos.getY() <= this.maxY()
                && pos.getZ() >= this.minZ() && pos.getZ() <= this.maxZ();
    }

    /** How many blocks the box spans (the selection limit). */
    public long volume() {
        return (long) (this.maxX() - this.minX() + 1)
                * (this.maxY() - this.minY() + 1)
                * (this.maxZ() - this.minZ() + 1);
    }

    public boolean tooBig() {
        return this.volume() > MAX_VOLUME;
    }

    /**
     * The blocks a range glues: everything inside the box that is connected - through blocks
     * inside the box - to the start block or to the end block.
     *
     * <p>That is the original's rule, and it is what stops a range around a whole base from
     * gluing the walls of a room the player never touched: only the part that reaches an end of
     * the range is glued.</p>
     *
     * @param solid what counts as a block (air and anything without a collision shape does not)
     */
    public static Set<BlockPos> resolve(BlockPos first, BlockPos second,
                                        Predicate<BlockPos> solid, int maxCells) {
        BlockPos min = new BlockPos(Math.min(first.getX(), second.getX()),
                Math.min(first.getY(), second.getY()), Math.min(first.getZ(), second.getZ()));
        BlockPos max = new BlockPos(Math.max(first.getX(), second.getX()),
                Math.max(first.getY(), second.getY()), Math.max(first.getZ(), second.getZ()));

        Set<BlockPos> cells = new LinkedHashSet<>();
        Deque<BlockPos> queue = new ArrayDeque<>();
        Set<BlockPos> seen = new LinkedHashSet<>();
        for (BlockPos end : new BlockPos[]{first.immutable(), second.immutable()}) {
            if (inside(end, min, max) && solid.test(end) && seen.add(end)) {
                queue.add(end);
            }
        }
        while (!queue.isEmpty() && cells.size() < maxCells) {
            BlockPos cell = queue.poll();
            cells.add(cell);
            for (BlockPos offset : HullGraph.FACES) {
                if (cells.size() >= maxCells) {
                    break;
                }
                BlockPos next = cell.offset(offset.getX(), offset.getY(), offset.getZ());
                if (!inside(next, min, max) || !seen.add(next) || !solid.test(next)) {
                    continue;
                }
                queue.add(next);
            }
        }
        return cells;
    }

    private static boolean inside(BlockPos pos, BlockPos min, BlockPos max) {
        return pos.getX() >= min.getX() && pos.getX() <= max.getX()
                && pos.getY() >= min.getY() && pos.getY() <= max.getY()
                && pos.getZ() >= min.getZ() && pos.getZ() <= max.getZ();
    }
}
