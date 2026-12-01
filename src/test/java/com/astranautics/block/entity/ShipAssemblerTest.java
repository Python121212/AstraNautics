package com.astranautics.block.entity;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Which blocks a switch takes with it.
 *
 * <p>The rule the player can predict: the lever makes <b>the block behind it</b> physical, and glue
 * is what brings more blocks along - a stroke paints cells, the cells chain to each other, and the
 * chain that reaches the block behind the lever becomes the hull. No glue, one block. Paint,
 * everything painted that connects to the lever.</p>
 *
 * <p>The switch also has a front (the lever face the player looks at) and a back; nothing on the
 * front side joins, and another switch is a boundary.</p>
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

    /** No glue at all: exactly the block behind the lever, plus the switch. */
    @Test
    void noGlueTakesOnlyTheBlockBehindTheLever() {
        BlockPos own = p(0, 0, 0);
        BlockPos back = p(0, 0, 1);
        Set<BlockPos> world = box(-4, -4, 1, 4, 4, 6);   // a whole build behind the switch

        Set<BlockPos> found = ShipAssembler.hullCells(own, back, Set.of(), 256, world::contains);

        assertEquals(2, found.size(), "one block, plus the switch: " + found);
        assertTrue(found.contains(back));
        assertTrue(found.contains(own));
    }

    /** Glue is what makes several blocks one ship. */
    @Test
    void glueBringsThePaintedBuild() {
        BlockPos own = p(0, 0, 0);
        BlockPos back = p(0, 0, 1);
        Set<BlockPos> painted = box(0, 0, 1, 2, 1, 3);
        Set<BlockPos> world = box(0, 0, 1, 2, 1, 3);

        Set<BlockPos> found = ShipAssembler.hullCells(own, back, painted, 256, world::contains);

        assertEquals(painted.size() + 1, found.size(), "every painted cell, plus the switch");
        assertTrue(found.containsAll(painted));
    }

    /** Paint does not leak onto blocks the player did not paint. */
    @Test
    void unpaintedNeighboursStayInTheWorld() {
        BlockPos own = p(0, 0, 0);
        BlockPos back = p(0, 0, 1);
        Set<BlockPos> world = box(0, 0, 1, 3, 0, 3);
        Set<BlockPos> painted = Set.of(back, p(1, 0, 1));

        Set<BlockPos> found = ShipAssembler.hullCells(own, back, painted, 256, world::contains);

        assertTrue(found.contains(p(1, 0, 1)));
        assertFalse(found.contains(p(2, 0, 1)), "an unpainted block of the same build stays put");
        assertFalse(found.contains(p(0, 0, 2)));
    }

    /** The player does not have to paint the block the lever sits on. */
    @Test
    void paintNearTheLeverJoinsWithoutPaintingTheLeverBlock() {
        BlockPos own = p(0, 0, 0);
        BlockPos back = p(0, 0, 1);
        Set<BlockPos> painted = box(0, 0, 2, 1, 1, 3);   // two blocks behind the lever block
        Set<BlockPos> world = box(0, 0, 1, 1, 1, 3);

        Set<BlockPos> found = ShipAssembler.hullCells(own, back, painted, 256, world::contains);

        assertTrue(found.contains(back), "the block behind the lever always joins");
        assertTrue(found.containsAll(painted), "paint within reach of it joins too");
    }

    @Test
    void theBudgetIsRespected() {
        BlockPos own = p(0, 0, 0);
        BlockPos back = p(0, 0, 1);
        Set<BlockPos> painted = box(0, 0, 1, 1, 1, 3);
        Set<BlockPos> found = ShipAssembler.hullCells(own, back, painted, 4, painted::contains);
        assertEquals(4, found.size(), "switch plus three cells");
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
        // joins, the layer in front of the lever does not - even if it was painted.
        Set<BlockPos> world = box(-2, 0, -2, 2, 0, 2);
        BlockPos own = p(0, 0, 0);
        Set<BlockPos> painted = new HashSet<>(world);

        Set<BlockPos> found = ShipAssembler.hullCells(own, p(0, 0, 1), painted, 256,
                pos -> ShipAssembler.behind(own, Direction.NORTH, pos) && world.contains(pos));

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
        Set<BlockPos> painted = new HashSet<>(world);

        Set<BlockPos> found = ShipAssembler.hullCells(own, p(0, 0, 1), painted, 256,
                pos -> ShipAssembler.behind(own, Direction.NORTH, pos) && world.contains(pos)
                        && !pos.equals(foreign));

        assertTrue(found.contains(p(0, 0, 3)), "the block before the other switch is still ours");
        assertFalse(found.contains(foreign), "the other switch is never swallowed");
    }

    @Test
    void theLeverBlockIsTakenEvenIfNothingIsAroundIt() {
        assertEquals(2, ShipAssembler.hullCells(p(0, 0, 0), p(0, 0, 1), Set.of(), 8,
                pos -> false).size(), "the switch, and always the block behind it");
    }

    @Test
    void theFrontFaceIsTheOppositeOfTheBack() {
        assertEquals(Direction.SOUTH, Direction.NORTH.getOpposite());
        // Placement: the clicked face becomes the back, so the lever faces the other way.
        Direction clicked = Direction.UP;
        assertEquals(Direction.DOWN, clicked.getOpposite());
    }
}
