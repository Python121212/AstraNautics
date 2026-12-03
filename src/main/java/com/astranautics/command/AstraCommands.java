package com.astranautics.command;

import com.astranautics.AstraNautics;
import com.astranautics.block.PhysicsSwitchBlock;
import com.astranautics.block.entity.PhysicsSwitchBlockEntity;
import com.astranautics.block.entity.ShipAssembler;
import com.astranautics.config.AstraConfig;
import com.astranautics.entity.PhysicsShip;
import com.astranautics.physics.PerfStats;
import com.astranautics.physics.ShipWorld;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * {@code /astranautics diag} — prints everything needed to explain why a structure
 * did or did not turn into a physics body.
 */
@Mod.EventBusSubscriber(modid = AstraNautics.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class AstraCommands {
    private static final int SCAN_RADIUS = 32;

    private AstraCommands() {
    }

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
        dispatcher.register(Commands.literal("astranautics")
                .then(Commands.literal("diag").executes(AstraCommands::diagnose))
                .then(Commands.literal("watch").executes(AstraCommands::watch))
                .then(Commands.literal("pieces").executes(AstraCommands::pieces))
                .then(Commands.literal("resplit").executes(AstraCommands::resplit))
                .then(Commands.literal("perf").executes(AstraCommands::perf)));
    }

    /**
     * {@code /astranautics perf} - what the simulation is costing, in milliseconds.
     *
     * <p>"It feels heavy" is hard to act on. This prints the moving average of the whole ship pass
     * per tick, the worst tick since the server started, and the three most expensive hulls, so a
     * slow ship can be found instead of guessed at. A tick is 50 ms; anything in the low
     * milliseconds here is not what is making the game slow.</p>
     */
    private static int perf(CommandContext<CommandSourceStack> context) {
        ServerPlayer player = context.getSource().getPlayer();
        List<Component> lines = new ArrayList<>();
        lines.add(header("AstraNautics performance"));
        lines.add(Component.literal(String.format(java.util.Locale.ROOT,
                        "physics: %.3f ms/tick (peak %.3f) over %d ticks",
                        PerfStats.averageMs(), PerfStats.peakMs(), PerfStats.ticks()))
                .withStyle(ChatFormatting.AQUA));
        lines.add(Component.literal("ships: " + PerfStats.ships() + " (awake " + PerfStats.awake()
                        + ", sleeping " + PerfStats.sleeping() + "), " + PerfStats.voxels()
                        + " blocks")
                .withStyle(ChatFormatting.GRAY));
        lines.add(Component.literal("a tick is 50 ms: this is "
                        + String.format(java.util.Locale.ROOT, "%.1f%%",
                        PerfStats.averageMs() / 50.0D * 100.0D) + " of it")
                .withStyle(ChatFormatting.DARK_GRAY));

        if (player != null && player.level() instanceof ServerLevel level) {
            List<PhysicsShip> ships = new ArrayList<>(ShipWorld.ships(level));
            ships.sort((a, b) -> Double.compare(b.getTickCostMs(), a.getTickCostMs()));
            for (int i = 0; i < Math.min(3, ships.size()); i++) {
                PhysicsShip ship = ships.get(i);
                lines.add(Component.literal(String.format(java.util.Locale.ROOT,
                                "  #%d %.3f ms/tick, %d blocks, %s",
                                ship.getId(), ship.getTickCostMs(), ship.getBlockCount(),
                                ship.isSleeping() ? "sleeping" : "awake"))
                        .withStyle(ChatFormatting.DARK_AQUA));
            }
            lines.add(Component.literal("client side: /astranautics cperf")
                    .withStyle(ChatFormatting.GRAY));
        }

        for (Component line : lines) {
            context.getSource().sendSuccess(() -> line, false);
        }
        return 1;
    }

    private static int diagnose(CommandContext<CommandSourceStack> context) {
        ServerPlayer player = context.getSource().getPlayer();
        if (player == null) {
            context.getSource().sendFailure(Component.literal("run this as a player"));
            return 0;
        }
        ServerLevel level = (ServerLevel) player.level();
        int radius = AstraConfig.ASSEMBLY_RADIUS.get();
        int maxBlocks = AstraConfig.MAX_BLOCKS.get();

        List<Component> lines = new ArrayList<>();
        lines.add(header("AstraNautics diagnostics"));
        lines.add(Component.literal("radius=" + radius + " maxBlocks=" + maxBlocks
                + " iterations=" + AstraConfig.SOLVER_ITERATIONS.get()
                + " substeps=" + AstraConfig.SUBSTEPS.get()).withStyle(ChatFormatting.GRAY));

        List<PhysicsShip> ships = ShipWorld.ships(level);
        lines.add(Component.literal("ships in level: " + ships.size()).withStyle(ChatFormatting.AQUA));
        for (PhysicsShip ship : ships) {
            lines.add(Component.literal("  - " + describe(ship)).withStyle(ChatFormatting.DARK_AQUA));
        }

        int switches = 0;
        BlockPos center = player.blockPosition();
        for (BlockPos pos : BlockPos.betweenClosed(center.offset(-SCAN_RADIUS, -SCAN_RADIUS, -SCAN_RADIUS),
                center.offset(SCAN_RADIUS, SCAN_RADIUS, SCAN_RADIUS))) {
            BlockState state = level.getBlockState(pos);
            if (!(state.getBlock() instanceof PhysicsSwitchBlock)) {
                continue;
            }
            switches++;
            BlockEntity blockEntity = level.getBlockEntity(pos);
            boolean enabled = state.getValue(PhysicsSwitchBlock.ENABLED);
            String shipInfo = "-";
            int lastBlocks = -1;
            if (blockEntity instanceof PhysicsSwitchBlockEntity switchEntity) {
                shipInfo = switchEntity.getShipId() == null ? "none" : switchEntity.getShipId().toString().substring(0, 8);
                lastBlocks = switchEntity.getLastBlockCount();
            }
            net.minecraft.core.Direction front = state.getValue(PhysicsSwitchBlock.FACING);
            int preview = enabled && "none".equals(shipInfo)
                    ? ShipAssembler.preview(level, pos, front, radius, maxBlocks) : -1;

            String text = "  switch " + pos.toShortString() + " enabled=" + enabled
                    + " ship=" + shipInfo
                    + (lastBlocks >= 0 ? " lastBlocks=" + lastBlocks : "")
                    + (preview >= 0 ? " wouldAssemble=" + preview : "");
            lines.add(Component.literal(text).withStyle(preview == 0 ? ChatFormatting.RED : ChatFormatting.GREEN));
        }

        if (switches == 0) {
            lines.add(Component.literal("  no physics switch within " + SCAN_RADIUS + " blocks")
                    .withStyle(ChatFormatting.RED));
        }

        lines.add(Component.literal("tip: 何も出ない場合はログの [astranautics] 行を確認してください")
                .withStyle(ChatFormatting.GRAY));

        for (Component line : lines) {
            player.sendSystemMessage(line);
        }
        return 1;
    }

    /**
     * {@code /astranautics pieces} - shows how many connected pieces each nearby hull is made of.
     *
     * <p>A hull is one rigid body only while its blocks touch face to face (or are glued). This
     * prints the same flood fill the split logic uses, so a hull that refuses to break up can be
     * checked without guessing: {@code pieces=1} means the blocks really are still connected, and
     * {@code pieces=3} means the split is about to happen.</p>
     */
    private static int pieces(CommandContext<CommandSourceStack> context) {
        ServerPlayer player = context.getSource().getPlayer();
        if (player == null) {
            context.getSource().sendFailure(Component.literal("run this as a player"));
            return 0;
        }
        ServerLevel level = (ServerLevel) player.level();
        List<PhysicsShip> ships = ShipWorld.ships(level);
        List<Component> lines = new ArrayList<>();
        lines.add(header("AstraNautics 剛体のピース"));

        int nearby = 0;
        for (PhysicsShip ship : ships) {
            if (player.distanceToSqr(ship) > 64.0D * 64.0D) {
                continue;
            }
            nearby++;
            List<Set<BlockPos>> parts = ship.connectedPieces();
            List<Set<BlockPos>> faces = ship.connectedPieces(true);
            int blocks = ship.getStructure() == null ? 0 : ship.getStructure().voxels().size();
            String sizes = parts.stream()
                    .mapToInt(part -> part.size())
                    .sorted()
                    .boxed()
                    .map(String::valueOf)
                    .reduce((a, b) -> b + "," + a)
                    .orElse("-");
            ChatFormatting colour = parts.size() > 1 ? ChatFormatting.RED : ChatFormatting.GREEN;
            lines.add(Component.literal("  #" + ship.getId() + " " + ship.blockPosition().toShortString()
                    + " blocks=" + blocks
                    + " pieces=" + parts.size() + " [" + sizes + "]"
                    + " faces=" + faces.size()
                    + " glue=" + ship.glueCells().size()
                    + " aligned=" + (ship.canRestoreToGrid() ? "yes" : "no")).withStyle(colour));
        }

        if (nearby == 0) {
            lines.add(Component.literal("  64 ブロック以内に剛体がありません").withStyle(ChatFormatting.RED));
        }
        lines.add(Component.literal("faces=1 は「面でつながっている」＝組み立てでも 1 体。"
                + "2 以上なら /astranautics resplit でその場で分割できます")
                .withStyle(ChatFormatting.GRAY));
        lines.add(Component.literal("pieces= は接着も含めた数（次の tick の分割判定）。"
                + "faces= は面だけの数（組み立ての判定）").withStyle(ChatFormatting.GRAY));
        lines.add(Component.literal("aligned=no の剛体は傾いています。分解はできます（いちばん近い 90 度に"
                + "向きを合わせて、形を保ったままブロックに戻します）").withStyle(ChatFormatting.GRAY));

        for (Component line : lines) {
            player.sendSystemMessage(line);
        }
        return 1;
    }

    /**
     * {@code /astranautics resplit} - re-checks every hull within 64 blocks right now and splits
     * the ones that are no longer one piece.
     *
     * <p>The tick already does this whenever the structure changes, but a hull saved by an older
     * version (or one that was welded by glue before an update) needs one nudge.</p>
     */
    private static int resplit(CommandContext<CommandSourceStack> context) {
        ServerPlayer player = context.getSource().getPlayer();
        if (player == null) {
            context.getSource().sendFailure(Component.literal("run this as a player"));
            return 0;
        }
        ServerLevel level = (ServerLevel) player.level();
        int checked = 0;
        int split = 0;
        for (PhysicsShip ship : ShipWorld.ships(level)) {
            if (player.distanceToSqr(ship) > 64.0D * 64.0D) {
                continue;
            }
            checked++;
            // Face contact only: a hull that is only held together by glue across a hole counts as
            // several pieces here, which is the rule the assembler uses.
            if (ship.connectedPieces(true).size() > 1 && ship.splitIfDisconnected(level, true)) {
                split++;
            }
        }
        player.sendSystemMessage(header("AstraNautics 再分割"));
        player.sendSystemMessage(Component.literal("  剛体 " + checked + " 体を確認、"
                + split + " 体を分割しました").withStyle(split > 0 ? ChatFormatting.GREEN : ChatFormatting.GRAY));
        player.sendSystemMessage(Component.literal("  分かれない場合は /astranautics pieces で"
                + " pieces=1（＝面でつながっている）か確認してください")
                .withStyle(ChatFormatting.GRAY));
        return split;
    }

    private static int watch(CommandContext<CommandSourceStack> context) {
        ServerPlayer player = context.getSource().getPlayer();
        if (player == null) {
            context.getSource().sendFailure(Component.literal("run this as a player"));
            return 0;
        }
        ShipWatch.start(player);
        return 1;
    }

    private static String describe(PhysicsShip ship) {
        var body = ship.getBody();
        int blocks = ship.getStructure() == null ? 0 : ship.getStructure().voxels().size();
        return "ship " + ship.blockPosition().toShortString()
                + " blocks=" + blocks
                + " mass=" + String.format("%.1f", body.getMass())
                + " pieces=" + ship.connectedPieces().size()
                + " glue=" + ship.glueCells().size()
                + " sleeping=" + ship.isSleeping()
                + " v=" + String.format("%.2f", body.linearVelocity.length());
    }

    private static Component header(String text) {
        return Component.literal(text).withStyle(ChatFormatting.GOLD);
    }
}
