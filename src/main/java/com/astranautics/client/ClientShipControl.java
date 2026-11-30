package com.astranautics.client;

import com.astranautics.AstraNautics;
import com.astranautics.entity.PhysicsShip;
import com.astranautics.network.PhysicsNetwork;
import com.astranautics.physics.Wings;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Client half of steering: while the local player is sitting on a hull, their movement keys
 * are sent to the server as wing trim.
 *
 * <p>The server cannot read a player's keys - it only sees where they end up - so the intent
 * has to come across. Sending it every other tick is enough: the server counts a packet as
 * "still holding" for a few ticks and lets the trim spring back once they stop.</p>
 */
@Mod.EventBusSubscriber(modid = AstraNautics.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class ClientShipControl {
    /** Send at most every other tick; the server holds an input for a few ticks anyway. */
    private static final int SEND_INTERVAL = 2;

    private static int tick;
    private static int lastSent = -1;

    private ClientShipControl() {
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null) {
            lastSent = -1;
            return;
        }
        if (!(minecraft.player.getVehicle() instanceof PhysicsShip ship)) {
            lastSent = -1;
            return;
        }

        int bits = 0;
        if (minecraft.options.keyUp.isDown()) {
            bits |= Wings.UP;
        }
        if (minecraft.options.keyDown.isDown()) {
            bits |= Wings.DOWN;
        }
        if (minecraft.options.keyLeft.isDown()) {
            bits |= Wings.LEFT;
        }
        if (minecraft.options.keyRight.isDown()) {
            bits |= Wings.RIGHT;
        }

        if (bits == lastSent && (tick++ % SEND_INTERVAL) != 0) {
            return;
        }
        lastSent = bits;
        PhysicsNetwork.CHANNEL.sendToServer(new PhysicsNetwork.ControlInput(ship.getId(), bits));
    }
}
