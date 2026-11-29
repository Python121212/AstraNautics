package com.astranautics.physics;

import org.joml.Vector3d;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;

/**
 * Warm starting: carries the accumulated impulses of each contact over to the next
 * physics step so the solver starts from last frame's solution.
 *
 * <p>This is the single biggest win for both quality (less jitter) and cost (the
 * solver needs far fewer iterations to converge).</p>
 */
public final class ContactCache {
    private static final int MAX_ENTRIES = 4096;
    /** Upper bound on recycled arrays; a busy ship rarely has more than a few hundred contacts. */
    private static final int MAX_POOLED = MAX_ENTRIES;

    /**
     * The impulse record of a contact. Arrays are recycled between steps instead of being
     * reallocated, so a settled ship with dozens of contacts produces no garbage here at all.
     * Callers must therefore treat a {@link #get(long)} result as valid only until the next
     * {@link #swap()}.
     */
    private Map<Long, double[]> entries = new HashMap<>(512);
    private Map<Long, double[]> spare = new HashMap<>(512);
    private final Deque<double[]> pool = new ArrayDeque<>(512);

    /** Stable, position-quantised key for a contact point + normal. */
    public static long keyOf(Vector3d point, Vector3d normal) {
        long qx = Math.round(point.x * 4.0D);
        long qy = Math.round(point.y * 4.0D);
        long qz = Math.round(point.z * 4.0D);
        long axis = dominantAxis(normal);
        return (qx * 73856093L) ^ (qy * 19349663L) ^ (qz * 83492791L) ^ (axis * 2654435761L);
    }

    private static long dominantAxis(Vector3d normal) {
        double ax = Math.abs(normal.x);
        double ay = Math.abs(normal.y);
        double az = Math.abs(normal.z);
        long index = ay >= ax && ay >= az ? 1L : (ax >= az ? 0L : 2L);
        // Sign matters: a floor contact and a ceiling contact must not share impulses.
        double value = index == 0L ? normal.x : (index == 1L ? normal.y : normal.z);
        return index * 2L + (value >= 0.0D ? 1L : 0L);
    }

    public double[] get(long key) {
        return entries.get(key);
    }

    public void put(long key, double normalImpulse, double tangentImpulse,
                    double tx, double ty, double tz) {
        if (spare.size() >= MAX_ENTRIES) {
            return;
        }
        double[] record = pool.poll();
        if (record == null) {
            record = new double[5];
        }
        record[0] = normalImpulse;
        record[1] = tangentImpulse;
        record[2] = tx;
        record[3] = ty;
        record[4] = tz;
        spare.put(key, record);
    }

    /**
     * Swaps the freshly collected entry table with the one from the previous step.
     *
     * <p>The outgoing table is only read by the warm start of the step that just finished, so
     * its records can go straight back into the pool. {@link #get(long)} results stop being
     * meaningful at this point.</p>
     */
    public void swap() {
        Map<Long, double[]> previous = entries;
        entries = spare;
        spare = previous;
        if (pool.size() < MAX_POOLED) {
            for (double[] record : spare.values()) {
                pool.add(record);
            }
        }
        spare.clear();
    }

    public void clear() {
        entries.clear();
        spare.clear();
    }
}
