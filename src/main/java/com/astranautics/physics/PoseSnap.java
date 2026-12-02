package com.astranautics.physics;

import org.joml.Matrix3d;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.List;

/**
 * Puts a hull that is not square to the block grid back onto it - without losing a single block.
 *
 * <p>Create: Aeronautics refuses to disassemble a contraption whose blocks will not line up with
 * the grid, and leaves it physical. That is a dead end: a ship that comes to rest on its side or
 * upside down can never be turned back into blocks. So instead of refusing, the hull is
 * <b>turned to the nearest quarter turn</b> before it is put back.</p>
 *
 * <p>A quarter turn is what keeps the shape: a rotation whose entries are all 0 or ±1 maps one
 * grid cell onto exactly one grid cell, so every block still lands in its own cell, in the same
 * arrangement (a tilted wall becomes an upright wall, not a staircase). Rounding each block on its
 * own would instead push neighbouring blocks into the same cell. The turn is at most 45 degrees,
 * and the hull is moved by less than one block to line its cell centres up, so it comes back where
 * it was standing.</p>
 *
 * <p>Pure maths, no entity and no world, so both the turn and the placement are unit tested.</p>
 */
public final class PoseSnap {
    /** Every proper (determinant +1) rotation of the cube: the 24 quarter turns. */
    private static final Matrix3d[] QUARTER_TURNS = quarterTurns();

    private PoseSnap() {
    }

    private static Matrix3d[] quarterTurns() {
        int[][] permutations = {{0, 1, 2}, {0, 2, 1}, {1, 0, 2}, {1, 2, 0}, {2, 0, 1}, {2, 1, 0}};
        List<Matrix3d> turns = new ArrayList<>(24);
        for (int[] axes : permutations) {
            for (int signs = 0; signs < 8; signs++) {
                double sx = (signs & 1) == 0 ? 1.0D : -1.0D;
                double sy = (signs & 2) == 0 ? 1.0D : -1.0D;
                double sz = (signs & 4) == 0 ? 1.0D : -1.0D;
                double[] sign = {sx, sy, sz};
                Matrix3d turn = new Matrix3d();
                for (int column = 0; column < 3; column++) {
                    Vector3d axis = new Vector3d();
                    axis.setComponent(axes[column], sign[column]);
                    turn.setColumn(column, axis);
                }
                if (turn.determinant() > 0.5D) {
                    turns.add(turn);
                }
            }
        }
        return turns.toArray(new Matrix3d[0]);
    }

    /** The quarter turn closest to {@code rotation}. */
    public static Matrix3d nearestSquare(Matrix3d rotation) {
        Matrix3d best = null;
        double bestScore = -Double.MAX_VALUE;
        for (Matrix3d candidate : QUARTER_TURNS) {
            // trace(R * C^T): largest when the two rotations point the same way.
            double score = 0.0D;
            for (int row = 0; row < 3; row++) {
                for (int column = 0; column < 3; column++) {
                    score += rotation.get(column, row) * candidate.get(column, row);
                }
            }
            if (score > bestScore) {
                bestScore = score;
                best = candidate;
            }
        }
        return new Matrix3d(best);
    }

    /** How far apart two rotations are, in degrees (0..180). */
    public static double angleDegrees(Matrix3d first, Matrix3d second) {
        double trace = 0.0D;
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 3; column++) {
                double sum = 0.0D;
                for (int k = 0; k < 3; k++) {
                    sum += first.get(k, row) * second.get(k, column);
                }
                if (row == column) {
                    trace += sum;
                }
            }
        }
        double cosine = Math.max(-1.0D, Math.min(1.0D, (trace - 1.0D) * 0.5D));
        return Math.toDegrees(Math.acos(cosine));
    }

    /**
     * Slides a hull by less than one block so every block centre lands on the centre of a cell.
     *
     * <p>With a quarter turn, a block centre {@code local} lands at
     * {@code position + turn * local}, and {@code turn * local} has a fractional part of 0.5 in
     * every axis (the blocks sit on half-integer centres). The position only has to agree with
     * the turned centre of mass modulo one block.</p>
     */
    public static Vector3d snapPosition(Matrix3d turn, Vector3d centerOfMass, Vector3d position) {
        Vector3d turned = turn.transform(new Vector3d(centerOfMass));
        return new Vector3d(
                position.x + wrap(turned.x - position.x),
                position.y + wrap(turned.y - position.y),
                position.z + wrap(turned.z - position.z));
    }

    /** The same value shifted by whole blocks into -0.5 .. 0.5. */
    private static double wrap(double value) {
        return value - Math.rint(value);
    }
}
