package com.astranautics.physics;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.function.Predicate;

/**
 * The area the glue brush paints with one click.
 *
 * <p>Glue is <b>not</b> a "click one block, click another" tool. You click a block and the brush
 * paints the blocks around it, following the shape they form: a stroke over a wall covers that
 * piece of wall, a stroke over a hull covers that corner of the hull. That is what makes gluing a
 * build read as one motion instead of dozens of clicks, and what the original's Super Glue does.</p>
 *
 * <p>The brush grows through <b>shared faces</b> only, so it follows the surface and never jumps
 * across air; it stops after {@link #RADIUS} blocks from the click in every direction and after
 * {@link #MAX_CELLS} cells, so one click is always a patch and not a whole base. Repeated clicks
 * along a build extend the paint, exactly like holding the brush down in the original.</p>
 *
 * <p>The same computation runs on the client, so the outline the player sees before clicking is
 * literally the set of cells the server will paint. That preview is the whole point: no guessing
 * where the glue goes, no second confirming click.</p>
 */
public final class GlueBrush {
    /** How far from the clicked block the brush reaches, in blocks, in every direction. */
    public static final int RADIUS = 3;

    /** Most cells one click can paint, so a stroke over a huge wall stays a stroke. */
    public static final int MAX_CELLS = 96;

    private static final Direction[] NEIGHBOURS = Direction.values();

    private GlueBrush() {
    }

    /**
     * The cells one click paints.
     *
     * @param origin  the clicked block
     * @param face    the clicked face (kept for the caller's semantics and future shaping)
     * @param allowed what may be painted: a real block with a collision shape, inside the hull, ...
     */
    public static Set<BlockPos> patch(BlockPos origin, Direction face, int radius, int maxCells,
                                      Predicate<BlockPos> allowed) {
        Set<BlockPos> cells = new LinkedHashSet<>();
        if (face == null) {
            face = Direction.UP;
        }
        BlockPos start = origin.immutable();
        if (!allowed.test(start)) {
            return cells;
        }

        Set<BlockPos> visited = new LinkedHashSet<>();
        Deque<BlockPos> queue = new ArrayDeque<>();
        visited.add(start);
        queue.add(start);
        while (!queue.isEmpty() && cells.size() < maxCells) {
            BlockPos current = queue.poll();
            cells.add(current);
            for (Direction direction : NEIGHBOURS) {
                if (cells.size() >= maxCells) {
                    break;
                }
                BlockPos next = current.relative(direction);
                if (visited.contains(next)) {
                    continue;
                }
                visited.add(next);
                if (!inReach(next, start, radius) || !allowed.test(next)) {
                    continue;
                }
                queue.add(next);
            }
        }
        return cells;
    }

    /** Inside the cube of side {@code 2r+1} around the click, so a stroke never wanders. */
    private static boolean inReach(BlockPos pos, BlockPos origin, int radius) {
        return Math.abs(pos.getX() - origin.getX()) <= radius
                && Math.abs(pos.getY() - origin.getY()) <= radius
                && Math.abs(pos.getZ() - origin.getZ()) <= radius;
    }
}
