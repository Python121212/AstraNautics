package com.astranautics.physics;

import net.minecraft.world.phys.Vec3;
import com.astranautics.ship.ShipEntity;

public class ShipPhysics {
    private ShipEntity ship;
    private Vec3 position;
    private Vec3 velocity;
    private Vec3 rotation;
    private Vec3 angularVelocity;
    private float mass;
    private float inertia;

    public ShipPhysics(ShipEntity ship) {
        this.ship = ship;
        this.position = ship.position();
        this.velocity = Vec3.ZERO;
        this.rotation = Vec3.ZERO;
        this.angularVelocity = Vec3.ZERO;
        this.mass = 1.0f;
        this.inertia = 1.0f;
    }

    public void setMass(float mass) {
        this.mass = mass;
        // 慣性モーメントの計算（船のサイズに応じて）
        this.inertia = mass * 0.1f;
    }

    public void step(float dt, double density, double gravity) {
        // 1. 外力の計算（スラスター推力、重力、抗力、浮力）
        Vec3 force = Vec3.ZERO;
        Vec3 torque = Vec3.ZERO;

        // 重力（高度に応じて弱まる）
        force = force.add(0, -gravity * mass, 0);

        // 抗力（大気密度に応じて）
        if (density > 0) {
            Vec3 drag = velocity.scale(-0.1 * density);
            force = force.add(drag);
        }

        // スラスター推力（操縦入力に応じて：将来）
        // 例: forward, backward, left, right, up, down, pitch, yaw, roll

        // 2. 積分（半陰的オイラー法）
        // 加速度 = 力 / 質量
        Vec3 acceleration = force.scale(1.0 / mass);
        velocity = velocity.add(acceleration.scale(dt));
        position = position.add(velocity.scale(dt));

        // 角加速度 = トルク / 慣性モーメント
        Vec3 angularAcceleration = torque.scale(1.0 / inertia);
        angularVelocity = angularVelocity.add(angularAcceleration.scale(dt));
        rotation = rotation.add(angularVelocity.scale(dt));

        // 3. 船エンティティに反映
        ship.setPos(position.x, position.y, position.z);
    }

    public Vec3 getPosition() { return position; }
    public Vec3 getVelocity() { return velocity; }
    public Vec3 getRotation() { return rotation; }
    public Vec3 getAngularVelocity() { return angularVelocity; }
}
