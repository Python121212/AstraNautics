package com.astranautics.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import com.astranautics.blockentity.PhysicsAssemblerBlockEntity;
import com.astranautics.ship.ShipAssembler;
import com.astranautics.registry.ModBlocks;
import com.astranautics.registry.ModItems;

import javax.annotation.Nullable;

public class PhysicsAssemblerBlock extends Block implements EntityBlock {
    // レバーの形をイメージした形状（Create Aeronautics の見た目）
    private static final VoxelShape SHAPE = Block.box(4, 0, 4, 12, 12, 12);

    public PhysicsAssemblerBlock() {
        super(BlockBehaviour.Properties.of(Material.METAL)
                .strength(3.0f, 6.0f)
                .requiresCorrectToolForDrops());
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter worldIn, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new PhysicsAssemblerBlockEntity(pos, state);
    }

    @Override
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        // サーバー側のみ処理（マルチプレイ対応）
        if (!level.isClientSide()) {
            PhysicsAssemblerBlockEntity be = (PhysicsAssemblerBlockEntity) level.getBlockEntity(pos);
            if (be != null) {
                // レバーを切り替える（Assemble ↔ Disassemble）
                boolean wasAssembled = be.isAssembled();
                be.setAssembled(!wasAssembled);
                level.sendBlockUpdated(pos, state, state, 3);

                if (!wasAssembled) {
                    // 組み立て（Assemble）
                    // 1. Super Glue で範囲指定されているブロックをスキャン
                    // 2. 地面（草・土・石など）は除外
                    // 3. 1つの物理エンティティ（ShipEntity）として組み立て
                    ShipAssembler.assemble(level, pos, player);
                } else {
                    // 解体（Disassemble）
                    // 1. 船の姿勢・位置をグリッドに揃えて元のブロック状態に戻す
                    ShipAssembler.disassemble(level, pos, player);
                }
                return InteractionResult.SUCCESS;
            }
        }
        return InteractionResult.CONSUME;
    }
}
