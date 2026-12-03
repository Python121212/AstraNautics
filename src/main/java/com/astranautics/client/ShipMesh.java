package com.astranautics.client;

import com.astranautics.physics.ShipStructure;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Matrix4f;
import org.joml.Vector3d;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A hull baked into graphics buffers, one per {@link RenderType}, so a whole ship is a handful of
 * draw calls instead of one per block.
 *
 * <p>Drawing block by block costs about 700 bytes of vertex data per voxel per frame: a hull of a
 * few thousand blocks pushes megabytes through the vertex path sixty times a second, which is what
 * makes a big ship crawl on a phone. Baking turns that into a fixed cost paid once, and the frame
 * only re-uses the buffers. The vertices are written in the hull's own frame, centred on its centre
 * of mass, so the renderer only has to apply the ship's rotation.</p>
 *
 * <p>Lighting is sampled when the ship is baked, exactly the light the block-by-block path used,
 * so a hull keeps the light it had; the renderer re-bakes when the light around it changes.</p>
 */
final class ShipMesh implements AutoCloseable {
    /** Vertex bytes per voxel, roughly: 6 quads of 4 vertices of 32 bytes. */
    private static final int BYTES_PER_VOXEL = 768;
    private static final int MIN_CAPACITY = 1 << 12;

    private final Map<RenderType, VertexBuffer> layers = new LinkedHashMap<>();
    /** The format the vertices were written in, needed to re-point the attributes when drawing. */
    private VertexFormat format;

    private ShipMesh() {
    }

    /**
     * Renders every surface voxel of {@code structure} into buffers once.
     *
     * <p>Must run on the render thread: it touches the GL context. Anything that goes wrong is the
     * caller's to catch - it falls back to drawing block by block.</p>
     */
    static ShipMesh bake(ShipStructure structure, Vector3d centerOfMass, int packedLight) {
        BlockRenderDispatcher dispatcher = Minecraft.getInstance().getBlockRenderer();
        int capacity = Math.max(MIN_CAPACITY, structure.surfaceVoxels().size() * BYTES_PER_VOXEL);

        // One builder per render type (solid, cutout, translucent, ...): a hull can mix them, and
        // each type needs its own state set up when it is drawn.
        Map<RenderType, BufferBuilder> builders = new LinkedHashMap<>();
        MultiBufferSource source = type -> builders.computeIfAbsent(type, key -> {
            BufferBuilder builder = new BufferBuilder(capacity);
            builder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.BLOCK);
            return builder;
        });

        PoseStack poseStack = new PoseStack();
        for (BlockPos local : structure.surfaceVoxels()) {
            BlockState state = structure.voxels().get(local);
            if (state == null || state.isAir()) {
                continue;
            }
            poseStack.pushPose();
            poseStack.translate(
                    local.getX() - centerOfMass.x,
                    local.getY() - centerOfMass.y,
                    local.getZ() - centerOfMass.z);
            dispatcher.renderSingleBlock(state, poseStack, source, packedLight,
                    OverlayTexture.NO_OVERLAY);
            poseStack.popPose();
        }

        ShipMesh mesh = new ShipMesh();
        for (Map.Entry<RenderType, BufferBuilder> entry : builders.entrySet()) {
            BufferBuilder.RenderedBuffer rendered;
            try {
                rendered = entry.getValue().endOrDiscardIfEmpty();
            } catch (RuntimeException exception) {
                // A half-written batch would draw garbage; drop this layer instead.
                continue;
            }
            if (rendered == null) {
                continue;
            }
            mesh.format = rendered.drawState().format();
            VertexBuffer buffer = new VertexBuffer(VertexBuffer.Usage.STATIC);
            buffer.bind();
            try {
                buffer.upload(rendered);
            } finally {
                VertexBuffer.unbind();
            }
            mesh.layers.put(entry.getKey(), buffer);
        }
        return mesh;
    }

    boolean isEmpty() {
        return this.layers.isEmpty();
    }

    /** Draws the baked hull with the transform already on top of {@code poseStack}. */
    void draw(PoseStack poseStack) {
        Matrix4f modelView = poseStack.last().pose();
        Matrix4f projection = RenderSystem.getProjectionMatrix();
        // Whatever drew before us may have left a tint set; a hull is never tinted.
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        for (Map.Entry<RenderType, VertexBuffer> entry : this.layers.entrySet()) {
            RenderType type = entry.getKey();
            type.setupRenderState();
            try {
                entry.getValue().bind();
                // The block shader samples three textures: the block atlas, the overlay (which
                // decides how much of the vertex colour survives) and the lightmap. RenderType
                // only binds the first, and the other two are whatever was drawn before us.
                Minecraft minecraft = Minecraft.getInstance();
                RenderSystem.setShaderTexture(0, TextureAtlas.LOCATION_BLOCKS);
                minecraft.gameRenderer.overlayTexture().setupOverlayColor();
                minecraft.gameRenderer.lightTexture().turnOnLightLayer();
                if (this.format != null) {
                    // Give the bound buffer object its own attribute layout back, in case another
                    // draw changed the layout this object was uploaded with.
                    this.format.setupBufferState();
                }
                entry.getValue().drawWithShader(modelView, projection, RenderSystem.getShader());
            } finally {
                VertexBuffer.unbind();
                type.clearRenderState();
            }
        }
    }

    @Override
    public void close() {
        for (VertexBuffer buffer : this.layers.values()) {
            buffer.close();
        }
        this.layers.clear();
    }
}
