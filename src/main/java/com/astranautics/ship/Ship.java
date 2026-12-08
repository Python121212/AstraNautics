package com.astranautics.ship;

import java.util.LinkedHashMap;
import java.util.Map;

import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import com.astranautics.physics.Atmosphere;
import com.astranautics.physics.BlockMass;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * 動く構造体（サブレベル）1 つ分の剛体。
 *
 * <p>座標系:</p>
 * <ul>
 *   <li>ブロック空間 … 組立時のブロック座標（1 ブロック = 1 m）</li>
 *   <li>ローカル空間 … 重心を原点とし、ブロック空間を {@code -comLocal} だけずらしたもの [m]</li>
 *   <li>ワールド空間 … {@code world = position + rotation * local}</li>
 * </ul>
 *
 * <p>単位はすべて SI（kg, m, s, N）。物理は完全自作（docs/DESIGN.md §3.4）。</p>
 */
public final class Ship {

    /** 物理の固定ステップ [s]。 */
    public static final double FIXED_STEP = 0.025;

    private final int id;
    private final Map<BlockPos, BlockState> blocks;

    /** 組立元のワールド座標（コマンド生成時は null）。 */
    private final BlockPos originBlock;

    /** 重心のワールド座標 [m] */
    private Vec3 position;
    private Quaternionf rotation = new Quaternionf();

    /** 1 tick 前の姿勢（乗員の運搬に使う） */
    private Vec3 prevPosition;
    private Quaternionf prevRotation = new Quaternionf();

    private Vec3 velocity = Vec3.ZERO;
    /** 角速度 [rad/s]（ワールド軸） */
    private Vec3 angularVelocity = Vec3.ZERO;

    /** 重心（ブロック空間）[m] */
    private Vec3 comLocal = Vec3.ZERO;

    /** ブロック空間での AABB */
    private Vec3 localMin = Vec3.ZERO;
    private Vec3 localMax = Vec3.ZERO;

    private double mass;
    private Matrix3f inertia = new Matrix3f();
    private Matrix3f inverseInertia = new Matrix3f();

    private boolean onGround;

    /** 接地して静止している（積分を止める）。 */
    private boolean sleeping;
    /** 静止が続いた tick 数（すぐ凍結しないためのヒステリシス）。 */
    private int settledTicks;
    /** 直近に取得した足元の地形高さ（デバッグ用）。 */
    private double groundHeight = Double.NaN;

    public Ship(int id, Map<BlockPos, BlockState> blocks, BlockPos originBlock, Vec3 origin, Quaternionf rotation) {
        this.id = id;
        this.blocks = new LinkedHashMap<>(blocks);
        this.originBlock = originBlock;
        rebuild();
        this.rotation = new Quaternionf(rotation).normalize();
        this.position = origin.add(rotate(this.rotation, this.comLocal));
        this.prevPosition = this.position;
        this.prevRotation = new Quaternionf(this.rotation);
    }

    // ------------------------------------------------------------------
    // 形状・質量の計算
    // ------------------------------------------------------------------

    private void rebuild() {
        double total = 0.0;
        double sx = 0.0;
        double sy = 0.0;
        double sz = 0.0;
        double minX = Double.MAX_VALUE;
        double minY = Double.MAX_VALUE;
        double minZ = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE;
        double maxY = -Double.MAX_VALUE;
        double maxZ = -Double.MAX_VALUE;

        for (Map.Entry<BlockPos, BlockState> entry : blocks.entrySet()) {
            BlockPos p = entry.getKey();
            minX = Math.min(minX, p.getX());
            minY = Math.min(minY, p.getY());
            minZ = Math.min(minZ, p.getZ());
            maxX = Math.max(maxX, p.getX() + 1);
            maxY = Math.max(maxY, p.getY() + 1);
            maxZ = Math.max(maxZ, p.getZ() + 1);

            double m = BlockMass.of(entry.getValue());
            if (m <= 0.0) {
                continue;
            }
            total += m;
            sx += m * (p.getX() + 0.5);
            sy += m * (p.getY() + 0.5);
            sz += m * (p.getZ() + 0.5);
        }

        this.mass = Math.max(total, 1.0);
        this.comLocal = total > 0.0
                ? new Vec3(sx / total, sy / total, sz / total)
                : Vec3.ZERO;

        if (blocks.isEmpty()) {
            this.localMin = Vec3.ZERO;
            this.localMax = new Vec3(1.0, 1.0, 1.0);
        } else {
            this.localMin = new Vec3(minX, minY, minZ);
            this.localMax = new Vec3(maxX, maxY, maxZ);
        }

        // 慣性テンソル: 1m 立方体の自己慣性 + 平行軸の定理
        Matrix3f tensor = new Matrix3f();
        for (Map.Entry<BlockPos, BlockState> entry : blocks.entrySet()) {
            double m = BlockMass.of(entry.getValue());
            if (m <= 0.0) {
                continue;
            }
            BlockPos p = entry.getKey();
            double dx = (p.getX() + 0.5) - comLocal.x;
            double dy = (p.getY() + 0.5) - comLocal.y;
            double dz = (p.getZ() + 0.5) - comLocal.z;
            double d2 = dx * dx + dy * dy + dz * dz;
            double self = m * 2.0 / 12.0;

            tensor.m00 += m * (d2 - dx * dx) + self;
            tensor.m11 += m * (d2 - dy * dy) + self;
            tensor.m22 += m * (d2 - dz * dz) + self;
            tensor.m01 -= m * dx * dy;
            tensor.m10 -= m * dy * dx;
            tensor.m02 -= m * dx * dz;
            tensor.m20 -= m * dz * dx;
            tensor.m12 -= m * dy * dz;
            tensor.m21 -= m * dz * dy;
        }

        // 退化（1 点に集中した等）場合は等方テンソルにフォールバック
        if (Math.abs(tensor.determinant()) < 1.0e-6f) {
            float s = (float) Math.max(mass, 1.0);
            tensor.identity();
            tensor.m00 = s;
            tensor.m11 = s;
            tensor.m22 = s;
        }
        this.inertia = tensor;
        this.inverseInertia = new Matrix3f(tensor).invert();
    }

    // ------------------------------------------------------------------
    // 座標変換
    // ------------------------------------------------------------------

    private static Vec3 rotate(Quaternionf q, Vec3 v) {
        Vector3f f = new Vector3f((float) v.x, (float) v.y, (float) v.z);
        q.transform(f);
        return new Vec3(f.x, f.y, f.z);
    }

    private static Vec3 apply(Quaternionf rot, Vec3 pos, Vec3 local) {
        return pos.add(rotate(rot, local));
    }

    private static Vec3 applyInverse(Quaternionf rot, Vec3 pos, Vec3 world) {
        Vector3f f = new Vector3f(
                (float) (world.x - pos.x),
                (float) (world.y - pos.y),
                (float) (world.z - pos.z));
        new Quaternionf(rot).conjugate().transform(f);
        return new Vec3(f.x, f.y, f.z);
    }

    /** ローカル空間 [m] → ワールド空間 [m] */
    public Vec3 toWorld(Vec3 localMeters) {
        return apply(rotation, position, localMeters);
    }

    /** ワールド空間 [m] → ローカル空間 [m] */
    public Vec3 toLocal(Vec3 world) {
        return applyInverse(rotation, position, world);
    }

    /** ブロックのローカル中心 [m]（重心基準）。 */
    public Vec3 blockLocalCenter(BlockPos pos) {
        return new Vec3(pos.getX() + 0.5 - comLocal.x, pos.getY() + 0.5 - comLocal.y, pos.getZ() + 0.5 - comLocal.z);
    }

    /** ブロック中心のワールド座標 [m]。 */
    public Vec3 blockWorldCenter(BlockPos pos) {
        return toWorld(blockLocalCenter(pos));
    }

    /**
     * 1 tick 前の姿勢から現在の姿勢へ、点を運ぶ。
     * 構造体に乗っているプレイヤーの移動に使う。
     */
    public Vec3 carryFromPrevious(Vec3 worldPoint) {
        Vec3 local = applyInverse(prevRotation, prevPosition, worldPoint);
        return apply(rotation, position, local);
    }

    /** ワールドのブロック座標 → 構造体ローカルのブロック座標。 */
    public BlockPos toLocalBlock(BlockPos worldPos) {
        Vec3 local = toLocal(Vec3.atCenterOf(worldPos));
        return BlockPos.containing(local.x + comLocal.x, local.y + comLocal.y, local.z + comLocal.z);
    }

    /** そのローカル座標のブロックが、既存ブロックに面で接しているか。 */
    public boolean isAdjacentToStructure(BlockPos localPos) {
        for (net.minecraft.core.Direction direction : net.minecraft.core.Direction.values()) {
            if (blocks.containsKey(localPos.relative(direction))) {
                return true;
            }
        }
        return false;
    }

    /**
     * 構造体にブロックを追加する（建て増し）。
     *
     * <p>重心が動くぶん、ワールド上のブロック位置が変わらないように {@code position} を補正する。</p>
     */
    public void addLocalBlock(BlockPos localPos, BlockState state) {
        if (blocks.containsKey(localPos) || state.isAir()) {
            return;
        }
        sleeping = false;
        Vec3 oldCom = comLocal;
        blocks.put(localPos, state);
        rebuild();
        Vec3 comDelta = comLocal.subtract(oldCom);
        position = position.add(rotate(rotation, comDelta));
    }

    /** 方向ベクトルをローカル → ワールドへ回転する。 */
    public Vec3 rotateToWorld(Vec3 local) {
        return rotate(rotation, local);
    }

    /** 方向ベクトルをワールド → ローカルへ回転する。 */
    public Vec3 rotateToLocal(Vec3 world) {
        Vector3f f = new Vector3f((float) world.x, (float) world.y, (float) world.z);
        new Quaternionf(rotation).conjugate().transform(f);
        return new Vec3(f.x, f.y, f.z);
    }

    /** ワールドの AABB をローカル空間の AABB に変換する（8 隅を変換して包む）。 */
    public AABB localAABB(AABB worldBox) {
        double minX = Double.MAX_VALUE;
        double minY = Double.MAX_VALUE;
        double minZ = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE;
        double maxY = -Double.MAX_VALUE;
        double maxZ = -Double.MAX_VALUE;
        for (int i = 0; i < 8; i++) {
            double x = (i & 1) == 0 ? worldBox.minX : worldBox.maxX;
            double y = (i & 2) == 0 ? worldBox.minY : worldBox.maxY;
            double z = (i & 4) == 0 ? worldBox.minZ : worldBox.maxZ;
            Vec3 local = toLocal(new Vec3(x, y, z));
            minX = Math.min(minX, local.x);
            minY = Math.min(minY, local.y);
            minZ = Math.min(minZ, local.z);
            maxX = Math.max(maxX, local.x);
            maxY = Math.max(maxY, local.y);
            maxZ = Math.max(maxZ, local.z);
        }
        return new AABB(minX, minY, minZ, maxX, maxY, maxZ);
    }

    /** ブロック 1 個のローカル空間 AABB [m]。 */
    public AABB blockLocalAABB(BlockPos pos) {
        double x = pos.getX() - comLocal.x;
        double y = pos.getY() - comLocal.y;
        double z = pos.getZ() - comLocal.z;
        return new AABB(x, y, z, x + 1.0, y + 1.0, z + 1.0);
    }

    public boolean hasBlock(BlockPos localPos) {
        return blocks.containsKey(localPos);
    }

    public BlockState blockAt(BlockPos localPos) {
        return blocks.get(localPos);
    }

    /**
     * ワールドの 1 点にインパルス [N·s] を加える（打撃）。
     * 平行移動と回転の両方に効く。
     */
    public void applyImpulse(Vec3 worldPoint, Vec3 impulse) {
        sleeping = false;
        settledTicks = 0;

        Vec3 deltaVelocity = impulse.scale(1.0 / mass);
        double maxDeltaVelocity = 1.2;
        if (deltaVelocity.length() > maxDeltaVelocity) {
            deltaVelocity = deltaVelocity.normalize().scale(maxDeltaVelocity);
        }
        velocity = velocity.add(deltaVelocity);

        Vec3 r = worldPoint.subtract(position);
        Vec3 torqueWorld = r.cross(impulse);
        Vec3 torqueLocal = rotateToLocal(torqueWorld);
        Vector3f t = new Vector3f((float) torqueLocal.x, (float) torqueLocal.y, (float) torqueLocal.z);
        inverseInertia.transform(t);
        Vec3 deltaOmega = rotateToWorld(new Vec3(t.x, t.y, t.z));

        double maxDeltaOmega = 2.0;
        if (deltaOmega.length() > maxDeltaOmega) {
            deltaOmega = deltaOmega.normalize().scale(maxDeltaOmega);
        }
        angularVelocity = angularVelocity.add(deltaOmega);
        if (angularVelocity.length() > 3.0) {
            angularVelocity = angularVelocity.normalize().scale(3.0);
        }
    }

    /** そのワールド座標の足元が、この構造体のブロックの上にあるか。 */
    public boolean isStandingOn(Vec3 worldFeet) {
        Vec3 local = toLocal(worldFeet);
        double bx = local.x + comLocal.x;
        double by = local.y + comLocal.y;
        double bz = local.z + comLocal.z;
        if (bx < localMin.x || bx > localMax.x || bz < localMin.z || bz > localMax.z) {
            return false;
        }
        BlockPos below = BlockPos.containing(bx, by - 0.05, bz);
        return blocks.containsKey(below);
    }

    /** ワールド空間での外接 AABB（描画カリング用）。 */
    public AABB worldBounds() {
        double minX = Double.MAX_VALUE;
        double minY = Double.MAX_VALUE;
        double minZ = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE;
        double maxY = -Double.MAX_VALUE;
        double maxZ = -Double.MAX_VALUE;

        for (int i = 0; i < 8; i++) {
            double x = (i & 1) == 0 ? localMin.x : localMax.x;
            double y = (i & 2) == 0 ? localMin.y : localMax.y;
            double z = (i & 4) == 0 ? localMin.z : localMax.z;
            Vec3 w = toWorld(new Vec3(x - comLocal.x, y - comLocal.y, z - comLocal.z));
            minX = Math.min(minX, w.x);
            minY = Math.min(minY, w.y);
            minZ = Math.min(minZ, w.z);
            maxX = Math.max(maxX, w.x);
            maxY = Math.max(maxY, w.y);
            maxZ = Math.max(maxZ, w.z);
        }
        return new AABB(minX - 0.1, minY - 0.1, minZ - 0.1, maxX + 0.1, maxY + 0.1, maxZ + 0.1);
    }

    // ------------------------------------------------------------------
    // 物理ステップ
    // ------------------------------------------------------------------

    /** 1 固定ステップ分だけ積分する。 */
    public void step(ServerLevel level, double dt) {
        if (sleeping) {
            // 支えが無くなっていたら（地面が消えた/建て増しで重心がずれた等）起床する
            if (stillSupported(level)) {
                return;
            }
            sleeping = false;
            settledTicks = 0;
        }

        Vec3 gravity = new Vec3(0.0, -Atmosphere.gravity(altitude()), 0.0);
        Vec3 force = gravity.scale(mass);

        double rho = Atmosphere.density(altitude());
        double speed = velocity.length();
        if (speed > 1.0e-4 && rho > 0.0) {
            double drag = Atmosphere.dragForce(rho, speed, referenceArea(), 1.0);
            force = force.add(velocity.normalize().scale(-drag));
        }

        Vec3 acceleration = force.scale(1.0 / mass);
        velocity = velocity.add(acceleration.scale(dt));
        position = position.add(velocity.scale(dt));

        integrateRotation(dt);
        resolveTerrainCollision(level);
        applyGroundLevelling(dt);
        settle();
    }

    /**
     * 接地中の姿勢復元。
     *
     * <p>面で支えられているはずの構造体が「片隅だけで傾いたまま静止」すると
     * 浮いているように見える。接地中は上方向をワールドの上へ戻す復元トルクを
     * 与えて、平らに落ち着かせる（Phase 0 の近似）。</p>
     */
    private void applyGroundLevelling(double dt) {
        if (!onGround || angularVelocity.lengthSqr() > 4.0) {
            return;
        }
        Vec3 up = rotateToWorld(new Vec3(0.0, 1.0, 0.0));
        Vec3 axis = up.cross(new Vec3(0.0, 1.0, 0.0));
        double sin = axis.length();
        if (sin < 1.0e-3) {
            return;
        }
        double angle = Math.asin(Math.min(1.0, sin));
        Vec3 target = axis.normalize().scale(angle * 6.0);
        Vec3 delta = target.subtract(angularVelocity).scale(Math.min(1.0, 6.0 * dt));
        angularVelocity = angularVelocity.add(delta);
    }

    /**
     * 接地中の静止処理。
     *
     * <p>接地しているのに毎ステップ重力で 6mm 沈んで押し戻されると、
     * 上に乗っているプレイヤーがガクガクする。速度が十分小さければ
     * 速度を 0 にして積分自体を止める（スリープ）。</p>
     */
    private void settle() {
        if (!onGround) {
            settledTicks = 0;
            return;
        }
        // 地面との摩擦（並進）
        velocity = new Vec3(velocity.x * 0.82, 0.0, velocity.z * 0.82);

        if (velocity.lengthSqr() < 4.0e-4 && angularVelocity.lengthSqr() < 4.0e-4) {
            velocity = Vec3.ZERO;
            angularVelocity = Vec3.ZERO;
            settledTicks++;
            if (settledTicks >= 10) {
                sleeping = true;
            }
        } else {
            settledTicks = 0;
        }
    }

    public boolean isSleeping() {
        return sleeping;
    }

    public double getGroundHeight() {
        return groundHeight;
    }

    public double getLowestPoint() {
        return lowestPoint();
    }

    public String debugString() {
        return String.format(
                "ship#%d pos=(%.2f, %.2f, %.2f) mass=%.0fkg vel=%.2fm/s omega=%.2frad/s ground=%.2f lowest=%.2f onGround=%s sleeping=%s",
                id, position.x, position.y, position.z, mass, velocity.length(), angularVelocity.length(),
                groundHeight, lowestPoint(), onGround, sleeping);
    }

    public void wake() {
        this.sleeping = false;
        this.settledTicks = 0;
    }

    private void integrateRotation(double dt) {
        // 空気抵抗 / 接地摩擦による角速度の減衰（これが無いと回り続ける）
        double damping = onGround ? 5.0 : 0.8;
        double factor = Math.max(0.0, 1.0 - damping * dt);
        angularVelocity = angularVelocity.scale(factor);
        if (angularVelocity.lengthSqr() < 1.0e-5) {
            angularVelocity = Vec3.ZERO;
        }

        double w = angularVelocity.length();
        if (w < 1.0e-9) {
            return;
        }
        Quaternionf delta = new Quaternionf().rotationAxis(
                (float) (w * dt),
                (float) (angularVelocity.x / w),
                (float) (angularVelocity.y / w),
                (float) (angularVelocity.z / w));
        rotation.premul(delta).normalize();
    }

    private void resolveTerrainCollision(ServerLevel level) {
        double ground = terrainHeight(level);
        double lowest = lowestPoint();
        this.groundHeight = ground;

        if (Double.isNaN(ground)) {
            onGround = false;
            return;
        }

        if (lowest < ground) {
            position = position.add(0.0, ground - lowest, 0.0);
            if (velocity.y < 0.0) {
                velocity = new Vec3(velocity.x * 0.7, 0.0, velocity.z * 0.7);
            }
            onGround = true;
        } else {
            onGround = false;
        }
    }

    /** 構造体の最も低い点のワールド Y [m]。 */
    private double lowestPoint() {
        double lowest = Double.MAX_VALUE;
        for (int i = 0; i < 8; i++) {
            double x = (i & 1) == 0 ? localMin.x : localMax.x;
            double y = (i & 2) == 0 ? localMin.y : localMax.y;
            double z = (i & 4) == 0 ? localMin.z : localMax.z;
            lowest = Math.min(lowest, toWorld(new Vec3(x - comLocal.x, y - comLocal.y, z - comLocal.z)).y);
        }
        return lowest;
    }

    /** 足元の地形の高さ。チャンクが無ければ NaN。 */
    private double terrainHeight(ServerLevel level) {
        double highest = -Double.MAX_VALUE;
        boolean any = false;

        double[][] samples = {
                {localMin.x, localMin.z}, {localMax.x, localMin.z},
                {localMin.x, localMax.z}, {localMax.x, localMax.z},
                {(localMin.x + localMax.x) * 0.5, (localMin.z + localMax.z) * 0.5}
        };
        for (double[] sample : samples) {
            Vec3 w = toWorld(new Vec3(sample[0] - comLocal.x, localMin.y - comLocal.y, sample[1] - comLocal.z));
            BlockPos p = BlockPos.containing(w.x, w.y, w.z);
            if (!level.hasChunkAt(p)) {
                continue;
            }
            highest = Math.max(highest,
                    level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, p.getX(), p.getZ()));
            any = true;
        }
        return any ? highest : Double.NaN;
    }

    /** スリープ中でも「まだ支えられているか」を確認する。 */
    private boolean stillSupported(ServerLevel level) {
        double ground = terrainHeight(level);
        if (Double.isNaN(ground)) {
            return false;
        }
        double gap = lowestPoint() - ground;
        return Math.abs(gap) <= 0.05;
    }

    // ------------------------------------------------------------------
    // アクセサ
    // ------------------------------------------------------------------

    public int getId() {
        return id;
    }

    public BlockPos getOriginBlock() {
        return originBlock;
    }

    public Map<BlockPos, BlockState> getBlocks() {
        return blocks;
    }

    public Vec3 getPosition() {
        return position;
    }

    public void setPosition(Vec3 position) {
        this.position = position;
        this.sleeping = false;
    }

    public Quaternionf getRotation() {
        return new Quaternionf(rotation);
    }

    public Vec3 getVelocity() {
        return velocity;
    }

    public void setVelocity(Vec3 velocity) {
        this.velocity = velocity;
        this.sleeping = false;
    }

    public Vec3 getAngularVelocity() {
        return angularVelocity;
    }

    public Vec3 getComLocal() {
        return comLocal;
    }

    public double getMass() {
        return mass;
    }

    public double altitude() {
        return position.y - Atmosphere.SEA_LEVEL_Y;
    }

    public double referenceArea() {
        return Math.max((localMax.x - localMin.x) * (localMax.z - localMin.z), 1.0);
    }

    public boolean isOnGround() {
        return onGround;
    }

    public void snapshotPrevious() {
        this.prevPosition = position;
        this.prevRotation = new Quaternionf(rotation);
    }

    /** 構造体の中心（重心）をブロック空間で返す。 */
    public static Vec3 centerOfMass(Map<BlockPos, BlockState> blocks) {
        double total = 0.0;
        double sx = 0.0;
        double sy = 0.0;
        double sz = 0.0;
        for (Map.Entry<BlockPos, BlockState> entry : blocks.entrySet()) {
            double m = BlockMass.of(entry.getValue());
            if (m <= 0.0) {
                continue;
            }
            BlockPos p = entry.getKey();
            total += m;
            sx += m * (p.getX() + 0.5);
            sy += m * (p.getY() + 0.5);
            sz += m * (p.getZ() + 0.5);
        }
        if (total <= 0.0) {
            return Vec3.ZERO;
        }
        return new Vec3(sx / total, sy / total, sz / total);
    }

    /** ラジアン→度（表示用）。 */
    public float yawDegrees() {
        return (float) Math.toDegrees(2.0 * Math.atan2(rotation.y, rotation.w));
    }

    /** 高度を丸めた表示用文字列。 */
    public String describe() {
        return String.format("ship#%d mass=%.0fkg alt=%.0fm v=%.2fm/s %s",
                id, mass, altitude(), velocity.length(), onGround ? "onGround" : "airborne");
    }

    /** メートル→ブロック座標（デバッグ用）。 */
    public BlockPos centerBlockPos() {
        return BlockPos.containing(position.x, position.y, position.z);
    }

    /** 使い道: スロットル等の将来拡張用のプレースホルダ。 */
    public void applyAngularImpulse(Vec3 impulse) {
        Vector3f v = new Vector3f((float) impulse.x, (float) impulse.y, (float) impulse.z);
        inverseInertia.transform(v);
        angularVelocity = angularVelocity.add(v.x, v.y, v.z);
        angularVelocity = new Vec3(
                Mth.clamp(angularVelocity.x, -10.0, 10.0),
                Mth.clamp(angularVelocity.y, -10.0, 10.0),
                Mth.clamp(angularVelocity.z, -10.0, 10.0));
    }
}
