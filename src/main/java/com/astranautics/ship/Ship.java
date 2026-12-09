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
    /** 直近の接触点数（デバッグ用）。 */
    private int contactCount;
    /** 直近の最大めり込み量 [m]（スリープ判定用）。 */
    private double maxPenetration;
    /** 直近に取得した足元の地形高さ（デバッグ用）。 */
    private double groundHeight = Double.NaN;
    /** 衝突形状（ブロックを矩形にまとめた箱、ローカル空間 [m]）。 */
    private final java.util.List<LocalBox> boxes = new java.util.ArrayList<>();
    /** 今ステップの接触点。 */
    private final java.util.List<Contact> contacts = new java.util.ArrayList<>();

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

        rebuildBoxes();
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
        double maxDeltaVelocity = 1.5;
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

        double maxDeltaOmega = 1.0;
        if (deltaOmega.length() > maxDeltaOmega) {
            deltaOmega = deltaOmega.normalize().scale(maxDeltaOmega);
        }
        angularVelocity = angularVelocity.add(deltaOmega);
        if (angularVelocity.length() > 2.0) {
            angularVelocity = angularVelocity.normalize().scale(2.0);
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
            // 支えが無くなっていたら（地面が消えた/建て増しで重心がずれた等）起床する。
            // 強くめり込んだまま眠っている場合も、姿勢を直すために起こす。
            if (stillSupported(level) && maxPenetration <= 0.05) {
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

        // 衝突判定 → インパルス解決 → 積分（速度を直してから動かす）
        collectContacts(level, dt);
        solveContacts(dt);

        position = position.add(velocity.scale(dt));
        integrateRotation(dt);
        // めり込みは速度を汚さず位置だけで戻す（跳ねない）
        correctPosition();
        rescueIfFallenOutOfWorld(level);
        onGround = hasSupportContact();
        settle();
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

        // めり込んだまま固まると「地面に刺さったまま」に見えるので、深いめり込みでは眠らせない
        if (maxPenetration > 0.02) {
            settledTicks = 0;
            return;
        }

        boolean slow = velocity.lengthSqr() < 4.0e-4 && angularVelocity.lengthSqr() < 4.0e-4;
        if (!slow) {
            settledTicks = 0;
            return;
        }
        settledTicks++;
        // 傾いた姿勢でも支えられていれば物理的に正しい静止なので許可する。
        // ただし 1 点・1 辺で支えているだけの不安定な姿勢は眠らせない
        // （そのまま固まると「変な角度で立ったまま」になる）。
        boolean stable = hasStableSupport() || groundSupportCount() >= 2 && settledTicks >= 30;
        if (settledTicks >= 10 && stable) {
            velocity = Vec3.ZERO;
            angularVelocity = Vec3.ZERO;
            sleeping = true;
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
                "ship#%d pos=(%.2f, %.2f, %.2f) mass=%.0fkg vel=%.2fm/s omega=%.2frad/s tilt=%.1fdeg contact=%d ground=%.2f pen=%.3f lowest=%.2f onGround=%s sleeping=%s",
                id, position.x, position.y, position.z, mass, velocity.length(), angularVelocity.length(),
                Math.toDegrees(Math.acos(Math.max(-1.0, Math.min(1.0, rotateToWorld(new Vec3(0.0, 1.0, 0.0)).y)))),
                contactCount, groundHeight, maxPenetration, lowestPoint(), onGround, sleeping);
    }

    /**
     * 姿勢を水平に戻し、足元を地面の上に置き直す（スタック時の応急処置）。
     */
    public void standUpright(ServerLevel level) {
        this.rotation = new Quaternionf();
        this.velocity = Vec3.ZERO;
        this.angularVelocity = Vec3.ZERO;
        this.sleeping = false;
        this.settledTicks = 0;
        double top = groundHeightAt(level, new Vec3(position.x, position.y + 2.0, position.z));
        if (!Double.isNaN(top)) {
            this.position = new Vec3(position.x, top + (comLocal.y - localMin.y), position.z);
        }
    }

    /** 現在の速さ [m/s]（サブステップ数の決定に使う）。 */
    public double getSpeed() {
        return velocity.length();
    }

    public void wake() {
        this.sleeping = false;
        this.settledTicks = 0;
    }

    private void integrateRotation(double dt) {
        // 角速度の上限（暴走よけの保険。通常の運動はここに届かない）
        if (angularVelocity.lengthSqr() > MAX_ANGULAR_SPEED * MAX_ANGULAR_SPEED) {
            angularVelocity = angularVelocity.normalize().scale(MAX_ANGULAR_SPEED);
        }

        // 空中／接地の減衰。接地中は摩擦が主役なので、減衰は控えめにする
        // （強すぎると傾いた構造体が倒れず、ありえない角度で固まってしまう）。
        double damping = onGround ? ANGULAR_DAMPING_GROUND : ANGULAR_DAMPING_AIR;
        double factor = Math.max(0.0, 1.0 - damping * dt);
        angularVelocity = angularVelocity.scale(factor);
        if (angularVelocity.lengthSqr() < 1.0e-7) {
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

    // ------------------------------------------------------------------
    // 衝突形状
    // ------------------------------------------------------------------

    /** 構造体の一部をなす軸平行な箱（ローカル空間 [m]、重心基準）。 */
    private static final class LocalBox {
        final double minX;
        final double minY;
        final double minZ;
        final double maxX;
        final double maxY;
        final double maxZ;
        final double mass;

        LocalBox(double minX, double minY, double minZ, double maxX, double maxY, double maxZ, double mass) {
            this.minX = minX;
            this.minY = minY;
            this.minZ = minZ;
            this.maxX = maxX;
            this.maxY = maxY;
            this.maxZ = maxZ;
            this.mass = mass;
        }
    }

    /** 接触点（衝突マニフォールドの 1 点）。 */
    private static final class Contact {
        Vec3 point;
        Vec3 normal;
        /** 接線基底（固定）。反復ごとに向きが変わると回転を注入してしまう。 */
        Vec3 tangentU;
        Vec3 tangentV;
        double depth;
        double normalImpulse;
        double tangentUImpulse;
        double tangentVImpulse;

        Contact(Vec3 point, Vec3 normal, double depth) {
            this.point = point;
            this.normal = normal;
            this.depth = depth;
            // 法線に垂直な固定基底（毎回作り直さない）
            Vec3 reference = Math.abs(normal.y) < 0.9 ? new Vec3(0.0, 1.0, 0.0) : new Vec3(1.0, 0.0, 0.0);
            this.tangentU = reference.cross(normal).normalize();
            this.tangentV = normal.cross(this.tangentU);
        }
    }

    /** 摩擦係数（Phase 1 は全ブロック共通）。 */
    private static final double FRICTION = 0.6;
    /** めり込みを許容する量 [m]（これ以下は押し戻さない）。 */
    private static final double SLOP = 0.004;
    /** 反復回数。 */
    private static final int SOLVER_ITERATIONS = 10;
    /** 接触点の上限（1 ステップあたり）。 */
    private static final int MAX_CONTACTS = 256;
    /** 1 つの箱・1 つの法線方向あたりの接触点の上限。 */
    private static final int MAX_CONTACTS_PER_DIRECTION = 4;
    /** 接触を「予告」する余白 [m]（投機的接触）。 */
    private static final double MARGIN = 0.05;
    /** 余白の上限 [m]（高速時）。 */
    private static final double MAX_MARGIN = 0.4;
    /** めり込みを位置で押し戻す割合。 */
    private static final double POSITION_CORRECTION = 0.5;
    /** 1 ステップで押し戻す上限 [m]。 */
    private static final double MAX_CORRECTION = 0.05;
    /** 接地中の角速度の減衰 [1/s]。 */
    private static final double ANGULAR_DAMPING_GROUND = 0.6;
    /** 空中の角速度の減衰 [1/s]。 */
    private static final double ANGULAR_DAMPING_AIR = 0.05;
    /** 角速度の上限 [rad/s]（暴走よけの保険）。 */
    private static final double MAX_ANGULAR_SPEED = 8.0;

    /**
     * ブロックを矩形にまとめて衝突形状を作る。
     *
     * <p>Y 層ごとに貪欲法で矩形に統合する。板状の構造体なら 1 層 1 箱程度まで減り、
     * 衝突判定のコストが大きく下がる。</p>
     */
    private void rebuildBoxes() {
        boxes.clear();
        java.util.Map<Integer, java.util.Map<Long, Double>> layers = new java.util.TreeMap<>();
        for (Map.Entry<BlockPos, BlockState> entry : blocks.entrySet()) {
            BlockPos p = entry.getKey();
            double m = Math.max(BlockMass.of(entry.getValue()), 1.0e-3);
            layers.computeIfAbsent(p.getY(), k -> new java.util.HashMap<>())
                    .merge(cellKey(p.getX(), p.getZ()), m, Double::sum);
        }

        for (Map.Entry<Integer, java.util.Map<Long, Double>> layer : layers.entrySet()) {
            int y = layer.getKey();
            java.util.Map<Long, Double> cells = layer.getValue();
            java.util.Set<Long> used = new java.util.HashSet<>();
            java.util.List<Long> keys = new java.util.ArrayList<>(cells.keySet());
            java.util.Collections.sort(keys);

            for (long key : keys) {
                if (used.contains(key)) {
                    continue;
                }
                int x0 = cellX(key);
                int z0 = cellZ(key);
                int x1 = x0;
                while (cells.containsKey(cellKey(x1 + 1, z0)) && !used.contains(cellKey(x1 + 1, z0))) {
                    x1++;
                }
                int z1 = z0;
                boolean grow = true;
                while (grow) {
                    for (int xi = x0; xi <= x1; xi++) {
                        long k = cellKey(xi, z1 + 1);
                        if (!cells.containsKey(k) || used.contains(k)) {
                            grow = false;
                            break;
                        }
                    }
                    if (grow) {
                        z1++;
                    }
                }

                double total = 0.0;
                for (int xi = x0; xi <= x1; xi++) {
                    for (int zi = z0; zi <= z1; zi++) {
                        long k = cellKey(xi, zi);
                        used.add(k);
                        total += cells.get(k);
                    }
                }

                boxes.add(new LocalBox(
                        x0 - comLocal.x, y - comLocal.y, z0 - comLocal.z,
                        x1 + 1 - comLocal.x, y + 1 - comLocal.y, z1 + 1 - comLocal.z,
                        Math.max(total, 1.0e-3)));
            }
        }
    }

    private static long cellKey(int x, int z) {
        return ((long) x << 32) ^ (z & 0xffffffffL);
    }

    private static int cellX(long key) {
        return (int) (key >> 32);
    }

    private static int cellZ(long key) {
        return (int) key;
    }

    // ------------------------------------------------------------------
    // 衝突判定（OBB vs 地形ボクセル）
    // ------------------------------------------------------------------

    /**
     * 地形との接触点を集める。
     *
     * <p>構造体の各箱（OBB）と周囲の地形ボクセル（AABB）の組について、
     * 分離量が最大のワールド軸（＝めり込みが最小の軸）を接触法線とする。
     * ボクセル地形の接触面は必ず軸平行なので、斜めの法線を使うと
     * ありえない姿勢で引っかかったり、真横へ弾き出されたりする。</p>
     *
     * <p>さらに {@link #MARGIN} だけ手前から「接触予定」として扱う（投機的接触）。
     * 法線方向の接近速度を「ちょうど表面に着く速さ」に制限するので、
     * 1 ステップで深くめり込むことが原理的に起きない。</p>
     *
     * @param dt 1 ステップの秒数（接近速度の上限計算に使う）
     * @return 接触点の数
     */
    private int collectContacts(ServerLevel level, double dt) {
        contacts.clear();
        if (boxes.isEmpty()) {
            return 0;
        }

        Matrix3f r = rotation.get(new Matrix3f());
        Vec3 u0 = new Vec3(r.m00, r.m10, r.m20);
        Vec3 u1 = new Vec3(r.m01, r.m11, r.m21);
        Vec3 u2 = new Vec3(r.m02, r.m12, r.m22);

        double deepest = 0.0;
        BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();

        for (LocalBox box : boxes) {
            if (contacts.size() >= MAX_CONTACTS) {
                break;
            }
            double hx = (box.maxX - box.minX) * 0.5;
            double hy = (box.maxY - box.minY) * 0.5;
            double hz = (box.maxZ - box.minZ) * 0.5;
            Vec3 center = toWorld(new Vec3(
                    (box.minX + box.maxX) * 0.5,
                    (box.minY + box.maxY) * 0.5,
                    (box.minZ + box.maxZ) * 0.5));

            double ex = hx * Math.abs(u0.x) + hy * Math.abs(u1.x) + hz * Math.abs(u2.x);
            double ey = hx * Math.abs(u0.y) + hy * Math.abs(u1.y) + hz * Math.abs(u2.y);
            double ez = hx * Math.abs(u0.z) + hy * Math.abs(u1.z) + hz * Math.abs(u2.z);

            // 速く動く構造体は 1 ステップで余白を飛び越える。
            // 移動距離に応じて余白を広げ、必ず接触を「予告」できるようにする。
            double reach = (velocity.length() + angularVelocity.length() * Math.max(ex, Math.max(ey, ez))) * dt + 0.02;
            double pad = Math.min(MAX_MARGIN, Math.max(MARGIN, reach));

            int bx0 = Mth.floor(center.x - ex - pad);
            int bx1 = Mth.floor(center.x + ex + pad);
            int by0 = Mth.floor(center.y - ey - pad);
            int by1 = Mth.floor(center.y + ey + pad);
            int bz0 = Mth.floor(center.z - ez - pad);
            int bz1 = Mth.floor(center.z + ez + pad);

            // 法線の向き（±X, ±Y, ±Z）ごとに分けて集める。
            // 地面と壁の接触を混ぜて間引くと、支えが片寄って不安定になる。
            java.util.List<java.util.List<Contact>> buckets = new java.util.ArrayList<>(6);
            for (int i = 0; i < 6; i++) {
                buckets.add(new java.util.ArrayList<>());
            }

            for (int bx = bx0; bx <= bx1; bx++) {
                for (int by = by0; by <= by1; by++) {
                    for (int bz = bz0; bz <= bz1; bz++) {
                        probe.set(bx, by, bz);
                        if (!level.hasChunkAt(probe)) {
                            continue;
                        }
                        BlockState state = level.getBlockState(probe);
                        if (state.isAir()) {
                            continue;
                        }
                        net.minecraft.world.phys.shapes.VoxelShape shape =
                                state.getCollisionShape(level, probe);
                        if (shape.isEmpty()) {
                            continue;
                        }
                        AABB voxel = shape.bounds().move(bx, by, bz);
                        Vec3 vc = voxel.getCenter();
                        double vhx = voxel.getXsize() * 0.5;
                        double vhy = voxel.getYsize() * 0.5;
                        double vhz = voxel.getZsize() * 0.5;

                        // 各ワールド軸での「分離量」（負ならめり込み）
                        double sx = Math.abs(center.x - vc.x) - (ex + vhx);
                        double sy = Math.abs(center.y - vc.y) - (ey + vhy);
                        double sz = Math.abs(center.z - vc.z) - (ez + vhz);
                        // どの軸でも余白より離れていれば接触しない
                        if (Math.max(sx, Math.max(sy, sz)) > pad) {
                            continue;
                        }
                        // 斜め方向に離れている組を捨てる（余白込み SAT）
                        if (obbAabbSeparated(center, hx, hy, hz, u0, u1, u2,
                                vc, vhx, vhy, vhz, pad)) {
                            continue;
                        }

                        int axis = 0;
                        double sep = sx;
                        if (sy > sep) {
                            axis = 1;
                            sep = sy;
                        }
                        if (sz > sep) {
                            axis = 2;
                            sep = sz;
                        }
                        double depth = -sep;

                        boolean positive;
                        Vec3 normal;
                        if (axis == 0) {
                            positive = center.x >= vc.x;
                            normal = new Vec3(positive ? 1.0 : -1.0, 0.0, 0.0);
                        } else if (axis == 1) {
                            // 下向きに押し出す解は使わない（地面へ埋めるだけになる）
                            positive = true;
                            normal = new Vec3(0.0, 1.0, 0.0);
                        } else {
                            positive = center.z >= vc.z;
                            normal = new Vec3(0.0, 0.0, positive ? 1.0 : -1.0);
                        }

                        // 接触点: 箱の「地形を向いた面」に、ボクセル中心を
                        // 接線方向へクランプした点。箱の外へは出さない。
                        Vec3 lv = toLocal(vc);
                        Vec3 ln = rotateToLocal(normal);
                        double ax = Math.abs(ln.x);
                        int k = 0;
                        if (Math.abs(ln.y) > ax) {
                            ax = Math.abs(ln.y);
                            k = 1;
                        }
                        if (Math.abs(ln.z) > ax) {
                            k = 2;
                        }
                        double[] mnv = {box.minX, box.minY, box.minZ};
                        double[] mxv = {box.maxX, box.maxY, box.maxZ};
                        double[] lc = {lv.x, lv.y, lv.z};
                        double[] lnv = {ln.x, ln.y, ln.z};
                        double[] out = new double[3];
                        for (int i = 0; i < 3; i++) {
                            if (i == k) {
                                out[i] = lnv[i] > 0.0 ? mnv[i] : mxv[i];
                            } else {
                                out[i] = Mth.clamp(lc[i], mnv[i], mxv[i]);
                            }
                        }
                        Vec3 point = toWorld(new Vec3(out[0], out[1], out[2]));

                        int dir = axis * 2 + (positive ? 1 : 0);
                        buckets.get(dir).add(new Contact(point, normal, depth));
                        deepest = Math.max(deepest, depth);
                    }
                }
            }

            // 向きごとに最大 4 点へ間引く（最深点＋最も散らばる点）
            for (java.util.List<Contact> bucket : buckets) {
                if (bucket.size() <= MAX_CONTACTS_PER_DIRECTION) {
                    contacts.addAll(bucket);
                    continue;
                }
                bucket.sort((a, b) -> Double.compare(b.depth, a.depth));
                java.util.List<Contact> chosen = new java.util.ArrayList<>();
                chosen.add(bucket.get(0));
                while (chosen.size() < MAX_CONTACTS_PER_DIRECTION) {
                    Contact best = null;
                    double bestDistance = -1.0;
                    for (Contact c : bucket) {
                        if (chosen.contains(c)) {
                            continue;
                        }
                        double nearest = Double.MAX_VALUE;
                        for (Contact s : chosen) {
                            nearest = Math.min(nearest, c.point.distanceTo(s.point));
                        }
                        if (nearest > bestDistance) {
                            bestDistance = nearest;
                            best = c;
                        }
                    }
                    if (best == null) {
                        break;
                    }
                    chosen.add(best);
                }
                contacts.addAll(chosen);
            }
        }

        this.maxPenetration = deepest;
        this.contactCount = contacts.size();
        this.groundHeight = groundHeightAt(level,
                toWorld(new Vec3(0.0, localMin.y - comLocal.y, 0.0)));
        return contacts.size();
    }

    /**
     * OBB と AABB（余白付き）が分離しているか。15 軸の分離軸判定。
     *
     * <p>「近いが触れていない」組を確実に落とすために使う。これが無いと
     * 斜めに離れたボクセルから幽霊の接触が出て、構造体が勝手に押される。</p>
     */
    private static boolean obbAabbSeparated(Vec3 c, double h0, double h1, double h2,
                                            Vec3 u0, Vec3 u1, Vec3 u2,
                                            Vec3 vc, double vhx, double vhy, double vhz,
                                            double pad) {
        Vec3 delta = c.subtract(vc);
        double i0 = h0 + pad;
        double i1 = h1 + pad;
        double i2 = h2 + pad;

        if (axisSeparated(u0, delta, u0, u1, u2, i0, i1, i2, vhx, vhy, vhz)
                || axisSeparated(u1, delta, u0, u1, u2, i0, i1, i2, vhx, vhy, vhz)
                || axisSeparated(u2, delta, u0, u1, u2, i0, i1, i2, vhx, vhy, vhz)) {
            return true;
        }
        Vec3 x = new Vec3(1.0, 0.0, 0.0);
        Vec3 y = new Vec3(0.0, 1.0, 0.0);
        Vec3 z = new Vec3(0.0, 0.0, 1.0);
        if (axisSeparated(x, delta, u0, u1, u2, i0, i1, i2, vhx, vhy, vhz)
                || axisSeparated(y, delta, u0, u1, u2, i0, i1, i2, vhx, vhy, vhz)
                || axisSeparated(z, delta, u0, u1, u2, i0, i1, i2, vhx, vhy, vhz)) {
            return true;
        }
        Vec3[] localAxes = {u0, u1, u2};
        Vec3[] worldAxes = {x, y, z};
        for (Vec3 a : localAxes) {
            for (Vec3 b : worldAxes) {
                Vec3 cross = a.cross(b);
                if (cross.lengthSqr() < 1.0e-6) {
                    continue;
                }
                if (axisSeparated(cross.normalize(), delta, u0, u1, u2,
                        i0, i1, i2, vhx, vhy, vhz)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean axisSeparated(Vec3 axis, Vec3 delta, Vec3 u0, Vec3 u1, Vec3 u2,
                                         double h0, double h1, double h2,
                                         double vhx, double vhy, double vhz) {
        double ra = h0 * Math.abs(axis.dot(u0)) + h1 * Math.abs(axis.dot(u1)) + h2 * Math.abs(axis.dot(u2));
        double rb = vhx * Math.abs(axis.x) + vhy * Math.abs(axis.y) + vhz * Math.abs(axis.z);
        return ra + rb - Math.abs(axis.dot(delta)) <= 0.0;
    }

    // ------------------------------------------------------------------
    // ソルバ（逐次インパルス + 投機的接触）
    // ------------------------------------------------------------------

    /**
     * 接触点に対して法線・摩擦のインパルスを反復して解く。
     *
     * <p>反発係数 0（跳ねない）。Baumgarte の押し戻しは使わない
     * （速度に押し上げ成分が乗ると、地面から飛び上がって見える）。
     * めり込みは {@link #correctPosition()} で位置だけ動かして直す。</p>
     */
    private void solveContacts(double dt) {
        if (contacts.isEmpty()) {
            return;
        }
        double invMass = 1.0 / mass;

        for (int iteration = 0; iteration < SOLVER_ITERATIONS; iteration++) {
            for (Contact contact : contacts) {
                Vec3 r = contact.point.subtract(position);
                Vec3 velocityAtPoint = velocity.add(angularVelocity.cross(r));

                // --- 法線（反発 0）---
                double vn = velocityAtPoint.dot(contact.normal);
                Vec3 rn = r.cross(contact.normal);
                double k = invMass + contact.normal.dot(inverseInertiaWorld(rn).cross(r));
                if (k > 1.0e-9) {
                    // 余白 g の分だけ接近を許す（depth = -g）。
                    // これで表面にちょうど着地し、めり込まない。
                    double target = contact.depth < 0.0 ? contact.depth / dt : 0.0;
                    double jn = (target - vn) / k;
                    double previous = contact.normalImpulse;
                    contact.normalImpulse = Math.max(0.0, previous + jn);
                    jn = contact.normalImpulse - previous;
                    applyImpulseAt(contact.normal.scale(jn), contact.point);
                }

                // --- 摩擦（固定基底 2 軸 + 摩擦円錐クランプ）---
                if (contact.normalImpulse <= 0.0) {
                    continue;
                }
                Vec3 v2 = velocity.add(angularVelocity.cross(r));
                double vtU = v2.dot(contact.tangentU);
                double vtV = v2.dot(contact.tangentV);

                Vec3 ru = r.cross(contact.tangentU);
                Vec3 rv = r.cross(contact.tangentV);
                double ktU = invMass + contact.tangentU.dot(inverseInertiaWorld(ru).cross(r));
                double ktV = invMass + contact.tangentV.dot(inverseInertiaWorld(rv).cross(r));

                double jtU = ktU > 1.0e-9 ? -vtU / ktU : 0.0;
                double jtV = ktV > 1.0e-9 ? -vtV / ktV : 0.0;

                double nextU = contact.tangentUImpulse + jtU;
                double nextV = contact.tangentVImpulse + jtV;
                double max = FRICTION * contact.normalImpulse;
                double length = Math.sqrt(nextU * nextU + nextV * nextV);
                if (length > max && length > 1.0e-9) {
                    double scale = max / length;
                    nextU *= scale;
                    nextV *= scale;
                }
                double dU = nextU - contact.tangentUImpulse;
                double dV = nextV - contact.tangentVImpulse;
                contact.tangentUImpulse = nextU;
                contact.tangentVImpulse = nextV;
                applyImpulseAt(contact.tangentU.scale(dU).add(contact.tangentV.scale(dV)), contact.point);
            }
        }
    }

    /**
     * めり込みを位置だけで押し戻す（速度は変えない）。
     *
     * <p>速度に押し戻し成分を入れないので、接地点で跳ねたり震えたりしない。
     * 法線の向き（±X/±Y/±Z）ごとに最深の接触だけを使い、その平均だけ動かす。
     * 1 点だけを見ると、壁と地面の両方に埋まったときに片方しか直らない。</p>
     */
    private void correctPosition() {
        double[] bestDepth = new double[6];
        Vec3[] bestNormal = new Vec3[6];
        int found = 0;
        for (Contact contact : contacts) {
            double penetration = contact.depth - SLOP;
            if (penetration <= 0.0) {
                continue;
            }
            int dir;
            if (Math.abs(contact.normal.y) > 0.5) {
                dir = contact.normal.y > 0.0 ? 0 : 1;
            } else if (Math.abs(contact.normal.x) > 0.5) {
                dir = contact.normal.x > 0.0 ? 2 : 3;
            } else {
                dir = contact.normal.z > 0.0 ? 4 : 5;
            }
            if (bestNormal[dir] == null || penetration > bestDepth[dir]) {
                if (bestNormal[dir] == null) {
                    found++;
                }
                bestDepth[dir] = penetration;
                bestNormal[dir] = contact.normal;
            }
        }
        if (found == 0) {
            return;
        }
        Vec3 sum = Vec3.ZERO;
        for (int i = 0; i < 6; i++) {
            if (bestNormal[i] == null) {
                continue;
            }
            sum = sum.add(bestNormal[i].scale(Math.min(MAX_CORRECTION, bestDepth[i] * POSITION_CORRECTION)));
        }
        position = position.add(sum.scale(1.0 / found));
    }

    /**
     * 上向きの接触点が作る支持多角形の内側に重心があるか。
     *
     * <p>1 点や 1 辺で支えられているだけの姿勢は、実際には倒れるはずの
     * 不安定な姿勢なので、そのままスリープさせない（変な角度で固まる原因）。</p>
     */
    private boolean hasStableSupport() {
        java.util.List<Vec3> points = new java.util.ArrayList<>();
        for (Contact contact : contacts) {
            if (contact.normal.y > 0.5) {
                points.add(contact.point);
            }
        }
        if (points.size() < 3) {
            return false;
        }
        // XZ 平面の凸包（単調連鎖）
        points.sort((a, b) -> a.x != b.x ? Double.compare(a.x, b.x) : Double.compare(a.z, b.z));
        java.util.List<double[]> hull = new java.util.ArrayList<>();
        for (int pass = 0; pass < 2; pass++) {
            int start = hull.size();
            for (int i = 0; i < points.size(); i++) {
                Vec3 p = points.get(pass == 0 ? i : points.size() - 1 - i);
                double[] q = {p.x, p.z};
                while (hull.size() >= start + 2
                        && cross(hull.get(hull.size() - 2), hull.get(hull.size() - 1), q) <= 0.0) {
                    hull.remove(hull.size() - 1);
                }
                hull.add(q);
            }
            hull.remove(hull.size() - 1);
        }
        if (hull.size() < 3) {
            return false;
        }
        double cx = position.x;
        double cz = position.z;
        for (int i = 0; i < hull.size(); i++) {
            double[] a = hull.get(i);
            double[] b = hull.get((i + 1) % hull.size());
            double[] point = {cx, cz};
            if (cross(a, b, point) < 0.0) {
                return false;
            }
        }
        return true;
    }

    private static double cross(double[] o, double[] a, double[] b) {
        return (a[0] - o[0]) * (b[1] - o[1]) - (a[1] - o[1]) * (b[0] - o[0]);
    }

    /** 上向きの支え（地面）があるか。 */
    private boolean hasSupportContact() {
        return groundSupportCount() > 0;
    }

    /** 上向きの接触点の数。 */
    private int groundSupportCount() {
        int count = 0;
        for (Contact contact : contacts) {
            if (contact.normal.y > 0.5) {
                count++;
            }
        }
        return count;
    }

    /** そのワールド座標の列の地面の高さ [m]（表示用）。 */
    private double groundHeightAt(ServerLevel level, Vec3 point) {
        int x = Mth.floor(point.x);
        int z = Mth.floor(point.z);
        if (!level.hasChunkAt(new BlockPos(x, Mth.floor(point.y), z))) {
            return Double.NaN;
        }
        int from = Mth.floor(point.y + 0.5);
        BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
        for (int y = from; y >= from - 3; y--) {
            probe.set(x, y, z);
            BlockState state = level.getBlockState(probe);
            if (state.isAir()) {
                continue;
            }
            net.minecraft.world.phys.shapes.VoxelShape shape = state.getCollisionShape(level, probe);
            if (shape.isEmpty()) {
                continue;
            }
            return y + shape.max(net.minecraft.core.Direction.Axis.Y);
        }
        return Double.NaN;
    }

    /** 慣性テンソル（ワールド）をベクトルに適用する。 */
    private Vec3 inverseInertiaWorld(Vec3 v) {
        Vec3 local = rotateToLocal(v);
        Vector3f t = new Vector3f((float) local.x, (float) local.y, (float) local.z);
        inverseInertia.transform(t);
        return rotateToWorld(new Vec3(t.x, t.y, t.z));
    }

    /** 点にインパルスを与える（クランプなし・内部用）。 */
    private void applyImpulseAt(Vec3 impulse, Vec3 worldPoint) {
        velocity = velocity.add(impulse.scale(1.0 / mass));
        Vec3 r = worldPoint.subtract(position);
        Vec3 torqueWorld = r.cross(impulse);
        Vec3 torqueLocal = rotateToLocal(torqueWorld);
        Vector3f t = new Vector3f((float) torqueLocal.x, (float) torqueLocal.y, (float) torqueLocal.z);
        inverseInertia.transform(t);
        angularVelocity = angularVelocity.add(rotateToWorld(new Vec3(t.x, t.y, t.z)));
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

    /**
     * ワールドの底より下へ落ちてしまった場合の救出。
     *
     * <p>めり込み解決の不具合などで地面を突き抜けたとき、そのまま消滅しないよう
     * 真上の地表へ戻す。</p>
     */
    private void rescueIfFallenOutOfWorld(ServerLevel level) {
        int minY = level.getMinBuildHeight();
        if (position.y > minY - 4.0) {
            return;
        }
        double top = surfaceHeight(level, position.x, position.z);
        if (Double.isNaN(top)) {
            return;
        }
        this.rotation = new Quaternionf();
        this.velocity = Vec3.ZERO;
        this.angularVelocity = Vec3.ZERO;
        this.sleeping = false;
        this.settledTicks = 0;
        this.position = new Vec3(position.x, top + (comLocal.y - localMin.y) + 0.2, position.z);
    }

    /** その列の地表の高さ [m]（救出用）。 */
    private static double surfaceHeight(ServerLevel level, double x, double z) {
        int bx = Mth.floor(x);
        int bz = Mth.floor(z);
        if (!level.hasChunkAt(new BlockPos(bx, level.getMinBuildHeight() + 1, bz))) {
            return Double.NaN;
        }
        return level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz);
    }

    /** いま接地しているか（スリープ中の起床判定用）。 */
    private boolean stillSupported(ServerLevel level) {
        return collectContacts(level, FIXED_STEP) > 0;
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
