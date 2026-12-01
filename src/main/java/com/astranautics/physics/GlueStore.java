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
 * <p>Create: Aeronautics glues a build <b>before</b> it becomes physical: you select the blocks
 * with Super Glue (or Honey Glue) while they are still ordinary blocks, then pull the lever on a
 * Physics Assembler. This class is that storage. The bonds live per dimension in the level's
 * saved data, survive a server restart, and are read by {@code ShipAssembler} when it decides
 * which blocks belong to one contraption.</p>
 *
 * <p>Applying glue after assembly still works - that is what the hull's own glue set is for, and
 * it is how the original's Honey Glue behaves - but the pre-assembly path is the main one, and
 * the only one that can hold a hull together across a gap in the source blocks.</p>
 *
 * <p>Bonds are left in place when a build is assembled: the blocks are gone from the world while
 * they are physical, and they come back to the same cells when the hull is dissolved, so the glue
 * is still on them afterwards, exactly like the original leaves the glue on the blocks.</p>
 */
public final class GlueStore extends SavedData {
    /** Saved-data file name; the level appends {@code .dat}. */
    private static final String FILE = "astranautics_glue";
    private static final String KEY = "bonds";

    private final Set<HullGraph.Bond> bonds = new LinkedHashSet<>();

    public GlueStore() {
    }

    /** Per-dimension store, created on first use. */
    public static GlueStore get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(GlueStore::load, GlueStore::new, FILE);
    }

    static GlueStore load(CompoundTag tag) {
        GlueStore store = new GlueStore();
        store.bonds.addAll(GlueCodec.decode(tag.getString(KEY)));
        return store;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        tag.putString(KEY, GlueCodec.encode(this.bonds));
        return tag;
    }

    /** Every bond in this dimension. Read-only copy: mutate through {@link #add}/{@link #remove}. */
    public Set<HullGraph.Bond> all() {
        return Set.copyOf(this.bonds);
    }

    public int size() {
        return this.bonds.size();
    }

    public boolean contains(HullGraph.Bond bond) {
        return this.bonds.contains(bond);
    }

    /** @return false when the pair was already glued */
    public boolean add(HullGraph.Bond bond) {
        if (!this.bonds.add(bond)) {
            return false;
        }
        this.setDirty();
        return true;
    }

    public boolean remove(HullGraph.Bond bond) {
        if (!this.bonds.remove(bond)) {
            return false;
        }
        this.setDirty();
        return true;
    }

    /** Removes every bond with one end on {@code cell}; returns how many went. */
    public int removeTouching(BlockPos cell) {
        int removed = 0;
        for (HullGraph.Bond bond : new LinkedHashSet<>(this.bonds)) {
            if (bond.touches(cell) && this.bonds.remove(bond)) {
                removed++;
            }
        }
        if (removed > 0) {
            this.setDirty();
        }
        return removed;
    }

    /** Bonds with both ends in this cell set, i.e. the glue that belongs to one piece. */
    public Set<HullGraph.Bond> within(Collection<BlockPos> cells) {
        return HullGraph.retain(this.bonds, Set.copyOf(cells));
    }

    /** Cells bonded to {@code cell}, either end. Used to let glue bridge a gap during assembly. */
    public Set<BlockPos> partnersOf(BlockPos cell) {
        Set<BlockPos> partners = new LinkedHashSet<>();
        for (HullGraph.Bond bond : this.bonds) {
            BlockPos other = bond.other(cell);
            if (other != null) {
                partners.add(other);
            }
        }
        return partners;
    }

    /** Bonds with at least one end within {@code radius} of {@code center}, for the client marker. */
    public Set<HullGraph.Bond> near(BlockPos center, double radius) {
        double radiusSq = radius * radius;
        Set<HullGraph.Bond> found = new LinkedHashSet<>();
        for (HullGraph.Bond bond : this.bonds) {
            if (bond.a().distSqr(center) <= radiusSq || bond.b().distSqr(center) <= radiusSq) {
                found.add(bond);
            }
        }
        return found;
    }
}
