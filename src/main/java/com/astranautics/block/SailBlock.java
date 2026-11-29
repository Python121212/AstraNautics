package com.astranautics.block;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;

/**
 * A canvas sail: the blades of a propeller.
 *
 * <p>Bolt these onto a powered propeller (they have to touch it, and each other, within a few
 * blocks) and the propeller stops being a fan and becomes an engine: thrust grows with
 * {@code sails^1.5} and the speed at which that thrust runs out grows with {@code sqrt(sails)}.
 * See {@code Propellers} for the numbers.</p>
 */
public class SailBlock extends Block {
    public SailBlock() {
        super(BlockBehaviour.Properties.of()
                .mapColor(MapColor.SNOW)
                .strength(0.6F)
                .sound(SoundType.WOOL)
                .noOcclusion());
    }
}
