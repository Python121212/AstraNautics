package com.astranautics.block.entity;

import com.astranautics.physics.HullGraph;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Which blocks a switch takes with it.
 *
 * <p>The switch has a front (the lever face the player looks at) and a back; only blocks reached
 * from the <b>back</b> face join the hull, and another switch is a boundary. That is the rule that
 * makes two structures standing side by side two ships instead of one.</p>
 */
class ShipAssemblerTest {
    private static BlockPos p(int x, int y, int z) {
        return new BlockPos(x, y, z);
    }

    /** A solid slab, {@code x0..x1}, {@code y0..y1}, {@code z0..z1}. */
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

    @Test
    void onlyTheBackFaceIsTakenIn() {
        // The switch at the origin faces north, so its back is south: the hull is on the
        // south side. A separate slab on the north (front) side must stay in the world.
        Set<BlockPos> world = box(-2, 0, 1, 2, 1, 3);   // back side (south)
        world.addAll(box(-2, 0, -3, 2, 1, -1));        // front side (north)
        // The switch itself is added by the caller after the fill, so it is not part of the grid.

        Set<BlockPos> found = ShipAssembler.flood(
                Set.of(p(0, 0, 1)), p(0, 0, 0), 16, 256,
                pos -> ShipAssembler.behind(p(0, 0, 0), Direction.NORTH, pos) && world.contains(pos));

        assertEquals((int) world.stream().filter(pos -> pos.getZ() >= 1).count(), found.size());
        for (BlockPos pos : found) {
            assertTrue(pos.getZ() >= 1, "a cell in front of the switch joined the hull: " + pos);
        }
        assertFalse(found.contains(p(0, 0, -1)), "the front neighbour must not join");
    }

    @Test
    void theLeverSideIsNeverPartOfTheHull() {
        BlockPos origin = p(0, 0, 0);
        Direction front = Direction.NORTH;

        assertTrue(ShipAssembler.behind(origin, front, p(0, 0, 1)), "the back neighbour is behind");
        assertTrue(ShipAssembler.behind(origin, front, p(3, 2, 6)), "everything behind counts");
        assertTrue(ShipAssembler.behind(origin, front, p(2, 0, 0)), "the switch's own layer counts");
        assertFalse(ShipAssembler.behind(origin, front, p(0, 0, -1)), "the lever face is the front");
        assertFalse(ShipAssembler.behind(origin, front, p(0, 0, -4)));
    }

    @Test
    void aStructureWrappingAroundTheSwitchIsCutAtTheSwitch() {
        // A deck with the switch in the middle: the layer of the switch and everything behind it
        // joins, the layer in front of the lever does not.
        Set<BlockPos> world = box(-2, 0, -2, 2, 0, 2);
        world.add(p(0, 0, 0));

        Set<BlockPos> found = ShipAssembler.flood(Set.of(p(0, 0, 1)), p(0, 0, 0), 16, 256,
                pos -> ShipAssembler.behind(p(0, 0, 0), Direction.NORTH, pos) && world.contains(pos));

        assertTrue(found.contains(p(2, 0, 0)), "the same layer as the switch joins");
        assertTrue(found.contains(p(0, 0, 2)));
        assertFalse(found.contains(p(0, 0, -1)), "the front layer stays in the world");
        assertFalse(found.contains(p(2, 0, -2)));
    }

    @Test
    void anotherSwitchNeverJoinsTheHull() {
        BlockPos own = p(0, 0, 0);
        BlockPos foreign = p(0, 0, 4);
        Set<BlockPos> world = box(-1, 0, 1, 1, 1, 6);
        world.add(own);
        world.add(foreign);

        Set<BlockPos> found = ShipAssembler.flood(Set.of(p(0, 0, 1)), own, 16, 256,
                pos -> ShipAssembler.behind(own, Direction.NORTH, pos)
                        && world.contains(pos) && !pos.equals(foreign));

        assertTrue(found.contains(p(0, 0, 3)), "the block before the other switch is still ours");
        assertFalse(found.contains(foreign), "the other switch is never swallowed");
    }

    /**
     * v3.28.0: a block touching the seed only diagonally is <b>not</b> part of the contraption -
     * there is no block between them, so it is a separate ship with its own physics.
     */
    @Test
    void aDiagonalContactDoesNotJoinTheFill() {
        Set<BlockPos> world = new HashSet<>();
        world.add(p(0, 0, 1));
        world.add(p(0, 1, 2));      // corner/edge contact only, air between
        Set<BlockPos> found = ShipAssembler.flood(Set.of(p(0, 0, 1)), p(0, 0, 0), 16, 256,
                world::contains);
        assertEquals(1, found.size());
    }

    /** One block of air is still a gap, even with the 26 neighbourhood. */
    @Test
    void aOneBlockGapBreaksTheFill() {
        Set<BlockPos> world = new HashSet<>();
        world.add(p(0, 0, 1));
        world.add(p(0, 0, 3));      // two cells away: no contact at all
        Set<BlockPos> found = ShipAssembler.flood(Set.of(p(0, 0, 1)), p(0, 0, 0), 16, 256,
                world::contains);
        assertEquals(1, found.size());
    }

    @Test
    void theRadiusIsRespected() {
        Set<BlockPos> world = box(0, 0, 0, 0, 0, 20);
        Set<BlockPos> found = ShipAssembler.flood(Set.of(p(0, 0, 1)), p(0, 0, 0), 5, 256,
                world::contains);
        assertTrue(found.size() <= 6, "radius 5 keeps the fill within 5 blocks: " + found.size());
        assertTrue(found.contains(p(0, 0, 5)));
        assertFalse(found.contains(p(0, 0, 7)));
    }

    @Test
    void theBlockLimitIsRespected() {
        Set<BlockPos> world = box(0, 0, 0, 0, 0, 50);
        Set<BlockPos> found = ShipAssembler.flood(Set.of(p(0, 0, 1)), p(0, 0, 0), 64, 10,
                world::contains);
        assertEquals(10, found.size());
    }

    @Test
    void anEmptySeedFindsNothing() {
        assertEquals(0, ShipAssembler.flood(Set.of(), p(0, 0, 0), 8, 64, pos -> true).size());
    }

    /**
     * The screenshot case: two piles with a hole between them. The switch in the gap touches both,
     * yet assembling must give two bodies - the switch is not allowed to weld them together.
     */
    @Test
    void twoPilesWithAGapBecomeTwoShips() {
        BlockPos own = p(0, 0, 2);                  // the switch sits in the gap, touching both
        Set<BlockPos> world = box(-3, 0, 2, -1, 1, 4);   // left pile, 3x2x3 = 18
        world.addAll(box(1, 0, 2, 3, 1, 4));             // right pile, one block of air between
        world.add(own);
        Set<BlockPos> found = ShipAssembler.flood(Set.of(p(-1, 0, 2)), own, 16, 256,
                pos -> ShipAssembler.behind(own, Direction.NORTH, pos) && world.contains(pos));
        found.add(own);
        assertEquals(world.size(), found.size(), "the fill does reach both piles");

        List<Set<BlockPos>> parts = ShipAssembler.pieces(found, own, p(0, 0, 3));

        assertEquals(2, parts.size(), "two piles are two ships");
        Set<BlockPos> withSwitch = parts.stream()
                .filter(part -> part.contains(own)).findFirst().orElseThrow();
        assertEquals(19, withSwitch.size(), "the pile the switch touches, plus the switch");
        assertEquals(18, parts.stream()
                .filter(part -> !part.contains(own)).findFirst().orElseThrow().size());
    }

    /**
     * The same two piles, but glued before assembly: Create: Aeronautics glues the build first
     * and the glue is what defines the contraption, so a bonded pair across the gap must come out
     * as one body instead of two.
     */
    @Test
    void glueAcrossTheGapMakesOneShip() {
        BlockPos own = p(0, 0, 2);
        Set<BlockPos> world = box(-3, 0, 2, -1, 1, 4);
        world.addAll(box(1, 0, 2, 3, 1, 4));
        world.add(own);
        Set<BlockPos> found = ShipAssembler.flood(Set.of(p(-1, 0, 2)), own, 16, 256,
                pos -> ShipAssembler.behind(own, Direction.NORTH, pos) && world.contains(pos));
        found.add(own);

        HullGraph.Bond bond = HullGraph.Bond.of(p(-1, 0, 2), p(1, 0, 2));
        assertTrue(bond.distance() <= HullGraph.GLUE_REACH, "a two block jump is within reach");

        assertEquals(2, ShipAssembler.pieces(found, own, p(0, 0, 3)).size(),
                "unglued, the gap still splits the build");
        assertEquals(1, ShipAssembler.pieces(found, own, p(0, 0, 3), List.of(bond)).size(),
                "glue across the gap makes one ship");
    }

    @Test
    void aSinglePileStaysOneShip() {
        BlockPos own = p(0, 0, 0);
        Set<BlockPos> world = box(-1, 0, 1, 1, 1, 3);
        world.add(own);
        Set<BlockPos> found = ShipAssembler.flood(Set.of(p(0, 0, 1)), own, 16, 256,
                pos -> ShipAssembler.behind(own, Direction.NORTH, pos) && world.contains(pos));
        found.add(own);
        assertEquals(1, ShipAssembler.pieces(found, own, p(0, 0, 1)).size());
    }

    @Test
    void aLoneSwitchIsItsOwnShip() {
        BlockPos own = p(0, 0, 0);
        List<Set<BlockPos>> parts = ShipAssembler.pieces(Set.of(own), own, p(0, 0, 1));
        assertEquals(1, parts.size());
        assertEquals(Set.of(own), parts.get(0));
    }

    @Test
    void theFrontFaceIsTheOppositeOfTheBack() {
        assertEquals(Direction.SOUTH, Direction.NORTH.getOpposite());
        // Placement: the clicked face becomes the back, so the lever faces the other way.
        Direction clicked = Direction.UP;
        assertEquals(Direction.DOWN, clicked.getOpposite());
    }
}
