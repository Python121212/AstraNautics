package com.astranautics.client;

import com.astranautics.AstraNautics;
import com.astranautics.entity.PhysicsShip;
import com.astranautics.network.MineState;
import com.astranautics.network.PhysicsNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Watches the attack button while the crosshair is on a hull and streams
 * {@code MineTick} messages, so holding left click mines a block with survival
 * timings (a quick click stays a punch).
 *
 * <p>The other half is the crack overlay: the server answers with the real progress
 * ({@link MineState}) and this class keeps the latest value per voxel, which
 * {@link PhysicsShipRenderer} turns into the vanilla destroy-stage texture. Progress is not
 * guessed on the client, so what is drawn is exactly what the server will break - including on
 * the screens of the other players around the ship.</p>
 */
@Mod.EventBusSubscriber(modid = AstraNautics.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class ClientMiningHandler {
    /**
     * Ticks the attack button must be held before this counts as mining (0.3 s).
     *
     * <p>A click has to stay a <b>punch</b> - that is how a ship is shoved around - so mining only
     * starts once the button is clearly being held. Creative uses the same threshold: there the
     * block then breaks on the first mining tick, which still reads as instant, but a plain click
     * is still a punch.</p>
     */
    private static final int HOLD_TICKS = 6;
    /** Ticks after which a crack is dropped if its "stop" packet was lost. */
    private static final int STALE_TICKS = 20;

    /** One voxel of one hull, as the key of the crack map. */
    private record Key(int shipId, BlockPos cell) {
    }

    private record Crack(float progress, long tick) {
    }

    private static final Map<Key, Crack> CRACKS = new HashMap<>();

    private static int heldTicks;
    private static int shipId = -1;
    private static BlockPos cell;
    /** True once the hold has been reported as mining, so the release can be reported too. */
    private static boolean reported;

    private ClientMiningHandler() {
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.player == null || minecraft.screen != null) {
            reset();
            return;
        }
        prune(minecraft.level.getGameTime());
        if (minecraft.player.isSpectator() || !minecraft.options.keyAttack.isDown()) {
            reset();
            return;
        }
        if (!(minecraft.hitResult instanceof EntityHitResult entityHit)
                || !(entityHit.getEntity() instanceof PhysicsShip ship)) {
            reset();
            return;
        }

        BlockPos target = ship.raycastCell(minecraft.player.getEyePosition(), minecraft.player.getLookAngle());
        if (target == null) {
            reset();
            return;
        }
        if (ship.getId() != shipId || !target.equals(cell)) {
            heldTicks = 0;
            stop();
            shipId = ship.getId();
            cell = target;
        }

        heldTicks++;
        if (heldTicks >= HOLD_TICKS) {
            reported = true;
            // One packet per tick: the server adds one tick of vanilla progress per packet, so
            // hardness, tool and efficiency all come out exactly as on a real block.
            PhysicsNetwork.CHANNEL.sendToServer(new PhysicsNetwork.MineTick(shipId, target));
            // The arm keeps swinging while the pickaxe works, once every four ticks like vanilla.
            if (heldTicks % 4 == 0) {
                minecraft.player.swing(InteractionHand.MAIN_HAND);
            }
        }
    }

    /** Server -&gt; client: the authoritative crack stage of one voxel. */
    public static void accept(MineState state) {
        Minecraft minecraft = Minecraft.getInstance();
        long now = minecraft.level == null ? 0L : minecraft.level.getGameTime();
        Key key = new Key(state.shipId(), state.cell());
        if (state.progress() < 0.0F) {
            CRACKS.remove(key);
        } else {
            CRACKS.put(key, new Crack(state.progress(), now));
        }
    }

    /** The voxels of this hull that are being mined right now, with their progress (0..1). */
    public static List<Map.Entry<BlockPos, Float>> cracks(int shipId) {
        List<Map.Entry<BlockPos, Float>> out = new ArrayList<>();
        for (Map.Entry<Key, Crack> entry : CRACKS.entrySet()) {
            if (entry.getKey().shipId() == shipId) {
                out.add(Map.entry(entry.getKey().cell(), entry.getValue().progress()));
            }
        }
        return out;
    }

    private static void prune(long now) {
        CRACKS.entrySet().removeIf(entry -> now - entry.getValue().tick() > STALE_TICKS);
    }

    /** Forgets every crack (dimension change / disconnect). */
    public static void clear() {
        CRACKS.clear();
    }

    /** Tells the server that the hold is over, if it was ever reported. */
    private static void stop() {
        if (reported) {
            reported = false;
            PhysicsNetwork.CHANNEL.sendToServer(new PhysicsNetwork.MineTick(-1, BlockPos.ZERO));
        }
    }

    private static void reset() {
        stop();
        heldTicks = 0;
        shipId = -1;
        cell = null;
    }
}
