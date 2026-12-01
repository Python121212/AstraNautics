package com.astranautics.client;

import com.astranautics.physics.GlueCodec;

import java.util.Set;

/**
 * The glue that is on ordinary blocks around the player, as the server last sent it.
 *
 * <p>Glue is applied before a build becomes physical, so the marker has to be able to draw bonds
 * cells that belong to no hull at all. Those live in the server's {@code GlueStore}; this is the copy
 * the client renders, refreshed while the glue item is in hand (the server pushes it once a
 * second and immediately after every change).</p>
 */
public final class ClientGlueData {
    private static Set<net.minecraft.core.BlockPos> cells = Set.of();

    private ClientGlueData() {
    }

    /** Called from the sync packet. */
    public static void accept(String payload) {
        cells = GlueCodec.decodeCells(payload);
    }

    public static Set<net.minecraft.core.BlockPos> cells() {
        return cells;
    }

    /** True when this world cell was painted with glue. */
    public static boolean isGlued(net.minecraft.core.BlockPos cell) {
        return cells.contains(cell);
    }

    public static void clear() {
        cells = Set.of();
    }
}
