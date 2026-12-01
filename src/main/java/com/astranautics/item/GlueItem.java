package com.astranautics.item;

import com.astranautics.block.entity.ShipAssembler;
import com.astranautics.entity.PhysicsShip;
import com.astranautics.network.GlueSync;
import com.astranautics.physics.GlueBrush;
import com.astranautics.physics.GlueStore;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Glue, used the way the original uses Super Glue: <b>a brush over an area, before the build is
 * physical</b>.
 *
 * <p>Right-click a block and the brush paints the area around the click, following the shape the
 * blocks form (see {@link GlueBrush}), so gluing a wing is one motion. Sneak + right-click peels the same area off again. Every painted
 * block is bonded to every other painted block within {@link com.astranautics.physics.HullGraph#GLUE_REACH}
 * blocks, and the Physics Assembler turns "the block behind the lever plus its glued chain" into a
 * single hull, so a build that would otherwise come apart across a gap stays one ship.</p>
 *
 * <p>No glue at all is a valid build too: the lever then makes exactly <b>one block</b> physical
 * and you build onto that block by clicking it, one block at a time - the way the original lets you
 * start from nothing. Glue is what makes several blocks move as one from the start.</p>
 *
 * <p>Glue also works on a hull that is already physical (the original's Honey Glue role): the hit
 * test for that lives in {@link PhysicsShip#interact}, because a hull is an entity and no block
 * ever sees the click. Both paths share the same brush, the same reach and the same sneak-to-scrape
 * behaviour.</p>
 */
public class GlueItem extends Item {
    /** One charge per brush stroke, whatever the area - a stroke is a stroke. */
    private static final int DURABILITY = 256;

    public GlueItem() {
        super(new Properties().stacksTo(1).durability(DURABILITY));
    }

    /** Kept for the server-start hook: the brush holds no per-player state any more. */
    public static void clearSelections() {
    }

    /**
     * Right-click with glue on a <b>block of the world</b>, before the build is physical.
     *
     * <p>This is the normal way to use glue: the painted cells are stored per dimension, the
     * assembler turns them into the glue of the hull it builds, and they are still there after the
     * hull is dissolved back into blocks.</p>
     */
    @Override
    public InteractionResult useOn(UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null) {
            return InteractionResult.PASS;
        }
        if (context.getLevel().isClientSide()) {
            // The preview is drawn from the crosshair by GlueHighlighter; nothing to send.
            return InteractionResult.SUCCESS;
        }
        if (!(context.getLevel() instanceof ServerLevel level)) {
            return InteractionResult.PASS;
        }
        BlockPos pos = context.getClickedPos().immutable();
        if (!ShipAssembler.isAssemblable(level, pos)) {
            return InteractionResult.PASS;
        }
        Direction face = context.getClickedFace() == null ? Direction.UP : context.getClickedFace();
        Set<BlockPos> cells = GlueBrush.patch(pos, face, GlueBrush.RADIUS, GlueBrush.MAX_CELLS,
                at -> ShipAssembler.isAssemblable(level, at));

        GlueStore store = GlueStore.get(level);
        return brush(level, player, context.getItemInHand(), cells, store::all,
                () -> GlueSync.sendToHolders(level), pos,
                cell -> particles(level, cell), store);
    }

    /**
     * Right-click with glue on a hull that is already physical.
     *
     * @param hit  the cell under the crosshair, or {@code null} when the ray missed the hull
     * @param face the hull cell's face the player is looking at
     */
    public static InteractionResult handle(PhysicsShip ship, Player player, BlockPos hit,
                                           Direction face, ItemStack stack) {
        if (!(player.level() instanceof ServerLevel level)) {
            return InteractionResult.SUCCESS;
        }
        if (hit == null) {
            player.displayClientMessage(Component.translatable("message.astranautics.glue.miss")
                    .withStyle(ChatFormatting.GRAY), true);
            return InteractionResult.CONSUME;
        }
        if (ship.getStructure() == null || !ship.getStructure().voxels().containsKey(hit)) {
            return InteractionResult.PASS;
        }
        Set<BlockPos> cells = GlueBrush.patch(hit.immutable(), face, GlueBrush.RADIUS,
                GlueBrush.MAX_CELLS, ship::hasCell);
        return brush(level, player, stack, cells, ship::getGlue, ship::markGlueDirty,
                BlockPos.containing(ship.getX(), ship.getY(), ship.getZ()),
                cell -> ship.structureParticles(cell, 6), null);
    }

    /**
     * One click, shared by both targets.
     *
     * @param cells   the area the brush covers, already limited to real blocks
     * @param store   the world store when the click is on blocks, or {@code null} for a hull
     * @param changed called after a hull's glue changed, so it is synced to clients
     */
    private static InteractionResult brush(ServerLevel level, Player player, ItemStack stack,
                                           Set<BlockPos> cells, Supplier<Set<BlockPos>> glued,
                                           Runnable changed, BlockPos soundAt,
                                           Consumer<BlockPos> particles, GlueStore store) {
        if (cells.isEmpty()) {
            return InteractionResult.PASS;
        }
        Set<BlockPos> current = glued.get();

        // Sneak + click takes the glue off again, over the same area, so a wrong patch is not
        // permanent and does not have to be peeled off block by block.
        if (player.isShiftKeyDown()) {
            Set<BlockPos> erased = new LinkedHashSet<>();
            for (BlockPos cell : cells) {
                if (current.contains(cell)) {
                    erased.add(cell);
                }
            }
            if (erased.isEmpty()) {
                player.displayClientMessage(Component.translatable("message.astranautics.glue.none")
                        .withStyle(ChatFormatting.GRAY), true);
                return InteractionResult.CONSUME;
            }
            if (store != null) {
                store.removeAll(erased);
            } else {
                current.removeAll(erased);
                changed.run();
            }
            if (store != null) {
                GlueSync.sendToHolders(level);
            }
            level.playSound(null, soundAt.getX(), soundAt.getY(), soundAt.getZ(),
                    SoundEvents.SLIME_BLOCK_BREAK, SoundSource.PLAYERS, 0.6F, 1.3F);
            player.displayClientMessage(Component.translatable("message.astranautics.glue.erased",
                            erased.size())
                    .withStyle(ChatFormatting.YELLOW), true);
            return InteractionResult.CONSUME;
        }

        Set<BlockPos> painted = new LinkedHashSet<>();
        for (BlockPos cell : cells) {
            if (!current.contains(cell)) {
                painted.add(cell);
            }
        }
        if (painted.isEmpty()) {
            player.displayClientMessage(Component.translatable("message.astranautics.glue.already")
                    .withStyle(ChatFormatting.GRAY), true);
            return InteractionResult.CONSUME;
        }

        if (store != null) {
            store.addAll(painted);
            GlueSync.sendToHolders(level);
        } else {
            current.addAll(painted);
            changed.run();
        }

        if (!player.getAbilities().instabuild) {
            stack.hurtAndBreak(1, player,
                    broken -> broken.broadcastBreakEvent(player.getUsedItemHand()));
        }
        level.playSound(null, soundAt.getX(), soundAt.getY(), soundAt.getZ(),
                SoundEvents.SLIME_BLOCK_PLACE, SoundSource.PLAYERS, 0.8F, 0.9F);
        for (BlockPos cell : painted) {
            particles.accept(cell);
        }
        player.displayClientMessage(Component.translatable("message.astranautics.glue.painted",
                        painted.size())
                .withStyle(ChatFormatting.AQUA), true);
        return InteractionResult.CONSUME;
    }

    /** A few pale yellow specks where the glue landed, so the brush reads as painting. */
    private static void particles(ServerLevel level, BlockPos cell) {
        level.sendParticles(new net.minecraft.core.particles.DustParticleOptions(
                        new org.joml.Vector3f(1.0F, 0.97F, 0.55F), 1.0F),
                cell.getX() + 0.5D, cell.getY() + 0.5D, cell.getZ() + 0.5D, 4,
                0.2D, 0.2D, 0.2D, 0.01D);
    }
}
