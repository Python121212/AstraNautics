package com.astranautics.physics;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** A ship has to come back in one piece, even when something is standing where it would land. */
class DissolvePlacementTest {
    private static BlockPos p(int y) {
        return new BlockPos(0, y, 0);
    }

    @Test
    void nothingInTheWayMeansNoLift() {
        List<BlockPos> targets = List.of(p(5), p(6));
        assertEquals(0, DissolvePlacement.lift(targets, pos -> true));
    }

    @Test
    void aGrassBlockUnderneathLiftsTheShipAboveIt() {
        // The hull would come back with its bottom cell in the grass block at y=5.
        Set<BlockPos> grass = Set.of(p(5));
        List<BlockPos> targets = List.of(p(5), p(6), p(7));
        int lift = DissolvePlacement.lift(targets, pos -> !grass.contains(pos));
        assertEquals(1, lift, "the whole shape moves up one block, nothing is dropped");
    }

    @Test
    void theSmallestLiftWins() {
        // Two obstacles: y=5 and y=6 are taken, so the structure needs lifting by 2.
        Set<BlockPos> taken = Set.of(p(5), p(6));
        List<BlockPos> targets = List.of(p(5), p(6), p(7));
        assertEquals(2, DissolvePlacement.lift(targets, pos -> !taken.contains(pos)));
    }

    @Test
    void hopelessCasesAreReported() {
        List<BlockPos> targets = List.of(p(5));
        assertEquals(-1, DissolvePlacement.lift(targets, pos -> false));
    }

    @Test
    void noCellsMeansNothingToDo() {
        assertEquals(0, DissolvePlacement.lift(List.of(), pos -> false));
    }
}
