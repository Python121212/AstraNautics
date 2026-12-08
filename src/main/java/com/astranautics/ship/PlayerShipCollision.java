package com.astranautics.ship;

import java.util.Map;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * 構造体とプレイヤーの当たり判定。
 *
 * <p>バニラの衝突判定はワールドのブロックしか見ないため、構造体のブロックに対しては
 * ここで「押し出し」を行う。プレイヤーの AABB を構造体ローカル空間へ移し、
 * めり込み量が最小の軸方向へ押し戻す（docs/DESIGN.md §3.4 の簡易版）。</p>
 */
public final class PlayerShipCollision {

    private static final double MARGIN = 1.0e-3;
    private static final double EPS = 1.0e-6;

    private PlayerShipCollision() {
    }

    public static void tick(ServerLevel level, Iterable<Ship> ships) {
        for (ServerPlayer player : level.players()) {
            for (Ship ship : ships) {
                carry(ship, player);
                resolve(ship, player);
            }
        }
    }

    /** 構造体に乗っているプレイヤーを、構造体の移動に追従させる。 */
    private static void carry(Ship ship, ServerPlayer player) {
        Vec3 feet = player.position();
        if (!ship.isStandingOn(feet)) {
            return;
        }
        Vec3 carried = ship.carryFromPrevious(feet);
        if (carried.distanceToSqr(feet) < 1.0e-8) {
            return;
        }
        player.teleportTo(carried.x, carried.y, carried.z);
        player.resetFallDistance();
        player.setOnGround(true);
        Vec3 shipVelocity = ship.getVelocity();
        Vec3 movement = player.getDeltaMovement();
        player.setDeltaMovement(movement.x + shipVelocity.x, movement.y, movement.z + shipVelocity.z);
    }

    /** 構造体ブロックへのめり込みを押し戻す。 */
    private static void resolve(Ship ship, ServerPlayer player) {
        AABB local = ship.localAABB(player.getBoundingBox());
        double pushX = 0.0;
        double pushY = 0.0;
        double pushZ = 0.0;
        boolean standingOnTop = false;

        double centerX = (local.minX + local.maxX) * 0.5;
        double centerY = (local.minY + local.maxY) * 0.5;
        double centerZ = (local.minZ + local.maxZ) * 0.5;

        for (Map.Entry<BlockPos, BlockState> entry : ship.getBlocks().entrySet()) {
            if (entry.getValue().isAir()) {
                continue;
            }
            AABB block = ship.blockLocalAABB(entry.getKey());

            double overlapX = Math.min(local.maxX, block.maxX) - Math.max(local.minX, block.minX);
            if (overlapX <= 0.0) {
                continue;
            }
            double overlapY = Math.min(local.maxY, block.maxY) - Math.max(local.minY, block.minY);
            if (overlapY <= 0.0) {
                continue;
            }
            double overlapZ = Math.min(local.maxZ, block.maxZ) - Math.max(local.minZ, block.minZ);
            if (overlapZ <= 0.0) {
                continue;
            }

            double blockCenterX = (block.minX + block.maxX) * 0.5;
            double blockCenterY = (block.minY + block.maxY) * 0.5;
            double blockCenterZ = (block.minZ + block.maxZ) * 0.5;

            if (overlapX <= overlapY && overlapX <= overlapZ) {
                pushX = Math.max(Math.abs(pushX), overlapX) * (centerX > blockCenterX ? 1.0 : -1.0);
            } else if (overlapZ <= overlapY) {
                pushZ = Math.max(Math.abs(pushZ), overlapZ) * (centerZ > blockCenterZ ? 1.0 : -1.0);
            } else if (centerY > blockCenterY) {
                pushY = Math.max(pushY, overlapY);
                standingOnTop = true;
            } else {
                pushY = Math.min(pushY, -overlapY);
            }
        }

        if (Math.abs(pushX) < EPS && Math.abs(pushY) < EPS && Math.abs(pushZ) < EPS) {
            return;
        }

        Vec3 localPush = new Vec3(
                pushX + Math.signum(pushX) * MARGIN,
                pushY + Math.signum(pushY) * MARGIN,
                pushZ + Math.signum(pushZ) * MARGIN);
        Vec3 worldPush = ship.rotateToWorld(localPush);

        player.teleportTo(player.getX() + worldPush.x, player.getY() + worldPush.y, player.getZ() + worldPush.z);

        if (standingOnTop) {
            player.setOnGround(true);
            player.resetFallDistance();
            Vec3 movement = player.getDeltaMovement();
            if (movement.y < 0.0) {
                player.setDeltaMovement(movement.x, 0.0, movement.z);
            }
        }
    }
}
