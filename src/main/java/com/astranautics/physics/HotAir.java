package com.astranautics.physics;

/**
 * Hot air in a balloon, the way Create: Aeronautics treats it: an envelope on its own holds
 * nothing up. A <b>burner</b> below the envelope fills the air sealed inside it with hot air, and
 * the lift comes from the hot air, not from the cloth.
 *
 * <p>Their numbers, from the wiki: a burner's ceiling is configurable from 5 to 500 m³ and the
 * volume it fills scales linearly with the redstone signal strength - a 500 m³ burner on a signal
 * of 1 already fills a 25 m³ balloon completely. Burners need no fuel and two of them fill the
 * same balloon faster. This class is those rules without any blocks attached, so they can be
 * tested and read in one place.</p>
 */
public final class HotAir {
    /** Strongest redstone signal. */
    public static final int MAX_SIGNAL = 15;

    private HotAir() {
    }

    /**
     * How many cubic metres one burner can fill at a given signal strength.
     *
     * @param maxVolume the ceiling set on the burner's panel (5 to 500 m³ in Aeronautics)
     * @param signal    redstone strength, 0 to 15; 0 means the burner is off
     */
    public static double capacity(double maxVolume, int signal) {
        int clamped = Math.max(0, Math.min(MAX_SIGNAL, signal));
        if (clamped == 0 || maxVolume <= 0.0D) {
            return 0.0D;
        }
        return maxVolume * clamped / (double) MAX_SIGNAL;
    }

    /**
     * Moves the hot air towards what the burners currently ask for.
     *
     * <p>Heating is quick (a burner throws heat into the bag) and cooling is slower (the air has
     * to lose its heat), which is what makes a balloon feel like it has some inertia instead of
     * snapping between up and down.</p>
     *
     * @param current  cubic metres of hot air right now
     * @param target   what the burners and the envelope allow
     * @param fillRate cubic metres per second while heating
     * @param coolRate cubic metres per second while cooling
     * @param seconds  length of the step
     */
    public static double step(double current, double target, double fillRate, double coolRate,
                              double seconds) {
        double wanted = Math.max(0.0D, target);
        double now = Math.max(0.0D, current);
        double dt = Math.max(0.0D, seconds);
        if (now < wanted) {
            return Math.min(wanted, now + Math.max(0.0D, fillRate) * dt);
        }
        return Math.max(wanted, now - Math.max(0.0D, coolRate) * dt);
    }

    /**
     * The hot air that actually lifts: you cannot fill more than the envelope holds.
     *
     * @param balloonVolume cubic metres sealed inside the envelopes
     * @param hotAir        cubic metres of hot air in the ship
     */
    public static double lifting(double balloonVolume, double hotAir) {
        return Math.max(0.0D, Math.min(balloonVolume, hotAir));
    }
}
