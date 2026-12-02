package com.astranautics.item;

import com.astranautics.AstraNautics;
import com.astranautics.config.AstraConfig;
import com.astranautics.entity.ModEntities;
import com.astranautics.entity.PhysicsShip;
import com.astranautics.physics.DissolvePlacement;
import com.astranautics.physics.GlueCodec;
import com.astranautics.physics.ShipStructure;
import com.astranautics.physics.ShipStructureCodec;
import com.astranautics.physics.VoxelShapes;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A blueprint: the design of one ship, kept on an item.
 *
 * <p><b>Recording</b>: sneak + right-click a hull that is already physical - its blocks, its glue
 * and the contents of its chests go onto the paper. <b>Placing</b>: right-click a block (or the
 * air) and the ship appears there as a <b>physical</b> hull again, not as loose blocks, so a
 * finished build can be put down anywhere without rebuilding it.</p>
 *
 * <p>The design is stored as the same encoded structure the entity itself saves, plus the glue
 * cells and the block entity data, so chests, signs and machines keep their contents. Placing
 * looks for room the same way disassembly does: the hull is lifted until every block it would
 * occupy is free, so a blueprint never drops a ship into a wall or a house.</p>
 */
public class BlueprintItem extends Item {
    private static final String STRUCTURE_TAG = "Structure";
    private static final String GLUE_TAG = "GlueCells";
    private static final String DATA_TAG = "BlockEntities";
    private static final String NAME_TAG = "DesignName";

    /** How far in front of the player a right-click in the air puts the ship. */
    private static final double AIR_REACH = 3.0D;

    /** What a blank blueprint of this kind puts down. */
    private final java.util.function.Supplier<TestShipDesigns.Design> builtIn;

    public BlueprintItem() {
        this(TestShipDesigns::engineShip);
    }

    public BlueprintItem(java.util.function.Supplier<TestShipDesigns.Design> builtIn) {
        super(new Properties().stacksTo(1));
        this.builtIn = builtIn;
    }

    /** The name of the ship this blueprint builds when it is still blank. */
    private String builtInName() {
        return this.builtIn.get().nameKey();
    }

    /** True when nothing was recorded on this blueprint yet. */
    public static boolean isEmpty(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        return tag == null || tag.getString(STRUCTURE_TAG).isEmpty();
    }

    /** How many blocks the recorded design has (0 for a blank blueprint). */
    public static int blockCount(ItemStack stack) {
        ShipStructure structure = designOf(stack);
        return structure == null ? 0 : structure.voxels().size();
    }

    /** The recorded design, or null when the blueprint is blank. */
    public static ShipStructure designOf(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        if (tag == null) {
            return null;
        }
        try {
            return ShipStructureCodec.decode(tag.getString(STRUCTURE_TAG));
        } catch (RuntimeException exception) {
            AstraNautics.LOGGER.warn("[astranautics] a blueprint holds a design this version cannot "
                    + "read; it is treated as blank", exception);
            return null;
        }
    }

    /**
     * Copies a physical hull onto the paper.
     *
     * @return how many blocks were recorded, 0 when the hull had no structure
     */
    public static int record(ItemStack stack, PhysicsShip ship) {
        ShipStructure structure = ship.getStructure();
        if (structure == null) {
            return 0;
        }
        CompoundTag tag = stack.getOrCreateTag();
        tag.putString(STRUCTURE_TAG, ShipStructureCodec.encode(structure));
        tag.putString(GLUE_TAG, GlueCodec.encodeCells(ship.glueCells()));
        tag.putString(NAME_TAG, ship.getName().getString());

        Map<BlockPos, CompoundTag> data = ship.blockEntityData();
        if (!data.isEmpty()) {
            ListTag list = new ListTag();
            for (Map.Entry<BlockPos, CompoundTag> entry : data.entrySet()) {
                CompoundTag voxelTag = new CompoundTag();
                voxelTag.putInt("X", entry.getKey().getX());
                voxelTag.putInt("Y", entry.getKey().getY());
                voxelTag.putInt("Z", entry.getKey().getZ());
                voxelTag.put("Data", entry.getValue().copy());
                list.add(voxelTag);
            }
            tag.put(DATA_TAG, list);
        } else {
            tag.remove(DATA_TAG);
        }
        return structure.voxels().size();
    }

    private static Map<BlockPos, CompoundTag> storedData(CompoundTag tag) {
        Map<BlockPos, CompoundTag> data = new LinkedHashMap<>();
        if (tag == null || !tag.contains(DATA_TAG, Tag.TAG_LIST)) {
            return data;
        }
        ListTag list = tag.getList(DATA_TAG, Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag voxelTag = list.getCompound(i);
            data.put(new BlockPos(voxelTag.getInt("X"), voxelTag.getInt("Y"), voxelTag.getInt("Z")),
                    voxelTag.getCompound("Data").copy());
        }
        return data;
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        BlockPos at = context.getClickedPos().relative(context.getClickedFace());
        if (level.isClientSide) {
            // Nothing to preview: a hull is a server-side body. Claim the click so the client
            // does not swing the arm and try again.
            return InteractionResult.SUCCESS;
        }
        return place(level, context.getPlayer(), context.getItemInHand(), at);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level.isClientSide) {
            return InteractionResultHolder.success(stack);
        }
        Vec3 aim = player.getEyePosition().add(player.getLookAngle().scale(AIR_REACH));
        place(level, player, stack, BlockPos.containing(aim.x, aim.y, aim.z));
        return InteractionResultHolder.consume(stack);
    }

    /** Puts the recorded ship down with its lowest block at {@code corner}. */
    private static InteractionResult place(Level level, Player player, ItemStack stack,
                                           BlockPos corner) {
        if (!(level instanceof ServerLevel serverLevel)) {
            return InteractionResult.PASS;
        }
        // A blank blueprint is the test ship: a finished boat, ready to sail, so the physics can
        // be tried without building anything first.
        ShipStructure structure = designOf(stack);
        Set<BlockPos> glue = new LinkedHashSet<>();
        Map<BlockPos, CompoundTag> extraData = new LinkedHashMap<>();
        boolean testShip = structure == null;
        if (testShip) {
            TestShipDesigns.Design design = this.builtIn.get();
            try {
                structure = ShipStructure.of(design.voxels());
            } catch (RuntimeException exception) {
                AstraNautics.LOGGER.error("[astranautics] the built-in test ship could not be built",
                        exception);
                return InteractionResult.CONSUME;
            }
            glue.addAll(design.glue());
            extraData.putAll(design.data());
        }
        if (structure.voxels().size() > AstraConfig.MAX_BLOCKS.get()) {
            if (player != null) {
                player.displayClientMessage(Component.translatable(
                        "message.astranautics.blueprint.too_big", structure.voxels().size(),
                        AstraConfig.MAX_BLOCKS.get()).withStyle(ChatFormatting.RED), false);
            }
            return InteractionResult.CONSUME;
        }

        // Room first: the hull is lifted until every block it would occupy is air or fluid, the
        // same rule disassembly uses. A blueprint never drops a ship into a house.
        List<BlockPos> targets = new ArrayList<>(structure.voxels().size());
        for (BlockPos cell : structure.voxels().keySet()) {
            targets.add(corner.offset(cell));
        }
        int lift = DissolvePlacement.liftTo(targets,
                at -> DissolvePlacement.clear(serverLevel.getBlockState(at)),
                DissolvePlacement.MAX_LIFT);
        if (lift < 0) {
            if (player != null) {
                player.displayClientMessage(Component.translatable(
                        "message.astranautics.blueprint.no_room").withStyle(ChatFormatting.RED), false);
            }
            return InteractionResult.CONSUME;
        }
        BlockPos base = corner.above(lift);

        CompoundTag tag = stack.getTag();
        if (tag != null) {
            glue.addAll(GlueCodec.decodeCells(tag.getString(GLUE_TAG)));
        }
        Map<BlockPos, CompoundTag> blockEntityData = new LinkedHashMap<>(storedData(tag));
        blockEntityData.putAll(extraData);

        PhysicsShip ship;
        try {
            Vector3d com = structure.getCenterOfMass();
            Vector3d worldCenter = new Vector3d(base.getX() + com.x, base.getY() + com.y,
                    base.getZ() + com.z);
            ship = ModEntities.PHYSICS_SHIP.get().create(serverLevel);
            if (ship == null) {
                return InteractionResult.CONSUME;
            }
            ship.initialise(structure, worldCenter);
            ship.setBlockEntityData(blockEntityData);
            ship.adoptGlue(glue);
            if (testShip) {
                ship.setCustomName(Component.translatable(this.builtInName()));
            }
        } catch (RuntimeException exception) {
            AstraNautics.LOGGER.error("[astranautics] a blueprint could not build its ship at {}",
                    base, exception);
            if (player != null) {
                player.displayClientMessage(Component.translatable(
                        "message.astranautics.blueprint.broken").withStyle(ChatFormatting.RED), false);
            }
            return InteractionResult.CONSUME;
        }

        if (!serverLevel.addFreshEntity(ship)) {
            return InteractionResult.CONSUME;
        }
        if (player != null) {
            // The paper is not spent: it is a design, and a design can be built again.
            player.displayClientMessage(Component.translatable(
                            "message.astranautics.blueprint.placed", structure.voxels().size())
                    .withStyle(ChatFormatting.GRAY), false);
            // Mass against what the hull can push aside: the number that says whether it floats.
            player.displayClientMessage(Component.translatable("message.astranautics.blueprint.stats",
                            String.format("%.1f", structure.getMass()),
                            String.format("%.1f", displacement(structure)))
                    .withStyle(structure.getMass() < displacement(structure)
                            ? ChatFormatting.AQUA : ChatFormatting.RED), false);
        }
        return InteractionResult.CONSUME;
    }

    /**
     * The most water a hull can push aside, in blocks: every block counts as its own volume.
     * A hull floats while its mass is below this (water is 1.0 per block).
     */
    public static double displacement(ShipStructure structure) {
        double volume = 0.0D;
        for (BlockState state : structure.voxels().values()) {
            volume += VoxelShapes.volume(state);
        }
        return volume;
    }

    @Override
    public void appendHoverText(ItemStack stack, Level level, List<Component> tooltip,
                                TooltipFlag flag) {
        if (isEmpty(stack)) {
            tooltip.add(Component.translatable(this.builtInName()).withStyle(ChatFormatting.AQUA));
            tooltip.add(Component.translatable("tooltip.astranautics.blueprint.test_ship")
                    .withStyle(ChatFormatting.DARK_GRAY));
            tooltip.add(Component.translatable("tooltip.astranautics.blueprint.empty")
                    .withStyle(ChatFormatting.DARK_GRAY));
            return;
        }
        tooltip.add(Component.translatable("tooltip.astranautics.blueprint.design",
                blockCount(stack)).withStyle(ChatFormatting.AQUA));
        tooltip.add(Component.translatable("tooltip.astranautics.blueprint.use")
                .withStyle(ChatFormatting.DARK_GRAY));
    }
}
