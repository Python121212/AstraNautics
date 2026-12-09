package com.astranautics.network;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;

import com.astranautics.client.ClientShipManager;
import com.astranautics.ship.Ship;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import org.joml.Quaternionf;

/** 構造体の生成（ブロック構成を含む）をクライアントへ通知する。 */
public final class ShipCreatePacket {

    private final int id;
    private final ResourceLocation dimension;
    private final double x;
    private final double y;
    private final double z;
    private final float qx;
    private final float qy;
    private final float qz;
    private final float qw;
    private final Map<BlockPos, BlockState> blocks;

    public ShipCreatePacket(Ship ship, ResourceLocation dimension) {
        this.id = ship.getId();
        this.dimension = dimension;
        this.x = ship.getPosition().x;
        this.y = ship.getPosition().y;
        this.z = ship.getPosition().z;
        Quaternionf rot = ship.getRotation();
        this.qx = rot.x;
        this.qy = rot.y;
        this.qz = rot.z;
        this.qw = rot.w;
        this.blocks = ship.getBlocks();
    }

    private ShipCreatePacket(int id, ResourceLocation dimension, double x, double y, double z,
                             float qx, float qy, float qz, float qw, Map<BlockPos, BlockState> blocks) {
        this.id = id;
        this.dimension = dimension;
        this.x = x;
        this.y = y;
        this.z = z;
        this.qx = qx;
        this.qy = qy;
        this.qz = qz;
        this.qw = qw;
        this.blocks = blocks;
    }

    public static void encode(ShipCreatePacket msg, FriendlyByteBuf buf) {
        buf.writeVarInt(msg.id);
        buf.writeResourceLocation(msg.dimension);
        buf.writeDouble(msg.x);
        buf.writeDouble(msg.y);
        buf.writeDouble(msg.z);
        buf.writeFloat(msg.qx);
        buf.writeFloat(msg.qy);
        buf.writeFloat(msg.qz);
        buf.writeFloat(msg.qw);
        buf.writeVarInt(msg.blocks.size());
        for (Map.Entry<BlockPos, BlockState> entry : msg.blocks.entrySet()) {
            buf.writeBlockPos(entry.getKey());
            buf.writeVarInt(Block.BLOCK_STATE_REGISTRY.getId(entry.getValue()));
        }
    }

    public static ShipCreatePacket decode(FriendlyByteBuf buf) {
        int id = buf.readVarInt();
        ResourceLocation dimension = buf.readResourceLocation();
        double x = buf.readDouble();
        double y = buf.readDouble();
        double z = buf.readDouble();
        float qx = buf.readFloat();
        float qy = buf.readFloat();
        float qz = buf.readFloat();
        float qw = buf.readFloat();
        int count = buf.readVarInt();
        Map<BlockPos, BlockState> blocks = new LinkedHashMap<>();
        for (int i = 0; i < count; i++) {
            BlockPos pos = buf.readBlockPos();
            BlockState state = Block.stateById(buf.readVarInt());
            blocks.put(pos, state);
        }
        return new ShipCreatePacket(id, dimension, x, y, z, qx, qy, qz, qw, blocks);
    }

    public static void handle(ShipCreatePacket msg, Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> ClientShipManager.get().create(msg.id, msg.dimension,
                        msg.x, msg.y, msg.z, msg.qx, msg.qy, msg.qz, msg.qw, msg.blocks)));
        context.setPacketHandled(true);
    }
}
