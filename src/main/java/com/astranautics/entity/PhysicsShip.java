package com.astranautics.entity;

import com.astranautics.AstraNautics;
import com.astranautics.block.AnchorBlock;
import com.astranautics.block.HookBlock;
import com.astranautics.block.HotAirBurnerBlock;
import com.astranautics.block.PhysicsSwitchBlock;
import com.astranautics.block.PropellerBlock;
import com.astranautics.block.RotatorBlock;
import com.astranautics.block.SteamEngineBlock;
import com.astranautics.config.AstraConfig;
import com.astranautics.item.ModItems;
import com.astranautics.physics.Aerodynamics;
import com.astranautics.physics.ContactCache;
import com.astranautics.physics.EngineFuel;
import com.astranautics.item.BlueprintItem;
import com.astranautics.item.GlueItem;
import com.astranautics.physics.GlueCodec;
import com.astranautics.physics.HotAir;
import com.astranautics.physics.DissolvePlacement;
import com.astranautics.physics.GlueRange;
import com.astranautics.physics.GlueStore;
import com.astranautics.physics.GridAlignment;
import com.astranautics.physics.HullGraph;
import com.astranautics.physics.Rotators;
import com.astranautics.physics.RpmSource;
import com.astranautics.physics.PhysicsParams;
import com.astranautics.physics.PoseSnap;
import com.astranautics.physics.RigidBody;
import com.astranautics.physics.ShipPhysics;
import com.astranautics.physics.ShipStructure;
import com.astranautics.physics.ShipStructureCodec;
import com.astranautics.physics.ShipWorld;
import com.astranautics.physics.VoxelMining;
import com.astranautics.physics.VoxelSpatialIndex;
import com.astranautics.physics.Wings;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.NonNullList;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.entity.IEntityAdditionalSpawnData;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3d;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * A block structure that has been detached from the world and is simulated as a
 * single rigid body.
 *
 * <p>The entity position is the centre of mass; the voxel grid is kept in local
 * coordinates and rendered with the synced orientation.</p>
 */
public class PhysicsShip extends Entity implements IEntityAdditionalSpawnData {
    // The blocks and the glue of a hull used to travel in synced-data strings. Synced strings are
    // capped at 32767 characters, which a big hull exceeds: the entity data could then not be sent
    // at all and the client ended up with an invisible hull it could still collide with. Both now
    // travel in {@link com.astranautics.network.ShipContent}, which has room for any hull.
    private static final EntityDataAccessor<Float> DATA_QX =
            SynchedEntityData.defineId(PhysicsShip.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_QY =
            SynchedEntityData.defineId(PhysicsShip.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_QZ =
            SynchedEntityData.defineId(PhysicsShip.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_QW =
            SynchedEntityData.defineId(PhysicsShip.class, EntityDataSerializers.FLOAT);

    private final RigidBody body = new RigidBody();
    private final ContactCache contactCache = new ContactCache();
    /**
     * How many ticks the encoded structure is re-sent after it changes. Newly tracking
     * clients receive synched entity data on start-tracking anyway, so a handful of ticks
     * is plenty; it used to be 20, which re-encoded every block 20 times per change.
     */
    private static final int STRUCTURE_SYNC_TICKS = 3;
    /** One server tick in seconds, for the rates that are quoted per second. */
    private static final double TICK_SECONDS = 0.05D;

    private ShipStructure structure;
    private boolean structureSyncPending;
    /** Encoded structure, reused while it is unchanged (encoding costs one pass per voxel). */
    @Nullable
    private String structureSync;

    /** How far the last {@link #dissolve} had to turn the hull onto the grid, in degrees. */
    private double lastSnapDegrees;
    /** Set when {@link #structureSync} no longer matches the structure. */
    private boolean structureDirty = true;

    /** Last punch of a player, so a click that becomes a hold can be taken back. */
    @Nullable
    private UUID lastPunchPlayer;
    private long lastPunchTick = Long.MIN_VALUE;
    private final Vector3d lastPunchImpulse = new Vector3d();
    private final Vector3d lastPunchPoint = new Vector3d();
    /** Saved block entity data per local voxel (chest contents, sign text, ...). */
    private final Map<BlockPos, CompoundTag> blockEntities = new LinkedHashMap<>();

    /**
     * Glued cells of this hull (hull-local coordinates). Glue is a set of painted cells: any two
     * of them within {@link HullGraph#GLUE_REACH} hold together, which is what keeps a hull in one
     * piece after the blocks between them are knocked out.
     */
    private final Set<BlockPos> glue = new LinkedHashSet<>();

    /**
     * Set whenever the voxel set changed. The next server tick checks whether the hull is still
     * one connected piece and splits it if not.
     *
     * <p>This is the rule Create: Aeronautics states in one line - "when a contraption is
     * physically split, each half will split into its own Physics Contraption" - and it has to
     * hold for <em>any</em> way the blocks came apart, not just for the mining path that happened
     * to call the split first.</p>
     */
    private boolean splitCheckPending;
    /**
     * Live steam engines of the hull, keyed by local cell. A hull's blocks are not in the
     * world, so engines cannot run as block entities: their throttle, fuel and RPM live here
     * and are mirrored into {@link #blockEntities} for saving.
     */
    private final Map<BlockPos, EngineState> engines = new LinkedHashMap<>();
    /**
     * The hull's rotators, seen as wings. Rebuilt whenever the structure object changes, so
     * the per-tick cost is a walk over the surfaces that are already there.
     */
    private final List<Wings.Surface> wings = new ArrayList<>();
    @Nullable
    private ShipStructure wingStructure;
    /** Steering keys from the rider, and how many ticks the last packet still counts for. */
    private int controlBits;
    private int controlTicks;
    /** Degrees of dial turn collected from the keys, not yet worth a 15 degree step. */
    private double yawSteer;
    private double pitchSteer;
    /** Tick the rider sat down on, so a sneak-to-mount is not read as sneak-to-leave. */
    private int mountedTick = Integer.MIN_VALUE / 2;
    /** Advances every engine towards its throttle setting once per tick. */
    private final RpmSource rpmSource = cell -> {
        EngineState state = this.engines.get(cell);
        return state == null ? 0.0D : state.rpm;
    };
    /** Remaining ticks during which the structure is (re)sent, so late tracking still receives it. */
    private int structureSyncTicks;
    /**
     * Client only: the structure just changed, so the centre of mass moved and the entity's own
     * position moved with it. The render origin has to snap, or the hull slides for a tick.
     */
    private boolean structureSnapPending;
    /**
     * Half extents of the world-space bounding box, derived from the structure and rotation.
     * Created lazily: {@code Entity}'s constructor calls {@code setPos -> makeBoundingBox}
     * before subclass field initialisers run, so a plain initialiser would be null there.
     */
    @Nullable
    private Vector3d halfExtents;
    @Nullable
    private VoxelSpatialIndex spatialIndex;
    /**
     * Pose the index was built for. Rebuilding it costs one object per surface voxel, so it
     * is only redone when the hull actually moved: a ship that is asleep (or a client-side
     * ship that is not moving) reuses the index for as long as its pose is unchanged.
     */
    private final Vector3d indexPosition = new Vector3d();
    private final Quaterniond indexOrientation = new Quaterniond();
    /** Set when the voxel content changed, which invalidates the index regardless of pose. */
    private boolean indexStale = true;
    /** True when the last refresh found the pose unchanged (the index is still current). */
    private boolean poseSettled;

    /**
     * Welded to the world by an {@link AnchorBlock}: the pose is captured and restored every
     * tick, so gravity, collisions and shoves cannot move it. Rotators still may, because they
     * are an explicit command from the player.
     */
    private boolean anchored;
    private final Vector3d anchorPosition = new Vector3d();
    private final Quaterniond anchorOrientation = new Quaterniond();
    /** The player currently carrying this hull by a hook block, if any. */
    @Nullable
    private UUID carriedBy;
    /** Scratch vector for the carry spring (no allocation per tick). */
    private final Vector3d carryTarget = new Vector3d();
    private final Vector3d carryDelta = new Vector3d();

    // Sleeping (perf): a settled ship skips the solver until something wakes it.
    private boolean sleeping;
    /** Moving average of how long this hull's own tick costs, in milliseconds. */
    private double tickCostMs;
    private int sleepTicks;

    // Client-side interpolation of the orientation
    private final Quaterniond currentClientOrientation = new Quaterniond();
    private final Quaterniond previousClientOrientation = new Quaterniond();
    private boolean clientOrientationKnown;

    public PhysicsShip(EntityType<?> type, Level level) {
        super(type, level);
        this.noCulling = true;
        ShipWorld.add(this);
    }

    @Override
    protected void defineSynchedData() {
        this.entityData.define(DATA_QX, 0.0F);
        this.entityData.define(DATA_QY, 0.0F);
        this.entityData.define(DATA_QZ, 0.0F);
        this.entityData.define(DATA_QW, 1.0F);
    }

    /** A copy of the block entity contents this hull carries (chests, signs, machines). */
    public Map<BlockPos, CompoundTag> blockEntityData() {
        Map<BlockPos, CompoundTag> copy = new LinkedHashMap<>();
        for (Map.Entry<BlockPos, CompoundTag> entry : this.blockEntities.entrySet()) {
            copy.put(entry.getKey(), entry.getValue().copy());
        }
        return copy;
    }

    /** Server-side: remember the block entity contents that travel with the hull. */
    public void setBlockEntityData(Map<BlockPos, CompoundTag> data) {
        this.blockEntities.clear();
        this.blockEntities.putAll(data);
        this.engines.clear();
        this.syncEngines();
    }

    /** Server-side: turn the structure into a dynamic rigid body at {@code worldCenterOfMass}. */
    public void initialise(ShipStructure structure, Vector3d worldCenterOfMass) {
        this.structure = structure;
        this.body.setMassProperties(structure.getMass(), structure.getInertiaLocal());
        this.body.position.set(worldCenterOfMass);
        this.body.orientation.identity();
        this.body.updateRotationMatrix();
        this.body.setKinematic(false);
        this.setPos(worldCenterOfMass.x, worldCenterOfMass.y, worldCenterOfMass.z);
        this.structureSyncPending = true;
        this.structureSyncTicks = STRUCTURE_SYNC_TICKS;
        this.structureDirty = true;
        this.indexStale = true;
        this.syncEngines();
        this.wake();
        this.pushOrientation();
        this.updateBoundingExtents();
    }

    @Nullable
    public ShipStructure getStructure() {
        return this.structure;
    }

    public RigidBody getBody() {
        return body;
    }

    public boolean isSleeping() {
        return sleeping;
    }

    /** Moving average of the time this hull's tick costs, in milliseconds. */
    public double getTickCostMs() {
        return this.tickCostMs;
    }

    /** Blocks in this hull (0 when it has no structure). */
    public int getBlockCount() {
        return this.structure == null ? 0 : this.structure.voxels().size();
    }

    public void wake() {
        this.sleeping = false;
        this.sleepTicks = 0;
    }

    /** Never null, even while the super constructor is still running. */
    private Vector3d extents() {
        Vector3d current = this.halfExtents;
        if (current == null) {
            current = new Vector3d(0.5D, 0.5D, 0.5D);
            this.halfExtents = current;
        }
        return current;
    }

    @Override
    public EntityDimensions getDimensions(Pose pose) {
        Vector3d half = extents();
        float width = (float) Math.max(0.5D, Math.max(half.x, half.z) * 2.0D);
        float height = (float) Math.max(0.5D, half.y * 2.0D);
        return EntityDimensions.scalable(width, height);
    }

    @Override
    protected AABB makeBoundingBox() {
        Vector3d half = extents();
        return new AABB(getX() - half.x, getY() - half.y, getZ() - half.z,
                getX() + half.x, getY() + half.y, getZ() + half.z);
    }

    /**
     * Recomputes the axis-aligned world extents of the rotated structure so that
     * culling, entity collisions and the ship-vs-ship broad phase all see the real
     * size of the ship instead of a 1x1x1 box.
     */
    private void updateBoundingExtents() {
        Vector3d half = extents();
        ShipStructure current = this.structure;
        if (current == null) {
            half.set(0.5D, 0.5D, 0.5D);
            this.setBoundingBox(makeBoundingBox());
            return;
        }

        AABB local = current.getLocalBounds();
        Vector3d com = current.getCenterOfMass();
        double hx = Math.max(Math.abs(local.minX - com.x), Math.abs(local.maxX - com.x));
        double hy = Math.max(Math.abs(local.minY - com.y), Math.abs(local.maxY - com.y));
        double hz = Math.max(Math.abs(local.minZ - com.z), Math.abs(local.maxZ - com.z));

        Matrix3d rotation = this.body.getRotationMatrix();
        half.set(
                Math.abs(rotation.m00) * hx + Math.abs(rotation.m01) * hy + Math.abs(rotation.m02) * hz,
                Math.abs(rotation.m10) * hx + Math.abs(rotation.m11) * hy + Math.abs(rotation.m12) * hz,
                Math.abs(rotation.m20) * hx + Math.abs(rotation.m21) * hy + Math.abs(rotation.m22) * hz);
        this.setBoundingBox(makeBoundingBox());
    }

    // The structure is part of the spawn packet, so a player who starts tracking an
    // already assembled ship still sees its blocks (previously the ship was invisible
    // until the entity was recreated).
    @Override
    public void writeSpawnData(FriendlyByteBuf buffer) {
        buffer.writeUtf(this.structure == null ? "" : ShipStructureCodec.encode(this.structure), 1 << 21);
        buffer.writeUtf(GlueCodec.encodeCells(this.glue), 1 << 21);
    }

    @Override
    public void readSpawnData(FriendlyByteBuf buffer) {
        this.applyContent(buffer.readUtf(1 << 21), buffer.readUtf(1 << 21));
        if (this.level().isClientSide) {
            // The spawn packet already put the entity at its centre of mass; without this the
            // first frames interpolate from (0, 0, 0) and the hull is drawn at the world origin.
            this.xo = this.getX();
            this.yo = this.getY();
            this.zo = this.getZ();
        }
    }

    /**
     * Client side: replaces the hull's blocks and glue with what the server sent.
     *
     * <p>Called from the spawn data and from {@link com.astranautics.network.ShipContent}, so a
     * hull always has its blocks on the client, however big it is.</p>
     */
    public void applyContent(@Nullable String structureData, @Nullable String glueData) {
        if (structureData != null && !structureData.isEmpty()) {
            ShipStructure decoded = ShipStructureCodec.decode(structureData);
            if (decoded != null) {
                this.structure = decoded;
            }
        }
        this.glue.clear();
        if (glueData != null && !glueData.isEmpty()) {
            this.glue.addAll(GlueCodec.decodeCells(glueData));
        }
        this.indexStale = true;
        this.updateBoundingExtents();
        // Adding or removing a block moves the hull's centre of mass, and the entity position is
        // the centre of mass: without snapping the interpolated origin the whole ship is drawn
        // sliding from the old position for a tick, which reads as "the hull moved".
        this.structureSnapPending = true;
    }

    /**
     * Rebuilds the broad-phase index used by collisions and rendering, but only when the
     * hull's pose or content actually changed since it was built.
     */
    public void refreshSpatialIndex() {
        ShipStructure current = getStructure();
        if (current == null) {
            this.spatialIndex = null;
            this.indexStale = true;
            this.poseSettled = false;
            return;
        }
        if (!this.indexStale && this.spatialIndex != null && samePoseAsIndex()) {
            this.poseSettled = true;
            return;
        }
        this.spatialIndex = VoxelSpatialIndex.build(this.body, current);
        this.indexPosition.set(this.body.position);
        this.indexOrientation.set(this.body.orientation);
        this.indexStale = false;
        this.poseSettled = false;
    }

    private boolean samePoseAsIndex() {
        if (this.indexPosition.distanceSquared(this.body.position) > 1.0E-10D) {
            return false;
        }
        Quaterniond q = this.body.orientation;
        Quaterniond built = this.indexOrientation;
        double dot = q.x * built.x + q.y * built.y + q.z * built.z + q.w * built.w;
        return Math.abs(dot) > 0.9999999D;
    }

    /** True when the hull has not moved since the collision index was last built. */
    public boolean isPoseSettled() {
        return this.poseSettled;
    }

    @Nullable
    public VoxelSpatialIndex getSpatialIndex() {
        refreshSpatialIndex();
        return this.spatialIndex;
    }

    public Quaterniond getRenderOrientation(float partialTick) {
        if (!clientOrientationKnown) {
            return new Quaterniond(readSyncedOrientation());
        }
        return new Quaterniond(previousClientOrientation)
                .slerp(currentClientOrientation, Math.max(0.0F, Math.min(1.0F, partialTick)));
    }

    private Quaterniond readSyncedOrientation() {
        return new Quaterniond(
                this.entityData.get(DATA_QX),
                this.entityData.get(DATA_QY),
                this.entityData.get(DATA_QZ),
                this.entityData.get(DATA_QW));
    }

    private void pushOrientation() {
        this.entityData.set(DATA_QX, (float) body.orientation.x);
        this.entityData.set(DATA_QY, (float) body.orientation.y);
        this.entityData.set(DATA_QZ, (float) body.orientation.z);
        this.entityData.set(DATA_QW, (float) body.orientation.w);
    }

    @Override
    public void tick() {
        super.tick();

        if (this.level().isClientSide) {
            if (this.structureSnapPending) {
                this.structureSnapPending = false;
                // Snap the values the renderer interpolates from, so the blocks of the new
                // structure are drawn exactly where the server put them.
                this.xo = this.getX();
                this.yo = this.getY();
                this.zo = this.getZ();
            }
            this.previousClientOrientation.set(this.currentClientOrientation);
            this.currentClientOrientation.set(readSyncedOrientation());
            this.clientOrientationKnown = true;

            // Mirror the synced pose into the local body so the bounding box, the voxel
            // index and the client-side entity collision all use the real transform.
            this.body.position.set(this.getX(), this.getY(), this.getZ());
            this.body.orientation.set(this.currentClientOrientation);
            this.body.updateRotationMatrix();
            this.updateBoundingExtents();

            // The local player is resolved by ClientShipCollision at the END of the client
            // tick (after the player ticked), not here: entity tick order is by id, and a
            // correction that runs before the player's own gravity makes them sink and snap
            // back every tick.
            return;
        }

        this.tickServer((ServerLevel) this.level());
    }

    private void tickServer(ServerLevel level) {
        // A hull is one body only while its blocks are one connected piece. Any change to the
        // voxel set schedules this check, so a cut made by something other than the mining path
        // still splits the hull on the next tick.
        if (this.splitCheckPending) {
            this.splitCheckPending = false;
            this.splitIfDisconnected(level);
        }
        long started = System.nanoTime();
        try {
            this.tickServerUnsafe(level);
        } catch (Exception exception) {
            // A physics bug must never take the whole world down: park the ship by
            // putting its blocks back and removing the entity.
            AstraNautics.LOGGER.error("[astranautics] physics tick failed for the ship at {}, dissolving it",
                    this.blockPosition(), exception);
            try {
                this.dissolve(level);
            } catch (Exception nested) {
                AstraNautics.LOGGER.error("[astranautics] dissolving the broken ship failed too", nested);
                this.discard();
            }
        } finally {
            double millis = (System.nanoTime() - started) * 1.0E-6D;
            this.tickCostMs = this.tickCostMs == 0.0D ? millis : this.tickCostMs * 0.95D + millis * 0.05D;
        }
    }

    private void tickServerUnsafe(ServerLevel level) {
        if (this.structure == null) {
            return;
        }

        if (this.structureSyncPending || this.structureSyncTicks > 0) {
            this.sendContent();
            this.structureSyncPending = false;
            if (this.structureSyncTicks > 0) {
                this.structureSyncTicks--;
            }
        }

        this.tickEngines(level);
        this.tickControl(level);
        this.positionRiders();
        this.tickRotators(level);

        // Being carried: the hook sets the velocity, and everything below still runs, so the
        // hull collides with the world instead of floating through it.
        boolean carried = this.tickCarried(level);
        // Heat the envelopes before anything asks how much lift there is, so a burner that was
        // just powered can wake a sleeping hull.
        this.tickHotAir(level);

        if (!carried && this.anchored) {
            // Welded to the world: no gravity, no sliding, no being shoved. The pose is the one
            // captured when the hull was linked; a rotator may have turned it since, so that is
            // folded back into the anchor before it is restored.
            this.anchorOrientation.set(this.body.orientation);
            this.body.position.set(this.anchorPosition);
            this.body.orientation.set(this.anchorOrientation);
            this.body.linearVelocity.zero();
            this.body.angularVelocity.zero();
            this.body.updateRotationMatrix();
            this.setPos(this.body.position.x, this.body.position.y, this.body.position.z);
            this.pushOrientation();
            this.updateBoundingExtents();
            this.indexStale = true;
            return;
        }

        if (!carried && this.sleeping) {
            if (this.enginesRunning()) {
                this.wake();
            } else if (Aerodynamics.liftsItself(this.body, this.structure, this.hotAir)) {
                // Balloons hold up more than the hull weighs, so it must not stay frozen in
                // place just because it happened to settle there.
                this.wake();
            } else {
                return;
            }
        }

        PhysicsParams params = PhysicsParams.fromConfig();

        if (!carried) {
            // Lift, thrust, buoyancy and drag for this tick. Applied as impulses here, once,
            // so the substepped solver below sees them exactly once instead of per substep.
            Aerodynamics.apply(level, this.body, this.structure, params, this.rpmSource, this.hotAir);
            // Rotators are wings: air over the hull lifts it and turns it towards the angle
            // each dial asks for.
            Wings.apply(this.body, this.wings(), Aerodynamics.airPressure(this.body.position.y));
        }

        // Adaptive substepping: fast ships get more substeps so they cannot tunnel
        // through the world between two collision checks.
        double speed = Math.max(this.body.linearVelocity.length(),
                this.body.angularVelocity.length() * 4.0D);
        int substeps = Math.max(AstraConfig.SUBSTEPS.get(),
                Math.min(16, (int) Math.ceil(speed * (1.0D / 20.0D) / 0.4D)));
        double h = (1.0D / 20.0D) / substeps;

        for (int i = 0; i < substeps; i++) {
            ShipPhysics.step(level, this.body, this.structure, h, params, this.contactCache);
        }

        this.setPos(body.position.x, body.position.y, body.position.z);
        this.pushOrientation();
        this.updateBoundingExtents();
        if (!carried) {
            this.updateSleepState();
        }

        if (body.position.y < level.getMinBuildHeight() - 48.0D) {
            dissolve(level);
        }
    }

    private void updateSleepState() {
        if (this.enginesRunning()) {
            this.sleepTicks = 0;
            return;
        }
        double linear = this.body.linearVelocity.length();
        double angular = this.body.angularVelocity.length();
        boolean slow = linear < AstraConfig.SLEEP_LINEAR_THRESHOLD.get()
                && angular < AstraConfig.SLEEP_ANGULAR_THRESHOLD.get();

        if (!slow) {
            this.sleepTicks = 0;
            return;
        }

        this.sleepTicks++;
        if (this.sleepTicks >= AstraConfig.SLEEP_TICKS.get()) {
            this.sleeping = true;
            this.body.linearVelocity.zero();
            this.body.angularVelocity.zero();
            this.contactCache.clear();
        }
    }

    /**
     * What happened when the blocks were asked to go back into the world.
     *
     * <p>Disassembly no longer fails on a tilted hull: it is turned to the nearest quarter turn
     * and put back ({@link #RESTORED_ROTATED}). {@link #MISALIGNED} is kept only so old callers
     * still compile; nothing returns it any more.</p>
     */
    public enum Restore {
        /** The blocks are back in the world and the entity is gone. */
        RESTORED,
        /** Restored, but the hull was tilted and had to be turned onto the grid first. */
        RESTORED_ROTATED,
        /** There was nothing to put back. */
        NOTHING,
        /** No longer returned: disassembly is never refused for being off the grid. */
        @Deprecated
        MISALIGNED
    }

    /** How far the hull had to be turned to land on the grid, in degrees (0 when it was square). */
    public double lastSnapDegrees() {
        return this.lastSnapDegrees;
    }


    /**
     * True when this hull can be lined up with the block grid again.
     *
     * <p>The original tries to align a contraption on disassembly and <b>fails, leaving it
     * physical</b>, when it cannot. The two questions are in {@link GridAlignment}: is the
     * orientation a quarter turn, and does every block centre land on a grid cell centre.</p>
     */
    public boolean canRestoreToGrid() {
        ShipStructure current = this.structure;
        if (current == null) {
            return true;
        }
        Matrix3d rotation = new Matrix3d(this.body.getRotationMatrix());
        if (!GridAlignment.rotationIsSquare(rotation)) {
            return false;
        }

        Vector3d local = new Vector3d();
        Vector3d world = new Vector3d();
        for (BlockPos cell : current.voxels().keySet()) {
            current.localCenterRelativeToCom(cell, local);
            rotation.transform(local, world);
            world.add(this.body.position);
            if (!GridAlignment.onGridCentre(world.x)
                    || !GridAlignment.onGridCentre(world.y)
                    || !GridAlignment.onGridCentre(world.z)) {
                return false;
            }
        }
        return true;
    }

    private static BlockPos minCorner(Collection<BlockPos> cells) {
        int x = Integer.MAX_VALUE;
        int y = Integer.MAX_VALUE;
        int z = Integer.MAX_VALUE;
        for (BlockPos cell : cells) {
            x = Math.min(x, cell.getX());
            y = Math.min(y, cell.getY());
            z = Math.min(z, cell.getZ());
        }
        return new BlockPos(x, y, z);
    }

    private static BlockPos maxCorner(Collection<BlockPos> cells) {
        int x = Integer.MIN_VALUE;
        int y = Integer.MIN_VALUE;
        int z = Integer.MIN_VALUE;
        for (BlockPos cell : cells) {
            x = Math.max(x, cell.getX());
            y = Math.max(y, cell.getY());
            z = Math.max(z, cell.getZ());
        }
        return new BlockPos(x, y, z);
    }

    /**
     * Disassembly: put the blocks back. The hull no longer has to be square to the grid to come
     * apart - a ship lying on its side or upside down is turned to the nearest quarter turn first,
     * which keeps its shape (see {@link PoseSnap}).
     *
     * @param requireAlignment kept for the callers that used to need it (a player-initiated
     *                         disassembly used to be refused when the hull was tilted); every path
     *                         now restores, so this only decides how loudly it is reported
     */
    public Restore restore(ServerLevel level, boolean requireAlignment) {
        if (this.structure == null) {
            this.discard();
            return Restore.NOTHING;
        }
        boolean turned = this.dissolve(level);
        return turned ? Restore.RESTORED_ROTATED : Restore.RESTORED;
    }

    /**
     * Puts every block back into the world and removes the entity.
     *
     * @return true when the hull had to be turned to a quarter turn first (it was not square to
     *         the grid), false when it was put back exactly as it stood
     */
    public boolean dissolve(ServerLevel level) {
        this.flushEngines();
        boolean turned = false;
        if (this.structure != null) {
            Matrix3d rotation = new Matrix3d(this.body.getRotationMatrix());
            Vector3d position = new Vector3d(this.body.position);
            if (!GridAlignment.rotationIsSquare(rotation)) {
                // Turning beats refusing: rounding each block on its own would stack neighbours
                // into one cell, and refusing leaves the player with a ship they can never park.
                // A quarter turn maps one cell onto one cell, so the shape survives - and the
                // hull is only moved by less than a block to line the cell centres up.
                Matrix3d squared = PoseSnap.nearestSquare(rotation);
                this.lastSnapDegrees = PoseSnap.angleDegrees(rotation, squared);
                position = PoseSnap.snapPosition(squared, this.structure.getCenterOfMass(), position);
                rotation = squared;
                turned = true;
                AstraNautics.LOGGER.info("[astranautics] hull {} was not square to the grid: turned "
                        + "{} degrees and put its blocks back one per cell", this.getId(),
                        Math.round(this.lastSnapDegrees));
            }
            Vector3d local = new Vector3d();
            Vector3d world = new Vector3d();
            // Where each cell actually lands, so the glue can go back on the blocks.
            Map<BlockPos, BlockPos> placement = new LinkedHashMap<>();

            // The whole shape goes back, not "whatever fits": if the cells it would land in are
            // taken (grass, flowers, snow, a rail, another build), the structure is lifted until
            // it fits, so it ends up standing in the air just above instead of flattening them.
            for (BlockPos cell : this.structure.voxels().keySet()) {
                this.structure.localCenterRelativeToCom(cell, local);
                rotation.transform(local, world);
                world.add(this.body.position);
                placement.put(cell, BlockPos.containing(world.x, world.y, world.z));
            }
            int lift = DissolvePlacement.lift(placement.values(),
                    at -> DissolvePlacement.clear(level.getBlockState(at)));
            if (lift < 0) {
                // Under a roof, inside a hill: keep looking upwards rather than leaving half the
                // build behind. The shape matters more than staying low.
                lift = DissolvePlacement.liftTo(placement.values(),
                        at -> DissolvePlacement.clear(level.getBlockState(at)),
                        DissolvePlacement.MAX_LIFT_FAR);
            }
            if (lift > 0) {
                int raise = lift;
                placement.replaceAll((cell, target) -> target.above(raise));
                AstraNautics.LOGGER.info("[astranautics] hull {} restored {} blocks higher to keep "
                        + "what was underneath", this.getId(), raise);
            } else if (lift < 0) {
                // Nowhere to put all of it: place what fits and drop the rest, as before.
                AstraNautics.LOGGER.info("[astranautics] hull {} has no clear spot within {} blocks; "
                        + "restoring what fits", this.getId(), DissolvePlacement.MAX_LIFT_FAR);
            }

            for (Map.Entry<BlockPos, BlockState> entry : this.structure.voxels().entrySet()) {
                BlockPos target = placement.get(entry.getKey());
                BlockState state = entry.getValue();
                CompoundTag storedData = this.blockEntities.get(entry.getKey());
                if (state.getBlock() instanceof HookBlock) {
                    state = state.setValue(HookBlock.ENGAGED, false);
                }
                if (state.getBlock() instanceof AnchorBlock) {
                    state = state.setValue(AnchorBlock.LINKED, false);
                }
                if (state.getBlock() instanceof RotatorBlock) {
                    state = state.setValue(RotatorBlock.POWERED, false);
                }
                if (state.getBlock() instanceof SteamEngineBlock) {
                    // No fire in a stowed engine.
                    state = state.setValue(SteamEngineBlock.LIT, false);
                }
                if (state.getBlock() instanceof PhysicsSwitchBlock) {
                    // The hull carried the switch in its ON position: put it back OFF so it
                    // is ready to be switched on again.
                    state = state.setValue(PhysicsSwitchBlock.ENABLED, false);
                }
                if (level.isEmptyBlock(target) || level.getBlockState(target).canBeReplaced()) {
                    level.setBlock(target, state, 3);
                    if (storedData != null) {
                        BlockEntity restored = level.getBlockEntity(target);
                        if (restored != null) {
                            restored.load(storedData.copy());
                            restored.setChanged();
                        }
                    }
                } else {
                    Block.popResource(level, target, new ItemStack(state.getBlock()));
                }
            }

            // The glue this hull carried goes back onto the blocks it just put down, so a build
            // that was glued before assembly is still glued after disassembly (and the marker
            // shows it again at the right place).
            GlueStore store = GlueStore.get(level);
            Set<BlockPos> gluedBlocks = new LinkedHashSet<>();
            for (BlockPos cell : this.glue) {
                BlockPos placed = placement.get(cell);
                if (placed != null) {
                    gluedBlocks.add(placed);
                }
            }
            if (!gluedBlocks.isEmpty()) {
                // One range around everything the hull had glued: the loops, planks and struts of
                // one build, still one marked area after it comes apart.
                store.addRange(new GlueRange(minCorner(gluedBlocks), maxCorner(gluedBlocks),
                        gluedBlocks));
            }
            this.glue.clear();
            this.structure = null;
        }
        this.discard();
        return turned;
    }

    @Override
    public void remove(RemovalReason reason) {
        super.remove(reason);
        ShipWorld.remove(this);
        this.contactCache.clear();
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        if (tag.contains("Structure", Tag.TAG_STRING)) {
            ShipStructure loaded = ShipStructureCodec.decode(tag.getString("Structure"));
            if (loaded != null) {
                this.structure = loaded;
                this.body.setMassProperties(loaded.getMass(), loaded.getInertiaLocal());
            }
        }

        // A hull read from disk is one body until proven otherwise: the first server tick checks
        // that its blocks are still one piece (an older save may hold two pieces welded together).
        this.splitCheckPending = true;

        if (tag.contains("Body", Tag.TAG_COMPOUND)) {
            CompoundTag bodyTag = tag.getCompound("Body");
            this.body.position.set(bodyTag.getDouble("X"), bodyTag.getDouble("Y"), bodyTag.getDouble("Z"));
            this.body.orientation.set(bodyTag.getDouble("QX"), bodyTag.getDouble("QY"),
                    bodyTag.getDouble("QZ"), bodyTag.getDouble("QW")).normalize();
            this.body.linearVelocity.set(bodyTag.getDouble("VX"), bodyTag.getDouble("VY"),
                    bodyTag.getDouble("VZ"));
            this.body.angularVelocity.set(bodyTag.getDouble("WX"), bodyTag.getDouble("WY"),
                    bodyTag.getDouble("WZ"));
            this.body.updateRotationMatrix();
            this.setPos(body.position.x, body.position.y, body.position.z);
        }

        this.glue.clear();
        if (tag.contains("Glue", Tag.TAG_LIST)) {
            ListTag glueList = tag.getList("Glue", Tag.TAG_LIST);
            for (int i = 0; i < glueList.size(); i++) {
                Tag entry = glueList.get(i);
                if (entry instanceof ListTag pair && pair.size() == 2 && pair.get(0) instanceof ListTag) {
                    // Old format: a bonded pair. Both ends were glued, so both become glued cells.
                    this.glue.add(readGlueCell(pair.getList(0)));
                    this.glue.add(readGlueCell(pair.getList(1)));
                } else if (entry instanceof ListTag cell && cell.size() == 3) {
                    this.glue.add(readGlueCell(cell));
                }
            }
        } else if (tag.contains("GlueCells", Tag.TAG_STRING)) {
            this.glue.addAll(GlueCodec.decodeCells(tag.getString("GlueCells")));
        }

        this.blockEntities.clear();
        if (tag.contains("BlockEntities", Tag.TAG_LIST)) {
            ListTag list = tag.getList("BlockEntities", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                CompoundTag voxelTag = list.getCompound(i);
                BlockPos pos = new BlockPos(voxelTag.getInt("X"), voxelTag.getInt("Y"), voxelTag.getInt("Z"));
                this.blockEntities.put(pos, voxelTag.getCompound("Data").copy());
            }
        }

        if (tag.contains("HotAir", Tag.TAG_DOUBLE)) {
            this.hotAir = tag.getDouble("HotAir");
        }

        if (tag.hasUUID("CarriedBy")) {
            this.carriedBy = tag.getUUID("CarriedBy");
        }
        if (this.structure != null && this.carriedBy == null) {
            // A hook saved while glowing, but nobody is holding it any more.
            this.setHookVisuals(false);
        }

        this.syncEngines();
        this.structureSyncTicks = STRUCTURE_SYNC_TICKS;
        this.structureDirty = true;
        this.updateBoundingExtents();
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        this.flushEngines();
        if (this.structure != null) {
            tag.putString("Structure", ShipStructureCodec.encode(this.structure));
        }
        tag.putDouble("HotAir", this.hotAir);
        if (this.carriedBy != null) {
            tag.putUUID("CarriedBy", this.carriedBy);
        }

        CompoundTag bodyTag = new CompoundTag();
        bodyTag.putDouble("X", body.position.x);
        bodyTag.putDouble("Y", body.position.y);
        bodyTag.putDouble("Z", body.position.z);
        bodyTag.putDouble("QX", body.orientation.x);
        bodyTag.putDouble("QY", body.orientation.y);
        bodyTag.putDouble("QZ", body.orientation.z);
        bodyTag.putDouble("QW", body.orientation.w);
        bodyTag.putDouble("VX", body.linearVelocity.x);
        bodyTag.putDouble("VY", body.linearVelocity.y);
        bodyTag.putDouble("VZ", body.linearVelocity.z);
        bodyTag.putDouble("WX", body.angularVelocity.x);
        bodyTag.putDouble("WY", body.angularVelocity.y);
        bodyTag.putDouble("WZ", body.angularVelocity.z);
        tag.put("Body", bodyTag);

        if (!this.glue.isEmpty()) {
            // One compact string of cells, in addition to the legacy list read above.
            tag.putString("GlueCells", GlueCodec.encodeCells(this.glue));
            ListTag glueList = new ListTag();
            for (BlockPos cell : this.glue) {
                glueList.add(writeGlueCell(cell));
            }
            tag.put("Glue", glueList);
        }

        if (!this.blockEntities.isEmpty()) {
            ListTag list = new ListTag();
            for (Map.Entry<BlockPos, CompoundTag> entry : this.blockEntities.entrySet()) {
                CompoundTag voxelTag = new CompoundTag();
                voxelTag.putInt("X", entry.getKey().getX());
                voxelTag.putInt("Y", entry.getKey().getY());
                voxelTag.putInt("Z", entry.getKey().getZ());
                voxelTag.put("Data", entry.getValue().copy());
                list.add(voxelTag);
            }
            tag.put("BlockEntities", list);
        }
    }

    /**
     * Right-click interaction with the hull.
     *
     * <p>A block in hand bolts that block onto the hull; a chest or barrel on the hull is
     * opened. The hull is turned back into blocks with a physics switch - either the one
     * that is part of the hull itself (that is the case players hit first, because placing a
     * switch on a hull attaches it as a voxel instead of putting a block in the world), or a
     * switch placed next to the hull.</p>
     *
     * <ul>
     *     <li>right-click on a physics switch that is part of the hull: physics off, blocks back</li>
     *     <li>right-click with a block: extend the hull (the block becomes part of the body)</li>
     *     <li>right-click with an empty hand on a chest: open it</li>
     *     <li>right-click with an empty hand anywhere else: report blocks / mass / speed</li>
     *     <li>sneak + right-click with an item: not handled here, so other mods' tools work</li>
     * </ul>
     */
    @Override
    public InteractionResult interact(Player player, InteractionHand hand) {
        if (this.structure == null) {
            return InteractionResult.PASS;
        }
        if (this.level().isClientSide) {
            // The dial is a client screen; the angle it edits arrives from the synced
            // structure, and the change goes back as a packet.
            VoxelHit clientHit = this.raycastHull(player.getEyePosition(), player.getLookAngle());
            ItemStack heldClient = player.getItemInHand(hand);
            if (player.isShiftKeyDown() && !heldClient.isEmpty() && heldClient.is(ModItems.GLUE.get())) {
                // Sneak + right-click with glue: the mode picker.
                net.minecraftforge.fml.DistExecutor.unsafeRunWhenOn(
                        net.minecraftforge.api.distmarker.Dist.CLIENT,
                        () -> () -> com.astranautics.client.GlueModeScreen.open(
                                GlueItem.modeOf(heldClient)));
            } else if (clientHit != null && !heldClient.isEmpty() && heldClient.is(ModItems.GLUE.get())
                    && GlueItem.modeOf(heldClient) == GlueItem.MODE_RANGE) {
                // Mirror the half-made glue range so the marker can draw the box.
                BlockPos cell = clientHit.cell();
                net.minecraftforge.fml.DistExecutor.unsafeRunWhenOn(
                        net.minecraftforge.api.distmarker.Dist.CLIENT,
                        () -> () -> com.astranautics.client.ClientGlueSelection.note(this.getId(), cell));
            }
            if (clientHit != null && isHullRotator(clientHit.cell())) {
                net.minecraftforge.fml.DistExecutor.unsafeRunWhenOn(
                        net.minecraftforge.api.distmarker.Dist.CLIENT,
                        () -> () -> com.astranautics.client.ClientRotatorHook.open(this, clientHit.cell()));
            }
            return InteractionResult.SUCCESS;
        }
        if (!(this.level() instanceof ServerLevel level)) {
            return InteractionResult.PASS;
        }

        ItemStack stack = player.getItemInHand(hand);
        VoxelHit hit = this.raycastHull(player.getEyePosition(), player.getLookAngle());

        if (!stack.isEmpty() && stack.is(ModItems.BLUEPRINT.get()) && player.isShiftKeyDown()) {
            // Sneak + right-click with a blueprint: the design is copied off this hull.
            int blocks = BlueprintItem.record(stack, this);
            player.displayClientMessage(blocks > 0
                    ? Component.translatable("message.astranautics.blueprint.recorded", blocks)
                    .withStyle(ChatFormatting.AQUA)
                    : Component.translatable("message.astranautics.blueprint.broken")
                    .withStyle(ChatFormatting.RED), false);
            return InteractionResult.CONSUME;
        }

        // Glue holds the hull together: a stroke paints an area of cells, and every painted cell
        // sticks to the others within reach even when the blocks between them are gone. Handled here because a hull is an entity, so no block ever sees this click.
        if (!stack.isEmpty() && stack.is(ModItems.GLUE.get())) {
            return GlueItem.handle(this, player, hit == null ? null : hit.cell(),
                    hit == null ? null : faceOf(hit), stack);
        }

        // A switch that is part of the hull is the hull's own "off" control. It has to be
        // handled here: once assembled the switch is no longer a block in the world, so
        // PhysicsSwitchBlock#use can never run for it. This is the "put a switch on the
        // physics block and click it" path that used to do nothing.
        if (hit != null && isHullSwitch(hit.cell())) {
            if (player.isShiftKeyDown()) {
                reportStatus(player);
                return InteractionResult.CONSUME;
            }
            int blocks = this.structure == null ? 0 : this.structure.voxels().size();
            level.playSound(null, this.getX(), this.getY(), this.getZ(),
                    SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.6F, 0.6F);
            // Same as a switch in the world: the blocks go back, and a hull that is lying on its
            // side is turned to the nearest quarter turn first instead of staying physical.
            Restore restored = this.restore(level, true);
            level.playSound(null, this.getX(), this.getY(), this.getZ(),
                    SoundEvents.BEACON_DEACTIVATE, SoundSource.BLOCKS, 0.5F, 0.7F);
            player.displayClientMessage(Component.translatable(
                    "message.astranautics.ship.switched_off", blocks).withStyle(ChatFormatting.GRAY), false);
            if (restored == Restore.RESTORED_ROTATED) {
                player.displayClientMessage(Component.translatable(
                        "message.astranautics.ship.dissolved_rotated", blocks,
                        Math.round(this.lastSnapDegrees)).withStyle(ChatFormatting.GRAY), false);
            }
            return InteractionResult.CONSUME;
        }

        // A hook block picks the hull up: the player carries it, and right-clicking again (or
        // sneak, or walking away) puts it down.
        if (hit != null && isHullHook(hit.cell())) {
            if (this.carriedBy != null) {
                this.releaseCarry();
                player.displayClientMessage(Component.translatable("message.astranautics.hook.released")
                        .withStyle(ChatFormatting.GRAY), true);
                return InteractionResult.CONSUME;
            }
            double mass = this.body.getMass();
            double limit = AstraConfig.HOOK_MAX_MASS.get();
            if (mass > limit) {
                player.displayClientMessage(Component.translatable("message.astranautics.hook.too_heavy",
                                String.format("%.1f", mass), String.format("%.1f", limit))
                        .withStyle(ChatFormatting.RED), true);
                return InteractionResult.CONSUME;
            }
            if (this.anchored) {
                // A welded hull cannot be lifted until it is released.
                this.setAnchored(false);
            }
            this.carriedBy = player.getUUID();
            this.sleeping = false;
            this.sleepTicks = 0;
            this.setHookVisuals(true);
            Vector3d at = new Vector3d();
            this.voxelWorldCenter(hit.cell(), at);
            level.playSound(null, at.x, at.y, at.z, SoundEvents.CHAIN_BREAK, SoundSource.BLOCKS, 0.6F, 1.4F);
            player.displayClientMessage(Component.translatable("message.astranautics.hook.lifted",
                            String.format("%.1f", mass))
                    .withStyle(ChatFormatting.AQUA), true);
            return InteractionResult.CONSUME;
        }

        // An anchor block on the hull welds it to the world (or lets it go).
        if (hit != null && isHullAnchor(hit.cell())) {
            this.setAnchored(!this.anchored);
            Vector3d at = new Vector3d();
            this.voxelWorldCenter(hit.cell(), at);
            level.playSound(null, at.x, at.y, at.z,
                    this.anchored ? SoundEvents.NETHERITE_BLOCK_PLACE : SoundEvents.NETHERITE_BLOCK_BREAK,
                    SoundSource.BLOCKS, 0.7F, this.anchored ? 0.8F : 1.2F);
            player.displayClientMessage(Component.translatable(this.anchored
                            ? "message.astranautics.anchor.locked" : "message.astranautics.anchor.released")
                    .withStyle(this.anchored ? ChatFormatting.AQUA : ChatFormatting.GRAY), true);
            return InteractionResult.CONSUME;
        }

        // A lever on the hull cannot be flipped as a block either, but it is what makes
        // redstone on a ship usable, so it toggles here.
        if (hit != null && isHullLever(hit.cell())) {
            ShipStructure current = this.structure;
            BlockState state = current == null ? null : current.voxels().get(hit.cell());
            if (state != null) {
                Map<BlockPos, BlockState> voxels = new LinkedHashMap<>(current.voxels());
                boolean powered = !state.getValue(net.minecraft.world.level.block.LeverBlock.POWERED);
                voxels.put(hit.cell(), state.setValue(net.minecraft.world.level.block.LeverBlock.POWERED, powered));
                this.applyVoxels(ShipStructure.of(voxels));
                Vector3d at = new Vector3d();
                this.voxelWorldCenter(hit.cell(), at);
                level.playSound(null, at.x, at.y, at.z, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS,
                        0.5F, powered ? 1.0F : 0.6F);
                player.displayClientMessage(Component.translatable(powered
                                ? "message.astranautics.lever.on" : "message.astranautics.lever.off")
                        .withStyle(powered ? ChatFormatting.GREEN : ChatFormatting.GRAY), true);
            }
            return InteractionResult.CONSUME;
        }

        // A steam engine on the hull: right-click with fuel stokes it, sneak-right-click
        // steps the throttle, an empty hand reports it.
        if (hit != null && isHullEngine(hit.cell())) {
            this.useEngine(level, hit.cell(), player, stack);
            return InteractionResult.CONSUME;
        }

        // A propeller on the hull is its engine: right-click spins it up or stops it.
        // Same reason as the switch - it is a voxel, not a block, so it needs handling here.
        if (hit != null && !player.isShiftKeyDown() && isHullPropeller(hit.cell())) {
            togglePropeller(level, hit.cell(), player);
            return InteractionResult.CONSUME;
        }

        // Sneaking always means "do not build on the hull", so placing a block next to a
        // ship keeps behaving like vanilla placement (and other mods' sneak-click actions
        // are not swallowed).
        if (player.isShiftKeyDown() && !stack.isEmpty()) {
            return InteractionResult.PASS;
        }

        if (stack.getItem() instanceof BlockItem blockItem) {
            BlockState state = blockItem.getBlock().defaultBlockState();
            if (this.attachBlock(player, state)) {
                if (!player.getAbilities().instabuild) {
                    stack.shrink(1);
                }
                level.playSound(null, this.getX(), this.getY(), this.getZ(),
                        state.getSoundType().getPlaceSound(), SoundSource.BLOCKS, 1.0F, 1.0F);
                player.displayClientMessage(Component.translatable(
                        "message.astranautics.ship.attached",
                        this.structure == null ? 0 : this.structure.voxels().size())
                        .withStyle(ChatFormatting.AQUA), true);
                return InteractionResult.CONSUME;
            }
            player.displayClientMessage(Component.translatable("message.astranautics.ship.cannot_attach")
                    .withStyle(ChatFormatting.RED), true);
            return InteractionResult.CONSUME;
        }

        // A chest / barrel / shulker box on the hull can be opened normally.
        if (hit != null && this.openContainer(level, player, hit.cell())) {
            return InteractionResult.CONSUME;
        }

        // Sneak with an empty hand: sit down and fly it. The wings take the rider's keys,
        // so this is the only way in.
        if (hit != null && stack.isEmpty() && player.isShiftKeyDown()
                && AstraConfig.ENABLE_WINGS.get()) {
            if (this.getPassengers().isEmpty()) {
                player.startRiding(this);
                this.mountedTick = this.tickCount;
                this.wake();
                player.displayClientMessage(Component.translatable("message.astranautics.ship.riding")
                        .withStyle(ChatFormatting.AQUA), true);
            }
            return InteractionResult.CONSUME;
        }

        // Anything we do not handle is passed on: another mod's wrench or tool must still
        // work when it is pointed at a hull. Only an empty hand reports the state.
        if (!stack.isEmpty()) {
            return InteractionResult.PASS;
        }
        reportStatus(player);
        return InteractionResult.CONSUME;
    }

    /** True when the given local cell of the hull holds a physics switch. */
    private boolean isHullSwitch(BlockPos cell) {
        BlockState state = this.structure == null ? null : this.structure.voxels().get(cell);
        return state != null && state.getBlock() instanceof PhysicsSwitchBlock;
    }

    /** True when the given local cell holds a rotator. */
    private boolean isHullRotator(BlockPos cell) {
        BlockState state = this.structure == null ? null : this.structure.voxels().get(cell);
        return state != null && state.getBlock() instanceof RotatorBlock;
    }

    /**
     * Sets a rotator's dial angle and rebuilds the hull cache. Called from the network packet
     * the dialog sends.
     */
    public boolean setRotatorAngle(BlockPos cell, int degrees) {
        ShipStructure current = this.structure;
        if (current == null) {
            return false;
        }
        BlockState state = current.voxels().get(cell);
        if (state == null || !(state.getBlock() instanceof RotatorBlock)) {
            return false;
        }
        int step = RotatorBlock.stepFor(degrees);
        if (state.getValue(RotatorBlock.ANGLE) == step) {
            return true;
        }
        Map<BlockPos, BlockState> voxels = new LinkedHashMap<>(current.voxels());
        voxels.put(cell, state.setValue(RotatorBlock.ANGLE, step));
        this.applyVoxels(ShipStructure.of(voxels));
        return true;
    }

    /** True when the given local cell holds a steam engine. */
    private boolean isHullEngine(BlockPos cell) {
        BlockState state = this.structure == null ? null : this.structure.voxels().get(cell);
        return state != null && state.getBlock() instanceof SteamEngineBlock;
    }

    /**
     * Fuel / throttle / status for one engine. The throttle is stepped rather than set with a
     * screen: a hull is not a block, and a one-click control keeps flying possible from the
     * deck without opening anything.
     */
    private void useEngine(ServerLevel level, BlockPos cell, Player player, ItemStack stack) {
        EngineState state = this.engines.computeIfAbsent(cell, this::loadEngineState);

        if (player.isShiftKeyDown()) {
            state.throttle = (state.throttle + 1) % (SteamEngineBlock.MAX_THROTTLE + 1);
            this.writeEngineState(cell, state);
            this.setEngineLit(cell, state.burn > 0 && state.throttle > 0);
            level.playSound(null, this.getX(), this.getY(), this.getZ(), SoundEvents.LEVER_CLICK,
                    SoundSource.BLOCKS, 0.5F, 0.8F + 0.15F * state.throttle);
            player.displayClientMessage(Component.translatable("message.astranautics.engine.throttle",
                            state.throttle, SteamEngineBlock.MAX_THROTTLE)
                    .withStyle(state.throttle > 0 ? ChatFormatting.GREEN : ChatFormatting.GRAY), true);
            return;
        }

        int burnTicks = EngineFuel.burnTicks(stack);
        if (burnTicks > 0) {
            state.burn += burnTicks;
            if (!player.getAbilities().instabuild) {
                stack.shrink(1);
            }
            this.writeEngineState(cell, state);
            this.setEngineLit(cell, state.throttle > 0);
            level.playSound(null, this.getX(), this.getY(), this.getZ(),
                    SoundEvents.FIRE_AMBIENT, SoundSource.BLOCKS, 0.7F, 0.9F);
            player.displayClientMessage(Component.translatable("message.astranautics.engine.fuelled",
                            seconds(state.burn))
                    .withStyle(ChatFormatting.GOLD), true);
            return;
        }

        player.displayClientMessage(Component.translatable("message.astranautics.engine.status",
                        state.throttle, SteamEngineBlock.MAX_THROTTLE,
                        Math.round(state.rpm), seconds(state.burn))
                .withStyle(ChatFormatting.GOLD), false);
        player.displayClientMessage(Component.translatable("message.astranautics.engine.hint")
                .withStyle(ChatFormatting.GRAY), false);
    }

    private static String seconds(int ticks) {
        return String.format("%.1f", ticks / 20.0D);
    }

    /** True when the given local cell holds a propeller. */
    private boolean isHullPropeller(BlockPos cell) {
        BlockState state = this.structure == null ? null : this.structure.voxels().get(cell);
        return state != null && state.getBlock() instanceof PropellerBlock
                && state.hasProperty(PropellerBlock.POWERED);
    }

    /** Spins one propeller up or down and rebuilds the hull's cached thrust list. */
    private void togglePropeller(ServerLevel level, BlockPos cell, Player player) {
        ShipStructure current = this.structure;
        if (current == null) {
            return;
        }
        BlockState state = current.voxels().get(cell);
        if (state == null || !state.hasProperty(PropellerBlock.POWERED)) {
            return;
        }
        boolean powered = !state.getValue(PropellerBlock.POWERED);
        Map<BlockPos, BlockState> voxels = new LinkedHashMap<>(current.voxels());
        voxels.put(cell, state.setValue(PropellerBlock.POWERED, powered));
        this.applyVoxels(ShipStructure.of(voxels));

        Vector3d at = new Vector3d();
        this.voxelWorldCenter(cell, at);
        level.playSound(null, at.x, at.y, at.z,
                powered ? SoundEvents.BEACON_ACTIVATE : SoundEvents.BEACON_DEACTIVATE,
                SoundSource.BLOCKS, 0.5F, powered ? 1.6F : 0.8F);
        player.displayClientMessage(Component.translatable(powered
                        ? "message.astranautics.propeller.on"
                        : "message.astranautics.propeller.off")
                .withStyle(powered ? ChatFormatting.GREEN : ChatFormatting.GRAY), true);
    }

    /** Chat report of the hull's size, mass and speed. */
    private void reportStatus(Player player) {
        if (this.structure == null) {
            return;
        }
        player.displayClientMessage(Component.translatable("message.astranautics.ship.status",
                this.structure.voxels().size(),
                String.format("%.1f", this.body.getMass()),
                String.format("%.2f", this.body.linearVelocity.length()))
                .withStyle(ChatFormatting.GOLD), false);

        // The numbers behind the physics, in the same spirit as a contraption diagram: what the
        // hull weighs, what holds it up, what pushes it, and how much air is inside the balloon.
        Aerodynamics.Summary summary = Aerodynamics.summarise(this.body, this.structure,
                this.rpmSource, this.hotAir);
        player.displayClientMessage(Component.translatable("message.astranautics.ship.forces",
                String.format("%.1f", summary.weight()),
                String.format("%.1f", summary.lift()),
                String.format("%.1f", summary.thrust()),
                this.structure.balloonVolume(),
                this.structure.sailTotal())
                .withStyle(ChatFormatting.AQUA), false);

        int wingSurfaces = this.wings().size();
        if (wingSurfaces > 0) {
            // What the wings can hold up right now against what the hull weighs. This is the
            // weight-to-output number: more blocks, more speed or less cargo, and it goes up.
            double gravity = PhysicsParams.fromConfig().gravity;
            double speed = this.body.linearVelocity.length();
            double hold = Wings.liftMass(this.wings(), Aerodynamics.airPressure(this.body.position.y),
                    speed, AstraConfig.WING_LIFT.get(), gravity);
            double mass = this.body.getMass();
            int percent = mass <= 1.0E-4D ? 0
                    : (int) Math.round(Math.min(999.0D, hold / mass * 100.0D));
            player.displayClientMessage(Component.translatable("message.astranautics.ship.wings",
                            wingSurfaces, String.format("%.1f", speed), String.format("%.0f", hold),
                            String.format("%.0f", mass), percent)
                    .withStyle(ChatFormatting.GRAY), false);
        }

        int cavity = this.structure.enclosedVolume();
        if (cavity > 0) {
            // What keeps a hollow hull afloat: without this line a boat that will not float
            // looks like a bug rather than an open cabin.
            player.displayClientMessage(Component.translatable("message.astranautics.ship.cavity",
                            cavity, String.format("%.1f", cavity * AstraConfig.CAVITY_BUOYANCY.get()))
                    .withStyle(ChatFormatting.AQUA), false);
        }

        int balloonVolume = this.structure.balloonVolume();
        if (balloonVolume > 0 && AstraConfig.BALLOON_BURNER.get()) {
            // How much of the balloon is actually full of hot air: the number that decides
            // whether the ship rises, and the first thing to check when it does not.
            player.displayClientMessage(Component.translatable("message.astranautics.ship.hot_air",
                            String.format("%.0f", this.hotAir), balloonVolume,
                            this.structure.burners().size())
                    .withStyle(ChatFormatting.YELLOW), false);
            if (this.hotAir <= 0.0D) {
                player.displayClientMessage(
                        Component.translatable("message.astranautics.ship.balloon_cold")
                                .withStyle(ChatFormatting.RED), false);
            }
        }

        if (AstraConfig.BALLOON_AIRTIGHT.get() && this.structure.balloonCount() > 0
                && this.structure.balloonVolume() == 0) {
            // Balloons that do not close are just cloth: say so rather than leaving the player
            // wondering why the ship will not rise.
            player.displayClientMessage(
                    Component.translatable("message.astranautics.ship.balloon_leaking")
                            .withStyle(ChatFormatting.RED), false);
        }
    }

    /** Runtime state of one engine on the hull. */
    private static final class EngineState {
        private int throttle;
        private int burn;
        private double rpm;
    }

    /** Rebuilds the engine table after the hull changed, keeping the state of engines that stayed. */
    private void syncEngines() {
        Set<BlockPos> cells = this.structure == null ? Set.of() : new LinkedHashSet<>(this.structure.engines());
        this.engines.keySet().retainAll(cells);
        for (BlockPos cell : cells) {
            this.engines.computeIfAbsent(cell, this::loadEngineState);
        }
    }

    private EngineState loadEngineState(BlockPos cell) {
        EngineState state = new EngineState();
        CompoundTag tag = this.blockEntities.get(cell);
        if (tag != null) {
            state.throttle = net.minecraft.util.Mth.clamp(tag.getInt("Throttle"), 0, SteamEngineBlock.MAX_THROTTLE);
            state.burn = Math.max(0, tag.getInt("Burn"));
            state.rpm = Math.max(0.0D, tag.getDouble("Rpm"));
        }
        return state;
    }

    private void writeEngineState(BlockPos cell, EngineState state) {
        CompoundTag tag = this.blockEntities.computeIfAbsent(cell, key -> new CompoundTag());
        tag.putInt("Throttle", state.throttle);
        tag.putInt("Burn", state.burn);
        tag.putDouble("Rpm", state.rpm);
    }

    /** Mirrors the live engine states into the saved data. */
    private void flushEngines() {
        for (Map.Entry<BlockPos, EngineState> entry : this.engines.entrySet()) {
            this.writeEngineState(entry.getKey(), entry.getValue());
        }
    }

    /** True while any engine is turning; such a hull must not fall asleep. */
    private boolean enginesRunning() {
        for (EngineState state : this.engines.values()) {
            if (state.rpm > 0.5D) {
                return true;
            }
        }
        return false;
    }

    /**
     * Advances every engine towards its throttle setting and burns fuel. A steam engine does
     * not jump to its new speed: it spins up over {@code engines.response} seconds plus
     * {@code engines.flywheelResponse} per flywheel, which is what a heavy hull needs to feel
     * heavy.
     */
    private void tickEngines(ServerLevel level) {
        if (this.engines.isEmpty()) {
            return;
        }
        double dt = 1.0D / 20.0D;
        int flywheels = this.structure == null ? 0 : this.structure.flywheels();
        double response = Math.max(0.02D, AstraConfig.ENGINE_RESPONSE.get()
                + AstraConfig.ENGINE_FLYWHEEL_RESPONSE.get() * flywheels);
        double perNotch = AstraConfig.ENGINE_RPM_PER_THROTTLE.get();

        for (Map.Entry<BlockPos, EngineState> entry : this.engines.entrySet()) {
            BlockPos cell = entry.getKey();
            EngineState state = entry.getValue();
            boolean burning = state.burn > 0;
            double target = burning ? state.throttle * perNotch : 0.0D;
            double step = Math.min(1.0D, dt / response);
            double rpm = state.rpm + (target - state.rpm) * step;
            boolean changed = Math.abs(rpm - state.rpm) > 1.0E-6D;
            if (Math.abs(rpm) < 0.05D) {
                rpm = 0.0D;
            }
            state.rpm = rpm;

            if (burning && state.rpm > 1.0D) {
                // Opening the throttle burns fuel faster, exactly like a firebox.
                state.burn = Math.max(0, state.burn - (1 + state.throttle));
                changed = true;
                if (state.burn == 0) {
                    this.setEngineLit(cell, false);
                }
            }
            if (changed && state.burn == 0 && state.rpm == 0.0D) {
                this.writeEngineState(cell, state);
            }
        }
        if (this.enginesRunning()) {
            this.wake();
        }
    }

    /** Turns the engine's firebox glow on or off, rebuilding the hull's cached state. */
    private void setEngineLit(BlockPos cell, boolean lit) {
        ShipStructure current = this.structure;
        if (current == null) {
            return;
        }
        BlockState state = current.voxels().get(cell);
        if (state == null || !state.hasProperty(SteamEngineBlock.LIT)
                || state.getValue(SteamEngineBlock.LIT) == lit) {
            return;
        }
        Map<BlockPos, BlockState> voxels = new LinkedHashMap<>(current.voxels());
        voxels.put(cell, state.setValue(SteamEngineBlock.LIT, lit));
        this.applyVoxels(ShipStructure.of(voxels));
    }

    /**
     * Steering. The rider's keys turn the rotator dials the same way the dial screen does, in
     * 15 degree clicks, and since a dial on a moving hull is the panel's hinge angle, that is
     * the elevator and the rudder.
     *
     * <p>Going through the block state keeps one path for every input: redstone, the dial
     * screen and the keyboard all end up setting the same angle, and it is saved with the
     * hull because it is a block state like any other.</p>
     */
    private void tickControl(ServerLevel level) {
        if (this.level().isClientSide) {
            // The server owns the dials; a client that nudged them too would fight the sync.
            return;
        }
        Player rider = this.rider();
        if (rider == null) {
            this.controlBits = 0;
            this.controlTicks = 0;
            this.yawSteer = 0.0D;
            this.pitchSteer = 0.0D;
            return;
        }
        if (rider.isShiftKeyDown() && this.tickCount - this.mountedTick > 10) {
            rider.stopRiding();
            return;
        }
        if (this.controlTicks <= 0) {
            this.yawSteer = 0.0D;
            this.pitchSteer = 0.0D;
            return;
        }
        this.controlTicks--;

        double rate = AstraConfig.WING_TRIM_RATE.get();
        if ((this.controlBits & Wings.LEFT) != 0) {
            this.yawSteer += rate;
        }
        if ((this.controlBits & Wings.RIGHT) != 0) {
            this.yawSteer -= rate;
        }
        if ((this.controlBits & Wings.UP) != 0) {
            this.pitchSteer += rate;
        }
        if ((this.controlBits & Wings.DOWN) != 0) {
            this.pitchSteer -= rate;
        }

        double step = RotatorBlock.DEGREES_PER_STEP;
        if (Math.abs(this.yawSteer) >= step) {
            int clicks = (int) (this.yawSteer / step);
            if (this.turnDials(Rotators.Mode.YAW, clicks)) {
                this.yawSteer -= clicks * step;
            } else {
                this.yawSteer = 0.0D;
            }
        }
        if (Math.abs(this.pitchSteer) >= step) {
            int clicks = (int) (this.pitchSteer / step);
            if (this.turnDials(Rotators.Mode.PITCH, clicks)) {
                this.pitchSteer -= clicks * step;
            } else {
                this.pitchSteer = 0.0D;
            }
        }
    }

    /** Turns every rotator of one mode by {@code clicks} of 15 degrees. */
    private boolean turnDials(Rotators.Mode mode, int clicks) {
        ShipStructure current = this.structure;
        if (current == null || clicks == 0) {
            return false;
        }
        Map<BlockPos, BlockState> voxels = null;
        for (ShipStructure.RotatorSource rotator : current.rotators()) {
            if (rotator.mode() != mode) {
                continue;
            }
            BlockState state = current.voxels().get(rotator.cell());
            if (state == null) {
                continue;
            }
            if (voxels == null) {
                voxels = new LinkedHashMap<>(current.voxels());
            }
            int step = Math.floorMod(state.getValue(RotatorBlock.ANGLE) + clicks, RotatorBlock.STEPS);
            voxels.put(rotator.cell(), state.setValue(RotatorBlock.ANGLE, step));
        }
        if (voxels == null) {
            return false;
        }
        this.applyVoxels(ShipStructure.of(voxels));
        this.structureSyncPending = true;
        this.structureSyncTicks = STRUCTURE_SYNC_TICKS;
        this.structureDirty = true;
        this.wake();
        return true;
    }

    /**
     * Hot air in the envelopes, in cubic metres. A balloon only lifts the hot air a burner has
     * put in it - see {@link com.astranautics.physics.HotAir}.
     */
    private double hotAir;

    /** The hull's rotators as wings, rebuilt only when the structure object changes. */
    private List<Wings.Surface> wings() {
        if (this.wingStructure == this.structure) {
            return this.wings;
        }
        this.wingStructure = this.structure;
        this.wings.clear();
        if (this.structure != null) {
            Vector3d local = new Vector3d();
            for (ShipStructure.RotatorSource rotator : this.structure.rotators()) {
                if (this.wings.size() >= Wings.MAX_SURFACES) {
                    break;
                }
                this.structure.localCenterRelativeToCom(rotator.cell(), local);
                this.wings.add(new Wings.Surface(rotator.mode(), rotator.targetDegrees(),
                        new Vector3d(local)));
            }
        }
        return this.wings;
    }

    /** Keeps the rider sitting on the deck as the hull pitches and rolls. */
    private void positionRiders() {
        if (this.getPassengers().isEmpty() || this.structure == null) {
            return;
        }
        Vector3d seat = new Vector3d();
        for (Entity passenger : this.getPassengers()) {
            seat.set(0.0D, 0.7D, 0.0D);
            this.body.getRotationMatrix().transform(seat);
            passenger.setPos(this.body.position.x + seat.x, this.body.position.y + seat.y,
                    this.body.position.z + seat.z);
        }
    }

    /** Client input for the wings: a packet only counts while it keeps arriving. */
    public void setControlInput(int bits) {
        this.controlBits = bits & Wings.ALL_BITS;
        this.controlTicks = 4;
        if (this.controlBits != 0) {
            this.wake();
        }
    }

    /** The player sitting on the hull, if there is one. */
    @Nullable
    public Player rider() {
        for (Entity passenger : this.getPassengers()) {
            if (passenger instanceof Player player) {
                return player;
            }
        }
        return null;
    }

    /**
     * Fills the envelopes with hot air, the way a Create: Aeronautics burner does.
     *
     * <p>The burners on the hull each offer {@code maxVolume * signal / 15} cubic metres; what is
     * actually filled is the smaller of that and the sealed volume, so a burner big enough to
     * fill a 25 m3 balloon does so at a signal of 1. Heating is quick and cooling is slow, which
     * is what gives a balloon its inertia. Two burners heat faster as well as higher.</p>
     */
    private void tickHotAir(ServerLevel level) {
        if (this.structure == null) {
            this.hotAir = 0.0D;
            return;
        }
        if (!AstraConfig.BALLOON_AIRTIGHT.get() || !AstraConfig.BALLOON_BURNER.get()) {
            // Legacy models: the envelope is taken as full, which is how balloons behaved before
            // burners existed.
            this.hotAir = AstraConfig.BALLOON_AIRTIGHT.get() ? this.structure.balloonVolume() : 0.0D;
            return;
        }
        double ceiling = this.structure.balloonVolume();
        if (ceiling <= 0.0D) {
            this.hotAir = 0.0D;
            return;
        }

        double capacity = 0.0D;
        int active = 0;
        Map<BlockPos, BlockState> voxels = null;
        for (BlockPos cell : this.structure.burners()) {
            BlockState state = this.structure.voxels().get(cell);
            if (state == null) {
                continue;
            }
            int signal = this.burnerSignal(level, cell);
            if (signal > 0) {
                capacity += HotAir.capacity(AstraConfig.BURNER_MAX_VOLUME.get(), signal);
                active++;
            }
            boolean lit = signal > 0;
            if (state.getValue(HotAirBurnerBlock.LIT) != lit) {
                // Keep the flame (and the synced structure) in step with the signal.
                if (voxels == null) {
                    voxels = new LinkedHashMap<>(this.structure.voxels());
                }
                voxels.put(cell, state.setValue(HotAirBurnerBlock.LIT, lit));
            }
        }
        if (voxels != null) {
            this.applyVoxels(ShipStructure.of(voxels));
        }

        double target = Math.min(ceiling, capacity);
        double rate = AstraConfig.HOT_AIR_FILL_RATE.get() * Math.max(1, active);
        this.hotAir = HotAir.step(this.hotAir, target, rate,
                AstraConfig.HOT_AIR_COOL_RATE.get(), TICK_SECONDS);
    }

    /**
     * Redstone strength at a burner, 0 to 15. On-hull power counts at its own strength; a signal
     * from outside the hull is read where the block would be and from the six cells around it,
     * the same reach a lever next to a rotator has.
     */
    private int burnerSignal(ServerLevel level, BlockPos cell) {
        int strength = this.structure == null ? 0 : this.structure.redstoneAt(cell);
        Vector3d at = new Vector3d();
        this.voxelWorldCenter(cell, at);
        BlockPos pos = BlockPos.containing(at.x, at.y, at.z);
        strength = Math.max(strength, level.getBestNeighborSignal(pos));
        for (Direction direction : Direction.values()) {
            strength = Math.max(strength, level.getBestNeighborSignal(pos.relative(direction)));
        }
        return strength;
    }

    /**
     * Turns the hull towards each rotator's dial angle while that rotator sees a redstone
     * signal. Nothing is animated on the client: the body's orientation really changes, so the
     * deck, the collisions and anything standing on it follow.
     */
    private void tickRotators(ServerLevel level) {
        ShipStructure current = this.structure;
        if (current == null || current.rotators().isEmpty() || !AstraConfig.ENABLE_ROTATORS.get()) {
            return;
        }
        double step = Math.max(0.0D, AstraConfig.ROTATOR_SPEED.get()) / 20.0D;
        // A parked hull is still a turntable: the dial turns it straight to the angle. Once it
        // is moving, snapping the pose would be flight, not mechanics - the wings do that,
        // and they need the hull to be short of the angle to have anything to push against.
        boolean snap = this.body.linearVelocity.length() <= AstraConfig.ROTATOR_SNAP_SPEED.get();
        Map<BlockPos, BlockState> voxels = null;

        for (ShipStructure.RotatorSource rotator : current.rotators()) {
            BlockPos cell = rotator.cell();
            BlockState state = current.voxels().get(cell);
            if (state == null) {
                continue;
            }
            boolean powered = this.rotatorHasSignal(level, cell);
            if (powered != state.getValue(RotatorBlock.POWERED)) {
                // Keep the block's glow (and the synced structure) in step with the signal.
                if (voxels == null) {
                    voxels = new LinkedHashMap<>(current.voxels());
                }
                voxels.put(cell, state.setValue(RotatorBlock.POWERED, powered));
            }
            if (!powered || step <= 0.0D || !snap) {
                continue;
            }
            Rotators.stepTowards(this.body.orientation, rotator.mode(), rotator.targetDegrees(), step);
            // Rotating in place: no angular velocity to fight the change, and nothing else
            // should think the hull is spinning.
            this.body.angularVelocity.zero();
            this.body.updateRotationMatrix();
            this.indexStale = true;
            this.wake();
            this.pushOrientation();
            this.updateBoundingExtents();
        }
        if (voxels != null) {
            this.applyVoxels(ShipStructure.of(voxels));
        }
    }

    /**
     * A hull's blocks are not in the world, so a rotator cannot be powered as a block. The
     * signal is read from where the block would be, and from the six cells around it - one
     * block of reach out of the hull, which is where a lever or a wire can actually sit.
     */
    private boolean rotatorHasSignal(ServerLevel level, BlockPos cell) {
        if (this.structure != null && this.structure.poweredAt(cell)) {
            // A redstone block, torch or wire bolted to the hull powers it from the inside.
            return true;
        }
        Vector3d at = new Vector3d();
        this.voxelWorldCenter(cell, at);
        BlockPos pos = BlockPos.containing(at.x, at.y, at.z);
        if (level.getBestNeighborSignal(pos) > 0) {
            return true;
        }
        for (Direction direction : Direction.values()) {
            if (level.getBestNeighborSignal(pos.relative(direction)) > 0) {
                return true;
            }
        }
        return false;
    }

    /** True while a player is carrying this hull by a hook block. */
    public boolean isCarried() {
        return this.carriedBy != null;
    }

    /** Lets go of the hull: the player let go, walked away, or the hook was broken. */
    private void releaseCarry() {
        if (this.carriedBy == null) {
            return;
        }
        this.carriedBy = null;
        this.setHookVisuals(false);
        this.wake();
        this.updateSleepState();
    }

    /**
     * Drags the hull towards a point in front of whoever is carrying it.
     *
     * <p>A spring, not a teleport: the velocity is aimed at the target every tick and the
     * solver still runs, so the hull bumps into the world instead of passing through it. The
     * carry distance is measured from the player's eyes along the look vector, so aiming up
     * lifts it.</p>
     *
     * @return true when the hull is carried (the caller then skips the normal forces)
     */
    private boolean tickCarried(ServerLevel level) {
        if (this.carriedBy == null || this.structure == null) {
            return false;
        }
        if (!(level.getEntity(this.carriedBy) instanceof Player player) || !player.isAlive()
                || player.level() != level || player.isSpectator()) {
            this.releaseCarry();
            return false;
        }
        // Keep the hull's own bulk out of the player's face: a big hull hangs further away, so
        // the cargo does not sit inside the camera.
        double hullRadius = Math.max(this.getBbWidth(), this.getBbHeight()) * 0.5D;
        double range = AstraConfig.HOOK_RANGE.get() + hullRadius;
        double distanceToPlayer = player.distanceTo(this);
        if (player.isShiftKeyDown() || distanceToPlayer > range) {
            this.releaseCarry();
            player.displayClientMessage(Component.translatable(distanceToPlayer > range
                            ? "message.astranautics.hook.slipped"
                            : "message.astranautics.hook.released")
                    .withStyle(ChatFormatting.GRAY), true);
            return false;
        }

        Vector3d look = new Vector3d(player.getLookAngle().x, player.getLookAngle().y, player.getLookAngle().z);
        if (look.lengthSquared() < 1.0E-6D) {
            look.set(0.0D, 1.0D, 0.0D);
        }
        look.normalize();
        double distance = AstraConfig.HOOK_DISTANCE.get() + hullRadius;
        this.carryTarget.set(player.getX(), player.getY() + player.getEyeHeight() - 0.4D, player.getZ())
                .fma(distance, look);

        this.carryDelta.set(this.carryTarget).sub(this.body.position);
        // A heavy hull follows more reluctantly: the same pull moves a light one briskly and a
        // loaded one like a barge. Never below a third, or it would stop responding at all.
        double response = Math.max(0.35D, Math.min(1.0D, 12.0D / Math.max(1.0D, this.body.getMass())));
        double maxSpeed = AstraConfig.HOOK_MAX_SPEED.get() * response;
        this.body.linearVelocity.set(this.carryDelta)
                .mul(AstraConfig.HOOK_STIFFNESS.get() * response);
        double speed = this.body.linearVelocity.length();
        if (speed > maxSpeed) {
            this.body.linearVelocity.mul(maxSpeed / speed);
        }
        // A carried hull should not spin wildly, but it should still settle flat-ish.
        this.body.angularVelocity.mul(0.82D);
        this.sleeping = false;
        this.sleepTicks = 0;
        return true;
    }

    /** True when the given local cell holds a hook block. */
    private boolean isHullHook(BlockPos cell) {
        BlockState state = this.structure == null ? null : this.structure.voxels().get(cell);
        return state != null && state.getBlock() instanceof HookBlock;
    }

    /** Mirrors the carried state onto the hook blocks, so they glow while lifting. */
    private void setHookVisuals(boolean engaged) {
        ShipStructure current = this.structure;
        if (current == null) {
            return;
        }
        Map<BlockPos, BlockState> voxels = new LinkedHashMap<>(current.voxels());
        boolean changed = false;
        for (Map.Entry<BlockPos, BlockState> entry : current.voxels().entrySet()) {
            BlockState state = entry.getValue();
            if (state.getBlock() instanceof HookBlock && state.hasProperty(HookBlock.ENGAGED)
                    && state.getValue(HookBlock.ENGAGED) != engaged) {
                voxels.put(entry.getKey(), state.setValue(HookBlock.ENGAGED, engaged));
                changed = true;
            }
        }
        if (changed) {
            this.applyVoxels(ShipStructure.of(voxels));
        }
    }

    private static boolean hasHook(ShipStructure structure) {
        for (BlockState state : structure.voxels().values()) {
            if (state.getBlock() instanceof HookBlock) {
                return true;
            }
        }
        return false;
    }

    /** True when this hull is welded in place by an anchor block. */
    public boolean isAnchored() {
        return this.anchored;
    }

    /**
     * Welds the hull to the world (or releases it).
     *
     * <p>When welding, the hull is first snapped to the block grid if it is already aligned to
     * it, so a ship that stopped at 12.3 blocks becomes a structure that lines up with the
     * normal blocks around it instead of floating a third of a block off. A hull that is not
     * axis aligned is simply fixed where it is.</p>
     */
    public void setAnchored(boolean anchored) {
        if (anchored == this.anchored) {
            return;
        }
        this.anchored = anchored;
        if (anchored) {
            Vector3d snap = new Vector3d(this.body.position);
            if (this.isAxisAligned(this.body.orientation)) {
                Vector3d com = this.structure == null ? new Vector3d() : this.structure.getCenterOfMass();
                snap.set(Math.rint(this.body.position.x - com.x) + com.x,
                        Math.rint(this.body.position.y - com.y) + com.y,
                        Math.rint(this.body.position.z - com.z) + com.z);
            }
            this.body.position.set(snap);
            this.anchorPosition.set(snap);
            this.anchorOrientation.set(this.body.orientation);
            this.body.linearVelocity.zero();
            this.body.angularVelocity.zero();
            this.setPos(snap.x, snap.y, snap.z);
            this.updateBoundingExtents();
        }
        this.indexStale = true;
        this.wake();
        this.setAnchoredVisuals(anchored);
    }

    /** True when every axis of the pose still points along a world axis (within rounding). */
    private boolean isAxisAligned(Quaterniond orientation) {
        Matrix3d rotation = new Matrix3d().rotation(orientation);
        double[][] axes = {
                {rotation.m00, rotation.m10, rotation.m20},
                {rotation.m01, rotation.m11, rotation.m21},
                {rotation.m02, rotation.m12, rotation.m22}
        };
        for (double[] axis : axes) {
            double max = Math.max(Math.abs(axis[0]), Math.max(Math.abs(axis[1]), Math.abs(axis[2])));
            if (max < 0.9999D) {
                return false;
            }
        }
        return true;
    }

    /** Mirrors the welded state onto the anchor blocks, so they glow while holding. */
    private void setAnchoredVisuals(boolean linked) {
        ShipStructure current = this.structure;
        if (current == null || current.anchors().isEmpty()) {
            return;
        }
        Map<BlockPos, BlockState> voxels = new LinkedHashMap<>(current.voxels());
        boolean changed = false;
        for (BlockPos cell : current.anchors()) {
            BlockState state = voxels.get(cell);
            if (state != null && state.hasProperty(AnchorBlock.LINKED)
                    && state.getValue(AnchorBlock.LINKED) != linked) {
                voxels.put(cell, state.setValue(AnchorBlock.LINKED, linked));
                changed = true;
            }
        }
        if (changed) {
            this.applyVoxels(ShipStructure.of(voxels));
        }
    }

    /** True when the given local cell holds an anchor block. */
    private boolean isHullAnchor(BlockPos cell) {
        BlockState state = this.structure == null ? null : this.structure.voxels().get(cell);
        return state != null && state.getBlock() instanceof AnchorBlock;
    }

    /** True when the given local cell holds a lever (which can be flipped on the hull). */
    private boolean isHullLever(BlockPos cell) {
        BlockState state = this.structure == null ? null : this.structure.voxels().get(cell);
        return state != null && state.getBlock() instanceof net.minecraft.world.level.block.LeverBlock;
    }

    /** A hit of the view ray against the hull: the voxel and the face that was hit. */
    /** The face of a hull cell the player is looking at, from the ray's axis and sign. */
    private static net.minecraft.core.Direction faceOf(VoxelHit hit) {
        net.minecraft.core.Direction.Axis axis =
                net.minecraft.core.Direction.Axis.values()[Math.max(0, Math.min(2, hit.axis()))];
        return net.minecraft.core.Direction.fromAxisAndDirection(axis,
                hit.sign() >= 0 ? net.minecraft.core.Direction.AxisDirection.POSITIVE
                        : net.minecraft.core.Direction.AxisDirection.NEGATIVE);
    }

    private record VoxelHit(BlockPos cell, int axis, int sign) {
        BlockPos outsideCell() {
            return switch (this.axis) {
                case 0 -> this.cell.offset(this.sign, 0, 0);
                case 1 -> this.cell.offset(0, this.sign, 0);
                default -> this.cell.offset(0, 0, this.sign);
            };
        }
    }

    /** Adds a block to the rigid body at the cell the player is looking at. */
    private boolean attachBlock(Player player, BlockState state) {
        ShipStructure current = this.structure;
        if (current == null) {
            return false;
        }
        if (state.getBlock() instanceof PropellerBlock && state.hasProperty(PropellerBlock.FACING)) {
            // A propeller bolted on pushes the way the player is looking.
            state = state.setValue(PropellerBlock.FACING, Direction.fromYRot(player.getYRot()));
        }
        if (state.hasProperty(net.minecraft.world.level.block.RotatedPillarBlock.AXIS)) {
            // Shafts and engines run along the axis the player is looking down, so a
            // drivetrain can be laid out without a separate orienting tool.
            state = state.setValue(net.minecraft.world.level.block.RotatedPillarBlock.AXIS,
                    Direction.getNearest(player.getLookAngle().x, player.getLookAngle().y,
                            player.getLookAngle().z).getAxis());
        }
        if (state.getBlock() instanceof PhysicsSwitchBlock && state.hasProperty(PhysicsSwitchBlock.ENABLED)) {
            // A switch bolted onto a hull mirrors it: the hull is physical, so the switch
            // shows its ON model (and glows) instead of looking switched off.
            state = state.setValue(PhysicsSwitchBlock.ENABLED, true);
        }
        if (current.voxels().size() >= AstraConfig.MAX_BLOCKS.get()) {
            return false;
        }

        VoxelHit hit = this.raycastHull(player.getEyePosition(), player.getLookAngle());
        if (hit == null) {
            return false;
        }
        BlockPos target = hit.outsideCell();
        if (current.voxels().containsKey(target)) {
            return false;
        }

        Map<BlockPos, BlockState> voxels = new LinkedHashMap<>(current.voxels());
        voxels.put(target, state);
        this.applyVoxels(ShipStructure.of(voxels));
        if (state.getBlock() instanceof AnchorBlock) {
            // Bolting an anchor on is the same as clicking one: the hull is welded at once.
            this.setAnchored(true);
        }
        return true;
    }

    /**
     * Puts every entity that ended up <b>inside</b> the hull on top of it.
     *
     * <p>Assembling the build you are standing in leaves you inside the new rigid body: the blocks
     * around you are solid, the server keeps pushing you out, and from inside a hull you cannot see
     * the blocks you are pressed against, which is what "an invisible wall where my build was"
     * feels like. Moving them onto the deck is what the player expects - the build they were
     * standing on is now the ship they are standing on.</p>
     *
     * @return how many entities were moved
     */
    public int liftOutOccupants(ServerLevel level) {
        if (this.structure == null) {
            return 0;
        }
        VoxelSpatialIndex index = this.getSpatialIndex();
        if (index == null) {
            return 0;
        }
        List<Entity> nearby = level.getEntities(this, this.getBoundingBox().inflate(1.0D));
        int moved = 0;
        for (Entity entity : nearby) {
            if (entity instanceof PhysicsShip || !entity.isAlive() || entity.isPassenger()) {
                continue;
            }
            AABB box = entity.getBoundingBox().deflate(0.02D);
            double top = Double.NaN;
            for (VoxelSpatialIndex.Entry entry : index.entries()) {
                AABB cell = new AABB(
                        entry.center.x - entry.halfExtents.x,
                        entry.center.y - entry.halfExtents.y,
                        entry.center.z - entry.halfExtents.z,
                        entry.center.x + entry.halfExtents.x,
                        entry.center.y + entry.halfExtents.y,
                        entry.center.z + entry.halfExtents.z);
                if (!cell.intersects(box)) {
                    continue;
                }
                top = Double.isNaN(top) ? cell.maxY : Math.max(top, cell.maxY);
            }
            if (Double.isNaN(top)) {
                continue;
            }
            entity.teleportTo(entity.getX(), top, entity.getZ());
            entity.setDeltaMovement(Vec3.ZERO);
            entity.fallDistance = 0.0F;
            moved++;
        }
        return moved;
    }

    /** Removes one block of the hull and drops it (with its contents). */
    public boolean breakVoxelAt(ServerLevel level, BlockPos cell) {
        ShipStructure current = this.structure;
        if (current == null) {
            return false;
        }
        BlockState state = current.voxels().get(cell);
        if (state == null) {
            return false;
        }

        Vector3d dropAt = new Vector3d();
        this.voxelWorldCenter(cell, dropAt);
        BlockPos dropPos = BlockPos.containing(dropAt.x, dropAt.y, dropAt.z);

        Block.popResource(level, dropPos, new ItemStack(state.getBlock()));
        CompoundTag stored = this.blockEntities.remove(cell);
        if (stored != null) {
            ListTag items = stored.getList("Items", Tag.TAG_COMPOUND);
            for (int i = 0; i < items.size(); i++) {
                ItemStack stack = ItemStack.of(items.getCompound(i));
                if (!stack.isEmpty()) {
                    Block.popResource(level, dropPos, stack);
                }
            }
        }

        level.playSound(null, dropAt.x, dropAt.y, dropAt.z,
                state.getSoundType().getBreakSound(), SoundSource.BLOCKS, 1.0F, 0.9F);
        level.levelEvent(2001, dropPos, Block.getId(state));

        // Glue is on the block, so it goes with the block: a bond that ends on a destroyed cell
        // must not come back to life when the hull is dissolved somewhere else.
        GlueStore.get(level).removeCells(java.util.Set.of(dropPos));

        Map<BlockPos, BlockState> voxels = new LinkedHashMap<>(current.voxels());
        voxels.remove(cell);
        if (voxels.isEmpty()) {
            // Nothing left to simulate.
            this.structure = null;
            this.discard();
            return true;
        }

        // Breaking the last block between two parts of a hull splits it in two, the way
        // Create: Aeronautics turns one contraption into one per disconnected piece.
        this.splitCheckPending = true;
        List<Set<BlockPos>> pieces = HullGraph.components(voxels.keySet(), this.glue);
        if (pieces.size() > 1) {
            this.splitHull(level, voxels, pieces, dropAt);
            return true;
        }

        this.applyVoxels(ShipStructure.of(voxels));
        return true;
    }

    /** Voxel set changed: the next tick verifies that the hull is still one piece. */
    public void markSplitCheck() {
        this.splitCheckPending = true;
    }

    /**
     * Number of connected pieces this hull's voxels form right now.
     *
     * <p>Used by the server tick (to split) and by {@code /astranautics pieces} (to show the
     * player what the physics sees). Cheap enough to call on demand: it is one flood fill.</p>
     */
    public List<Set<BlockPos>> connectedPieces() {
        return this.connectedPieces(false);
    }

    /**
     * @param ignoreGlue true to count face contact only. That is the rule the assembler uses, so
     *                   a structure that only holds together through glue across a hole shows up
     *                   as several pieces - which is what {@code /astranautics resplit} splits.
     */
    public List<Set<BlockPos>> connectedPieces(boolean ignoreGlue) {
        ShipStructure current = this.structure;
        if (current == null) {
            return List.of();
        }
        return HullGraph.components(current.voxels().keySet(),
                ignoreGlue ? Set.of() : this.glue);
    }

    /** Splits the hull now if its voxels are no longer one connected piece. */
    public boolean splitIfDisconnected(ServerLevel level) {
        return this.splitIfDisconnected(level, false);
    }

    /** @param ignoreGlue true to split on face contact alone (see {@link #connectedPieces(boolean)}) */
    public boolean splitIfDisconnected(ServerLevel level, boolean ignoreGlue) {
        ShipStructure current = this.structure;
        if (current == null) {
            return false;
        }
        List<Set<BlockPos>> pieces = HullGraph.components(current.voxels().keySet(),
                ignoreGlue ? Set.of() : this.glue);
        if (pieces.size() <= 1) {
            return false;
        }
        AstraNautics.LOGGER.info("[astranautics] hull {} came apart into {} pieces of {} blocks",
                this.getId(), pieces.size(),
                pieces.stream().mapToInt(Set::size).sum());
        this.splitHull(level, current.voxels(), pieces, this.body.position);
        return true;
    }

    /** Glued cells of this hull. Mutable: the glue item edits it in place. */
    public Set<BlockPos> getGlue() {
        return this.glue;
    }

    /**
     * Takes over the glue that was painted on the blocks before they became physical.
     *
     * <p>The bonds are in hull-local coordinates by the time they get here: the assembler
     * subtracts the structure's corner. This is how a build that was glued in the world keeps its
     * glue after the lever is pulled.</p>
     */
    public void adoptGlue(Collection<BlockPos> cells) {
        this.glue.clear();
        this.glue.addAll(cells);
        this.markGlueDirty();
    }

    /**
     * Called after a bond changed: the bonds are saved with the entity and sent to the clients,
     * which draw the pale yellow glue marker from them.
     */
    public void markGlueDirty() {
        this.sendContent();
        this.wake();
    }

    /**
     * Sends the hull's blocks and glue to the players tracking it.
     *
     * <p>Repeated for {@link #STRUCTURE_SYNC_TICKS} ticks so a lost packet is not fatal; a player
     * who starts tracking later gets the same content in the spawn data.</p>
     */
    private void sendContent() {
        if (this.level().isClientSide || this.structure == null) {
            return;
        }
        if (this.structureDirty || this.structureSync == null) {
            this.structureSync = ShipStructureCodec.encode(this.structure);
            this.structureDirty = false;
        }
        com.astranautics.network.PhysicsNetwork.CHANNEL.send(
                net.minecraftforge.network.PacketDistributor.TRACKING_ENTITY.with(() -> this),
                new com.astranautics.network.ShipContent(this.getId(), this.structureSync,
                        GlueCodec.encodeCells(this.glue)));
    }

    /**
     * Adds a velocity to this hull and wakes it. Used to nudge the pieces of one assembly apart,
     * so a hull that came out as two bodies does not look like one.
     */
    public void nudge(Vector3d delta) {
        this.body.linearVelocity.add(delta);
        this.wake();
    }

    /** True when this hull has a block at that local cell. */
    public boolean hasCell(BlockPos cell) {
        ShipStructure current = this.getStructure();
        return current != null && current.voxels().containsKey(cell);
    }

    /** Glued cells of this hull. The client has them from the spawn data / content packet. */
    public Set<BlockPos> glueCells() {
        return this.glue;
    }

    /** World centre of a hull cell, for markers. */
    public Vector3d worldCellCenter(BlockPos cell, Vector3d dest) {
        this.voxelWorldCenter(cell, dest);
        return dest;
    }

    /** True when this cell was painted with glue. */
    public boolean isGlued(BlockPos cell) {
        return this.glueCells().contains(cell);
    }

    /**
     * Takes the glue off around one cell (a left click with glue in hand).
     *
     * <p>A hull's glue is a set of cells without the ranges it came from, so the closest thing to
     * "remove that range" is to peel the glued cells within {@link HullGraph#GLUE_REACH} of the
     * click - the same reach that holds them together.</p>
     *
     * @return how many cells stopped being glued
     */
    public int scrapeGlue(ServerLevel level, @Nullable BlockPos cell) {
        if (cell == null || this.glue.isEmpty()) {
            return 0;
        }
        Set<BlockPos> doomed = new LinkedHashSet<>();
        for (BlockPos glued : this.glue) {
            if (HullGraph.withinReach(glued, cell)) {
                doomed.add(glued);
            }
        }
        if (doomed.isEmpty()) {
            return 0;
        }
        this.glue.removeAll(doomed);
        this.markGlueDirty();
        Vector3d at = new Vector3d();
        this.voxelWorldCenter(cell, at);
        level.playSound(null, at.x, at.y, at.z, SoundEvents.SLIME_BLOCK_BREAK,
                SoundSource.PLAYERS, 0.6F, 1.3F);
        return doomed.size();
    }

    /**
     * Breaks a hull into its connected pieces: the biggest one stays in this entity (keeping its
     * passengers and its engine state) and every other piece becomes a new hull next to it.
     *
     * <p>Each new piece keeps the velocity it had at its own centre of mass
     * ({@code v + ω × r}), so a spinning hull does not stop spinning when it comes apart, and
     * the pieces do not overlap: their cells are disjoint and their local frames are the same
     * ones they had on the parent.</p>
     */
    private void splitHull(ServerLevel level, Map<BlockPos, BlockState> voxels,
                           List<Set<BlockPos>> pieces, Vector3d lastBreakAt) {
        ShipStructure old = this.structure;
        if (old == null) {
            return;
        }

        Vector3d oldCom = new Vector3d(old.getCenterOfMass());
        Vector3d basePosition = new Vector3d(this.body.position);
        Vector3d linear = new Vector3d(this.body.linearVelocity);
        Vector3d angular = new Vector3d(this.body.angularVelocity);
        Quaterniond orientation = new Quaterniond(this.body.orientation);
        double oldBalloonVolume = Math.max(1, old.balloonVolume());
        Vector3d pushSum = new Vector3d();

        for (int index = 1; index < pieces.size(); index++) {
            Set<BlockPos> cells = pieces.get(index);
            Map<BlockPos, BlockState> pieceVoxels = new LinkedHashMap<>();
            for (BlockPos pos : cells) {
                BlockState state = voxels.get(pos);
                if (state != null) {
                    pieceVoxels.put(pos, state);
                }
            }
            if (pieceVoxels.isEmpty()) {
                continue;
            }

            PhysicsShip child;
            ShipStructure piece;
            Vector3d offset = new Vector3d();
            try {
                piece = ShipStructure.of(pieceVoxels);
                offset.set(piece.getCenterOfMass()).sub(oldCom);
                this.body.getRotationMatrix().transform(offset);

                child = ModEntities.PHYSICS_SHIP.get().create(level);
                if (child == null) {
                    continue;
                }
                child.initialise(piece, new Vector3d(basePosition).add(offset));
            } catch (Exception exception) {
                AstraNautics.LOGGER.error("[astranautics] splitting hull {} failed", this.getId(), exception);
                continue;
            }

            child.body.orientation.set(orientation).normalize();
            child.body.updateRotationMatrix();
            child.pushOrientation();
            child.body.linearVelocity.set(new Vector3d(angular).cross(offset).add(linear));
            child.body.angularVelocity.set(angular);

            // A small nudge apart, so a split is something the player sees rather than a
            // silent change of the numbers behind one hull.
            double splitPush = AstraConfig.HULL_SPLIT_PUSH.get();
            if (splitPush > 0.0D && offset.lengthSquared() > 1.0E-6D) {
                Vector3d outward = new Vector3d(offset).normalize().mul(splitPush);
                child.body.linearVelocity.add(outward);
                pushSum.add(outward);
            }

            // A piece keeps the glue that is inside it, and the state of the cells it took.
            child.glue.addAll(HullGraph.retainGlue(this.glue, cells));
            for (BlockPos pos : cells) {
                CompoundTag stored = this.blockEntities.get(pos);
                if (stored != null) {
                    child.blockEntities.put(pos, stored);
                }
                EngineState engine = this.engines.get(pos);
                if (engine != null) {
                    child.engines.put(pos, engine);
                }
            }
            child.syncEngines();
            child.hotAir = this.hotAir * piece.balloonVolume() / oldBalloonVolume;
            child.structureSyncPending = true;
            child.structureSyncTicks = STRUCTURE_SYNC_TICKS;
            child.structureDirty = true;
            child.indexStale = true;
            child.markGlueDirty();
            child.splitCheckPending = false;
            child.wake();

            try {
                if (!level.addFreshEntity(child)) {
                    continue;
                }
            } catch (Exception exception) {
                AstraNautics.LOGGER.error("[astranautics] spawning a split hull failed", exception);
                continue;
            }

            level.playSound(null, lastBreakAt.x, lastBreakAt.y, lastBreakAt.z,
                    SoundEvents.STONE_BREAK, SoundSource.BLOCKS, 0.9F, 0.7F);
            this.moveRidersTo(child);
        }

        // The kept piece is nudged the other way, so the two halves visibly part.
        if (pushSum.lengthSquared() > 1.0E-12D) {
            this.body.linearVelocity.add(pushSum.normalize().mul(-AstraConfig.HULL_SPLIT_PUSH.get()));
        }

        // The piece that stays: same body, minus the cells that broke off. Momentum is not
        // rescaled here (unlike a single block being added) because the missing mass is now a
        // separate body that carries the momentum of its own cells.
        Set<BlockPos> keep = pieces.get(0);
        Map<BlockPos, BlockState> keepVoxels = new LinkedHashMap<>();
        for (BlockPos pos : keep) {
            BlockState state = voxels.get(pos);
            if (state != null) {
                keepVoxels.put(pos, state);
            }
        }
        this.glue.retainAll(HullGraph.retainGlue(this.glue, keep));
        this.blockEntities.keySet().retainAll(keep);
        this.engines.keySet().retainAll(keep);

        ShipStructure kept = ShipStructure.of(keepVoxels);
        Vector3d shift = new Vector3d(kept.getCenterOfMass()).sub(oldCom);
        this.body.getRotationMatrix().transform(shift);
        this.body.position.add(shift);
        this.body.setMassProperties(kept.getMass(), kept.getInertiaLocal());
        this.structure = kept;
        this.hotAir = this.hotAir * kept.balloonVolume() / oldBalloonVolume;
        if (this.anchored && kept.anchors().isEmpty()) {
            this.anchored = false;
        }
        if (this.carriedBy != null && !hasHook(kept)) {
            this.carriedBy = null;
        }
        this.syncEngines();
        this.structureSyncPending = true;
        this.structureSyncTicks = STRUCTURE_SYNC_TICKS;
        this.structureDirty = true;
        this.indexStale = true;
        this.setPos(this.body.position.x, this.body.position.y, this.body.position.z);
        this.updateBoundingExtents();
        this.markGlueDirty();
        this.splitCheckPending = false;
        this.wake();

        AstraNautics.LOGGER.info("[astranautics] hull {} split into {} pieces", this.getId(), pieces.size());
        Component message = Component.translatable("message.astranautics.ship.splits", pieces.size())
                .withStyle(ChatFormatting.GRAY);
        for (ServerPlayer nearby : level.players()) {
            if (nearby.distanceToSqr(this) < 64.0D * 64.0D) {
                nearby.displayClientMessage(message, true);
            }
        }
    }

    /** Moves the passengers that stood on the part that broke off onto the new hull. */
    private void moveRidersTo(PhysicsShip child) {
        if (this.getPassengers().isEmpty()) {
            return;
        }
        AABB bounds = child.getBoundingBox().inflate(1.5D);
        for (Entity passenger : new ArrayList<>(this.getPassengers())) {
            if (!bounds.contains(passenger.position())) {
                continue;
            }
            passenger.stopRiding();
            if (!passenger.startRiding(child, true)) {
                passenger.setPos(passenger.getX(), passenger.getY(), passenger.getZ());
            }
        }
    }

    /** Small particle puff at the world position of a hull cell (glue feedback). */
    public void structureParticles(BlockPos cell, int count) {
        if (!(this.level() instanceof ServerLevel level)) {
            return;
        }
        Vector3d at = new Vector3d();
        this.voxelWorldCenter(cell, at);
        // Pale yellow, the same colour as the glue marker, so a click and the mark it leaves match.
        level.sendParticles(new DustParticleOptions(new Vector3f(1.0F, 0.97F, 0.55F), 1.0F),
                at.x, at.y, at.z, count, 0.18D, 0.18D, 0.18D, 0.01D);
    }

    /**
     * Rebuilds the rigid body after a voxel was added or removed. The centre of mass
     * moves, so the body is shifted by {@code R * (com_new - com_old)} to keep the rest
     * of the hull exactly where it is in the world.
     */
    private void applyVoxels(ShipStructure rebuilt) {
        ShipStructure current = this.structure;
        if (current == null) {
            this.structure = rebuilt;
            return;
        }

        Vector3d shift = new Vector3d(rebuilt.getCenterOfMass()).sub(current.getCenterOfMass());
        this.body.getRotationMatrix().transform(shift);
        this.body.position.add(shift);

        double oldMass = current.getMass();
        double newMass = rebuilt.getMass();
        if (newMass > 1.0E-4D) {
            // Roughly conserve momentum: a heavy hull hardly slows down.
            this.body.linearVelocity.mul(oldMass / newMass);
        }
        this.body.setMassProperties(newMass, rebuilt.getInertiaLocal());

        this.structure = rebuilt;
        this.splitCheckPending = true;
        if (this.anchored && rebuilt.anchors().isEmpty()) {
            this.anchored = false;
        }
        if (this.carriedBy != null && !hasHook(rebuilt)) {
            this.carriedBy = null;
        }
        this.syncEngines();
        this.structureSyncPending = true;
        this.structureSyncTicks = STRUCTURE_SYNC_TICKS;
        this.structureDirty = true;
        this.indexStale = true;
        this.setPos(this.body.position.x, this.body.position.y, this.body.position.z);
        this.updateBoundingExtents();
        this.wake();
    }

    /**
     * Opens a chest / barrel / shulker box that travels with the hull. The contents are
     * kept in the per-voxel block entity data.
     */
    private boolean openContainer(ServerLevel level, Player player, BlockPos cell) {
        ShipStructure current = this.structure;
        if (current == null) {
            return false;
        }
        BlockState state = current.voxels().get(cell);
        if (state == null) {
            return false;
        }
        CompoundTag stored = this.blockEntities.get(cell);
        boolean vanillaContainer = state.getBlock() instanceof ChestBlock
                || state.getBlock() instanceof BarrelBlock
                || state.getBlock() instanceof ShulkerBoxBlock;
        int slots = 27;
        if (!vanillaContainer) {
            // Compatibility: a container from another mod is opened through the same
            // NBT-backed view when its saved data really is a vanilla item list. The size is
            // taken from the saved slots so nothing beyond the visible rows is thrown away
            // when the contents are written back.
            if (stored == null || !stored.contains("Items", Tag.TAG_LIST)) {
                return false;
            }
            slots = Math.max(27, highestSlot(stored) + 1);
        }

        CompoundTag data = this.blockEntities.computeIfAbsent(cell, key -> new CompoundTag());
        ShipContainer container = new ShipContainer(data, slots);
        player.openMenu(new SimpleMenuProvider(
                (id, inventory, opener) -> ChestMenu.threeRows(id, inventory, container),
                Component.translatable(state.getBlock().getDescriptionId())));
        level.playSound(null, player.getX(), player.getY(), player.getZ(),
                state.getSoundType().getHitSound(), SoundSource.BLOCKS, 0.6F, 1.0F);
        return true;
    }

    /** Local voxel of the hull the given ray hits first, or {@code null}. */
    @Nullable
    public BlockPos raycastCell(Vec3 eye, Vec3 look) {
        VoxelHit hit = this.raycastHull(eye, look);
        return hit == null ? null : hit.cell();
    }

    /** The face of the hull cell under the crosshair, or {@code null} when the ray missed. */
    public net.minecraft.core.Direction raycastFace(Vec3 eye, Vec3 look) {
        VoxelHit hit = this.raycastHull(eye, look);
        return hit == null ? null : faceOf(hit);
    }

    @Nullable
    private VoxelHit raycastHull(Vec3 eye, Vec3 look) {
        // getStructure() also decodes the synced data on the client.
        ShipStructure current = this.getStructure();
        if (current == null) {
            return null;
        }

        Quaterniond inverse = new Quaterniond(this.body.orientation).conjugate();
        Vector3d com = current.getCenterOfMass();
        Vector3d origin = new Vector3d(eye.x - this.body.position.x,
                eye.y - this.body.position.y, eye.z - this.body.position.z);
        inverse.transform(origin);
        // Grid coordinates: the local frame is shifted by the centre of mass.
        origin.add(com);

        Vector3d direction = new Vector3d(look.x, look.y, look.z);
        inverse.transform(direction);
        if (direction.lengthSquared() < 1.0E-9D) {
            return null;
        }
        direction.normalize();

        double bestT = Double.MAX_VALUE;
        BlockPos bestCell = null;
        int bestAxis = -1;
        int bestSign = 0;

        for (BlockPos cell : current.voxels().keySet()) {
            double tMin = 0.0D;
            double tMax = Double.MAX_VALUE;
            int axis = -1;
            int sign = 0;
            boolean miss = false;

            for (int a = 0; a < 3; a++) {
                double o = axisValue(origin, a);
                double d = axisValue(direction, a);
                double min = axisValue(cell, a);
                double max = min + 1.0D;

                if (Math.abs(d) < 1.0E-9D) {
                    if (o < min || o > max) {
                        miss = true;
                        break;
                    }
                    continue;
                }

                double t1 = (min - o) / d;
                double t2 = (max - o) / d;
                if (t1 > t2) {
                    double swap = t1;
                    t1 = t2;
                    t2 = swap;
                }
                if (t1 > tMin) {
                    tMin = t1;
                    axis = a;
                    sign = d > 0.0D ? -1 : 1;
                }
                if (t2 < tMax) {
                    tMax = t2;
                }
                if (tMin > tMax) {
                    miss = true;
                    break;
                }
            }

            if (miss || axis < 0 || tMin < 0.0D || tMin >= bestT) {
                continue;
            }
            bestT = tMin;
            bestCell = cell;
            bestAxis = axis;
            bestSign = sign;
        }

        if (bestCell == null || bestT > 6.0D) {
            return null;
        }
        return new VoxelHit(bestCell, bestAxis, bestSign);
    }

    private static double axisValue(Vector3d vector, int axis) {
        return axis == 0 ? vector.x : axis == 1 ? vector.y : vector.z;
    }

    private static double axisValue(Vec3 vector, int axis) {
        return axis == 0 ? vector.x : axis == 1 ? vector.y : vector.z;
    }

    private static double axisValue(BlockPos pos, int axis) {
        return axis == 0 ? pos.getX() : axis == 1 ? pos.getY() : pos.getZ();
    }

    /** Highest slot index used by the saved item list, or -1 when it has none. */
    private static int highestSlot(CompoundTag data) {
        ListTag list = data.getList("Items", Tag.TAG_COMPOUND);
        int highest = -1;
        for (int i = 0; i < list.size(); i++) {
            highest = Math.max(highest, list.getCompound(i).getByte("Slot") & 255);
        }
        return highest;
    }

    private static void readItems(CompoundTag data, NonNullList<ItemStack> items) {
        ListTag list = data.getList("Items", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag entry = list.getCompound(i);
            int slot = entry.getByte("Slot") & 255;
            if (slot < items.size()) {
                items.set(slot, ItemStack.of(entry));
            }
        }
    }

    private static void writeItems(CompoundTag data, NonNullList<ItemStack> items) {
        ListTag list = new ListTag();
        for (int i = 0; i < items.size(); i++) {
            ItemStack stack = items.get(i);
            if (stack.isEmpty()) {
                continue;
            }
            CompoundTag entry = stack.save(new CompoundTag());
            entry.putByte("Slot", (byte) i);
            list.add(entry);
        }
        data.put("Items", list);
    }

    /** Inventory of one container block that lives on the hull. */
    private final class ShipContainer implements Container {
        private final CompoundTag data;
        private final NonNullList<ItemStack> items;

        private ShipContainer(CompoundTag data, int slots) {
            this.data = data;
            this.items = NonNullList.withSize(Math.max(1, slots), ItemStack.EMPTY);
            readItems(this.data, this.items);
        }

        @Override
        public int getContainerSize() {
            return this.items.size();
        }

        @Override
        public boolean isEmpty() {
            for (ItemStack stack : this.items) {
                if (!stack.isEmpty()) {
                    return false;
                }
            }
            return true;
        }

        @Override
        public ItemStack getItem(int slot) {
            return this.items.get(slot);
        }

        @Override
        public ItemStack removeItem(int slot, int amount) {
            ItemStack removed = net.minecraft.world.ContainerHelper.removeItem(this.items, slot, amount);
            if (!removed.isEmpty()) {
                this.setChanged();
            }
            return removed;
        }

        @Override
        public ItemStack removeItemNoUpdate(int slot) {
            return net.minecraft.world.ContainerHelper.takeItem(this.items, slot);
        }

        @Override
        public void setItem(int slot, ItemStack stack) {
            this.items.set(slot, stack);
            this.setChanged();
        }

        @Override
        public void setChanged() {
            writeItems(this.data, this.items);
        }

        @Override
        public boolean stillValid(Player player) {
            return !PhysicsShip.this.isRemoved();
        }

        @Override
        public void clearContent() {
            this.items.clear();
            this.setChanged();
        }
    }

    /**
     * Punching the structure pushes it: the impulse is applied at the surface voxel
     * closest to the attacker, so hitting it off-centre also spins it.
     */
    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (this.level().isClientSide) {
            // Let the client play the swing animation; the server does the physics.
            return true;
        }
        if (!(this.level() instanceof ServerLevel level) || this.structure == null) {
            return false;
        }

        Entity attacker = source.getEntity();
        Entity direct = source.getDirectEntity();
        if (attacker == null && direct == null) {
            // Environmental damage: the structure is indestructible.
            return false;
        }

        // Glue in hand: a left click scrapes the glue off, it never shoves the ship.
        if (attacker instanceof Player glueUser) {
            ItemStack glueStack = glueUser.getMainHandItem();
            if (!glueStack.isEmpty() && glueStack.is(ModItems.GLUE.get())) {
                BlockPos cell = this.raycastCell(glueUser.getEyePosition(), glueUser.getLookAngle());
                if (cell == null) {
                    cell = this.nearestSurfaceVoxel(
                            new Vector3d(glueUser.getX(), glueUser.getEyeY(), glueUser.getZ()));
                }
                int removed = this.scrapeGlue(level, cell);
                if (removed > 0) {
                    glueUser.displayClientMessage(Component.translatable(
                                    "message.astranautics.glue.erased", removed)
                            .withStyle(ChatFormatting.YELLOW), true);
                    // Glue came off: this click was scraping, not punching.
                    return true;
                }
                // Nothing glued there - fall through so the ship can still be punched. The
                // message would be noise on every swing, so it is only shown on the block path.
            }
        }

        // While the player holds the attack button the hull is being mined: do not
        // punch it away from under the crosshair.
        if (attacker instanceof Player player) {
            // Anywhere on this hull: the aim wanders a voxel while the pickaxe swings, and a
            // punch in the middle of mining would shove the block out from under the cracks.
            if (VoxelMining.isMiningAnything((ServerPlayer) player, this)) {
                return true;
            }
        }

        Vector3d point = new Vector3d(this.body.position);
        Vector3d direction = new Vector3d();
        BlockState hitState = null;

        if (attacker != null) {
            Vector3d eye = new Vector3d(attacker.getX(), attacker.getEyeY(), attacker.getZ());
            if (eye.distanceSquared(this.body.position) > 64.0D) {
                return false; // out of punching range, ignore stray "hits"
            }
            BlockPos voxel = nearestSurfaceVoxel(eye);
            if (voxel != null) {
                this.voxelWorldCenter(voxel, point);
                hitState = this.structure.voxels().get(voxel);
            }
            direction.set(point).sub(eye);
            if (direction.lengthSquared() < 1.0E-6D) {
                Vec3 look = attacker.getLookAngle();
                direction.set(look.x, look.y, look.z);
            }
            direction.normalize();
        } else {
            Vec3 motion = direct.getDeltaMovement();
            direction.set(motion.x, motion.y, motion.z);
            if (direction.lengthSquared() < 1.0E-6D) {
                return false;
            }
            direction.normalize();
        }

        double mass = Math.max(this.body.getMass(), 1.0E-4D);
        // Heavy structures barely budge, small ones fly off: a soft mass falloff keeps
        // the punch feeling similar for a 3-block crate and a 200-block hull.
        double scale = 48.0D / (48.0D + mass);
        double impulseMagnitude = AstraConfig.PUNCH_SPEED.get() * scale * mass;

        this.wake();
        Vector3d impulse = new Vector3d(direction).mul(impulseMagnitude);
        this.body.applyImpulseAt(impulse, point);

        if (attacker instanceof Player player) {
            this.lastPunchPlayer = player.getUUID();
            this.lastPunchTick = level.getGameTime();
            this.lastPunchImpulse.set(impulse);
            this.lastPunchPoint.set(point);
        }

        if (hitState != null) {
            level.playSound(null, point.x, point.y, point.z,
                    hitState.getSoundType().getHitSound(), SoundSource.BLOCKS, 0.9F,
                    0.85F + level.random.nextFloat() * 0.3F);
        } else {
            level.playSound(null, point.x, point.y, point.z,
                    SoundEvents.STONE_HIT, SoundSource.BLOCKS, 0.9F, 1.0F);
        }
        return true;
    }

    /**
     * Takes back the punch of {@code player} when it happened a moment ago, so that a
     * click which turns into a held left click does not shove the hull away while the
     * player is trying to mine it.
     */
    public boolean undoLastPunch(ServerLevel level, Player player) {
        if (this.lastPunchPlayer == null || !this.lastPunchPlayer.equals(player.getUUID())) {
            return false;
        }
        this.lastPunchPlayer = null;
        // The hold that turns a click into mining is a handful of ticks long, so the punch has to
        // stay undoable for at least that long (0.6 s here, twice the mining threshold).
        if (level.getGameTime() - this.lastPunchTick > 12L) {
            return false;
        }
        this.body.applyImpulseAt(new Vector3d(this.lastPunchImpulse).negate(), this.lastPunchPoint);
        return true;
    }

    /** Local voxel (on the surface) closest to a world position. */
    @Nullable
    private BlockPos nearestSurfaceVoxel(Vector3d worldFrom) {
        ShipStructure current = this.structure;
        if (current == null) {
            return null;
        }
        Matrix3d rotation = this.body.getRotationMatrix();
        Vector3d scratch = new Vector3d();
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        for (BlockPos voxel : current.surfaceVoxels()) {
            current.localCenterRelativeToCom(voxel, scratch);
            rotation.transform(scratch).add(this.body.position);
            double distance = scratch.distanceSquared(worldFrom);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = voxel;
            }
        }
        return best;
    }

    /** World-space centre of a local voxel. */
    private void voxelWorldCenter(BlockPos local, Vector3d dest) {
        if (this.structure == null) {
            dest.set(this.body.position);
            return;
        }
        this.structure.localCenterRelativeToCom(local, dest);
        this.body.getRotationMatrix().transform(dest).add(this.body.position);
    }

    @Override
    public boolean isPickable() {
        return true;
    }

    @Override
    public boolean isAttackable() {
        return true;
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    /** NBT: one glued cell as {@code [x, y, z]}. */
    private static ListTag writeGlueCell(BlockPos pos) {
        ListTag cell = new ListTag();
        cell.add(IntTag.valueOf(pos.getX()));
        cell.add(IntTag.valueOf(pos.getY()));
        cell.add(IntTag.valueOf(pos.getZ()));
        return cell;
    }

    private static BlockPos readGlueCell(ListTag cell) {
        return new BlockPos(cell.getInt(0), cell.getInt(1), cell.getInt(2));
    }
}
