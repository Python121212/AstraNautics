package com.astranautics.network;

import java.util.function.Supplier;

import com.astranautics.client.ClientShipManager;
import com.astranautics.ship.Ship;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import org.joml.Quaternionf;

/** 構造体の姿勢・速度の更新。 */
public final class ShipUpdatePacket {

    private final int id;
    private final double x;
    private final double y;
    private final double z;
    private final float qx;
    private final float qy;
    private final float qz;
    private final float qw;
    private final double vx;
    private final double vy;
    private final double vz;

    public ShipUpdatePacket(Ship ship) {
        this.id = ship.getId();
        this.x = ship.getPosition().x;
        this.y = ship.getPosition().y;
        this.z = ship.getPosition().z;
        Quaternionf rot = ship.getRotation();
        this.qx = rot.x;
        this.qy = rot.y;
        this.qz = rot.z;
        this.qw = rot.w;
        this.vx = ship.getVelocity().x;
        this.vy = ship.getVelocity().y;
        this.vz = ship.getVelocity().z;
    }

    private ShipUpdatePacket(int id, double x, double y, double z, float qx, float qy, float qz, float qw,
                             double vx, double vy, double vz) {
        this.id = id;
        this.x = x;
        this.y = y;
        this.z = z;
        this.qx = qx;
        this.qy = qy;
        this.qz = qz;
        this.qw = qw;
        this.vx = vx;
        this.vy = vy;
        this.vz = vz;
    }

    public static void encode(ShipUpdatePacket msg, FriendlyByteBuf buf) {
        buf.writeVarInt(msg.id);
        buf.writeDouble(msg.x);
        buf.writeDouble(msg.y);
        buf.writeDouble(msg.z);
        buf.writeFloat(msg.qx);
        buf.writeFloat(msg.qy);
        buf.writeFloat(msg.qz);
        buf.writeFloat(msg.qw);
        buf.writeDouble(msg.vx);
        buf.writeDouble(msg.vy);
        buf.writeDouble(msg.vz);
    }

    public static ShipUpdatePacket decode(FriendlyByteBuf buf) {
        return new ShipUpdatePacket(
                buf.readVarInt(),
                buf.readDouble(), buf.readDouble(), buf.readDouble(),
                buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat(),
                buf.readDouble(), buf.readDouble(), buf.readDouble());
    }

    public static void handle(ShipUpdatePacket msg, Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> ClientShipManager.get().update(msg.id,
                        msg.x, msg.y, msg.z, msg.qx, msg.qy, msg.qz, msg.qw, msg.vx, msg.vy, msg.vz)));
        context.setPacketHandled(true);
    }
}
