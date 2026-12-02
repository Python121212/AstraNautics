package com.astranautics.physics;

import net.minecraft.core.BlockPos;
import org.joml.Matrix3d;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Putting a tilted hull back must not lose, stack or shove blocks around: a quarter turn maps one
 * cell onto one cell, which is why the hull is turned instead of refusing to come apart.
 */
class PoseSnapTest {
    private static Matrix3d yawDegrees(double degrees) {
        return new Matrix3d().rotateY(Math.toRadians(degrees));
    }

    private static Matrix3d rollDegrees(double degrees) {
        return new Matrix3d().rotateZ(Math.toRadians(degrees));
    }

    @Test
    void anUprightHullIsLeftAlone() {
        Matrix3d upright = new Matrix3d();
        Matrix3d snapped = PoseSnap.nearestSquare(upright);
        assertEquals(0.0D, PoseSnap.angleDegrees(upright, snapped), 1.0E-6D);

        Vector3d position = new Vector3d(10.5D, 64.5D, -3.5D);
        Vector3d snapped2 = PoseSnap.snapPosition(snapped, new Vector3d(1.5D, 0.5D, 2.5D), position);
        assertEquals(10.5D, snapped2.x, 1.0E-9D);
        assertEquals(64.5D, snapped2.y, 1.0E-9D);
        assertEquals(-3.5D, snapped2.z, 1.0E-9D);
    }

    @Test
    void theNearestQuarterTurnIsNeverMoreThan45DegreesAway() {
        for (double degrees = -180.0D; degrees <= 180.0D; degrees += 7.5D) {
            Matrix3d tilted = yawDegrees(degrees);
            Matrix3d snapped = PoseSnap.nearestSquare(tilted);
            assertTrue(PoseSnap.angleDegrees(tilted, snapped) <= 45.0D + 1.0E-6D,
                    "a turn of " + degrees + " degrees snapped too far");
            assertEquals(1.0D, Math.abs(snapped.determinant()), 1.0E-6D);
        }
    }

    @Test
    void aHullOnItsSideSnapsBackToAQuarterTurn() {
        Matrix3d upsideDown = yawDegrees(180.0D).mul(rollDegrees(180.0D));
        Matrix3d snapped = PoseSnap.nearestSquare(upsideDown);
        assertEquals(0.0D, PoseSnap.angleDegrees(upsideDown, snapped), 1.0E-6D);
    }

    @Test
    void everyBlockLandsInItsOwnCellAfterSnapping() {
        List<BlockPos> cells = List.of(new BlockPos(0, 0, 0), new BlockPos(1, 0, 0),
                new BlockPos(2, 0, 0), new BlockPos(2, 0, 1), new BlockPos(2, 1, 1));
        // The centre of mass of the cells' centres - what ShipStructure reports.
        Vector3d com = new Vector3d();
        for (BlockPos cell : cells) {
            com.add(cell.getX() + 0.5D, cell.getY() + 0.5D, cell.getZ() + 0.5D);
        }
        com.div(cells.size());

        for (double degrees : new double[]{17.0D, 45.0D, 63.0D, 133.0D, -28.0D}) {
            Matrix3d tilted = yawDegrees(degrees);
            Matrix3d snapped = PoseSnap.nearestSquare(tilted);
            Vector3d position = PoseSnap.snapPosition(snapped, com,
                    new Vector3d(100.3D, 70.8D, -12.2D));

            Set<BlockPos> placed = new HashSet<>();
            for (BlockPos cell : cells) {
                Vector3d local = new Vector3d(cell.getX() + 0.5D - com.x,
                        cell.getY() + 0.5D - com.y, cell.getZ() + 0.5D - com.z);
                Vector3d world = snapped.transform(local).add(position);
                placed.add(BlockPos.containing(world.x, world.y, world.z));
            }
            assertEquals(cells.size(), placed.size(),
                    "two blocks shared a cell at " + degrees + " degrees");
        }
    }

    @Test
    void theHullStaysWhereItWas() {
        Vector3d com = new Vector3d(3.5D, 1.5D, 0.5D);
        Vector3d position = new Vector3d(100.6D, 70.4D, -12.8D);
        Matrix3d snapped = PoseSnap.nearestSquare(yawDegrees(30.0D));
        Vector3d moved = PoseSnap.snapPosition(snapped, com, position);
        assertTrue(Math.abs(moved.x - position.x) <= 0.5D + 1.0E-9D);
        assertTrue(Math.abs(moved.y - position.y) <= 0.5D + 1.0E-9D);
        assertTrue(Math.abs(moved.z - position.z) <= 0.5D + 1.0E-9D);
    }
}
