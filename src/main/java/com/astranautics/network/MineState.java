package com.astranautics.network;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * Server -&gt; client: how far the mining of one hull voxel has got, so the client can draw the
 * same crack overlay a normal block gets.
 *
 * <p>A hull is an entity, so vanilla's own {@code destroyingBlocks} map never learns about it and
 * no crack stage is drawn. The server is the only side that knows the real progress (it is the one
 * that breaks the block), so it sends the number here: the player sees cracks, and every other
 * player watching the ship sees the same cracks in the same place. A negative progress means
 * "stop drawing" - the block broke, or the player let go.</p>
 */
public record MineState(int shipId, BlockPos cell, float progress) {
    /** Progress that means "nothing is being mined here any more". */
    public static final float CLEARED = -1.0F;

    public void encode(FriendlyByteBuf buffer) {
        buffer.writeVarInt(this.shipId);
        buffer.writeBlockPos(this.cell);
        buffer.writeFloat(this.progress);
    }

    public static MineState decode(FriendlyByteBuf buffer) {
        return new MineState(buffer.readVarInt(), buffer.readBlockPos(), buffer.readFloat());
    }

    public void handle(Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> com.astranautics.client.ClientMiningHandler.accept(this));
        context.setPacketHandled(true);
    }
}
