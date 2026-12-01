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
    void roundTripKeepsEveryBond() {
        Set<HullGraph.Bond> bonds = Set.of(
                HullGraph.Bond.of(p(0, 0, 0), p(2, 0, 0)),
                HullGraph.Bond.of(p(5, 3, -7), p(5, 3, -4)));
        String text = GlueCodec.encode(bonds);
        assertEquals(bonds, GlueCodec.decode(text));
    }

    @Test
    void emptyIsEmpty() {
        assertEquals("", GlueCodec.encode(Set.of()));
        assertTrue(GlueCodec.decode("").isEmpty());
        assertTrue(GlueCodec.decode(null).isEmpty());
    }

    @Test
    void aSingleBondIsReadable() {
        assertEquals("1,2,3:4,5,6",
                GlueCodec.encode(List.of(HullGraph.Bond.of(p(1, 2, 3), p(4, 5, 6)))));
    }

    @Test
    void garbageIsIgnored() {
        Set<HullGraph.Bond> bonds = GlueCodec.decode("nonsense;1,2,3:4,5,6;;1,2:3,4,5;a,b,c:1,2,3");
        assertEquals(1, bonds.size(), "only the well formed pair survives");
        assertEquals(HullGraph.Bond.of(p(1, 2, 3), p(4, 5, 6)), bonds.iterator().next());
    }

    @Test
    void aBondToItselfIsDropped() {
        assertTrue(GlueCodec.decode("2,2,2:2,2,2").isEmpty());
    }

    @Test
    void cellsAreDeduplicated() {
        List<BlockPos> cells = GlueCodec.cells(List.of(
                HullGraph.Bond.of(p(0, 0, 0), p(1, 0, 0)),
                HullGraph.Bond.of(p(1, 0, 0), p(2, 0, 0))));
        assertEquals(3, cells.size(), "the shared end appears once");
        assertTrue(cells.contains(p(1, 0, 0)));
    }
}
