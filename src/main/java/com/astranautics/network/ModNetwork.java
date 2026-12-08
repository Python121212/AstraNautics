package com.astranautics.network;

import java.util.Optional;

import com.astranautics.AstraNautics;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

/**
 * サーバー → クライアントの同期チャンネル。
 *
 * <p>物理はサーバー権威なので、クライアントへは「結果」だけを送る
 * （docs/DESIGN.md §3.5）。</p>
 */
public final class ModNetwork {

    private static final String PROTOCOL = "1";

    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(AstraNautics.MOD_ID, "main"),
            () -> PROTOCOL,
            PROTOCOL::equals,
            PROTOCOL::equals);

    private ModNetwork() {
    }

    public static void register() {
        int index = 0;
        CHANNEL.registerMessage(index++, ShipCreatePacket.class,
                ShipCreatePacket::encode,
                ShipCreatePacket::decode,
                ShipCreatePacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(index++, ShipUpdatePacket.class,
                ShipUpdatePacket::encode,
                ShipUpdatePacket::decode,
                ShipUpdatePacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(index++, ShipRemovePacket.class,
                ShipRemovePacket::encode,
                ShipRemovePacket::decode,
                ShipRemovePacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(index, ShipInteractPacket.class,
                ShipInteractPacket::encode,
                ShipInteractPacket::decode,
                ShipInteractPacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        AstraNautics.LOGGER.info("[AstraNautics] ネットワークチャンネル登録完了 (protocol={})", PROTOCOL);
    }

    /** サーバーへ送る（クライアント専用）。 */
    public static void toServer(Object message) {
        CHANNEL.sendToServer(message);
    }

    /** そのレベル（ディメンション）の全プレイヤーへ送る。 */
    public static void toLevel(ServerLevel level, Object message) {
        CHANNEL.send(PacketDistributor.DIMENSION.with(level::dimension), message);
    }
}
