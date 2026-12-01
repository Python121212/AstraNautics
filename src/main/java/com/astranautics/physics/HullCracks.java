package com.astranautics.physics;

/**
 * The crack stages a hull voxel goes through while it is being mined.
 *
 * <p>Vanilla draws ten destroy-stage textures ({@code block/destroy_stage_0} ... {@code _9}) and
 * picks the one for the current break progress. A hull is an entity, so vanilla never draws any of
 * them for it; the mod copies the same mapping so a block on a ship cracks exactly like a block in
 * the ground.</p>
 */
public final class HullCracks {
    /** How many destroy-stage textures exist (0..9). */
    public static final int STAGES = 10;

    private HullCracks() {
    }

    /**
     * @param progress break progress, 0 (untouched) to 1 (about to break); clamped
     * @return the destroy-stage index, 0..9
     */
    public static int stage(float progress) {
        if (!Float.isFinite(progress) || progress <= 0.0F) {
            return 0;
        }
        if (progress >= 1.0F) {
            return STAGES - 1;
        }
        return Math.min(STAGES - 1, (int) (progress * STAGES));
    }
}
