package com.astranautics.physics;

import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Wire format for glued cells.
 *
 * <p>Glue is a set of cells (the blocks a brush stroke painted), so the format is a plain list:
 * {@code x,y,z;x,y,z;...}. The same string is used for the level's store (a saved-data string),
 * for the hull's synced data (so the client can draw the marker) and for the network packet - one
 * short line, no NBT.</p>
 *
 * <p>Older saves stored <b>pairs</b> ({@code x,y,z:x,y,z;...}). {@link #decodeCells(String)} still
 * understands that: both ends of an old bond become glued cells, which is exactly what the old
 * bond meant.</p>
 */
public final class GlueCodec {
    private GlueCodec() {
    }

    public static String encodeCells(Collection<BlockPos> cells) {
        if (cells.isEmpty()) {
            return "";
        }
        StringBuilder out = new StringBuilder(cells.size() * 8);
        for (BlockPos cell : cells) {
            if (out.length() > 0) {
                out.append(';');
            }
            appendPos(out, cell);
        }
        return out.toString();
    }

    /**
     * Reads both formats: the current cell list, and the old bond pairs (both ends become glued
     * cells).
     */
    public static Set<BlockPos> decodeCells(String text) {
        Set<BlockPos> cells = new LinkedHashSet<>();
        if (text == null || text.isEmpty()) {
            return cells;
        }
        for (String entry : text.split(";")) {
            int colon = entry.indexOf(':');
            if (colon >= 0) {
                // Old pair format: x,y,z:x,y,z
                BlockPos first = parsePos(entry.substring(0, colon));
                BlockPos second = parsePos(entry.substring(colon + 1));
                if (first != null) {
                    cells.add(first);
                }
                if (second != null) {
                    cells.add(second);
                }
                continue;
            }
            BlockPos cell = parsePos(entry);
            if (cell != null) {
                cells.add(cell);
            }
        }
        return cells;
    }

    /** Every cell of a box given by two corners, clamped to {@code maxVolume}. */
    public static List<BlockPos> box(BlockPos first, BlockPos second, int maxVolume) {
        int minX = Math.min(first.getX(), second.getX());
        int minY = Math.min(first.getY(), second.getY());
        int minZ = Math.min(first.getZ(), second.getZ());
        int maxX = Math.max(first.getX(), second.getX());
        int maxY = Math.max(first.getY(), second.getY());
        int maxZ = Math.max(first.getZ(), second.getZ());

        List<BlockPos> cells = new ArrayList<>();
        for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    if (cells.size() >= maxVolume) {
                        return cells;
                    }
                    cells.add(new BlockPos(x, y, z));
                }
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
