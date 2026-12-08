package com.astranautics.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;
import com.astranautics.AstraNautics;

public class ModNetwork {
    private static final String PROTOCOL_VERSION = "1";
    public static final SimpleChannel CHANNEL = NetworkRegistry.ChannelBuilder
            .named(new ResourceLocation(AstraNautics.MOD_ID, "main"))
            .networkProtocolVersion(() -> PROTOCOL_VERSION)
            .simpleChannel(PROTOCOL_VERSION);

    // パケット ID（将来：操縦入力、ブロックデータ同期など）
    private static final int PACKET_PILOT_INPUT = 0;
    private static final int PACKET_BLOCK_DATA = 1;

    public static void init() {
        CHANNEL.registerMessage(PACKET_PILOT_INPUT, PilotInputPacket.class, PACKET_PILOT_INPUT, PilotInputPacket::encode, PilotInputPacket::decode, PilotInputPacket::handler);
        CHANNEL.registerMessage(PACKET_BLOCK_DATA, BlockDataPacket.class, PACKET_BLOCK_DATA, BlockDataPacket::encode, BlockDataPacket::decode, BlockDataPacket::handler);
    }

    // 操縦入力パケット（クライアント → サーバー）
    public static class PilotInputPacket {
        public float throttle;
        public float pitch;
        public float yaw;
        public float roll;

        public PilotInputPacket() {}
        public PilotInputPacket(float throttle, float pitch, float yaw, float roll) {
            this.throttle = throttle;
            this.pitch = pitch;
            this.yaw = yaw;
            this.roll = roll;
        }

        public static void encode(PilotInputPacket msg, FriendlyByteBuf buf) {
            buf.writeFloat(msg.throttle);
            buf.writeFloat(msg.pitch);
            buf.writeFloat(msg.yaw);
            buf.writeFloat(msg.roll);
        }

        public static PilotInputPacket decode(FriendlyByteBuf buf) {
            return new PilotInputPacket(buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat());
        }

        public static void handler(PilotInputPacket msg, NetworkEvent.Context ctx) {
            ctx.enqueueWork(() -> {
                // サーバー側で操縦入力を処理（将来：ShipPhysics に反映）
            });
            ctx.setPacketHandled(true);
        }
    }

    // ブロックデータパケット（サーバー → クライアント）
    public static class BlockDataPacket {
        public BlockDataPacket() {}

        public static void encode(BlockDataPacket msg, FriendlyByteBuf buf) {}
        public static BlockDataPacket decode(FriendlyByteBuf buf) { return new BlockDataPacket(); }
        public static void handler(BlockDataPacket msg, NetworkEvent.Context ctx) {}
    }
}
