package com.astranautics.physics;

/**
 * How much time the simulation is actually spending, so "it feels heavy" can be checked against
 * numbers instead of guessed at.
 *
 * <p>Everything here is a moving average over recent ticks plus the worst tick seen since the last
 * reset. The values are written from the server thread and read from a command, so the fields are
 * volatile and never allocate.</p>
 */
public final class PerfStats {
    private static volatile double physicsAverageMs;
    private static volatile double physicsPeakMs;
    private static volatile long ticks;
    private static volatile int ships;
    private static volatile int awake;
    private static volatile int sleeping;
    private static volatile int voxels;

    private PerfStats() {
    }

    /** {@code millis} is the time the whole ship pass took for this tick. */
    public static void recordTick(double millis, int shipCount, int awakeCount, int sleepingCount,
                                  int voxelCount) {
        double average = physicsAverageMs == 0.0D ? millis : physicsAverageMs * 0.95D + millis * 0.05D;
        physicsAverageMs = average;
        if (millis > physicsPeakMs) {
            physicsPeakMs = millis;
        }
        ticks++;
        ships = shipCount;
        awake = awakeCount;
        sleeping = sleepingCount;
        voxels = voxelCount;
    }

    public static double averageMs() {
        return physicsAverageMs;
    }

    public static double peakMs() {
        return physicsPeakMs;
    }

    public static long ticks() {
        return ticks;
    }

    /** Ships that the simulation touched on the last tick. */
    public static int ships() {
        return ships;
    }

    public static int awake() {
        return awake;
    }

    public static int sleeping() {
        return sleeping;
    }

    public static int voxels() {
        return voxels;
    }

    /** Forgets the peak, keeping the average: used after a world has finished loading. */
    public static void resetPeak() {
        physicsPeakMs = 0.0D;
    }
}
