package com.astranautics.client;

import com.astranautics.AstraNautics;
import com.astranautics.entity.PhysicsShip;
import com.astranautics.item.GlueItem;
import com.astranautics.item.ModItems;
import com.astranautics.physics.GlueBrush;
import com.astranautics.physics.GlueRange;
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

    /** Most cells the preview flood fill will walk (the server allows far more). */
    private static final int PREVIEW_CELLS = 4096;
    /** Most outlines drawn for one preview: a wireframe each costs 12 lines, and this also has to
     *  run on a phone. The count is what matters, and it is accurate up to a few thousand. */
    private static final int PREVIEW_DRAWN = 1200;

    private static BlockPos cachedStart;
    private static BlockPos cachedEnd;
    private static Set<BlockPos> cachedWorld;
    private static Set<BlockPos> cachedHull;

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
        ItemStack glue = main.is(ModItems.GLUE.get()) ? main
                : off.is(ModItems.GLUE.get()) ? off : ItemStack.EMPTY;
        if (glue.isEmpty()) {
            return;
        }
        int mode = GlueItem.modeOf(glue);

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

        // Brush mode: the patch the click would paint, from the same function the server runs.
        BlockPos start = mode == GlueItem.MODE_RANGE ? ClientGlueSelection.start() : null;
        if (mode == GlueItem.MODE_BRUSH && hoveredBlock != null && hoveredFace != null) {
            for (BlockPos cell : GlueBrush.patch(hoveredBlock, hoveredFace, GlueBrush.RADIUS,
                    GlueBrush.MAX_CELLS, at -> !minecraft.level.getBlockState(at).isAir())) {
                if (!ClientGlueData.isGlued(cell)) {
                    boxWorld(lines, pose, cell, PREVIEW_R, PREVIEW_G, PREVIEW_B, PREVIEW_A);
                }
            }
        }

        // The range being marked: the start click, the box it would make with the block under the
        // crosshair, and - most important - the blocks that box would actually glue.
        //
        // The box alone is not enough: a range around a build standing on grass also glues the
        // ground that is connected to either end, which is how "I only glued my ship" turned into
        // "the whole floor came with it and left a crater". Showing the cells makes that visible
        // before the second click.
        boolean hullSelection = start != null && !ClientGlueSelection.isWorldSelection();
        if (start != null && !hullSelection) {
            boxWorld(lines, pose, start, HOT_R, HOT_G, HOT_B, HOT_A);
            if (hoveredBlock != null) {
                int drawn = 0;
                for (BlockPos cell : worldRange(start, hoveredBlock, minecraft.level)) {
                    if (drawn >= PREVIEW_DRAWN) {
                        break;
                    }
                    if (ClientGlueData.isGlued(cell)) {
                        continue;
                    }
                    boxWorld(lines, pose, cell, PREVIEW_R, PREVIEW_G, PREVIEW_B, PREVIEW_A);
                    drawn++;
                }
                rangeBoxWorld(lines, pose, start, hoveredBlock, PREVIEW_R, PREVIEW_G, PREVIEW_B,
                        PREVIEW_A);
            }
        }
        if (hoveredBlock != null && ClientGlueData.isGlued(hoveredBlock)) {
            boxWorld(lines, pose, hoveredBlock, HOT_R, HOT_G, HOT_B, HOT_A);
        }

        Vector3d center = new Vector3d();
        for (PhysicsShip ship : ships) {
            for (BlockPos cell : ship.glueCells()) {
                box(lines, pose, ship, cell, center, CELL_R, CELL_G, CELL_B, CELL_A);
            }
            if (ship.getId() == hoveredShip && hoveredCell != null) {
                box(lines, pose, ship, hoveredCell, center, HOT_R, HOT_G, HOT_B, HOT_A);
                if (mode == GlueItem.MODE_BRUSH && hoveredFace != null) {
                    for (BlockPos cell : GlueBrush.patch(hoveredCell, hoveredFace, GlueBrush.RADIUS,
                            GlueBrush.MAX_CELLS, ship::hasCell)) {
                        if (!ship.isGlued(cell)) {
                            box(lines, pose, ship, cell, center, PREVIEW_R, PREVIEW_G, PREVIEW_B,
                                    PREVIEW_A);
                        }
                    }
                }
            }
            // The range being marked on this hull, in the hull's own frame.
            if (start != null && ClientGlueSelection.owner() == ship.getId()) {
                box(lines, pose, ship, start, center, HOT_R, HOT_G, HOT_B, HOT_A);
                if (ship.getId() == hoveredShip && hoveredCell != null) {
                    for (BlockPos cell : hullRange(start, hoveredCell, ship)) {
                        if (!ship.isGlued(cell)) {
                            box(lines, pose, ship, cell, center, PREVIEW_R, PREVIEW_G, PREVIEW_B,
                                    PREVIEW_A);
                        }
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

    /** The twelve edges of the box between two blocks, in world space. */
    private static void rangeBoxWorld(VertexConsumer lines, PoseStack pose, BlockPos a, BlockPos b,
                                      float red, float green, float blue, float alpha) {
        AABB box = new AABB(
                Math.min(a.getX(), b.getX()), Math.min(a.getY(), b.getY()), Math.min(a.getZ(), b.getZ()),
                Math.max(a.getX(), b.getX()) + 1.0D, Math.max(a.getY(), b.getY()) + 1.0D,
                Math.max(a.getZ(), b.getZ()) + 1.0D).inflate(0.004D);
        LevelRenderer.renderLineBox(pose, lines, box, red, green, blue, alpha);
    }

    /** The twelve edges of the box between two hull cells, in the hull's own frame. */
    private static void rangeBox(VertexConsumer lines, PoseStack pose, PhysicsShip ship,
                                 BlockPos a, BlockPos b, Vector3d scratch,
                                 float red, float green, float blue, float alpha) {
        Vector3d from = new Vector3d();
        Vector3d to = new Vector3d();
        ship.worldCellCenter(a, from);
        ship.worldCellCenter(b, to);
        AABB box = new AABB(
                Math.min(from.x, to.x) - 0.5D, Math.min(from.y, to.y) - 0.5D, Math.min(from.z, to.z) - 0.5D,
                Math.max(from.x, to.x) + 0.5D, Math.max(from.y, to.y) + 0.5D,
                Math.max(from.z, to.z) + 0.5D).inflate(0.004D);
        LevelRenderer.renderLineBox(pose, lines, box, red, green, blue, alpha);
    }

    /**
     * The blocks the world range would glue, cached: the flood fill walks up to a few thousand
     * blocks, so it runs when the selection moves, not on every frame.
     */
    private static Set<BlockPos> worldRange(BlockPos start, BlockPos end,
                                            net.minecraft.world.level.BlockGetter level) {
        if (start.equals(cachedStart) && end.equals(cachedEnd) && cachedWorld != null) {
            return cachedWorld;
        }
        // Same rule as the server, with the client's copy of the world: something with a collision
        // shape, inside the box, reachable from either end. Capped so the preview cannot stall the
        // frame on an absurd selection (the server caps the real one too).
        Set<BlockPos> cells = GlueRange.resolve(start, end, at -> {
            net.minecraft.world.level.block.state.BlockState state = level.getBlockState(at);
            return !state.isAir() && !state.getCollisionShape(level, at).isEmpty();
        }, PREVIEW_CELLS);
        cachedStart = start.immutable();
        cachedEnd = end.immutable();
        cachedWorld = cells;
        cachedHull = null;
        return cells;
    }

    /** The hull cells the hull range would glue, cached like {@link #worldRange}. */
    private static Set<BlockPos> hullRange(BlockPos start, BlockPos end, PhysicsShip ship) {
        if (start.equals(cachedStart) && end.equals(cachedEnd) && cachedHull != null) {
            return cachedHull;
        }
        Set<BlockPos> cells = GlueRange.resolve(start, end, ship::hasCell, PREVIEW_CELLS);
        cachedStart = start.immutable();
        cachedEnd = end.immutable();
        cachedHull = cells;
        cachedWorld = null;
        return cells;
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
