package com.astranautics.physics;

import net.minecraft.core.BlockPos;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Which hull cells still hold together.
 *
 * <p>A hull is only one body while it is one piece. Nothing in the solver knows that, so
 * before this class the middle of a bridge could be blown out and the two halves would keep
 * flying in formation. Create: Aeronautics splits a contraption into one contraption per
 * disconnected piece, and this is the equivalent: two cells belong to the same piece when they
 * touch - face, edge or corner - or when the player has glued them together with {@link Bond}s
 * (which is what lets a hull survive losing the blocks between two parts).</p>
 *
 * <p><b>Edge and corner contact counts</b> (v3.27.0). The original's guide is explicit:
 * "the glued blocks, plus blocks touching along diagonal edges, become one contraption". So the
 * neighbourhood is the full 26 and a diagonal join is part of the same body - a build does not
 * fall into two pieces just because it touches corner to corner. One block of air between two
 * cells is still a real gap: those two are separate.</p>
 *
 * <p>Everything here is pure: no world, no entity, so it can be unit tested without a
 * Minecraft bootstrap.</p>
 */
public final class HullGraph {
    /**
     * The 26 neighbours: face, edge and corner contact all hold a hull together.
     *
     * <p>Public because the assembler's flood fill has to use exactly the same neighbourhood -
     * if it did not, the lever would build one contraption and the physics would immediately
     * cut it in two.</p>
     */
    public static final BlockPos[] NEIGHBOURS = buildNeighbours();

    /** How far apart two cells may be and still be glued (a small gap can be bridged). */
    public static final int GLUE_REACH = 4;

    private HullGraph() {
    }

    private static BlockPos[] buildNeighbours() {
        BlockPos[] offsets = new BlockPos[26];
        int index = 0;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx != 0 || dy != 0 || dz != 0) {
                        offsets[index++] = new BlockPos(dx, dy, dz);
                    }
                }
            }
        }
        return offsets;
    }

    /**
     * A glued pair of cells.
     *
     * <p>Stored with a canonical order so {@code Bond.of(a, b).equals(Bond.of(b, a))}, which
     * keeps the saved set free of duplicates and makes a bond removable by either endpoint.</p>
     */
    public record Bond(BlockPos a, BlockPos b) implements Comparable<Bond> {
        public Bond {
            if (compare(a, b) > 0) {
                BlockPos swap = a;
                a = b;
                b = swap;
            }
        }

        public static Bond of(BlockPos first, BlockPos second) {
            return new Bond(first, second);
        }

        public boolean touches(BlockPos cell) {
            return this.a.equals(cell) || this.b.equals(cell);
        }

        /** Other end of the bond, or {@code null} if this cell is not part of it. */
        public BlockPos other(BlockPos cell) {
            if (this.a.equals(cell)) {
                return this.b;
            }
            return this.b.equals(cell) ? this.a : null;
        }

        public double distance() {
            double dx = this.a.getX() - this.b.getX();
            double dy = this.a.getY() - this.b.getY();
            double dz = this.a.getZ() - this.b.getZ();
            return Math.sqrt(dx * dx + dy * dy + dz * dz);
        }

        @Override
        public int compareTo(Bond other) {
            int first = compare(this.a, other.a);
            return first != 0 ? first : compare(this.b, other.b);
        }

        private static int compare(BlockPos left, BlockPos right) {
            int x = Integer.compare(left.getX(), right.getX());
            if (x != 0) {
                return x;
            }
            int y = Integer.compare(left.getY(), right.getY());
            return y != 0 ? y : Integer.compare(left.getZ(), right.getZ());
        }
    }

    /** True when the two cells touch: face, edge or corner (26 neighbourhood). */
    public static boolean touches(BlockPos a, BlockPos b) {
        int dx = Math.abs(a.getX() - b.getX());
        int dy = Math.abs(a.getY() - b.getY());
        int dz = Math.abs(a.getZ() - b.getZ());
        return Math.max(dx, Math.max(dy, dz)) == 1;
    }

    /** Drops bonds that are no longer usable: an end is gone, or the pair is too far apart. */
    public static Set<Bond> retain(Collection<Bond> bonds, Set<BlockPos> cells) {
        Set<Bond> kept = new LinkedHashSet<>();
        for (Bond bond : bonds) {
            if (usable(bond, cells)) {
                kept.add(bond);
            }
        }
        return kept;
    }

    /** True when the bond is usable: both ends exist, the ends differ and the gap is short. */
    public static boolean usable(Bond bond, Set<BlockPos> cells) {
        return !bond.a().equals(bond.b())
                && cells.contains(bond.a())
                && cells.contains(bond.b())
                && bond.distance() <= GLUE_REACH;
    }

    /**
     * Splits the cells into connected pieces, largest first.
     *
     * <p>The order matters to the caller: the biggest piece stays where it is and the smaller
     * ones break off as new bodies, so a hull that loses a corner keeps its entity id, its
     * passengers and its engine state.</p>
     */
    public static List<Set<BlockPos>> components(Set<BlockPos> cells, Collection<Bond> bonds) {
        // Cell -> cells it is glued to. Touching neighbours are looked up on the fly.
        Map<BlockPos, List<BlockPos>> glued = new HashMap<>();
        for (Bond bond : retain(bonds, cells)) {
            glued.computeIfAbsent(bond.a(), key -> new ArrayList<>()).add(bond.b());
            glued.computeIfAbsent(bond.b(), key -> new ArrayList<>()).add(bond.a());
        }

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

                for (BlockPos offset : NEIGHBOURS) {
                    cursor.set(cell.getX() + offset.getX(), cell.getY() + offset.getY(),
                            cell.getZ() + offset.getZ());
                    BlockPos next = cursor.immutable();
                    if (remaining.remove(next)) {
                        queue.add(next);
                    }
                }
                for (BlockPos next : glued.getOrDefault(cell, List.of())) {
                    if (remaining.remove(next)) {
                        queue.add(next);
                    }
                }
            }
            pieces.add(piece);
        }

        pieces.sort(Comparator.comparingInt((Set<BlockPos> piece) -> piece.size()).reversed());
        return pieces;
    }

    /** True when the cells are all one piece (or there is nothing to break apart). */
    public static boolean connected(Set<BlockPos> cells, Collection<Bond> bonds) {
        return components(cells, bonds).size() <= 1;
    }
}
