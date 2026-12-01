package com.astranautics.item;

import com.astranautics.block.entity.ShipAssembler;
import com.astranautics.entity.PhysicsShip;
import com.astranautics.network.GlueSync;
import com.astranautics.physics.GlueBrush;
import com.astranautics.physics.GlueRange;
import com.astranautics.physics.GlueStore;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Super Glue with <b>both</b> ways of painting, switched with sneak + right-click.
 *
 * <ul>
 *   <li><b>Range</b> (the original's Super Glue, Create 0.5.x, and the default): right-click the
 *       block that starts the range, right-click the block that ends it - everything inside that
 *       box that connects to either end is glued;</li>
 *   <li><b>Brush</b> (one click paints the blocks that follow the shape of what was clicked): for
 *       rebuilding a corner quickly without marking two ends.</li>
 * </ul>
 *
 * <p>Both modes cost one durability per stroke, and both are removed the same way: <b>left-click</b>
 * a glued block, free of charge. Sneak + right-click opens the small screen that picks the mode;
 * the choice is stored on the item, so it travels with the tool.</p>
 *
 * <p>Glue also works on a hull that is already physical (the original's Honey Glue role): the hit
 * test for that lives in {@link PhysicsShip#interact}, because a hull is an entity and no block ever
 * sees the click.</p>
 */
public class GlueItem extends Item {
    /** Two clicks, one box - the original's workflow. */
    public static final int MODE_RANGE = 0;
    /** One click paints the connected patch around it. */
    public static final int MODE_BRUSH = 1;

    /** Durability per marked range; removal is free, as in the original. */
    private static final int DURABILITY = 256;

    /** Ticks a start click waits for its end click. */
    private static final int SELECTION_TICKS = 200;

    /** NBT key holding {@link #MODE_RANGE} / {@link #MODE_BRUSH}. */
    private static final String MODE_TAG = "GlueMode";

    /** Half-made ranges, per player. */
    private static final Map<UUID, Selection> SELECTIONS = new HashMap<>();

    /** {@code owner} of a selection that is on ordinary blocks of the world. */
    public static final int WORLD = -1;

    private record Selection(int owner, BlockPos first, long tick) {
    }

    public GlueItem() {
        super(new Properties().stacksTo(1).durability(DURABILITY));
    }

    /** The painting mode of a stack; {@link #MODE_RANGE} when it was never changed. */
    public static int modeOf(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        if (tag == null || !tag.contains(MODE_TAG)) {
            return MODE_RANGE;
        }
        return tag.getInt(MODE_TAG) == MODE_BRUSH ? MODE_BRUSH : MODE_RANGE;
    }

    /** Stores the painting mode on the stack. */
    public static void setMode(ItemStack stack, int mode) {
        stack.getOrCreateTag().putInt(MODE_TAG, mode == MODE_BRUSH ? MODE_BRUSH : MODE_RANGE);
    }

    /** Translation key of a mode's name. */
    public static String modeName(int mode) {
        return mode == MODE_BRUSH
                ? "screen.astranautics.glue_mode.brush"
                : "screen.astranautics.glue_mode.range";
    }

    /** Forgets every half-made range (server start / reload). */
    public static void clearSelections() {
        SELECTIONS.clear();
    }

    /**
     * Drops the half-made range of a player who is no longer holding glue: the original cancels a
     * selection when the item in hand changes.
     */
    public static void forgetIfNotHolding(Player player) {
        boolean holding = player.getMainHandItem().is(ModItems.GLUE.get())
                || player.getOffhandItem().is(ModItems.GLUE.get());
        if (!holding) {
            SELECTIONS.remove(player.getUUID());
        }
    }

    /** The block a player has marked as the start of a range, or {@code null}. */
    public static BlockPos pendingStart(Player player) {
        Selection selection = SELECTIONS.get(player.getUUID());
        return selection == null ? null : selection.first();
    }

    /** The hull a pending selection belongs to, or {@link #WORLD}. */
    public static int pendingOwner(Player player) {
        Selection selection = SELECTIONS.get(player.getUUID());
        return selection == null ? WORLD : selection.owner();
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null) {
            return InteractionResult.PASS;
        }
        ItemStack stack = context.getItemInHand();

        // Sneak + right-click: pick how the glue paints.
        if (player.isShiftKeyDown()) {
            if (context.getLevel().isClientSide()) {
                net.minecraftforge.fml.DistExecutor.unsafeRunWhenOn(
                        net.minecraftforge.api.distmarker.Dist.CLIENT,
                        () -> () -> com.astranautics.client.GlueModeScreen.open(modeOf(stack)));
                return InteractionResult.SUCCESS;
            }
            return InteractionResult.CONSUME;
        }

        if (context.getLevel().isClientSide()) {
            if (modeOf(stack) == MODE_BRUSH) {
                return InteractionResult.SUCCESS;
            }
            // Mirror the click so the marker can draw the half-made range (start + box).
            net.minecraftforge.fml.DistExecutor.unsafeRunWhenOn(
                    net.minecraftforge.api.distmarker.Dist.CLIENT,
                    () -> () -> com.astranautics.client.ClientGlueSelection.note(
                            WORLD, context.getClickedPos()));
            return InteractionResult.SUCCESS;
        }
        if (!(context.getLevel() instanceof ServerLevel level)) {
            return InteractionResult.PASS;
        }
        BlockPos pos = context.getClickedPos().immutable();
        if (!ShipAssembler.isAssemblable(level, pos)) {
            return InteractionResult.PASS;
        }
        if (modeOf(stack) == MODE_BRUSH) {
            return paint(level, player, stack, WORLD, pos, context.getClickedFace(),
                    GlueStore.get(level), null, null, at -> ShipAssembler.isAssemblable(level, at));
        }
        return click(level, player, stack, WORLD, pos,
                GlueStore.get(level), null, null, at -> ShipAssembler.isAssemblable(level, at));
    }

    /** Right-click with glue on a hull that is already physical. */
    public static InteractionResult handle(PhysicsShip ship, Player player, BlockPos hit,
                                           Direction face, ItemStack stack) {
        if (player.isShiftKeyDown()) {
            if (player.level().isClientSide()) {
                net.minecraftforge.fml.DistExecutor.unsafeRunWhenOn(
                        net.minecraftforge.api.distmarker.Dist.CLIENT,
                        () -> () -> com.astranautics.client.GlueModeScreen.open(modeOf(stack)));
                return InteractionResult.SUCCESS;
            }
            return InteractionResult.CONSUME;
        }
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
        BlockPos cell = hit.immutable();
        // The hull's own set: the click grows it in place, then the hull syncs it.
        Set<BlockPos> hullGlue = ship.getGlue();
        Runnable synced = ship::markGlueDirty;
        if (modeOf(stack) == MODE_BRUSH) {
            return paint(level, player, stack, ship.getId(), cell, face, null, hullGlue, synced,
                    hullGlue::contains);
        }
        return click(level, player, stack, ship.getId(), cell, null, hullGlue, synced,
                hullGlue::contains);
    }

    /**
     * One click in brush mode: paints the patch the shape of what was clicked, and stores it as a
     * range so a left click removes exactly that stroke.
     */
    private static InteractionResult paint(ServerLevel level, Player player, ItemStack stack,
                                           int owner, BlockPos pos, Direction face, GlueStore store,
                                           Set<BlockPos> hullGlue, Runnable hullChanged,
                                           Predicate<BlockPos> solid) {
        Set<BlockPos> cells = GlueBrush.patch(pos, face, GlueBrush.RADIUS, GlueBrush.MAX_CELLS, solid);
        if (cells.isEmpty()) {
            player.displayClientMessage(Component.translatable("message.astranautics.glue.none")
                    .withStyle(ChatFormatting.GRAY), true);
            return InteractionResult.CONSUME;
        }
        int fresh = apply(player, stack, store, hullGlue, hullChanged, cells);
        level.playSound(null, pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D,
                SoundEvents.SLIME_BLOCK_PLACE, SoundSource.PLAYERS, 0.8F, 0.9F);
        player.displayClientMessage(Component.translatable("message.astranautics.glue.glued",
                        fresh, cells.size())
                .withStyle(ChatFormatting.AQUA), true);
        if (store != null) {
            GlueSync.sendToHolders(level);
        }
        return InteractionResult.CONSUME;
    }

    /**
     * One click of the two-click range, shared by the world and hull paths.
     *
     * @param store       the level's store when the click is on ordinary blocks, else {@code null}
     * @param hullGlue    the set to grow when the click is on a hull, else {@code null}
     * @param hullChanged what to tell the hull after its glue changed
     * @param solid       what counts as a block for this owner
     */
    private static InteractionResult click(ServerLevel level, Player player, ItemStack stack,
                                           int owner, BlockPos pos, GlueStore store,
                                           Set<BlockPos> hullGlue, Runnable hullChanged,
                                           Predicate<BlockPos> solid) {
        long now = level.getGameTime();
        Selection selection = SELECTIONS.get(player.getUUID());
        boolean sameOwner = selection != null && selection.owner() == owner
                && now - selection.tick() <= SELECTION_TICKS;

        if (!sameOwner) {
            SELECTIONS.put(player.getUUID(), new Selection(owner, pos, now));
            level.playSound(null, pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D,
                    SoundEvents.SLIME_BLOCK_PLACE, SoundSource.PLAYERS, 0.4F, 1.6F);
            player.displayClientMessage(Component.translatable("message.astranautics.glue.start",
                            pos.getX(), pos.getY(), pos.getZ())
                    .withStyle(ChatFormatting.GRAY), true);
            return InteractionResult.CONSUME;
        }

        // Second click: these two blocks are the box of the range.
        SELECTIONS.remove(player.getUUID());
        BlockPos first = selection.first();
        long volume = (long) (Math.abs(first.getX() - pos.getX()) + 1)
                * (Math.abs(first.getY() - pos.getY()) + 1)
                * (Math.abs(first.getZ() - pos.getZ()) + 1);
        if (volume > GlueRange.MAX_VOLUME) {
            player.displayClientMessage(Component.translatable("message.astranautics.glue.too_big",
                            GlueRange.MAX_VOLUME)
                    .withStyle(ChatFormatting.RED), true);
            return InteractionResult.CONSUME;
        }

        Set<BlockPos> cells = GlueRange.resolve(first, pos, solid, GlueRange.MAX_VOLUME);
        if (cells.isEmpty()) {
            player.displayClientMessage(Component.translatable("message.astranautics.glue.none")
                    .withStyle(ChatFormatting.GRAY), true);
            return InteractionResult.CONSUME;
        }
        int fresh = apply(player, stack, store, hullGlue, hullChanged, cells, first, pos);
        level.playSound(null, pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D,
                SoundEvents.SLIME_BLOCK_PLACE, SoundSource.PLAYERS, 0.8F, 0.9F);
        player.displayClientMessage(Component.translatable("message.astranautics.glue.glued",
                        fresh, cells.size())
                .withStyle(ChatFormatting.AQUA), true);
        return InteractionResult.CONSUME;
    }

    private static int apply(Player player, ItemStack stack, GlueStore store, Set<BlockPos> hullGlue,
                             Runnable hullChanged, Set<BlockPos> cells) {
        return apply(player, stack, store, hullGlue, hullChanged, cells, null, null);
    }

    /**
     * Stores the glued cells and charges one durability.
     *
     * @param first the range's start block, or {@code null} to derive one from the cells
     * @param last  the range's end block, or {@code null}
     */
    private static int apply(Player player, ItemStack stack, GlueStore store, Set<BlockPos> hullGlue,
                             Runnable hullChanged, Set<BlockPos> cells, BlockPos first,
                             BlockPos last) {
        int fresh;
        if (store != null) {
            BlockPos start = first == null ? minOf(cells) : first;
            BlockPos end = last == null ? maxOf(cells) : last;
            fresh = store.addRange(new GlueRange(start, end, cells));
        } else if (hullGlue != null) {
            int before = hullGlue.size();
            hullGlue.addAll(cells);
            fresh = hullGlue.size() - before;
            if (hullChanged != null) {
                hullChanged.run();
            }
        } else {
            return 0;
        }
        if (!player.getAbilities().instabuild) {
            stack.hurtAndBreak(1, player,
                    broken -> broken.broadcastBreakEvent(player.getUsedItemHand()));
        }
        return fresh;
    }

    private static BlockPos minOf(Set<BlockPos> cells) {
        int x = Integer.MAX_VALUE;
        int y = Integer.MAX_VALUE;
        int z = Integer.MAX_VALUE;
        for (BlockPos cell : cells) {
            x = Math.min(x, cell.getX());
            y = Math.min(y, cell.getY());
            z = Math.min(z, cell.getZ());
        }
        return new BlockPos(x, y, z);
    }

    private static BlockPos maxOf(Set<BlockPos> cells) {
        int x = Integer.MIN_VALUE;
        int y = Integer.MIN_VALUE;
        int z = Integer.MIN_VALUE;
        for (BlockPos cell : cells) {
            x = Math.max(x, cell.getX());
            y = Math.max(y, cell.getY());
            z = Math.max(z, cell.getZ());
        }
        return new BlockPos(x, y, z);
    }

    /**
     * Left-click with glue on a glued block: takes that range off.
     *
     * @return how many cells stopped being glued
     */
    public static int scrape(ServerLevel level, Player player, BlockPos pos) {
        GlueStore store = GlueStore.get(level);
        int removed = store.removeContaining(pos);
        if (removed > 0) {
            GlueSync.sendToHolders(level);
            level.playSound(null, pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D,
                    SoundEvents.SLIME_BLOCK_BREAK, SoundSource.PLAYERS, 0.6F, 1.3F);
            player.displayClientMessage(Component.translatable("message.astranautics.glue.erased",
                            removed)
                    .withStyle(ChatFormatting.YELLOW), true);
        } else {
            player.displayClientMessage(Component.translatable("message.astranautics.glue.none")
                    .withStyle(ChatFormatting.GRAY), true);
        }
        return removed;
    }
}
