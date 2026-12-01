package com.astranautics.client;

import com.astranautics.AstraNautics;
import com.astranautics.entity.PhysicsShip;
import com.astranautics.item.ModItems;
import com.astranautics.physics.GlueCodec;
import com.astranautics.physics.HullGraph;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.joml.Vector3d;
import org.joml.Vector3f;

import java.util.Set;

/**
 * The pale yellow glue marker, the way Create shows where glue is: hold glue and every bonded
 * cell around you is outlined, a thin line runs between the two ends of each bond, and the cell
 * under the crosshair (plus the first click that is waiting for its partner) is lit brighter.
 *
 * <p>Two sources are drawn, because glue can be in two places:
 * <ul>
 *   <li>glue on <b>ordinary blocks</b>, applied before the build is physical - that comes from
 *       the server's {@code GlueStore} through {@link ClientGlueData};</li>
 *   <li>glue on a <b>hull</b>, applied after assembly like the original's Honey Glue - that is
 *       decoded from the hull's own synced data and follows the hull as it moves.</li>
 * </ul>
 * Both use the same colour and the same bond distance, so the marker looks the same before and
 * after the lever is pulled.</p>
 *
 * <p>Drawn as lines in the world pass, so it costs one buffer batch per frame and nothing while
 * the glue is not in hand.</p>
 */
@Mod.EventBusSubscriber(modid = AstraNautics.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class GlueHighlighter {
    /** How far the marker reaches, in blocks. */
    private static final double RANGE = 48.0D;
    /** Pale yellow, the requested marker colour. */
    private static final float BOND_R = 1.0F, BOND_G = 0.97F, BOND_B = 0.55F, BOND_A = 0.85F;
    /** The thin line between the two ends of a bond: a shade deeper so it reads on the outline. */
    private static final float LINK_R = 1.0F, LINK_G = 0.88F, LINK_B = 0.30F, LINK_A = 0.55F;
    /** The cell under the crosshair and the pending first point: nearly white. */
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
        Set<HullGraph.Bond> worldBonds = ClientGlueData.bonds();
        if (ships.isEmpty() && worldBonds.isEmpty()) {
            return;
        }

        // Hovered cell: a hull voxel or an ordinary block, whichever the crosshair is on.
        int hoveredShip = -1;
        BlockPos hoveredCell = null;
        if (minecraft.hitResult instanceof EntityHitResult entityHit
                && entityHit.getEntity() instanceof PhysicsShip ship) {
            BlockPos cell = ship.raycastCell(minecraft.player.getEyePosition(), minecraft.player.getLookAngle());
            if (cell != null) {
                hoveredShip = ship.getId();
                hoveredCell = cell;
            }
        }
        BlockPos hoveredBlock = minecraft.hitResult instanceof BlockHitResult blockHit
                ? blockHit.getBlockPos() : null;

        MultiBufferSource.BufferSource buffers = minecraft.renderBuffers().bufferSource();
        VertexConsumer lines = buffers.getBuffer(RenderType.LINES);
        PoseStack pose = event.getPoseStack();
        pose.pushPose();
        pose.translate(-eye.x, -eye.y, -eye.z);
        Matrix4f matrix = pose.last().pose();

        // Glue on ordinary blocks: drawn in world coordinates, so it stays where it was painted.
        // A bond whose blocks are no longer there is not drawn at all - the mark must not hang in
        // the air after the build was assembled, mined or moved.
        for (HullGraph.Bond bond : worldBonds) {
            if (!blocksExist(minecraft.level, bond)) {
                continue;
            }
            boxWorld(lines, pose, bond.a(), BOND_R, BOND_G, BOND_B, BOND_A);
            boxWorld(lines, pose, bond.b(), BOND_R, BOND_G, BOND_B, BOND_A);
            linkWorld(lines, matrix, centerOf(bond.a()), centerOf(bond.b()), LINK_R, LINK_G, LINK_B, LINK_A);
        }
        if (hoveredBlock != null && ClientGlueData.isBonded(hoveredBlock)) {
            boxWorld(lines, pose, hoveredBlock, HOT_R, HOT_G, HOT_B, HOT_A);
        }
        if (ClientGlueHook.isWorldSelection()) {
            BlockPos pending = ClientGlueHook.selectedCell();
            if (pending != null) {
                boxWorld(lines, pose, pending, HOT_R, HOT_G, HOT_B, HOT_A);
                if (hoveredBlock != null && !hoveredBlock.equals(pending)) {
                    linkWorld(lines, matrix, centerOf(pending), centerOf(hoveredBlock),
                            LINK_R, LINK_G, LINK_B, LINK_A);
                }
            }
        }

        Vector3d center = new Vector3d();
        for (PhysicsShip ship : ships) {
            Set<HullGraph.Bond> bonds = GlueCodec.decode(ship.entityDataGlue());
            for (HullGraph.Bond bond : bonds) {
                box(lines, pose, ship, bond.a(), center, BOND_R, BOND_G, BOND_B, BOND_A);
                box(lines, pose, ship, bond.b(), center, BOND_R, BOND_G, BOND_B, BOND_A);
                link(lines, matrix, ship, bond, center, LINK_R, LINK_G, LINK_B, LINK_A);
            }
            if (ship.getId() == hoveredShip && hoveredCell != null) {
                box(lines, pose, ship, hoveredCell, center, HOT_R, HOT_G, HOT_B, HOT_A);
            }
            if (!ClientGlueHook.isWorldSelection() && ship.getId() == ClientGlueHook.selectedShipId()) {
                BlockPos pending = ClientGlueHook.selectedCell();
                if (pending != null) {
                    box(lines, pose, ship, pending, center, HOT_R, HOT_G, HOT_B, HOT_A);
                    if (hoveredCell != null && ship.getId() == hoveredShip
                            && !hoveredCell.equals(pending)) {
                        link(lines, matrix, ship, HullGraph.Bond.of(pending, hoveredCell), center,
                                LINK_R, LINK_G, LINK_B, LINK_A);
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

    /** The thin line from one end of a bond to the other, for a hull cell. */
    private static void link(VertexConsumer lines, Matrix4f matrix, PhysicsShip ship,
                             HullGraph.Bond bond, Vector3d scratch,
                             float red, float green, float blue, float alpha) {
        if (!ship.hasCell(bond.a()) || !ship.hasCell(bond.b())) {
            return;
        }
        Vector3d from = new Vector3d();
        ship.worldCellCenter(bond.a(), from);
        ship.worldCellCenter(bond.b(), scratch);
        line(lines, matrix, from.x, from.y, from.z, scratch.x, scratch.y, scratch.z,
                red, green, blue, alpha);
    }

    /** The thin line from one end of a bond to the other, for blocks of the world. */
    private static void linkWorld(VertexConsumer lines, Matrix4f matrix, Vector3d from, Vector3d to,
                                  float red, float green, float blue, float alpha) {
        line(lines, matrix, from.x, from.y, from.z, to.x, to.y, to.z, red, green, blue, alpha);
    }

    private static void line(VertexConsumer lines, Matrix4f matrix,
                             double ax, double ay, double az, double bx, double by, double bz,
                             float red, float green, float blue, float alpha) {
        Vector3f direction = new Vector3f(
                (float) (bx - ax), (float) (by - ay), (float) (bz - az));
        if (direction.lengthSquared() < 1.0E-6F) {
            return;
        }
        direction.normalize();
        lines.vertex(matrix, (float) ax, (float) ay, (float) az)
                .color(red, green, blue, alpha).normal(direction.x, direction.y, direction.z).endVertex();
        lines.vertex(matrix, (float) bx, (float) by, (float) bz)
                .color(red, green, blue, alpha).normal(direction.x, direction.y, direction.z).endVertex();
    }

    /** Both ends of a bond must still be blocks; air means the glue is stale. */
    private static boolean blocksExist(net.minecraft.world.level.Level level, HullGraph.Bond bond) {
        return !level.getBlockState(bond.a()).isAir() && !level.getBlockState(bond.b()).isAir();
    }

    /** Centre of a world block, as a scratch vector. */
    private static Vector3d centerOf(BlockPos cell) {
        return new Vector3d(cell.getX() + 0.5D, cell.getY() + 0.5D, cell.getZ() + 0.5D);
    }

    private static AABB cube(double x, double y, double z) {
        return new AABB(x - 0.5D, y - 0.5D, z - 0.5D, x + 0.5D, y + 0.5D, z + 0.5D);
    }
}
