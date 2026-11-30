#!/usr/bin/env python3
"""Generate every block texture for AstraNautics (pure Python, no Pillow).

There is one house style, and every texture below is built from it:

  * 16x16, one material family per block, 5-6 shades of it, never more.
  * light comes from the top-left: top rows lighter, bottom rows darker, and every
    raised part gets a 1px light edge on its top-left and a 1px dark edge on its
    bottom-right.
  * every machine sits on the same **casing** - dark grey plate with fine speckle and
    a bevel - so a wall of AstraNautics blocks reads as one machine. The working part
    is a separate material: steel (shaft, flywheel, propeller, anchor, hook), brass
    (cogwheel, rotator) or copper (engine).
  * one accent colour per block at most (LED green, ember orange, dial amber), used
    where the player is meant to look.
  * a 1px outline in a darker version of the material, so a block still reads as a
    block against a busy background.
  * wear is noise, not detail: +/- 4-9 on the channels, never a pattern of its own.

Run from the repository root:
    python3 tools/gen_textures.py
"""

from __future__ import annotations

import math
import os
import struct
import zlib

SIZE = 16
_TEXTURE_ROOT = os.path.join(
    os.path.dirname(os.path.dirname(os.path.abspath(__file__))),
    "src", "main", "resources", "assets", "astranautics", "textures",
)
OUT_DIR = os.path.join(_TEXTURE_ROOT, "block")
ITEM_DIR = os.path.join(_TEXTURE_ROOT, "item")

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


RGBA = tuple[int, int, int, int]


def write_rgba_png(path: str, pixels: "list[list[RGBA | None]]") -> None:
    """Write a 16x16 RGBA PNG. Transparent pixels are written with alpha 0 - item sprites
    need the alpha channel, block textures never do."""
    raw = bytearray()
    for row in pixels:
        raw.append(0)
        for pixel in row:
            if pixel is None:
                raw.extend(struct.pack("4B", 0, 0, 0, 0))
            else:
                raw.extend(struct.pack("4B", *pixel))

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


# One material = one ramp, darkest first. Textures pick from these instead of
# inventing colours per block, which is what keeps 30 blocks looking like one mod.
PALETTE: dict[str, tuple[Color, ...]] = {
    "shadow": ((14, 15, 18), (24, 26, 30), (34, 36, 42)),
    "casing": ((34, 36, 42), (48, 51, 58), (60, 64, 71), (74, 78, 86), (92, 97, 106)),
    "steel": ((46, 49, 57), (70, 75, 85), (98, 104, 116), (132, 139, 152), (176, 183, 196)),
    "brass": ((78, 60, 24), (112, 88, 34), (146, 118, 48), (182, 150, 68), (216, 188, 106)),
    "copper": ((74, 40, 24), (110, 62, 36), (150, 88, 50), (186, 116, 70), (214, 152, 104)),
    "wood": ((52, 38, 26), (74, 54, 36), (98, 74, 48), (122, 94, 62)),
    "canvas": ((150, 144, 122), (176, 168, 144), (204, 197, 174), (216, 210, 190), (236, 231, 214)),
    "ember": ((150, 44, 8), (208, 88, 16), (240, 150, 40), (255, 208, 110)),
    "led": ((24, 96, 56), (48, 200, 118), (150, 255, 196)),
    "amber": ((120, 74, 10), (200, 140, 24), (255, 206, 96), (255, 242, 190)),
    "red": ((110, 24, 24), (168, 38, 34), (208, 66, 52)),
}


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
            self.put(round(x0 + (x1 - x0) * i / steps), round(y0 + (y1 - y0) * i / steps), color)

    def disc(self, cx: float, cy: float, r: float, color: Color) -> None:
        for y in range(SIZE):
            for x in range(SIZE):
                if math.hypot(x + 0.5 - cx, y + 0.5 - cy) <= r:
                    self.px[y][x] = color

    def ring(self, cx: float, cy: float, r: float, width: float, color: Color) -> None:
        for y in range(SIZE):
            for x in range(SIZE):
                d = math.hypot(x + 0.5 - cx, y + 0.5 - cy)
                if abs(d - r) <= width * 0.5:
                    self.px[y][x] = color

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


# ------------------------------------------------------------------- building blocks
def casing(seed: int = 3, rivets: bool = True) -> Canvas:
    """The dark plate every machine is mounted on."""
    dark, base, mid, light, hi = PALETTE["casing"]
    canvas = Canvas(mid)
    canvas.speckle(seed, 0.20)
    # brushed streaks: a few lighter rows, a few darker ones
    for y in range(2, SIZE - 2):
        if (y * 7 + seed) % 5 == 0:
            canvas.hline(y, 1, SIZE - 2, mix(mix(canvas.get(3, y), light, 0.45), base, 0.2))
        elif (y * 5 + seed) % 7 == 0:
            canvas.hline(y, 1, SIZE - 2, shade(canvas.get(3, y), 0.9))
    canvas.bevel(0, 0, SIZE - 1, SIZE - 1, hi, dark)
    canvas.outline(shade(PALETTE["shadow"][1], 0.9))
    if rivets:
        for (x, y) in ((2, 2), (13, 2), (2, 13), (13, 13)):
            canvas.put(x, y, PALETTE["steel"][3])
            canvas.put(x + 1, y, PALETTE["steel"][1])
            canvas.put(x, y + 1, PALETTE["steel"][1])
    return canvas


def plate(canvas: Canvas, x0: int, y0: int, x1: int, y1: int, ramp: str) -> None:
    dark, d1, mid, light, hi = PALETTE[ramp]
    canvas.rect(x0, y0, x1, y1, mid)
    for y in range(y0, y1 + 1):
        t = (y - y0) / max(1, (y1 - y0))
        canvas.hline(y, x0, x1, mix(light, mid, t * 0.7))
    canvas.bevel(x0, y0, x1, y1, hi, dark)


def bolt(canvas: Canvas, x: int, y: int, ramp: str = "steel") -> None:
    dark, d1, mid, light, hi = PALETTE[ramp]
    canvas.put(x, y, light)
    canvas.put(x + 1, y, d1)
    canvas.put(x, y + 1, d1)
    canvas.put(x + 1, y + 1, dark)


def rope_ties(canvas: Canvas) -> None:
    for (x, y) in ((1, 1), (14, 1), (1, 14), (14, 14)):
        canvas.put(x, y, PALETTE["wood"][2])
        canvas.put(x, y + 1, PALETTE["wood"][1])


# ------------------------------------------------------------------------- cloth
def cloth(canvas: Canvas, ramp: str = "canvas") -> None:
    """Plain weave: every other row is a darker thread, with a little slack to it."""
    dark, d1, mid, light, hi = PALETTE[ramp]
    for y in range(SIZE):
        for x in range(SIZE):
            slack = (((x * 29 + y * 11) % 7) - 3) * 0.006
            canvas.put(x, y, shade(mid if y % 2 == 0 else light, 1.0 + slack))


# ------------------------------------------------------------------------- blocks
def shaft_side() -> Canvas:
    canvas = casing(5)
    # recessed channel, then the rod in it
    canvas.rect(4, 1, 11, 14, PALETTE["shadow"][1])
    canvas.vline(4, 1, 14, PALETTE["shadow"][0])
    canvas.vline(11, 1, 14, PALETTE["casing"][1])
    plate(canvas, 5, 0, 10, 15, "steel")
    canvas.vline(6, 0, 15, PALETTE["steel"][4])
    canvas.vline(9, 0, 15, PALETTE["steel"][1])
    for y in (0, 1, 14, 15):                       # bearing collars
        canvas.hline(y, 3, 12, PALETTE["brass"][2] if y in (0, 1) else PALETTE["brass"][1])
    canvas.hline(1, 3, 12, PALETTE["brass"][3])
    return canvas


def shaft_end() -> Canvas:
    canvas = casing(7)
    dark, d1, mid, light, hi = PALETTE["steel"]
    canvas.disc(8, 8, 6.6, PALETTE["shadow"][1])    # collar shadow
    canvas.disc(8, 8, 6.0, mid)
    canvas.disc(8, 8, 5.2, light)
    canvas.ring(8, 8, 6.0, 1.0, dark)
    canvas.ring(8, 8, 5.2, 1.0, hi)                 # polished lip
    canvas.ring(8, 8, 3.6, 1.0, d1)                 # machined step
    canvas.disc(8, 8, 1.9, d1)                      # hub
    canvas.disc(8, 8, 1.1, PALETTE["shadow"][1])
    for (dx, dy) in ((-1, 0), (1, 0), (0, -1), (0, 1)):
        canvas.put(8 + dx * 4, 8 + dy * 4, PALETTE["shadow"][0])
    canvas.line(5, 5, 6, 5, hi)                     # highlight where the light lands
    canvas.line(5, 5, 5, 6, hi)
    return canvas


def cogwheel_side() -> Canvas:
    canvas = casing(11)
    dark, d1, mid, light, hi = PALETTE["brass"]
    # seen edge-on: a brass gear has square teeth marching down both edges, with a
    # gap between them, and a plain barrel in the middle
    for y in range(SIZE):
        tooth = (y // 2) % 2 == 0
        if tooth:
            canvas.hline(y, 1, 3, mid)               # left tooth, catching the light
            canvas.hline(y, 11, 14, d1)              # right tooth, in shadow
        else:
            canvas.hline(y, 2, 3, dark)              # gap
            canvas.hline(y, 11, 12, dark)
    canvas.rect(4, 0, 11, 15, mid)
    for x in range(4, 12):
        canvas.vline(x, 0, 15, mix(light, mid, (x - 4) / 7.0 * 0.8))
    canvas.vline(4, 0, 15, hi)
    canvas.vline(11, 0, 15, d1)
    for y in (0, 15):
        canvas.hline(y, 1, 14, hi if y == 0 else dark)
    for y in range(2, 14, 4):
        bolt(canvas, 7, y, "brass")
    return canvas


def cogwheel_end() -> Canvas:
    canvas = casing(13)
    dark, d1, mid, light, hi = PALETTE["brass"]
    # teeth: a serrated outer ring
    for i in range(24):
        angle = i * math.pi / 12.0
        x = 8 + math.cos(angle) * 7.2
        y = 8 + math.sin(angle) * 7.2
        canvas.put(int(x), int(y), light if i % 2 == 0 else mid)
    canvas.disc(8, 8, 6.3, mid)
    canvas.disc(8, 8, 5.4, light)
    canvas.ring(8, 8, 5.9, 1.0, dark)
    canvas.disc(8, 8, 1.9, d1)
    canvas.disc(8, 8, 1.1, dark)
    for i in range(4):
        angle = i * math.pi / 2.0 + math.pi / 4.0
        bolt(canvas, int(8 + math.cos(angle) * 3.4), int(8 + math.sin(angle) * 3.4), "brass")
    canvas.put(6, 5, hi)
    return canvas


def flywheel_side() -> Canvas:
    canvas = casing(17)
    dark, d1, mid, light, hi = PALETTE["steel"]
    # heavy rim top and bottom, spokes down the middle
    for (y0, y1, top) in ((1, 3, True), (12, 14, False)):
        canvas.rect(1, y0, 14, y1, mid)
        canvas.hline(y0, 1, 14, hi if top else light)
        canvas.hline(y1, 1, 14, dark)
    canvas.rect(7, 3, 8, 12, light)
    canvas.vline(9, 3, 12, d1)
    canvas.rect(4, 7, 11, 8, light)                   # cross spoke
    canvas.vline(4, 7, 8, hi)
    canvas.rect(7, 7, 8, 8, PALETTE["brass"][2])      # hub
    canvas.put(7, 7, PALETTE["brass"][4])
    return canvas


def flywheel_end() -> Canvas:
    canvas = casing(19)
    dark, d1, mid, light, hi = PALETTE["steel"]
    canvas.disc(8, 8, 7.2, d1)
    canvas.ring(8, 8, 6.6, 2.0, mid)
    canvas.ring(8, 8, 7.0, 1.0, dark)
    canvas.disc(8, 8, 5.0, PALETTE["casing"][1])
    for i in range(6):                                 # six spokes
        angle = i * math.pi / 3.0
        canvas.line(round(8 + math.cos(angle) * 2.4), round(8 + math.sin(angle) * 2.4),
                    round(8 + math.cos(angle) * 5.6), round(8 + math.sin(angle) * 5.6), light)
    canvas.disc(8, 8, 2.2, mid)
    canvas.disc(8, 8, 1.4, PALETTE["brass"][2])
    canvas.put(7, 6, hi)
    return canvas


def steam_engine_side(lit: bool) -> Canvas:
    canvas = casing(23)
    dark, d1, mid, light, hi = PALETTE["copper"]
    # boiler: a riveted copper tank
    canvas.disc(8, 8, 7.2, d1)
    canvas.rect(2, 1, 13, 14, mid)
    for y in range(1, 15):
        canvas.hline(y, 2, 13, mix(light, mid, (y - 1) / 13.0 * 0.8))
    canvas.vline(2, 1, 14, dark)
    canvas.vline(13, 1, 14, d1)
    canvas.rect(2, 6, 13, 7, PALETTE["brass"][2])       # band
    canvas.hline(6, 2, 13, PALETTE["brass"][3])
    for (x, y) in ((3, 3), (12, 3), (3, 11), (12, 11), (6, 3), (9, 3)):
        bolt(canvas, x, y, "copper")
    # gauge glass
    canvas.disc(10.5, 10.5, 2.0, PALETTE["brass"][1])
    canvas.disc(10.5, 10.5, 1.4, PALETTE["canvas"][4])
    canvas.put(10, 10, PALETTE["red"][2])
    if lit:
        # fire box window, and the light it throws onto the copper
        canvas.rect(3, 9, 7, 12, PALETTE["shadow"][0])
        for y in range(9, 13):
            t = (y - 9) / 3.0
            canvas.hline(y, 4, 6, mix(PALETTE["ember"][3], PALETTE["ember"][1], t))
        canvas.rect(3, 9, 7, 9, PALETTE["brass"][1])
        for y in range(1, 15):
            for x in range(2, 14):
                d = math.hypot(x - 5, y - 11)
                if d < 6.0:
                    canvas.put(x, y, mix(canvas.get(x, y), PALETTE["ember"][2], 0.22 * (1 - d / 6.0)))
        canvas.outline(PALETTE["shadow"][1])
    return canvas


def steam_engine_end() -> Canvas:
    canvas = casing(29)
    dark, d1, mid, light, hi = PALETTE["copper"]
    sdark, sd1, smid, slight, shi = PALETTE["steel"]
    canvas.disc(8, 8, 7.0, smid)                        # iron door ring
    canvas.ring(8, 8, 6.7, 1.0, sdark)
    canvas.disc(8, 8, 5.8, mid)                         # copper door
    canvas.ring(8, 8, 5.4, 1.0, light)
    canvas.rect(4, 6, 11, 7, PALETTE["shadow"][1])      # grate slots
    canvas.rect(4, 9, 11, 10, PALETTE["shadow"][1])
    for y in (6, 7, 9, 10):
        canvas.hline(y, 5, 10, mix(PALETTE["ember"][1], PALETTE["ember"][3], 0.5 if y % 2 else 0.2))
    for i in range(6):
        angle = i * math.pi / 3.0
        bolt(canvas, int(8 + math.cos(angle) * 4.6), int(8 + math.sin(angle) * 4.6), "copper")
    return canvas


def propeller_blades(canvas: Canvas, spinning: bool) -> None:
    dark, d1, mid, light, hi = PALETTE["steel"]
    blade = hi if spinning else light
    for i in range(4):
        angle = i * math.pi / 2.0 + math.pi / 4.0
        x1 = 8 + math.cos(angle) * 6.4
        y1 = 8 + math.sin(angle) * 6.4
        canvas.line(8, 8, int(round(x1)), int(round(y1)), blade)
        # a blade has width: second pass offset across the blade
        canvas.line(8, 8, int(round(x1 - math.sin(angle) * 1.4)),
                    int(round(y1 + math.cos(angle) * 1.4)), mid if spinning else d1)
        if spinning:                                    # motion smear behind each blade
            for off, colour in ((math.pi / 14.0, mid), (math.pi / 7.0, d1)):
                canvas.line(8, 8, int(round(8 + math.cos(angle - off) * 6.2)),
                            int(round(8 + math.sin(angle - off) * 6.2)), colour)
    canvas.disc(8, 8, 2.4, PALETTE["brass"][2])
    canvas.disc(8, 8, 1.6, PALETTE["brass"][3])
    canvas.put(7, 7, PALETTE["brass"][4])


def propeller_front(spinning: bool) -> Canvas:
    canvas = casing(31, rivets=False)
    canvas.ring(8, 8, 7.2, 1.6, PALETTE["casing"][1])   # duct mouth
    canvas.ring(8, 8, 6.4, 1.0, PALETTE["shadow"][0])
    canvas.disc(8, 8, 6.0, PALETTE["shadow"][1])
    if spinning:
        for r, colour in ((5.4, PALETTE["casing"][4]), (3.2, PALETTE["casing"][3])):
            canvas.ring(8, 8, r, 1.0, colour)            # blur arcs
    propeller_blades(canvas, spinning)
    for (x, y) in ((3, 3), (12, 3), (3, 12), (12, 12)):
        bolt(canvas, x, y)
    return canvas


def propeller_side() -> Canvas:
    canvas = casing(37)
    dark, d1, mid, light, hi = PALETTE["steel"]
    # the duct seen edge-on: dark mouth between two steel lips, with a blade tip
    # sticking out above and below it
    canvas.rect(0, 5, 15, 10, PALETTE["shadow"][1])
    canvas.hline(5, 0, 15, PALETTE["shadow"][0])
    canvas.hline(4, 0, 15, mid)
    canvas.hline(3, 0, 15, light)
    canvas.hline(11, 0, 15, mid)
    canvas.hline(12, 0, 15, dark)
    for x in range(0, SIZE, 4):                          # duct bolts
        canvas.put(x + 1, 3, hi)
        canvas.put(x + 2, 12, d1)
    canvas.rect(6, 0, 9, 4, light)                       # blade, above the duct
    canvas.vline(9, 0, 4, d1)
    canvas.rect(6, 11, 9, 15, light)                     # and below it
    canvas.vline(9, 11, 15, d1)
    canvas.rect(7, 6, 8, 9, PALETTE["brass"][2])         # hub
    canvas.put(7, 6, PALETTE["brass"][4])
    return canvas


def propeller_top() -> Canvas:
    canvas = casing(41)
    dark, d1, mid, light, hi = PALETTE["steel"]
    # looking down on the duct: a steel ring, with two blades crossing the opening
    canvas.disc(8, 8, 7.2, PALETTE["shadow"][1])
    canvas.ring(8, 8, 6.6, 1.6, mid)
    canvas.ring(8, 8, 7.2, 1.0, dark)
    canvas.ring(8, 8, 6.0, 1.0, hi)
    canvas.rect(3, 7, 12, 8, light)                      # blade across
    canvas.hline(7, 3, 12, hi)
    canvas.rect(7, 3, 8, 12, mid)                        # and the other one
    canvas.rect(7, 3, 8, 4, light)
    canvas.rect(7, 11, 8, 12, d1)
    canvas.disc(8, 8, 2.0, PALETTE["brass"][2])
    canvas.put(7, 7, PALETTE["brass"][4])
    return canvas


def rotator_side() -> Canvas:
    canvas = casing(43)
    dark, d1, mid, light, hi = PALETTE["brass"]
    canvas.rect(2, 0, 13, 15, mid)
    for x in range(2, 14):
        canvas.vline(x, 0, 15, mix(light, mid, (x - 2) / 11.0 * 0.75))
    canvas.vline(2, 0, 15, dark)
    canvas.vline(13, 0, 15, d1)
    canvas.rect(2, 3, 13, 4, d1)                         # mid band
    canvas.hline(3, 2, 13, light)
    for (x, y) in ((4, 7), (11, 7), (4, 12), (11, 12), (7, 7), (7, 12)):
        bolt(canvas, x, y, "brass")
    canvas.rect(6, 9, 9, 10, PALETTE["shadow"][1])       # sight window
    canvas.put(7, 9, PALETTE["amber"][2])
    return canvas


def rotator_dial(mode: str, on: bool) -> Canvas:
    canvas = casing(47)
    dark, d1, mid, light, hi = PALETTE["brass"]
    canvas.disc(8, 8, 7.4, mid)                      # brass bezel
    canvas.ring(8, 8, 7.0, 1.0, dark)
    canvas.ring(8, 8, 6.4, 1.0, hi)
    canvas.disc(8, 8, 6.0, PALETTE["casing"][4])     # a lit face, not a dark one
    canvas.ring(8, 8, 6.0, 1.0, PALETTE["casing"][1])
    accidental = 24                                        # 15 degree clicks around the dial
    for i in range(accidental):
        angle = i * 2 * math.pi / accidental - math.pi / 2
        r0, r1 = 4.6, 5.8 if i % 6 == 0 else 5.4
        colour = PALETTE["amber"][1] if on and i % 6 == 0 else PALETTE["shadow"][1]
        canvas.line(int(round(8 + math.cos(angle) * r0)), int(round(8 + math.sin(angle) * r0)),
                    int(round(8 + math.cos(angle) * r1)), int(round(8 + math.sin(angle) * r1)),
                    colour)
    # needle: yaw points north, pitch points east, so the two blocks differ at a glance
    if mode == "yaw":
        tip = (8, 2)
    else:
        tip = (14, 8)
    needle = PALETTE["amber"][2] if on else PALETTE["red"][2]
    canvas.line(8, 8, tip[0], tip[1], needle)
    canvas.line(8, 8, tip[0] + (1 if mode == "yaw" else 0), tip[1] + (1 if mode == "pitch" else 0), needle)
    canvas.line(8, 8, 8 + TIP_BACK[mode][0], 8 + TIP_BACK[mode][1], PALETTE["shadow"][1])
    canvas.disc(8, 8, 1.8, mid)
    canvas.disc(8, 8, 1.0, PALETTE["shadow"][1])
    if on:
        canvas.ring(8, 8, 6.6, 1.0, PALETTE["amber"][1])
    return canvas


TIP_BACK = {"yaw": (0, 3), "pitch": (-3, 0)}


def anchor_side() -> Canvas:
    canvas = casing(53)
    dark, d1, mid, light, hi = PALETTE["steel"]
    canvas.rect(6, 0, 9, 15, PALETTE["shadow"][1])
    # three chain links down the middle
    for i in range(3):
        y0 = 1 + i * 5
        canvas.ring(8, y0 + 2, 2.2, 1.0, light)
        canvas.put(7, y0 + 1, hi)
        canvas.put(9, y0 + 3, d1)
        if i < 2:
            canvas.rect(7, y0 + 4, 8, y0 + 5, d1)
    for (x, y) in ((2, 3), (13, 3), (2, 11), (13, 11)):
        bolt(canvas, x, y)
    return canvas


def anchor_top(linked: bool) -> Canvas:
    canvas = casing(59)
    dark, d1, mid, light, hi = PALETTE["steel"]
    plate(canvas, 1, 1, 14, 14, "steel")
    canvas.line(3, 3, 12, 12, d1)                        # cross brace
    canvas.line(12, 3, 3, 12, d1)
    canvas.line(3, 4, 12, 13, mid)
    canvas.line(12, 4, 3, 13, mid)
    canvas.ring(8, 8, 4.4, 1.0, dark)                    # bolted ring
    canvas.ring(8, 8, 4.4, 1.0, mid)
    canvas.disc(8, 8, 1.8, d1)
    canvas.disc(8, 8, 1.0, PALETTE["shadow"][0])
    for i in range(8):                                   # eight bolts around the rim
        angle = i * math.pi / 4.0 + math.pi / 8.0
        bolt(canvas, int(round(8 + math.cos(angle) * 5.6)), int(round(8 + math.sin(angle) * 5.6)))
    if linked:
        for i in range(12):
            angle = i * math.pi / 6.0
            x = int(round(8 + math.cos(angle) * 6.2))
            y = int(round(8 + math.sin(angle) * 6.2))
            canvas.put(x, y, PALETTE["amber"][3])
            canvas.put(8, 8, PALETTE["amber"][2])
        canvas.ring(8, 8, 6.2, 1.0, PALETTE["amber"][1])
    return canvas


def hook_side() -> Canvas:
    canvas = casing(61)
    dark, d1, mid, light, hi = PALETTE["steel"]
    # chain from the top edge down to a hook curling up at the bottom
    canvas.rect(7, 0, 8, 2, light)
    canvas.put(9, 1, d1)
    canvas.ring(8, 4.5, 2.2, 1.0, light)
    canvas.put(7, 3, hi)
    canvas.put(9, 6, d1)
    canvas.rect(7, 7, 8, 11, light)
    canvas.vline(9, 7, 11, d1)
    canvas.line(7, 11, 4, 13, light)
    canvas.line(4, 13, 4, 10, light)
    canvas.line(8, 11, 5, 14, d1)
    canvas.line(5, 14, 5, 11, d1)
    canvas.put(4, 9, hi)
    for (x, y) in ((2, 2), (13, 2), (3, 13)):
        bolt(canvas, x, y)
    return canvas


def hook_top(lit: bool) -> Canvas:
    canvas = casing(67)
    dark, d1, mid, light, hi = PALETTE["steel"]
    plate(canvas, 1, 1, 14, 14, "steel")
    # a ring you could pass a rope through: thick annulus, small hole
    canvas.ring(8, 8, 4.6, 2.4, d1)
    canvas.ring(8, 8, 4.6, 1.4, light if not lit else hi)
    canvas.ring(8, 8, 5.4, 1.0, mid)
    canvas.ring(8, 8, 3.4, 1.0, PALETTE["shadow"][1])
    canvas.disc(8, 8, 2.1, PALETTE["shadow"][0])
    for (x, y) in ((1, 1), (13, 1), (1, 13), (13, 13)):
        bolt(canvas, x, y)
    if lit:
        canvas.ring(8, 8, 6.4, 1.0, PALETTE["amber"][2])
        canvas.ring(8, 8, 3.6, 1.0, PALETTE["amber"][1])
        canvas.disc(8, 8, 2.1, PALETTE["shadow"][0])
    return canvas


def burner_side(lit: bool) -> Canvas:
    """The hot air burner: an iron firebox with a grate and, when lit, a flame."""
    canvas = casing(83)
    cdark, cd1, cmid, clight, chi = PALETTE["casing"]
    sdark, sd1, smid, slight, shi = PALETTE["steel"]
    edark, e1, e2, e3 = PALETTE["ember"]

    plate(canvas, 1, 1, 14, 14, "steel")
    # firebox door: a steel panel with the grate cut into it
    canvas.rect(3, 4, 12, 12, sdark)
    canvas.bevel(3, 4, 12, 12, smid, PALETTE["shadow"][0])
    canvas.hline(3, 3, 12, shi)
    for row in (0, 1, 2, 3):
        y = 6 + row * 2
        if lit and row % 2 == 0:
            canvas.hline(y, 4, 11, e2)
            canvas.hline(y + 1, 5, 10, e3)
        else:
            canvas.hline(y, 4, 11, PALETTE["shadow"][0])
            canvas.hline(y + 1, 4, 11, sd1)
    canvas.vline(3, 4, 12, slight)
    canvas.vline(12, 4, 12, sdark)
    # regulator knob for the volume ceiling, on the right of the door
    canvas.disc(8.0, 2.0, 1.4, cmid)
    canvas.disc(8.0, 2.0, 0.9, PALETTE["brass"][2])
    canvas.put(7, 1, PALETTE["brass"][4])
    if lit:
        # heat haze licking up out of the grate
        canvas.disc(8.0, 10.5, 1.6, e2)
        canvas.put(8, 9, e3)
        canvas.put(7, 11, e1)
        canvas.put(9, 11, e1)
    for (x, y) in ((1, 1), (13, 1), (1, 13), (13, 13)):
        bolt(canvas, x, y)
    return canvas


def burner_top(lit: bool) -> Canvas:
    """The mouth of the burner: a grate you can see the flame through."""
    canvas = casing(89)
    cdark, cd1, cmid, clight, chi = PALETTE["casing"]
    sdark, sd1, smid, slight, shi = PALETTE["steel"]
    edark, e1, e2, e3 = PALETTE["ember"]

    plate(canvas, 1, 1, 14, 14, "steel")
    canvas.rect(2, 2, 13, 13, PALETTE["shadow"][1])
    if lit:
        canvas.rect(3, 3, 12, 12, edark)
        canvas.disc(8.0, 8.0, 4.0, e1)
        canvas.disc(8.0, 8.0, 2.6, e2)
        canvas.disc(8.0, 8.0, 1.2, e3)
    else:
        canvas.rect(3, 3, 12, 12, PALETTE["shadow"][0])
    for i in range(4):                                   # grate bars
        x = 4 + i * 3
        canvas.vline(x, 2, 13, smid if not lit else e3)
        canvas.vline(x + 1, 2, 13, sdark)
    for (x, y) in ((1, 1), (13, 1), (1, 13), (13, 13)):
        bolt(canvas, x, y)
    return canvas


def balloon() -> Canvas:
    canvas = Canvas(PALETTE["canvas"][3])
    d0, d1, mid, light, hi = PALETTE["canvas"]
    cloth(canvas, "canvas")
    # gore panels: a lit edge and a shadowed seam every five columns, which is what
    # makes a balloon read as a curved bag rather than a flat sheet
    for seam in (3, 8, 13):
        for y in range(SIZE):
            canvas.put(seam, y, d1)
            canvas.put(seam - 1, y, light)
            canvas.put(seam + 1, y, shade(canvas.get(seam + 1, y), 0.97))
    for y in range(SIZE):
        for x in range(SIZE):
            # gentle vertical bulge between seams
            phase = (x % 5) / 4.0
            canvas.put(x, y, shade(canvas.get(x, y), 0.93 + 0.12 * math.sin(phase * math.pi)))
    for x in range(SIZE):
        canvas.put(x, 0, hi)
        canvas.put(x, 15, d0)
    canvas.outline(PALETTE["canvas"][0])
    return canvas


def sail() -> Canvas:
    edge, seam, mid, light, hi = PALETTE["canvas"]
    canvas = Canvas(light)
    cloth(canvas)
    for seam_x in (5, 11):
        for y in range(SIZE):
            canvas.put(seam_x, y, seam)
            canvas.put(seam_x - 1, y, shade(canvas.get(seam_x - 1, y), 1.03))
            canvas.put(seam_x + 1, y, shade(canvas.get(seam_x + 1, y), 1.03))
    for x in range(SIZE):
        canvas.put(x, 0, hi)
        canvas.put(x, 1, light if x % 2 == 0 else mid)
        canvas.put(x, 15, edge)
        canvas.put(x, 14, shade(edge, 1.18) if x % 2 == 1 else light)
    for y in range(SIZE):
        canvas.put(0, y, shade(edge, 0.95))
        canvas.put(15, y, shade(edge, 0.95))
    return canvas


def physics_switch_back() -> Canvas:
    """The mounting side of the switch: a blank steel plate with a brass collar.

    The front carries the lever; the back has to read as "the hull bolts on here" at a
    glance, so it is darker, flat and symmetrical, with no mechanism on it.
    """
    casing_dark, casing_d1, casing_mid, casing_light, casing_hi = PALETTE["casing"]
    sdark, sd1, smid, slight, shi = PALETTE["steel"]
    canvas = casing(71, rivets=False)

    plate(canvas, 1, 1, 14, 14, "casing")
    canvas.rect(2, 2, 13, 13, sd1)
    canvas.bevel(2, 2, 13, 13, smid, sdark)

    # Flat recessed face: no lever, no lamp - just the weld ring the hull sits in.
    canvas.rect(4, 4, 11, 11, sdark)
    canvas.bevel(4, 4, 11, 11, shade(sdark, 0.8), smid)
    canvas.rect(6, 6, 9, 9, shade(sdark, 0.85))

    # Brass weld collar around the centre, and the four mounting bolts.
    canvas.ring(7.5, 7.5, 4.6, 1.0, PALETTE["brass"][1])
    canvas.ring(7.5, 7.5, 5.4, 1.0, PALETTE["brass"][0])
    for (x, y) in ((2, 2), (12, 2), (2, 12), (12, 12)):
        bolt(canvas, x, y)

    # Two stiffening ribs, the only asymmetric thing on the back.
    canvas.hline(5, 4, 11, shade(sdark, 1.25))
    canvas.hline(10, 4, 11, shade(sdark, 0.75))
    return canvas


def physics_switch_side() -> Canvas:
    """A plain side of the switch: casing, one seam, four rivets. No lever, no plate."""
    casing_dark, casing_d1, casing_mid, casing_light, casing_hi = PALETTE["casing"]
    sdark, sd1, smid, slight, shi = PALETTE["steel"]
    canvas = casing(71, rivets=True)
    canvas.hline(7, 1, 14, casing_dark)
    canvas.hline(8, 1, 14, casing_light)
    canvas.vline(7, 1, 6, casing_dark)
    canvas.vline(7, 9, 14, casing_mid)
    canvas.rect(2, 2, 3, 3, casing_mid)
    canvas.rect(12, 2, 13, 3, casing_mid)
    return canvas


def physics_switch(on: bool) -> Canvas:
    """A chunky knife switch on a grey face plate: the whole switch of the mod."""
    casing_dark, casing_d1, casing_mid, casing_light, casing_hi = PALETTE["casing"]
    sdark, sd1, smid, slight, shi = PALETTE["steel"]
    face = mix(casing_hi, slight, 0.35)
    canvas = casing(71, rivets=False)

    # raised face plate, lighter than the casing so the mechanism reads at a glance
    plate(canvas, 1, 1, 14, 14, "casing")
    canvas.rect(2, 2, 13, 13, face)
    canvas.bevel(2, 2, 13, 13, mix(face, (255, 255, 255), 0.12), casing_mid)

    # recessed slot the lever slides in
    canvas.rect(5, 3, 9, 12, PALETTE["shadow"][0])
    canvas.rect(6, 4, 8, 11, PALETTE["shadow"][1])
    canvas.vline(5, 3, 12, PALETTE["shadow"][0])
    canvas.vline(9, 3, 12, casing_mid)

    # pivot at the bottom, lever arm, knob at the top (ON) or resting at the bottom
    canvas.disc(7.0, 11.5, 1.6, PALETTE["brass"][1])
    canvas.disc(7.0, 11.5, 1.0, PALETTE["brass"][2])
    knob_y = 3 if on else 9
    canvas.vline(7, knob_y + 3, 10, PALETTE["brass"][1])
    canvas.put(8, knob_y + 3, PALETTE["brass"][0])
    canvas.rect(4, knob_y, 10, knob_y + 3, smid)
    canvas.hline(knob_y, 4, 10, shi)
    canvas.hline(knob_y + 3, 4, 10, sdark)
    canvas.vline(4, knob_y, knob_y + 3, slight)
    canvas.vline(10, knob_y, knob_y + 3, sd1)
    canvas.put(5, knob_y + 1, mix(slight, (255, 255, 255), 0.4))

    # indicator lamp, set into the plate on the right
    canvas.disc(11.6, 6.4, 2.4, PALETTE["shadow"][1])
    canvas.disc(11.6, 6.4, 1.9, PALETTE["led"][1] if on else PALETTE["red"][1])
    canvas.disc(11.6, 6.4, 1.0, PALETTE["led"][2] if on else PALETTE["red"][2])
    if on:
        canvas.disc(11.6, 6.4, 3.2, mix(PALETTE["led"][1], PALETTE["led"][2], 0.35))
        canvas.disc(11.6, 6.4, 1.9, PALETTE["led"][1])
        canvas.disc(11.6, 6.4, 1.0, PALETTE["led"][2])
        canvas.put(11, 5, (240, 255, 246))

    for (x, y) in ((2, 2), (12, 2), (2, 12), (12, 12)):
        bolt(canvas, x, y)
    return canvas


# --------------------------------------------------------------------------- main
def glue_icon() -> "list[list[RGBA | None]]":
    """Item sprite for the hull glue: a squat jar of amber glue with a cork.

    Item sprites are drawn straight into an RGBA grid (no Canvas) because the
    background has to stay transparent.
    """
    grid: list[list[RGBA | None]] = [[None for _ in range(SIZE)] for _ in range(SIZE)]

    outline = (*PALETTE["shadow"][0], 255)
    glass = (*PALETTE["steel"][3], 255)
    glass_dark = (*PALETTE["steel"][1], 255)
    glass_light = (*PALETTE["steel"][4], 255)
    cork = (*PALETTE["wood"][2], 255)
    cork_dark = (*PALETTE["wood"][1], 255)
    glue_mid = (*PALETTE["amber"][1], 255)
    glue_light = (*PALETTE["amber"][2], 255)
    glue_hi = (*PALETTE["amber"][3], 255)

    def put(x: int, y: int, color: RGBA) -> None:
        if 0 <= x < SIZE and 0 <= y < SIZE:
            grid[y][x] = color

    # Cork (top of the neck).
    for x in range(6, 10):
        for y in range(1, 3):
            put(x, y, cork if y == 1 else cork_dark)
    # Neck.
    for x in range(6, 10):
        for y in range(3, 5):
            put(x, y, glass if x in (6, 9) else glue_mid)
    # Body: rounded jar.
    for y in range(5, 15):
        for x in range(3, 13):
            edge = (x in (3, 12)) or (y == 5) or (y == 14)
            if (x in (3, 12)) and (y in (5, 14)):
                continue
            if edge:
                put(x, y, outline if (x == 3 or y == 14) else glass_dark)
            elif y >= 7:
                put(x, y, glue_mid)
            else:
                put(x, y, glass)
    # Glass highlight down the left of the body.
    for y in range(6, 14):
        put(4, y, glass_light)
        put(5, y, glass)
    # Glue surface line and a couple of bubbles.
    for x in range(4, 12):
        put(x, 7, glue_light)
    put(7, 9, glue_hi)
    put(8, 10, glue_hi)
    put(10, 11, glue_light)
    put(6, 12, glue_light)
    # A drip running over the lip of the jar.
    put(9, 5, glue_light)
    put(9, 6, glue_hi)
    return grid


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
    "hot_air_burner_side": lambda: burner_side(False),
    "hot_air_burner_side_lit": lambda: burner_side(True),
    "hot_air_burner_top": lambda: burner_top(False),
    "hot_air_burner_top_lit": lambda: burner_top(True),
    "balloon": balloon,
    "sail": sail,
    "physics_switch_off": lambda: physics_switch(False),
    "physics_switch_side": physics_switch_side,
    "physics_switch_back": physics_switch_back,
    "physics_switch_on": lambda: physics_switch(True),
}


PREVIEW = [
    "physics_switch_off", "physics_switch_on", "physics_switch_back", "physics_switch_side",
    "cogwheel_end", "flywheel_end",
    "steam_engine_side_lit", "propeller_front", "anchor_top_linked", "sail",
    "hot_air_burner_side_lit", "hot_air_burner_top_lit",
]


def write_preview(path: str, scale: int = 8, cols: int = 4) -> None:
    """The README hero image: a grid of the drawn textures, at 8x."""
    rows = (len(PREVIEW) + cols - 1) // cols
    pad = 10
    width = cols * (SIZE * scale + pad) + pad
    height = rows * (SIZE * scale + pad) + pad
    background = (26, 27, 31)
    canvas = [[background] * width for _ in range(height)]
    for index, name in enumerate(PREVIEW):
        maker = TEXTURES[name]
        tile = maker().px
        ox = (index % cols) * (SIZE * scale + pad) + pad
        oy = (index // cols) * (SIZE * scale + pad) + pad
        for y in range(SIZE * scale):
            for x in range(SIZE * scale):
                canvas[oy + y][ox + x] = tile[y // scale][x // scale]
    write_rgb_png(path, width, height,
                  [bytearray(channel for pixel in row for channel in pixel) for row in canvas])


ITEM_TEXTURES = {
    "glue": glue_icon,
}


def main() -> int:
    for name, maker in sorted(TEXTURES.items()):
        write_png(os.path.join(OUT_DIR, name + ".png"), maker())
    for name, maker in sorted(ITEM_TEXTURES.items()):
        write_rgba_png(os.path.join(ITEM_DIR, name + ".png"), maker())
    root = os.path.dirname(OUT_DIR)
    for _ in range(6):                       # textures -> astranautics -> assets -> resources -> main -> src -> repo
        root = os.path.dirname(root)
    write_preview(os.path.join(root, "docs", "images", "block_textures.png"))
    print(f"wrote {len(TEXTURES)} block textures and {len(ITEM_TEXTURES)} item textures")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
