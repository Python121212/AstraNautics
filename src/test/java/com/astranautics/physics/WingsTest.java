package com.astranautics.physics;

import net.minecraft.core.Direction;
import org.joml.Matrix3d;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Rotators as wings, after the reference implementation's symmetric sail: a flat panel in
 * line with the airflow lifts nothing, and the force only appears once the air meets the
 * panel at an angle - from the hull's own attitude, from the dial, or from both.
 */
class WingsTest {
    private static final double EPSILON = 1.0E-9D;
    private static final double LIFT = 2.9D;
    private static final double DRAG = 0.15D;
    private static final double GRAVITY = 32.0D;

    private static RigidBody hull(double mass) {
        RigidBody body = new RigidBody();
        body.setMassProperties(mass, new Matrix3d().identity().scale(mass * 2.0D));
        body.position.set(0.0D, 100.0D, 0.0D);
        return body;
    }

    private static RigidBody levelHull() {
        return hull(100.0D);
    }

    private static Wings.Surface surface(Rotators.Mode mode, double dial, double x, double y, double z) {
        return new Wings.Surface(mode, dial, new Vector3d(x, y, z));
    }

    private static void pitchUp(RigidBody body, double degrees) {
        Rotators.rotateAboutWorldAxis(body.orientation, Direction.Axis.X, degrees);
        body.updateRotationMatrix();
    }

    private static void yaw(RigidBody body, double degrees) {
        Rotators.rotateAboutWorldAxis(body.orientation, Direction.Axis.Y, degrees);
        body.updateRotationMatrix();
    }

    @Test
    void theDialIsReadAsASignedHingeAngle() {
        assertEquals(15.0D, Wings.deflection(15.0D), EPSILON);
        assertEquals(-15.0D, Wings.deflection(345.0D), EPSILON);
        assertEquals(Wings.MAX_DEFLECTION, Wings.deflection(120.0D), EPSILON);
        assertEquals(-Wings.MAX_DEFLECTION, Wings.deflection(240.0D), EPSILON);
        assertEquals(0.0D, Wings.deflection(0.0D), EPSILON);
    }

    @Test
    void aFlatPanelInLineWithTheAirflowLiftsNothing() {
        assertEquals(0.0D, Wings.liftCoefficient(0.0D), EPSILON);

        RigidBody body = levelHull();
        body.linearVelocity.set(0.0D, 0.0D, -20.0D);   // level flight, dial at neutral
        Wings.apply(body, List.of(surface(Rotators.Mode.PITCH, 0.0D, 0.0D, 0.0D, 2.0D)),
                1.0D, LIFT, DRAG);
        assertEquals(0.0D, body.linearVelocity.y, EPSILON, "a panel at zero attack angle is a flat plate");
        assertEquals(0.0D, body.angularVelocity.length(), EPSILON);
    }

    @Test
    void thePanelStillDragsEvenWhenFlat() {
        RigidBody body = levelHull();
        body.linearVelocity.set(0.0D, 0.0D, -20.0D);
        Wings.apply(body, List.of(surface(Rotators.Mode.PITCH, 0.0D, 0.0D, 0.0D, 2.0D)),
                1.0D, LIFT, DRAG);
        assertTrue(body.linearVelocity.z > -20.0D, "drag must slow the hull a little");
    }

    @Test
    void liftRisesToItsPeakAtFortyFiveDegrees() {
        double atThirty = Wings.liftCoefficient(Math.sin(Math.toRadians(30.0D)));
        assertTrue(atThirty > 0.8D, "sin(2a) at 30 degrees");
        double atFortyFive = Wings.liftCoefficient(Math.sin(Math.toRadians(45.0D)));
        assertEquals(1.0D, atFortyFive, 1.0E-6D);
        assertTrue(Wings.liftCoefficient(Math.sin(Math.toRadians(15.0D))) > 0.0D);
        assertTrue(Wings.liftCoefficient(-0.5D) < 0.0D, "the sign follows the attack angle");
        assertEquals(0.0D, Wings.liftCoefficient(1.0D), 1.0E-9D, "broadside is stalled, not lift");
    }

    @Test
    void dragIsSmallestEdgeOnAndGrowsBroadside() {
        assertEquals(Wings.PARASITE_DRAG, Wings.dragCoefficient(0.0D), EPSILON);
        assertEquals(Wings.PARASITE_DRAG + 1.0D, Wings.dragCoefficient(1.0D), EPSILON);
        assertTrue(Wings.dragCoefficient(0.7D) > Wings.dragCoefficient(0.2D));
    }

    @Test
    void aPitchedHullLiftsEvenWithEveryDialAtNeutral() {
        RigidBody body = levelHull();
        pitchUp(body, 10.0D);                          // nose up, dials untouched
        body.linearVelocity.set(0.0D, 0.0D, -20.0D);   // still flying horizontally
        Wings.apply(body, List.of(surface(Rotators.Mode.PITCH, 0.0D, 0.0D, 0.0D, 0.0D)),
                1.0D, LIFT, DRAG);
        assertTrue(body.linearVelocity.y > 0.0D, "the flow meets the underside, so the wing lifts");
    }

    @Test
    void theDialHingesThePanelAndThatIsTheLift() {
        RigidBody up = levelHull();
        up.linearVelocity.set(0.0D, 0.0D, -20.0D);
        Wings.apply(up, List.of(surface(Rotators.Mode.PITCH, 15.0D, 0.0D, 0.0D, 0.0D)),
                1.0D, LIFT, DRAG);

        RigidBody down = levelHull();
        down.linearVelocity.set(0.0D, 0.0D, -20.0D);
        Wings.apply(down, List.of(surface(Rotators.Mode.PITCH, 345.0D, 0.0D, 0.0D, 0.0D)),
                1.0D, LIFT, DRAG);

        assertTrue(up.linearVelocity.y > 0.0D, "a dial of +15 hinged the panel into lift");
        assertTrue(down.linearVelocity.y < 0.0D, "and -15 into the other way");
    }

    @Test
    void stillAirDoesNothing() {
        RigidBody body = levelHull();
        body.linearVelocity.zero();
        Wings.apply(body, List.of(surface(Rotators.Mode.PITCH, 30.0D, 0.0D, 0.0D, 2.0D)),
                1.0D, LIFT, DRAG);
        assertEquals(0.0D, body.linearVelocity.length(), EPSILON);
        assertEquals(0.0D, body.angularVelocity.length(), EPSILON);
    }

    @Test
    void aFinWeathervanesTheHullInsteadOfLiftingIt() {
        RigidBody body = levelHull();
        yaw(body, 10.0D);                              // nose swung left, fin at the back
        body.linearVelocity.set(0.0D, 0.0D, -20.0D);
        Wings.apply(body, List.of(surface(Rotators.Mode.YAW, 0.0D, 0.0D, 0.0D, 2.0D)),
                1.0D, LIFT, DRAG);
        assertTrue(body.angularVelocity.y < 0.0D, "the fin must push the nose back");
        assertEquals(0.0D, body.linearVelocity.y, EPSILON, "a vertical fin does not lift");
    }

    @Test
    void aPanelOnTheCentreOfMassCannotTurnTheHull() {
        RigidBody body = levelHull();
        pitchUp(body, 10.0D);
        body.linearVelocity.set(0.0D, 0.0D, -20.0D);
        Wings.apply(body, List.of(surface(Rotators.Mode.PITCH, 0.0D, 0.0D, 0.0D, 0.0D)),
                1.0D, LIFT, DRAG);
        assertEquals(0.0D, body.angularVelocity.length(), EPSILON);
    }

    @Test
    void moreAirspeedMeansMoreLiftAndMoreDrag() {
        RigidBody slow = levelHull();
        slow.linearVelocity.set(0.0D, 0.0D, -10.0D);
        RigidBody fast = levelHull();
        fast.linearVelocity.set(0.0D, 0.0D, -30.0D);
        List<Wings.Surface> panels = List.of(surface(Rotators.Mode.PITCH, 20.0D, 0.0D, 0.0D, 0.0D));
        Wings.apply(slow, panels, 1.0D, LIFT, DRAG);
        Wings.apply(fast, panels, 1.0D, LIFT, DRAG);
        assertTrue(fast.linearVelocity.y > slow.linearVelocity.y * 4.0D,
                "lift goes with speed squared");
    }

    @Test
    void theWingForceDoesNotCareAboutMassButTheHullDoes() {
        RigidBody light = hull(100.0D);
        light.linearVelocity.set(0.0D, 0.0D, -20.0D);
        RigidBody heavy = hull(1000.0D);
        heavy.linearVelocity.set(0.0D, 0.0D, -20.0D);
        List<Wings.Surface> panels = List.of(surface(Rotators.Mode.PITCH, 20.0D, 0.0D, 0.0D, 0.0D));
        Wings.apply(light, panels, 1.0D, LIFT, DRAG);
        Wings.apply(heavy, panels, 1.0D, LIFT, DRAG);
        // Same force, so ten times the mass gets a tenth of the acceleration: weight is felt in
        // the acceleration, never in the wing's output. This is the reference behaviour.
        assertEquals(10.0D, light.linearVelocity.y / heavy.linearVelocity.y, 1.0E-6D);
    }

    @Test
    void theReadoutSaysWhatTheWingsCanHoldUp() {
        List<Wings.Surface> four = List.of(
                surface(Rotators.Mode.PITCH, 0.0D, 0.0D, 0.0D, 0.0D),
                surface(Rotators.Mode.PITCH, 0.0D, 0.0D, 0.0D, 0.0D),
                surface(Rotators.Mode.PITCH, 0.0D, 0.0D, 0.0D, 0.0D),
                surface(Rotators.Mode.PITCH, 0.0D, 0.0D, 0.0D, 0.0D));
        // 4 * 2.9 * (1 * 20^2) / 32 = 145 mass units
        assertEquals(145.0D, Wings.liftMass(four, 1.0D, 20.0D, LIFT, GRAVITY), 1.0E-6D);
        assertEquals(0.0D, Wings.liftMass(four, 1.0D, 0.5D, LIFT, GRAVITY), EPSILON,
                "too slow to fly");
        assertEquals(0.0D, Wings.liftMass(List.of(), 1.0D, 20.0D, LIFT, GRAVITY), EPSILON);
    }
}
