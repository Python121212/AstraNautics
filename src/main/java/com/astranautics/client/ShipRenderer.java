package com.astranautics.client;

import java.util.Collection;
import java.util.Map;

import com.astranautics.AstraNautics;
import com.mojang.blaze3d.vertex.PoseStack;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.model.data.ModelData;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Quaternionf;

/**
 * 構造体（サブレベル）のブロック描画。
 *
 * <p>Phase 0 は「1 ブロックずつ描く」素朴な実装。
 * Phase 1 以降でメッシュ化・チャンク単位バッチに置き換える。</p>
 */
@Mod.EventBusSubscriber(modid = AstraNautics.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class ShipRenderer {

    private static final double MAX_RENDER_DISTANCE_SQ = 512.0 * 512.0;

    private ShipRenderer() {
    }

    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) {
            return;
        }

        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            return;
        }

        Collection<ClientShip> ships = ClientShipManager.get().ships();
        if (ships.isEmpty()) {
            return;
        }

        Vec3 camera = event.getCamera().getPosition();
        float partialTick = event.getPartialTick();
        ResourceLocation dimension = mc.level.dimension().location();
        PoseStack pose = event.getPoseStack();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        BlockRenderDispatcher dispatcher = mc.getBlockRenderer();

        for (ClientShip ship : ships) {
            if (!ship.dimension.equals(dimension)) {
                continue;
            }

            Vec3 pos = ship.prevPosition.lerp(ship.position, partialTick);
            if (pos.distanceToSqr(camera) > MAX_RENDER_DISTANCE_SQ) {
                continue;
            }

            Quaternionf rot = new Quaternionf(ship.prevRotation).slerp(ship.rotation, partialTick);
            // 光源は構造体の中心で代表させる（Phase 0 の簡略化）
            int packedLight = LevelRenderer.getLightColor(mc.level, BlockPos.containing(pos));

            pose.pushPose();
            pose.translate(pos.x - camera.x, pos.y - camera.y, pos.z - camera.z);
            pose.mulPose(rot);

            for (Map.Entry<BlockPos, BlockState> entry : ship.blocks.entrySet()) {
                BlockPos bp = entry.getKey();
                pose.pushPose();
                pose.translate(bp.getX() - ship.com.x, bp.getY() - ship.com.y, bp.getZ() - ship.com.z);
                dispatcher.renderSingleBlock(entry.getValue(), pose, buffers, packedLight,
                        OverlayTexture.NO_OVERLAY, ModelData.EMPTY, RenderType.solid());
                pose.popPose();
            }

            pose.popPose();
        }

        buffers.endBatch();
    }
}
