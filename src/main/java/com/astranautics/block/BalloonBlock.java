package com.astranautics.block;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.Vec3;

/**
 * Lift gas in a block: every balloon block holds up {@code aerodynamics.balloonLift} mass
 * units, so enough of them make a hull rise.
 *
 * <p>The force itself is applied by {@code Aerodynamics}; this block only marks the voxel as
 * a lift source and gives it a light, soft feel.</p>
 *
 * <p>It also bounces, like Create: Aeronautics' envelopes: landing on one throws you back up and
 * takes the fall damage away. Sneaking does not bounce, so the damage is still there if you want
 * to land.</p>
 */
public class BalloonBlock extends Block {
    public BalloonBlock() {
        super(BlockBehaviour.Properties.of()
                .mapColor(MapColor.SNOW)
                .strength(0.4F)
                .sound(SoundType.WOOL)
                .noOcclusion());
    }

    @Override
    public void updateEntityAfterFallOn(BlockGetter level, Entity entity) {
        Vec3 motion = entity.getDeltaMovement();
        boolean sneaking = entity instanceof Player player && player.isShiftKeyDown();
        if (sneaking || motion.y >= 0.0D) {
            super.updateEntityAfterFallOn(level, entity);
            return;
        }
        // Falling onto cloth: most of the speed comes back, and the fall no longer counts.
        double bounce = Math.min(1.0D, -motion.y * 0.85D);
        entity.setDeltaMovement(motion.x, Math.max(0.28D, bounce), motion.z);
        entity.hasImpulse = true;
        entity.fallDistance = 0.0F;
    }
}
