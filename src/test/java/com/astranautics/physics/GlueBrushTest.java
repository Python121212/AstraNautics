package com.astranautics.physics;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What one click of the glue brush covers.
 *
 * <p>The original's Super Glue paints an area, not a pair: one click has to cover the patch the
 * player is looking at, follow the shape of the build, and stop. This is also exactly what the
 * client preview draws, so these numbers are the "what you see is what you glue" guarantee.</p>
 */
class GlueBrushTest {
    private static BlockPos p(int x, int y, int z) {
        return new BlockPos(x, y, z);
    }

    private static Set<BlockPos> box(int x0, int y0, int z0, int x1, int y1, int z1) {
        Set<BlockPos> out = new HashSet<>();
        for (int x = x0; x <= x1; x++) {
            for (int y = y0; y <= y1; y++) {
                for (int z = z0; z <= z1; z++) {
                    out.add(p(x, y, z));
                }
            }
        }
        return out;
    }

    /** A click in the middle of an open field paints a patch, not the whole field. */
    @Test
    void aStrokeIsBounded() {
        Set<BlockPos> field = box(-40, 0, -40, 40, 0, 40);
        Set<BlockPos> patch = GlueBrush.patch(p(0, 0, 0), Direction.UP, GlueBrush.RADIUS,
                GlueBrush.MAX_CELLS, field::contains);
        assertTrue(patch.contains(p(0, 0, 0)));
        assertTrue(patch.contains(p(GlueBrush.RADIUS, 0, GlueBrush.RADIUS)), "the corner of the patch");
        assertFalse(patch.contains(p(GlueBrush.RADIUS + 1, 0, 0)), "past the reach");
        assertTrue(patch.size() <= GlueBrush.MAX_CELLS);
    }

    /** The brush follows the blocks: it never jumps over air. */
    @Test
    void theStrokeFollowsTheShape() {
        Set<BlockPos> wall = box(0, 0, 0, 20, 3, 0);
        Set<BlockPos> patch = GlueBrush.patch(p(0, 1, 0), Direction.NORTH, GlueBrush.RADIUS,
                GlueBrush.MAX_CELLS, wall::contains);
        assertTrue(patch.contains(p(3, 1, 0)));
        assertFalse(patch.contains(p(4, 1, 0)), "past the reach, even along the wall");
        assertFalse(patch.contains(p(3, 5, 0)), "up the wall is out of the brush's box");
    }

    /** Paint is a volume: a stroke over a corner covers the blocks behind the face as well. */
    @Test
    void aStrokeCoversTheDepthBehindTheFace() {
        Set<BlockPos> build = box(0, 0, 0, 2, 2, 2);
        Set<BlockPos> patch = GlueBrush.patch(p(0, 0, 0), Direction.NORTH, GlueBrush.RADIUS,
                GlueBrush.MAX_CELLS, build::contains);
        assertEquals(27, patch.size(), "a 3x3x3 corner is one stroke");
        assertTrue(patch.contains(p(2, 2, 2)), "the far corner of the small build is glued too");
    }

    @Test
    void theVolumeCapIsRespected() {
        Set<BlockPos> build = box(0, 0, 0, 9, 9, 9);
        Set<BlockPos> patch = GlueBrush.patch(p(5, 5, 5), Direction.UP, GlueBrush.RADIUS, 20,
                build::contains);
        assertEquals(20, patch.size());
    }

    @Test
    void nothingToPaintMeansNothing() {
        assertTrue(GlueBrush.patch(p(0, 0, 0), Direction.UP, GlueBrush.RADIUS,
                GlueBrush.MAX_CELLS, pos -> false).isEmpty());
    }

    @Test
    void aNullFaceIsTolerated() {
        Set<BlockPos> build = box(0, 0, 0, 1, 1, 1);
        assertEquals(8, GlueBrush.patch(p(0, 0, 0), null, GlueBrush.RADIUS,
                GlueBrush.MAX_CELLS, build::contains).size());
    }
}
