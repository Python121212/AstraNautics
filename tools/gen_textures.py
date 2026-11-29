#!/usr/bin/env python3
"""Generate every block texture for AstraNautics (pure Python, no Pillow).

House style - oak machines, iron hardware, deep relief:

  * **Oak is the body.** Boards with a calm, even colour, one dark seam where two
    boards meet, one butt joint with a nail, and grain that follows the board. No
    stripes: the face of a board stays almost flat so the machine on top can read.
  * **Iron is the hardware.** Shafts, teeth, rims, hoops, chains, brackets and bolts all
    come from one cold grey ramp, shaped with a cylinder / torus / sphere shade so the
    metal looks like it has volume instead of being a flat sticker.
  * **Three levels per tile**: the board background, the machine sitting proud of it
    (1px light top-left rim, 1px dark bottom-right rim, plus a cast shadow on the wood
    behind it) and the pockets cut into it (inverse bevel, warm dark floor). On the box
    shaped blocks a raised wooden bezel frames a recessed mechanism - the contact shadow
    inside that bezel is the strongest depth cue in the set.
  * **Recesses are dark oak, not black.** Nothing in a machine is pure shadow except the
    throat of a duct or the hole of a ring, which is where the eye should go.
  * **One light, top-left**, plus a gentle diagonal falloff over the whole tile.
  * **One accent per block at most** (LED green, ember orange, dial amber) for state.

Run from the repository root:
    python3 tools/gen_textures.py
"""

from __future__ import annotations

import math
import os
import struct
import zlib

SIZE = 16
OUT_DIR = os.path.join(
    os.path.dirname(os.path.dirname(os.path.abspath(__file__))),
    "src", "main", "resources", "assets", "astranautics", "textures", "block",
)

Color = tuple[int, int, int]
Pixel = tuple[int, int, int, int]


# --------------------------------------------------------------------------- png
def write_rgb_png(path: str, width: int, height: int, rows: list[bytearray]) -> None:
    """Write an opaque RGB PNG of any size - used for the README preview sheet."""
    raw = bytearray()
    for row in rows:
        raw.append(0)
        raw.extend(row)

    def chunk(tag: bytes, data: bytes) -> bytes:
        return (struct.pack(">I", len(data)) + tag + data
                + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF))

    png = (b"\x89PNG\r\n\x1a\n"
           + chunk(b"IHDR", struct.pack(">IIBBBBB", width, height, 8, 2, 0, 0, 0))
           + chunk(b"IDAT", zlib.compress(bytes(raw), 9))
           + chunk(b"IEND", b""))
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "wb") as handle:
        handle.write(png)


def write_png(path: str, canvas: "Canvas") -> None:
    raw = bytearray()
    for y in range(SIZE):
        raw.append(0)
        for x in range(SIZE):
            r, g, b = canvas.px[y][x]
            raw.extend(struct.pack("4B", r, g, b, 255))

    def chunk(tag: bytes, data: bytes) -> bytes:
        return (struct.pack(">I", len(data)) + tag + data
                + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF))

    png = (b"\x89PNG\r\n\x1a\n"
           + chunk(b"IHDR", struct.pack(">IIBBBBB", SIZE, SIZE, 8, 6, 0, 0, 0))
           + chunk(b"IDAT", zlib.compress(bytes(raw), 9))
           + chunk(b"IEND", b""))
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "wb") as handle:
        handle.write(png)


# ------------------------------------------------------------------------ colour
def _clamp(value: float) -> int:
    return max(0, min(255, int(round(value))))


def shade(color: Color, factor: float) -> Color:
    return (_clamp(color[0] * factor), _clamp(color[1] * factor), _clamp(color[2] * factor))


def mix(a: Color, b: Color, t: float) -> Color:
    t = max(0.0, min(1.0, t))
    return (_clamp(a[0] + (b[0] - a[0]) * t),
            _clamp(a[1] + (b[1] - a[1]) * t),
            _clamp(a[2] + (b[2] - a[2]) * t))


# One material = one ramp, darkest first. Every texture picks from these instead of
# inventing colours per block, which is what keeps 28 blocks looking like one mod.
PALETTE: dict[str, tuple[Color, ...]] = {
    "ink": ((18, 13, 9), (34, 24, 16), (52, 37, 24)),
    "wood": ((52, 33, 18), (86, 57, 31), (118, 82, 48), (146, 106, 64),
             (170, 128, 80), (202, 164, 112)),
    "dark": ((34, 21, 12), (58, 38, 22), (84, 57, 33), (110, 78, 47),
             (138, 102, 65)),
    "iron": ((28, 31, 37), (54, 59, 68), (86, 92, 103), (124, 131, 143),
             (162, 169, 181), (206, 213, 224)),
    "brass": ((66, 48, 16), (104, 76, 26), (146, 112, 40), (188, 150, 64),
              (226, 192, 106)),
    "copper": ((78, 42, 24), (116, 64, 36), (156, 92, 54), (196, 128, 76)),
    "canvas": ((122, 116, 96), (148, 141, 118), (178, 171, 148), (204, 197, 174),
               (232, 227, 208)),
    "linen": ((92, 74, 51), (124, 102, 72), (158, 133, 99), (186, 161, 124),
              (212, 190, 154)),
    "ember": ((118, 33, 6), (186, 73, 12), (236, 136, 33), (255, 205, 115)),
    "led": ((16, 84, 48), (44, 200, 112), (150, 255, 198)),
    "amber": ((102, 63, 8), (188, 130, 20), (248, 198, 89), (255, 239, 185)),
    "red": ((102, 21, 21), (162, 37, 33), (206, 65, 51)),
}


def ramps(name: str) -> tuple[Color, Color, Color, Color, Color]:
    """dark, d1, mid, light, highlight - padded so short ramps index safely."""
    r = PALETTE[name]
    last = len(r) - 1
    return r[0], r[1], r[2], r[min(3, last)], r[last]


# ------------------------------------------------------------------------- canvas
class Canvas:
    def __init__(self, color: Color) -> None:
        self.px: list[list[Color]] = [[color for _ in range(SIZE)] for _ in range(SIZE)]

    def put(self, x: int, y: int, color: Color) -> None:
        if 0 <= x < SIZE and 0 <= y < SIZE:
            self.px[y][x] = color

    def get(self, x: int, y: int) -> Color:
        return self.px[y][x]

    def rect(self, x0: int, y0: int, x1: int, y1: int, color: Color) -> None:
        for y in range(min(y0, y1), max(y0, y1) + 1):
            for x in range(min(x0, x1), max(x0, x1) + 1):
                self.put(x, y, color)

    def vline(self, x: int, y0: int, y1: int, color: Color) -> None:
        self.rect(x, y0, x, y1, color)

    def hline(self, y: int, x0: int, x1: int, color: Color) -> None:
        self.rect(x0, y, x1, y, color)

    def line(self, x0: int, y0: int, x1: int, y1: int, color: Color) -> None:
        dx, dy = abs(x1 - x0), abs(y1 - y0)
        steps = max(dx, dy)
        if steps == 0:
            self.put(x0, y0, color)
            return
        for i in range(steps + 1):
            self.put(round(x0 + (x1 - x0) * i / steps),
                     round(y0 + (y1 - y0) * i / steps), color)

    def disc(self, cx: float, cy: float, r: float, color: Color) -> None:
        for y in range(SIZE):
            for x in range(SIZE):
                if math.hypot(x + 0.5 - cx, y + 0.5 - cy) <= r:
                    self.px[y][x] = color

    def ring(self, cx: float, cy: float, r: float, width: float, color: Color) -> None:
        for y in range(SIZE):
            for x in range(SIZE):
                if abs(math.hypot(x + 0.5 - cx, y + 0.5 - cy) - r) <= width * 0.5:
                    self.px[y][x] = color

    def darken(self, x: int, y: int, factor: float) -> None:
        if 0 <= x < SIZE and 0 <= y < SIZE:
            self.px[y][x] = shade(self.px[y][x], factor)

    def lighten(self, x: int, y: int, factor: float) -> None:
        if 0 <= x < SIZE and 0 <= y < SIZE:
            self.px[y][x] = shade(self.px[y][x], factor)

    def tint(self, x: int, y: int, color: Color, amount: float) -> None:
        if 0 <= x < SIZE and 0 <= y < SIZE:
            self.px[y][x] = mix(self.px[y][x], color, amount)

    def bevel(self, x0: int, y0: int, x1: int, y1: int,
              light: Color, dark: Color) -> None:
        self.hline(y0, x0, x1, light)
        self.vline(x0, y0, y1, light)
        self.hline(y1, x0, x1, dark)
        self.vline(x1, y0, y1, dark)

    def outline(self, color: Color) -> None:
        self.hline(0, 0, SIZE - 1, color)
        self.hline(SIZE - 1, 0, SIZE - 1, color)
        self.vline(0, 0, SIZE - 1, color)
        self.vline(SIZE - 1, 0, SIZE - 1, color)

    def speckle(self, seed: int, amount: float) -> None:
        for y in range(SIZE):
            for x in range(SIZE):
                n = ((x * 37 + y * 61 + seed * 17) % 11) / 11.0 - 0.5
                self.px[y][x] = shade(self.px[y][x], 1.0 + n * amount)


# ---------------------------------------------------------------- depth primitives
def cast_shadow(canvas: Canvas, x0: int, y0: int, x1: int, y1: int,
                factor: float = 0.76) -> None:
    """The shadow a raised part throws on the boards to its bottom-right."""
    for y in range(y0 + 1, y1 + 2):
        canvas.darken(x1 + 1, y, factor)
    for x in range(x0 + 1, x1 + 2):
        canvas.darken(x, y1 + 1, factor)
    canvas.darken(x1 + 1, y1 + 1, factor * 0.9)


def raised(canvas: Canvas, x0: int, y0: int, x1: int, y1: int, ramp: str = "iron",
           shadow: float = 0.76, gradient: float = 0.8) -> None:
    """A plate sitting on the board: lit top-left rim, dark bottom-right rim."""
    dark, d1, mid, light, hi = ramps(ramp)
    cast_shadow(canvas, x0, y0, x1, y1, shadow)
    span = max(1, y1 - y0)
    for y in range(y0, y1 + 1):
        t = (y - y0) / span
        canvas.hline(y, x0, x1, mix(hi, mix(mid, d1, 0.55), t * gradient))
    canvas.hline(y0, x0, x1, hi)
    canvas.vline(x0, y0, y1, mix(hi, light, 0.5))
    canvas.hline(y1, x0 + 1, x1, dark)
    canvas.vline(x1, y0 + 1, y1, d1)
    canvas.put(x0 + 1, y0 + 1, hi)


def sunken(canvas: Canvas, x0: int, y0: int, x1: int, y1: int, ramp: str = "dark",
           floor: float = 0.35) -> None:
    """A pocket cut into the board: shadowed top-left wall, lit bottom-right wall."""
    dark, d1, mid, light, hi = ramps(ramp)
    canvas.rect(x0, y0, x1, y1, mix(d1, mid, floor))
    canvas.hline(y0, x0, x1, mix(dark, PALETTE["ink"][0], 0.25))
    canvas.vline(x0, y0, y1, dark)
    canvas.hline(y1, x0, x1, mix(mid, light, 0.55))
    canvas.vline(x1, y0, y1, mix(d1, mid, 0.5))
    for y in range(y0 + 1, y1):
        t = (y - y0) / max(1, y1 - y0)
        canvas.hline(y, x0 + 1, x1 - 1, mix(mix(d1, mid, floor + 0.15), dark, t * 0.45))


def bolt(canvas: Canvas, x: int, y: int, ramp: str = "iron") -> None:
    """A 2x2 rivet head: lit corner, dark corner."""
    dark, d1, mid, light, hi = ramps(ramp)
    canvas.put(x, y, light)
    canvas.put(x + 1, y, mid)
    canvas.put(x, y + 1, mid)
    canvas.put(x + 1, y + 1, dark)


def bracket(canvas: Canvas, x: int, y: int, dx: int, dy: int) -> None:
    """Iron corner strap, three pixels along each arm, growing towards (dx, dy)."""
    dark, d1, mid, light, hi = ramps("iron")
    for i in range(3):
        canvas.put(x + i * dx, y, mid)
        canvas.put(x, y + i * dy, mid)
    canvas.put(x, y, hi)
    canvas.put(x + dx, y, light)
    canvas.put(x, y + dy, light)
    canvas.put(x + 2 * dx, y, d1)
    canvas.put(x, y + 2 * dy, d1)
    canvas.put(x + dx, y + dy, d1)


def band(canvas: Canvas, y0: int, y1: int, x0: int = 0, x1: int = 15,
         rivets: bool = True, ramp: str = "iron") -> None:
    """An iron hoop: raised, with rivets and a shadow under it."""
    dark, d1, mid, light, hi = ramps(ramp)
    cast_shadow(canvas, x0, y0, x1, y1, 0.8)
    span = max(1, y1 - y0)
    for y in range(y0, y1 + 1):
        t = (y - y0) / span
        canvas.hline(y, x0, x1, mix(hi, mix(mid, d1, 0.5), t))
    canvas.hline(y0, x0, x1, mix(hi, (255, 255, 255), 0.15))
    canvas.hline(y1, x0, x1, PALETTE["ink"][1])
    if rivets:
        mid_y = (y0 + y1) // 2
        for x in range(x0 + 2, x1, 4):
            canvas.put(x, mid_y, light)
            canvas.put(x + 1, mid_y, mid)
            canvas.put(x, mid_y + 1, d1) if mid_y + 1 <= y1 else None


def nail(canvas: Canvas, x: int, y: int) -> None:
    _, _, mid, light, hi = ramps("iron")
    canvas.put(x, y, light)
    canvas.put(x + 1, y, mid)
    canvas.put(x, y + 1, PALETTE["ink"][2])


# ------------------------------------------------------------------ form shading
def ball(canvas: Canvas, cx: float, cy: float, r: float, ramp: str,
         lift: float = 1.0) -> None:
    """A shaded disc / dome: light from the top-left, dark towards the far rim."""
    dark, d1, mid, light, hi = ramps(ramp)
    base = mix(mid, d1, 0.4)
    for y in range(SIZE):
        for x in range(SIZE):
            nx = (x + 0.5 - cx) / r
            ny = (y + 0.5 - cy) / r
            d2 = nx * nx + ny * ny
            if d2 > 1.0:
                continue
            nz = math.sqrt(max(0.0, 1.0 - d2))
            lam = max(0.0, 0.72 * nz + 0.66 * (-0.72 * nx - 0.72 * ny) - 0.12)
            canvas.put(x, y, mix(base, mix(light, hi, 0.45), min(1.0, lam * lift * 0.92)))


def torus(canvas: Canvas, cx: float, cy: float, outer: float, inner: float,
          ramp: str = "iron", edge: bool = True) -> None:
    """An iron ring with volume: lit along its top-left, dark along its bottom-right."""
    dark, d1, mid, light, hi = ramps(ramp)
    band_mid = (outer + inner) * 0.5
    for y in range(SIZE):
        for x in range(SIZE):
            d = math.hypot(x + 0.5 - cx, y + 0.5 - cy)
            if not inner <= d <= outer:
                continue
            t = (d - inner) / max(0.001, outer - inner)
            nx = (x + 0.5 - cx) / max(0.001, d)
            ny = (y + 0.5 - cy) / max(0.001, d)
            facing = -0.70 * nx - 0.70 * ny            # 1 at the top-left, -1 bottom-right
            shape = 0.5 + 0.5 * facing                 # across the ring
            crown = math.sin(t * math.pi)              # brightest along the crest
            lam = 0.55 * shape + 0.45 * crown
            colour = mix(mix(d1, mid, 0.45), hi, min(1.0, max(0.0, lam)))
            if edge and d > outer - 0.5:
                colour = mix(colour, PALETTE["ink"][1], 0.55)
            elif edge and d < inner + 0.5:
                colour = mix(colour, PALETTE["ink"][1], 0.45)
            canvas.put(x, y, colour)


def arc(canvas: Canvas, cx: float, cy: float, r: float, a0: float, a1: float,
        color: Color, width: float = 1.0) -> None:
    steps = max(8, int(abs(a1 - a0) * 24))
    for k in range(int(max(1.0, width))):
        for i in range(steps + 1):
            a = a0 + (a1 - a0) * i / steps
            canvas.put(int(round(cx + math.cos(a) * (r + k))),
                       int(round(cy + math.sin(a) * (r + k))), color)


def glow(canvas: Canvas, cx: float, cy: float, radius: float, ramp: str,
         amount: float = 0.2) -> None:
    """Soft light spill on the boards around a lamp or a fire box."""
    target = PALETTE[ramp][len(PALETTE[ramp]) - 2]
    for y in range(SIZE):
        for x in range(SIZE):
            d = math.hypot(x + 0.5 - cx, y + 0.5 - cy)
            if d < radius:
                canvas.tint(x, y, target, amount * (1.0 - d / radius) ** 1.5)


# ------------------------------------------------------------------------ woodwork
def wood_base(seed: int, ramp: str = "wood", seam_y: int = 7,
              joint_x: int = 9, nails: bool = True) -> Canvas:
    """Two oak boards: calm colour, one dark seam, one butt joint with a nail."""
    r = PALETTE[ramp]
    base, grain, deep = r[4], r[2], r[1]
    hi = r[-1]
    canvas = Canvas(base)
    # gentle unevenness, so a big face is not a flat fill
    for y in range(SIZE):
        for x in range(SIZE):
            n = ((x * 41 + y * 73 + seed * 13) % 9) / 9.0 - 0.5
            canvas.put(x, y, shade(base, 1.0 + n * 0.09))
    # grain: two long, shallow lines per board
    for board in (0, 1):
        top = 0 if board == 0 else seam_y + 1
        bottom = seam_y - 1 if board == 0 else SIZE - 1
        if top > bottom:
            continue
        for line in (0, 1):
            gy = top + 1 + line * max(1, (bottom - top) // 2)
            if gy >= bottom:
                continue
            for x in range(SIZE):
                wob = 1 if ((x * 11 + seed * 5 + board * 3 + line) % 7) < 2 else 0
                yy = gy + wob
                if top < yy < bottom:
                    canvas.put(x, yy, mix(canvas.get(x, yy), grain, 0.55))
        # top edge catches the light, bottom edge is in the seam's shadow
        for x in range(SIZE):
            canvas.put(x, top, mix(canvas.get(x, top), hi, 0.28))
            canvas.put(x, bottom, mix(canvas.get(x, bottom), deep, 0.45))
    # the seam itself
    canvas.hline(seam_y, 0, SIZE - 1, mix(deep, PALETTE["ink"][1], 0.45))
    canvas.hline(min(SIZE - 1, seam_y + 1), 0, SIZE - 1,
                 mix(canvas.get(0, min(SIZE - 1, seam_y + 1)), grain, 0.35))
    # butt joint across both boards
    for y in range(SIZE):
        canvas.put(joint_x, y, mix(canvas.get(joint_x, y), deep, 0.7))
        canvas.put(joint_x + 1, y, mix(canvas.get(joint_x + 1, y), hi, 0.22))
    if nails:
        nail(canvas, joint_x - 3 if joint_x > 4 else joint_x + 2, 2)
        nail(canvas, joint_x + 3 if joint_x < 11 else joint_x - 2, 12)
    return canvas


def staves(canvas: Canvas, x0: int, y0: int, x1: int, y1: int, ramp: str = "wood",
           step: int = 4) -> None:
    """Barrel staves: a rounded barrel profile, vertical seams, sparse grain."""
    r = PALETTE[ramp]
    base, grain, deep, hi = r[4], r[2], r[1], r[-1]
    span = max(1, x1 - x0)
    for x in range(x0, x1 + 1):
        t = (x - x0) / span
        n = ((x * 31 + y0 * 17) % 7) / 7.0 - 0.5
        crown = 1.0 - abs(t - 0.5) * 1.45
        canvas.vline(x, y0, y1, mix(mix(base, deep, 0.55), hi,
                                    max(0.0, crown) * 0.5 + n * 0.08))
    for sx in range(x0 + step, x1, step):
        for y in range(y0, y1 + 1):
            canvas.put(sx, y, mix(canvas.get(sx, y), deep, 0.8))
            canvas.put(sx + 1, y, mix(canvas.get(sx + 1, y), hi, 0.28))
    for y in range(y0, y1 + 1):
        if (y * 7 + x0) % 5 == 0:
            for x in range(x0 + 1, x1):
                if (x + y) % 3:
                    canvas.put(x, y, mix(canvas.get(x, y), grain, 0.3))


def bezel(canvas: Canvas, seed: int, inset: int = 2, ramp: str = "wood",
          brackets: bool = True) -> None:
    """A raised wooden lip around the tile, with the mechanism sunk behind it.

    The lip stands proud of the face - lit along its outer top and left, darker along
    its outer bottom and right - and drops a contact shadow on the mechanism just inside
    it. That dark inner seam is what reads as depth.
    """
    frame = wood_base(seed, ramp)
    for y in range(SIZE):
        for x in range(SIZE):
            if x < inset or x >= SIZE - inset or y < inset or y >= SIZE - inset:
                canvas.put(x, y, frame.get(x, y))
    for i in range(inset):
        lift = 1.0 + 0.10 * (inset - i) / inset
        drop = 1.0 - 0.13 * (i + 1) / inset
        for x in range(inset, SIZE - inset):
            canvas.put(x, i, shade(canvas.get(x, i), lift))
            canvas.put(i, x, shade(canvas.get(i, x), lift))
            canvas.put(x, SIZE - 1 - i, shade(canvas.get(x, SIZE - 1 - i), drop))
            canvas.put(SIZE - 1 - i, x, shade(canvas.get(SIZE - 1 - i, x), drop))
    # the lip's thickness: bright along the inner top-left, shadow bottom-right
    for x in range(inset, SIZE - inset):
        canvas.lighten(x, inset - 1, 1.10)
        canvas.darken(x, inset, 0.72)
        canvas.darken(x, SIZE - 1 - inset, 0.94)
        canvas.lighten(x, SIZE - inset, 1.08)
    for y in range(inset, SIZE - inset):
        canvas.lighten(inset - 1, y, 1.10)
        canvas.darken(inset, y, 0.72)
        canvas.darken(SIZE - 1 - inset, y, 0.94)
        canvas.lighten(SIZE - inset, y, 1.06)
    canvas.outline(PALETTE["ink"][1])
    if brackets:
        bracket(canvas, 0, 0, 1, 1)
        bracket(canvas, 15, 0, -1, 1)
        bracket(canvas, 0, 15, 1, -1)
        bracket(canvas, 15, 15, -1, -1)


# ---------------------------------------------------------------------- iron parts
def gear_teeth(canvas: Canvas, y0: int, y1: int, phase: int = 0) -> None:
    """Square iron teeth with equal gaps, as seen on the edge of a cogwheel."""
    dark, d1, mid, light, hi = ramps("iron")
    span = max(1, y1 - y0)
    for x in range(SIZE):
        if ((x + phase) // 3) % 2 == 0:
            for y in range(y0, y1 + 1):
                t = (y - y0) / span
                canvas.put(x, y, mix(light, mix(mid, d1, 0.55), t))
            canvas.put(x, y0, hi)
            canvas.put(x, y1, mix(d1, PALETTE["ink"][0], 0.4))
        else:
            for y in range(y0, y1 + 1):
                canvas.put(x, y, mix(d1, PALETTE["ink"][1], 0.3))


def teeth_ring(canvas: Canvas, count: int, r: float) -> None:
    """Iron teeth around a gear face: square blocks, lit on the top-left half."""
    dark, d1, mid, light, hi = ramps("iron")
    for i in range(count):
        angle = i * 2 * math.pi / count
        lit = math.cos(angle - math.pi * 0.75) > 0.0
        colour = hi if lit else mix(mid, d1, 0.5)
        for step in (0.0,):
            cx = int(round(8 + math.cos(angle) * (r + step)))
            cy = int(round(8 + math.sin(angle) * (r + step)))
            canvas.put(cx, cy, colour)
            canvas.put(cx + 1, cy, mix(colour, light, 0.4))
            canvas.put(cx, cy + 1, mix(colour, PALETTE["ink"][1], 0.35))
            canvas.put(cx + 1, cy + 1, mix(colour, dark, 0.5))


def shaft_core(canvas: Canvas, y0: int, y1: int, x0: int = 0, x1: int = 15) -> None:
    """A horizontal iron shaft: cylinder shading, bright highlight near the top."""
    dark, d1, mid, light, hi = ramps("iron")
    cast_shadow(canvas, x0, y0, x1, y1, 0.78)
    span = max(1, y1 - y0)
    for y in range(y0, y1 + 1):
        t = (y - y0) / span
        if t < 0.18:
            colour = mix(hi, (255, 255, 255), 0.3)
        elif t < 0.38:
            colour = hi
        elif t < 0.6:
            colour = light
        elif t < 0.8:
            colour = mid
        elif t < 0.93:
            colour = d1
        else:
            colour = mix(dark, PALETTE["ink"][0], 0.3)
        canvas.hline(y, x0, x1, colour)


def stamp(canvas: Canvas, x: int, y: int, bitmap: tuple[str, ...], ramp: str = "iron",
          flip: bool = False) -> None:
    """Draw a bitmap icon with an automatic bevel: lit where it faces top-left."""
    dark, d1, mid, light, hi = ramps(ramp)
    rows = [row[::-1] if flip else row for row in bitmap]
    for oy, row in enumerate(rows):
        for ox, cell in enumerate(row):
            if cell != "#":
                continue

            def solid(dx: int, dy: int) -> bool:
                if dy < 0 or dy >= len(rows):
                    return False
                line = rows[dy]
                if dx < 0 or dx >= len(line):
                    return False
                return line[dx] == "#"

            up_left = solid(ox - 1, oy) and solid(ox, oy - 1)
            down_right = solid(ox + 1, oy) and solid(ox, oy + 1)
            if not up_left:
                colour = hi
            elif not solid(ox - 1, oy) or not solid(ox, oy - 1):
                colour = light
            elif not down_right:
                colour = mix(mid, d1, 0.3)
            else:
                colour = mix(mid, d1, 0.55)
            if not solid(ox + 1, oy) and not solid(ox, oy + 1):
                colour = mix(colour, PALETTE["ink"][0], 0.55)
            canvas.put(x + ox, y + oy, colour)


def chain(canvas: Canvas, x: int, y: int, count: int, vertical: bool = True) -> None:
    """Iron chain links, drawn as stacked rings so the hole stays see-through."""
    dark, d1, mid, light, hi = ramps("iron")
    for i in range(count):
        top = y + i * 4
        if vertical:
            canvas.hline(top, x + 1, x + 3, light)
            canvas.put(x + 1, top, hi)
            canvas.put(x, top + 1, mix(light, hi, 0.3))
            canvas.put(x + 4, top + 1, d1)
            canvas.put(x, top + 2, mid)
            canvas.put(x + 4, top + 2, dark)
            canvas.hline(top + 3, x + 1, x + 3, mix(mid, d1, 0.5))
            canvas.put(x + 3, top + 3, PALETTE["ink"][1])
        else:
            canvas.vline(x, y + 1, y + 3, light)
            canvas.put(x, y + 1, hi)
            canvas.put(x + 1, top, mix(light, hi, 0.3))
            canvas.put(x + 2, top, mid)
            canvas.put(x + 1, top + 4, d1)
            canvas.put(x + 2, top + 4, dark)
            canvas.vline(top + 3, y + 1, y + 3, mix(mid, d1, 0.5))


def spoke(canvas: Canvas, angle: float, r_in: float, r_out: float, width: int = 3,
          ramp: str = "wood") -> None:
    """A wooden bar running out from the hub, lit on its upper-left edge."""
    r = PALETTE[ramp]
    px, py = -math.sin(angle), math.cos(angle)
    light_side = -1.0 if (px + py) < 0 else 1.0
    steps = 40
    for i in range(steps + 1):
        rad = r_in + (r_out - r_in) * (i / steps)
        cx = 8 + math.cos(angle) * rad
        cy = 8 + math.sin(angle) * rad
        for k in range(-width // 2, width // 2 + 1):
            d = k * light_side
            colour = r[5] if k < 0 else (r[3] if k == 0 else r[1])
            canvas.put(int(round(cx + px * d)), int(round(cy + py * d)), colour)


def blade(canvas: Canvas, angle: float, length: float = 6.2, width: float = 2.1,
          brighten: float = 0.0) -> None:
    """Wooden propeller blade: tapered, lit along one edge, dark along the other."""
    r = PALETTE["wood"]
    px, py = -math.sin(angle), math.cos(angle)
    steps = 30
    for i in range(1, steps + 1):
        t = i / steps
        rad = 1.7 + (length - 1.7) * t
        cx = 8 + math.cos(angle) * rad
        cy = 8 + math.sin(angle) * rad
        half = width * (0.32 + 0.68 * t)
        for k in (-2, -1, 0, 1, 2):
            d = k * (half / 2.0)
            edge_light = r[5] if k == -2 else (r[4] if k == -1 else r[3])
            colour = mix(edge_light, r[1], max(0.0, (k + 2) / 4.0) * 1.05)
            if brighten:
                colour = mix(colour, (255, 255, 255), brighten)
            canvas.put(int(round(cx + px * d)), int(round(cy + py * d)), colour)
    tip = int(round(length))
    canvas.put(int(round(8 + math.cos(angle) * tip)),
               int(round(8 + math.sin(angle) * tip)), mix(r[5], (255, 255, 255), 0.4))


# ------------------------------------------------------------------------- blocks
def shaft_side() -> Canvas:
    """An iron shaft running left-right through a wooden bearing block."""
    canvas = wood_base(5)
    iron_dark, iron_d1, iron_mid, iron_light, iron_hi = ramps("iron")
    sunken(canvas, 0, 4, 15, 11, floor=0.68)
    shaft_core(canvas, 5, 10, 0, 15)
    for (x0, x1) in ((1, 3), (12, 14)):
        raised(canvas, x0, 3, x1, 12, "iron", 0.7)
        bolt(canvas, x0 + 1, 4, "iron")
        bolt(canvas, x0 + 1, 10, "iron")
    canvas.put(8, 3, PALETTE["brass"][2])
    canvas.put(8, 2, PALETTE["brass"][3])
    canvas.put(7, 3, PALETTE["iron"][2])
    return canvas


def shaft_end() -> Canvas:
    """Looking straight down the shaft: a bolted iron flange in a wooden frame."""
    canvas = wood_base(7)
    iron_dark, iron_d1, iron_mid, iron_light, iron_hi = ramps("iron")
    brass_dark, brass_d1, brass_mid, brass_light, brass_hi = ramps("brass")
    sunken(canvas, 2, 2, 13, 13, floor=0.42)
    torus(canvas, 8, 8, 6.3, 4.2, "iron")
    ball(canvas, 8, 8, 4.4, "iron", 1.0)
    canvas.ring(8, 8, 4.2, 0.8, mix(iron_d1, PALETTE["ink"][1], 0.4))
    canvas.rect(7, 5, 8, 7, PALETTE["ink"][1])
    canvas.put(7, 5, PALETTE["ink"][0])
    for i in range(4):
        a = i * math.pi / 2.0 + math.pi / 4.0
        bolt(canvas, int(round(8 + math.cos(a) * 5.2)),
             int(round(8 + math.sin(a) * 5.2)), "iron")
    canvas.disc(8, 8, 1.9, brass_mid)
    canvas.disc(7.7, 7.7, 1.1, brass_light)
    canvas.put(8, 8, brass_dark)
    bezel(canvas, 7)
    return canvas


def cogwheel_side() -> Canvas:
    """Edge of the gear: iron teeth top and bottom, a dark oak drum between them."""
    canvas = wood_base(11)
    iron_dark, iron_d1, iron_mid, iron_light, iron_hi = ramps("iron")
    # the gear itself, seen edge-on: a dark drum between two toothed rims
    cast_shadow(canvas, 0, 0, 15, 15, 0.8)
    staves(canvas, 1, 3, 14, 12, "dark", 4)
    canvas.hline(0, 0, 15, PALETTE["ink"][1])
    canvas.hline(1, 0, 15, mix(iron_d1, PALETTE["ink"][1], 0.35))
    canvas.hline(2, 0, 15, mix(iron_mid, PALETTE["ink"][2], 0.5))
    canvas.hline(12, 0, 15, mix(iron_d1, PALETTE["ink"][1], 0.5))
    canvas.hline(13, 0, 15, mix(iron_mid, PALETTE["ink"][2], 0.6))
    canvas.hline(14, 0, 15, PALETTE["ink"][1])
    canvas.hline(15, 0, 15, PALETTE["ink"][0])
    gear_teeth(canvas, 0, 2, 0)
    gear_teeth(canvas, 13, 15, 1)
    # hub strap across the drum
    band(canvas, 7, 8, 1, 14, False)
    for x in (3, 11):
        bolt(canvas, x, 7, "iron")
    for x in (0, 15):
        canvas.put(x, 7, mix(PALETTE["iron"][2], PALETTE["ink"][1], 0.5))
        canvas.put(x, 8, mix(PALETTE["iron"][1], PALETTE["ink"][1], 0.5))
    return canvas


def cogwheel_end() -> Canvas:
    """Gear face: twelve iron teeth, an iron rim, four oak spokes, a bolted hub."""
    canvas = wood_base(13)
    iron_dark, iron_d1, iron_mid, iron_light, iron_hi = ramps("iron")
    teeth_ring(canvas, 12, 7.3)
    torus(canvas, 8, 8, 6.7, 5.0, "iron")
    # four oak spokes across the middle
    canvas.disc(8, 8, 5.0, PALETTE["dark"][1])
    for i in range(4):
        spoke(canvas, i * math.pi / 2.0, 1.6, 5.1, 3)
    # hub
    ball(canvas, 8, 8, 2.6, "iron")
    canvas.ring(8, 8, 2.6, 0.8, iron_dark)
    canvas.disc(8, 8, 1.1, PALETTE["brass"][2])
    canvas.put(7, 7, PALETTE["brass"][4])
    for i in range(4):
        a = i * math.pi / 2.0 + math.pi / 4.0
        bolt(canvas, int(round(8 + math.cos(a) * 3.6)),
             int(round(8 + math.sin(a) * 3.6)), "iron")
    return canvas


def flywheel_side() -> Canvas:
    """Edge of the wheel: two heavy iron rims with oak staves between them."""
    canvas = wood_base(17)
    iron_dark, iron_d1, iron_mid, iron_light, iron_hi = ramps("iron")
    for (y0, y1) in ((1, 4), (11, 14)):
        cast_shadow(canvas, 2, y0, 13, y1, 0.8)
        for y in range(y0, y1 + 1):
            t = (y - y0) / max(1, y1 - y0)
            canvas.hline(y, 2, 13, mix(iron_light, mix(iron_mid, iron_d1, 0.7), t))
        canvas.hline(y0, 3, 12, mix(iron_hi, (255, 255, 255), 0.2))
        canvas.put(2, y0, mix(iron_light, PALETTE["ink"][1], 0.3))
        canvas.put(13, y0, mix(iron_light, PALETTE["ink"][1], 0.3))
        canvas.hline(y1, 2, 13, PALETTE["ink"][0])
        canvas.put(2, y1, PALETTE["ink"][0])
        canvas.put(13, y1, PALETTE["ink"][0])
        for x in (4, 11):
            bolt(canvas, x, (y0 + y1) // 2, "iron")
    staves(canvas, 1, 5, 14, 10, "wood", 4)
    raised(canvas, 4, 6, 11, 9, "iron", 0.6)
    canvas.rect(6, 7, 9, 8, PALETTE["iron"][3])
    canvas.put(6, 7, PALETTE["brass"][2])
    canvas.put(9, 8, PALETTE["brass"][1])
    return canvas


def flywheel_end() -> Canvas:
    """Wheel face: thick iron tyre, six oak spokes, bolted hub."""
    canvas = wood_base(19)
    iron_dark, iron_d1, iron_mid, iron_light, iron_hi = ramps("iron")
    torus(canvas, 8, 8, 7.5, 5.5, "iron")
    canvas.disc(8, 8, 5.5, PALETTE["dark"][1])
    for i in range(6):
        spoke(canvas, i * math.pi / 3.0, 1.7, 5.6, 3)
    canvas.ring(8, 8, 5.5, 0.9, PALETTE["ink"][1])
    ball(canvas, 8, 8, 3.0, "iron")
    canvas.ring(8, 8, 3.0, 0.8, iron_dark)
    canvas.disc(8, 8, 1.2, PALETTE["brass"][2])
    canvas.put(7, 7, PALETTE["brass"][4])
    for i in range(6):
        a = i * math.pi / 3.0
        bolt(canvas, int(round(8 + math.cos(a) * 6.5)),
             int(round(8 + math.sin(a) * 6.5)), "iron")
    return canvas


def steam_engine_side(lit: bool) -> Canvas:
    """A wooden boiler barrel with iron hoops, a gauge and a fire box."""
    canvas = wood_base(23)
    iron_dark, iron_d1, iron_mid, iron_light, iron_hi = ramps("iron")
    staves(canvas, 0, 1, 15, 14, "wood", 4)
    canvas.hline(15, 0, 15, PALETTE["ink"][1])
    band(canvas, 2, 3, 0, 15, True)
    band(canvas, 11, 12, 0, 15, True)
    # gauge
    cast_shadow(canvas, 10, 5, 13, 8, 0.8)
    canvas.disc(11.5, 6.5, 2.3, PALETTE["brass"][1])
    canvas.disc(11.5, 6.5, 1.8, PALETTE["brass"][3])
    canvas.disc(11.5, 6.5, 1.4, PALETTE["canvas"][4])
    canvas.ring(11.5, 6.5, 1.4, 0.7, PALETTE["ink"][2])
    canvas.line(11, 6, 10, 5, PALETTE["red"][2])
    canvas.put(11, 6, PALETTE["ink"][1])
    canvas.put(12, 5, mix(PALETTE["canvas"][4], (255, 255, 255), 0.5))
    # fire box: an iron door with a grate, glowing when lit
    cast_shadow(canvas, 2, 6, 8, 11, 0.72)
    raised(canvas, 2, 6, 8, 11, "iron", 0.5)
    sunken(canvas, 3, 7, 7, 10, floor=0.2)
    canvas.hline(10, 3, 7, PALETTE["ink"][0])
    if lit:
        canvas.rect(4, 8, 6, 9, PALETTE["ember"][1])
        canvas.hline(9, 4, 6, PALETTE["ember"][2])
        canvas.put(5, 9, PALETTE["ember"][3])
        canvas.put(4, 9, PALETTE["ember"][2])
        canvas.put(6, 9, PALETTE["ember"][2])
        for x in (3, 5, 7):
            canvas.put(x, 7, mix(PALETTE["ember"][2], PALETTE["iron"][3], 0.5))
        glow(canvas, 5.0, 8.5, 3.8, "ember", 0.16)
    else:
        for x in (3, 5, 7):
            canvas.put(x, 7, PALETTE["ink"][1])
        canvas.hline(9, 4, 6, mix(PALETTE["ember"][0], PALETTE["ink"][1], 0.55))
    # brass tap
    canvas.put(9, 13, PALETTE["brass"][2])
    canvas.put(9, 14, PALETTE["brass"][1])
    canvas.put(10, 14, PALETTE["brass"][3])
    bezel(canvas, 23)
    return canvas


def steam_engine_end() -> Canvas:
    """The boiler door: iron ring, copper hatch, glowing grate slots."""
    canvas = wood_base(29)
    iron_dark, iron_d1, iron_mid, iron_light, iron_hi = ramps("iron")
    copper_dark, copper_d1, copper_mid, copper_light, _ = ramps("copper")
    sunken(canvas, 1, 1, 14, 14, floor=0.4)
    torus(canvas, 8, 8, 6.6, 5.2, "iron")
    canvas.disc(8, 8, 5.2, copper_mid)
    canvas.disc(7.2, 7.2, 4.6, mix(copper_mid, copper_light, 0.5))
    canvas.ring(8, 8, 5.2, 0.9, copper_dark)
    canvas.ring(8, 8, 4.9, 0.8, mix(copper_dark, PALETTE["ink"][1], 0.4))
    # grate slots
    for y in (6, 8, 10):
        canvas.rect(5, y, 10, y, PALETTE["ink"][1])
        canvas.hline(y, 6, 9, mix(PALETTE["ember"][1], PALETTE["ember"][0], 0.55))
        canvas.hline(y + 1, 5, 10, mix(copper_d1, PALETTE["ink"][1], 0.4))
    glow(canvas, 8.0, 8.5, 3.4, "ember", 0.10)
    for i in range(6):
        a = i * math.pi / 3.0 + math.pi / 6.0
        bolt(canvas, int(round(8 + math.cos(a) * 5.9)),
             int(round(8 + math.sin(a) * 5.9)), "iron")
    # hinges and handle
    canvas.rect(1, 6, 2, 7, PALETTE["iron"][3])
    canvas.rect(1, 10, 2, 11, PALETTE["iron"][3])
    canvas.put(1, 6, PALETTE["iron"][5])
    canvas.put(1, 10, PALETTE["iron"][5])
    canvas.rect(13, 8, 14, 9, PALETTE["brass"][2])
    canvas.put(13, 8, PALETTE["brass"][4])
    bezel(canvas, 29)
    return canvas


def propeller_blades(canvas: Canvas, spinning: bool) -> None:
    for i in range(4):
        angle = i * math.pi / 2.0 + math.pi / 4.0
        if spinning:
            for offset, colour in ((0.18, PALETTE["wood"][3]), (0.34, PALETTE["wood"][2])):
                arc(canvas, 8, 8, 4.6, angle - offset - 0.4, angle - offset + 0.4, colour, 1)
                arc(canvas, 8, 8, 5.8, angle - offset - 0.3, angle - offset + 0.3,
                    mix(colour, PALETTE["ink"][2], 0.45), 1)
        blade(canvas, angle, 6.2, 2.1, 0.12 if spinning else 0.0)
    ball(canvas, 8, 8, 2.6, "iron")
    canvas.ring(8, 8, 2.6, 0.8, PALETTE["iron"][0])
    canvas.disc(8, 8, 1.2, PALETTE["brass"][2])
    canvas.put(7, 7, PALETTE["brass"][4])


def propeller_front(spinning: bool) -> Canvas:
    """The duct mouth head-on: iron ring, dark throat, four wooden blades."""
    canvas = wood_base(31)
    iron_dark, iron_d1, iron_mid, iron_light, iron_hi = ramps("iron")
    torus(canvas, 8, 8, 7.7, 6.2, "iron")
    for y in range(SIZE):
        for x in range(SIZE):
            d = math.hypot(x + 0.5 - 8, y + 0.5 - 8)
            if d <= 6.2:
                canvas.put(x, y, mix(PALETTE["dark"][2], PALETTE["ink"][1], 0.35 + d / 6.2 * 0.4))
    propeller_blades(canvas, spinning)
    for i in range(8):
        a = i * math.pi / 4.0 + math.pi / 8.0
        bolt(canvas, int(round(8 + math.cos(a) * 7.0)),
             int(round(8 + math.sin(a) * 7.0)), "iron")
    return canvas


def propeller_side() -> Canvas:
    """The duct edge-on: two iron lips, the dark throat, wooden blade tips."""
    canvas = wood_base(37)
    iron_dark, iron_d1, iron_mid, iron_light, iron_hi = ramps("iron")
    raised(canvas, 5, 0, 10, 3, "wood", 0.75)
    raised(canvas, 5, 12, 10, 15, "wood", 0.75)
    for x in (5, 10):
        canvas.put(x, 1, PALETTE["wood"][1])
        canvas.put(x, 13, PALETTE["wood"][1])
    canvas.hline(2, 6, 9, PALETTE["wood"][5])
    canvas.hline(13, 6, 9, PALETTE["wood"][5])
    for y in range(6, 10):
        t = abs(y - 7.5) / 2.5
        canvas.hline(y, 0, 15, mix(PALETTE["dark"][2], PALETTE["ink"][1], 0.3 + t * 0.5))
    raised(canvas, 0, 4, 15, 5, "iron", 0.6)
    raised(canvas, 0, 10, 15, 11, "iron", 0.6)
    canvas.hline(4, 0, 15, mix(iron_hi, (255, 255, 255), 0.25))
    canvas.hline(11, 0, 15, PALETTE["ink"][0])
    for x in range(2, 15, 4):
        bolt(canvas, x, 9, "iron")
    canvas.rect(7, 7, 8, 8, PALETTE["brass"][2])
    canvas.put(7, 7, PALETTE["brass"][4])
    return canvas


def propeller_top() -> Canvas:
    """Looking down the duct: iron ring, two crossing wooden blades."""
    canvas = wood_base(41)
    iron_dark, iron_d1, iron_mid, iron_light, iron_hi = ramps("iron")
    torus(canvas, 8, 8, 7.7, 6.2, "iron")
    for i in range(8):
        a = i * math.pi / 4.0
        bolt(canvas, int(round(8 + math.cos(a) * 7.0)),
             int(round(8 + math.sin(a) * 7.0)), "iron")
    for y in range(SIZE):
        for x in range(SIZE):
            d = math.hypot(x + 0.5 - 8, y + 0.5 - 8)
            if d <= 6.2:
                canvas.put(x, y, mix(PALETTE["dark"][2], PALETTE["ink"][1], 0.25 + d / 6.2 * 0.5))
    raised(canvas, 2, 6, 13, 9, "wood", 0.6)
    raised(canvas, 6, 2, 9, 13, "wood", 0.6)
    canvas.darken(8, 8, 0.8)
    ball(canvas, 8, 8, 2.3, "iron")
    canvas.ring(8, 8, 2.3, 0.8, PALETTE["iron"][0])
    canvas.disc(8, 8, 1.1, PALETTE["brass"][2])
    canvas.put(7, 7, PALETTE["brass"][4])
    return canvas


def rotator_side() -> Canvas:
    """The turntable body: oak drum, iron hoops, a sight window."""
    canvas = wood_base(43)
    iron_dark, iron_d1, iron_mid, iron_light, iron_hi = ramps("iron")
    staves(canvas, 0, 0, 15, 15, "wood", 5)
    band(canvas, 3, 4, 0, 15, True)
    band(canvas, 11, 12, 0, 15, True)
    cast_shadow(canvas, 6, 6, 9, 9, 0.7)
    raised(canvas, 6, 6, 9, 9, "iron", 0.5)
    sunken(canvas, 7, 7, 8, 8, floor=0.2)
    canvas.put(7, 7, PALETTE["amber"][2])
    canvas.put(8, 8, PALETTE["amber"][0])
    return canvas


TIP_BACK = {"yaw": (0, 3), "pitch": (-3, 0)}


def rotator_dial(mode: str, on: bool) -> Canvas:
    """The dial face: iron bezel, cream card, 24 clicks, one needle."""
    canvas = wood_base(47)
    iron_dark, iron_d1, iron_mid, iron_light, iron_hi = ramps("iron")
    canvas_dark, _, canvas_mid, canvas_light, canvas_hi = ramps("canvas")
    torus(canvas, 8, 8, 6.4, 5.1, "iron")
    for i in range(4):
        a = i * math.pi / 2.0 + math.pi / 4.0
        bolt(canvas, int(round(8 + math.cos(a) * 5.8)),
             int(round(8 + math.sin(a) * 5.8)), "iron")
    canvas.disc(8, 8, 5.1, canvas_hi)
    canvas.disc(8.7, 8.7, 4.4, canvas_light)
    canvas.ring(8, 8, 5.1, 0.9, canvas_dark)
    for (x, y) in ((6, 5), (5, 6), (6, 6), (5, 5)):
        canvas.put(x, y, (255, 255, 255))
    canvas.darken(11, 11, 0.95)
    total = 24
    for i in range(total):
        angle = i * 2 * math.pi / total - math.pi / 2
        r0 = 3.7
        r1 = 4.7 if i % 6 == 0 else 4.3
        colour = PALETTE["amber"][1] if (on and i % 6 == 0) else PALETTE["ink"][1]
        canvas.line(int(round(8 + math.cos(angle) * r0)),
                    int(round(8 + math.sin(angle) * r0)),
                    int(round(8 + math.cos(angle) * r1)),
                    int(round(8 + math.sin(angle) * r1)), colour)
    tip = (8, 3) if mode == "yaw" else (13, 8)
    needle = PALETTE["amber"][2] if on else PALETTE["red"][2]
    canvas.line(8, 8, tip[0], tip[1], PALETTE["ink"][2])
    canvas.line(8, 8, tip[0], tip[1], needle)
    canvas.line(8, 8, 8 + TIP_BACK[mode][0], 8 + TIP_BACK[mode][1], PALETTE["ink"][2])
    ball(canvas, 8, 8, 1.8, "iron")
    canvas.ring(8, 8, 1.8, 0.7, iron_dark)
    canvas.disc(8, 8, 0.8, PALETTE["ink"][1])
    bezel(canvas, 47)
    return canvas


def anchor_side() -> Canvas:
    """A chain running down the boards, clamped by one iron strap."""
    canvas = wood_base(53)
    chain(canvas, 5, 0, 4, vertical=True)
    band(canvas, 2, 3, 0, 15, True)
    for (x, y) in ((1, 6), (13, 6), (1, 10), (13, 10)):
        bolt(canvas, x, y, "iron")
    return canvas


def anchor_top(linked: bool) -> Canvas:
    """Top of the anchor: a shackle ring braced into the deck plate."""
    canvas = wood_base(59)
    iron_dark, iron_d1, iron_mid, iron_light, iron_hi = ramps("iron")
    for (x0, y0, x1, y1) in ((1, 1, 5, 5), (14, 1, 10, 5), (1, 14, 5, 10), (14, 14, 10, 10)):
        canvas.line(x0, y0, x1, y1, mix(iron_mid, iron_d1, 0.5))
        canvas.put(x0, y0, iron_hi if x0 < 8 else iron_light)
        canvas.put(x1, y1, iron_dark)
    torus(canvas, 8, 8, 5.4, 3.6, "iron")
    canvas.disc(8, 8, 3.6, PALETTE["dark"][2])
    for y in range(5, 11):
        canvas.put(6, y, mix(PALETTE["ink"][1], PALETTE["iron"][1], 0.4))
        canvas.put(7, y, mix(PALETTE["ink"][0], PALETTE["iron"][1], 0.3))
    chain(canvas, 6, 4, 1, vertical=True)
    chain(canvas, 6, 8, 1, vertical=True)
    canvas.put(4, 4, iron_hi)
    canvas.put(5, 4, iron_light)
    canvas.put(10, 11, iron_dark)
    if linked:
        for i in range(16):
            a = i * 2 * math.pi / 16.0
            canvas.put(int(round(8 + math.cos(a) * 4.6)),
                       int(round(8 + math.sin(a) * 4.6)), PALETTE["amber"][2])
        glow(canvas, 8, 8, 4.4, "amber", 0.13)
        canvas.put(7, 7, PALETTE["amber"][3])
        canvas.put(8, 8, PALETTE["amber"][1])
    bezel(canvas, 59)
    return canvas


def hook_side() -> Canvas:
    """A short chain from the top edge down to an iron hook."""
    canvas = wood_base(61)
    iron_dark, iron_d1, iron_mid, iron_light, iron_hi = ramps("iron")
    chain(canvas, 5, 0, 2, vertical=True)

    body = PALETTE["iron"][3]
    edge_light = PALETTE["iron"][4]
    edge_dark = PALETTE["iron"][1]

    def iron_shape(x0, y0, x1, y1) -> None:
        cast_shadow(canvas, x0, y0, x1, y1, 0.78)
        canvas.rect(x0, y0, x1, y1, body)
        canvas.hline(y0, x0, x1, edge_light)
        canvas.vline(x0, y0, y1, edge_light)
        canvas.hline(y1, x0, x1, mix(edge_dark, PALETTE["ink"][1], 0.4))
        canvas.vline(x1, y0, y1, edge_dark)

    iron_shape(7, 7, 9, 11)              # shank
    iron_shape(3, 11, 10, 12)            # bar of the hook
    iron_shape(3, 9, 4, 12)              # bill rising up the left side
    canvas.put(3, 9, iron_hi)            # the point catches the light
    canvas.put(4, 9, PALETTE["iron"][4])
    canvas.put(3, 8, mix(canvas.get(3, 8), PALETTE["ink"][1], 0.5))
    canvas.rect(8, 7, 8, 7, PALETTE["ink"][1])   # eye of the shackle
    canvas.put(7, 7, PALETTE["iron"][2])
    canvas.put(9, 12, PALETTE["ink"][1])
    canvas.put(10, 12, PALETTE["ink"][1])
    for (x, y) in ((12, 2), (12, 5), (13, 13)):
        bolt(canvas, x, y, "iron")
    return canvas


def hook_top(lit: bool) -> Canvas:
    """A rope ring bolted through a wooden deck plate."""
    canvas = wood_base(67)
    iron_dark, iron_d1, iron_mid, iron_light, iron_hi = ramps("iron")
    linen_dark, linen_d1, linen_mid, linen_light, linen_hi = ramps("linen")
    torus(canvas, 8, 8, 6.4, 4.6, "iron")
    for (x, y) in ((4, 4), (11, 4), (4, 11), (11, 11)):
        bolt(canvas, x, y, "iron")
    canvas.disc(8, 8, 4.6, PALETTE["dark"][1])
    # the rope: a ring of twisted fibre
    for i in range(24):
        a = i * 2 * math.pi / 24.0
        r = 3.4
        cx = int(round(8 + math.cos(a) * r))
        cy = int(round(8 + math.sin(a) * r))
        canvas.put(cx, cy, linen_hi if i % 2 else linen_light)
        canvas.put(cx, cy + 1, linen_d1)
    canvas.disc(8, 8, 1.8, PALETTE["dark"][0])
    if lit:
        canvas.ring(8, 8, 4.9, 0.9, PALETTE["amber"][2])
        glow(canvas, 8, 8, 4.6, "amber", 0.13)
        canvas.put(7, 7, PALETTE["amber"][3])
    bezel(canvas, 67)
    return canvas


# ------------------------------------------------------------------------- cloth
def cloth(canvas: Canvas, ramp: str = "canvas") -> None:
    """Plain weave: every other row a darker thread, with a little slack to it."""
    _, d1, mid, light, _ = ramps(ramp)
    for y in range(SIZE):
        for x in range(SIZE):
            slack = (((x * 29 + y * 11) % 7) - 3) * 0.006
            canvas.put(x, y, shade(mid if y % 2 == 0 else light, 1.0 + slack))


def balloon() -> Canvas:
    """Envelope cloth: gores that curve, sewn seams, a shadowed mouth."""
    edge, seam, mid, light, hi = ramps("linen")
    canvas = Canvas(light)
    cloth(canvas, "linen")
    seams = (3, 8, 13)
    for y in range(SIZE):
        for x in range(SIZE):
            nearest = min(abs(x - s) for s in seams)
            t = min(1.0, nearest / 3.0)
            panel = math.sin(min(1.0, t) * math.pi * 0.5)
            canvas.put(x, y, shade(canvas.get(x, y), 0.70 + 0.42 * panel))
    for s in seams:
        for y in range(SIZE):
            canvas.put(s, y, mix(seam, edge, 0.4))
            canvas.put(s - 1, y, mix(canvas.get(s - 1, y), hi, 0.4))
            canvas.put(s + 1, y, shade(canvas.get(s + 1, y), 0.86))
    for s in seams:
        for y in range(0, SIZE, 2):
            canvas.put(s - 1, y, shade(canvas.get(s - 1, y), 0.84))
            canvas.put(s + 1, y + 1, shade(canvas.get(s + 1, y + 1), 0.84))
    for x in range(SIZE):
        canvas.put(x, 0, mix(hi, (255, 255, 255), 0.25))
        canvas.put(x, 1, mix(canvas.get(x, 1), hi, 0.35))
        canvas.put(x, 15, edge)
        canvas.put(x, 14, shade(canvas.get(x, 14), 0.84))
    canvas.outline(edge)
    return canvas


def sail() -> Canvas:
    """Sail cloth: sewn verticals, a rope-bound hem, and a patched panel."""
    edge, seam, mid, light, hi = ramps("linen")
    wood_dark, wood_d1, wood_mid, wood_light, wood_hi = ramps("wood")
    canvas = Canvas(light)
    cloth(canvas, "linen")
    for x in range(SIZE):
        for y in range(SIZE):
            canvas.put(x, y, shade(canvas.get(x, y), 0.94 + 0.09 * math.sin(x * 0.62)))
    for seam_x in (5, 11):
        for y in range(SIZE):
            canvas.put(seam_x, y, seam)
            canvas.put(seam_x - 1, y, mix(canvas.get(seam_x - 1, y), hi, 0.5))
            canvas.put(seam_x + 1, y, shade(canvas.get(seam_x + 1, y), 0.88))
        for y in range(0, SIZE, 3):
            canvas.put(seam_x - 1, y, shade(canvas.get(seam_x - 1, y), 0.8))
            canvas.put(seam_x + 1, y, shade(canvas.get(seam_x + 1, y), 0.78))
    cast_shadow(canvas, 7, 6, 10, 9, 0.86)
    canvas.rect(7, 6, 10, 9, mix(light, hi, 0.4))
    for x in range(7, 11):
        canvas.put(x, 6, mix(canvas.get(x, 6), hi, 0.55))
        canvas.put(x, 9, shade(canvas.get(x, 9), 0.84))
    for (x, y) in ((7, 6), (10, 6), (7, 9), (10, 9)):
        canvas.put(x, y, seam)
    for x in range(SIZE):
        canvas.put(x, 0, mix(hi, (255, 255, 255), 0.2))
        canvas.put(x, 1, wood_light if x % 2 == 0 else wood_mid)
        canvas.put(x, 2, wood_d1 if x % 2 == 0 else PALETTE["wood"][0])
        canvas.put(x, 15, edge)
        canvas.put(x, 14, shade(edge, 1.18))
    for y in range(SIZE):
        canvas.put(0, y, shade(edge, 0.92))
        canvas.put(15, y, shade(edge, 0.92))
    return canvas


def physics_switch(on: bool) -> Canvas:
    """A chunky knife switch on a wooden plate: the whole switch of the mod."""
    canvas = wood_base(71)
    iron_dark, iron_d1, iron_mid, iron_light, iron_hi = ramps("iron")
    raised(canvas, 2, 2, 13, 13, "iron", 0.8)
    for (x, y) in ((3, 3), (12, 3), (3, 12), (12, 12)):
        bolt(canvas, x, y, "iron")
    sunken(canvas, 5, 4, 9, 12, floor=0.22)
    raised(canvas, 4, 10, 6, 12, "brass", 0.6)
    canvas.put(5, 11, PALETTE["brass"][1])
    knob_y = 4 if on else 8
    cast_shadow(canvas, 8, knob_y + 1, 9, knob_y + 4, 0.8)
    canvas.rect(7, knob_y + 3, 8, 11, PALETTE["iron"][3])
    canvas.vline(7, knob_y + 3, 11, PALETTE["iron"][4])
    canvas.vline(8, knob_y + 3, 11, PALETTE["iron"][1])
    raised(canvas, 5, knob_y, 10, knob_y + 2, "wood", 0.7)
    canvas.put(6, knob_y, PALETTE["wood"][5])
    canvas.put(6, knob_y + 1, PALETTE["wood"][4])
    canvas.put(9, knob_y + 1, PALETTE["wood"][1])
    canvas.disc(11.4, 6.6, 2.4, PALETTE["ink"][1])
    canvas.disc(11.4, 6.6, 2.1, PALETTE["iron"][2])
    if on:
        glow(canvas, 11.4, 6.6, 3.2, "led", 0.24)
        canvas.disc(11.4, 6.6, 1.9, PALETTE["led"][1])
        canvas.disc(11.4, 6.6, 1.0, PALETTE["led"][2])
        canvas.put(11, 6, (240, 255, 246))
    else:
        canvas.disc(11.4, 6.6, 1.9, PALETTE["red"][1])
        canvas.disc(11.4, 6.6, 1.0, PALETTE["red"][2])
        canvas.put(11, 6, mix(PALETTE["red"][2], (255, 255, 255), 0.55))
    canvas.ring(11.4, 6.6, 2.2, 0.7, PALETTE["ink"][0])
    bezel(canvas, 71)
    return canvas


# --------------------------------------------------------------------------- main
TEXTURES = {
    "shaft_side": shaft_side,
    "shaft_end": shaft_end,
    "cogwheel_side": cogwheel_side,
    "cogwheel_end": cogwheel_end,
    "flywheel_side": flywheel_side,
    "flywheel_end": flywheel_end,
    "steam_engine_side": lambda: steam_engine_side(False),
    "steam_engine_side_lit": lambda: steam_engine_side(True),
    "steam_engine_end": steam_engine_end,
    "propeller_front": lambda: propeller_front(False),
    "propeller_front_on": lambda: propeller_front(True),
    "propeller_side": propeller_side,
    "propeller_top": propeller_top,
    "rotator_side": rotator_side,
    "yaw_rotator_top": lambda: rotator_dial("yaw", False),
    "yaw_rotator_top_on": lambda: rotator_dial("yaw", True),
    "pitch_rotator_top": lambda: rotator_dial("pitch", False),
    "pitch_rotator_top_on": lambda: rotator_dial("pitch", True),
    "anchor_side": anchor_side,
    "anchor_top": lambda: anchor_top(False),
    "anchor_top_linked": lambda: anchor_top(True),
    "hook_side": hook_side,
    "hook_top": lambda: hook_top(False),
    "hook_top_lit": lambda: hook_top(True),
    "balloon": balloon,
    "sail": sail,
    "physics_switch_off": lambda: physics_switch(False),
    "physics_switch_on": lambda: physics_switch(True),
}

PREVIEW = [
    "cogwheel_end", "flywheel_end", "propeller_front", "steam_engine_side_lit",
    "yaw_rotator_top_on", "anchor_top_linked", "hook_top", "physics_switch_on",
]


def finish(canvas: Canvas, seed: int) -> Canvas:
    """Global light falloff and a little wear."""
    for y in range(SIZE):
        for x in range(SIZE):
            t = (x + y) / (2.0 * (SIZE - 1))
            canvas.put(x, y, shade(canvas.get(x, y), 1.02 - 0.07 * t))
    canvas.speckle(seed, 0.045)
    return canvas


def build(name: str) -> Canvas:
    return finish(TEXTURES[name](), seed=len(name) * 7 + 3)


def write_preview(path: str, scale: int = 10, cols: int = 4) -> None:
    """The README hero image: a grid of the drawn textures, at 10x."""
    rows = (len(PREVIEW) + cols - 1) // cols
    pad = 10
    width = cols * (SIZE * scale + pad) + pad
    height = rows * (SIZE * scale + pad) + pad
    background = (26, 27, 31)
    canvas = [[background] * width for _ in range(height)]
    for index, name in enumerate(PREVIEW):
        tile = build(name).px
        ox = (index % cols) * (SIZE * scale + pad) + pad
        oy = (index // cols) * (SIZE * scale + pad) + pad
        for y in range(SIZE * scale):
            for x in range(SIZE * scale):
                canvas[oy + y][ox + x] = tile[y // scale][x // scale]
    write_rgb_png(path, width, height,
                  [bytearray(channel for pixel in row for channel in pixel) for row in canvas])


def main() -> int:
    for name in sorted(TEXTURES):
        write_png(os.path.join(OUT_DIR, name + ".png"), build(name))
    root = os.path.dirname(OUT_DIR)
    for _ in range(6):                       # textures -> astranautics -> assets -> resources -> main -> src -> repo
        root = os.path.dirname(root)
    write_preview(os.path.join(root, "docs", "images", "block_textures.png"))
    print(f"wrote {len(TEXTURES)} textures to {os.path.relpath(OUT_DIR)}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
