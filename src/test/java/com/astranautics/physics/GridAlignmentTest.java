package com.astranautics.physics;

import org.joml.Matrix3d;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Disassembly only works when the blocks can go back on the grid - that is the failure case the
 * original has ("the assembler tries to align and leaves the contraption physical otherwise").
 */
class GridAlignmentTest {
    private static Matrix3d rotY(double degrees) {
        return new Matrix3d().rotationY(Math.toRadians(degrees));
    }

    @Test
    void aQuarterTurnIsSquareToTheGrid() {
        assertTrue(GridAlignment.rotationIsSquare(new Matrix3d()));
        assertTrue(GridAlignment.rotationIsSquare(rotY(90)));
        assertTrue(GridAlignment.rotationIsSquare(rotY(180)));
        assertTrue(GridAlignment.rotationIsSquare(rotY(270)));
        // A composite of quarter turns is still axis aligned.
        assertTrue(GridAlignment.rotationIsSquare(
                new Matrix3d().rotationY(Math.toRadians(90)).rotateX(Math.toRadians(90))));
    }

    @Test
    void aTiltedHullIsNotSquareToTheGrid() {
        assertFalse(GridAlignment.rotationIsSquare(rotY(45)));
        assertFalse(GridAlignment.rotationIsSquare(rotY(10)));
        assertFalse(GridAlignment.rotationIsSquare(
                new Matrix3d().rotationY(Math.toRadians(90)).rotateZ(Math.toRadians(30))));
    }

    @Test
    void aSmallTiltWithinToleranceStillCounts() {
        // Half of the tolerance (0.01 of a unit, about 0.6 degrees) is allowed, so a hull that
        // settled almost flat can still be disassembled.
        Matrix3d rotation = rotY(0.5);
        assertTrue(GridAlignment.rotationIsSquare(rotation));
    }

    @Test
    void blockCentresSnapOnlyNearTheMiddleOfACell() {
        assertTrue(GridAlignment.onGridCentre(0.5D));
        assertTrue(GridAlignment.onGridCentre(12.5D));
        assertTrue(GridAlignment.onGridCentre(-3.5D));
        assertTrue(GridAlignment.onGridCentre(12.5D + GridAlignment.CELL_TOLERANCE * 0.5D));

        assertFalse(GridAlignment.onGridCentre(0.0D));
        assertFalse(GridAlignment.onGridCentre(0.9D));
        assertFalse(GridAlignment.onGridCentre(12.5D + GridAlignment.CELL_TOLERANCE * 1.5D));
    }

    @Test
    void tolerancesAreSane() {
        assertTrue(GridAlignment.ROTATION_TOLERANCE > 0.0D && GridAlignment.ROTATION_TOLERANCE < 0.1D);
        assertTrue(GridAlignment.CELL_TOLERANCE > 0.0D && GridAlignment.CELL_TOLERANCE < 0.5D);
    }
}
