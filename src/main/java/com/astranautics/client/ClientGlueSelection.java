package com.astranautics.client;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

/**
 * Client-side mirror of the glue item's half-made range, so the marker can show it.
 *
 * <p>The authoritative selection lives on the server (it decides what actually gets glued). This
 * copy exists to draw the start click and the box it would make with the block under the
 * crosshair, which is the whole "you can see what you are about to glue" part of the original.</p>
 */
public final class ClientGlueSelection {
    /** Ticks a start click stays marked; the server forgets it after 200 ticks. */
    private static final int SELECTION_TICKS = 200;

    /** {@code owner} of a start click on ordinary blocks of the world. */
    public static final int WORLD = -1;

    private static int owner = WORLD;
    private static BlockPos first;
    private static long tick;

    private ClientGlueSelection() {
    }

    /**
     * Called on the client for every right-click with glue: a first click starts a range, the
     * second one finishes it.
     *
     * @param targetOwner the hull id, or {@link #WORLD} for an ordinary block
     */
    public static void note(int targetOwner, BlockPos cell) {
        Minecraft minecraft = Minecraft.getInstance();
        long now = minecraft.level == null ? 0L : minecraft.level.getGameTime();
        BlockPos pending = start();
        if (pending != null && owner == targetOwner) {
            // The end click: the range is complete, nothing left to preview.
            clear();
            return;
        }
        owner = targetOwner;
        first = cell.immutable();
        tick = now;
    }

    /** The start block of the half-made range, or {@code null}. */
    public static BlockPos start() {
        if (first == null) {
            return null;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.level.getGameTime() - tick > SELECTION_TICKS) {
            clear();
            return null;
        }
        return first;
    }

    /** The hull the start block belongs to, or {@link #WORLD}. */
    public static int owner() {
        return start() == null ? WORLD : owner;
    }

    /** True when the start block is an ordinary block that is not part of a hull. */
    public static boolean isWorldSelection() {
        return start() != null && owner == WORLD;
    }

    public static void clear() {
        first = null;
        owner = WORLD;
        tick = 0L;
    }
}
