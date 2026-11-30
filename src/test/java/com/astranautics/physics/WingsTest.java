package com.astranautics.physics;

import org.joml.Matrix3d;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Rotators as wings: the dial is the attitude to fly at, the panel is what gets the hull
 * there, and nothing happens in still air.
 */
class WingsTest {
    private static final double EPSILON = 1.0E-9D;
    private static final double LIFT = 0.55D;
    private static final double CONTROL = 0.9D;

    private static RigidBody hull() {
        RigidBody body = new RigidBody();
        body.setMassProperties(100.0D, new Matrix3d().identity().scale(200.0D));
        body.position.set(0.0D, 100.0D, 0.0D);
        return body;
    }

    private static Wings.Surface surface(Rotators.Mode mode, double command, double x, double y, double z) {
        return new Wings.Surface(mode, command, new Vector3d(x, y, z));
    }

    @Test
    void deflectionIsSignedTowardsTheDialAndClamped() {
        Quaterniond level = new Quaterniond();
        assertEquals(10.0D, Wings.deflection(Rotators.Mode.PITCH, level, 10.0D), EPSILON);
        assertEquals(-10.0D, Wings.deflection(Rotators.Mode.PITCH, level, 350.0D), EPSILON);
        assertEquals(Wings.MAX_DEFLECTION, Wings.deflection(Rotators.Mode.PITCH, level, 90.0D), EPSILON);
        assertEquals(-Wings.MAX_DEFLECTION, Wings.deflection(Rotators.Mode.YAW, level, 270.0D), EPSILON);
        assertEquals(-30.0D, Wings.deflection(Rotators.Mode.YAW, level, 330.0D), EPSILON);
    }

    @Test
    void deflectionFallsToZeroOnceTheHullArrives() {
        RigidBody body = hull();
        Rotators.rotateAboutWorldAxis(body.orientation, net.minecraft.core.Direction.Axis.X, 20.0D);
        body.updateRotationMatrix();
        assertEquals(0.0D, Wings.deflection(Rotators.Mode.PITCH, body.orientation, 20.0D), 1.0E-6D);
    }

    @Test
    void aLevelPanelMakesNoLiftButAThirteenDegreeOneDoes() {
        assertEquals(0.0D, Wings.liftCoefficient(0.0D), EPSILON);
        assertTrue(Wings.liftCoefficient(15.0D) > 0.4D);
        assertEquals(1.0D, Wings.liftCoefficient(45.0D), 1.0E-9D);
        assertEquals(0.0D, Wings.liftCoefficient(90.0D), 1.0E-9D);
        assertTrue(Wings.liftCoefficient(105.0D) < 0.0D, "past 90 degrees the panel pushes the other way");
    }

    @Test
    void stillAirDoesNothing() {
        RigidBody body = hull();
        body.linearVelocity.zero();
        Wings.apply(body, List.of(surface(Rotators.Mode.PITCH, 30.0D, 0.0D, 0.0D, 2.0D)),
                1.0D, LIFT, CONTROL);
        assertEquals(0.0D, body.angularVelocity.length(), EPSILON);
        assertEquals(0.0D, body.linearVelocity.length(), EPSILON);
    }

    @Test
    void aTailPanelFliesTheHullUpTowardsTheDial() {
        RigidBody body = hull();
        body.linearVelocity.set(0.0D, 0.0D, -15.0D);   // 15 m/s north, level
        Wings.apply(body, List.of(surface(Rotators.Mode.PITCH, 20.0D, 0.0D, 0.0D, 2.0D)),
                1.0D, LIFT, CONTROL);
        // the dial asks for 20 degrees of pitch: the wings must rotate the hull that way
        assertTrue(body.angularVelocity.x > 0.0D, "pitch must grow towards the dial");
        // and the panel also carries the hull
        assertTrue(body.linearVelocity.y > 0.01D, "a wing in level flight must lift");
    }

    @Test
    void aPanelOnTheAxisOfRotationCannotTurnTheHull() {
        RigidBody body = hull();
        body.linearVelocity.set(0.0D, 0.0D, -15.0D);
        // directly above the centre of mass: a pitch panel with no lever arm
        Wings.apply(body, List.of(surface(Rotators.Mode.PITCH, 20.0D, 0.0D, 0.0D, 0.0D)),
                1.0D, LIFT, CONTROL);
        assertEquals(0.0D, body.angularVelocity.length(), EPSILON);
    }

    @Test
    void moreAirspeedMeansMoreAuthority() {
        RigidBody slow = hull();
        slow.linearVelocity.set(0.0D, 0.0D, -8.0D);
        RigidBody fast = hull();
        fast.linearVelocity.set(0.0D, 0.0D, -24.0D);
        List<Wings.Surface> tail = List.of(surface(Rotators.Mode.PITCH, 25.0D, 0.0D, 0.0D, 2.0D));
        Wings.apply(slow, tail, 1.0D, LIFT, CONTROL);
        Wings.apply(fast, tail, 1.0D, LIFT, CONTROL);
        assertTrue(fast.angularVelocity.x > slow.angularVelocity.x * 4.0D,
                "lift and control go with speed squared");
    }

    @Test
    void aFinTurnsTheHullButDoesNotLiftIt() {
        RigidBody body = hull();
        body.linearVelocity.set(0.0D, 0.0D, -15.0D);
        Wings.apply(body, List.of(surface(Rotators.Mode.YAW, 20.0D, 2.0D, 0.0D, 2.0D)),
                1.0D, LIFT, CONTROL);
        assertTrue(body.angularVelocity.y > 0.0D, "yaw must grow towards the dial");
        assertEquals(0.0D, body.linearVelocity.y, EPSILON);
    }
}
