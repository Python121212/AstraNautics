package com.astranautics.physics;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * The glue that is on the world, not on a hull.
 *
 * <p>Super Glue is used on the build <b>before</b> it becomes physical: paint the blocks with the
 * brush, then pull the lever on the Physics Assembler. This class is that paint - a set of cells
 * per dimension, kept in the level's saved data so it survives a restart.</p>
 *
 * <p>What the glue is for, exactly:</p>
 * <ul>
 *   <li><b>what gets assembled</b> - the assembler takes the block behind its lever plus the glued
 *       cells chained to it. No glue means one block;</li>
 *   <li><b>what stays in one piece</b> - once physical, glued cells stick to each other
 *       (see {@link HullGraph#components(Set, Set)}).</li>
 * </ul>
 *
 * <p>Glue painted inside a hull moves to the hull at assembly and comes back to the level when the
 * hull is dissolved, so the paint follows the blocks.</p>
 */
public final class GlueStore extends SavedData {
    /** Saved-data file name; the level appends {@code .dat}. */
    private static final String FILE = "astranautics_glue";
    private static final String KEY = "cells";

    private final Set<BlockPos> cells = new LinkedHashSet<>();

    public GlueStore() {
    }

    /** Per-dimension store, created on first use. */
    public static GlueStore get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(GlueStore::load, GlueStore::new, FILE);
    }

    static GlueStore load(CompoundTag tag) {
        GlueStore store = new GlueStore();
        store.cells.addAll(GlueCodec.decodeCells(tag.getString(KEY)));
        return store;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        tag.putString(KEY, GlueCodec.encodeCells(this.cells));
        return tag;
    }

    /** Every glued cell in this dimension. Read-only copy: mutate through the add/remove calls. */
    public Set<BlockPos> all() {
        return Set.copyOf(this.cells);
    }

    public int size() {
        return this.cells.size();
    }

    public boolean contains(BlockPos cell) {
        return this.cells.contains(cell);
    }

    /** Paints one cell. @return false when it was already glued */
    public boolean add(BlockPos cell) {
        if (!this.cells.add(cell.immutable())) {
            return false;
        }
        this.setDirty();
        return true;
    }

    /** Paints a brush stroke (already expanded to cells). @return how many cells were new */
    public int addAll(Collection<BlockPos> painted) {
        int added = 0;
        for (BlockPos cell : painted) {
            if (this.cells.add(cell.immutable())) {
                added++;
            }
        }
        if (added > 0) {
            this.setDirty();
        }
        return added;
    }

    public boolean remove(BlockPos cell) {
        if (!this.cells.remove(cell)) {
            return false;
        }
        this.setDirty();
        return true;
    }

    /** Removes a brush stroke. @return how many cells went */
    public int removeAll(Collection<BlockPos> painted) {
        int removed = 0;
        for (BlockPos cell : painted) {
            if (this.cells.remove(cell)) {
                removed++;
            }
        }
        if (removed > 0) {
            this.setDirty();
        }
        return removed;
    }

    /** Every glued cell within {@code radius} of {@code center}, for the client marker. */
    public Set<BlockPos> near(BlockPos center, double radius) {
        double radiusSq = radius * radius;
        Set<BlockPos> found = new LinkedHashSet<>();
        for (BlockPos cell : this.cells) {
            if (cell.distSqr(center) <= radiusSq) {
                found.add(cell);
            }
        }
        return found;
    }
}
