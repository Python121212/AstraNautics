package com.astranautics.physics;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Hot air in a balloon, after Create: Aeronautics: the burner's signal sets how much of the
 * envelope is filled, heating is quicker than cooling, and only the hot air lifts.
 */
class HotAirTest {
    private static final double EPSILON = 1.0E-9D;

    @Test
    void theSignalSetsHowMuchABurnerFills() {
        assertEquals(0.0D, HotAir.capacity(500.0D, 0), EPSILON, "no signal, no heat");
        assertEquals(500.0D, HotAir.capacity(500.0D, 15), EPSILON);
        assertEquals(500.0D / 15.0D, HotAir.capacity(500.0D, 1), EPSILON);
        assertEquals(500.0D * 8.0D / 15.0D, HotAir.capacity(500.0D, 8), 1.0E-9D);
        assertEquals(300.0D, HotAir.capacity(300.0D, 15), EPSILON);
        assertEquals(100.0D, HotAir.capacity(100.0D, 15), EPSILON);
    }

    @Test
    void aSignalOfOneAlreadyFillsA25CubicMetreBalloon() {
        // Their wiki: with the default 500 m3 panel, a signal of 1 completely fills a 25 m3
        // balloon. This is the number that makes a small hull fly at the first click of a lever.
        assertTrue(HotAir.capacity(500.0D, 1) >= 25.0D);
    }

    @Test
    void outOfRangeSignalsAreClamped() {
        assertEquals(0.0D, HotAir.capacity(500.0D, -4), EPSILON);
        assertEquals(500.0D, HotAir.capacity(500.0D, 99), EPSILON);
        assertEquals(0.0D, HotAir.capacity(0.0D, 15), EPSILON);
    }

    @Test
    void heatingRisesAtTheFillRateAndStopsAtTheTarget() {
        // 40 m3/s for half a second is 20 m3
        assertEquals(20.0D, HotAir.step(0.0D, 100.0D, 40.0D, 10.0D, 0.5D), EPSILON);
        assertEquals(40.0D, HotAir.step(39.0D, 40.0D, 40.0D, 10.0D, 0.5D), EPSILON,
                "it must not overshoot the envelope");
        assertEquals(100.0D, HotAir.step(99.0D, 100.0D, 40.0D, 10.0D, 20.0D), EPSILON);
    }

    @Test
    void coolingIsSlowerThanHeating() {
        double heated = HotAir.step(0.0D, 100.0D, 40.0D, 10.0D, 1.0D);
        double cooled = HotAir.step(100.0D, 0.0D, 40.0D, 10.0D, 1.0D);
        assertEquals(40.0D, heated, EPSILON);
        assertEquals(90.0D, cooled, EPSILON);
        // A balloon therefore coasts for a while after the burner is switched off.
        assertTrue(cooled > 50.0D);
    }

    @Test
    void theTargetIsWhereItSettles() {
        double air = 0.0D;
        for (int i = 0; i < 200; i++) {
            air = HotAir.step(air, 60.0D, 40.0D, 10.0D, 0.05D);
        }
        assertEquals(60.0D, air, EPSILON);
        // and a smaller balloon holds less than the burner could fill
        double smallBalloon = 27.0D;
        double target = Math.min(smallBalloon, HotAir.capacity(500.0D, 15));
        assertEquals(27.0D, target, EPSILON);
    }

    @Test
    void onlyTheHotAirInTheEnvelopeLifts() {
        assertEquals(0.0D, HotAir.lifting(27.0D, 0.0D), EPSILON, "an envelope of cold air holds nothing");
        assertEquals(10.0D, HotAir.lifting(27.0D, 10.0D), EPSILON);
        assertEquals(27.0D, HotAir.lifting(27.0D, 500.0D), EPSILON,
                "you cannot fill more than the envelope holds");
        assertEquals(0.0D, HotAir.lifting(0.0D, 50.0D), EPSILON, "no envelope, no lift");
    }

    @Test
    void aFullEnvelopeLiftsWhatItLiftedBeforeBurners() {
        // The old model: volume * liftPerVolume. With the envelope full, the new numbers must be
        // the same ones, so nothing changes for a hull whose burner is running full.
        double volume = 27.0D;
        double perVolume = 2.0D;
        assertEquals(volume * perVolume, HotAir.lifting(volume, volume) * perVolume, EPSILON);
        assertTrue(HotAir.lifting(volume, volume) * perVolume > HotAir.lifting(volume, 5.0D) * perVolume);
    }
}
