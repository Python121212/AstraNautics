package com.astranautics.client;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

/**
 * クライアント側の構造体キャッシュ。
 * サーバーから受け取った姿勢を補間して描画する。
 */
public final class ClientShipManager {

    private static final ClientShipManager INSTANCE = new ClientShipManager();

    private final Map<Integer, ClientShip> ships = new LinkedHashMap<>();

    private ClientShipManager() {
    }

    public static ClientShipManager get() {
        return INSTANCE;
    }

    public Collection<ClientShip> ships() {
        return ships.values();
    }

    public void create(int id, ResourceLocation dimension, double x, double y, double z,
                       float qx, float qy, float qz, float qw, Map<BlockPos, BlockState> blocks) {
        ships.put(id, new ClientShip(id, dimension, new Vec3(x, y, z),
                new Quaternionf(qx, qy, qz, qw).normalize(), blocks));
    }

    public void update(int id, double x, double y, double z,
                       float qx, float qy, float qz, float qw,
                       double vx, double vy, double vz) {
        ClientShip ship = ships.get(id);
        if (ship == null) {
            return;
        }
        ship.applyUpdate(new Vec3(x, y, z), new Quaternionf(qx, qy, qz, qw).normalize(),
                new Vec3(vx, vy, vz));
    }

    public void remove(int id) {
        ships.remove(id);
    }

    public void clear() {
        ships.clear();
    }
}
