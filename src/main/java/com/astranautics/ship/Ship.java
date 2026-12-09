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
    /** 壁判定の走査位置（ブロックを 1 tick ごとに順番に舐めるため）。 */
    private int wallCursor;
    /** 直近の接触点数（デバッグ用）。 */
    private int contactCount;
    /** 直近の最大めり込み量 [m]（スリープ判定用）。 */
    private double maxPenetration;
    /** 直近に取得した足元の地形高さ（デバッグ用）。 */
    private double groundHeight = Double.NaN;
    /** 接地に使う底面ブロック（最小 Y 層）。 */
    private final java.util.List<BlockPos> bottomBlocks = new java.util.ArrayList<>();
    /** 接触点（ローカル空間 [m]）。形状 AABB の 8 隅＋底面ブロック中心。 */
    private final java.util.List<Vec3> contactPoints = new java.util.ArrayList<>();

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

        // 接地判定に使う底面（最小 Y 層）のブロック
        bottomBlocks.clear();
        if (!blocks.isEmpty()) {
            int bottomY = Integer.MAX_VALUE;
            for (BlockPos p : blocks.keySet()) {
                bottomY = Math.min(bottomY, p.getY());
            }
            for (BlockPos p : blocks.keySet()) {
                if (p.getY() == bottomY) {
                    bottomBlocks.add(p);
                }
            }
            // 接触点が多すぎると重いので最大 16 点に間引く
            if (bottomBlocks.size() > 16) {
                java.util.List<BlockPos> sampled = new java.util.ArrayList<>(16);
                int step = Math.max(1, bottomBlocks.size() / 16);
                for (int i = 0; i < bottomBlocks.size() && sampled.size() < 16; i += step) {
                    sampled.add(bottomBlocks.get(i));
                }
                bottomBlocks.clear();
                bottomBlocks.addAll(sampled);
            }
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

        rebuildContactPoints();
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
        int contacts = solveContacts(level, dt);
        resolveWalls(level);
        rescueIfFallenOutOfWorld(level);
        onGround = contacts > 0;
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
        // 地面との摩擦（水平のみ）
        velocity = new Vec3(velocity.x * 0.82, velocity.y, velocity.z * 0.82);
        angularVelocity = angularVelocity.scale(0.9);

        // 跳ね返りは減衰比 1.0（臨界減衰）で抑える。
        // ここで上向き速度をクリップすると、接地の押し返し力まで消してしまい
        // 「沈む → 跳ねる → 沈む」の振動（ガクガク）を起こすので行わない。

        // 静止間際は強めに減衰させて、細かい振動を残さない
        if (velocity.lengthSqr() < 0.01 && angularVelocity.lengthSqr() < 0.01) {
            velocity = velocity.scale(0.6);
            angularVelocity = angularVelocity.scale(0.6);
        }

        boolean slow = velocity.lengthSqr() < 4.0e-4 && angularVelocity.lengthSqr() < 4.0e-4;
        if (maxPenetration > 0.08) {
            settledTicks = 0;
            return;
        }
        if (slow) {
            settledTicks++;
            if (settledTicks >= 10) {
                // 眠る前にめり込みを残さない: 最も深い接触点を地表に合わせる。
                // これをしないと 1cm 前後沈んだまま固定され「少しめり込んで」見える。
                double lift = maxPenetration - CONTACT_RADIUS;
                if (lift > 0.0 && lift < 0.25) {
                    position = position.add(0.0, lift, 0.0);
                }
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

    /** 接触判定に使う点の半径 [m]（点を小さな球として扱う）。 */
    private static final double CONTACT_RADIUS = 0.02;

    /**
     * 接触点を作る。
     *
     * <p>形状 AABB の 8 隅・12 辺の中点・底面ブロック中心。<br>
     * 傾くと最下点は角へ移るので、隅を必ず含める。壁・崖への横方向の食い込みも
     * 検出できるよう、辺の中点も使う。</p>
     */
    private void rebuildContactPoints() {
        contactPoints.clear();
        // 角はちょうどブロック境界にあるので、内側へ 1mm 寄せる
        double eps = 1.0e-3;
        double x0 = localMin.x - comLocal.x + eps;
        double x1 = localMax.x - comLocal.x - eps;
        double y0 = localMin.y - comLocal.y + eps;
        double y1 = localMax.y - comLocal.y - eps;
        double z0 = localMin.z - comLocal.z + eps;
        double z1 = localMax.z - comLocal.z - eps;
        double mx = (x0 + x1) * 0.5;
        double my = (y0 + y1) * 0.5;
        double mz = (z0 + z1) * 0.5;

        // 8 隅
        for (int i = 0; i < 8; i++) {
            contactPoints.add(new Vec3(
                    (i & 1) == 0 ? x0 : x1,
                    (i & 2) == 0 ? y0 : y1,
                    (i & 4) == 0 ? z0 : z1));
        }
        // 12 辺の中点
        contactPoints.add(new Vec3(mx, y0, z0));
        contactPoints.add(new Vec3(mx, y0, z1));
        contactPoints.add(new Vec3(mx, y1, z0));
        contactPoints.add(new Vec3(mx, y1, z1));
        contactPoints.add(new Vec3(x0, my, z0));
        contactPoints.add(new Vec3(x0, my, z1));
        contactPoints.add(new Vec3(x1, my, z0));
        contactPoints.add(new Vec3(x1, my, z1));
        contactPoints.add(new Vec3(x0, y0, mz));
        contactPoints.add(new Vec3(x1, y0, mz));
        contactPoints.add(new Vec3(x0, y1, mz));
        contactPoints.add(new Vec3(x1, y1, mz));
        // 底面ブロック中心（板状の構造体の中央を支える）
        int limit = Math.min(bottomBlocks.size(), 8);
        for (int i = 0; i < limit; i++) {
            contactPoints.add(blockBottomCenter(bottomBlocks.get(i)));
        }
    }

    /**
     * 接触ソルバ（縦方向）。
     *
     * <p>接触点ごとに、その列の地面の上端からのめり込み量を求め、上向きの
     * ばね力・減衰力を与える。点ごとに力を加えるので片側だけ接地すれば自然に傾き、
     * 平らなら平らに落ち着く。</p>
     *
     * <p><b>横方向はここでは扱わない。</b> 点に横方向の力を加えると、同じ点で法線が
     * 上下左右に切り替わってトルクを注入し続け、構造体が回り続ける。
     * 横は {@link #resolveWalls} で剛体として平行移動させる。</p>
     *
     * @return 接触点の数
     */
    private int solveContacts(ServerLevel level, double dt) {
        int count = contactPoints.size();
        if (count == 0) {
            return 0;
        }

        double totalStiffness = mass * 700.0;
        double stiffness = totalStiffness / count;
        double damping = 2.0 * Math.sqrt(totalStiffness * mass) * 1.0 / count;
        double maxImpulse = mass * 9.80665 * dt * 8.0;

        int contacts = 0;
        double deepest = 0.0;
        double nearestGround = Double.NaN;

        for (Vec3 local : contactPoints) {
            Vec3 point = toWorld(local);
            double ground = groundHeightAt(level, point);
            if (Double.isNaN(ground)) {
                continue;
            }
            if (Double.isNaN(nearestGround) || ground < nearestGround) {
                nearestGround = ground;
            }

            // 球の半径ぶんの余裕を持たせる（地表ちょうどでも接触とみなす）
            double penetration = ground - point.y + CONTACT_RADIUS;
            if (penetration <= 0.0) {
                continue;
            }
            contacts++;
            deepest = Math.max(deepest, penetration);

            Vec3 r = point.subtract(position);
            Vec3 pointVelocity = velocity.add(angularVelocity.cross(r));
            double normalForce = stiffness * penetration - damping * pointVelocity.y;
            if (normalForce <= 0.0) {
                continue;
            }
            // ほぼ接触していない状態のノイズで振動しないようデッドゾーンを置く
            if (penetration < 0.005 && Math.abs(pointVelocity.y) < 0.05) {
                continue;
            }
            double impulse = Math.min(normalForce * dt, maxImpulse);
            applyImpulseAt(new Vec3(0.0, impulse, 0.0), point);
        }

        this.maxPenetration = deepest;
        this.contactCount = contacts;
        this.groundHeight = nearestGround;

        // 深くめり込んだときだけ位置補正（抜け出せない状態の救済）。
        // 一度に大きく動かすと跳ねたように見えるので、段階的に押し上げる。
        if (deepest > 0.5) {
            position = position.add(0.0, Math.min(deepest - 0.5, 0.05), 0.0);
        }

        return contacts;
    }

    /**
     * 崖・壁への横方向のめり込みを、<b>剛体の平行移動</b>で解消する。
     *
     * <p>点に横方向の力を加える方法だと回転を誘発するので、ここでは姿勢を変えずに
     * 構造体そのものを押し出す。1 ステップあたりの移動量は制限する。</p>
     */
    private void resolveWalls(ServerLevel level) {
        double[] push = {0.0, 0.0};
        boolean hit = false;

        // 1) 外形の接触点（浅いめり込みを検出）
        for (Vec3 local : contactPoints) {
            hit |= accumulateWallPush(level, toWorld(local), push);
        }

        // 2) ブロック中心（面の途中に刺さった柱などを検出）
        int total = blocks.size();
        if (total > 0) {
            int perTick = Math.min(total, 32);
            int start = Math.floorMod(wallCursor, total);
            int index = 0;
            for (BlockPos bp : blocks.keySet()) {
                if (index >= start && index < start + perTick) {
                    hit |= accumulateWallPush(level, blockWorldCenter(bp), push);
                    // 角も見る（ブロック同士の境界で食い込むケース）
                    for (int corner = 0; corner < 8; corner++) {
                        hit |= accumulateWallPush(level, toWorld(blockLocalCorner(bp, corner)), push);
                    }
                }
                index++;
            }
            wallCursor += perTick;
            if (total > 0) {
                wallCursor %= total;
            }
        }

        if (!hit) {
            return;
        }

        double limit = 0.1;
        double dx = Mth.clamp(push[0], -limit, limit);
        double dz = Mth.clamp(push[1], -limit, limit);
        if (Math.abs(dx) < 0.002) {
            dx = 0.0;
        }
        if (Math.abs(dz) < 0.002) {
            dz = 0.0;
        }
        if (dx != 0.0) {
            position = position.add(dx, 0.0, 0.0);
            if (Math.signum(velocity.x) != Math.signum(dx)) {
                velocity = new Vec3(0.0, velocity.y, velocity.z);
            }
        }
        if (dz != 0.0) {
            position = position.add(0.0, 0.0, dz);
            if (Math.signum(velocity.z) != Math.signum(dz)) {
                velocity = new Vec3(velocity.x, velocity.y, 0.0);
            }
        }
        // 壁ずりしている間は回転も落とす
        angularVelocity = angularVelocity.scale(0.6);
    }

    /** ブロックの角（ローカル空間 [m]）。 */
    private Vec3 blockLocalCorner(BlockPos pos, int corner) {
        double eps = 1.0e-3;
        double x = (corner & 1) == 0 ? pos.getX() + eps : pos.getX() + 1.0 - eps;
        double y = (corner & 2) == 0 ? pos.getY() + eps : pos.getY() + 1.0 - eps;
        double z = (corner & 4) == 0 ? pos.getZ() + eps : pos.getZ() + 1.0 - eps;
        return new Vec3(x - comLocal.x, y - comLocal.y, z - comLocal.z);
    }

    /**
     * 1 点について壁へのめり込みを調べ、押し出し量を {@code push[0]=X, push[1]=Z} に積む。
     *
     * @return めり込んでいたら true
     */
    private boolean accumulateWallPush(ServerLevel level, Vec3 point, double[] push) {
        BlockPos bp = BlockPos.containing(point);
        if (!level.hasChunkAt(bp)) {
            return false;
        }
        BlockState state = level.getBlockState(bp);
        if (state.isAir()) {
            return false;
        }
        net.minecraft.world.phys.shapes.VoxelShape shape = state.getCollisionShape(level, bp);
        if (shape.isEmpty()) {
            return false;
        }
        AABB box = shape.bounds().move(bp.getX(), bp.getY(), bp.getZ());
        if (!box.contains(point)) {
            return false;
        }
        // ブロック上端の近くなら「床に乗っている」ので横には押さない
        if (box.maxY - point.y < 0.1) {
            return false;
        }
        double ex1 = point.x - box.minX;
        double ex2 = box.maxX - point.x;
        double ez1 = point.z - box.minZ;
        double ez2 = box.maxZ - point.z;
        double min = Math.min(Math.min(ex1, ex2), Math.min(ez1, ez2));
        if (min == ex1) {
            push[0] = Math.min(push[0], -(ex1 + 1.0e-3));
        } else if (min == ex2) {
            push[0] = Math.max(push[0], ex2 + 1.0e-3);
        } else if (min == ez1) {
            push[1] = Math.min(push[1], -(ez1 + 1.0e-3));
        } else {
            push[1] = Math.max(push[1], ez2 + 1.0e-3);
        }
        return true;
    }

    /** 底面ブロックの底面中心（ローカル空間 [m]）。 */
    private Vec3 blockBottomCenter(BlockPos pos) {
        return new Vec3(
                pos.getX() + 0.5 - comLocal.x,
                pos.getY() - comLocal.y,
                pos.getZ() + 0.5 - comLocal.z);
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
        BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
        boolean touching = false;
        for (Vec3 local : contactPoints) {
            Vec3 point = toWorld(local);
            probe.set(Mth.floor(point.x), Mth.floor(point.y), Mth.floor(point.z));
            if (!level.hasChunkAt(probe)) {
                continue;
            }
            BlockState state = level.getBlockState(probe);
            if (!state.isAir()) {
                net.minecraft.world.phys.shapes.VoxelShape shape = state.getCollisionShape(level, probe);
                if (!shape.isEmpty() && shape.bounds().move(probe.getX(), probe.getY(), probe.getZ()).inflate(0.06).contains(point)) {
                    touching = true;
                }
            }
            // 直下に接地しているかも見る
            if (!touching) {
                double ground = groundHeightAt(level, point);
                if (!Double.isNaN(ground) && Math.abs(ground - point.y) < 0.08) {
                    touching = true;
                }
            }
        }
        return touching;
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
