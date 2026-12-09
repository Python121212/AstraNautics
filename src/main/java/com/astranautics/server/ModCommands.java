package com.astranautics.server;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;

import com.astranautics.AstraNautics;
import com.astranautics.ship.Ship;
import com.astranautics.ship.ShipManager;
import com.astranautics.ship.StructureAssembler;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;

/**
 * Phase 0 のテスト用コマンド。
 *
 * <pre>
 * /astranautics spawn [radius]   … 足元に板状の構造体を出す
 * /astranautics clear            … このディメンションの構造体を全消去
 * /astranautics info             … 質量・高度・速度を表示
 * </pre>
 */
public final class ModCommands {

    private ModCommands() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("astranautics")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("spawn")
                        .executes(ctx -> guard(ctx, () -> spawn(ctx, 3)))
                        .then(Commands.argument("radius", IntegerArgumentType.integer(1, 16))
                                .executes(ctx -> guard(ctx, () ->
                                        spawn(ctx, IntegerArgumentType.getInteger(ctx, "radius"))))))
                .then(Commands.literal("unassemble")
                        .executes(ctx -> guard(ctx, () -> unassemble(ctx))))
                .then(Commands.literal("clear")
                        .executes(ctx -> guard(ctx, () -> clear(ctx))))
                .then(Commands.literal("upright")
                        .executes(ctx -> guard(ctx, () -> upright(ctx))))
                .then(Commands.literal("wake")
                        .executes(ctx -> guard(ctx, () -> wake(ctx))))
                .then(Commands.literal("info")
                        .executes(ctx -> guard(ctx, () -> info(ctx)))));
    }

    /** 例外を握りつぶさず、原因をチャットとログに出す。 */
    private static int guard(CommandContext<CommandSourceStack> ctx, java.util.function.IntSupplier body) {
        try {
            return body.getAsInt();
        } catch (Throwable t) {
            AstraNautics.LOGGER.error("AstraNautics: command failed", t);
            String message = t.getClass().getSimpleName() + ": " + t.getMessage();
            ctx.getSource().sendFailure(Component.literal("[AstraNautics] 内部エラー " + message));
            return 0;
        }
    }

    private static int spawn(CommandContext<CommandSourceStack> ctx, int radius) {
        ServerLevel level = ctx.getSource().getLevel();
        Ship ship = ServerEvents.spawnTestPlatform(level, ctx.getSource().getPosition(), radius);
        ctx.getSource().sendSuccess(
                () -> Component.literal("[AstraNautics] 構造体 #" + ship.getId() + " を生成: " + ship.describe()),
                true);
        return 1;
    }

    private static int unassemble(CommandContext<CommandSourceStack> ctx) {
        ServerLevel level = ctx.getSource().getLevel();
        Ship ship = StructureAssembler.nearest(level, ctx.getSource().getPosition(), 48.0);
        if (ship == null) {
            ctx.getSource().sendSuccess(
                    () -> Component.literal("[AstraNautics] 近くに構造体がありません"), false);
            return 0;
        }
        int blocks = ship.getBlocks().size();
        StructureAssembler.disassemble(level, ship);
        ctx.getSource().sendSuccess(
                () -> Component.literal("[AstraNautics] 構造体 #" + ship.getId() + " を解体し、"
                        + blocks + " ブロックを戻しました"), true);
        return 1;
    }

    private static int upright(CommandContext<CommandSourceStack> ctx) {
        ServerLevel level = ctx.getSource().getLevel();
        Ship ship = StructureAssembler.nearest(level, ctx.getSource().getPosition(), 48.0);
        if (ship == null) {
            ctx.getSource().sendSuccess(
                    () -> Component.literal("[AstraNautics] 近くに構造体がありません"), false);
            return 0;
        }
        ship.standUpright(level);
        ShipManager.get(level).syncFull(ship);
        ctx.getSource().sendSuccess(
                () -> Component.literal("[AstraNautics] 構造体 #" + ship.getId() + " を水平に戻しました"), true);
        return 1;
    }

    private static int wake(CommandContext<CommandSourceStack> ctx) {
        ShipManager manager = ShipManager.get(ctx.getSource().getLevel());
        for (Ship ship : manager.ships()) {
            ship.wake();
        }
        ctx.getSource().sendSuccess(
                () -> Component.literal("[AstraNautics] " + manager.count() + " 個の構造体を起床させました"), false);
        return manager.count();
    }

    private static int clear(CommandContext<CommandSourceStack> ctx) {
        ShipManager manager = ShipManager.get(ctx.getSource().getLevel());
        int removed = manager.count();
        manager.clear();
        ctx.getSource().sendSuccess(
                () -> Component.literal("[AstraNautics] 構造体を " + removed + " 個消去しました"), true);
        return removed;
    }

    private static int info(CommandContext<CommandSourceStack> ctx) {
        ShipManager manager = ShipManager.get(ctx.getSource().getLevel());
        if (manager.count() == 0) {
            ctx.getSource().sendSuccess(
                    () -> Component.literal("[AstraNautics] このディメンションに構造体はありません"), false);
            return 0;
        }
        for (Ship ship : manager.ships()) {
            ctx.getSource().sendSuccess(() -> Component.literal("[AstraNautics] " + ship.debugString()), false);
        }
        return manager.count();
    }
}
