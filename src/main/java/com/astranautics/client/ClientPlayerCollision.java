package com.astranautics.client;

import java.util.Map;

import com.astranautics.AstraNautics;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * クライアント側の当たり判定（プレイヤー vs 構造体）。
 *
 * <p>サーバーが毎 tick プレイヤーをテレポート補正するとガクガクするため、
 * 自分自身の移動はクライアント側で完結させる。構造体そのものの物理は
 * サーバー権威のまま（姿勢はサーバーから届いた値を補間）。</p>
 */
@Mod.EventBusSubscriber(modid = AstraNautics.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class ClientPlayerCollision {

    private static final double TICK_SECONDS = 0.05;
    private static final double MAX_DISTANCE_SQ = 64.0 * 64.0;
    private static final double EPS = 1.0e-4;

    private ClientPlayerCollision() {
    }

    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || event.player != player) {
            return;
        }

        ResourceLocation dimension = mc.level.dimension().location();
        for (ClientShip ship : ClientShipManager.get().ships()) {
            if (!ship.dimension.equals(dimension)) {
                continue;
            }
            if (ship.position.distanceToSqr(player.position()) > MAX_DISTANCE_SQ) {
                continue;
            }
            apply(ship, player);
        }
    }

    private static void apply(ClientShip ship, LocalPlayer player) {
        AABB local = ship.localAABB(player.getBoundingBox());

        double pushX = 0.0;
        double pushZ = 0.0;
        double bestTop = -Double.MAX_VALUE;
        double bestTopOverlap = 0.0;

        double centerX = (local.minX + local.maxX) * 0.5;
        double centerY = (local.minY + local.maxY) * 0.5;
        double centerZ = (local.minZ + local.maxZ) * 0.5;

        for (Map.Entry<BlockPos, BlockState> entry : ship.blocks.entrySet()) {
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

            double blockCenterY = (block.minY + block.maxY) * 0.5;
            if (centerY >= blockCenterY) {
                // 上に乗っている → その上面まで持ち上げる
                if (block.maxY > bestTop) {
                    bestTop = block.maxY;
                    bestTopOverlap = overlapY;
                }
            } else {
                // 横からめり込んでいる → 押し出す
                double blockCenterX = (block.minX + block.maxX) * 0.5;
                double blockCenterZ = (block.minZ + block.maxZ) * 0.5;
                if (overlapX <= overlapZ) {
                    double dir = centerX > blockCenterX ? 1.0 : -1.0;
                    if (Math.abs(overlapX) > Math.abs(pushX)) {
                        pushX = overlapX * dir;
                    }
                } else {
                    double dir = centerZ > blockCenterZ ? 1.0 : -1.0;
                    if (Math.abs(overlapZ) > Math.abs(pushZ)) {
                        pushZ = overlapZ * dir;
                    }
                }
            }
        }

        // 足場の上に立っている
        if (bestTopOverlap > 0.0) {
            double liftLocal = bestTop - local.minY;
            if (liftLocal > EPS) {
                Vec3 lift = ship.rotateToWorld(new Vec3(0.0, liftLocal, 0.0));
                player.setPos(player.getX(), player.getY() + lift.y, player.getZ());
            }
            player.setOnGround(true);
            player.resetFallDistance();
            Vec3 movement = player.getDeltaMovement();
            if (movement.y < 0.0) {
                player.setDeltaMovement(movement.x, 0.0, movement.z);
            }
            // 構造体の水平移動に追従
            player.setPos(
                    player.getX() + ship.velocity.x * TICK_SECONDS,
                    player.getY(),
                    player.getZ() + ship.velocity.z * TICK_SECONDS);
        }

        // 横方向のめり込みを押し戻す
        if (Math.abs(pushX) > EPS || Math.abs(pushZ) > EPS) {
            Vec3 push = ship.rotateToWorld(new Vec3(pushX, 0.0, pushZ));
            player.setPos(player.getX() + push.x, player.getY(), player.getZ() + push.z);
            Vec3 movement = player.getDeltaMovement();
            player.setDeltaMovement(0.0, movement.y, 0.0);
        }
    }
}
