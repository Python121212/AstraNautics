package com.astranautics.physics;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The wire format the glue marker is drawn from: it has to survive a round trip unharmed. */
class GlueCodecTest {
    private static BlockPos p(int x, int y, int z) {
        return new BlockPos(x, y, z);
    }

    @Test
    void roundTripKeepsEveryCell() {
        Set<BlockPos> cells = Set.of(p(0, 0, 0), p(2, 0, 0), p(5, 3, -7), p(5, 3, -4));
        String text = GlueCodec.encodeCells(cells);
        assertEquals(cells, GlueCodec.decodeCells(text));
    }

    @Test
    void emptyIsEmpty() {
        assertEquals("", GlueCodec.encodeCells(Set.of()));
        assertTrue(GlueCodec.decodeCells("").isEmpty());
        assertTrue(GlueCodec.decodeCells(null).isEmpty());
    }

    @Test
    void theFormatIsAPlainCellList() {
        assertEquals("1,2,3;4,5,6", GlueCodec.encodeCells(List.of(p(1, 2, 3), p(4, 5, 6))));
    }

    /** Saves written before the brush stored pairs; both ends were glued, so both come back. */
    @Test
    void oldBondPairsAreReadAsTwoCells() {
        Set<BlockPos> cells = GlueCodec.decodeCells("1,2,3:4,5,6");
        assertEquals(Set.of(p(1, 2, 3), p(4, 5, 6)), cells);
    }

    @Test
    void garbageIsIgnored() {
        Set<BlockPos> cells = GlueCodec.decodeCells("nonsense;1,2,3;;1,2:3,4,5;a,b,c:1,2,3");
        assertEquals(Set.of(p(1, 2, 3), p(3, 4, 5)), cells, "only the well formed entries survive");
    }

    @Test
    void cellsAreDeduplicated() {
        assertEquals(2, GlueCodec.decodeCells("0,0,0;0,0,0;1,0,0").size());
    }

    @Test
    void aBoxIsClampedToItsVolume() {
        assertEquals(27, GlueCodec.box(p(0, 0, 0), p(2, 2, 2), 1000).size());
        assertEquals(10, GlueCodec.box(p(0, 0, 0), p(9, 9, 9), 10).size());
        assertEquals(Set.of(p(1, 1, 1)), Set.copyOf(
                GlueCodec.box(p(1, 1, 1), p(1, 1, 1), 10)));
    }
}
