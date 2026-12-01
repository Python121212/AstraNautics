package com.astranautics.client;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

/**
 * Client-side mirror of the glue item's "first point" selection, so the marker can draw it.
 *
 * <p>The authoritative selection lives on the server (it decides what actually gets glued).
 * This copy is only what the player sees: the first click stays lit in a stronger yellow until
 * the second click arrives or {@link #SELECTION_TICKS} pass, exactly like the server's window.</p>
 */
public final class ClientGlueHook {
    /** Ticks a first click stays lit; the server forgets it after 200 ticks. */
    private static final int SELECTION_TICKS = 200;

    private static int shipId = -1;
    private static BlockPos cell;
    private static long tick;

    private ClientGlueHook() {
    }

    /** Called from the client branch of {@code PhysicsShip#interact} on every right-click with glue. */
    public static void note(int ship, BlockPos target) {
        Minecraft minecraft = Minecraft.getInstance();
        long now = minecraft.level == null ? 0L : minecraft.level.getGameTime();
        boolean same = shipId == ship && cell != null && cell.equals(target)
                && now - tick <= SELECTION_TICKS;
        if (same) {
            clear();
            return;
        }
        shipId = ship;
        cell = target.immutable();
        tick = now;
    }

    /** The cell waiting for its partner, or {@code null} when nothing is selected. */
    public static BlockPos selectedCell() {
        if (cell == null) {
            return null;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.level.getGameTime() - tick > SELECTION_TICKS) {
            clear();
            return null;
        }
        return cell;
    }

    /** The hull the pending cell belongs to, or {@code -1}. */
    public static int selectedShipId() {
        return selectedCell() == null ? -1 : shipId;
    }

    public static void clear() {
        shipId = -1;
        cell = null;
        tick = 0L;
    }
}
