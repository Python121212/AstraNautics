package com.astranautics.blockentity;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import com.astranautics.block.PhysicsAssemblerBlock;

public class PhysicsAssemblerBlockEntity extends BlockEntity {
    private boolean assembled = false;

    public PhysicsAssemblerBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.PHYSICS_ASSEMBLER.get(), pos, state);
    }

    public boolean isAssembled() {
        return assembled;
    }

    public void setAssembled(boolean assembled) {
        this.assembled = assembled;
        setChanged();
    }

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        tag.putBoolean("Assembled", assembled);
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        assembled = tag.getBoolean("Assembled");
    }
}
