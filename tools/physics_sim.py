"""
AstraNautics 物理プロトタイプ（Ship.java の移植・検証用）

Java 側（com.astranautics.ship.Ship）と同じ計算を Python で書き、
実際にゲームへ入れる前に「浮く／沈む／跳ねる／回り続ける」を数値で確認する。

使い方:
    python3 tools/physics_sim.py
"""

import math

# ----------------------------------------------------------------------
# ベクトル・四元数
# ----------------------------------------------------------------------


class V:
    __slots__ = ("x", "y", "z")

    def __init__(self, x=0.0, y=0.0, z=0.0):
        self.x = float(x)
        self.y = float(y)
        self.z = float(z)

    def __add__(self, o):
        return V(self.x + o.x, self.y + o.y, self.z + o.z)

    def __sub__(self, o):
        return V(self.x - o.x, self.y - o.y, self.z - o.z)

    def __mul__(self, s):
        return V(self.x * s, self.y * s, self.z * s)

    __rmul__ = __mul__

    def __neg__(self):
        return V(-self.x, -self.y, -self.z)

    def dot(self, o):
        return self.x * o.x + self.y * o.y + self.z * o.z

    def cross(self, o):
        return V(
            self.y * o.z - self.z * o.y,
            self.z * o.x - self.x * o.z,
            self.x * o.y - self.y * o.x,
        )

    def length_sqr(self):
        return self.dot(self)

    def length(self):
        return math.sqrt(self.dot(self))

    def normalize(self):
        n = self.length()
        if n < 1e-12:
            return V(0, 0, 0)
        return V(self.x / n, self.y / n, self.z / n)

    def __repr__(self):
        return "(%.4f, %.4f, %.4f)" % (self.x, self.y, self.z)


class Q:
    """JOML Quaternionf と同じ (x, y, z, w) 表現。"""

    __slots__ = ("x", "y", "z", "w")

    def __init__(self, x=0.0, y=0.0, z=0.0, w=1.0):
        self.x, self.y, self.z, self.w = float(x), float(y), float(z), float(w)

    @staticmethod
    def axis_angle(angle, axis):
        a = axis.normalize()
        s = math.sin(angle * 0.5)
        return Q(a.x * s, a.y * s, a.z * s, math.cos(angle * 0.5))

    def normalize(self):
        n = math.sqrt(self.x * self.x + self.y * self.y + self.z * self.z + self.w * self.w)
        if n < 1e-12:
            return Q()
        self.x /= n
        self.y /= n
        self.z /= n
        self.w /= n
        return self

    def conj(self):
        return Q(-self.x, -self.y, -self.z, self.w)

    def copy(self):
        return Q(self.x, self.y, self.z, self.w)

    def mul(self, o):
        ax, ay, az, aw = self.x, self.y, self.z, self.w
        bx, by, bz, bw = o.x, o.y, o.z, o.w
        return Q(
            aw * bx + ax * bw + ay * bz - az * by,
            aw * by - ax * bz + ay * bw + az * bx,
            aw * bz + ax * by - ay * bx + az * bw,
            aw * bw - ax * bx - ay * by - az * bz,
        )

    def transform(self, v):
        qv = Q(v.x, v.y, v.z, 0.0)
        r = self.mul(qv).mul(self.conj())
        return V(r.x, r.y, r.z)

    def inv_transform(self, v):
        return self.conj().transform(v)


def clamp(x, lo, hi):
    return lo if x < lo else (hi if x > hi else x)


# ----------------------------------------------------------------------
# 行列（慣性テンソル）
# ----------------------------------------------------------------------


class M3:
    __slots__ = ("m",)

    def __init__(self, m=None):
        self.m = m if m else [[0.0] * 3 for _ in range(3)]

    def apply(self, v):
        m = self.m
        return V(
            m[0][0] * v.x + m[0][1] * v.y + m[0][2] * v.z,
            m[1][0] * v.x + m[1][1] * v.y + m[1][2] * v.z,
            m[2][0] * v.x + m[2][1] * v.y + m[2][2] * v.z,
        )

    def invert(self):
        m = self.m
        det = (
            m[0][0] * (m[1][1] * m[2][2] - m[1][2] * m[2][1])
            - m[0][1] * (m[1][0] * m[2][2] - m[1][2] * m[2][0])
            + m[0][2] * (m[1][0] * m[2][1] - m[1][1] * m[2][0])
        )
        out = M3()
        if abs(det) < 1e-9:
            for i in range(3):
                out.m[i][i] = 1.0
            return out
        inv = 1.0 / det
        out.m[0][0] = (m[1][1] * m[2][2] - m[1][2] * m[2][1]) * inv
        out.m[0][1] = (m[0][2] * m[2][1] - m[0][1] * m[2][2]) * inv
        out.m[0][2] = (m[0][1] * m[1][2] - m[0][2] * m[1][1]) * inv
        out.m[1][0] = (m[1][2] * m[2][0] - m[1][0] * m[2][2]) * inv
        out.m[1][1] = (m[0][0] * m[2][2] - m[0][2] * m[2][0]) * inv
        out.m[1][2] = (m[0][2] * m[1][0] - m[0][0] * m[1][2]) * inv
        out.m[2][0] = (m[1][0] * m[2][1] - m[1][1] * m[2][0]) * inv
        out.m[2][1] = (m[0][1] * m[2][0] - m[0][0] * m[2][1]) * inv
        out.m[2][2] = (m[0][0] * m[1][1] - m[0][1] * m[1][0]) * inv
        return out


# ----------------------------------------------------------------------
# 衝突形状・接触
# ----------------------------------------------------------------------


class Box:
    """ローカル空間（重心基準・[m]）の軸平行箱。"""

    __slots__ = ("min", "max")

    def __init__(self, mn, mx):
        self.min = mn
        self.max = mx


class Contact:
    __slots__ = ("point", "normal", "tu", "tv", "depth", "jn", "ju", "jv")

    def __init__(self, point, normal, depth):
        self.point = point
        self.normal = normal
        self.depth = depth
        ref = V(0, 1, 0) if abs(normal.y) < 0.9 else V(1, 0, 0)
        self.tu = ref.cross(normal).normalize()
        self.tv = normal.cross(self.tu)
        self.jn = 0.0
        self.ju = 0.0
        self.jv = 0.0


FRICTION = 0.6
SLOP = 0.004
ITERATIONS = 10
MAX_CONTACTS_PER_BOX = 4
POSITION_CORRECTION = 0.5
MAX_CORRECTION = 0.05
ANGULAR_DAMPING_GROUND = 0.6
ANGULAR_DAMPING_AIR = 0.05
MAX_OMEGA = 8.0
MARGIN = 0.05
DEEP_ESCAPE = 0.1


class Body:
    def __init__(self, boxes, mass, com_local, blocks_solid=None):
        self.boxes = boxes
        self.mass = mass
        self.inv_mass = 1.0 / mass
        self.pos = V(0, 0, 0)          # 重心（ワールド）
        self.rot = Q()
        self.vel = V(0, 0, 0)
        self.omega = V(0, 0, 0)
        self.i_inv_local = M3()
        for i in range(3):
            self.i_inv_local.m[i][i] = 1.0
        # 慣性（箱の慣性を合成）
        m = M3()
        for b in boxes:
            hx = (b.max.x - b.min.x) * 0.5
            hy = (b.max.y - b.min.y) * 0.5
            hz = (b.max.z - b.min.z) * 0.5
            c = (b.min + b.max) * 0.5
            bm = mass * (8.0 * hx * hy * hz) / max(1e-9, sum(
                8.0 * ((bb.max.x - bb.min.x) * 0.5) * ((bb.max.y - bb.min.y) * 0.5) * ((bb.max.z - bb.min.z) * 0.5)
                for bb in boxes))
            m.m[0][0] += bm * (hy * hy + hz * hz) / 3.0 + bm * (c.y * c.y + c.z * c.z)
            m.m[1][1] += bm * (hx * hx + hz * hz) / 3.0 + bm * (c.x * c.x + c.z * c.z)
            m.m[2][2] += bm * (hx * hx + hy * hy) / 3.0 + bm * (c.x * c.x + c.y * c.y)
            m.m[0][1] -= bm * c.x * c.y
            m.m[1][0] -= bm * c.x * c.y
            m.m[0][2] -= bm * c.x * c.z
            m.m[2][0] -= bm * c.x * c.z
            m.m[1][2] -= bm * c.y * c.z
            m.m[2][1] -= bm * c.y * c.z
        self.i_inv_local = m.invert()
        self.on_ground = False
        self.sleeping = False
        self.still = 0
        self.contacts = []
        self.max_pen = 0.0

    # ---- 座標変換 ----
    def to_world(self, local):
        return self.pos + self.rot.transform(local)

    def to_local(self, world):
        return self.rot.inv_transform(world - self.pos)

    def inv_inertia_world(self, v):
        return self.rot.transform(self.i_inv_local.apply(self.rot.inv_transform(v)))

    def apply_impulse_at(self, impulse, point):
        self.vel = self.vel + impulse * self.inv_mass
        r = point - self.pos
        self.omega = self.omega + self.inv_inertia_world(r.cross(impulse))


# ----------------------------------------------------------------------
# 地形（1m ボクセル）
# ----------------------------------------------------------------------


class Terrain:
    def __init__(self):
        self.walls = []  # (minx,miny,minz,maxx,maxy,maxz)

    def solid(self, x, y, z):
        if y < 0:
            return True
        for w in self.walls:
            if w[0] <= x < w[3] and w[1] <= y < w[4] and w[2] <= z < w[5]:
                return True
        return False


# ----------------------------------------------------------------------
# 接触生成
# ----------------------------------------------------------------------


def sat_separated(c, h, u, vc, vh):
    """15 軸 SAT。分離していれば True。"""
    delta = c - vc
    axes = [u[0], u[1], u[2], V(1, 0, 0), V(0, 1, 0), V(0, 0, 1)]
    for a in (u[0], u[1], u[2]):
        for b in (V(1, 0, 0), V(0, 1, 0), V(0, 0, 1)):
            cr = a.cross(b)
            if cr.length_sqr() > 1e-6:
                axes.append(cr.normalize())
    vhv = (vh.x, vh.y, vh.z)
    for ax in axes:
        ra = h[0] * abs(ax.dot(u[0])) + h[1] * abs(ax.dot(u[1])) + h[2] * abs(ax.dot(u[2]))
        rb = vhv[0] * abs(ax.x) + vhv[1] * abs(ax.y) + vhv[2] * abs(ax.z)
        if ra + rb - abs(ax.dot(delta)) <= 0.0:
            return True
    return False


def collect_contacts(body, terrain, dt=0.025):
    """接触（＋接近中の『投機的接触』）を集める。

    余白 MARGIN だけ手前から接触として扱い、法線方向の接近速度を
    「ちょうど表面に着く速さ」に制限する。これにより 1 ステップで
    深くめり込むことが原理的に起きない。
    """
    body.contacts = []
    u = [body.rot.transform(V(1, 0, 0)), body.rot.transform(V(0, 1, 0)), body.rot.transform(V(0, 0, 1))]
    deepest = 0.0
    for box in body.boxes:
        h = [(box.max.x - box.min.x) * 0.5, (box.max.y - box.min.y) * 0.5, (box.max.z - box.min.z) * 0.5]
        center = body.to_world((box.min + box.max) * 0.5)
        ex = h[0] * abs(u[0].x) + h[1] * abs(u[1].x) + h[2] * abs(u[2].x)
        ey = h[0] * abs(u[0].y) + h[1] * abs(u[1].y) + h[2] * abs(u[2].y)
        ez = h[0] * abs(u[0].z) + h[1] * abs(u[1].z) + h[2] * abs(u[2].z)

        cand = []
        # 速い物体は 1 ステップで余白を飛び越えるので、移動距離に応じて余白を広げる
        reach = (body.vel.length() + body.omega.length() * max(ex, ey, ez)) * dt + 0.02
        pad = min(0.4, max(MARGIN, reach))
        for bx in range(int(math.floor(center.x - ex - pad)), int(math.floor(center.x + ex + pad)) + 1):
            for by in range(int(math.floor(center.y - ey - pad)), int(math.floor(center.y + ey + pad)) + 1):
                for bz in range(int(math.floor(center.z - ez - pad)), int(math.floor(center.z + ez + pad)) + 1):
                    if not terrain.solid(bx, by, bz):
                        continue
                    vc = V(bx + 0.5, by + 0.5, bz + 0.5)
                    delta = center - vc
                    sx = abs(delta.x) - (ex + 0.5)
                    sy = abs(delta.y) - (ey + 0.5)
                    sz = abs(delta.z) - (ez + 0.5)
                    # 分離量 sep が最大の軸＝めり込みが最小の軸（MTV）
                    if max(sx, sy, sz) > pad:
                        continue
                    # 斜め方向に離れている組を捨てる（余白込み SAT）
                    if sat_separated(center, [h[0] + pad, h[1] + pad, h[2] + pad], u, vc, V(0.5, 0.5, 0.5)):
                        continue
                    axis = 0
                    sep = sx
                    if sy > sep:
                        axis, sep = 1, sy
                    if sz > sep:
                        axis, sep = 2, sz
                    depth = -sep

                    if axis == 0:
                        normal = V(1.0 if delta.x > 0 else -1.0, 0, 0)
                    elif axis == 2:
                        normal = V(0, 0, 1.0 if delta.z > 0 else -1.0)
                    else:
                        normal = V(0, 1, 0)

                    # 接触点: 箱の面（法線方向）へ、ボクセル中心を接線方向にクランプ
                    lv = body.to_local(vc)
                    ln = body.rot.inv_transform(normal)
                    lnc = [ln.x, ln.y, ln.z]
                    k = max(range(3), key=lambda i: abs(lnc[i]))
                    comp = [lv.x, lv.y, lv.z]
                    mn = [box.min.x, box.min.y, box.min.z]
                    mx = [box.max.x, box.max.y, box.max.z]
                    out = [0.0, 0.0, 0.0]
                    for i in range(3):
                        if i == k:
                            # 法線の向きに「地形へ向いた面」を選ぶ
                            out[i] = mn[i] if lnc[i] > 0 else mx[i]
                        else:
                            out[i] = clamp(comp[i], mn[i], mx[i])
                    point = body.to_world(V(out[0], out[1], out[2]))
                    cand.append(Contact(point, normal, depth))
                    deepest = max(deepest, depth)

        # 法線ごとに最大 4 点へ間引く（地面と壁の接触を混ぜない）
        groups = {}
        for c in cand:
            key = (round(c.normal.x, 3), round(c.normal.y, 3), round(c.normal.z, 3))
            groups.setdefault(key, []).append(c)
        for group in groups.values():
            if len(group) <= MAX_CONTACTS_PER_BOX:
                body.contacts.extend(group)
                continue
            group.sort(key=lambda c: -c.depth)
            chosen = [group[0]]
            while len(chosen) < MAX_CONTACTS_PER_BOX:
                best = None
                best_score = -1.0
                for c in group:
                    if any(c is s for s in chosen):
                        continue
                    d = min((c.point - s.point).length() for s in chosen)
                    if d > best_score:
                        best_score, best = d, c
                if best is None:
                    break
                chosen.append(best)
            body.contacts.extend(chosen)

    body.max_pen = deepest
    return len(body.contacts)


def solve_contacts(body, dt):
    if not body.contacts:
        return
    for _ in range(ITERATIONS):
        for c in body.contacts:
            r = c.point - body.pos
            # 法線（反発 0・Baumgarte なし）
            vp = body.vel + body.omega.cross(r)
            vn = vp.dot(c.normal)
            rn = r.cross(c.normal)
            k = body.inv_mass + c.normal.dot(body.inv_inertia_world(rn).cross(r))
            if k > 1e-9:
                # 余白の分だけ接近を許し、表面でちょうど止める
                # 余白 g の分だけ接近を許す（depth = -g）
                target = c.depth / dt if c.depth < 0.0 else 0.0
                jn = (target - vn) / k
                prev = c.jn
                c.jn = max(0.0, prev + jn)
                jn = c.jn - prev
                body.apply_impulse_at(c.normal * jn, c.point)

            if c.jn <= 0.0:
                continue
            vp = body.vel + body.omega.cross(r)
            vtu = vp.dot(c.tu)
            vtv = vp.dot(c.tv)
            ru = r.cross(c.tu)
            rv = r.cross(c.tv)
            ktu = body.inv_mass + c.tu.dot(body.inv_inertia_world(ru).cross(r))
            ktv = body.inv_mass + c.tv.dot(body.inv_inertia_world(rv).cross(r))
            ju = -vtu / ktu if ktu > 1e-9 else 0.0
            jv = -vtv / ktv if ktv > 1e-9 else 0.0
            nu, nv = c.ju + ju, c.jv + jv
            mx = FRICTION * c.jn
            ln = math.hypot(nu, nv)
            if ln > mx and ln > 1e-9:
                s = mx / ln
                nu, nv = nu * s, nv * s
            du, dv = nu - c.ju, nv - c.jv
            c.ju, c.jv = nu, nv
            body.apply_impulse_at(c.tu * du + c.tv * dv, c.point)


def position_correction(body):
    """速度を汚さずにめり込みだけ押し戻す。"""
    if not body.contacts:
        return
    idx = max(range(len(body.contacts)), key=lambda i: body.contacts[i].depth)
    c = body.contacts[idx]
    pen = max(0.0, c.depth - SLOP)
    if pen <= 0.0:
        return
    body.pos = body.pos + c.normal * min(MAX_CORRECTION, pen * POSITION_CORRECTION)


def step(body, terrain, dt):
    if body.sleeping:
        if collect_contacts(body, terrain, dt) > 0:
            return
        body.sleeping = False
        body.still = 0

    body.vel = body.vel + V(0, -9.81, 0) * dt

    n = collect_contacts(body, terrain, dt)
    solve_contacts(body, dt)

    body.pos = body.pos + body.vel * dt

    # 角速度の上限 + 減衰
    if body.omega.length() > MAX_OMEGA:
        body.omega = body.omega.normalize() * MAX_OMEGA
    d = ANGULAR_DAMPING_GROUND if n > 0 else ANGULAR_DAMPING_AIR
    body.omega = body.omega * max(0.0, 1.0 - d * dt)
    w = body.omega.length()
    if w > 1e-9:
        body.rot = Q.axis_angle(w * dt, body.omega).mul(body.rot).normalize()

    position_correction(body)

    body.on_ground = any(c.normal.y > 0.5 for c in body.contacts)
    if n == 0:
        body.still = 0
        return
    slow = body.vel.length_sqr() < 4e-4 and body.omega.length_sqr() < 4e-4
    if slow and body.on_ground:
        body.still += 1
        if body.still >= 10:
            body.vel = V(0, 0, 0)
            body.omega = V(0, 0, 0)
            body.sleeping = True
    else:
        body.still = 0


# ----------------------------------------------------------------------
# テスト
# ----------------------------------------------------------------------


def tilt_deg(body):
    up = body.rot.transform(V(0, 1, 0))
    return math.degrees(math.acos(clamp(up.y, -1.0, 1.0)))


def run(name, body, terrain, ticks=200, watchers=()):
    print("== %s ==" % name)
    min_y = 1e9
    max_up_v = 0.0
    for t in range(ticks):
        step(body, terrain, 0.025)
        if body.vel.y > max_up_v:
            max_up_v = body.vel.y
        min_y = min(min_y, body.pos.y)
        if t in watchers or t == ticks - 1:
            print(
                "  t=%3d pos=%s v=%.3f vy=%.3f w=%.3f tilt=%5.1f n=%d pen=%.4f sleep=%s"
                % (t, body.pos, body.vel.length(), body.vel.y, body.omega.length(),
                   tilt_deg(body), len(body.contacts), body.max_pen, body.sleeping)
            )
    print("  -> 最小 y=%.4f, 最大上向き速度=%.4f" % (min_y, max_up_v))
    return body


def plank():
    # 4 x 0.25 x 1 の板（重心基準）
    return [Box(V(-2, -0.25, -0.5), V(2, 0, 0.5))]


def cube():
    return [Box(V(-1, -1, -1), V(1, 1, 1))]


def main():
    terrain = Terrain()

    # 1) 地面 1m 上から落下
    b = Body(plank(), 800.0, V(0, 0, 0))
    b.pos = V(0.0, 1.25, 0.0)
    run("板を地面 1m 上から落とす", b, terrain, watchers=(1, 2, 5, 10, 20, 40))
    print("  期待: 板の下端 y=0, 傾き 0, 跳ねない\n")

    # 2) 45 度傾けて落とす
    b2 = Body(plank(), 800.0, V(0, 0, 0))
    b2.pos = V(0.0, 0.9, 0.0)
    b2.rot = Q.axis_angle(math.radians(45), V(0, 0, 1))
    run("板を 45 度傾けて落とす", b2, terrain, watchers=(1, 5, 10, 20, 40, 80, 120))
    print("  期待: 傾きが 0 に近づく（45 度で固まらない）\n")

    # 3) 立方体を傾けて落とす
    b3 = Body(cube(), 2000.0, V(0, 0, 0))
    b3.pos = V(0.0, 1.05, 0.0)
    b3.rot = Q.axis_angle(math.radians(30), V(0, 0, 1))
    run("30 度傾けた立方体", b3, terrain, watchers=(1, 5, 10, 20, 40, 80))

    # 4) 打撃（水平インパルス）
    b4 = Body(cube(), 2000.0, V(0, 0, 0))
    b4.pos = V(0.0, 1.0, 0.0)
    for _ in range(60):
        step(b4, terrain, 0.025)
    print("== 静止した立方体を水平に叩く ==")
    b4.vel = b4.vel + V(1.2, 0, 0)
    b4.omega = b4.omega + V(0, 0, -1.0)
    for t in range(120):
        step(b4, terrain, 0.025)
        if t in (0, 1, 2, 5, 10, 20, 40, 80, 119):
            print("  t=%3d pos=%s v=%.3f w=%.3f tilt=%5.1f pen=%.4f"
                  % (t, b4.pos, b4.vel.length(), b4.omega.length(), tilt_deg(b4), b4.max_pen))

    # 5) 壁へ押しつける
    terrain2 = Terrain()
    terrain2.walls.append((2, 0, -5, 3, 6, 5))
    b5 = Body(cube(), 2000.0, V(0, 0, 0))
    b5.pos = V(0.0, 1.0, 0.0)
    for _ in range(60):
        step(b5, terrain2, 0.025)
    print("== 壁に向かって押し続ける ==")
    for t in range(120):
        b5.vel = b5.vel + V(3.0 * 0.025, 0, 0)
        step(b5, terrain2, 0.025)
        if t in (0, 10, 20, 40, 60, 119):
            print("  t=%3d pos=%s pen=%.4f tilt=%5.1f"
                  % (t, b5.pos, b5.max_pen, tilt_deg(b5)))
    print("  期待: x が 1.0 付近で止まる（壁 x=2 にめり込まない）")


if __name__ == "__main__":
    main()
