package com.astranautics.network;

import java.util.function.Supplier;

import com.astranautics.client.ClientShipManager;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

/** 構造体の消滅通知。 */
public final class ShipRemovePacket {

    private final int id;

    public ShipRemovePacket(int id) {
        this.id = id;
    }

    public static void encode(ShipRemovePacket msg, FriendlyByteBuf buf) {
        buf.writeVarInt(msg.id);
    }

    public static ShipRemovePacket decode(FriendlyByteBuf buf) {
        return new ShipRemovePacket(buf.readVarInt());
    }

    public static void handle(ShipRemovePacket msg, Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> ClientShipManager.get().remove(msg.id)));
        context.setPacketHandled(true);
    }
}
