package com.astranautics.physics;

import com.astranautics.entity.PhysicsShip;
import com.astranautics.network.MineState;
import com.astranautics.network.PhysicsNetwork;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.network.PacketDistributor;
import org.joml.Vector3d;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Progressive block removal from a hull, using vanilla mining timings.
 *
 * <p>Vanilla only sends a single attack packet per click when the crosshair is on an
 * entity, so the client streams {@code MineTick} messages while the attack button is
 * held. The server turns those into progress with vanilla's own per-tick figure
 * ({@code BlockState#getDestroyProgress}), which already accounts for hardness, the
 * correct tool, tool tier and speed, efficiency and the underwater penalty. Creative
 * players break the block on the first tick.</p>
 *
 * <p>Two things make it read like mining a block rather than "the block vanished":
 * <ul>
 *   <li><b>cracks</b>: the progress is sent back to everyone tracking the ship
 *       ({@link MineState}), so the client draws the vanilla destroy-stage overlay on that
 *       voxel;</li>
 *   <li><b>debris</b>: each hit puff spawns a couple of the block's own break particles, and the
 *       final break still uses the vanilla break sound plus the full particle burst.</li>
 * </ul>
 * </p>
 */
public final class VoxelMining {
    /** Ticks without a packet after which the progress is dropped (vanilla resets on release). */
    private static final int TIMEOUT = 10;
    private static final int SOUND_INTERVAL = 5;
    /** Ticks after the last mining packet during which the hull ignores punches. */
    private static final int PUNCH_MUTE_TICKS = 3;

    private static final Map<UUID, State> STATES = new HashMap<>();

    private VoxelMining() {
    }

    private static final class State {
        int shipId = -1;
        BlockPos cell = BlockPos.ZERO;
        double progress;
        long lastTick;
        long lastSound;

        /** Vanilla progress (0..1) this block loses in one tick. */
        double progressPerTick(ServerLevel level, PhysicsShip ship, BlockPos cell, ServerPlayer player) {
            ShipStructure structure = ship.getStructure();
            BlockState hit = structure == null ? null : structure.voxels().get(cell);
            if (hit == null) {
                return 0.0D;
            }
            // Measure at the block's real place in the world: vanilla's "feet in water" penalty
            // and light-based rules read the position, and the hull is not where the ship entity
            // happens to sit.
            Vector3d world = ship.worldCellCenter(cell, new Vector3d());
            BlockPos at = BlockPos.containing(world.x, world.y, world.z);
            float progress = hit.getDestroyProgress(player, level, at);
            return progress <= 0.0F ? 0.0D : progress;
        }
    }

    /** Clears the mining state of every player (server start / stop). */
    public static void clear() {
        STATES.clear();
    }

    /**
     * True if this player is <b>right now</b> mining something on this hull (used to mute
     * punching).
     *
     * <p>Deliberately short: one packet arrives per tick while the button is held, so a gap of
     * more than a couple of ticks means the button was let go (or the packet was lost), and a
     * punch must never be swallowed because of a stale state. The longer {@link #TIMEOUT} is only
     * about forgetting the progress, not about blocking hits.</p>
     */
    public static boolean isMiningAnything(ServerPlayer player, PhysicsShip ship) {
        State state = STATES.get(player.getUUID());
        return state != null && state.shipId == ship.getId()
                && player.level().getGameTime() - state.lastTick <= PUNCH_MUTE_TICKS;
    }

    /** Server side: one tick of holding the attack button on {@code cell}. */
    public static void onMineTick(ServerPlayer player, int shipId, BlockPos cell) {
        if (!(player.level() instanceof ServerLevel level)) {
            return;
        }
        // A negative ship id is the client saying "let go": stop cracking at once instead of
        // waiting for the timeout, so the overlay disappears when the button does.
        if (shipId < 0) {
            State released = STATES.remove(player.getUUID());
            if (released != null && level.getEntity(released.shipId) instanceof PhysicsShip ship) {
                sendProgress(ship, released.cell, MineState.CLEARED);
            }
            return;
        }
        if (!(level.getEntity(shipId) instanceof PhysicsShip ship) || ship.isRemoved()) {
            STATES.remove(player.getUUID());
            return;
        }
        ShipStructure structure = ship.getStructure();
        if (structure == null || !structure.voxels().containsKey(cell)) {
            statesRemove(player, ship);
            return;
        }

        // Creative breaks instantly, exactly like a block.
        if (player.getAbilities().instabuild) {
            ship.breakVoxelAt(level, cell);
            statesRemove(player, ship);
            return;
        }

        long now = level.getGameTime();
        State state = STATES.get(player.getUUID());
        boolean fresh = state == null || state.shipId != shipId || !state.cell.equals(cell)
                || now - state.lastTick > TIMEOUT;
        if (fresh) {
            if (state != null) {
                // The player moved to another cell: the old one stops cracking.
                sendProgress(ship, state.cell, MineState.CLEARED);
            }
            state = new State();
            // The click that started this hold also punched the hull: take that back.
            ship.undoLastPunch(level, player);
            state.shipId = shipId;
            state.cell = cell;
            state.lastSound = now - SOUND_INTERVAL;
            STATES.put(player.getUUID(), state);
        }

        // One packet per tick from the client, so one tick of vanilla progress. The clamp only
        // covers a stalled packet (server hitch), where a longer gap must not break the block
        // faster than vanilla would.
        long elapsed = state.lastTick == 0L ? 1L : Math.max(1L, Math.min(4L, now - state.lastTick));
        state.lastTick = now;
        state.progress += elapsed * state.progressPerTick(level, ship, cell, player);

        if (state.progress >= 1.0D) {
            // Break first, then tell the clients to stop drawing cracks here: the block is gone.
            ship.breakVoxelAt(level, cell);
            statesRemove(player, ship);
            return;
        }

        // Cracks for everyone who can see the ship (the miner included).
        sendProgress(ship, cell, (float) Math.min(1.0D, state.progress));

        if (now - state.lastSound >= SOUND_INTERVAL) {
            state.lastSound = now;
            BlockState hitState = structure.voxels().get(cell);
            if (hitState != null) {
                level.playSound(null, player.getX(), player.getY(), player.getZ(),
                        hitState.getSoundType().getHitSound(), SoundSource.BLOCKS, 0.35F,
                        0.6F + level.random.nextFloat() * 0.2F);
                // A couple of the block's own chips fly off, the way a pickaxe throws them.
                Vector3d at = ship.worldCellCenter(cell, new Vector3d());
                level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, hitState),
                        at.x, at.y, at.z, 3, 0.22D, 0.22D, 0.22D, 0.02D);
            }
        }
    }

    /** Drops a player's progress and tells everyone the crack on that cell is over. */
    private static void statesRemove(ServerPlayer player, PhysicsShip ship) {
        State state = STATES.remove(player.getUUID());
        if (state != null) {
            sendProgress(ship, state.cell, MineState.CLEARED);
        }
    }

    private static void sendProgress(PhysicsShip ship, BlockPos cell, float progress) {
        PhysicsNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> ship),
                new MineState(ship.getId(), cell, progress));
    }
}
