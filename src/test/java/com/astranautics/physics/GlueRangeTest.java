package com.astranautics.physics;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What one glue range glues.
 *
 * <p>The original (Create 0.5.x) rule: the range is the box between the start and the end click,
 * and a block is glued when it is <b>inside that box</b> and <b>connected to the start or the end
 * block</b>. A corner of the box that nothing reaches stays unglued, so a big range around a base
 * cannot quietly glue a room the player never touched.</p>
 */
class GlueRangeTest {
    private static BlockPos p(int x, int y, int z) {
        return new BlockPos(x, y, z);
    }

    private static Set<BlockPos> box(int x0, int y0, int z0, int x1, int y1, int z1) {
        Set<BlockPos> out = new HashSet<>();
        for (int x = x0; x <= x1; x++) {
            for (int y = y0; y <= y1; y++) {
                for (int z = z0; z <= z1; z++) {
                    out.add(p(x, y, z));
                }
            }
        }
        return out;
    }

    @Test
    void aSolidBoxIsGluedWhole() {
        Set<BlockPos> build = box(0, 0, 0, 2, 2, 2);
        Set<BlockPos> cells = GlueRange.resolve(p(0, 0, 0), p(2, 2, 2), build::contains, 4096);
        assertEquals(27, cells.size());
    }

    @Test
    void onlyWhatReachesAnEndIsGlued() {
        // Two piles inside one big range, one block of air between them: the second pile does not
        // reach either end (the ends are both in the first pile), so it stays in the world.
        Set<BlockPos> build = new HashSet<>(box(0, 0, 0, 1, 1, 1));
        build.addAll(box(3, 0, 0, 4, 1, 1));
        Set<BlockPos> cells = GlueRange.resolve(p(0, 0, 0), p(1, 1, 1), build::contains, 4096);
        assertEquals(8, cells.size());
        assertFalse(cells.contains(p(3, 0, 0)));
    }

    @Test
    void theSecondEndBringsInItsOwnSide() {
        // The same two piles, but the range is marked from one pile to the other: both ends are
        // glued, and so is everything that reaches them.
        Set<BlockPos> build = new HashSet<>(box(0, 0, 0, 1, 1, 1));
        build.addAll(box(3, 0, 0, 4, 1, 1));
        Set<BlockPos> cells = GlueRange.resolve(p(0, 0, 0), p(4, 1, 1), build::contains, 4096);
        assertEquals(16, cells.size());
    }

    @Test
    void nothingOutsideTheBoxIsGlued() {
        Set<BlockPos> build = box(0, 0, 0, 5, 0, 0);
        Set<BlockPos> cells = GlueRange.resolve(p(0, 0, 0), p(2, 0, 0), build::contains, 4096);
        assertEquals(Set.of(p(0, 0, 0), p(1, 0, 0), p(2, 0, 0)), cells);
    }

    @Test
    void aGapStopsTheRange() {
        // The end click landed on a broken block: the far side is not a start point, so the range
        // is only what the first click actually reaches.
        Set<BlockPos> build = Set.of(p(0, 0, 0), p(2, 0, 0));
        Set<BlockPos> cells = GlueRange.resolve(p(0, 0, 0), p(2, 0, 0), build::contains, 4096);
        assertEquals(2, cells.size(), "both ends are real blocks, so both are glued");

        Set<BlockPos> oneSide = Set.of(p(0, 0, 0));
        Set<BlockPos> only = GlueRange.resolve(p(0, 0, 0), p(2, 0, 0), oneSide::contains, 4096);
        assertEquals(Set.of(p(0, 0, 0)), only, "the gap is air, so nothing beyond it is glued");
    }

    @Test
    void aRangeKnowsItsBoxAndItsVolume() {
        GlueRange range = new GlueRange(p(1, 2, 3), p(3, 5, 4), Set.of(p(1, 2, 3)));
        assertTrue(range.contains(p(2, 4, 3)));
        assertFalse(range.contains(p(0, 2, 3)));
        assertEquals(3L * 4L * 2L, range.volume());
        assertFalse(range.tooBig());

        GlueRange huge = new GlueRange(p(0, 0, 0), p(64, 64, 64), Set.of());
        assertTrue(huge.tooBig(), "a 65^3 box is past the limit");
    }

    @Test
    void aCellCanBeItsOwnRange() {
        GlueRange single = GlueRange.single(p(4, 5, 6));
        assertTrue(single.contains(p(4, 5, 6)));
        assertEquals(Set.of(p(4, 5, 6)), single.cells());
        assertEquals(1L, single.volume());
    }
}
