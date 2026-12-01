package com.astranautics.physics;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The crack on a hull voxel has to land on the same ten stages a normal block uses. */
class HullCracksTest {
    @Test
    void progressMapsOntoTheVanillaStages() {
        assertEquals(0, HullCracks.stage(0.0F));
        assertEquals(0, HullCracks.stage(0.05F));
        assertEquals(1, HullCracks.stage(0.1F));
        assertEquals(5, HullCracks.stage(0.5F));
        assertEquals(9, HullCracks.stage(0.95F));
        assertEquals(9, HullCracks.stage(1.0F));
    }

    @Test
    void outOfRangeValuesAreClamped() {
        assertEquals(0, HullCracks.stage(-1.0F));
        assertEquals(0, HullCracks.stage(Float.NaN));
        assertEquals(9, HullCracks.stage(4.0F));
        assertEquals(HullCracks.STAGES - 1, HullCracks.stage(1.0F));
    }
}
