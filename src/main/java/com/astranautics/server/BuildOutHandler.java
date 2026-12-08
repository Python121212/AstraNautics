package com.astranautics.server;

import com.astranautics.AstraNautics;
import com.astranautics.ship.Ship;
import com.astranautics.ship.ShipManager;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 建て増し（構造体へのブロック追加）。
 *
 * <p>物理化済みの構造体に接してブロックを置くと、そのブロックはワールドから
 * 構造体側へ移り、1 つの剛体として一緒に動く（参考仕様の "add blocks to
 * blocks that have already been physically transformed"）。</p>
 */
@Mod.EventBusSubscriber(modid = AstraNautics.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class BuildOutHandler {

    /** 追加できる距離の二乗 [m^2]。 */
    private static final double MAX_DISTANCE_SQ = 12.0 * 12.0;
    /** 構造体 1 つあたりの上限ブロック数。 */
    private static final int MAX_BLOCKS = 512;

    private BuildOutHandler() {
    }

    @SubscribeEvent
    public static void onEntityPlace(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        Entity entity = event.getEntity();
        if (entity == null) {
            return;
        }

        BlockState placed = event.getPlacedBlock();
        if (placed.isAir() || placed.hasBlockEntity()) {
            return;
        }

        BlockPos pos = event.getPos();
        Vec3 center = Vec3.atCenterOf(pos);

        for (Ship ship : ShipManager.get(level).ships()) {
            if (ship.getPosition().distanceToSqr(center) > MAX_DISTANCE_SQ) {
                continue;
            }
            BlockPos localPos = ship.toLocalBlock(pos);
            if (ship.hasBlock(localPos) || !ship.isAdjacentToStructure(localPos)) {
                continue;
            }
            if (ship.getBlocks().size() >= MAX_BLOCKS) {
                return;
            }

            // 設置処理が終わってから、ワールド → 構造体へ移す
            level.getServer().execute(() -> {
                if (!level.getBlockState(pos).equals(placed)) {
                    return;
                }
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
                ship.addLocalBlock(localPos, placed);
                ShipManager.get(level).syncFull(ship);
            });
            return;
        }
    }
}
