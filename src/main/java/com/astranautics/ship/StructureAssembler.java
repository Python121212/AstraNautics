package com.astranautics.ship;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * ワールドのブロック群を 1 つの構造体（サブレベル）へ変換する。
 *
 * <p>Phase 0 では「アセンブラから繋がっているブロック」を幅優先で集める。
 * Phase 2 でグルーによる範囲指定に置き換える。</p>
 */
public final class StructureAssembler {

    /** 1 回で組み立てられる最大ブロック数。 */
    public static final int MAX_BLOCKS = 512;

    /** 組立モード。 */
    public enum Mode {
        /** 繋がっているブロックを全部（グルー相当・暫定）。 */
        CONNECTED,
        /** 仕様どおり「組立器自身 + 真下のブロック」だけ。 */
        MINIMAL
    }

    public enum Status {
        SUCCESS,
        EMPTY,
        TOO_LARGE
    }

    public record Result(Status status, Ship ship, int blockCount, Component message) {
    }

    private StructureAssembler() {
    }

    /** アセンブラを起点に、繋がっているブロックを 1 つの構造体にする。 */
    public static Result assemble(ServerLevel level, BlockPos assemblerPos) {
        return assemble(level, assemblerPos, Mode.CONNECTED);
    }

    public static Result assemble(ServerLevel level, BlockPos assemblerPos, Mode mode) {
        if (mode == Mode.MINIMAL) {
            return assembleMinimal(level, assemblerPos);
        }
        return assembleConnected(level, assemblerPos);
    }

    /** 仕様どおり：組立器自身 + 真下のブロックのみ。 */
    private static Result assembleMinimal(ServerLevel level, BlockPos assemblerPos) {
        List<BlockPos> collected = new ArrayList<>();
        collected.add(assemblerPos);
        BlockPos below = assemblerPos.below();
        BlockState belowState = level.getBlockState(below);
        if (!belowState.isAir() && !belowState.hasBlockEntity()) {
            collected.add(below);
        }
        return buildShip(level, collected);
    }

    private static Result assembleConnected(ServerLevel level, BlockPos assemblerPos) {
        Set<BlockPos> visited = new HashSet<>();
        Deque<BlockPos> queue = new ArrayDeque<>();
        List<BlockPos> collected = new ArrayList<>();

        queue.add(assemblerPos);
        while (!queue.isEmpty() && collected.size() < MAX_BLOCKS) {
            BlockPos pos = queue.poll();
            if (!visited.add(pos)) {
                continue;
            }
            BlockState state = level.getBlockState(pos);
            if (state.isAir() || state.hasBlockEntity() || state.getBlock() == Blocks.BEDROCK) {
                continue;
            }
            collected.add(pos);
            for (Direction direction : Direction.values()) {
                queue.add(pos.relative(direction));
            }
        }

        if (collected.isEmpty()) {
            return new Result(Status.EMPTY, null, 0,
                    Component.translatable("astranautics.message.empty"));
        }
        if (collected.size() >= MAX_BLOCKS) {
            return new Result(Status.TOO_LARGE, null, collected.size(),
                    Component.translatable("astranautics.message.too_large", MAX_BLOCKS));
        }

        return buildShip(level, collected);
    }

    /** 集めたブロックから構造体を作る。 */
    private static Result buildShip(ServerLevel level, List<BlockPos> collected) {
        if (collected.isEmpty()) {
            return new Result(Status.EMPTY, null, 0,
                    Component.translatable("astranautics.message.empty"));
        }
        if (collected.size() >= MAX_BLOCKS) {
            return new Result(Status.TOO_LARGE, null, collected.size(),
                    Component.translatable("astranautics.message.too_large", MAX_BLOCKS));
        }

        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;
        for (BlockPos pos : collected) {
            minX = Math.min(minX, pos.getX());
            minY = Math.min(minY, pos.getY());
            minZ = Math.min(minZ, pos.getZ());
        }
        BlockPos originBlock = new BlockPos(minX, minY, minZ);

        Map<BlockPos, BlockState> localBlocks = new LinkedHashMap<>();
        for (BlockPos pos : collected) {
            BlockState state = level.getBlockState(pos);
            localBlocks.put(pos.subtract(originBlock), state);
            // ワールドからは取り除く（構造体側が保持する）
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
        }

        Vec3 origin = new Vec3(minX, minY, minZ);
        Ship ship = ShipManager.get(level).spawn(originBlock, origin, localBlocks);

        return new Result(Status.SUCCESS, ship, localBlocks.size(),
                Component.translatable("astranautics.message.assembled", localBlocks.size(),
                        String.format("%.0f", ship.getMass())));
    }

    /** 構造体をワールドのブロックへ戻す。 */
    public static boolean disassemble(ServerLevel level, Ship ship) {
        for (Map.Entry<BlockPos, BlockState> entry : ship.getBlocks().entrySet()) {
            Vec3 center = ship.toWorld(ship.blockLocalCenter(entry.getKey()));
            BlockPos target = BlockPos.containing(center);
            if (level.getBlockState(target).isAir()) {
                level.setBlock(target, entry.getValue(), 3);
            }
        }
        ShipManager.get(level).remove(ship.getId());
        return true;
    }

    /** その位置に一番近い構造体を返す（解体用）。 */
    public static Ship nearest(ServerLevel level, Vec3 position, double maxDistance) {
        Ship best = null;
        double bestDistance = maxDistance * maxDistance;
        for (Ship ship : ShipManager.get(level).ships()) {
            double d = ship.getPosition().distanceToSqr(position);
            if (d < bestDistance) {
                bestDistance = d;
                best = ship;
            }
        }
        return best;
    }
}
