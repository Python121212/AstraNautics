package com.astranautics.physics;

/**
 * How many sails a propeller carries, and what that does to its thrust.
 *
 * <p>Create: Aeronautics puts the number of sails straight into its thrust formula
 * ({@code F = v C_T n^1.5 (1 - V/airflow) bar}) and into the airflow that sets the top
 * speed ({@code airflow = sqrt(n) v C_A}). Sails therefore buy two things at once: more push
 * <em>and</em> a higher speed at which that push runs out. This class holds that shape, in
 * units that fit this mod - a propeller with {@link #MIN_SAILS} sails is "one propeller".</p>
 *
 * <p>A bare propeller (no sails at all) is not useless: it still blows air like a fan, at
 * {@code (1/2)^1.5} of a two-sail propeller's thrust. That keeps old single-block propellers
 * flying and gives a reason to bolt sails on.</p>
 */
public final class Propellers {
    /** Sails at which a propeller produces its full rated thrust. */
    public static final int MIN_SAILS = 2;
    /** More sails than this do nothing: it keeps the numbers sane on giant builds. */
    public static final int MAX_SAILS = 16;
    /** How far sail blocks are followed out from the propeller, in blocks. */
    public static final int SAIL_REACH = 4;

    private Propellers() {
    }

    /**
     * Multiplier on a propeller's rated thrust: {@code (max(1, sails) / 2)^1.5}.
     *
     * <p>0 or 1 sails give 0.35, 2 gives 1.0, 4 gives 2.83, 9 gives 9.5, and 16 gives 22.6.</p>
     */
    public static double thrustFactor(int sails) {
        int usable = Math.max(1, Math.min(MAX_SAILS, sails));
        return Math.pow(usable / (double) MIN_SAILS, 1.5D);
    }

    /**
     * Multiplier on the speed at which thrust runs out: {@code sqrt(max(1, sails) / 2)}.
     *
     * <p>It grows more slowly than the thrust factor, which is the point: sails add push far
     * faster than they add top speed, so a big propeller lifts a heavy hull rather than making
     * it a rocket.</p>
     */
    public static double airflowFactor(int sails) {
        int usable = Math.max(1, Math.min(MAX_SAILS, sails));
        return Math.sqrt(usable / (double) MIN_SAILS);
    }

    /** True when the propeller has fewer sails than a full one. */
    public static boolean underpowered(int sails) {
        return sails < MIN_SAILS;
    }
}
