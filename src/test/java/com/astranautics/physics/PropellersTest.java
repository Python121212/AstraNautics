package com.astranautics.physics;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Sails are the difference between a fan and an engine.
 *
 * <p>The shape is taken from Create: Aeronautics, where thrust goes as {@code n^1.5} and the
 * airflow that caps the top speed only as {@code sqrt(n)}.</p>
 */
class PropellersTest {
    private static final double EPSILON = 1.0E-9D;

    @Test
    void twoSailsIsOneWholePropeller() {
        assertEquals(1.0D, Propellers.thrustFactor(2), EPSILON);
        assertEquals(1.0D, Propellers.airflowFactor(2), EPSILON);
    }

    @Test
    void aBarePropellerStillBlowsAir() {
        // (1/2)^1.5 - a fan, not an engine, but it still moves the hull.
        assertEquals(0.35355339059327373D, Propellers.thrustFactor(0), EPSILON);
        assertEquals(Propellers.thrustFactor(1), Propellers.thrustFactor(0), EPSILON);
        assertTrue(Propellers.underpowered(1));
        assertTrue(!Propellers.underpowered(2));
    }

    @Test
    void thrustGrowsFasterThanTopSpeed() {
        for (int sails = 3; sails <= Propellers.MAX_SAILS; sails++) {
            assertTrue(Propellers.thrustFactor(sails) > Propellers.airflowFactor(sails),
                    "more sails must buy more push than a higher top speed");
            assertTrue(Propellers.thrustFactor(sails) > Propellers.thrustFactor(sails - 1));
            assertTrue(Propellers.airflowFactor(sails) > Propellers.airflowFactor(sails - 1));
        }
    }

    @Test
    void thrustIsTheOneAndAHalfPowerOfTheSailCount() {
        double twoSails = Propellers.thrustFactor(2);
        double fourSails = Propellers.thrustFactor(4);
        double nineSails = Propellers.thrustFactor(9);

        assertEquals(2.0D * Math.sqrt(2.0D), fourSails, EPSILON);
        assertEquals(4.5D * Math.sqrt(4.5D), nineSails, EPSILON);
        assertTrue(fourSails > 2.0D * twoSails, "four sails are better than two pairs");
        // airflow goes as sqrt(n): four sails only buy sqrt(2) times the top speed
        assertEquals(Math.sqrt(2.0D),
                Propellers.airflowFactor(4) / Propellers.airflowFactor(2), EPSILON);
    }

    @Test
    void extraSailsPastTheLimitDoNothing() {
        assertEquals(Propellers.thrustFactor(Propellers.MAX_SAILS),
                Propellers.thrustFactor(Propellers.MAX_SAILS + 40), EPSILON);
        assertEquals(Propellers.airflowFactor(Propellers.MAX_SAILS),
                Propellers.airflowFactor(999), EPSILON);
    }
}
