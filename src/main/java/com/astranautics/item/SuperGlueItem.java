package com.astranautics.item;

import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import com.astranautics.registry.ModItems;
import com.astranautics.ship.ShipAssembler;

public class SuperGlueItem extends Item {
    public SuperGlueItem() {
        super(new Item.Properties().stacksTo(16).tab(net.minecraft.world.item.CreativeModeTabs.TOOLS_AND_UTILITIES));
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        BlockState state = level.getBlockState(pos);
        Player player = context.getPlayer();
        ItemStack stack = context.getItemInHand();

        // サーバー側のみ処理（マルチプレイ対応）
        if (!level.isClientSide()) {
            // Super Glue で範囲を指定（Create Aeronautics の Honey Glue / Super Glue を流用）
            // 1. 範囲内のブロックをスキャン
            // 2. 船体ブロックをマーク（将来の Physics Assembler 用）
            // 3. 地面（草・土・石など）は除外
            ShipAssembler.markGlueArea(level, pos, player);

            // アイテムを消費しない（Create のように持続的に使える設定）
            // もし消費したい場合は stack.shrink(1) を入れる
            return InteractionResult.SUCCESS;
        }
        return InteractionResult.CONSUME;
    }
}
