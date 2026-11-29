package com.astranautics.physics;

import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * Generates block-vs-world contacts for a ship.
 *
 * <p>Only voxels on the surface of the structure are tested, and only against
 * blocks whose voxel grid cell actually overlaps the ship voxel, which keeps the
 * detector cheap when a ship is flying.</p>
 *
 * <p>The detector is the second hottest path in the simulation after the OBB test itself, so
 * it keeps every temporary it needs in a per-thread scratch block: the two OBBs, the search
 * bounds, the mutable cell position and the {@link Contact} instances are all reused between
 * calls. It also memoises the world block boxes it reads for the duration of one call - a
 * surface voxel looks at 27 cells each and neighbouring voxels look at the same cells over and
 * over, while the block states cannot change inside a single substep.</p>
 */
public final class CollisionDetector {
    private static final double MARGIN = 0.08D;
    private static final int MAX_CONTACTS = 48;
    /** 2^13 slots comfortably covers the cells of a large hull without ever growing. */
    private static final int CACHE_BITS = 13;

    private static final Comparator<Contact> DEEPEST_FIRST =
            Comparator.comparingDouble((Contact contact) -> contact.penetration).reversed();

    /**
     * Everything the detector would otherwise allocate per voxel.
     *
     * <p>Per thread, because the tests step several bodies concurrently. The block cache is
     * cleared logically with a generation stamp, so a call pays no clearing cost at all.</p>
     */
    private static final class Scratch {
        final Obb voxelObb = new Obb();
        final Obb worldObb = new Obb();
        final Vector3d normal = new Vector3d();
        final double[] penetration = new double[1];
        final Vector3d localCenter = new Vector3d();
        final Vector3d worldCenter = new Vector3d();
        final Vector3d contactPoint = new Vector3d();
        final double[] bounds = new double[6];
        final BlockPos.MutableBlockPos cell = new BlockPos.MutableBlockPos();

        /** Recycled contacts; a call fills these from the front and views the filled range. */
        final List<Contact> pool = new ArrayList<>(MAX_CONTACTS);

        final long[] cacheKeys = new long[1 << CACHE_BITS];
        final int[] cacheStamps = new int[1 << CACHE_BITS];
        @SuppressWarnings("unchecked")
        final List<AABB>[] cacheValues = new List[1 << CACHE_BITS];
        int generation;
    }

    private static final ThreadLocal<Scratch> SCRATCH = ThreadLocal.withInitial(Scratch::new);

    private CollisionDetector() {
    }

    /**
     * Contacts of {@code body} against the world.
     *
     * <p>The returned list and the {@link Contact} instances inside it belong to the calling
     * thread and are recycled by the next {@link #collect} call on that thread. Callers copy
     * them if they need to keep them; the solver consumes them immediately.</p>
     */
    public static List<Contact> collect(BlockCollisionSource source, RigidBody body, VoxelBody voxelBody) {
        Scratch scratch = SCRATCH.get();
        List<Contact> contacts = scratch.pool;
        int count = 0;

        if (++scratch.generation == Integer.MAX_VALUE) {
            Arrays.fill(scratch.cacheStamps, 0);
            scratch.generation = 1;
        }
        int generation = scratch.generation;

        Obb voxelObb = scratch.voxelObb;
        Obb worldObb = scratch.worldObb;
        Vector3d normal = scratch.normal;
        double[] penetration = scratch.penetration;
        Vector3d localCenter = scratch.localCenter;
        Vector3d worldCenter = scratch.worldCenter;
        Vector3d contactPoint = scratch.contactPoint;
        double[] bounds = scratch.bounds;

        for (BlockPos localPos : voxelBody.surfaceVoxels()) {
            AABB box = voxelBody.collisionBox(localPos);
            if (VoxelShapes.isEmpty(box)) {
                // No collision shape (a torch, a flower, ...): it rides along but never hits.
                continue;
            }
            voxelBody.localCenterRelativeToCom(localPos, localCenter);
            // Offset from the voxel centre to the centre of its collision box, so a hull of
            // slabs or stairs rests on the shape it actually has.
            localCenter.x += (box.minX + box.maxX) * 0.5D - 0.5D;
            localCenter.y += (box.minY + box.maxY) * 0.5D - 0.5D;
            localCenter.z += (box.minZ + box.maxZ) * 0.5D - 0.5D;
            body.toWorld(localCenter, worldCenter);
            voxelObb.set(worldCenter, body.getRotationMatrix(),
                    box.getXsize() * 0.5D, box.getYsize() * 0.5D, box.getZsize() * 0.5D);

            voxelObb.boundsInto(bounds);
            int minX = Mth.floor(bounds[0] - MARGIN);
            int minY = Mth.floor(bounds[1] - MARGIN);
            int minZ = Mth.floor(bounds[2] - MARGIN);
            int maxX = Mth.floor(bounds[3] + MARGIN);
            int maxY = Mth.floor(bounds[4] + MARGIN);
            int maxZ = Mth.floor(bounds[5] + MARGIN);

            for (int x = minX; x <= maxX; x++) {
                for (int y = minY; y <= maxY; y++) {
                    for (int z = minZ; z <= maxZ; z++) {
                        List<AABB> worldBoxes = boxesAt(source, scratch, generation, x, y, z);
                        for (int boxIndex = 0, boxCount = worldBoxes.size(); boxIndex < boxCount; boxIndex++) {
                            worldObb.setAabb(worldBoxes.get(boxIndex));
                            if (!Obb.intersect(voxelObb, worldObb, normal, penetration)) {
                                continue;
                            }
                            contactPoint.set(voxelObb.center).add(worldObb.center).mul(0.5D);
                            Contact contact;
                            if (count < contacts.size()) {
                                contact = contacts.get(count);
                            } else {
                                contact = new Contact();
                                contacts.add(contact);
                            }
                            contact.set(contactPoint, normal, penetration[0]);
                            count++;
                        }
                    }
                }
            }
        }

        List<Contact> result = contacts.subList(0, count);
        if (count > MAX_CONTACTS) {
            // Keep the deepest overlaps; the rest would only add solver work. The extra
            // contacts stay in the pool (not in the returned view) so the next call can
            // reuse them instead of allocating them again.
            result.sort(DEEPEST_FIRST);
            return result.subList(0, MAX_CONTACTS);
        }
        return result;
    }

    /**
     * World boxes of the block at the given cell, memoised for the current detector call.
     *
     * <p>Open-addressed by {@link BlockPos#asLong}, stamped with the call generation so the
     * table needs no clearing between calls. A full table simply stops inserting; lookups for
     * the cells already seen keep working.</p>
     */
    private static List<AABB> boxesAt(BlockCollisionSource source, Scratch scratch, int generation,
                                      int x, int y, int z) {
        long key = BlockPos.asLong(x, y, z);
        int mask = scratch.cacheKeys.length - 1;
        int slot = (int) ((key * 0x9E3779B97F4A7C15L) >>> 51) & mask;
        long[] keys = scratch.cacheKeys;
        int[] stamps = scratch.cacheStamps;
        for (int probe = 0; probe <= mask; probe++) {
            if (stamps[slot] != generation) {
                scratch.cell.set(x, y, z);
                List<AABB> boxes = source.collisionBoxesAt(scratch.cell);
                stamps[slot] = generation;
                keys[slot] = key;
                scratch.cacheValues[slot] = boxes;
                return boxes;
            }
            if (keys[slot] == key) {
                return scratch.cacheValues[slot];
            }
            slot = (slot + 1) & mask;
        }
        scratch.cell.set(x, y, z);
        return source.collisionBoxesAt(scratch.cell);
    }
}
