package com.astranautics.physics;

import com.astranautics.config.AstraConfig;
import org.joml.Matrix3d;
import org.joml.Quaterniond;
import org.joml.Vector3d;

import java.util.List;

/**
 * Rotator blocks as wings.
 *
 * <p>A hull does not need a separate aerofoil block: a rotator is already an angle, a hinge
 * and a place on the deck. Once air flows over it, every rotator on the hull is treated as a
 * control surface:</p>
 *
 * <ul>
 *     <li><b>The dial is the attitude to fly at.</b> The surface's deflection is the shortest
 *     difference between where the hull is pointing and where the dial asks it to point,
 *     clamped to {@link #MAX_DEFLECTION}. That makes the rotator fly the hull to its angle
 *     instead of teleporting the hull there.</li>
 *     <li><b>A vertical panel ({@code PITCH}) lifts.</b> Its coefficient is
 *     {@code sin(2 * incidence)}, with a small incidence built in so a level wing still
 *     carries the hull along instead of dropping like a stone.</li>
 *     <li><b>A horizontal panel ({@code YAW}) is a fin.</b> It pushes the hull sideways and
 *     yaws it, and it lifts nothing.</li>
 *     <li><b>Authority grows with airspeed and with the lever arm.</b> A control force is put
 *     on the panel itself, perpendicular to the arm from the centre of mass, so a rudder at
 *     the stern turns the hull and the same block on the axis of rotation does nothing. It is
 *     also why a long hull answers the stick more sharply than a cube.</li>
 * </ul>
 *
 * <p>Everything is speed squared: below {@link #MIN_SPEED} no air flows over anything, so a
 * parked hull behaves exactly as it did before wings existed.</p>
 */
public final class Wings {
    /** Largest deflection a surface is asked for, degrees. */
    public static final double MAX_DEFLECTION = 30.0D;
    /** Surfaces past this are ignored; a hull is not meant to be a wall of hinges. */
    public static final int MAX_SURFACES = 64;
    /** Below this speed (blocks/second) a surface stands in dead air. */
    public static final double MIN_SPEED = 1.0D;
    /** Incidence a level panel keeps, degrees: that is what makes a hull glide. */
    public static final double BASE_INCIDENCE = 6.0D;
    /** A panel this close to the axis of rotation cannot turn the hull. */
    public static final double MIN_LEVER = 0.5D;
    /** Fastest one tick of wing lift may add to the hull's speed, blocks/second. */
    public static final double MAX_LIFT_DELTA_V = 1.5D;
    /** One tick, in seconds, matching the solver. */
    private static final double TICK_SECONDS = 0.05D;

    /** Control input bits, shared by the rider's client and the server. */
    public static final int UP = 1;
    public static final int DOWN = 2;
    public static final int LEFT = 4;
    public static final int RIGHT = 8;
    public static final int ALL_BITS = UP | DOWN | LEFT | RIGHT;

    /** One rotator block, as far as the air is concerned. */
    public record Surface(Rotators.Mode mode, double commandDegrees, Vector3d localCenter) {
    }

    private Wings() {
    }

    /** Signed deflection towards {@code commandDegrees}, clamped to {@link #MAX_DEFLECTION}. */
    public static double deflection(Rotators.Mode mode, Quaterniond orientation, double commandDegrees) {
        double current = Rotators.angleDegrees(mode, orientation);
        double delta = Rotators.shortestDelta(current, commandDegrees);
        return Math.max(-MAX_DEFLECTION, Math.min(MAX_DEFLECTION, delta));
    }

    /** Lift coefficient of a flat panel: zero at no incidence, stall past 45 degrees. */
    public static double liftCoefficient(double incidenceDegrees) {
        return Math.sin(2.0D * Math.toRadians(incidenceDegrees));
    }

    /** A horizontal panel lifts; a vertical one only pushes sideways. */
    public static boolean lifts(Rotators.Mode mode) {
        return mode == Rotators.Mode.PITCH;
    }

    /** The world axis the mode's angle is measured about. */
    public static void controlAxis(Rotators.Mode mode, Vector3d dest) {
        if (mode == Rotators.Mode.YAW) {
            dest.set(0.0D, 1.0D, 0.0D);
        } else {
            dest.set(1.0D, 0.0D, 0.0D);
        }
    }

    /** Applies one tick of wing forces using the live config. */
    public static void apply(RigidBody body, List<Surface> surfaces, double pressure) {
        if (!AstraConfig.ENABLE_WINGS.get()) {
            return;
        }
        apply(body, surfaces, pressure, AstraConfig.WING_LIFT.get(), AstraConfig.WING_CONTROL.get());
    }

    /**
     * Applies one tick of wing forces.
     *
     * @param body         hull to push
     * @param surfaces     every rotator on the hull, in local coordinates
     * @param pressure     air pressure at the hull (see {@link Aerodynamics#airPressure(double)})
     * @param liftGain     lift per surface per unit of dynamic pressure
     * @param controlGain  control force per surface per unit of dynamic pressure
     */
    public static void apply(RigidBody body, List<Surface> surfaces, double pressure,
                             double liftGain, double controlGain) {
        if (surfaces.isEmpty() || body.isKinematic()) {
            return;
        }
        double speed = body.linearVelocity.length();
        if (speed < MIN_SPEED) {
            return;
        }
        double mass = body.getMass();
        if (mass <= 1.0E-4D) {
            return;
        }
        double dynamic = pressure * speed * speed;
        if (dynamic <= 0.0D) {
            return;
        }

        Matrix3d rotation = body.getRotationMatrix();
        Vector3d flow = new Vector3d(body.linearVelocity).div(speed);
        Vector3d up = rotation.transform(new Vector3d(0.0D, 1.0D, 0.0D));
        // Lift acts across the flow, not along it: flatten the hull's up into that plane.
        Vector3d liftDir = new Vector3d(up).sub(new Vector3d(flow).mul(up.dot(flow)));
        double liftLength = liftDir.length();
        if (liftLength > 1.0E-4D) {
            liftDir.div(liftLength);
        } else {
            liftDir.zero();
        }

        Vector3d lift = new Vector3d();
        Vector3d arm = new Vector3d();
        Vector3d lever = new Vector3d();
        Vector3d axis = new Vector3d();
        Vector3d force = new Vector3d();
        Vector3d point = new Vector3d();

        int used = 0;
        for (Surface surface : surfaces) {
            if (used >= MAX_SURFACES) {
                break;
            }
            used++;
            double deflection = deflection(surface.mode(), body.orientation, surface.commandDegrees());

            if (Math.abs(deflection) >= 0.25D) {
                controlAxis(surface.mode(), axis);
                rotation.transform(arm.set(surface.localCenter()));
                double along = arm.dot(axis);
                lever.set(arm.x - axis.x * along, arm.y - axis.y * along, arm.z - axis.z * along);
                double length = lever.length();
                if (length > MIN_LEVER) {
                    // A force perpendicular to the arm makes exactly the torque that turns the
                    // hull towards the dial: r x (axis x r) = axis * |r|^2.
                    force.set(axis).cross(lever).div(length);
                    double magnitude = controlGain * dynamic
                            * Math.sin(Math.toRadians(Math.abs(deflection)))
                            * TICK_SECONDS * Math.signum(deflection);
                    magnitude = Math.min(magnitude, mass * 0.25D);
                    force.mul(magnitude);
                    body.applyImpulseAt(force, point.set(arm).add(body.position));
                }
            }

            if (lifts(surface.mode()) && liftLength > 0.5D) {
                double incidence = deflection + BASE_INCIDENCE;
                lift.fma(liftGain * dynamic * liftCoefficient(incidence) * TICK_SECONDS, liftDir);
            }
        }

        if (lift.lengthSquared() > 0.0D) {
            double limit = mass * MAX_LIFT_DELTA_V;
            double length = lift.length();
            if (length > limit) {
                lift.mul(limit / length);
            }
            // At the centre of mass, so a wing carries the hull without spinning it: the
            // steering is the control force's job.
            body.applyImpulseAt(lift, body.position);
        }
    }
}
