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
 *
 * <p>Glue is a <b>set of painted cells</b>, not a list of pairs: any two painted cells within
 * {@link HullGraph#GLUE_REACH} stick together, and so do the blocks they are painted on when they
 * share a face.</p>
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

    /** Glue painted on both sides of a hole keeps ■■_■■ as one hull. */
    @Test
    void glueHoldsTheHalvesTogetherAcrossAGap() {
        Set<BlockPos> broken = Set.of(p(0, 0), p(1, 0), p(3, 0), p(4, 0));
        Set<BlockPos> glued = Set.of(p(1, 0), p(3, 0));
        assertEquals(1, HullGraph.components(broken, glued).size(), "glued across the gap");
        assertTrue(HullGraph.connected(broken, glued));
    }

    /** Paint that is further apart than the reach is not a bridge. */
    @Test
    void paintOutOfReachDoesNotHold() {
        Set<BlockPos> cells = Set.of(p(0, 0), new BlockPos(9, 0, 0));
        Set<BlockPos> glued = Set.of(p(0, 0), new BlockPos(9, 0, 0));
        assertEquals(2, HullGraph.components(cells, glued).size());
        assertTrue(HullGraph.withinReach(p(0, 0), new BlockPos(4, 4, 4)));
        assertFalse(HullGraph.withinReach(p(0, 0), new BlockPos(5, 0, 0)));
    }

    /** Only the paint inside a piece goes with it when the hull breaks. */
    @Test
    void aPieceKeepsOnlyItsOwnPaint() {
        Set<BlockPos> piece = Set.of(p(0, 0), p(1, 0));
        Set<BlockPos> painted = Set.of(p(0, 0), p(5, 5));
        assertEquals(Set.of(p(0, 0)), HullGraph.retainGlue(painted, piece));
    }

    @Test
    void onlyFacesConnect() {
        assertTrue(HullGraph.touches(p(0, 0), p(1, 0)), "face");
        assertFalse(HullGraph.touches(p(0, 0), p(1, 1)), "a corner is not a face");
        assertFalse(HullGraph.touches(new BlockPos(0, 0, 0), new BlockPos(1, 1, 1)), "corner");

        Set<BlockPos> diagonal = Set.of(p(0, 0), p(1, 1));
        assertEquals(2, HullGraph.components(diagonal, Set.of()).size(),
                "no block in between: two bodies");
        assertEquals(2, HullGraph.components(Set.of(p(0, 0), p(2, 2)), Set.of()).size());
    }

    @Test
    void aDiagonalGapIsClosedByGlue() {
        Set<BlockPos> diagonal = Set.of(p(0, 0), p(1, 1));
        assertEquals(1, HullGraph.components(diagonal, Set.of(p(0, 0), p(1, 1))).size());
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

    // --- what the assembler takes -------------------------------------------------------------

    /** No glue: the lever makes exactly one block physical. */
    @Test
    void theClusterWithoutGlueIsTheSeedAlone() {
        BlockPos seed = new BlockPos(0, 0, 0);
        Set<BlockPos> cluster = HullGraph.gluedCluster(seed, Set.of(), pos -> true, 64);
        assertEquals(Set.of(seed), cluster);
    }

    /** Paint next to the seed comes in, and the rest of the stroke with it. */
    @Test
    void theClusterIsThePaintedChainFromTheSeed() {
        BlockPos seed = new BlockPos(0, 0, 0);
        Set<BlockPos> painted = Set.of(new BlockPos(0, 0, 1), new BlockPos(0, 0, 2),
                new BlockPos(1, 0, 2));
        Set<BlockPos> cluster = HullGraph.gluedCluster(seed, painted, pos -> true, 64);
        assertEquals(4, cluster.size(), "seed plus the painted chain: " + cluster);
    }

    /** A second, unpainted build is never pulled in. */
    @Test
    void theClusterStopsAtThePaint() {
        BlockPos seed = new BlockPos(0, 0, 0);
        Set<BlockPos> painted = Set.of(new BlockPos(0, 0, 1));
        Set<BlockPos> cluster = HullGraph.gluedCluster(seed, painted, pos -> true, 64);
        assertTrue(cluster.contains(new BlockPos(0, 0, 1)));
        assertFalse(cluster.contains(new BlockPos(0, 0, 2)), "a block two away was never painted");
    }

    /** Paint outside what the hull may contain (in front of the lever, outside the radius) is skipped. */
    @Test
    void theClusterRespectsTheAllowedSet() {
        BlockPos seed = new BlockPos(0, 0, 0);
        Set<BlockPos> painted = Set.of(new BlockPos(0, 0, 1), new BlockPos(0, 0, 2));
        Set<BlockPos> cluster = HullGraph.gluedCluster(seed, painted,
                pos -> !pos.equals(new BlockPos(0, 0, 2)), 64);
        assertEquals(Set.of(seed, new BlockPos(0, 0, 1)), cluster);
    }

    @Test
    void theClusterRespectsTheBudget() {
        BlockPos seed = new BlockPos(0, 0, 0);
        Set<BlockPos> painted = Set.of(new BlockPos(0, 0, 1), new BlockPos(0, 0, 2),
                new BlockPos(0, 0, 3));
        assertEquals(2, HullGraph.gluedCluster(seed, painted, pos -> true, 2).size());
    }

    @Test
    void reachIsBounded() {
        assertEquals(HullGraph.GLUE_REACH, 4);
        assertTrue(HullGraph.withinReach(p(0, 0), new BlockPos(2, 2, 2)));
        assertTrue(HullGraph.withinReach(p(0, 0), new BlockPos(4, 4, 4)), "the reach is 4, measured diagonally");
        assertFalse(HullGraph.withinReach(p(0, 0), new BlockPos(5, 0, 0)));
    }
}
