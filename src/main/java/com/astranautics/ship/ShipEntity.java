package com.astranautics.ship;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import com.astranautics.registry.ModEntities;
import com.astranautics.physics.ShipPhysics;
import com.astranautics.physics.AtmosphereHelper;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

public class ShipEntity extends Entity {
    private static final EntityDataAccessor<Boolean> DATA_IS_ASSEMBLED = SynchedEntityData.defineId(ShipEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Float> DATA_MASS = SynchedEntityData.defineId(ShipEntity.class, EntityDataSerializers.FLOAT);

    // 物理演算コア（サーバー主導）
    private ShipPhysics physics;
    // ブロックデータ（組み立て時にスキャンしたブロック）
    private List<BlockPos> blockPositions = new ArrayList<>();
    private List<BlockState> blockStates = new ArrayList<>();

    public ShipEntity(EntityType<? extends ShipEntity> type, Level level) {
        super(type, level);
        this.physics = new ShipPhysics(this);
    }

    public ShipEntity(Level level, BlockPos pos) {
        this(ModEntities.SHIP.get(), level);
        this.setPos(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
    }

    @Override
    protected void defineSynchedData() {
        this.entityData.define(DATA_IS_ASSEMBLED, false);
        this.entityData.define(DATA_MASS, 0.0f);
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        this.entityData.set(DATA_IS_ASSEMBLED, tag.getBoolean("Assembled"));
        this.entityData.set(DATA_MASS, tag.getFloat("Mass"));
        // ブロックデータの読み込み（将来）
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putBoolean("Assembled", this.entityData.get(DATA_IS_ASSEMBLED));
        tag.putFloat("Mass", this.entityData.get(DATA_MASS));
        // ブロックデータの保存（将来）
    }

    @Override
    public void tick() {
        super.tick();
        if (!this.level().isClientSide()) {
            // 物理演算（サーバー主導）
            if (this.entityData.get(DATA_IS_ASSEMBLED)) {
                // 高度による大気密度・重力の計算（Y=1500 で宇宙）
                double altitude = this.getY();
                double density = AtmosphereHelper.getDensity(altitude);
                double gravity = AtmosphereHelper.getGravity(altitude);

                // 物理ステップ（固定タイムステップ）
                this.physics.step(0.05f, density, gravity);

                // 位置・回転を同期（クライアントへ）
                this.setPos(this.physics.getPosition().x, this.physics.getPosition().y, this.physics.getPosition().z);
                this.setYRot((float) Math.toDegrees(this.physics.getRotation().y));
                this.setXRot((float) Math.toDegrees(this.physics.getRotation().x));
            }
        } else {
            // クライアント側：予測・補間（将来）
        }
    }

    // 組み立て（Assemble）
    public void assemble(List<BlockPos> positions, List<BlockState> states, float mass) {
        this.blockPositions = positions;
        this.blockStates = states;
        this.entityData.set(DATA_MASS, mass);
        this.entityData.set(DATA_IS_ASSEMBLED, true);
        this.physics.setMass(mass);
        // ブロックをエンティティに変換（将来：ブロックを非表示にしてエンティティで描画）
    }

    // 解体（Disassemble）
    public void disassemble() {
        // ブロックを元の位置に戻す（グリッドに揃える）
        for (int i = 0; i < blockPositions.size(); i++) {
            BlockPos pos = blockPositions.get(i);
            BlockState state = blockStates.get(i);
            if (this.level() instanceof ServerLevel serverLevel) {
                serverLevel.setBlock(pos, state, 3);
            }
        }
        this.discard();
    }

    // 操縦開始（Helm を右クリックしたとき）
    public void startPiloting(Player player) {
        // プレイヤーを船に乗せる（将来：座席ブロックに配置）
        // 操縦入力（helm）をサーバーに送信（将来：SimpleChannel）
        player.sendMessage(net.minecraft.network.chat.Component.literal("船の操縦を開始しました。"), player.getUUID());
    }

    @Override
    protected boolean canAddPassenger(Entity passenger) {
        return true;
    }

    public static ShipEntity create(Level level, BlockPos pos, List<BlockPos> positions, List<BlockState> states, float mass) {
        ShipEntity ship = new ShipEntity(level, pos);
        ship.assemble(positions, states, mass);
        level.addFreshEntity(ship);
        return ship;
    }
}
