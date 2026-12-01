package com.astranautics.item;

import com.astranautics.block.entity.ShipAssembler;
import com.astranautics.entity.PhysicsShip;
import com.astranautics.network.GlueSync;
import com.astranautics.physics.GlueRange;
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

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Super Glue, used the way the original (Create 0.5.x) uses it: <b>mark a range with two clicks,
 * before the build becomes physical</b>.
 *
 * <ul>
 *   <li>right-click the block that starts the range, right-click the block that ends it - every
 *       block inside that box that is connected to either end is glued;</li>
 *   <li><b>left-click</b> a glued block to take that range off again (free, no durability);</li>
 *   <li>marking a range costs one durability; changing the held item cancels a half-made
 *       range.</li>
 * </ul>
 *
 * <p>The Physics Assembler then takes the block behind its lever plus everything glued to it, so a
 * painted build becomes one ship and an unpainted one is a single block. Glue also works on a hull
 * that is already physical (the original's Honey Glue role): the hit test for that lives in
 * {@link PhysicsShip#interact}, because a hull is an entity and no block ever sees the click.</p>
 */
public class GlueItem extends Item {
    /** Durability per marked range; removal is free, as in the original. */
    private static final int DURABILITY = 256;

    /** Ticks a start click waits for its end click. */
    private static final int SELECTION_TICKS = 200;

    /** Half-made ranges, per player. */
    private static final Map<UUID, Selection> SELECTIONS = new HashMap<>();

    /** {@code owner} of a selection that is on ordinary blocks of the world. */
    public static final int WORLD = -1;

    private record Selection(int owner, BlockPos first, long tick) {
    }

    public GlueItem() {
        super(new Properties().stacksTo(1).durability(DURABILITY));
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
        if (context.getLevel().isClientSide()) {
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
        return click(level, player, context.getItemInHand(), WORLD, pos,
                GlueStore.get(level), null, null);
    }

    /** Right-click with glue on a hull that is already physical. */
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
        BlockPos cell = hit.immutable();
        // The hull's own set: the click grows it in place, then the hull syncs it.
        return click(level, player, stack, ship.getId(), cell, null,
                ship.getGlue(), ship::markGlueDirty);
    }

    /**
     * One click of the two-click range, shared by the world and hull paths.
     *
     * @param store       the level's store when the click is on ordinary blocks, else {@code null}
     * @param hullGlue    the set to grow when the click is on a hull, else {@code null}
     * @param hullChanged what to tell the hull after its glue changed
     */
    private static InteractionResult click(ServerLevel level, Player player, ItemStack stack,
                                           int owner, BlockPos pos, GlueStore store,
                                           Set<BlockPos> hullGlue, Runnable hullChanged) {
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

        // Second click: this pair of blocks is the range.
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

        Set<BlockPos> cells = resolve(level, owner, first, pos, hullGlue);
        if (cells.isEmpty()) {
            player.displayClientMessage(Component.translatable("message.astranautics.glue.none")
                    .withStyle(ChatFormatting.GRAY), true);
            return InteractionResult.CONSUME;
        }

        int fresh;
        if (store != null) {
            fresh = store.addRange(new GlueRange(first, pos, cells));
            GlueSync.sendToHolders(level);
        } else if (hullGlue != null) {
            int before = hullGlue.size();
            hullGlue.addAll(cells);
            fresh = hullGlue.size() - before;
            if (hullChanged != null) {
                hullChanged.run();
            }
        } else {
            return InteractionResult.PASS;
        }

        if (!player.getAbilities().instabuild) {
            stack.hurtAndBreak(1, player,
                    broken -> broken.broadcastBreakEvent(player.getUsedItemHand()));
        }
        level.playSound(null, pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D,
                SoundEvents.SLIME_BLOCK_PLACE, SoundSource.PLAYERS, 0.8F, 0.9F);
        player.displayClientMessage(Component.translatable("message.astranautics.glue.glued",
                        fresh, cells.size())
                .withStyle(ChatFormatting.AQUA), true);
        return InteractionResult.CONSUME;
    }

    /** The blocks a range glues: the world's blocks, or the hull's own cells when it is a hull. */
    private static Set<BlockPos> resolve(ServerLevel level, int owner, BlockPos first,
                                         BlockPos second, Set<BlockPos> hullGlue) {
        if (hullGlue != null) {
            return GlueRange.resolve(first, second, hullGlue::contains, GlueRange.MAX_VOLUME);
        }
        return GlueRange.resolve(first, second,
                at -> ShipAssembler.isAssemblable(level, at), GlueRange.MAX_VOLUME);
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
