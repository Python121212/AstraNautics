package com.astranautics.physics;

import com.astranautics.config.AstraConfig;
import org.joml.Matrix3d;
import org.joml.Vector3d;

import java.util.List;

/**
 * Rotator blocks as wings, modelled the way Create: Aeronautics models a symmetric sail.
 *
 * <p>The reference implementation's rule is that a symmetric sail produces <em>no lift at a
 * zero angle of attack</em>: it is a flat panel, and a flat panel in line with the airflow
 * only drags. Tilt it, and the air pushes on one face - that is the force, and it is listed as
 * "Drag" on their contraption diagram. This class is that rule, applied to every rotator on a
 * hull:</p>
 *
 * <ul>
 *     <li><b>The panel</b> is a one block square fixed to the hull and hinged by its dial: a
 *     {@code PITCH} rotator is the horizontal panel (it tilts fore and aft), a {@code YAW}
 *     rotator is the vertical fin (it swings left and right).</li>
 *     <li><b>The angle of attack</b> is the angle between the panel and the air flowing over
 *     it - the hull's own attitude plus the dial. Nothing is assumed: a hull flying level with
 *     its dials at zero gets exactly nothing from its wings, because a flat plate in line with
 *     the flow is a flat plate.</li>
 *     <li><b>The force</b> is {@code q * A * sin(2 * alpha)} across the flow, plus a little
 *     drag along it, with {@code q = pressure * speed^2}. It is applied at the block, so a fin
 *     behind the centre of mass weathervanes the hull and a panel above it rolls it.</li>
 *     <li><b>No mass anywhere.</b> Forces are forces; weight is weight. That is what makes a
 *     heavy hull behave like a heavy hull - the same wings lift less of it, and it needs more
 *     wing, more speed, or a steeper attitude. Aeronautics gets the same behaviour from the
 *     same place: their formulas have no mass term either.</li>
 * </ul>
 */
public final class Wings {
    /** Largest hinge angle the dial is read as, degrees. */
    public static final double MAX_DEFLECTION = 60.0D;
    /** Surfaces past this are ignored; a hull is not meant to be a wall of hinges. */
    public static final int MAX_SURFACES = 64;
    /** Below this speed (blocks/second) there is no airflow to speak of. */
    public static final double MIN_SPEED = 1.0D;
    /** Drag of a panel edge-on to the flow, as a coefficient at zero angle of attack. */
    public static final double PARASITE_DRAG = 0.08D;
    /** One tick, in seconds, matching the solver. */
    public static final double TICK_SECONDS = 0.05D;

    /** Control input bits, shared by the rider's client and the server. */
    public static final int UP = 1;
    public static final int DOWN = 2;
    public static final int LEFT = 4;
    public static final int RIGHT = 8;
    public static final int ALL_BITS = UP | DOWN | LEFT | RIGHT;

    /** One rotator block, as far as the air is concerned. */
    public record Surface(Rotators.Mode mode, double dialDegrees, Vector3d localCenter) {
    }

    private Wings() {
    }

    /**
     * How far the panel is hinged off the hull, in degrees.
     *
     * <p>The dial is a ring of 24 clicks, so it is read as an angle off neutral: 15 degrees is
     * a click of up elevator, 345 is a click of down.</p>
     */
    public static double deflection(double dialDegrees) {
        double delta = Rotators.shortestDelta(0.0D, dialDegrees);
        return Math.max(-MAX_DEFLECTION, Math.min(MAX_DEFLECTION, delta));
    }

    /**
     * Lift coefficient of a flat panel: {@code sin(2a)} where {@code a} is the angle of attack.
     * Zero when the panel is in line with the flow, {@code +-1} at 45 degrees, and past that
     * the panel is stalled and pushing less and less.
     */
    public static double liftCoefficient(double sinAlpha) {
        double clamped = Math.max(-1.0D, Math.min(1.0D, sinAlpha));
        return 2.0D * clamped * Math.sqrt(Math.max(0.0D, 1.0D - clamped * clamped));
    }

    /** Drag coefficient of the same panel: a little edge-on, a lot once it is broadside. */
    public static double dragCoefficient(double sinAlpha) {
        double clamped = Math.max(-1.0D, Math.min(1.0D, sinAlpha));
        return PARASITE_DRAG + clamped * clamped;
    }

    /** A horizontal panel lifts; a vertical one pushes sideways. */
    public static boolean lifts(Rotators.Mode mode) {
        return mode == Rotators.Mode.PITCH;
    }

    /** Rotates {@code v} about a unit {@code axis} by {@code radians}, in place. */
    public static void rotateAbout(Vector3d v, Vector3d axis, double radians) {
        double cos = Math.cos(radians);
        double sin = Math.sin(radians);
        double dot = axis.dot(v);
        double cx = axis.y * v.z - axis.z * v.y;
        double cy = axis.z * v.x - axis.x * v.z;
        double cz = axis.x * v.y - axis.y * v.x;
        v.set(v.x * cos + cx * sin + axis.x * dot * (1.0D - cos),
                v.y * cos + cy * sin + axis.y * dot * (1.0D - cos),
                v.z * cos + cz * sin + axis.z * dot * (1.0D - cos));
    }

    /**
     * The panel's normal in world space.
     *
     * @param dest up for a horizontal panel, right for a vertical one, hinged by the dial
     */
    public static void panelNormal(Rotators.Mode mode, double dialDegrees, Vector3d hullUp,
                                   Vector3d hullRight, Vector3d dest) {
        boolean fin = mode == Rotators.Mode.YAW;
        Vector3d axis = fin ? hullUp : hullRight;
        dest.set(fin ? hullRight : hullUp);
        rotateAbout(dest, axis, Math.toRadians(deflection(dialDegrees)));
    }

    /** Applies one tick of wing forces using the live config. */
    public static void apply(RigidBody body, List<Surface> surfaces, double pressure) {
        if (!AstraConfig.ENABLE_WINGS.get()) {
            return;
        }
        apply(body, surfaces, pressure, AstraConfig.WING_LIFT.get(), AstraConfig.WING_DRAG.get());
    }

    /**
     * Applies one tick of wing forces.
     *
     * @param body      hull to push
     * @param surfaces  every rotator on the hull, in local coordinates
     * @param pressure  air pressure at the hull (see {@link Aerodynamics#airPressure(double)})
     * @param liftGain  force per block per unit of dynamic pressure, across the flow
     * @param dragGain  force per block per unit of dynamic pressure, along the flow
     */
    public static void apply(RigidBody body, List<Surface> surfaces, double pressure,
                             double liftGain, double dragGain) {
        if (surfaces.isEmpty() || body.isKinematic()) {
            return;
        }
        double speed = body.linearVelocity.length();
        if (speed < MIN_SPEED) {
            return;
        }
        double q = pressure * speed * speed;
        if (q <= 0.0D) {
            return;
        }

        Matrix3d rotation = body.getRotationMatrix();
        Vector3d flow = new Vector3d(body.linearVelocity).div(speed);
        Vector3d up = rotation.transform(new Vector3d(0.0D, 1.0D, 0.0D));
        Vector3d right = rotation.transform(new Vector3d(1.0D, 0.0D, 0.0D));

        Vector3d normal = new Vector3d();
        Vector3d perp = new Vector3d();
        Vector3d arm = new Vector3d();
        Vector3d point = new Vector3d();
        Vector3d impulse = new Vector3d();

        int used = 0;
        for (Surface surface : surfaces) {
            if (used >= MAX_SURFACES) {
                break;
            }
            used++;
            panelNormal(surface.mode(), surface.dialDegrees(), up, right, normal);
            double along = normal.dot(flow);
            // Nose up means the flow meets the underside: the angle of attack is the angle
            // between the panel's normal and the oncoming air, hence the sign flip.
            double sinAlpha = Math.max(-1.0D, Math.min(1.0D, -along));
            perp.set(normal).fma(-along, flow);
            double length = perp.length();
            if (length > 1.0E-4D) {
                perp.div(length);
            } else {
                perp.zero();
            }

            double lift = q * liftGain * liftCoefficient(sinAlpha);
            double drag = q * dragGain * dragCoefficient(sinAlpha);
            impulse.set(perp).mul(lift).fma(-drag, flow).mul(TICK_SECONDS);
            if (impulse.lengthSquared() <= 0.0D) {
                continue;
            }
            rotation.transform(arm.set(surface.localCenter()));
            body.applyImpulseAt(impulse, point.set(arm).add(body.position));
        }
    }

    /**
     * The most mass the wings could hold up at this speed, best angle of attack, in the same
     * units as the hull's mass. Shown to the player so "it will not fly" becomes a number.
     */
    public static double liftMass(List<Surface> surfaces, double pressure, double speed,
                                  double liftGain, double gravity) {
        if (surfaces.isEmpty() || gravity <= 1.0E-6D || speed < MIN_SPEED) {
            return 0.0D;
        }
        int count = Math.min(surfaces.size(), MAX_SURFACES);
        // sin(2a) peaks at 1 at 45 degrees of attack, so that is the ceiling.
        return count * liftGain * pressure * speed * speed / gravity;
    }
}
