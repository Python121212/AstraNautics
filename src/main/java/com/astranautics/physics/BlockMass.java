package com.astranautics.physics;

import java.util.Set;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.tags.BlockTags;

/**
 * ブロック 1 個（= 1 m^3）あたりの質量 [kg]。
 *
 * <p>参考資料の 5 段階分類（0.25 / 0.5 / 1 / 2 / 4 kpg）を、1 kpg = 1,000 kg として
 * SI に換算したもの（docs/REFERENCES.md §3）。</p>
 */
public final class BlockMass {

    public static final double SUPER_LIGHT = 250.0;
    public static final double LIGHT = 500.0;
    public static final double NORMAL = 1000.0;
    public static final double HEAVY = 2000.0;
    public static final double SUPER_HEAVY = 4000.0;

    private static final Set<Block> HEAVY_BLOCKS = Set.of(
            Blocks.STONE, Blocks.COBBLESTONE, Blocks.MOSSY_COBBLESTONE, Blocks.SMOOTH_STONE,
            Blocks.STONE_BRICKS, Blocks.DEEPSLATE, Blocks.COBBLED_DEEPSLATE, Blocks.POLISHED_DEEPSLATE,
            Blocks.DEEPSLATE_BRICKS, Blocks.DEEPSLATE_TILES, Blocks.BASALT, Blocks.SMOOTH_BASALT,
            Blocks.OBSIDIAN, Blocks.CRYING_OBSIDIAN, Blocks.ANDESITE, Blocks.POLISHED_ANDESITE,
            Blocks.DIORITE, Blocks.POLISHED_DIORITE, Blocks.GRANITE, Blocks.POLISHED_GRANITE,
            Blocks.TUFF, Blocks.CALCITE, Blocks.DRIPSTONE_BLOCK, Blocks.NETHERRACK,
            Blocks.BLACKSTONE, Blocks.POLISHED_BLACKSTONE,
            Blocks.TERRACOTTA, Blocks.PACKED_ICE, Blocks.BLUE_ICE
    );

    private static final Set<Block> SUPER_HEAVY_BLOCKS = Set.of(
            Blocks.IRON_BLOCK, Blocks.GOLD_BLOCK, Blocks.DIAMOND_BLOCK, Blocks.NETHERITE_BLOCK,
            Blocks.COPPER_BLOCK, Blocks.EMERALD_BLOCK, Blocks.LAPIS_BLOCK, Blocks.REDSTONE_BLOCK,
            Blocks.ANVIL, Blocks.CHIPPED_ANVIL, Blocks.DAMAGED_ANVIL, Blocks.LODESTONE
    );

    private BlockMass() {
    }

    /** ブロック 1 個の質量 [kg]。空気は 0。 */
    public static double of(BlockState state) {
        if (state.isAir()) {
            return 0.0;
        }

        Block block = state.getBlock();

        if (SUPER_HEAVY_BLOCKS.contains(block)) {
            return SUPER_HEAVY;
        }
        if (HEAVY_BLOCKS.contains(block)) {
            return HEAVY;
        }
        if (state.is(BlockTags.WOOL) || state.is(BlockTags.LEAVES)
                || block instanceof DoorBlock || block instanceof TrapDoorBlock
                || block instanceof FenceBlock || block instanceof FenceGateBlock) {
            return SUPER_LIGHT;
        }
        if (state.is(BlockTags.PLANKS) || state.is(BlockTags.LOGS)
                || block instanceof StairBlock || block instanceof SlabBlock
                || block instanceof ChestBlock) {
            return LIGHT;
        }
        return NORMAL;
    }
}
