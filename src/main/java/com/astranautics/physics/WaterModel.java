package com.astranautics.physics;

import com.astranautics.config.AstraConfig;

/**
 * How a hull behaves in water: displacement, the heave (bob) damping and the waterline
 * righting that settles a boat instead of letting it rock forever.
 *
 * <p>Buoyancy is a spring, so a hull in water oscillates: it sinks, the displaced volume grows
 * and pushes it back up, it rises, the displaced volume shrinks and it sinks again. Two things
 * used to make that never settle:</p>
 * <ol>
 *   <li><b>Whole blocks only.</b> A voxel counted as "in water" or "not in water", so the
 *       restoring force jumped in steps of a whole block's displacement - a buzzing hull that
 *       keeps crossing the surface never got a smooth force. {@link #submersion} spreads that
 *       step over the block the water surface cuts through.</li>
 *   <li><b>Too little damping in the vertical.</b> Water drag was applied to the whole
 *       velocity, which is weak on the one axis that oscillates. Heave is damped harder, and a
 *       hull that is barely moving is brought to rest so the sleep logic can park it.</li>
 * </ol>
 *
 * <p>Pure maths so the numbers can be unit tested without a world.</p>
 */
public final class WaterModel {
    /** Length of one physics tick, in seconds. */
    public static final double TICK_SECONDS = 0.05D;

    /** Heave is damped this much more than sideways drift - it is the axis that oscillates. */
    public static final double HEAVE_DAMPING_SCALE = 2.5D;

    /** Below this speed (blocks/second) a floating hull is considered settled... */
    public static final double SETTLE_SPEED = 0.12D;

    /** ...and below this spin (radians/second) as well. */
    public static final double SETTLE_SPIN = 0.20D;

    private WaterModel() {
    }

    /** Clamps to 0..1. */
    public static double clamp01(double value) {
        if (Double.isNaN(value)) {
            return 0.0D;
        }
        return Math.max(0.0D, Math.min(1.0D, value));
    }

    /**
     * How much of a one-block-tall voxel is below the water surface, 0..1.
     *
     * <p>The surface usually cuts a block in half: {@code waterTopY} is that surface, and the
     * voxel spans from {@code centreY - 0.5} to {@code centreY + 0.5}. Spreading the change over
     * the block instead of switching the whole voxel on and off is what removes the step in the
     * restoring force.</p>
     */
    public static double submersion(double voxelCentreY, double waterTopY) {
        return clamp01(waterTopY - (voxelCentreY - 0.5D));
    }

    /** Displaced volume of water for a hull in the water, in blocks. */
    public static double displacedVolume(double submergedVolume, double enclosedVolume,
                                         double submergedFraction) {
        return Math.max(0.0D, submergedVolume + enclosedVolume * clamp01(submergedFraction));
    }

    /** The upward impulse for one tick, in mass * blocks/second. */
    public static double buoyancyImpulse(double displaced, double density, double gravity) {
        return displaced * density * gravity * TICK_SECONDS;
    }

    /**
     * Damping factor for one tick, 0..0.6.
     *
     * @param dragPerSecond the config value ({@code physics.waterDrag})
     * @param fraction      how much of the hull is under the surface, 0..1
     */
    public static double damping(double dragPerSecond, double fraction) {
        return Math.min(0.6D, dragPerSecond * clamp01(fraction) * TICK_SECONDS);
    }

    /** Extra damping once a hull is drifting and turning slowly, so it comes to rest. */
    public static double settling(double fraction, double linearSpeed, double angularSpeed,
                                  double linearLimit, double angularLimit) {
        if (clamp01(fraction) <= 0.0D
                || linearSpeed > Math.min(SETTLE_SPEED, linearLimit)
                || angularSpeed > Math.min(SETTLE_SPIN, angularLimit)) {
            return 0.0D;
        }
        return Math.min(0.9D, 8.0D * fraction * TICK_SECONDS);
    }

    /**
     * How strongly a floating hull is turned upright this tick, as a factor to apply to the tilt.
     *
     * <p>A boat that is rolled or pitched has the water on one side only; the restoring moment
     * is proportional to how much of it is in the water, which is what keeps a real boat level.
     * {@code physics.waterRighting} scales it, and 0 turns it off (a raft that is meant to be
     * rowed from a tilted deck).</p>
     */
    public static double righting(double fraction, double rightingPerSecond) {
        return Math.min(0.35D, rightingPerSecond * clamp01(fraction) * TICK_SECONDS);
    }

    /** Convenience: the config's water drag scaled for heave. */
    public static double heaveDamping(double dragPerSecond, double fraction) {
        return Math.min(0.75D, damping(dragPerSecond, fraction) * HEAVE_DAMPING_SCALE);
    }

    /** The configured righting strength. */
    public static double rightingPerSecond() {
        return AstraConfig.WATER_RIGHTING.get();
    }
}
