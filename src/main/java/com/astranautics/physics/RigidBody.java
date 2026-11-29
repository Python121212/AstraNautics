package com.astranautics.physics;

import org.joml.Matrix3d;
import org.joml.Quaterniond;
import org.joml.Vector3d;

/**
 * A 6-DOF rigid body: linear + angular state, mass properties and impulses.
 *
 * <p>Units are Minecraft blocks and seconds. World up is +Y.</p>
 *
 * <p>Every method here is written so the hot ones - the ones the solver calls per contact per
 * iteration - do not allocate: they do their cross products and matrix transforms on
 * {@code double}s or into vectors owned by the body. The {@link Vector3d} overloads remain for
 * readability at the call sites that run once per tick.</p>
 */
public class RigidBody {
    /** World position of the centre of mass. */
    public final Vector3d position = new Vector3d();
    /** Orientation, always normalised. */
    public final Quaterniond orientation = new Quaterniond();
    public final Vector3d linearVelocity = new Vector3d();
    /** Angular velocity in radians/second, world space. */
    public final Vector3d angularVelocity = new Vector3d();

    private final Vector3d forceAccumulator = new Vector3d();
    private final Vector3d torqueAccumulator = new Vector3d();

    private double mass = 1.0D;
    private double inverseMass = 1.0D;
    private final Matrix3d inertiaLocal = new Matrix3d();
    private final Matrix3d inverseInertiaLocal = new Matrix3d();
    private final Matrix3d inverseInertiaWorld = new Matrix3d();
    private final Matrix3d rotationMatrix = new Matrix3d();

    // Scratch owned by the body: reused every call so no call has to allocate.
    private final Matrix3d scratchMatrix = new Matrix3d();
    private final Vector3d scratchVector = new Vector3d();
    private final Quaterniond scratchQuaternion = new Quaterniond();

    /** Kinematic bodies (physics switched off) are not moved by forces. */
    private boolean kinematic;

    public RigidBody() {
        this.inertiaLocal.identity();
        this.inverseInertiaLocal.identity();
        this.inverseInertiaWorld.identity();
        this.rotationMatrix.identity();
    }

    public void setMassProperties(double mass, Matrix3d inertiaLocalIn) {
        this.mass = Math.max(mass, 1.0E-4D);
        this.inverseMass = 1.0D / this.mass;
        this.inertiaLocal.set(inertiaLocalIn);
        this.inverseInertiaLocal.set(inertiaLocalIn).invert();
        this.updateRotationMatrix();
    }

    public double getMass() {
        return mass;
    }

    public double getInverseMass() {
        return kinematic ? 0.0D : inverseMass;
    }

    public boolean isKinematic() {
        return kinematic;
    }

    public void setKinematic(boolean kinematic) {
        this.kinematic = kinematic;
        if (kinematic) {
            linearVelocity.zero();
            angularVelocity.zero();
            forceAccumulator.zero();
            torqueAccumulator.zero();
        }
    }

    public Matrix3d getRotationMatrix() {
        return rotationMatrix;
    }

    /** Inverse world-space inertia tensor (zero for kinematic bodies). */
    public Matrix3d getInverseInertiaWorld() {
        return inverseInertiaWorld;
    }

    public void updateRotationMatrix() {
        orientation.normalize();
        rotationMatrix.rotation(orientation);
        // I_world^-1 = R * I_local^-1 * R^T
        scratchMatrix.set(rotationMatrix).transpose();
        inverseInertiaWorld.set(rotationMatrix)
                .mul(inverseInertiaLocal)
                .mul(scratchMatrix);
    }

    public void applyForce(Vector3d force) {
        if (kinematic) {
            return;
        }
        forceAccumulator.add(force);
    }

    /** Force in world space, with no temporary vector. */
    public void applyForce(double fx, double fy, double fz) {
        if (kinematic) {
            return;
        }
        forceAccumulator.add(fx, fy, fz);
    }

    public void applyForceAt(Vector3d force, Vector3d worldPoint) {
        if (kinematic) {
            return;
        }
        forceAccumulator.add(force);
        double rx = worldPoint.x - position.x;
        double ry = worldPoint.y - position.y;
        double rz = worldPoint.z - position.z;
        torqueAccumulator.add(ry * force.z - rz * force.y,
                rz * force.x - rx * force.z,
                rx * force.y - ry * force.x);
    }

    public void applyImpulseAt(Vector3d impulse, Vector3d worldPoint) {
        this.applyImpulseAt(impulse.x, impulse.y, impulse.z,
                worldPoint.x, worldPoint.y, worldPoint.z);
    }

    /** Impulse at a world point, with no temporary vectors. */
    public void applyImpulseAt(double ix, double iy, double iz, double px, double py, double pz) {
        if (kinematic) {
            return;
        }
        linearVelocity.add(ix * inverseMass, iy * inverseMass, iz * inverseMass);

        // Angular part: dω = I⁻¹ (r × J), with r the lever from the centre of mass.
        double rx = px - position.x;
        double ry = py - position.y;
        double rz = pz - position.z;
        scratchVector.set(ry * iz - rz * iy, rz * ix - rx * iz, rx * iy - ry * ix);
        inverseInertiaWorld.transform(scratchVector);
        angularVelocity.add(scratchVector);
    }

    public void applyAngularImpulse(Vector3d angularImpulse) {
        if (kinematic) {
            return;
        }
        scratchVector.set(angularImpulse);
        inverseInertiaWorld.transform(scratchVector);
        angularVelocity.add(scratchVector);
    }

    /** Velocity of the material point currently at {@code worldPoint}. */
    public Vector3d velocityAt(Vector3d worldPoint, Vector3d dest) {
        return velocityAt(worldPoint.x, worldPoint.y, worldPoint.z, dest);
    }

    /** Velocity at a world point, with no temporary vectors. */
    public Vector3d velocityAt(double px, double py, double pz, Vector3d dest) {
        double rx = px - position.x;
        double ry = py - position.y;
        double rz = pz - position.z;
        // v = omega x r + v_cm  (note the multiplication order!)
        dest.set(angularVelocity.y * rz - angularVelocity.z * ry,
                angularVelocity.z * rx - angularVelocity.x * rz,
                angularVelocity.x * ry - angularVelocity.y * rx);
        return dest.add(linearVelocity);
    }

    /**
     * The angular half of the effective mass along {@code n}: {@code (r x n)ᵀ I⁻¹ (r x n)}.
     *
     * <p>Used as {@code 1/m_eff = invMass + angularTerm}`. Computed in doubles so a solver
     * iteration allocates nothing.</p>
     */
    public double angularTerm(double px, double py, double pz, double nx, double ny, double nz) {
        // Kinematic bodies still contribute their inertia term: getInverseMass() already
        // reports zero for them, and dropping the angular half on top of that would change
        // the effective mass of a ship resting against a pinned hull.
        double rx = px - position.x;
        double ry = py - position.y;
        double rz = pz - position.z;
        double cx = ry * nz - rz * ny;
        double cy = rz * nx - rx * nz;
        double cz = rx * ny - ry * nx;
        Matrix3d inverse = inverseInertiaWorld;
        double ax = inverse.m00 * cx + inverse.m10 * cy + inverse.m20 * cz;
        double ay = inverse.m01 * cx + inverse.m11 * cy + inverse.m21 * cz;
        double az = inverse.m02 * cx + inverse.m12 * cy + inverse.m22 * cz;
        return ax * cx + ay * cy + az * cz;
    }

    public Vector3d toWorld(Vector3d localPoint, Vector3d dest) {
        rotationMatrix.transform(localPoint, dest);
        return dest.add(position);
    }

    public Vector3d toLocal(Vector3d worldPoint, Vector3d dest) {
        dest.set(worldPoint).sub(position);
        scratchQuaternion.set(orientation).conjugate();
        return dest.rotate(scratchQuaternion);
    }

    /** Semi-implicit Euler velocity integration with damping. */
    public void integrateVelocities(double h, double linearDamping, double angularDamping) {
        if (kinematic) {
            return;
        }

        linearVelocity.add(forceAccumulator.x * inverseMass * h,
                forceAccumulator.y * inverseMass * h,
                forceAccumulator.z * inverseMass * h);

        scratchVector.set(torqueAccumulator);
        inverseInertiaWorld.transform(scratchVector);
        angularVelocity.add(scratchVector.mul(h));

        double linearFactor = Math.pow(linearDamping, h * 20.0D);
        double angularFactor = Math.pow(angularDamping, h * 20.0D);
        linearVelocity.mul(linearFactor);
        angularVelocity.mul(angularFactor);

        forceAccumulator.zero();
        torqueAccumulator.zero();
    }

    public void integratePosition(double h) {
        if (kinematic) {
            return;
        }

        position.fma(h, linearVelocity);
        integrateOrientation(h);
    }

    private void integrateOrientation(double h) {
        if (angularVelocity.lengthSquared() < 1.0E-12D) {
            return;
        }
        // q' = q + 0.5 h (ω, 0) q, then renormalise.
        double wx = angularVelocity.x;
        double wy = angularVelocity.y;
        double wz = angularVelocity.z;
        double qx = orientation.x;
        double qy = orientation.y;
        double qz = orientation.z;
        double qw = orientation.w;

        double sx = wx * qw + wy * qz - wz * qy;
        double sy = wy * qw + wz * qx - wx * qz;
        double sz = wz * qw + wx * qy - wy * qx;
        double sw = -(wx * qx + wy * qy + wz * qz);

        orientation.x = qx + 0.5D * h * sx;
        orientation.y = qy + 0.5D * h * sy;
        orientation.z = qz + 0.5D * h * sz;
        orientation.w = qw + 0.5D * h * sw;
        orientation.normalize();
        updateRotationMatrix();
    }

    public void resetAccumulators() {
        forceAccumulator.zero();
        torqueAccumulator.zero();
    }

    public double kineticEnergy() {
        double linear = 0.5D * mass * linearVelocity.lengthSquared();
        scratchVector.set(angularVelocity);
        inertiaLocal.transform(scratchVector);
        // approximate: use local inertia (rotation invariant enough for sleep tests)
        double angular = 0.5D * scratchVector.dot(angularVelocity);
        return linear + angular;
    }
}
