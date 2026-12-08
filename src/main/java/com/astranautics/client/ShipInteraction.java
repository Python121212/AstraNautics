package com.astranautics.client;

import java.util.Map;

import com.astranautics.AstraNautics;
import com.astranautics.network.ModNetwork;
import com.astranautics.network.ShipInteractPacket;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 構造体のブロックへの操作（クリック）。
 *
 * <p>構造体のブロックはワールドに無いので、視線でレイキャストして
 * どのブロックをクリックしたかをサーバーへ送る。</p>
 */
@Mod.EventBusSubscriber(modid = AstraNautics.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class ShipInteraction {

    private static final double REACH = 6.0;

    private ShipInteraction() {
    }

    @SubscribeEvent
    public static void onInteraction(InputEvent.InteractionKeyMappingTriggered event) {
        if (!event.isAttack() && !event.isUseItem()) {
            return;
        }

        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.screen != null) {
            return;
        }

        Vec3 eye = mc.player.getEyePosition(1.0F);
        Vec3 direction = mc.player.getViewVector(1.0F).normalize();
        ResourceLocation dimension = mc.level.dimension().location();

        ClientShip bestShip = null;
        BlockPos bestPos = null;
        double bestDistance = REACH;

        for (ClientShip ship : ClientShipManager.get().ships()) {
            if (!ship.dimension.equals(dimension)) {
                continue;
            }
            double limit = REACH + 32.0;
            if (ship.position.distanceToSqr(eye) > limit * limit) {
                continue;
            }

            Vec3 origin = ship.toLocal(eye);
            Vec3 localDirection = ship.rotateToLocal(direction);

            for (Map.Entry<BlockPos, BlockState> entry : ship.blocks.entrySet()) {
                BlockPos pos = entry.getKey();
                double distance = rayBox(
                        origin, localDirection,
                        pos.getX() - ship.com.x,
                        pos.getY() - ship.com.y,
                        pos.getZ() - ship.com.z);
                if (distance >= 0.0 && distance < bestDistance) {
                    bestDistance = distance;
                    bestShip = ship;
                    bestPos = pos;
                }
            }
        }

        if (bestShip == null || bestPos == null) {
            return;
        }

        // バニラ側の処理（ブロック破壊・設置・攻撃）を止めて、構造体操作として送る
        event.setCanceled(true);
        if (event.isAttack()) {
            mc.player.swing(InteractionHand.MAIN_HAND);
        }
        ModNetwork.toServer(new ShipInteractPacket(bestShip.id, bestPos, event.isAttack()));
    }

    /**
     * レイと軸平行ボックス（1m 立方体）の交差判定。ヒットした距離を返す（無ければ -1）。
     */
    private static double rayBox(Vec3 origin, Vec3 direction, double bx, double by, double bz) {
        double minX = bx;
        double minY = by;
        double minZ = bz;
        double maxX = bx + 1.0;
        double maxY = by + 1.0;
        double maxZ = bz + 1.0;

        double tMin = 0.0;
        double tMax = REACH;

        double[] o = {origin.x, origin.y, origin.z};
        double[] d = {direction.x, direction.y, direction.z};
        double[] lo = {minX, minY, minZ};
        double[] hi = {maxX, maxY, maxZ};

        for (int axis = 0; axis < 3; axis++) {
            if (Math.abs(d[axis]) < 1.0e-9) {
                if (o[axis] < lo[axis] || o[axis] > hi[axis]) {
                    return -1.0;
                }
                continue;
            }
            double t1 = (lo[axis] - o[axis]) / d[axis];
            double t2 = (hi[axis] - o[axis]) / d[axis];
            if (t1 > t2) {
                double tmp = t1;
                t1 = t2;
                t2 = tmp;
            }
            tMin = Math.max(tMin, t1);
            tMax = Math.min(tMax, t2);
            if (tMin > tMax) {
                return -1.0;
            }
        }
        return tMin;
    }
}
