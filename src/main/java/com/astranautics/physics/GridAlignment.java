package com.astranautics.physics;

import org.joml.Matrix3d;

/**
 * Can this hull be put back on the block grid?
 *
 * <p>Create: Aeronautics does not always let you disassemble: it tries to align the contraption's
 * blocks to the grid and, when it cannot, <b>fails and leaves the contraption physical</b>. The
 * same two questions decide it here:</p>
 * <ol>
 *   <li>is the orientation a quarter turn - a rotation matrix whose entries are all 0 or ±1?</li>
 *   <li>does every block centre land on the centre of a grid cell, so no two blocks fight over
 *       one cell and none lands half inside a wall?</li>
 * </ol>
 *
 * <p>Pure maths, no entity and no world, so both tolerances can be unit tested.</p>
 */
public final class GridAlignment {
    /** Rotation tolerance, in rotation-matrix units. 0.02 is about 1.1 degrees. */
    public static final double ROTATION_TOLERANCE = 0.02D;

    /** How far a block centre may sit from the centre of a grid cell, in blocks. */
    public static final double CELL_TOLERANCE = 0.25D;

    private GridAlignment() {
    }

    /** True when the rotation is (numerically) a multiple of 90 degrees about the axes. */
    public static boolean rotationIsSquare(Matrix3d rotation) {
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 3; column++) {
                double value = rotation.get(column, row);
                if (Math.abs(value - Math.rint(value)) > ROTATION_TOLERANCE) {
                    return false;
                }
            }
        }
        return true;
    }

    /** True when this world coordinate is (close to) the centre of a grid cell. */
    public static boolean onGridCentre(double coordinate) {
        double fraction = coordinate - Math.floor(coordinate);
        return Math.abs(fraction - 0.5D) <= CELL_TOLERANCE;
    }
}
