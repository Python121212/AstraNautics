package com.astranautics.network;

import com.astranautics.client.ClientGlueData;
import com.astranautics.item.ModItems;
import com.astranautics.physics.GlueCodec;
import com.astranautics.physics.GlueStore;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.PacketDistributor;

import java.util.function.Supplier;

/**
 * Server -&gt; client: the glue that is on ordinary blocks near the player.
 *
 * <p>The pale yellow marker draws the glue of the hulls from the hulls' own synced data, but
 * <p>Glue applied before assembly is on blocks, not on an entity, so the client cannot see it
 * otherwise. The payload is the same {@link GlueCodec} string used for hulls - one short line of
 * text - and it is only sent while the player is holding glue.</p>
 */
public record GlueSync(String payload) {
    /** How far from the player bonds are sent, in blocks. */
    public static final double RANGE = 64.0D;

    public void encode(FriendlyByteBuf buffer) {
        buffer.writeUtf(this.payload);
    }

    public static GlueSync decode(FriendlyByteBuf buffer) {
        return new GlueSync(buffer.readUtf(32767));
    }

    public void handle(Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> ClientGlueData.accept(this.payload));
        context.setPacketHandled(true);
    }

    /** Sends the bonds around one player (an empty payload when they hold no glue). */
    public static void send(ServerPlayer player) {
        if (!(player.level() instanceof ServerLevel level)) {
            return;
        }
        boolean holding = player.getMainHandItem().is(ModItems.GLUE.get())
                || player.getOffhandItem().is(ModItems.GLUE.get());
        String payload = holding
                ? GlueCodec.encodeCells(GlueStore.get(level).near(player.blockPosition(), RANGE))
                : "";
        PhysicsNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new GlueSync(payload));
    }

    /**
     * Once a second: refresh the glue around every player, and clear it for players who are not
     * holding the item. Called from the mod's server tick hook.
     */
    public static void tick(net.minecraft.server.MinecraftServer server) {
        for (ServerLevel level : server.getAllLevels()) {
            for (ServerPlayer player : level.players()) {
                if (player.tickCount % 20 == 0) {
                    // The original cancels a half-made range when the item in hand changes.
                    com.astranautics.item.GlueItem.forgetIfNotHolding(player);
                    send(player);
                }
            }
        }
    }

    /** Pushes the current glue to everyone holding the glue item, after a change. */
    public static void sendToHolders(ServerLevel level) {
        for (ServerPlayer player : level.players()) {
            send(player);
        }
    }

}
