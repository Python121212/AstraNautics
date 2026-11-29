package com.astranautics.physics;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The collision detector reuses every temporary it has - contacts included - so these tests
 * pin down the two things that reuse can break: a recycled contact must look brand new, and
 * the per-call memoisation of world block boxes must never outlive the call.
 */
class CollisionDetectorTest {
    private static final double EPS = 1.0E-9D;

    /** A synthetic world of full blocks; counts how often it is asked for a cell. */
    static final class Blocks implements BlockCollisionSource {
        final Set<BlockPos> solid = new HashSet<>();
        int queries;

        Blocks box(int minX, int maxX, int minY, int maxY, int minZ, int maxZ) {
            for (int x = minX; x <= maxX; x++) {
                for (int y = minY; y <= maxY; y++) {
                    for (int z = minZ; z <= maxZ; z++) {
                        solid.add(new BlockPos(x, y, z));
                    }
                }
            }
            return this;
        }

        @Override
        public List<AABB> collisionBoxesAt(BlockPos pos) {
            queries++;
            return solid.contains(pos) ? List.of(new AABB(pos)) : List.of();
        }
    }

    /** A one-layer plate of full voxels; the centre of mass is a caller-chosen local point. */
    static final class Plate implements VoxelBody {
        private final Set<BlockPos> surface = new HashSet<>();
        private final Vector3d com = new Vector3d();

        Plate(int sizeX, int sizeZ, Vector3d com) {
            this.com.set(com);
            for (int x = 0; x < sizeX; x++) {
                for (int z = 0; z < sizeZ; z++) {
                    surface.add(new BlockPos(x, 0, z));
                }
            }
        }

        @Override
        public Set<BlockPos> surfaceVoxels() {
            return surface;
        }

        @Override
        public Vector3d localCenterRelativeToCom(BlockPos local, Vector3d dest) {
            return dest.set(local.getX() + 0.5D - com.x,
                    local.getY() + 0.5D - com.y,
                    local.getZ() + 0.5D - com.z);
        }
    }

    private static RigidBody bodyAt(double x, double y, double z) {
        RigidBody body = new RigidBody();
        body.position.set(x, y, z);
        return body;
    }

    @Test
    void findsTheBlockUnderACube() {
        Blocks world = new Blocks().box(0, 0, 0, 0, 0, 0);
        RigidBody body = bodyAt(0.5D, 1.4D, 0.5D);

        List<Contact> contacts = CollisionDetector.collect(world, body,
                new Plate(1, 1, new Vector3d(0.5D, 0.5D, 0.5D)));

        assertEquals(1, contacts.size());
        Contact contact = contacts.get(0);
        // The voxel spans y 0.9 .. 1.9, the floor block 0 .. 1.
        assertEquals(0.1D, contact.penetration, 1.0E-6D);
        assertEquals(1.0D, contact.normal.y, 1.0E-6D);
        assertEquals(0.95D, contact.point.y, 1.0E-6D);
    }

    @Test
    void recycledContactsStartClean() {
        Blocks world = new Blocks().box(-1, 2, 0, 0, -1, 2);
        RigidBody body = bodyAt(0.5D, 1.4D, 0.5D);
        Plate plate = new Plate(2, 2, new Vector3d(0.5D, 0.5D, 0.5D));

        List<Contact> first = CollisionDetector.collect(world, body, plate);
        assertFalse(first.isEmpty());
        double[][] geometry = new double[first.size()][5];
        for (int i = 0; i < first.size(); i++) {
            Contact contact = first.get(i);
            geometry[i][0] = contact.point.x;
            geometry[i][1] = contact.point.y;
            geometry[i][2] = contact.point.z;
            geometry[i][3] = contact.normal.y;
            geometry[i][4] = contact.penetration;
        }

        // Dirty them exactly the way a solver step would.
        for (Contact contact : first) {
            contact.normalImpulse = 12.0D;
            contact.tangentImpulse = 7.0D;
            contact.restitutionApplied = true;
            contact.tangent.set(-1.0D, 0.0D, 0.0D);
            contact.tangentInitialised = true;
        }

        List<Contact> second = CollisionDetector.collect(world, body, plate);

        assertEquals(geometry.length, second.size(), "contact count changed between calls");
        for (int i = 0; i < second.size(); i++) {
            Contact contact = second.get(i);
            assertEquals(0.0D, contact.normalImpulse, EPS, "recycled normal impulse");
            assertEquals(0.0D, contact.tangentImpulse, EPS, "recycled friction impulse");
            assertFalse(contact.restitutionApplied, "recycled restitution flag");
            assertFalse(contact.tangentInitialised, "recycled friction direction");
            assertEquals(geometry[i][0], contact.point.x, EPS);
            assertEquals(geometry[i][1], contact.point.y, EPS);
            assertEquals(geometry[i][2], contact.point.z, EPS);
            assertEquals(geometry[i][3], contact.normal.y, EPS);
            assertEquals(geometry[i][4], contact.penetration, EPS);
        }
    }

    @Test
    void blockLookupsAreMemoisedWithinACall() {
        Blocks world = new Blocks().box(-2, 4, 0, 0, -2, 4);
        RigidBody body = bodyAt(0.5D, 1.4D, 0.5D);

        List<Contact> contacts = CollisionDetector.collect(world, body,
                new Plate(3, 3, new Vector3d(0.5D, 0.5D, 0.5D)));

        assertFalse(contacts.isEmpty());
        // Nine voxels scanning 3x3x3 cells each is 243 lookups; the plate only ever touches
        // a few dozen distinct cells, and each of those is read once per call.
        assertTrue(world.queries < 9 * 27, "block boxes were not memoised: " + world.queries);
    }

    @Test
    void memoisationDoesNotSurviveBetweenCalls() {
        Blocks world = new Blocks().box(0, 0, 0, 0, 0, 0);
        RigidBody body = bodyAt(0.5D, 1.4D, 0.5D);
        Plate plate = new Plate(1, 1, new Vector3d(0.5D, 0.5D, 0.5D));

        assertEquals(1, CollisionDetector.collect(world, body, plate).size());

        // The deck grew another block under the cube: the next call has to see it.
        world.box(0, 0, 1, 1, 0, 0);

        assertEquals(2, CollisionDetector.collect(world, body, plate).size());
    }

    @Test
    void keepsOnlyTheDeepestOfManyOverlaps() {
        // A 7x7 plate sunk 0.9 into a two-layer slab: every voxel overlaps two cells, so the
        // raw count (98) is over the 48-contact budget and only the deep ones may survive.
        Blocks world = new Blocks().box(-1, 8, 0, 1, -1, 8);
        RigidBody body = bodyAt(0.0D, 0.9D, 0.0D);

        List<Contact> contacts = CollisionDetector.collect(world, body,
                new Plate(7, 7, new Vector3d(0.0D, 0.0D, 0.0D)));

        assertEquals(48, contacts.size());
        for (Contact contact : contacts) {
            assertTrue(contact.penetration > 0.5D, "kept a shallow contact: " + contact.penetration);
        }
    }
}
