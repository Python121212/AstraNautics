package com.astranautics.client;

import com.astranautics.block.PropellerBlock;
import com.astranautics.entity.PhysicsShip;
import com.astranautics.physics.HullCracks;
import com.astranautics.physics.ShipStructure;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.astranautics.config.AstraConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.ModelBakery;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.model.data.ModelData;
import org.joml.Matrix4f;
import org.joml.Quaterniond;
import org.joml.Quaternionf;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;


/**
 * Renders a physics ship by drawing every voxel with the ship's orientation.
 */
public class PhysicsShipRenderer extends EntityRenderer<PhysicsShip> {
    private static final ResourceLocation FALLBACK_TEXTURE =
            new ResourceLocation("minecraft", "textures/block/stone.png");

    /** Baked hulls, so a frame is a few draw calls instead of one per block. */
    private final HullMeshes meshes = new HullMeshes();
    /** Flattened draw lists, one per hull, so a frame does no map lookups. */
    private final Map<Integer, HullDrawList> drawLists =
            new LinkedHashMap<Integer, HullDrawList>(16, 0.75F, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<Integer, HullDrawList> eldest) {
                    return this.size() > 8;
                }
            };

    /**
     * The blocks of one hull in flat arrays: state, and centre relative to the centre of mass.
     *
     * <p>Walking the structure's map every frame means a hash lookup and a handful of BlockPos
     * accessor calls per voxel; on a hull of a few thousand blocks that is the bulk of the time
     * the renderer spends before it even starts drawing. The list only changes when the hull
     * does.</p>
     */
    private static final class HullDrawList {
        final ShipStructure structure;
        final BlockState[] states;
        final double[] offsets;

        HullDrawList(ShipStructure structure) {
            Vector3d centerOfMass = structure.getCenterOfMass();
            int count = structure.surfaceVoxels().size();
            this.structure = structure;
            this.states = new BlockState[count];
            this.offsets = new double[count * 3];
            int index = 0;
            for (BlockPos local : structure.surfaceVoxels()) {
                BlockState state = structure.voxels().get(local);
                if (state == null || state.isAir()) {
                    continue;
                }
                this.states[index] = state;
                this.offsets[index * 3] = local.getX() - centerOfMass.x;
                this.offsets[index * 3 + 1] = local.getY() - centerOfMass.y;
                this.offsets[index * 3 + 2] = local.getZ() - centerOfMass.z;
                index++;
            }
        }

        int size() {
            return this.states.length;
        }
    }

    private HullDrawList drawList(PhysicsShip entity, ShipStructure structure) {
        HullDrawList list = this.drawLists.get(entity.getId());
        if (list == null || list.structure != structure) {
            list = new HullDrawList(structure);
            this.drawLists.put(entity.getId(), list);
        }
        return list;
    }
    /** The propellers of the structure the arrows were last worked out for. */
    private ShipStructure arrowStructure;
    private List<ThrustArrow> arrows = List.of();

    public PhysicsShipRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    /** Where one propeller pushes, and how brightly to draw it. */
    private record ThrustArrow(BlockPos cell, Direction facing, boolean powered) {
    }

    /**
     * A red arrow out of every propeller, pointing the way it pushes.
     *
     * <p>A hull is a block grid, so a propeller's orientation is only visible as a texture on
     * one face; with a dozen of them bolted on it is impossible to tell which way a ship will
     * go. The arrow is drawn in the ship's own frame, so it tilts and rolls with the hull.</p>
     */
    private void renderThrustArrows(ShipStructure structure, Vector3d centerOfMass,
                                    PoseStack poseStack, MultiBufferSource bufferSource) {
        if (this.arrows.isEmpty()) {
            if (structure.thrusters().isEmpty()) {
                return;
            }
        }
        VertexConsumer lines = bufferSource.getBuffer(RenderType.lines());
        Matrix4f matrix = poseStack.last().pose();

        for (ThrustArrow arrow : this.arrows) {
            BlockPos local = arrow.cell();
            Direction facing = arrow.facing();
            boolean powered = arrow.powered();
            double dx = facing.getStepX();
            double dz = facing.getStepZ();

            double cx = local.getX() + 0.5D - centerOfMass.x;
            double cy = local.getY() + 0.5D - centerOfMass.y;
            double cz = local.getZ() + 0.5D - centerOfMass.z;

            // Start just outside the blade, so the arrow reads as "out of this face".
            double startX = cx + dx * 0.55D;
            double startZ = cz + dz * 0.55D;
            double endX = cx + dx * 1.35D;
            double endZ = cz + dz * 1.35D;

            float r = powered ? 1.0F : 0.62F;
            float g = powered ? 0.16F : 0.10F;
            float b = powered ? 0.16F : 0.10F;
            float a = powered ? 1.0F : 0.75F;

            arrowLine(lines, matrix, startX, cy, startZ, endX, cy, endZ, r, g, b, a);
            // Two barbs make the head, in the horizontal plane, plus a small cross at the tail.
            double perpX = -dz;
            double perpZ = dx;
            arrowLine(lines, matrix, endX, cy, endZ,
                    endX - dx * 0.28D + perpX * 0.22D, cy, endZ - dz * 0.28D + perpZ * 0.22D, r, g, b, a);
            arrowLine(lines, matrix, endX, cy, endZ,
                    endX - dx * 0.28D - perpX * 0.22D, cy, endZ - dz * 0.28D - perpZ * 0.22D, r, g, b, a);
            arrowLine(lines, matrix, startX, cy - 0.2D, startZ, startX, cy + 0.2D, startZ, r, g, b, a);
        }
    }

    /**
     * The vanilla destroy-stage overlay on a voxel that is being mined.
     *
     * <p>A hull is an entity, so the vanilla {@code destroyingBlocks} map never sees it and nothing
     * cracks while the pickaxe swings. The server sends the real progress ({@code MineState}); this
     * draws the same ten crack stages a block would get, on any voxel being mined - the local
     * player's and everyone else's.</p>
     *
     * <p>The overlay is drawn with the crumbling buffer and a tiny inflation, because the crack is
     * coplanar with the block face it sits on.</p>
     */
    private void renderCracks(PhysicsShip entity, ShipStructure structure, Vector3d centerOfMass,
                              PoseStack poseStack) {
        var cracks = ClientMiningHandler.cracks(entity.getId());
        if (cracks.isEmpty()) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) {
            return;
        }
        BlockRenderDispatcher dispatcher = minecraft.getBlockRenderer();
        // The crack is rendered as a model, and the renderer culls faces against the block at the
        // position it is given. The hull is not in the world, so pass a position that is air (the
        // camera) - otherwise a solid neighbour would cull the very faces that are visible.
        BlockPos air = BlockPos.containing(minecraft.gameRenderer.getMainCamera().getPosition());

        for (var crack : cracks) {
            BlockPos cell = crack.getKey();
            BlockState state = structure.voxels().get(cell);
            if (state == null || state.isAir()) {
                continue;
            }
            int stage = HullCracks.stage(crack.getValue());
            VertexConsumer consumer = minecraft.renderBuffers().crumblingBufferSource()
                    .getBuffer(ModelBakery.DESTROY_TYPES.get(stage));

            poseStack.pushPose();
            poseStack.translate(
                    cell.getX() + 0.5D - centerOfMass.x,
                    cell.getY() + 0.5D - centerOfMass.y,
                    cell.getZ() + 0.5D - centerOfMass.z);
            poseStack.translate(-0.5D, -0.5D, -0.5D);
            poseStack.translate(-0.002D, -0.002D, -0.002D);
            poseStack.scale(1.004F, 1.004F, 1.004F);
            dispatcher.renderBreakingTexture(state, air, minecraft.level, poseStack, consumer,
                    ModelData.EMPTY);
            poseStack.popPose();
        }
        minecraft.renderBuffers().crumblingBufferSource().endBatch();
    }

    /**
     * The propellers of a hull, worked out once per structure.
     *
     * <p>This used to scan every voxel of the hull once per frame just to find out whether there
     * was anything to draw, which on a large ship is thousands of map lookups per frame for a list
     * that only changes when the hull does.</p>
     */
    private List<ThrustArrow> arrowsOf(ShipStructure structure) {
        if (this.arrowStructure != structure) {
            List<ThrustArrow> found = new ArrayList<>();
            for (BlockPos local : structure.surfaceVoxels()) {
                BlockState state = structure.voxels().get(local);
                if (state == null || !(state.getBlock() instanceof PropellerBlock)) {
                    continue;
                }
                found.add(new ThrustArrow(local,
                        state.getValue(PropellerBlock.FACING),
                        state.getValue(PropellerBlock.POWERED)));
            }
            this.arrows = found;
            this.arrowStructure = structure;
        }
        return this.arrows;
    }

    private static void arrowLine(VertexConsumer lines, Matrix4f matrix,
                                  double x1, double y1, double z1,
                                  double x2, double y2, double z2,
                                  float r, float g, float b, float a) {
        float nx = (float) (x2 - x1);
        float ny = (float) (y2 - y1);
        float nz = (float) (z2 - z1);
        float length = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (length < 1.0E-6F) {
            return;
        }
        nx /= length;
        ny /= length;
        nz /= length;
        lines.vertex(matrix, (float) x1, (float) y1, (float) z1).color(r, g, b, a).normal(nx, ny, nz).endVertex();
        lines.vertex(matrix, (float) x2, (float) y2, (float) z2).color(r, g, b, a).normal(nx, ny, nz).endVertex();
    }

    @Override
    public ResourceLocation getTextureLocation(PhysicsShip entity) {
        return FALLBACK_TEXTURE;
    }

    /**
     * The light a hull should be drawn with.
     *
     * <p>Vanilla samples an entity's light at its own position, which for a ship is its centre of
     * mass - inside the hull. A hull with a deck over that point has no sky light there, so every
     * block was lit as if it were sealed in a box and the whole ship came out black. The blocks a
     * player sees are the outside ones, so the light just above the hull's top is the one that
     * belongs to them; the hull's own light is kept when it is brighter (a ship in a lit hold).</p>
     */
    private static int hullLight(PhysicsShip entity, int packedLight) {
        net.minecraft.world.level.Level level = entity.level();
        AABB box = entity.getBoundingBox();
        BlockPos above = BlockPos.containing(
                box.getCenter().x, box.maxY + 0.25D, box.getCenter().z);
        int outside = net.minecraft.client.renderer.LevelRenderer.getLightColor(level, above);
        int block = Math.max(LightTexture.block(packedLight), LightTexture.block(outside));
        int sky = Math.max(LightTexture.sky(packedLight), LightTexture.sky(outside));
        return LightTexture.pack(block, sky);
    }

    @Override
    public void render(PhysicsShip entity, float entityYaw, float partialTick, PoseStack poseStack,
                       MultiBufferSource bufferSource, int packedLight) {
        ShipStructure structure = entity.getStructure();
        if (structure == null || structure.voxels().isEmpty()) {
            return;
        }

        int renderDistance = AstraConfig.HULL_RENDER_DISTANCE.get();
        if (renderDistance > 0) {
            Vec3 camera = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
            if (camera.distanceToSqr(entity.getX(), entity.getY(), entity.getZ())
                    > (double) renderDistance * renderDistance) {
                // Far enough away that the hull is a speck: drawing thousands of blocks for it is
                // the single most expensive thing this mod does on a weak device.
                return;
            }
        }

        long started = System.nanoTime();
        BlockRenderDispatcher dispatcher = Minecraft.getInstance().getBlockRenderer();
        Quaterniond orientation = entity.getRenderOrientation(partialTick);
        Vector3d centerOfMass = structure.getCenterOfMass();
        int light = hullLight(entity, packedLight);

        poseStack.pushPose();
        poseStack.mulPose(new Quaternionf((float) orientation.x, (float) orientation.y,
                (float) orientation.z, (float) orientation.w));

        // The hull is baked into buffers once and then drawn with a handful of calls. That is the
        // whole cost of a frame for a large ship; drawing block by block costs one draw call and
        // hundreds of bytes per block, every frame. If baking is unavailable the old path runs.
        if (!this.meshes.draw(entity, structure, centerOfMass, light, poseStack)) {
            // Only surface voxels can be seen - rendering the interior would multiply the
            // draw calls of a solid structure for pixels that are always hidden.
            HullDrawList list = this.drawList(entity, structure);
            for (int i = 0; i < list.size(); i++) {
                BlockState state = list.states[i];
                if (state == null) {
                    continue;
                }
                poseStack.pushPose();
                poseStack.translate(list.offsets[i * 3], list.offsets[i * 3 + 1],
                        list.offsets[i * 3 + 2]);
                dispatcher.renderSingleBlock(state, poseStack, bufferSource,
                        light, OverlayTexture.NO_OVERLAY);
                poseStack.popPose();
            }
        }

        this.renderCracks(entity, structure, centerOfMass, poseStack);

        this.arrowsOf(structure);
        this.renderThrustArrows(structure, centerOfMass, poseStack, bufferSource);
        this.meshes.prune(entity.level());

        poseStack.popPose();
        super.render(entity, entityYaw, partialTick, poseStack, bufferSource, packedLight);
        ClientPerfStats.recordHull((System.nanoTime() - started) * 1.0E-6D,
                structure.voxels().size());
    }
}
