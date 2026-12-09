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

        double maxDeltaOmega = 1.0;
        if (deltaOmega.length() > maxDeltaOmega) {
            deltaOmega = deltaOmega.normalize().scale(maxDeltaOmega);
        }
        angularVelocity = angularVelocity.add(deltaOmega);
        if (angularVelocity.length() > 1.5) {
            angularVelocity = angularVelocity.normalize().scale(1.5);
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

        // 衝突判定 → インパルス解決 → 積分（速度を直してから動かす）
        int count = collectContacts(level);
        solveContacts(dt);

        position = position.add(velocity.scale(dt));
        integrateRotation(dt);
        rescueIfFallenOutOfWorld(level);
        onGround = count > 0;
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

        // 摩擦（ソルバ）でほぼ止まるが、残留の回転だけ軽く落とす
        angularVelocity = angularVelocity.scale(0.95);

        // 接地中は水平へ落ち着かせる。倒れかけの不安定な姿勢や、
        // 摩擦で楔のように立った姿勢がそのまま残るのを防ぐ。
        stabilizeOrientation();

        if (maxPenetration > 0.08) {
            settledTicks = 0;
            return;
        }
        // 大きく傾いた姿勢でスリープすると、倒れるはずの構造体が
        // ありえない角度のまま固まってしまう。十分に支えられている場合のみ許可する。
        double uprightness = rotateToWorld(new Vec3(0.0, 1.0, 0.0)).y;
        if (uprightness < 0.98) {
            settledTicks = 0;
            return;
        }

        boolean slow = velocity.lengthSqr() < 4.0e-4 && angularVelocity.lengthSqr() < 4.0e-4;
        if (slow) {
            settledTicks++;
            if (settledTicks >= 10) {
                velocity = Vec3.ZERO;
                angularVelocity = Vec3.ZERO;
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
                "ship#%d pos=(%.2f, %.2f, %.2f) mass=%.0fkg vel=%.2fm/s omega=%.2frad/s contact=%d ground=%.2f pen=%.3f lowest=%.2f onGround=%s sleeping=%s",
                id, position.x, position.y, position.z, mass, velocity.length(), angularVelocity.length(),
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
        // 角速度の上限（暴走・回り続け防止）
        double w2 = angularVelocity.lengthSqr();
        if (w2 > 2.25) {
            angularVelocity = angularVelocity.normalize().scale(1.5);
        }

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
    private static final int SOLVER_ITERATIONS = 8;
    /** 接触点の上限（1 ステップあたり）。 */
    private static final int MAX_CONTACTS = 256;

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
     * <p>構造体の各箱（OBB）と、その周囲の地形ブロック（AABB）の間に
     * 分離軸判定（SAT）を行い、最小の押し出し軸を接触法線とする。
     * 点サンプルではなく形状同士で判定するため、隙間に入り込む余地がない。</p>
     *
     * @return 接触点の数
     */
    private int collectContacts(ServerLevel level) {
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

            int bx0 = Mth.floor(center.x - ex - 1.0e-3);
            int bx1 = Mth.floor(center.x + ex + 1.0e-3);
            int by0 = Mth.floor(center.y - ey - 1.0e-3);
            int by1 = Mth.floor(center.y + ey + 1.0e-3);
            int bz0 = Mth.floor(center.z - ez - 1.0e-3);
            int bz1 = Mth.floor(center.z + ez + 1.0e-3);

            for (int bx = bx0; bx <= bx1; bx++) {
                for (int by = by0; by <= by1; by++) {
                    for (int bz = bz0; bz <= bz1; bz++) {
                        if (contacts.size() >= MAX_CONTACTS) {
                            return contacts.size();
                        }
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
                        Vec3 voxelCenter = voxel.getCenter();
                        double[] hit = satObbAabb(center, hx, hy, hz, u0, u1, u2,
                                voxelCenter, voxel.getXsize() * 0.5, voxel.getYsize() * 0.5,
                                voxel.getZsize() * 0.5);
                        if (hit == null) {
                            continue;
                        }
                        if (hit[1] < -0.9) {
                            // 下向きに押し出す解は地形では選ばない（突き抜け防止）
                            hit[1] = 1.0;
                        }
                        Vec3 normal = new Vec3(hit[0], hit[1], hit[2]);
                        double radius = hx * Math.abs(normal.dot(u0))
                                + hy * Math.abs(normal.dot(u1))
                                + hz * Math.abs(normal.dot(u2));
                        // 接触点は「箱の接触面」へボクセル中心を射影した点。
                        // 大きな箱でも接触点が分散し、回転が正しく安定する。
                        Vec3 facePoint = center.subtract(normal.scale(radius));
                        Vec3 projected = voxelCenter.subtract(
                                normal.scale(normal.dot(voxelCenter.subtract(facePoint))));
                        // 接触点は必ず箱の内側に置く。箱の外の点で支えると
                        // トルクが発生せず、ありえない角度で静止してしまう。
                        Vec3 local = toLocal(projected);
                        Vec3 clamped = new Vec3(
                                Mth.clamp(local.x, box.minX, box.maxX),
                                Mth.clamp(local.y, box.minY, box.maxY),
                                Mth.clamp(local.z, box.minZ, box.maxZ));
                        contacts.add(new Contact(toWorld(clamped), normal, hit[3]));
                        deepest = Math.max(deepest, hit[3]);
                    }
                }
            }
        }

        this.maxPenetration = deepest;
        this.contactCount = contacts.size();
        this.groundHeight = groundHeightAt(level,
                toWorld(new Vec3(0.0, localMin.y - comLocal.y, 0.0)));
        return contacts.size();
    }

    /**
     * OBB と AABB の SAT。
     *
     * @return {@code {nx, ny, nz, 深さ}}、交差していなければ {@code null}
     */
    private static double[] satObbAabb(Vec3 c, double h0, double h1, double h2,
                                       Vec3 u0, Vec3 u1, Vec3 u2,
                                       Vec3 voxelCenter, double vhx, double vhy, double vhz) {
        Vec3 delta = c.subtract(voxelCenter);
        double[] best = {Double.MAX_VALUE, 0.0, 1.0, 0.0};

        if (!testAxis(u0, delta, u0, u1, u2, h0, h1, h2, vhx, vhy, vhz, best)) {
            return null;
        }
        if (!testAxis(u1, delta, u0, u1, u2, h0, h1, h2, vhx, vhy, vhz, best)) {
            return null;
        }
        if (!testAxis(u2, delta, u0, u1, u2, h0, h1, h2, vhx, vhy, vhz, best)) {
            return null;
        }
        Vec3 x = new Vec3(1.0, 0.0, 0.0);
        Vec3 y = new Vec3(0.0, 1.0, 0.0);
        Vec3 z = new Vec3(0.0, 0.0, 1.0);
        if (!testAxis(x, delta, u0, u1, u2, h0, h1, h2, vhx, vhy, vhz, best)) {
            return null;
        }
        if (!testAxis(y, delta, u0, u1, u2, h0, h1, h2, vhx, vhy, vhz, best)) {
            return null;
        }
        if (!testAxis(z, delta, u0, u1, u2, h0, h1, h2, vhx, vhy, vhz, best)) {
            return null;
        }

        Vec3[] localAxes = {u0, u1, u2};
        Vec3[] worldAxes = {x, y, z};
        for (Vec3 a : localAxes) {
            for (Vec3 b : worldAxes) {
                Vec3 cross = a.cross(b);
                if (cross.lengthSqr() < 1.0e-6) {
                    continue;
                }
                if (!testAxis(cross.normalize(), delta, u0, u1, u2, h0, h1, h2, vhx, vhy, vhz, best)) {
                    return null;
                }
            }
        }

        if (best[0] == Double.MAX_VALUE) {
            return null;
        }
        // 法線はボクセル → OBB の向きにそろえる
        if (best[1] * delta.x + best[2] * delta.y + best[3] * delta.z < 0.0) {
            best[1] = -best[1];
            best[2] = -best[2];
            best[3] = -best[3];
        }
        return new double[] {best[1], best[2], best[3], best[0]};
    }

    private static boolean testAxis(Vec3 axis, Vec3 delta, Vec3 u0, Vec3 u1, Vec3 u2,
                                    double h0, double h1, double h2,
                                    double vhx, double vhy, double vhz, double[] best) {
        double ra = h0 * Math.abs(axis.dot(u0)) + h1 * Math.abs(axis.dot(u1)) + h2 * Math.abs(axis.dot(u2));
        double rb = vhx * Math.abs(axis.x) + vhy * Math.abs(axis.y) + vhz * Math.abs(axis.z);
        double overlap = ra + rb - Math.abs(axis.dot(delta));
        if (overlap <= 0.0) {
            return false;
        }
        if (overlap < best[0]) {
            best[0] = overlap;
            best[1] = axis.x;
            best[2] = axis.y;
            best[3] = axis.z;
        }
        return true;
    }

    // ------------------------------------------------------------------
    // ソルバ（逐次インパルス）
    // ------------------------------------------------------------------

    /**
     * 接触点に対して法線・摩擦のインパルスを反復して解く。
     *
     * <p>反発係数 0（跳ねない）。めり込みは Baumgarte 安定化でゆっくり押し戻す。</p>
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
                    double bias = 0.2 * Math.max(0.0, contact.depth - SLOP) / dt;
                    bias = Math.min(bias, 1.5);
                    double jn = (-vn + bias) / k;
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

    /**
     * 接地中に姿勢を水平へ戻す（物理的な安定化）。
     *
     * <p>傾き軸まわりの角速度を「水平に戻る向き」へ寄せる。急激にやると
     * 不自然なので、目標角速度へ緩やかに近づける。</p>
     */
    private void stabilizeOrientation() {
        Vec3 up = rotateToWorld(new Vec3(0.0, 1.0, 0.0));
        Vec3 axis = up.cross(new Vec3(0.0, 1.0, 0.0));
        double sin = axis.length();
        if (sin < 1.0e-4) {
            return;
        }
        double angle = Math.asin(Math.min(1.0, sin));
        Vec3 target = axis.normalize().scale(angle * 5.0);
        Vec3 delta = target.subtract(angularVelocity).scale(0.15);
        angularVelocity = angularVelocity.add(delta);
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
        return collectContacts(level) > 0;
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
