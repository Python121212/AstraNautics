package com.astranautics.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import com.astranautics.ship.ShipEntity;
import com.astranautics.ship.ShipAssembler;

import javax.annotation.Nullable;

public class HelmBlock extends Block {
    // 舵輪の形（Create Aeronautics の Steering wheel をイメージ）
    private static final VoxelShape SHAPE = Block.box(3, 0, 3, 13, 10, 13);

    public HelmBlock() {
        super(BlockBehaviour.Properties.of(Material.WOOD)
                .strength(2.0f, 3.0f)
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

    @Override
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        // サーバー側のみ処理（マルチプレイ対応）
        if (!level.isClientSide()) {
            // 船のエンティティを探す（近くの Physics Assembler が組み立てたもの）
            ShipEntity ship = ShipAssembler.findShipAt(level, pos);
            if (ship != null && !ship.isRemoved()) {
                // 操縦状態に切り替え（プレイヤーを船に乗せる、または操縦権を渡す）
                ship.startPiloting(player);
                return InteractionResult.SUCCESS;
            } else {
                // 組み立てられていない場合はメッセージ（将来）
                player.sendMessage(net.minecraft.network.chat.Component.literal("船が組み立てられていません。Physics Assembler を使ってください。"), player.getUUID());
            }
        }
        return InteractionResult.CONSUME;
    }
}
