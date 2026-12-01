package com.astranautics.physics;

import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Wire format for glued pairs, so the client can draw them.
 *
 * <p>The bonds live on the server (they decide how a hull comes apart) and are sent to the
 * clients through synced entity data, because the glue marker is drawn from them. The format is
 * deliberately dumb and short: {@code x,y,z:x,y,z;x,y,z:x,y,z}, one bond per {@code ;}.</p>
 */
public final class GlueCodec {
    private GlueCodec() {
    }

    public static String encode(Collection<HullGraph.Bond> bonds) {
        if (bonds.isEmpty()) {
            return "";
        }
        StringBuilder out = new StringBuilder(bonds.size() * 16);
        for (HullGraph.Bond bond : bonds) {
            if (out.length() > 0) {
                out.append(';');
            }
            appendPos(out, bond.a());
            out.append(':');
            appendPos(out, bond.b());
        }
        return out.toString();
    }

    public static Set<HullGraph.Bond> decode(String text) {
        Set<HullGraph.Bond> bonds = new LinkedHashSet<>();
        if (text == null || text.isEmpty()) {
            return bonds;
        }
        for (String pair : text.split(";")) {
            int colon = pair.indexOf(':');
            if (colon <= 0) {
                continue;
            }
            BlockPos a = parsePos(pair.substring(0, colon));
            BlockPos b = parsePos(pair.substring(colon + 1));
            if (a != null && b != null && !a.equals(b)) {
                bonds.add(HullGraph.Bond.of(a, b));
            }
        }
        return bonds;
    }

    /** Bonded cells of these bonds, both ends, without duplicates. */
    public static List<BlockPos> cells(Collection<HullGraph.Bond> bonds) {
        List<BlockPos> cells = new ArrayList<>();
        Set<BlockPos> seen = new LinkedHashSet<>();
        for (HullGraph.Bond bond : bonds) {
            if (seen.add(bond.a())) {
                cells.add(bond.a());
            }
            if (seen.add(bond.b())) {
                cells.add(bond.b());
            }
        }
        return cells;
    }

    private static void appendPos(StringBuilder out, BlockPos pos) {
        out.append(pos.getX()).append(',').append(pos.getY()).append(',').append(pos.getZ());
    }

    private static BlockPos parsePos(String text) {
        String[] parts = text.split(",");
        if (parts.length != 3) {
            return null;
        }
        try {
            return new BlockPos(Integer.parseInt(parts[0].trim()),
                    Integer.parseInt(parts[1].trim()), Integer.parseInt(parts[2].trim()));
        } catch (NumberFormatException exception) {
            return null;
        }
    }
}
