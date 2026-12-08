package com.astranautics.registry;

import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;
import com.astranautics.blockentity.PhysicsAssemblerBlockEntity;

public class ModBlockEntities {
    public static final DeferredRegister<BlockEntityType<?>> REGISTER =
            DeferredRegister.create(ForgeRegistries.BLOCK_ENTITIES, AstraNautics.MOD_ID);

    public static final RegistryObject<BlockEntityType<PhysicsAssemblerBlockEntity>> PHYSICS_ASSEMBLER =
            REGISTER.register("physics_assembler",
                    () -> BlockEntityType.Builder.of(PhysicsAssemblerBlockEntity::new, ModBlocks.PHYSICS_ASSEMBLER.get())
                            .build(null));
}
