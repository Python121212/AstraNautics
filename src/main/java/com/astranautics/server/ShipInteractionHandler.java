package com.astranautics.server;

import com.astranautics.block.AssemblerBlock;
import com.astranautics.network.ShipInteractPacket;
import com.astranautics.ship.Ship;
import com.astranautics.ship.ShipManager;
import com.astranautics.ship.StructureAssembler;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** 構造体への操作（叩く / 使う）をサーバー側で処理する。 */
public final class ShipInteractionHandler {

    /** 打撃のインパルス [N·s]。 */
    private static final double PUNCH_IMPULSE = 8000.0;
    /** 操作可能な距離の二乗 [m^2]。 */
    private static final double MAX_REACH_SQ = 12.0 * 12.0;

    private ShipInteractionHandler() {
    }

    public static void handle(ServerPlayer player, ShipInteractPacket msg) {
        ServerLevel level = (ServerLevel) player.level();
        Ship ship = ShipManager.get(level).get(msg.shipId());
        if (ship == null) {
            return;
        }

        BlockPos localPos = msg.localPos();
        BlockState state = ship.blockAt(localPos);
        if (state == null) {
            return;
        }

        Vec3 eye = player.getEyePosition();
        Vec3 hitPoint = ship.toWorld(ship.blockLocalCenter(localPos));
        if (hitPoint.distanceToSqr(eye) > MAX_REACH_SQ) {
            return;
        }

        if (msg.attack()) {
            // 叩く → インパルス（重心から外れた点を叩くと回転も生まれる）
            Vec3 direction = player.getViewVector(1.0F).normalize();
            ship.applyImpulse(hitPoint, direction.scale(PUNCH_IMPULSE));
            player.resetFallDistance();
            return;
        }

        // 使う → 組立器なら解体（組立器をもう一度右クリックでブロックに戻る）
        if (state.getBlock() instanceof AssemblerBlock) {
            int blocks = ship.getBlocks().size();
            StructureAssembler.disassemble(level, ship);
            player.displayClientMessage(
                    Component.translatable("astranautics.message.disassembled", blocks), true);
        }
    }
}
