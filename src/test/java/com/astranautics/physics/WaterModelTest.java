package com.astranautics.physics;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A hull in water is a spring: it has to settle, not bob. These numbers are what the sea was
 * missing - whole-voxel counting made the restoring force jump, and the vertical was damped as
 * weakly as the horizontal.
 */
class WaterModelTest {
    @Test
    void aVoxelIsFullyUnderWaterWhenTheSurfaceIsAboveIt() {
        // Voxel spans 10.0 .. 11.0 (centre 10.5). Surface at 11.0 or higher: all of it.
        assertEquals(1.0D, WaterModel.submersion(10.5D, 11.0D), 1.0E-9D);
        assertEquals(1.0D, WaterModel.submersion(10.5D, 14.0D), 1.0E-9D);
    }

    @Test
    void aVoxelAboveTheSurfaceIsDry() {
        assertEquals(0.0D, WaterModel.submersion(10.5D, 10.0D), 1.0E-9D);
        assertEquals(0.0D, WaterModel.submersion(10.5D, 3.0D), 1.0E-9D);
    }

    @Test
    void theSurfaceCuttingABlockHalfwayCountsHalf() {
        assertEquals(0.5D, WaterModel.submersion(10.5D, 10.5D), 1.0E-9D);
        assertEquals(0.25D, WaterModel.submersion(10.5D, 10.25D), 1.0E-9D);
        assertEquals(0.75D, WaterModel.submersion(10.5D, 10.75D), 1.0E-9D);
    }

    @Test
    void heaveIsDampedHarderThanSidewaysDrift() {
        double sideways = WaterModel.damping(3.0D, 1.0D);
        double heave = WaterModel.heaveDamping(3.0D, 1.0D);
        assertTrue(heave > sideways, "the vertical is the axis that bobs");
        assertTrue(heave <= 0.75D);
    }

    @Test
    void aHullThatIsBarelyMovingIsBroughtToRest() {
        assertTrue(WaterModel.settling(1.0D, 0.02D, 0.02D, 0.05D, 0.05D) > 0.0D);
        assertEquals(0.0D, WaterModel.settling(1.0D, 0.8D, 0.02D, 0.05D, 0.05D),
                "a moving ship is not frozen in place");
        assertEquals(0.0D, WaterModel.settling(0.0D, 0.0D, 0.0D, 0.05D, 0.05D),
                "dry hulls are not damped");
    }

    @Test
    void rightingIsCappedAndCanBeTurnedOff() {
        assertEquals(0.0D, WaterModel.righting(1.0D, 0.0D), 1.0E-12D);
        assertTrue(WaterModel.righting(1.0D, 1.2D) > 0.0D);
        assertTrue(WaterModel.righting(1.0D, 100.0D) <= 0.35D);
        assertEquals(0.0D, WaterModel.righting(0.0D, 1.2D), 1.0E-12D);
    }

    @Test
    void aFullWaterBlockIsCountedAsAWholeBlock() {
        // 0.875 is what vanilla reports for still water; counting it literally sank ships that
        // used to float.
        assertEquals(63.0D, WaterModel.surfaceY(62, true, 0.875D), 1.0E-9D);
        assertEquals(62.4D, WaterModel.surfaceY(62, false, 0.4D), 1.0E-9D);
        // A voxel sitting in a full block of still water is exactly one block displaced.
        assertEquals(1.0D, WaterModel.submersion(62.5D, WaterModel.surfaceY(62, true, 0.875D)),
                1.0E-9D);
    }

    @Test
    void theAirInsideAHullStartsLiftingAsSoonAsTheWaterlineIsInsideIt() {
        assertEquals(0.0D, WaterModel.cavityFraction(0.0D), 1.0E-12D);
        assertEquals(0.5D, WaterModel.cavityFraction(0.25D), 1.0E-12D);
        assertEquals(1.0D, WaterModel.cavityFraction(0.5D), 1.0E-12D);
        assertEquals(1.0D, WaterModel.cavityFraction(9.0D), 1.0E-12D);
    }

    @Test
    void aHollowHullFloatsWhileTheSameShellFilledInSinks() {
        // A 4x3x4 hull: 36 blocks of shell around a 2x1x2 cavity (4 m3 of sealed air).
        double shellMass = 36.0D * 0.55D;      // wooden blocks, relative density 0.55
        double gravity = 32.0D;
        double weight = shellMass * gravity * WaterModel.TICK_SECONDS;

        // Draft of one block: the shell under the water is 16 blocks of its bottom layer.
        double shellUnder = 16.0D;
        double hollow = WaterModel.displacedVolume(shellUnder,
                4.0D * WaterModel.cavityFraction(1.0D));
        double solid = WaterModel.displacedVolume(shellUnder, 0.0D);

        assertTrue(WaterModel.buoyancyImpulse(hollow, 1.0D, gravity) > weight,
                "a hull with sealed air inside has to float");
        assertTrue(WaterModel.buoyancyImpulse(solid, 1.0D, gravity) < weight,
                "the same shell with no cavity is heavier than the water it pushes aside");
    }

    /** Weight impulse of one block of the given relative density, in mass * blocks/second. */
    private static double weightOf(double gravity, double density) {
        return density * gravity * WaterModel.TICK_SECONDS;
    }

    @Test
    void whatMakesAHullFloatIsWhatItsBlocksAreMadeOf() {
        // Create: Aeronautics displaces water block by block, so the material decides:
        // every block pushes aside one block of water whatever the shape of the build.
        double gravity = 32.0D;
        double water = WaterModel.buoyancyImpulse(1.0D, 1.0D, gravity); // one submerged block

        assertTrue(water > weightOf(gravity, 0.6D), "planks float");
        assertTrue(water > weightOf(gravity, 0.8D), "glass floats");
        assertTrue(water < weightOf(gravity, 1.4D), "dirt sinks");
        assertTrue(water < weightOf(gravity, 2.2D), "stone sinks");
    }

    @Test
    void aSlabDisplacesHalfABlock() {
        double full = WaterModel.displacedVolume(1.0D, 0.0D);
        double slab = WaterModel.displacedVolume(0.5D, 0.0D);
        assertEquals(1.0D, full, 1.0E-12D);
        assertEquals(0.5D, slab, 1.0E-12D);
    }

    @Test
    void aHullPushedUnderTheSurfaceComesBackUpAndSettles() {
        // One degree of freedom: mass 20, waterplane area 5, so it floats 4 blocks deep.
        double mass = 20.0D;
        double area = 5.0D;
        double gravity = 32.0D;
        double density = 1.0D;
        double depthAtRest = mass / (area * density);

        double offset = -0.6D; // pushed under by 0.6 blocks
        double velocity = 0.0D;
        double worst = Math.abs(offset);

        for (int tick = 0; tick < 200; tick++) {
            double depth = depthAtRest - offset;
            double displaced = Math.max(0.0D, area * depth);
            double lift = WaterModel.buoyancyImpulse(displaced, density, gravity);
            velocity += (lift - mass * gravity * WaterModel.TICK_SECONDS) / mass;
            velocity *= 1.0D - WaterModel.heaveDamping(3.0D, 1.0D);
            offset += velocity * WaterModel.TICK_SECONDS;
            worst = Math.max(worst, Math.abs(offset));
        }

        assertTrue(worst < 2.0D, "the bounce grew instead of settling: " + worst);
        assertTrue(Math.abs(offset) < 0.02D, "still bobbing after 10 s: " + offset);
        assertTrue(Math.abs(velocity) < 0.02D, "still moving after 10 s: " + velocity);
    }

    @Test
    void aDeeplySubmergedHullIsPushedUpHarderThanItWeighs() {
        double lift = WaterModel.buoyancyImpulse(60.0D, 1.0D, 32.0D);
        double weight = 20.0D * 32.0D * WaterModel.TICK_SECONDS;
        assertTrue(lift > weight, "a hull under the surface must come back up");
    }
}
