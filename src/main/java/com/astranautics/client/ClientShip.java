package com.astranautics.client;

import java.util.Map;

import com.astranautics.ship.Ship;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** クライアント側で保持する構造体のスナップショット（描画・レイキャスト専用）。 */
public final class ClientShip {

    public final int id;
    public final ResourceLocation dimension;
    public final Map<BlockPos, BlockState> blocks;
    public final Vec3 com;

    public Vec3 position;
    public Vec3 prevPosition;
    public Quaternionf rotation = new Quaternionf();
    public Quaternionf prevRotation = new Quaternionf();
    public Vec3 velocity = Vec3.ZERO;

    ClientShip(int id, ResourceLocation dimension, Vec3 position, Quaternionf rotation,
               Map<BlockPos, BlockState> blocks) {
        this.id = id;
        this.dimension = dimension;
        this.position = position;
        this.prevPosition = position;
        this.rotation = rotation;
        this.prevRotation = new Quaternionf(rotation);
        this.blocks = Map.copyOf(blocks);
        this.com = Ship.centerOfMass(this.blocks);
    }

    void applyUpdate(Vec3 position, Quaternionf rotation, Vec3 velocity) {
        this.prevPosition = this.position;
        this.prevRotation = new Quaternionf(this.rotation);
        this.position = position;
        this.rotation = rotation;
        this.velocity = velocity;
    }

    /** ワールド座標 → 構造体ローカル座標 [m]。 */
    public Vec3 toLocal(Vec3 world) {
        Vector3f f = new Vector3f(
                (float) (world.x - position.x),
                (float) (world.y - position.y),
                (float) (world.z - position.z));
        new Quaternionf(rotation).conjugate().transform(f);
        return new Vec3(f.x, f.y, f.z);
    }

    /** ワールドの方向ベクトル → ローカルの方向ベクトル。 */
    public Vec3 rotateToLocal(Vec3 direction) {
        Vector3f f = new Vector3f((float) direction.x, (float) direction.y, (float) direction.z);
        new Quaternionf(rotation).conjugate().transform(f);
        return new Vec3(f.x, f.y, f.z);
    }
}
