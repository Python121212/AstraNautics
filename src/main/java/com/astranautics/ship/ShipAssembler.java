package com.astranautics.ship;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import com.astranautics.blockentity.PhysicsAssemblerBlockEntity;
import com.astranautics.registry.ModBlocks;
import com.astranautics.registry.ModItems;

import java.util.ArrayList;
import java.util.List;

public class ShipAssembler {
    // 組み立て（Assemble）
    public static void assemble(Level level, BlockPos assemblerPos, Player player) {
        // 1. Super Glue でマークされたブロックをスキャン（将来：範囲指定）
        // 2. 地面（草・土・石など）は除外
        // 3. 1つの物理エンティティ（ShipEntity）として組み立て
        List<BlockPos> positions = new ArrayList<>();
        List<BlockState> states = new ArrayList<>();
        float mass = 0.0f;

        // スキャン範囲（例: 32x32x32）
        int range = 16;
        for (int x = -range; x <= range; x++) {
            for (int y = -range; y <= range; y++) {
                for (int z = -range; z <= range; z++) {
                    BlockPos pos = assemblerPos.offset(x, y, z);
                    BlockState state = level.getBlockState(pos);
                    Block block = state.getBlock();

                    // Create Aeronautics のように、Super Glue でマークされたブロックのみ
                    // または Physics Assembler に接続されているブロックのみ
                    // 地面（草・土・石）は除外
                    if (!isGroundBlock(block)) {
                        positions.add(pos);
                        states.add(state);
                        // 質量計算（ブロック種別で重さを決める）
                        mass += getBlockMass(block);
                    }
                }
            }
        }

        if (!positions.isEmpty()) {
            // 船エンティティを作成
            ShipEntity ship = ShipEntity.create(level, assemblerPos, positions, states, mass);
            // ブロックを非表示にする（将来）
            // 物理アセンブラのレバーを上に（Assemble）
            PhysicsAssemblerBlockEntity be = (PhysicsAssemblerBlockEntity) level.getBlockEntity(assemblerPos);
            if (be != null) {
                be.setAssembled(true);
                level.sendBlockUpdated(assemblerPos, level.getBlockState(assemblerPos), level.getBlockState(assemblerPos), 3);
            }
            player.sendMessage(net.minecraft.network.chat.Component.literal("船を組み立てました！"), player.getUUID());
        }
    }

    // 解体（Disassemble）
    public static void disassemble(Level level, BlockPos assemblerPos, Player player) {
        // 船エンティティを探す（近くの Physics Assembler が組み立てたもの）
        ShipEntity ship = findShipAt(level, assemblerPos);
        if (ship != null && !ship.isRemoved()) {
            ship.disassemble();
            // 物理アセンブラのレバーを下に（Disassemble）
            PhysicsAssemblerBlockEntity be = (PhysicsAssemblerBlockEntity) level.getBlockEntity(assemblerPos);
            if (be != null) {
                be.setAssembled(false);
                level.sendBlockUpdated(assemblerPos, level.getBlockState(assemblerPos), level.getBlockState(assemblerPos), 3);
            }
            player.sendMessage(net.minecraft.network.chat.Component.literal("船を解体しました。"), player.getUUID());
        }
    }

    // Super Glue で範囲を指定（将来：範囲指定アイテム）
    public static void markGlueArea(Level level, BlockPos pos, Player player) {
        // 範囲内のブロックをマーク（将来：Super Glue アイテムでクリックしたとき）
        player.sendMessage(net.minecraft.network.chat.Component.literal("Super Glue で範囲を指定しました。"), player.getUUID());
    }

    // 船エンティティを探す（近くの Physics Assembler が組み立てたもの）
    @Nullable
    public static ShipEntity findShipAt(Level level, BlockPos pos) {
        // 近くのエンティティを検索（将来：より効率的な検索）
        List<ShipEntity> ships = level.getEntitiesOfClass(ShipEntity.class, new net.minecraft.world.phys.AABB(pos).inflate(32));
        for (ShipEntity ship : ships) {
            // ブロック位置に船が含まれるかチェック（将来）
            return ship; // 簡易版
        }
        return null;
    }

    // ブロックが地面かどうか判定（草・土・石など）
    private static boolean isGroundBlock(Block block) {
        return block == net.minecraft.world.level.block.Blocks.GRASS_BLOCK ||
               block == net.minecraft.world.level.block.Blocks.DIRT ||
               block == net.minecraft.world.level.block.Blocks.STONE ||
               block == net.minecraft.world.level.block.Blocks.COBBLESTONE ||
               block == net.minecraft.world.level.block.Blocks.BEDROCK;
    }

    // ブロックの質量を計算（Create Aeronautics の kpg を流用）
    private static float getBlockMass(Block block) {
        if (block == net.minecraft.world.level.block.Blocks.WOOL ||
            block == net.minecraft.world.level.block.Blocks.LEAVES ||
            block == net.minecraft.world.level.block.Blocks.FENCE ||
            block == net.minecraft.world.level.block.Blocks.DOOR ||
            block == net.minecraft.world.level.block.Blocks.TRAPDOOR) {
            return 0.25f; // 超軽量
        } else if (block == net.minecraft.world.level.block.Blocks.PLANKS ||
                   block == net.minecraft.world.level.block.Blocks.LOG ||
                   block == net.minecraft.world.level.block.Blocks.STAIRS ||
                   block == net.minecraft.world.level.block.Blocks.CHEST) {
            return 0.5f; // 軽量
        } else if (block == net.minecraft.world.level.block.Blocks.STONE ||
                   block == net.minecraft.world.level.block.Blocks.COBBLESTONE ||
                   block == net.minecraft.world.level.block.Blocks.BASALT ||
                   block == net.minecraft.world.level.block.Blocks.OBSIDIAN) {
            return 2.0f; // 重い
        } else if (block == net.minecraft.world.level.block.Blocks.IRON_BLOCK ||
                   block == net.minecraft.world.level.block.Blocks.ANVIL) {
            return 4.0f; // 超重量
        } else {
            return 1.0f; // 普通
        }
    }
}
