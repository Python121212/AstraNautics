package com.astranautics.network;

import com.astranautics.AstraNautics;
import com.astranautics.entity.PhysicsShip;
import com.astranautics.physics.VoxelMining;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.function.Supplier;

/**
 * Client to server channel: "still holding the attack button on this hull voxel" (so the
 * server can mine with survival timings), "this dial was turned to this angle", and "these
 * are the steering keys of the player riding this hull". The server answers with the mining
 * progress of each voxel, so the client can draw cracks on it like a normal block.
 */
public final class PhysicsNetwork {
    private static final String PROTOCOL = "3";

    public static final SimpleChannel CHANNEL = NetworkRegistry.ChannelBuilder
            .named(new ResourceLocation(AstraNautics.MODID, "physics"))
            .networkProtocolVersion(() -> PROTOCOL)
            .clientAcceptedVersions(PROTOCOL::equals)
            .serverAcceptedVersions(PROTOCOL::equals)
            .simpleChannel();

    private PhysicsNetwork() {
    }

    public static void init() {
        int id = 0;
        CHANNEL.messageBuilder(MineTick.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(MineTick::encode)
                .decoder(MineTick::decode)
                .consumerMainThread(MineTick::handle)
                .add();
        CHANNEL.messageBuilder(SetRotator.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(SetRotator::encode)
                .decoder(SetRotator::decode)
                .consumerMainThread(SetRotator::handle)
                .add();
        CHANNEL.messageBuilder(ControlInput.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(ControlInput::encode)
                .decoder(ControlInput::decode)
                .consumerMainThread(ControlInput::handle)
                .add();
        CHANNEL.messageBuilder(GlueSync.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(GlueSync::encode)
                .decoder(GlueSync::decode)
                .consumerMainThread(GlueSync::handle)
                .add();
        CHANNEL.messageBuilder(SetGlueMode.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(SetGlueMode::encode)
                .decoder(SetGlueMode::decode)
                .consumerMainThread(SetGlueMode::handle)
                .add();
        CHANNEL.messageBuilder(ShipContent.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(ShipContent::encode)
                .decoder(ShipContent::decode)
                .consumerMainThread(ShipContent::handle)
                .add();
        CHANNEL.messageBuilder(MineState.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(MineState::encode)
                .decoder(MineState::decode)
                .consumerMainThread(MineState::handle)
                .add();
    }

    /**
     * Client -&gt; server: the rider's steering keys, as {@link com.astranautics.physics.Wings}
     * bits. Sent while a player is sitting on a hull, so the server knows which way the wings
     * should be trimmed.
     */
    public record ControlInput(int shipId, int bits) {
        public void encode(FriendlyByteBuf buffer) {
            buffer.writeVarInt(this.shipId);
            buffer.writeByte(this.bits);
        }

        public static ControlInput decode(FriendlyByteBuf buffer) {
            return new ControlInput(buffer.readVarInt(), buffer.readUnsignedByte());
        }

        public void handle(Supplier<NetworkEvent.Context> supplier) {
            NetworkEvent.Context context = supplier.get();
            ServerPlayer player = context.getSender();
            if (player != null && player.level().getEntity(this.shipId) instanceof PhysicsShip ship
                    && ship.rider() == player) {
                ship.setControlInput(this.bits);
            }
            context.setPacketHandled(true);
        }
    }

    /** Client -&gt; server: the dial of a rotator was turned to {@code degrees}. */
    public record SetRotator(int shipId, BlockPos cell, int degrees) {
        public void encode(FriendlyByteBuf buffer) {
            buffer.writeVarInt(this.shipId);
            buffer.writeBlockPos(this.cell);
            buffer.writeVarInt(this.degrees);
        }

        public static SetRotator decode(FriendlyByteBuf buffer) {
            return new SetRotator(buffer.readVarInt(), buffer.readBlockPos(), buffer.readVarInt());
        }

        public void handle(Supplier<NetworkEvent.Context> supplier) {
            NetworkEvent.Context context = supplier.get();
            ServerPlayer player = context.getSender();
            if (player != null && player.level() instanceof net.minecraft.server.level.ServerLevel level) {
                if (level.getEntity(this.shipId) instanceof PhysicsShip ship
                        && ship.distanceToSqr(player) < 64.0D) {
                    ship.setRotatorAngle(this.cell, this.degrees);
                }
            }
            context.setPacketHandled(true);
        }
    }

    /**
     * Client -&gt; server: the glue should paint as a two-click range or as a one-click brush.
     *
     * <p>The choice is written onto the held stack, so it travels with the tool and the client can
     * draw the right preview without asking again.</p>
     */
    public record SetGlueMode(int mode) {
        public void encode(FriendlyByteBuf buffer) {
            buffer.writeVarInt(this.mode);
        }

        public static SetGlueMode decode(FriendlyByteBuf buffer) {
            return new SetGlueMode(buffer.readVarInt());
        }

        public void handle(Supplier<NetworkEvent.Context> supplier) {
            NetworkEvent.Context context = supplier.get();
            ServerPlayer player = context.getSender();
            if (player != null) {
                int mode = this.mode == com.astranautics.item.GlueItem.MODE_BRUSH
                        ? com.astranautics.item.GlueItem.MODE_BRUSH
                        : com.astranautics.item.GlueItem.MODE_RANGE;
                for (net.minecraft.world.InteractionHand hand : net.minecraft.world.InteractionHand.values()) {
                    net.minecraft.world.item.ItemStack stack = player.getItemInHand(hand);
                    if (stack.is(com.astranautics.item.ModItems.GLUE.get())) {
                        com.astranautics.item.GlueItem.setMode(stack, mode);
                    }
                }
                // The NBT changed on the server: push the stacks back so the client sees the mode.
                player.inventoryMenu.broadcastChanges();
                player.containerMenu.broadcastChanges();
                com.astranautics.item.GlueItem.clearSelections();
            }
            context.setPacketHandled(true);
        }
    }

    /** Client -&gt; server: keep mining this voxel of this ship. */
    public record MineTick(int shipId, BlockPos cell) {
        public void encode(FriendlyByteBuf buffer) {
            buffer.writeVarInt(this.shipId);
            buffer.writeBlockPos(this.cell);
        }

        public static MineTick decode(FriendlyByteBuf buffer) {
            return new MineTick(buffer.readVarInt(), buffer.readBlockPos());
        }

        public void handle(Supplier<NetworkEvent.Context> supplier) {
            NetworkEvent.Context context = supplier.get();
            ServerPlayer player = context.getSender();
            if (player != null) {
                VoxelMining.onMineTick(player, this.shipId, this.cell);
            }
            context.setPacketHandled(true);
        }
    }
}
