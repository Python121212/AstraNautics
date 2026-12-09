package com.astranautics.block;

import com.astranautics.ship.StructureAssembler;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.BlockHitResult;

/**
 * 組立ブロック（アセンブラ）。
 *
 * <p>ワールドに置いて右クリックすると、そこから繋がっているブロック群を
 * 1 つの構造体（物理演算の対象）に変換する。</p>
 */
public class AssemblerBlock extends Block {

    public AssemblerBlock() {
        super(BlockBehaviour.Properties.of()
                .mapColor(MapColor.METAL)
                .strength(3.5F, 6.0F)
                .requiresCorrectToolForDrops()
                .sound(SoundType.METAL));
    }

    @Override
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player,
                                 InteractionHand hand, BlockHitResult hit) {
        if (!(level instanceof ServerLevel serverLevel)) {
            return InteractionResult.SUCCESS;
        }

        // 通常: 繋がっているブロック全体（グルー相当・暫定）
        // スニーク: 仕様どおり「組立器自身 + 真下のブロック」のみ
        StructureAssembler.Mode mode = player.isShiftKeyDown()
                ? StructureAssembler.Mode.MINIMAL
                : StructureAssembler.Mode.CONNECTED;
        StructureAssembler.Result result = StructureAssembler.assemble(serverLevel, pos, mode);
        player.displayClientMessage(result.message(), true);

        return result.status() == StructureAssembler.Status.SUCCESS
                ? InteractionResult.CONSUME
                : InteractionResult.PASS;
    }
}
