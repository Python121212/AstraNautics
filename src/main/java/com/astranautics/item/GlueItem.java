package com.astranautics.item;

import com.astranautics.entity.PhysicsShip;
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

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Glue for hull cells: the only thing that keeps a hull in one piece across a gap.
 *
 * <p>A physical hull is one body while its cells are connected by faces. Blow out the middle
 * of a bridge and the two halves become two bodies. Glue is how you stop that: click one cell,
 * click another, and the pair is bonded, so the hull stays one piece even when everything
 * between them is gone. That is the job Create's Super Glue / Honey Glue does for a contraption,
 * and the reason a hull is not only as strong as its thinnest neck.</p>
 *
 * <p>The cell under the crosshair is found on the server, exactly like mining: the hull entity
 * is an entity, so the hit test is ours. Two clicks on the same hull within
 * {@link #SELECTION_TICKS} make a bond; sneak + click removes every bond of that cell.</p>
 */
public class GlueItem extends Item {
    /** Ticks a first click stays selected. */
    private static final int SELECTION_TICKS = 200;

    /** First clicks, per player: which hull cell is waiting for its partner. */
    private static final Map<UUID, Selection> SELECTIONS = new HashMap<>();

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
     * One right-click with glue on a hull cell.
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

        Set<HullGraph.Bond> bonds = ship.getGlue();

        // Sneak + click takes the glue off again, so a wrong weld is not permanent.
        if (player.isShiftKeyDown()) {
            int removed = 0;
            for (HullGraph.Bond bond : new LinkedHashSet<>(bonds)) {
                if (bond.touches(hit)) {
                    bonds.remove(bond);
                    removed++;
                }
            }
            SELECTIONS.remove(player.getUUID());
            if (removed == 0) {
                player.displayClientMessage(Component.translatable("message.astranautics.glue.none")
                        .withStyle(ChatFormatting.GRAY), true);
                return InteractionResult.CONSUME;
            }
            ship.markGlueDirty();
            level.playSound(null, ship.getX(), ship.getY(), ship.getZ(),
                    SoundEvents.SLIME_BLOCK_BREAK, SoundSource.PLAYERS, 0.6F, 1.3F);
            player.displayClientMessage(Component.translatable("message.astranautics.glue.removed", removed)
                    .withStyle(ChatFormatting.YELLOW), true);
            return InteractionResult.CONSUME;
        }

        long now = level.getGameTime();
        Selection selection = SELECTIONS.get(player.getUUID());
        boolean sameHull = selection != null && selection.shipId() == ship.getId()
                && now - selection.tick() <= SELECTION_TICKS;

        if (!sameHull) {
            SELECTIONS.put(player.getUUID(), new Selection(ship.getId(), hit.immutable(), now));
            player.displayClientMessage(Component.translatable("message.astranautics.glue.first",
                            hit.getX(), hit.getY(), hit.getZ())
                    .withStyle(ChatFormatting.GRAY), true);
            level.playSound(null, ship.getX(), ship.getY(), ship.getZ(),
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
        if (bonds.contains(bond)) {
            player.displayClientMessage(Component.translatable("message.astranautics.glue.already")
                    .withStyle(ChatFormatting.GRAY), true);
            return InteractionResult.CONSUME;
        }

        bonds.add(bond);
        ship.markGlueDirty();
        if (!player.getAbilities().instabuild) {
            stack.hurtAndBreak(1, player, broken -> broken.broadcastBreakEvent(player.getUsedItemHand()));
        }
        level.playSound(null, ship.getX(), ship.getY(), ship.getZ(),
                SoundEvents.SLIME_BLOCK_PLACE, SoundSource.PLAYERS, 0.8F, 0.9F);
        ship.structureParticles(first, 8);
        ship.structureParticles(hit, 8);
        player.displayClientMessage(Component.translatable("message.astranautics.glue.bound",
                        first.getX(), first.getY(), first.getZ(), hit.getX(), hit.getY(), hit.getZ(),
                        String.format("%.1f", bond.distance()))
                .withStyle(ChatFormatting.AQUA), true);
        return InteractionResult.CONSUME;
    }
}
