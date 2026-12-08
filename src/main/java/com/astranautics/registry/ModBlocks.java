package com.astranautics.registry;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.Material;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public class ModBlocks {
    public static final DeferredRegister<Block> REGISTER =
            DeferredRegister.create(ForgeRegistries.BLOCKS, AstraNautics.MOD_ID);

    // Physics Assembler（物理アセンブラ）
    public static final RegistryObject<Block> PHYSICS_ASSEMBLER = REGISTER.register("physics_assembler",
            () -> new Block(BlockBehaviour.Properties.of(Material.METAL)
                    .strength(3.0f, 6.0f)
                    .requiresCorrectToolForDrops()));

    // Helm（操縦舵輪）
    public static final RegistryObject<Block> HELM = REGISTER.register("helm",
            () -> new Block(BlockBehaviour.Properties.of(Material.WOOD)
                    .strength(2.0f, 3.0f)
                    .requiresCorrectToolForDrops()));
}
