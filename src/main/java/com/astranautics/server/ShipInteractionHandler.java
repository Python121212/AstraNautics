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

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** 構造体への操作（叩く / 使う）をサーバー側で処理する。 */
public final class ShipInteractionHandler {

    /** 打撃のインパルス [N·s]。 */
    private static final double PUNCH_IMPULSE = 3500.0;
    /** 連打で角速度が積み上がらないようにするクールダウン [tick]。 */
    private static final long PUNCH_COOLDOWN_TICKS = 8;
    /** プレイヤーごとの最終打撃時刻。 */
    private static final Map<UUID, Long> LAST_PUNCH = new HashMap<>();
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
            long now = level.getGameTime();
            Long last = LAST_PUNCH.get(player.getUUID());
            if (last != null && now - last < PUNCH_COOLDOWN_TICKS) {
                return;
            }
            LAST_PUNCH.put(player.getUUID(), now);

            // 叩く → インパルス。重心寄りの点に加えて、回転しすぎないようにする
            Vec3 view = player.getViewVector(1.0F).normalize();
            // 下向きの成分は地面に受け止められるので、そのまま入れると
            // 地面に押し込まれてばねで跳ね返る（トランポリン化）原因になる。
            // 打撃は常に水平方向。上向き成分が入ると構造体が打ち上げられて
            // 「ジャンプ」してしまうため、視線の水平成分だけを使う。
            Vec3 horizontal = new Vec3(view.x, 0.0, view.z);
            Vec3 direction;
            if (horizontal.lengthSqr() > 1.0e-4) {
                direction = horizontal.normalize();
            } else {
                // 真下/真上を見ているときはプレイヤーの体の向き（水平）
                var facing = player.getDirection();
                direction = new Vec3(facing.getStepX(), 0.0, facing.getStepZ());
                if (direction.lengthSqr() < 1.0e-4) {
                    direction = new Vec3(0.0, 0.0, 1.0);
                }
                direction = direction.normalize();
            }
            // 重心に近い点に加える（回転しすぎて「くるくる回る」のを防ぐ）
            Vec3 applyPoint = ship.getPosition().add(hitPoint.subtract(ship.getPosition()).scale(0.85));
            ship.applyImpulse(applyPoint, direction.scale(PUNCH_IMPULSE));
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
