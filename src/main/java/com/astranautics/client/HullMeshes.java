package com.astranautics.client;

import com.astranautics.AstraNautics;
import com.astranautics.config.AstraConfig;
import com.astranautics.entity.PhysicsShip;
import com.astranautics.physics.ShipStructure;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.world.level.Level;
import org.joml.Vector3d;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Baked hulls, one per ship, rebuilt only when the hull actually changes.
 *
 * <p>Every renderer instance serves every ship of its type, so the meshes live in a small
 * access-ordered map: the ships on screen keep their buffers, the rest are closed. A hull is
 * re-baked when its structure changes (blocks placed, broken or resynced) and, at most once a
 * second, when the light around it changes - that is what keeps a hull from staying bright after
 * dusk.</p>
 *
 * <p>If anything about the baked path fails, {@link #draw} returns {@code false} once and every
 * later frame draws block by block, which is slow but always right.</p>
 */
final class HullMeshes {
    /** Hulls kept baked at once. Evicted ones free their buffers. */
    private static final int MAX_CACHED = 8;
    /** Minimum ticks between two re-bakes caused only by a light change. */
    private static final int LIGHT_REBAKE_TICKS = 20;

    private static final class Baked {
        final ShipMesh mesh;
        final ShipStructure structure;
        final int light;
        final long bakedAt;

        Baked(ShipMesh mesh, ShipStructure structure, int light, long bakedAt) {
            this.mesh = mesh;
            this.structure = structure;
            this.light = light;
            this.bakedAt = bakedAt;
        }
    }

    private final Map<Integer, Baked> cache =
            new LinkedHashMap<Integer, Baked>(16, 0.75F, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<Integer, Baked> eldest) {
                    if (this.size() > MAX_CACHED) {
                        eldest.getValue().mesh.close();
                        return true;
                    }
                    return false;
                }
            };

    /** Set once anything in the baked path fails: the session falls back to block by block. */
    private boolean disabled;

    /**
     * Draws {@code structure} if it can, returning false when the caller should draw it the slow
     * way instead.
     */
    boolean draw(PhysicsShip entity, ShipStructure structure, Vector3d centerOfMass,
                 int packedLight, PoseStack poseStack) {
        if (this.disabled || !AstraConfig.MESH_HULLS.get()) {
            return false;
        }
        long now = entity.level().getGameTime();
        Baked baked = this.cache.get(entity.getId());

        boolean rebuild = baked == null || baked.structure != structure;
        if (!rebuild && baked.light != packedLight && now - baked.bakedAt >= LIGHT_REBAKE_TICKS) {
            rebuild = true;
        }

        if (rebuild) {
            if (baked != null) {
                this.cache.remove(entity.getId());
                baked.mesh.close();
            }
            try {
                ShipMesh mesh = ShipMesh.bake(structure, centerOfMass, packedLight);
                if (mesh.isEmpty()) {
                    // Nothing came out of the bake: never try again this session, and let the
                    // block-by-block path draw the hull.
                    mesh.close();
                    this.disable("the baked hull came out empty");
                    return false;
                }
                baked = new Baked(mesh, structure, packedLight, now);
                this.cache.put(entity.getId(), baked);
            } catch (Throwable throwable) {
                this.disable(throwable.toString());
                return false;
            }
        }

        try {
            baked.mesh.draw(poseStack);
            return true;
        } catch (Throwable throwable) {
            this.cache.remove(entity.getId());
            baked.mesh.close();
            this.disable(throwable.toString());
            return false;
        }
    }

    private void disable(String why) {
        if (this.disabled) {
            return;
        }
        this.disabled = true;
        AstraNautics.LOGGER.warn("[astranautics] baked hull rendering is off for this session"
                + " ({}); ships will be drawn block by block. Set client.meshHulls = false to"
                + " silence this.", why);
    }

    /** Forgets the hulls that are no longer in the level at all. */
    void prune(Level level) {
        if (this.cache.isEmpty()) {
            return;
        }
        Iterator<Map.Entry<Integer, Baked>> iterator = this.cache.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<Integer, Baked> entry = iterator.next();
            if (level.getEntity(entry.getKey()) != null) {
                continue;
            }
            entry.getValue().mesh.close();
            iterator.remove();
        }
    }
}
