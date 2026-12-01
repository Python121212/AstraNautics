package com.astranautics.command;

import com.astranautics.AstraNautics;
import com.astranautics.block.PhysicsSwitchBlock;
import com.astranautics.block.entity.PhysicsSwitchBlockEntity;
import com.astranautics.block.entity.ShipAssembler;
import com.astranautics.config.AstraConfig;
import com.astranautics.entity.PhysicsShip;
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
                .then(Commands.literal("resplit").executes(AstraCommands::resplit)));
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
                    + " glue=" + ship.glueBonds().size()
                    + " aligned=" + (ship.canRestoreToGrid() ? "yes" : "no")).withStyle(colour));
        }

        if (nearby == 0) {
            lines.add(Component.literal("  64 ブロック以内に剛体がありません").withStyle(ChatFormatting.RED));
        }
        lines.add(Component.literal("pieces=1 ならブロックはつながったまま、2 以上なら次の tick で分割されます"
                + "（面・辺・角の接触と接着ボンドを接続として数えます）")
                .withStyle(ChatFormatting.GRAY));
        lines.add(Component.literal("aligned=no の剛体は、ブロックのグリッドに揃っていないので分解できません"
                + "（本家と同じく失敗します）").withStyle(ChatFormatting.GRAY));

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
            if (ship.connectedPieces().size() > 1 && ship.splitIfDisconnected(level)) {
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
                + " glue=" + ship.glueBonds().size()
                + " sleeping=" + ship.isSleeping()
                + " v=" + String.format("%.2f", body.linearVelocity.length());
    }

    private static Component header(String text) {
        return Component.literal(text).withStyle(ChatFormatting.GOLD);
    }
}
