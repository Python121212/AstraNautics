package com.astranautics.client;

import com.astranautics.physics.GlueCodec;
import com.astranautics.physics.HullGraph;

import java.util.Set;

/**
 * The glue that is on ordinary blocks around the player, as the server last sent it.
 *
 * <p>Glue is applied before a build becomes physical, so the marker has to be able to draw bonds
 * that belong to no hull at all. Those live in the server's {@code GlueStore}; this is the copy
 * the client renders, refreshed while the glue item is in hand (the server pushes it once a
 * second and immediately after every change).</p>
 */
public final class ClientGlueData {
    private static Set<HullGraph.Bond> bonds = Set.of();

    private ClientGlueData() {
    }

    /** Called from the sync packet. */
    public static void accept(String payload) {
        bonds = GlueCodec.decode(payload);
    }

    public static Set<HullGraph.Bond> bonds() {
        return bonds;
    }

    /** True when this world cell is one end of a stored bond. */
    public static boolean isBonded(net.minecraft.core.BlockPos cell) {
        for (HullGraph.Bond bond : bonds) {
            if (bond.touches(cell)) {
                return true;
            }
        }
        return false;
    }

    public static void clear() {
        bonds = Set.of();
    }
}
