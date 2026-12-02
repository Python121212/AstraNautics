package com.astranautics.physics;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The glue that lives in the world.
 *
 * <p>{@code removeCells} is called by the assembler <b>after</b> the hull entity exists, so it may
 * never throw: an exception there leaves the ship in the world and the blocks in the level at the
 * same time, which looks exactly like "the blocks did not disappear" and gives every block twice.
 * That is what this test is for.</p>
 */
class GlueStoreTest {
    private static BlockPos p(int x, int y, int z) {
        return new BlockPos(x, y, z);
    }

    private static GlueStore storeWith(GlueRange... ranges) {
        GlueStore store = new GlueStore();
        for (GlueRange range : ranges) {
            store.addRange(range);
        }
        return store;
    }

    @Test
    void takingCellsOutOfARangeDoesNotThrow() {
        GlueRange range = new GlueRange(p(0, 0, 0), p(1, 0, 0),
                Set.of(p(0, 0, 0), p(1, 0, 0)));
        GlueStore store = storeWith(range);

        // This used to throw ConcurrentModificationException while the hull was already spawned.
        int removed = store.removeCells(Set.of(p(0, 0, 0)));

        assertEquals(1, removed);
        assertEquals(Set.of(p(1, 0, 0)), store.all());
        assertEquals(1, store.rangeCount(), "the rest of the range stays");
    }

    @Test
    void takingEveryCellRemovesTheRange() {
        GlueStore store = storeWith(new GlueRange(p(0, 0, 0), p(1, 0, 0),
                Set.of(p(0, 0, 0), p(1, 0, 0))));

        assertEquals(2, store.removeCells(Set.of(p(0, 0, 0), p(1, 0, 0))));
        assertTrue(store.all().isEmpty());
        assertEquals(0, store.rangeCount());
    }

    @Test
    void cellsInOtherRangesAreNotTouched() {
        GlueStore store = storeWith(
                new GlueRange(p(0, 0, 0), p(0, 0, 0), Set.of(p(0, 0, 0))),
                new GlueRange(p(5, 0, 0), p(5, 0, 0), Set.of(p(5, 0, 0))));

        assertEquals(1, store.removeCells(Set.of(p(5, 0, 0))));
        assertEquals(Set.of(p(0, 0, 0)), store.all());
    }

    @Test
    void aLeftClickOnlyRemovesRangesThatActuallyGluedTheBlock() {
        // A box from (0,0,0) to (3,0,3) that only glued two cells in a line.
        GlueStore store = storeWith(new GlueRange(p(0, 0, 0), p(3, 0, 3),
                Set.of(p(0, 0, 0), p(1, 0, 0))));

        assertEquals(0, store.removeContaining(p(2, 0, 2)),
                "inside the box but never glued: nothing to take off");
        assertEquals(2, store.size());

        assertEquals(2, store.removeContaining(p(1, 0, 0)));
        assertTrue(store.all().isEmpty());
    }

    @Test
    void rangesSurviveASaveAndLoad() {
        GlueStore store = storeWith(new GlueRange(p(1, 2, 3), p(4, 5, 6),
                Set.of(p(1, 2, 3), p(4, 5, 6))));

        CompoundTag tag = store.save(new CompoundTag());
        GlueStore loaded = GlueStore.load(tag);

        assertEquals(1, loaded.rangeCount());
        assertEquals(Set.of(p(1, 2, 3), p(4, 5, 6)), loaded.all());
        GlueRange range = loaded.ranges().get(0);
        assertEquals(p(1, 2, 3), range.first());
        assertEquals(p(4, 5, 6), range.second());
        assertFalse(range.tooBig());
    }
}
