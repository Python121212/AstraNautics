package com.astranautics.client;

import java.util.Map;

import net.minecraft.world.phys.AABB;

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

    /** ワールドの AABB をローカル空間の AABB に変換する。 */
    public AABB localAABB(AABB worldBox) {
        double minX = Double.MAX_VALUE;
        double minY = Double.MAX_VALUE;
        double minZ = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE;
        double maxY = -Double.MAX_VALUE;
        double maxZ = -Double.MAX_VALUE;
        for (int i = 0; i < 8; i++) {
            double x = (i & 1) == 0 ? worldBox.minX : worldBox.maxX;
            double y = (i & 2) == 0 ? worldBox.minY : worldBox.maxY;
            double z = (i & 4) == 0 ? worldBox.minZ : worldBox.maxZ;
            Vec3 local = toLocal(new Vec3(x, y, z));
            minX = Math.min(minX, local.x);
            minY = Math.min(minY, local.y);
            minZ = Math.min(minZ, local.z);
            maxX = Math.max(maxX, local.x);
            maxY = Math.max(maxY, local.y);
            maxZ = Math.max(maxZ, local.z);
        }
        return new AABB(minX, minY, minZ, maxX, maxY, maxZ);
    }

    /** ブロック 1 個のローカル空間 AABB [m]。 */
    public AABB blockLocalAABB(BlockPos pos) {
        double x = pos.getX() - com.x;
        double y = pos.getY() - com.y;
        double z = pos.getZ() - com.z;
        return new AABB(x, y, z, x + 1.0, y + 1.0, z + 1.0);
    }

    /** ローカルの方向ベクトル → ワールドの方向ベクトル。 */
    public Vec3 rotateToWorld(Vec3 local) {
        Vector3f f = new Vector3f((float) local.x, (float) local.y, (float) local.z);
        rotation.transform(f);
        return new Vec3(f.x, f.y, f.z);
    }
}
