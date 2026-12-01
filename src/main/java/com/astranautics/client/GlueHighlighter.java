package com.astranautics.client;

import com.astranautics.AstraNautics;
import com.astranautics.entity.PhysicsShip;
import com.astranautics.item.ModItems;
import com.astranautics.physics.GlueBrush;
import com.astranautics.physics.GlueCodec;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Vector3d;

import java.util.Set;

/**
 * The pale yellow glue marker, the way the original shows glue: hold glue and every painted cell
 * around you is outlined, and the area the brush would paint if you clicked now is outlined in the
 * same yellow but dimmer - so what you see before the click is exactly what gets glued.
 *
 * <p>Two sources are drawn, because glue can be in two places:
 * <ul>
 *   <li>glue on <b>ordinary blocks</b>, applied before the build is physical - that comes from
 *       the server's {@code GlueStore} through {@link ClientGlueData};</li>
 *   <li>glue on a <b>hull</b>, applied after assembly like the original's Honey Glue - that is
 *       decoded from the hull's own synced data and follows the hull as it moves.</li>
 * </ul>
 * Both use the same colour, so the marker looks the same before and after the lever is pulled.</p>
 *
 * <p>Drawn as lines in the world pass, so it costs one buffer batch per frame and nothing while
 * the glue is not in hand.</p>
 */
@Mod.EventBusSubscriber(modid = AstraNautics.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class GlueHighlighter {
    /** How far the marker reaches, in blocks. */
    private static final double RANGE = 48.0D;
    /** Pale yellow, the requested marker colour. */
    private static final float CELL_R = 1.0F, CELL_G = 0.97F, CELL_B = 0.55F, CELL_A = 0.85F;
    /** The area a click would paint right now: same hue, dimmer, so it reads as a preview. */
    private static final float PREVIEW_R = 1.0F, PREVIEW_G = 0.92F, PREVIEW_B = 0.40F, PREVIEW_A = 0.35F;
    /** The cell under the crosshair: nearly white. */
    private static final float HOT_R = 1.0F, HOT_G = 1.0F, HOT_B = 0.80F, HOT_A = 1.0F;

    private GlueHighlighter() {
    }

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.player == null) {
            return;
        }
        ItemStack main = minecraft.player.getMainHandItem();
        ItemStack off = minecraft.player.getOffhandItem();
        boolean holding = main.is(ModItems.GLUE.get()) || off.is(ModItems.GLUE.get());
        if (!holding) {
            return;
        }

        Camera camera = event.getCamera();
        Vec3 eye = camera.getPosition();
        AABB around = new AABB(eye, eye).inflate(RANGE);
        var ships = minecraft.level.getEntitiesOfClass(PhysicsShip.class, around);
        Set<BlockPos> worldCells = ClientGlueData.cells();
        if (ships.isEmpty() && worldCells.isEmpty() && minecraft.hitResult == null) {
            return;
        }

        // What the crosshair is on: a hull cell or an ordinary block.
        int hoveredShip = -1;
        BlockPos hoveredCell = null;
        Direction hoveredFace = null;
        if (minecraft.hitResult instanceof EntityHitResult entityHit
                && entityHit.getEntity() instanceof PhysicsShip ship) {
            BlockPos cell = ship.raycastCell(minecraft.player.getEyePosition(), minecraft.player.getLookAngle());
            if (cell != null) {
                hoveredShip = ship.getId();
                hoveredCell = cell;
                hoveredFace = ship.raycastFace(minecraft.player.getEyePosition(),
                        minecraft.player.getLookAngle());
            }
        }
        BlockPos hoveredBlock = null;
        if (minecraft.hitResult instanceof BlockHitResult blockHit) {
            hoveredBlock = blockHit.getBlockPos();
            hoveredFace = blockHit.getDirection();
        }

        MultiBufferSource.BufferSource buffers = minecraft.renderBuffers().bufferSource();
        VertexConsumer lines = buffers.getBuffer(RenderType.LINES);
        PoseStack pose = event.getPoseStack();
        pose.pushPose();
        pose.translate(-eye.x, -eye.y, -eye.z);

        // Glue on ordinary blocks: drawn in world coordinates, so it stays where it was painted.
        // A cell whose block is gone is not drawn at all - the mark must not hang in the air after
        // the build was assembled, mined or moved.
        for (BlockPos cell : worldCells) {
            if (minecraft.level.getBlockState(cell).isAir()) {
                continue;
            }
            boxWorld(lines, pose, cell, CELL_R, CELL_G, CELL_B, CELL_A);
        }

        // The brush preview: the same computation the server does on click.
        if (hoveredBlock != null && hoveredFace != null && !ClientGlueData.isGlued(hoveredBlock)) {
            Set<BlockPos> preview = GlueBrush.patch(hoveredBlock, hoveredFace, GlueBrush.RADIUS,
                    GlueBrush.MAX_CELLS, at -> !minecraft.level.getBlockState(at).isAir());
            for (BlockPos cell : preview) {
                boxWorld(lines, pose, cell, PREVIEW_R, PREVIEW_G, PREVIEW_B, PREVIEW_A);
            }
        }
        if (hoveredBlock != null && ClientGlueData.isGlued(hoveredBlock)) {
            boxWorld(lines, pose, hoveredBlock, HOT_R, HOT_G, HOT_B, HOT_A);
        }

        Vector3d center = new Vector3d();
        for (PhysicsShip ship : ships) {
            for (BlockPos cell : GlueCodec.decodeCells(ship.entityDataGlue())) {
                box(lines, pose, ship, cell, center, CELL_R, CELL_G, CELL_B, CELL_A);
            }
            if (ship.getId() == hoveredShip && hoveredCell != null) {
                box(lines, pose, ship, hoveredCell, center, HOT_R, HOT_G, HOT_B, HOT_A);
                if (hoveredFace != null && !ship.isGlued(hoveredCell)) {
                    for (BlockPos cell : GlueBrush.patch(hoveredCell, hoveredFace, GlueBrush.RADIUS,
                            GlueBrush.MAX_CELLS, ship::hasCell)) {
                        box(lines, pose, ship, cell, center, PREVIEW_R, PREVIEW_G, PREVIEW_B, PREVIEW_A);
                    }
                }
            }
        }

        pose.popPose();
        buffers.endBatch(RenderType.LINES);
    }

    /** Thin outline of one hull cell, slightly inflated so it is not hidden by the hull itself. */
    private static void box(VertexConsumer lines, PoseStack pose, PhysicsShip ship, BlockPos cell,
                            Vector3d scratch, float red, float green, float blue, float alpha) {
        if (!ship.hasCell(cell)) {
            return;
        }
        ship.worldCellCenter(cell, scratch);
        LevelRenderer.renderLineBox(pose, lines,
                cube(scratch.x, scratch.y, scratch.z).inflate(0.004D), red, green, blue, alpha);
    }

    /** Thin outline of one block of the world. */
    private static void boxWorld(VertexConsumer lines, PoseStack pose, BlockPos cell,
                                 float red, float green, float blue, float alpha) {
        LevelRenderer.renderLineBox(pose, lines,
                new AABB(cell).inflate(0.004D), red, green, blue, alpha);
    }

    private static AABB cube(double x, double y, double z) {
        return new AABB(x - 0.5D, y - 0.5D, z - 0.5D, x + 0.5D, y + 0.5D, z + 0.5D);
    }
}
