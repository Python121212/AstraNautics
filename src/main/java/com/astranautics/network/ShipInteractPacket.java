package com.astranautics.network;

import java.util.function.Supplier;

import com.astranautics.server.ShipInteractionHandler;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

/**
 * クライアント → サーバー：構造体のブロックへの操作。
 *
 * <p>構造体のブロックはワールドに存在しないため、バニラのブロック操作では届かない。
 * クライアントがレイキャストした結果（どのブロックを叩いた／使ったか）を送る。</p>
 */
public final class ShipInteractPacket {

    private final int shipId;
    private final BlockPos localPos;
    private final boolean attack;

    public ShipInteractPacket(int shipId, BlockPos localPos, boolean attack) {
        this.shipId = shipId;
        this.localPos = localPos;
        this.attack = attack;
    }

    public int shipId() {
        return shipId;
    }

    public BlockPos localPos() {
        return localPos;
    }

    public boolean attack() {
        return attack;
    }

    public static void encode(ShipInteractPacket msg, FriendlyByteBuf buf) {
        buf.writeVarInt(msg.shipId);
        buf.writeBlockPos(msg.localPos);
        buf.writeBoolean(msg.attack);
    }

    public static ShipInteractPacket decode(FriendlyByteBuf buf) {
        return new ShipInteractPacket(buf.readVarInt(), buf.readBlockPos(), buf.readBoolean());
    }

    public static void handle(ShipInteractPacket msg, Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        ServerPlayer player = context.getSender();
        if (player != null) {
            context.enqueueWork(() -> ShipInteractionHandler.handle(player, msg));
        }
        context.setPacketHandled(true);
    }
}
