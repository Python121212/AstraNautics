package com.astranautics.physics;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Which cells hold a hull together, after Create: Aeronautics: a contraption that breaks into
 * disconnected pieces becomes several contraptions, and glue is what keeps a hull in one piece
 * across a gap.
 */
class HullGraphTest {
    private static BlockPos p(int x, int z) {
        return new BlockPos(x, 0, z);
    }

    /** Five cells in a row, the middle one gone: the user's ■■_■■. */
    @Test
    void breakingTheMiddleOfARowSplitsItInTwo() {
        Set<BlockPos> row = Set.of(p(0, 0), p(1, 0), p(2, 0), p(3, 0), p(4, 0));
        assertEquals(1, HullGraph.components(row, Set.of()).size(), "an intact row is one hull");

        Set<BlockPos> broken = Set.of(p(0, 0), p(1, 0), p(3, 0), p(4, 0));
        List<Set<BlockPos>> pieces = HullGraph.components(broken, Set.of());
        assertEquals(2, pieces.size(), "the halves are two hulls");
        assertEquals(2, pieces.get(0).size());
        assertEquals(2, pieces.get(1).size());
        assertFalse(HullGraph.connected(broken, Set.of()));
    }

    @Test
    void theBiggestPieceComesFirst() {
        Set<BlockPos> cells = Set.of(p(0, 0), p(1, 0), p(2, 0), p(5, 0), p(6, 0));
        List<Set<BlockPos>> pieces = HullGraph.components(cells, Set.of());
        assertEquals(2, pieces.size());
        assertEquals(3, pieces.get(0).size(), "the piece that stays in the entity is the big one");
        assertEquals(2, pieces.get(1).size());
    }

    /** A glue bond across the gap keeps ■■_■■ as one hull. */
    @Test
    void glueHoldsTheHalvesTogetherAcrossAGap() {
        Set<BlockPos> broken = Set.of(p(0, 0), p(1, 0), p(3, 0), p(4, 0));
        Set<HullGraph.Bond> bond = Set.of(HullGraph.Bond.of(p(1, 0), p(3, 0)));
        assertEquals(1, HullGraph.components(broken, bond).size(), "glued across the gap");
        assertTrue(HullGraph.connected(broken, bond));
    }

    @Test
    void aBondAcrossAGapOfFourHoldsButDanglingBondsAreDropped() {
        Set<BlockPos> cells = Set.of(p(0, 0), p(4, 0));
        // The middle cell this was glued to is gone, and the ends are 4 apart: still glued,
        // because 4 is the reach of the glue.
        Set<HullGraph.Bond> far = Set.of(HullGraph.Bond.of(p(0, 0), p(4, 0)));
        assertEquals(1, HullGraph.components(cells, far).size());

        // A bond with one end missing must be ignored, not crash the split.
        Set<HullGraph.Bond> dangling = Set.of(HullGraph.Bond.of(p(0, 0), p(9, 9)));
        assertEquals(2, HullGraph.components(cells, dangling).size());
        assertEquals(0, HullGraph.retain(dangling, cells).size());
    }

    @Test
    void bondsAreCanonicalSoEitherOrderIsOneBond() {
        HullGraph.Bond forward = HullGraph.Bond.of(p(1, 0), p(3, 0));
        HullGraph.Bond backward = HullGraph.Bond.of(p(3, 0), p(1, 0));
        assertEquals(forward, backward);
        assertEquals(p(3, 0), forward.other(p(1, 0)));
        assertEquals(p(1, 0), forward.other(p(3, 0)));
        assertEquals(2.0D, forward.distance(), 1.0E-9D);
    }

    /**
     * v3.27.0: the original's guide says the glued blocks "plus blocks touching along diagonal
     * edges" become one contraption, so an edge or corner contact holds a hull together too.
     */
    @Test
    void facesEdgesAndCornersConnect() {
        assertTrue(HullGraph.touches(p(0, 0), p(1, 0)), "face");
        assertTrue(HullGraph.touches(p(0, 0), p(1, 1)), "diagonal edge/corner");
        assertTrue(HullGraph.touches(new BlockPos(0, 0, 0), new BlockPos(1, 1, 1)), "corner");

        Set<BlockPos> diagonal = Set.of(p(0, 0), p(1, 1));
        assertEquals(1, HullGraph.components(diagonal, Set.of()).size());

        // One block of air between two cells is still a gap: those are two pieces.
        assertFalse(HullGraph.touches(p(0, 0), p(2, 0)));
        assertFalse(HullGraph.touches(new BlockPos(0, 0, 0), new BlockPos(0, 2, 2)));
        assertEquals(2, HullGraph.components(Set.of(p(0, 0), p(2, 2)), Set.of()).size());
    }

    @Test
    void aDiagonalGapIsClosedByGlue() {
        Set<BlockPos> diagonal = Set.of(p(0, 0), p(1, 1));
        Set<HullGraph.Bond> bond = Set.of(HullGraph.Bond.of(p(0, 0), p(1, 1)));
        assertEquals(1, HullGraph.components(diagonal, bond).size());
    }

    @Test
    void aRingStaysOnePiece() {
        // A 3x3 ring with an empty middle: the corners only touch diagonally, so the ring is
        // held together by its edges.
        Set<BlockPos> ring = Set.of(
                p(0, 0), p(1, 0), p(2, 0),
                p(0, 1), p(2, 1),
                p(0, 2), p(1, 2), p(2, 2));
        assertEquals(1, HullGraph.components(ring, Set.of()).size());
    }

    @Test
    void reachIsBounded() {
        HullGraph.Bond near = HullGraph.Bond.of(p(0, 0), new BlockPos(2, 2, 2));
        assertEquals(HullGraph.GLUE_REACH, 4);
        assertTrue(near.distance() <= HullGraph.GLUE_REACH);
        HullGraph.Bond far = HullGraph.Bond.of(p(0, 0), new BlockPos(4, 4, 4));
        assertTrue(far.distance() > HullGraph.GLUE_REACH);
    }
}
