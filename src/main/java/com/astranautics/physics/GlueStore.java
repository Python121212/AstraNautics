package com.astranautics.physics;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The glue that is on the world, not on a hull.
 *
 * <p>Super Glue is used on the build <b>before</b> it becomes physical: mark a range with two
 * right-clicks, then pull the lever on the Physics Assembler. This class keeps those ranges per
 * dimension in the level's saved data, so they survive a restart.</p>
 *
 * <p>A range is not just a box: it holds the blocks the box actually glued (see
 * {@link GlueRange#resolve}). Everything else reads the flattened cell set - the assembler, the
 * pale yellow marker and the hull glue - while removal works on the range, so one left click takes
 * the whole stroke off again the way the original does.</p>
 */
public final class GlueStore extends SavedData {
    /** Saved-data file name; the level appends {@code .dat}. */
    private static final String FILE = "astranautics_glue";
    private static final String KEY = "ranges";
    /** Old single-key format (v3.30.0), read for saves that were made with it. */
    private static final String LEGACY_KEY = "cells";

    private final List<GlueRange> ranges = new ArrayList<>();

    public GlueStore() {
    }

    /** Per-dimension store, created on first use. */
    public static GlueStore get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(GlueStore::load, GlueStore::new, FILE);
    }

    static GlueStore load(CompoundTag tag) {
        GlueStore store = new GlueStore();
        if (tag.contains(KEY, Tag.TAG_LIST)) {
            ListTag list = tag.getList(KEY, Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                CompoundTag entry = list.getCompound(i);
                BlockPos first = readPos(entry.getCompound("first"));
                BlockPos second = readPos(entry.getCompound("second"));
                Set<BlockPos> cells = GlueCodec.decodeCells(entry.getString("cells"));
                if (first != null && second != null && !cells.isEmpty()) {
                    store.ranges.add(new GlueRange(first, second, cells));
                }
            }
        }
        if (tag.contains(LEGACY_KEY, Tag.TAG_STRING)) {
            // v3.30.0 kept a flat cell list: every cell becomes a one-block range, so a left
            // click still removes it and the marker still shows it.
            for (BlockPos cell : GlueCodec.decodeCells(tag.getString(LEGACY_KEY))) {
                store.ranges.add(GlueRange.single(cell));
            }
        }
        return store;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        ListTag list = new ListTag();
        for (GlueRange range : this.ranges) {
            CompoundTag entry = new CompoundTag();
            entry.put("first", writePos(range.first()));
            entry.put("second", writePos(range.second()));
            entry.putString("cells", GlueCodec.encodeCells(range.cells()));
            list.add(entry);
        }
        tag.put(KEY, list);
        return tag;
    }

    private static CompoundTag writePos(BlockPos pos) {
        CompoundTag out = new CompoundTag();
        out.putInt("x", pos.getX());
        out.putInt("y", pos.getY());
        out.putInt("z", pos.getZ());
        return out;
    }

    private static BlockPos readPos(CompoundTag tag) {
        if (!tag.contains("x")) {
            return null;
        }
        return new BlockPos(tag.getInt("x"), tag.getInt("y"), tag.getInt("z"));
    }

    /** Every glued cell in this dimension. Read-only copy. */
    public Set<BlockPos> all() {
        Set<BlockPos> cells = new LinkedHashSet<>();
        for (GlueRange range : this.ranges) {
            cells.addAll(range.cells());
        }
        return cells;
    }

    /** The ranges themselves, for removal and diagnostics. */
    public List<GlueRange> ranges() {
        return List.copyOf(this.ranges);
    }

    public int rangeCount() {
        return this.ranges.size();
    }

    public int size() {
        return this.all().size();
    }

    public boolean contains(BlockPos cell) {
        for (GlueRange range : this.ranges) {
            if (range.cells().contains(cell)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Adds a marked range. Cells that an older range already glued are not counted twice.
     *
     * @return how many cells this range glued for the first time
     */
    public int addRange(GlueRange range) {
        Set<BlockPos> existing = this.all();
        int added = 0;
        for (BlockPos cell : range.cells()) {
            if (!existing.contains(cell)) {
                added++;
            }
        }
        this.ranges.add(range);
        this.setDirty();
        return added;
    }

    /**
     * Removes every range whose box covers {@code pos} - what a left click with glue does.
     *
     * @return how many cells stopped being glued
     */
    public int removeContaining(BlockPos pos) {
        Set<BlockPos> before = this.all();
        boolean any = this.ranges.removeIf(range -> {
            if (!range.contains(pos)) {
                return false;
            }
            // Only drop the range when this block was actually glued by it: clicking a corner of
            // the box that was air must not wipe a stroke that starts elsewhere.
            return range.cells().contains(pos);
        });
        if (!any) {
            return 0;
        }
        Set<BlockPos> after = this.all();
        before.removeAll(after);
        this.setDirty();
        return before.size();
    }

    /**
     * Removes single cells - what happens when blocks become part of a hull: the glue travels with
     * them instead of staying in the world.
     *
     * @return how many cells were removed
     */
    public int removeCells(java.util.Collection<BlockPos> cells) {
        Set<BlockPos> drop = new LinkedHashSet<>(cells);
        int removed = 0;
        for (int i = this.ranges.size() - 1; i >= 0; i--) {
            GlueRange range = this.ranges.get(i);
            // Build the remainder into a fresh set: removing from the set being walked threw a
            // ConcurrentModificationException, and because the assembler calls this after the hull
            // is spawned, that exception left the ship in place *and* the blocks in the world.
            Set<BlockPos> keep = new LinkedHashSet<>();
            for (BlockPos cell : range.cells()) {
                if (drop.remove(cell)) {
                    removed++;
                } else {
                    keep.add(cell);
                }
            }
            if (keep.size() == range.cells().size()) {
                continue;
            }
            this.ranges.remove(i);
            if (!keep.isEmpty()) {
                this.ranges.add(i, new GlueRange(range.first(), range.second(), keep));
            }
        }
        if (removed > 0) {
            this.setDirty();
        }
        return removed;
    }

    /** True when a range covers this block and glued it. */
    public boolean isGluedAt(BlockPos pos) {
        return this.contains(pos);
    }

    /** Every glued cell within {@code radius} of {@code center}, for the client marker. */
    public Set<BlockPos> near(BlockPos center, double radius) {
        double radiusSq = radius * radius;
        Set<BlockPos> found = new LinkedHashSet<>();
        for (BlockPos cell : this.all()) {
            if (cell.distSqr(center) <= radiusSq) {
                found.add(cell);
            }
        }
        return found;
    }
}
