package com.astranautics.client;

/**
 * What drawing the hulls costs per frame, so the client side can be measured the same way the
 * physics side is ({@link com.astranautics.physics.PerfStats}).
 *
 * <p>One hull drawn in one frame is one sample: the renderer records how long its own
 * {@code render} took together with how many blocks it drew.</p>
 */
public final class ClientPerfStats {
    private static volatile double averageMs;
    private static volatile double peakMs;
    private static volatile int lastVoxels;
    private static volatile long hulls;

    private ClientPerfStats() {
    }

    /** One hull, one frame. */
    public static void recordHull(double millis, int voxelCount) {
        averageMs = averageMs == 0.0D ? millis : averageMs * 0.95D + millis * 0.05D;
        if (millis > peakMs) {
            peakMs = millis;
        }
        lastVoxels = voxelCount;
        hulls++;
    }

    /** Called when a frame draws no hull at all, so the voxel count does not go stale. */
    public static void recordNoHull() {
        lastVoxels = 0;
    }

    public static double averageMs() {
        return averageMs;
    }

    public static double peakMs() {
        return peakMs;
    }

    public static int lastVoxels() {
        return lastVoxels;
    }

    public static long hullFrames() {
        return hulls;
    }

    public static void reset() {
        averageMs = 0.0D;
        peakMs = 0.0D;
        lastVoxels = 0;
        hulls = 0;
    }
}
