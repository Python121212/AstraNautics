package com.astranautics.block;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;

/**
 * The burner that heats a balloon.
 *
 * <p>Create: Aeronautics' hot air burner: powered by redstone, it fills the envelope above it with
 * hot air. Its ceiling (5 to 500 m³) is set on the side panels, the volume it fills scales with
 * the signal strength, it needs no fuel, and two burners fill the same balloon faster.</p>
 *
 * <p>Where the filling happens: a hull's blocks are not in the world once it is physical, so the
 * volume is kept by the ship (see {@code HotAir} and {@code PhysicsShip#tickHotAir}). This block
 * only marks the cell as a burner and keeps {@link #LIT} in step so the flame shows.</p>
 */
public class HotAirBurnerBlock extends Block {
    /** Heating: the flame is on. Drives the glowing model and the light it gives off. */
    public static final BooleanProperty LIT = BooleanProperty.create("lit");

    public HotAirBurnerBlock() {
        super(BlockBehaviour.Properties.of()
                .mapColor(MapColor.COLOR_ORANGE)
                .strength(3.0F, 8.0F)
                .sound(SoundType.METAL)
                .lightLevel(state -> state.getValue(LIT) ? 7 : 0)
                .pushReaction(PushReaction.NORMAL));
        this.registerDefaultState(this.stateDefinition.any().setValue(LIT, Boolean.FALSE));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(LIT);
    }

    /**
     * A burner standing in the world (rather than bolted to a hull) still shows whether it is
     * powered, which is how a player checks the wiring before assembling the ship.
     */
    @Override
    @SuppressWarnings("deprecation")
    public void neighborChanged(BlockState state, Level level, BlockPos pos, Block block,
                                BlockPos fromPos, boolean isMoving) {
        super.neighborChanged(state, level, pos, block, fromPos, isMoving);
        boolean lit = level.hasNeighborSignal(pos);
        if (state.getValue(LIT) != lit) {
            level.setBlock(pos, state.setValue(LIT, lit), 3);
        }
    }

    @Override
    public void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean isMoving) {
        super.onPlace(state, level, pos, oldState, isMoving);
        boolean lit = level.hasNeighborSignal(pos);
        if (state.getValue(LIT) != lit) {
            level.setBlock(pos, state.setValue(LIT, lit), 3);
        }
    }
}
