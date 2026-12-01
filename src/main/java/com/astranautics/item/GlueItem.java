package com.astranautics.item;

import com.astranautics.entity.PhysicsShip;
import com.astranautics.network.GlueSync;
import com.astranautics.physics.GlueStore;
import com.astranautics.physics.HullGraph;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Glue, used the way Create: Aeronautics uses Super Glue: <b>on the build, before it becomes
 * physical</b>.
 *
 * <p>Click a block, click another one, and the two are bonded in the level's {@link GlueStore}.
 * The Physics Assembler reads those bonds when it decides what one contraption is, so a pair of
 * glued blocks stays one body even when everything between them is blown out - and the bonded
 * pair is what makes two pieces that do not touch face to face come out as a single hull instead
 * of two.</p>
 *
 * <p>Glue also works on a hull that is already physical (that is the original's Honey Glue role):
 * the hit test for that lives in {@link PhysicsShip#interact}, because a hull is an entity and no
 * block ever sees the click. Both paths share the same two-click flow, the same reach and the same
 * sneak-to-scrape-off behaviour.</p>
 */
public class GlueItem extends Item {
    /** Ticks a first click stays selected. */
    private static final int SELECTION_TICKS = 200;

    /** First clicks, per player: which cell is waiting for its partner. */
    private static final Map<UUID, Selection> SELECTIONS = new HashMap<>();

    /** {@code shipId} of a first click on an ordinary block of the world. */
    private static final int WORLD = -1;

    private record Selection(int shipId, BlockPos cell, long tick) {
    }

    public GlueItem() {
        super(new Properties().stacksTo(1).durability(64));
    }

    /** Forgets every pending first click (server start / reload). */
    public static void clearSelections() {
        SELECTIONS.clear();
    }

    /**
     * Right-click with glue on a <b>block of the world</b>, before the build is physical.
     *
     * <p>This is the normal way to use glue: the bonds are stored per dimension, the assembler
     * turns them into the glue of the hull it builds, and they are still there after the hull is
     * dissolved back into blocks.</p>
     */
    @Override
    public InteractionResult useOn(UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null) {
            return InteractionResult.PASS;
        }
        if (context.getLevel().isClientSide()) {
            noteFirstPoint(WORLD, context.getClickedPos());
            return InteractionResult.SUCCESS;
        }
        if (!(context.getLevel() instanceof ServerLevel level)) {
            return InteractionResult.PASS;
        }
        BlockPos pos = context.getClickedPos().immutable();
        BlockState state = level.getBlockState(pos);
        VoxelShape shape = state.getCollisionShape(level, pos);
        if (state.isAir() || shape.isEmpty()) {
            return InteractionResult.PASS;
        }

        GlueStore store = GlueStore.get(level);
        // add()/removeTouching() already mark the saved data dirty.
        return click(level, player, context.getItemInHand(), WORLD, pos,
                store::all, () -> {
                }, pos, cell -> {
                }, store);
    }

    /**
     * Right-click with glue on a hull that is already physical.
     *
     * @param hit the cell under the crosshair, or {@code null} when the ray missed the hull
     */
    public static InteractionResult handle(PhysicsShip ship, Player player, BlockPos hit, ItemStack stack) {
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
        return click(level, player, stack, ship.getId(), hit.immutable(),
                ship::getGlue, ship::markGlueDirty,
                BlockPos.containing(ship.getX(), ship.getY(), ship.getZ()),
                cell -> ship.structureParticles(cell, 8), null);
    }

    /**
     * One click, shared by both targets.
     *
     * @param store the world store when the click is on blocks, or {@code null} for a hull
     */
    private static InteractionResult click(ServerLevel level, Player player, ItemStack stack,
                                           int owner, BlockPos hit,
                                           Supplier<Set<HullGraph.Bond>> bonds,
                                           Runnable changed, BlockPos soundAt,
                                           Consumer<BlockPos> particles,
                                           GlueStore store) {
        // Sneak + click takes the glue off again, so a wrong weld is not permanent.
        if (player.isShiftKeyDown()) {
            int removed = 0;
            if (store != null) {
                removed = store.removeTouching(hit);
            } else {
                Set<HullGraph.Bond> current = bonds.get();
                for (HullGraph.Bond bond : new LinkedHashSet<>(current)) {
                    if (bond.touches(hit) && current.remove(bond)) {
                        removed++;
                    }
                }
                if (removed > 0) {
                    changed.run();
                }
            }
            SELECTIONS.remove(player.getUUID());
            if (removed == 0) {
                player.displayClientMessage(Component.translatable("message.astranautics.glue.none")
                        .withStyle(ChatFormatting.GRAY), true);
                return InteractionResult.CONSUME;
            }
            GlueSync.sendToHolders(level);
            level.playSound(null, soundAt.getX(), soundAt.getY(), soundAt.getZ(),
                    SoundEvents.SLIME_BLOCK_BREAK, SoundSource.PLAYERS, 0.6F, 1.3F);
            player.displayClientMessage(Component.translatable("message.astranautics.glue.removed", removed)
                    .withStyle(ChatFormatting.YELLOW), true);
            return InteractionResult.CONSUME;
        }

        long now = level.getGameTime();
        Selection selection = SELECTIONS.get(player.getUUID());
        boolean sameSide = selection != null && selection.shipId() == owner
                && now - selection.tick() <= SELECTION_TICKS;

        if (!sameSide) {
            SELECTIONS.put(player.getUUID(), new Selection(owner, hit.immutable(), now));
            player.displayClientMessage(Component.translatable("message.astranautics.glue.first",
                            hit.getX(), hit.getY(), hit.getZ())
                    .withStyle(ChatFormatting.GRAY), true);
            level.playSound(null, soundAt.getX(), soundAt.getY(), soundAt.getZ(),
                    SoundEvents.SLIME_BLOCK_PLACE, SoundSource.PLAYERS, 0.4F, 1.6F);
            return InteractionResult.CONSUME;
        }

        SELECTIONS.remove(player.getUUID());
        BlockPos first = selection.cell();
        if (first.equals(hit)) {
            player.displayClientMessage(Component.translatable("message.astranautics.glue.same")
                    .withStyle(ChatFormatting.GRAY), true);
            return InteractionResult.CONSUME;
        }

        HullGraph.Bond bond = HullGraph.Bond.of(first, hit);
        if (bond.distance() > HullGraph.GLUE_REACH) {
            player.displayClientMessage(Component.translatable("message.astranautics.glue.too_far",
                            HullGraph.GLUE_REACH)
                    .withStyle(ChatFormatting.RED), true);
            return InteractionResult.CONSUME;
        }
        Set<HullGraph.Bond> current = store != null ? null : bonds.get();
        boolean already = store != null ? store.contains(bond) : current.contains(bond);
        if (already) {
            player.displayClientMessage(Component.translatable("message.astranautics.glue.already")
                    .withStyle(ChatFormatting.GRAY), true);
            return InteractionResult.CONSUME;
        }

        if (store != null) {
            store.add(bond);
        } else {
            current.add(bond);
            changed.run();
        }
        GlueSync.sendToHolders(level);
        if (!player.getAbilities().instabuild) {
            stack.hurtAndBreak(1, player, broken -> broken.broadcastBreakEvent(player.getUsedItemHand()));
        }
        level.playSound(null, soundAt.getX(), soundAt.getY(), soundAt.getZ(),
                SoundEvents.SLIME_BLOCK_PLACE, SoundSource.PLAYERS, 0.8F, 0.9F);
        particles.accept(first);
        particles.accept(hit);
        player.displayClientMessage(Component.translatable("message.astranautics.glue.bound",
                        first.getX(), first.getY(), first.getZ(), hit.getX(), hit.getY(), hit.getZ(),
                        String.format("%.1f", bond.distance()))
                .withStyle(ChatFormatting.AQUA), true);
        return InteractionResult.CONSUME;
    }

    /** Client-side bookkeeping for the first point, so the marker can light it up. */
    private static void noteFirstPoint(int owner, BlockPos cell) {
        net.minecraftforge.fml.DistExecutor.unsafeRunWhenOn(
                net.minecraftforge.api.distmarker.Dist.CLIENT,
                () -> () -> com.astranautics.client.ClientGlueHook.note(owner, cell));
    }
}
