package com.astranautics.ship;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

import com.astranautics.network.ModNetwork;
import com.astranautics.network.ShipCreatePacket;
import com.astranautics.network.ShipRemovePacket;
import com.astranautics.network.ShipUpdatePacket;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

/**
 * サーバー側の構造体管理。レベル（ディメンション）ごとに 1 つ。
 * 物理はここから固定ステップで回す。
 */
public final class ShipManager {

    private static final Map<ResourceKey<Level>, ShipManager> MANAGERS = new LinkedHashMap<>();

    /** 1 tick = 0.05 s。固定ステップで 2 分割する。 */
    private static final int SUB_STEPS = 2;
    private static final double TICK_SECONDS = 0.05;

    private final ServerLevel level;
    private final Map<Integer, Ship> ships = new LinkedHashMap<>();
    private int nextId = 1;
    private int tickCounter;

    private ShipManager(ServerLevel level) {
        this.level = level;
    }

    public static ShipManager get(ServerLevel level) {
        return MANAGERS.computeIfAbsent(level.dimension(), key -> new ShipManager(level));
    }

    public static void clearAll() {
        MANAGERS.clear();
    }

    public Collection<Ship> ships() {
        return ships.values();
    }

    public int count() {
        return ships.size();
    }

    /** ブロック構成から構造体を生成する（Phase 0 ではコマンドから呼ぶ）。 */
    public Ship spawn(BlockPos originBlock, Vec3 origin, Map<BlockPos, BlockState> blocks) {
        int id = nextId++;
        Ship ship = new Ship(id, blocks, originBlock, origin, new Quaternionf());
        ships.put(id, ship);
        ModNetwork.toLevel(level, new ShipCreatePacket(ship, level.dimension().location()));
        return ship;
    }

    public Ship get(int id) {
        return ships.get(id);
    }

    public void remove(int id) {
        if (ships.remove(id) != null) {
            ModNetwork.toLevel(level, new ShipRemovePacket(id));
        }
    }

    public void clear() {
        for (Integer id : new ArrayList<>(ships.keySet())) {
            remove(id);
        }
    }

    /** サーバーのレベル tick から毎 tick 呼ばれる。 */
    public void tick() {
        if (ships.isEmpty()) {
            return;
        }
        tickCounter++;
        double dt = TICK_SECONDS / SUB_STEPS;

        for (Ship ship : ships.values()) {
            ship.snapshotPrevious();
            for (int i = 0; i < SUB_STEPS; i++) {
                ship.step(level, dt);
            }
        }

        carryPlayers();

        // 2 tick ごとに姿勢を同期（帯域節約・docs/DESIGN.md §3.5）
        if (tickCounter % 2 == 0) {
            for (Ship ship : ships.values()) {
                ModNetwork.toLevel(level, new ShipUpdatePacket(ship));
            }
        }
    }

    /** 構造体の上に立っているプレイヤーを、構造体の移動に追従させる。 */
    private void carryPlayers() {
        if (level.players().isEmpty()) {
            return;
        }
        for (ServerPlayer player : level.players()) {
            Vec3 feet = player.position();
            for (Ship ship : ships.values()) {
                if (!ship.isStandingOn(feet)) {
                    continue;
                }
                Vec3 carried = ship.carryFromPrevious(feet);
                if (carried.distanceToSqr(feet) < 1.0e-8) {
                    break;
                }
                player.teleportTo(carried.x, carried.y, carried.z);
                player.resetFallDistance();
                player.setOnGround(true);
                Vec3 shipVelocity = ship.getVelocity();
                player.setDeltaMovement(
                        player.getDeltaMovement().x + shipVelocity.x,
                        player.getDeltaMovement().y,
                        player.getDeltaMovement().z + shipVelocity.z);
                break;
            }
        }
    }
}
