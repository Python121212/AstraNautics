package com.astranautics.physics;

import com.astranautics.block.AnchorBlock;
import com.astranautics.block.BalloonBlock;
import com.astranautics.block.CogwheelBlock;
import com.astranautics.block.FlywheelBlock;
import com.astranautics.block.HotAirBurnerBlock;
import com.astranautics.block.PropellerBlock;
import com.astranautics.block.SailBlock;
import com.astranautics.block.RotatorBlock;
import com.astranautics.block.ShaftBlock;
import com.astranautics.block.SteamEngineBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.RedStoneWireBlock;
import net.minecraft.world.level.block.RedstoneTorchBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import org.joml.Matrix3d;
import org.joml.Vector3d;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The voxel content of a physics ship, expressed in the ship's local frame.
 *
 * <p>Local coordinates are integer block positions anchored at the minimum corner
 * of the assembled region; the centre of mass is derived from per-block masses.</p>
 */
public final class ShipStructure implements VoxelBody {
    private final Map<BlockPos, BlockState> voxels;
    private final Set<BlockPos> surfaceVoxels;
    /** Per-voxel local collision box, so slabs / stairs / fences collide like they should. */
    private final Map<BlockPos, AABB> collisionBoxes;

    private final Vector3d centerOfMass = new Vector3d();
    private final double mass;
    private final Matrix3d inertiaLocal = new Matrix3d();
    private final AABB localBounds;
    /** Aerodynamics cache: recomputed only when the hull changes, not every tick. */
    private final int balloonCount;
    private final Vector3d balloonCentroid = new Vector3d();
    private final List<ThrustSource> thrusters;
    private final int enclosedVolume;
    /** Air sealed inside the balloon envelopes: the hot air that actually lifts the hull. */
    private final int balloonVolume;
    /** How many sails each powered propeller carries, indexed like {@link #thrusters}. */
    private final int sailTotal;
    /** Drivetrain: engines in the hull and how many flywheels slow their response. */
    private final List<BlockPos> engines;
    private final int flywheels;
    /** Rotator blocks: where they are, which way they turn, and to what angle. */
    private final List<RotatorSource> rotators;
    /** Redstone power inside the hull, cell by cell. Empty when the hull has none. */
    private final Map<BlockPos, Integer> redstone;
    /** Anchor blocks: a non-empty list means "this hull is welded to the world". */
    private final List<BlockPos> anchors;
    /** Hot air burners bolted to the hull, one entry per block. */
    private final List<BlockPos> burners;

    /** A powered propeller: where it sits (local, relative to the centre of mass) and which
     * way it pushes (also local, so the world direction follows the hull's rotation). */
    public static final class ThrustSource {
        public final Vector3d localCenter;
        public final Vector3d localDirection;
        /**
         * Engine cells that drive this propeller through shafts and gears. Empty when the
         * propeller is bolted straight onto the hull with nothing spinning it, in which case
         * it only produces its base thrust.
         */
        public final List<BlockPos> engineCells;
        /** Sail blocks bolted onto this propeller; thrust goes as {@code sails^1.5}. */
        public final int sails;

        public ThrustSource(Vector3d localCenter, Vector3d localDirection, List<BlockPos> engineCells,
                            int sails) {
            this.localCenter = localCenter;
            this.localDirection = localDirection;
            this.engineCells = engineCells;
            this.sails = sails;
        }
    }

    /** A rotator bolted to the hull and the angle its dial is set to. */
    public record RotatorSource(BlockPos cell, Rotators.Mode mode, int targetDegrees) {
    }

    private ShipStructure(Map<BlockPos, BlockState> voxels, double mass,
                          Vector3d centerOfMass, Matrix3d inertiaLocal, AABB localBounds,
                          Set<BlockPos> surfaceVoxels, Map<BlockPos, AABB> collisionBoxes,
                          int balloonCount, Vector3d balloonCentroid, List<ThrustSource> thrusters,
                          int enclosedVolume, int balloonVolume, int sailTotal,
                          List<BlockPos> engines, int flywheels,
                          List<RotatorSource> rotators, Map<BlockPos, Integer> redstone,
                          List<BlockPos> anchors, List<BlockPos> burners) {
        this.voxels = Collections.unmodifiableMap(voxels);
        this.collisionBoxes = Collections.unmodifiableMap(collisionBoxes);
        this.mass = mass;
        this.centerOfMass.set(centerOfMass);
        this.inertiaLocal.set(inertiaLocal);
        this.localBounds = localBounds;
        this.surfaceVoxels = Collections.unmodifiableSet(surfaceVoxels);
        this.balloonCount = balloonCount;
        this.balloonCentroid.set(balloonCentroid);
        this.thrusters = Collections.unmodifiableList(thrusters);
        this.enclosedVolume = enclosedVolume;
        this.balloonVolume = balloonVolume;
        this.sailTotal = sailTotal;
        this.engines = Collections.unmodifiableList(engines);
        this.flywheels = flywheels;
        this.rotators = Collections.unmodifiableList(rotators);
        this.redstone = Collections.unmodifiableMap(redstone);
        this.anchors = Collections.unmodifiableList(anchors);
        this.burners = Collections.unmodifiableList(burners);
    }

    public static ShipStructure of(Map<BlockPos, BlockState> voxels) {
        if (voxels.isEmpty()) {
            throw new IllegalArgumentException("cannot build an empty ship structure");
        }

        double totalMass = 0.0D;
        Vector3d weighted = new Vector3d();
        for (Map.Entry<BlockPos, BlockState> entry : voxels.entrySet()) {
            double blockMass = BlockPhysics.massOf(entry.getValue());
            totalMass += blockMass;
            BlockPos pos = entry.getKey();
            weighted.add((pos.getX() + 0.5D) * blockMass,
                    (pos.getY() + 0.5D) * blockMass,
                    (pos.getZ() + 0.5D) * blockMass);
        }
        Vector3d com = new Vector3d(weighted).div(totalMass);

        Matrix3d inertia = new Matrix3d();
        for (Map.Entry<BlockPos, BlockState> entry : voxels.entrySet()) {
            double blockMass = BlockPhysics.massOf(entry.getValue());
            BlockPos pos = entry.getKey();
            double rx = (pos.getX() + 0.5D) - com.x;
            double ry = (pos.getY() + 0.5D) - com.y;
            double rz = (pos.getZ() + 0.5D) - com.z;

            // Cuboid inertia of a unit cube: m/6 on the diagonal.
            double self = blockMass / 6.0D;
            // Parallel axis theorem: m * (r^2 E - r r^T)
            double r2 = rx * rx + ry * ry + rz * rz;

            inertia.m00 += self + blockMass * (r2 - rx * rx);
            inertia.m11 += self + blockMass * (r2 - ry * ry);
            inertia.m22 += self + blockMass * (r2 - rz * rz);
            inertia.m01 -= blockMass * rx * ry;
            inertia.m10 -= blockMass * rx * ry;
            inertia.m02 -= blockMass * rx * rz;
            inertia.m20 -= blockMass * rx * rz;
            inertia.m12 -= blockMass * ry * rz;
            inertia.m21 -= blockMass * ry * rz;
        }

        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (BlockPos pos : voxels.keySet()) {
            minX = Math.min(minX, pos.getX());
            minY = Math.min(minY, pos.getY());
            minZ = Math.min(minZ, pos.getZ());
            maxX = Math.max(maxX, pos.getX());
            maxY = Math.max(maxY, pos.getY());
            maxZ = Math.max(maxZ, pos.getZ());
        }
        AABB bounds = new AABB(minX, minY, minZ, maxX + 1.0D, maxY + 1.0D, maxZ + 1.0D);

        Set<BlockPos> surface = new LinkedHashSet<>();
        for (BlockPos pos : voxels.keySet()) {
            if (isSurface(voxels, pos)) {
                surface.add(pos);
            }
        }

        // Drivetrain topology (engines / shafts / gears / propellers). Built here, once per
        // hull change, so the physics tick never has to walk it.
        Map<BlockPos, RotationalNetwork.Node> drivetrainNodes = new LinkedHashMap<>();
        for (Map.Entry<BlockPos, BlockState> entry : voxels.entrySet()) {
            RotationalNetwork.Node node = drivetrainNodeOf(entry.getValue());
            if (node.rotatable()) {
                drivetrainNodes.put(entry.getKey(), node);
            }
        }
        RotationalNetwork.Drivetrain drivetrain = RotationalNetwork.resolve(drivetrainNodes);

        Map<BlockPos, HullRedstone.Kind> redstoneKinds = new LinkedHashMap<>();
        List<BlockPos> anchors = new ArrayList<>();
        List<BlockPos> burners = new ArrayList<>();
        List<RotatorSource> rotators = new ArrayList<>();
        for (Map.Entry<BlockPos, BlockState> entry : voxels.entrySet()) {
            BlockPos pos = entry.getKey();
            BlockState state = entry.getValue();
            if (state.getBlock() instanceof AnchorBlock) {
                anchors.add(pos);
            }
            if (state.getBlock() instanceof HotAirBurnerBlock) {
                burners.add(pos);
            }
            HullRedstone.Kind kind = redstoneKindOf(state);
            if (kind != HullRedstone.Kind.OTHER) {
                redstoneKinds.put(pos, kind);
            }
        }
        Map<BlockPos, Integer> redstone = redstoneKinds.isEmpty()
                ? Map.of() : HullRedstone.strengths(redstoneKinds);
        for (Map.Entry<BlockPos, BlockState> entry : voxels.entrySet()) {
            if (entry.getValue().getBlock() instanceof RotatorBlock rotator) {
                rotators.add(new RotatorSource(entry.getKey(), rotator.mode(),
                        RotatorBlock.degrees(entry.getValue())));
            }
        }

        Map<BlockPos, AABB> collisionBoxes = new LinkedHashMap<>();
        int balloonCount = 0;
        Vector3d balloonSum = new Vector3d();
        Set<BlockPos> balloons = new LinkedHashSet<>();
        List<ThrustSource> thrusters = new ArrayList<>();
        int sailTotal = 0;
        for (Map.Entry<BlockPos, BlockState> entry : voxels.entrySet()) {
            BlockPos pos = entry.getKey();
            BlockState state = entry.getValue();
            collisionBoxes.put(pos, VoxelShapes.collisionBox(state));

            double lx = pos.getX() + 0.5D - com.x;
            double ly = pos.getY() + 0.5D - com.y;
            double lz = pos.getZ() + 0.5D - com.z;
            if (state.getBlock() instanceof BalloonBlock) {
                balloonCount++;
                balloonSum.add(lx, ly, lz);
                balloons.add(pos);
            } else if (state.getBlock() instanceof PropellerBlock
                    && state.getValue(PropellerBlock.POWERED)) {
                Direction facing = state.getValue(PropellerBlock.FACING);
                int sails = countSails(pos, voxels);
                sailTotal += sails;
                thrusters.add(new ThrustSource(new Vector3d(lx, ly, lz),
                        new Vector3d(facing.getStepX(), 0.0D, facing.getStepZ()),
                        drivetrain.propellerEngines().getOrDefault(pos, List.of()), sails));
            }
        }
        Vector3d balloonCentroid = balloonCount == 0 ? new Vector3d()
                : new Vector3d(balloonSum).div(balloonCount);

        return new ShipStructure(new LinkedHashMap<>(voxels), totalMass, com, inertia, bounds, surface,
                collisionBoxes, balloonCount, balloonCentroid, thrusters,
                HullVolume.enclosedCells(voxels.keySet()),
                HullVolume.enclosedAirCells(voxels.keySet(), balloons), sailTotal,
                drivetrain.engines(), drivetrain.flywheels(),
                rotators, redstone, anchors, burners);
    }

    /**
     * Sails reachable from a propeller, walking through sail blocks only.
     *
     * <p>They have to touch the propeller and each other to count, so a sail floating two
     * blocks away does nothing, and neither does one hanging off another sail's far side.</p>
     */
    private static int countSails(BlockPos propeller, Map<BlockPos, BlockState> voxels) {
        Set<BlockPos> seen = new LinkedHashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        queue.add(propeller);
        while (!queue.isEmpty() && seen.size() < Propellers.MAX_SAILS) {
            BlockPos current = queue.poll();
            int depth = distance(propeller, current);
            if (depth >= Propellers.SAIL_REACH) {
                continue;
            }
            for (Direction direction : Direction.values()) {
                BlockPos next = current.relative(direction);
                if (seen.contains(next)) {
                    continue;
                }
                BlockState state = voxels.get(next);
                if (state == null || !(state.getBlock() instanceof SailBlock)) {
                    continue;
                }
                if (seen.add(next)) {
                    queue.add(next);
                }
            }
        }
        return seen.size();
    }

    private static int distance(BlockPos a, BlockPos b) {
        return Math.abs(a.getX() - b.getX()) + Math.abs(a.getY() - b.getY()) + Math.abs(a.getZ() - b.getZ());
    }

    /** Which part of the on-hull redstone this state is. */
    private static HullRedstone.Kind redstoneKindOf(BlockState state) {
        if (state.getBlock() instanceof RedstoneTorchBlock) {
            return state.getValue(RedstoneTorchBlock.LIT) ? HullRedstone.Kind.SOURCE : HullRedstone.Kind.OTHER;
        }
        if (state.getBlock() instanceof LeverBlock) {
            return state.getValue(LeverBlock.POWERED) ? HullRedstone.Kind.SOURCE : HullRedstone.Kind.OTHER;
        }
        if (state.getBlock() instanceof RedStoneWireBlock) {
            return HullRedstone.Kind.WIRE;
        }
        // A block of redstone, or anything else that is always a full-strength source.
        return state.is(net.minecraft.world.level.block.Blocks.REDSTONE_BLOCK)
                ? HullRedstone.Kind.SOURCE : HullRedstone.Kind.OTHER;
    }

    /** Which part of the drivetrain (if any) this state is, and along which axis it spins. */
    private static RotationalNetwork.Node drivetrainNodeOf(BlockState state) {
        if (state.getBlock() instanceof SteamEngineBlock) {
            return new RotationalNetwork.Node(RotationalNetwork.Kind.ENGINE, axisIndex(state.getValue(SteamEngineBlock.AXIS)));
        }
        if (state.getBlock() instanceof FlywheelBlock) {
            return new RotationalNetwork.Node(RotationalNetwork.Kind.FLYWHEEL, axisIndex(state.getValue(FlywheelBlock.AXIS)));
        }
        if (state.getBlock() instanceof ShaftBlock) {
            return new RotationalNetwork.Node(RotationalNetwork.Kind.SHAFT, axisIndex(state.getValue(ShaftBlock.AXIS)));
        }
        if (state.getBlock() instanceof CogwheelBlock) {
            return new RotationalNetwork.Node(RotationalNetwork.Kind.GEAR, axisIndex(state.getValue(CogwheelBlock.AXIS)));
        }
        if (state.getBlock() instanceof PropellerBlock) {
            // A propeller's shaft goes in behind it, i.e. along its facing axis.
            return new RotationalNetwork.Node(RotationalNetwork.Kind.PROPELLER,
                    axisIndex(state.getValue(PropellerBlock.FACING).getAxis()));
        }
        return RotationalNetwork.Node.NONE;
    }

    private static int axisIndex(Direction.Axis axis) {
        return axis == Direction.Axis.X ? 0 : (axis == Direction.Axis.Y ? 1 : 2);
    }

    private static boolean isSurface(Map<BlockPos, BlockState> voxels, BlockPos pos) {
        return !voxels.containsKey(pos.above())
                || !voxels.containsKey(pos.below())
                || !voxels.containsKey(pos.north())
                || !voxels.containsKey(pos.south())
                || !voxels.containsKey(pos.east())
                || !voxels.containsKey(pos.west());
    }

    public Map<BlockPos, BlockState> voxels() {
        return voxels;
    }

    @Override
    public Set<BlockPos> surfaceVoxels() {
        return surfaceVoxels;
    }

    /**
     * Collision box of a voxel in the voxel's own coordinates, or {@link VoxelShapes#FULL}
     * for a voxel this structure does not know about.
     */
    @Override
    public AABB collisionBox(BlockPos local) {
        AABB box = this.collisionBoxes.get(local);
        return box == null ? VoxelShapes.FULL : box;
    }

    /** Number of balloon blocks in the hull. */
    public int balloonCount() {
        return this.balloonCount;
    }

    /** Cubic metres of air sealed inside the envelopes: what actually lifts a balloon. */
    public int balloonVolume() {
        return this.balloonVolume;
    }

    /** Sails across every powered propeller, for the status readout. */
    public int sailTotal() {
        return this.sailTotal;
    }

    /** Local (centre of mass relative) centroid of the balloons, where their lift acts. */
    public Vector3d balloonCentroid() {
        return this.balloonCentroid;
    }

    /** Powered propellers only: an idle propeller costs nothing. */
    public List<ThrustSource> thrusters() {
        return this.thrusters;
    }

    /** Engine cells of the hull, in local coordinates. */
    public List<BlockPos> engines() {
        return this.engines;
    }

    /** Anchor blocks on the hull: while there is one, the hull is fixed in the world. */
    public List<BlockPos> anchors() {
        return this.anchors;
    }

    /**
     * True when this cell is powered by redstone that lives on the hull itself - a redstone
     * block or a torch next to it, or a wire running to one.
     */
    public boolean poweredAt(BlockPos cell) {
        return !this.redstone.isEmpty() && HullRedstone.powered(this.redstone, cell);
    }

    /** Hot air burners bolted to the hull. */
    public List<BlockPos> burners() {
        return this.burners;
    }

    /** Redstone strength at a hull cell, 0 to 15, counting power that lives on the hull. */
    public int redstoneAt(BlockPos cell) {
        return this.redstone.isEmpty() ? 0 : HullRedstone.strengthAt(this.redstone, cell);
    }

    /** Rotator blocks of the hull, with the angle each one is set to. */
    public List<RotatorSource> rotators() {
        return this.rotators;
    }

    /** Flywheels on the hull: the more of them, the lazier the engines respond. */
    public int flywheels() {
        return this.flywheels;
    }

    /** Air sealed inside the hull, in blocks - the volume a floating hull displaces. */
    public int enclosedVolume() {
        return this.enclosedVolume;
    }

    public int voxelCount() {
        return this.voxels.size();
    }

    public double getMass() {
        return mass;
    }

    public Vector3d getCenterOfMass() {
        return centerOfMass;
    }

    public Matrix3d getInertiaLocal() {
        return inertiaLocal;
    }

    public AABB getLocalBounds() {
        return localBounds;
    }

    /** Local-space centre of a voxel, relative to the centre of mass. */
    @Override
    public Vector3d localCenterRelativeToCom(BlockPos local, Vector3d dest) {
        return dest.set(local.getX() + 0.5D - centerOfMass.x,
                local.getY() + 0.5D - centerOfMass.y,
                local.getZ() + 0.5D - centerOfMass.z);
    }
}
