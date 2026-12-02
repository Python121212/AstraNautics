package com.astranautics.network;

import com.astranautics.entity.PhysicsShip;
import net.minecraft.client.Minecraft;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * Server -&gt; client: what a hull is made of (its blocks) and what it is glued with.
 *
 * <p>This used to travel in the entity's synced data, as two strings. Synced data strings are
 * written with a <b>32767 character</b> limit, so a hull of more than ~1500 blocks - or a hull with
 * a lot of glue - could not be sent at all: the client was left with an entity that had no blocks
 * and rendered nothing, while the server still collided with it. That is exactly what an
 * "invisible wall" is: a hull the client can bump into but cannot see.</p>
 *
 * <p>The packet is written with a limit of 2 MiB for each part, which is far past any hull that can
 * be assembled, and it is sent to the players tracking the hull (and repeated for a few ticks so a
 * lost packet is not fatal). A player who starts tracking an existing hull gets both parts in the
 * spawn data instead.</p>
 */
public record ShipContent(int shipId, String structure, String glue) {
    /** Plenty for any hull: 2 MiB of Base64 is about 98 000 blocks. */
    private static final int MAX_LENGTH = 1 << 21;

    public void encode(FriendlyByteBuf buffer) {
        buffer.writeVarInt(this.shipId);
        buffer.writeUtf(this.structure == null ? "" : this.structure, MAX_LENGTH);
        buffer.writeUtf(this.glue == null ? "" : this.glue, MAX_LENGTH);
    }

    public static ShipContent decode(FriendlyByteBuf buffer) {
        return new ShipContent(buffer.readVarInt(), buffer.readUtf(MAX_LENGTH),
                buffer.readUtf(MAX_LENGTH));
    }

    public void handle(Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        net.minecraftforge.fml.DistExecutor.unsafeRunWhenOn(
                net.minecraftforge.api.distmarker.Dist.CLIENT, () -> this::applyOnClient);
        context.setPacketHandled(true);
    }

    private void applyOnClient() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) {
            return;
        }
        if (minecraft.level.getEntity(this.shipId) instanceof PhysicsShip ship) {
            ship.applyContent(this.structure, this.glue);
        }
    }
}
