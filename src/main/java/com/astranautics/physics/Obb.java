package com.astranautics.physics;

import net.minecraft.world.phys.AABB;
import org.joml.Matrix3d;
import org.joml.Vector3d;

/**
 * Oriented bounding box plus a small separating-axis test used by the
 * block-vs-world collision resolver.
 *
 * <p>The test is the hottest code in the mod - a hull with 200 surface voxels can run it a few
 * thousand times per physics substep - so it is written in plain {@code double}s: no vector
 * objects, no temporary allocations, and the axis data is kept alongside the {@link Vector3d}
 * fields so callers that prefer vectors still work.</p>
 */
public final class Obb {
    public final Vector3d center = new Vector3d();
    public final Vector3d[] axes = {new Vector3d(1, 0, 0), new Vector3d(0, 1, 0), new Vector3d(0, 0, 1)};
    public final double[] halfExtents = {0.5D, 0.5D, 0.5D};

    /** The same three axes as {@link #axes}, flattened: x0 y0 z0 x1 y1 z1 x2 y2 z2. */
    private final double[] axisData = new double[9];

    public Obb set(Vector3d centerIn, Matrix3d rotation, double hx, double hy, double hz) {
        center.set(centerIn);
        rotation.getColumn(0, axes[0]);
        rotation.getColumn(1, axes[1]);
        rotation.getColumn(2, axes[2]);
        halfExtents[0] = hx;
        halfExtents[1] = hy;
        halfExtents[2] = hz;
        this.syncAxisData();
        return this;
    }

    public Obb setAabb(AABB box) {
        center.set((box.minX + box.maxX) * 0.5D, (box.minY + box.maxY) * 0.5D, (box.minZ + box.maxZ) * 0.5D);
        axes[0].set(1, 0, 0);
        axes[1].set(0, 1, 0);
        axes[2].set(0, 0, 1);
        halfExtents[0] = (box.maxX - box.minX) * 0.5D;
        halfExtents[1] = (box.maxY - box.minY) * 0.5D;
        halfExtents[2] = (box.maxZ - box.minZ) * 0.5D;
        this.syncAxisData();
        return this;
    }

    /** Copies the vector axes into the flat array the fast path reads. */
    private void syncAxisData() {
        for (int i = 0; i < 3; i++) {
            this.axisData[i * 3] = this.axes[i].x;
            this.axisData[i * 3 + 1] = this.axes[i].y;
            this.axisData[i * 3 + 2] = this.axes[i].z;
        }
    }

    public double radiusOn(Vector3d axis) {
        return Math.abs(axes[0].dot(axis)) * halfExtents[0]
                + Math.abs(axes[1].dot(axis)) * halfExtents[1]
                + Math.abs(axes[2].dot(axis)) * halfExtents[2];
    }

    /** Projected radius of the box on a world axis unit vector, without allocating. */
    public double radiusOn(double ax, double ay, double az) {
        double[] data = this.axisData;
        return Math.abs(data[0] * ax + data[1] * ay + data[2] * az) * halfExtents[0]
                + Math.abs(data[3] * ax + data[4] * ay + data[5] * az) * halfExtents[1]
                + Math.abs(data[6] * ax + data[7] * ay + data[8] * az) * halfExtents[2];
    }

    /**
     * Separating axis test between two OBBs.
     *
     * @param normalOut      receives the (unit) minimum translation direction, pointing from {@code b} to {@code a}
     * @param penetrationOut receives the overlap depth along that direction
     * @return true when the boxes overlap
     */
    public static boolean intersect(Obb a, Obb b, Vector3d normalOut, double[] penetrationOut) {
        final double dx = a.center.x - b.center.x;
        final double dy = a.center.y - b.center.y;
        final double dz = a.center.z - b.center.z;

        final double[] aAxes = a.axisData;
        final double[] bAxes = b.axisData;

        double bestOverlap = Double.MAX_VALUE;
        double bestX = 0.0D;
        double bestY = 0.0D;
        double bestZ = 0.0D;

        // --- the six face normals ------------------------------------------------------
        for (int i = 0; i < 3; i++) {
            double ax = aAxes[i * 3];
            double ay = aAxes[i * 3 + 1];
            double az = aAxes[i * 3 + 2];
            double length = Math.sqrt(ax * ax + ay * ay + az * az);
            if (length >= 1.0E-9D) {
                ax /= length;
                ay /= length;
                az /= length;
            }
            double overlap = overlap(a, b, dx, dy, dz, ax, ay, az);
            if (overlap <= 0.0D) {
                return false;
            }
            if (overlap < bestOverlap) {
                bestOverlap = overlap;
                bestX = ax;
                bestY = ay;
                bestZ = az;
            }
        }

        for (int j = 0; j < 3; j++) {
            double ax = bAxes[j * 3];
            double ay = bAxes[j * 3 + 1];
            double az = bAxes[j * 3 + 2];
            double length = Math.sqrt(ax * ax + ay * ay + az * az);
            if (length >= 1.0E-9D) {
                ax /= length;
                ay /= length;
                az /= length;
            }
            double overlap = overlap(a, b, dx, dy, dz, ax, ay, az);
            if (overlap <= 0.0D) {
                return false;
            }
            if (overlap < bestOverlap) {
                bestOverlap = overlap;
                bestX = ax;
                bestY = ay;
                bestZ = az;
            }
        }

        // --- the nine edge-edge axes ---------------------------------------------------
        for (int i = 0; i < 3; i++) {
            double ax = aAxes[i * 3];
            double ay = aAxes[i * 3 + 1];
            double az = aAxes[i * 3 + 2];
            for (int j = 0; j < 3; j++) {
                double bx = bAxes[j * 3];
                double by = bAxes[j * 3 + 1];
                double bz = bAxes[j * 3 + 2];
                // cross(a_i, b_j)
                double cx = ay * bz - az * by;
                double cy = az * bx - ax * bz;
                double cz = ax * by - ay * bx;
                double length = Math.sqrt(cx * cx + cy * cy + cz * cz);
                if (length < 1.0E-6D) {
                    continue; // parallel edges: the face axes already cover this one
                }
                cx /= length;
                cy /= length;
                cz /= length;
                double overlap = overlap(a, b, dx, dy, dz, cx, cy, cz);
                if (overlap <= 0.0D) {
                    return false;
                }
                if (overlap < bestOverlap) {
                    bestOverlap = overlap;
                    bestX = cx;
                    bestY = cy;
                    bestZ = cz;
                }
            }
        }

        if (bestOverlap == Double.MAX_VALUE || bestOverlap < 0.0D) {
            return false;
        }

        // Point the normal from b towards a.
        if (bestX * dx + bestY * dy + bestZ * dz < 0.0D) {
            bestX = -bestX;
            bestY = -bestY;
            bestZ = -bestZ;
        }
        normalOut.set(bestX, bestY, bestZ);
        penetrationOut[0] = bestOverlap;
        return true;
    }

    /** Overlap depth along a unit axis: radii minus centre distance. */
    private static double overlap(Obb a, Obb b, double dx, double dy, double dz,
                                  double ax, double ay, double az) {
        double distance = Math.abs(dx * ax + dy * ay + dz * az);
        return a.radiusOn(ax, ay, az) + b.radiusOn(ax, ay, az) - distance;
    }

    /**
     * World-space bounds written into {@code out} as {@code minX, minY, minZ, maxX, maxY,
     * maxZ}. Allocation-free, unlike {@link #toAabb()}.
     */
    public void boundsInto(double[] out) {
        double[] data = this.axisData;
        double rx = Math.abs(data[0]) * halfExtents[0]
                + Math.abs(data[3]) * halfExtents[1] + Math.abs(data[6]) * halfExtents[2];
        double ry = Math.abs(data[1]) * halfExtents[0]
                + Math.abs(data[4]) * halfExtents[1] + Math.abs(data[7]) * halfExtents[2];
        double rz = Math.abs(data[2]) * halfExtents[0]
                + Math.abs(data[5]) * halfExtents[1] + Math.abs(data[8]) * halfExtents[2];
        out[0] = center.x - rx;
        out[1] = center.y - ry;
        out[2] = center.z - rz;
        out[3] = center.x + rx;
        out[4] = center.y + ry;
        out[5] = center.z + rz;
    }

    public AABB toAabb() {
        double[] bounds = new double[6];
        this.boundsInto(bounds);
        return new AABB(bounds[0], bounds[1], bounds[2], bounds[3], bounds[4], bounds[5]);
    }
}
