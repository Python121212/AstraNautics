#!/usr/bin/env python3
"""Generate the 16x16 block textures that are drawn in code (pure Python, no Pillow).

Everything here follows one house style, which is also what the hand-drawn textures in
this mod follow:

  * 16x16, one material per block, 5-7 shades of it, never more than that.
  * light comes from the top-left: top faces are the lightest, bottom faces the darkest,
    and every side has a 1px light edge along its top and a 1px dark edge along its bottom.
  * a 1px outline in a dark version of the material, so the block still reads as a block
    against a busy background.
  * one accent colour only (copper, brass or the indicator LED), used sparingly, so the
    eye finds the working part of the machine.
  * wear is noise, not detail: +/- 4-9 on the channels, never a texture of its own.

Writes:
  textures/block/physics_switch_off.png         switch, OFF
  textures/block/physics_switch_on.png          switch, ON
  textures/block/sail.png                       sail canvas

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
Canvas = list[list[Color]]


# --------------------------------------------------------------------------- png
def write_png(path: str, canvas: Canvas) -> None:
    raw = b"".join(
        b"\x00" + b"".join(struct.pack("4B", r, g, b, 255) for (r, g, b) in row)
        for row in canvas
    )

    def chunk(tag: bytes, data: bytes) -> bytes:
        return (struct.pack(">I", len(data)) + tag + data
                + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF))

    png = (
        b"\x89PNG\r\n\x1a\n"
        + chunk(b"IHDR", struct.pack(">IIBBBBB", SIZE, SIZE, 8, 6, 0, 0, 0))
        + chunk(b"IDAT", zlib.compress(raw, 9))
        + chunk(b"IEND", b"")
    )
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "wb") as handle:
        handle.write(png)


# ------------------------------------------------------------------------ helpers
def clamp(value: float) -> int:
    return max(0, min(255, int(round(value))))


def mix(a: Color, b: Color, t: float) -> Color:
    t = max(0.0, min(1.0, t))
    return (clamp(a[0] + (b[0] - a[0]) * t),
            clamp(a[1] + (b[1] - a[1]) * t),
            clamp(a[2] + (b[2] - a[2]) * t))


def blank(color: Color) -> Canvas:
    return [[color for _ in range(SIZE)] for _ in range(SIZE)]


def put(canvas: Canvas, x: int, y: int, color: Color) -> None:
    if 0 <= x < SIZE and 0 <= y < SIZE:
        canvas[y][x] = color


def rect(canvas: Canvas, x0: int, y0: int, x1: int, y1: int, color: Color) -> None:
    for y in range(y0, y1 + 1):
        for x in range(x0, x1 + 1):
            put(canvas, x, y, color)


def frame(canvas: Canvas, color: Color, inset: int = 0) -> None:
    rect(canvas, inset, inset, SIZE - 1 - inset, inset, color)
    rect(canvas, inset, SIZE - 1 - inset, SIZE - 1 - inset, SIZE - 1 - inset, color)
    rect(canvas, inset, inset, inset, SIZE - 1 - inset, color)
    rect(canvas, SIZE - 1 - inset, inset, SIZE - 1 - inset, SIZE - 1 - inset, color)


def disc(canvas: Canvas, cx: float, cy: float, radius: float, color: Color, blend: float = 1.0) -> None:
    for y in range(SIZE):
        for x in range(SIZE):
            if math.hypot(x + 0.5 - cx, y + 0.5 - cy) <= radius:
                canvas[y][x] = mix(canvas[y][x], color, blend)


def ring(canvas: Canvas, cx: float, cy: float, radius: float, width: float,
         color: Color, blend: float = 1.0) -> None:
    for y in range(SIZE):
        for x in range(SIZE):
            distance = math.hypot(x + 0.5 - cx, y + 0.5 - cy)
            if abs(distance - radius) <= width * 0.5:
                canvas[y][x] = mix(canvas[y][x], color, blend)


def rivets(canvas: Canvas, color: Color, light: Color) -> None:
    for (x, y) in ((2, 2), (13, 2), (2, 13), (13, 13)):
        canvas[y][x] = color
        canvas[y][x + (1 if x < 8 else -1)] = mix(color, light, 0.35)


def noise(canvas: Canvas, seed: int, strength: float) -> None:
    for y in range(SIZE):
        for x in range(SIZE):
            value = ((x * 31 + y * 17 + seed * 13) % 13) / 13.0
            edge = 1.0 - value * strength
            r, g, b = canvas[y][x]
            canvas[y][x] = (clamp(r * edge), clamp(g * edge), clamp(b * edge))


# ------------------------------------------------------------------------ switch
def switch(on: bool) -> Canvas:
    plate = (66, 70, 78)
    plate_dark = (38, 40, 46)
    plate_light = (104, 110, 120)
    metal = (166, 172, 184)
    led_off = (108, 32, 32)
    led_on = (96, 255, 148)
    led_glow = (206, 255, 226)

    canvas = blank(plate)
    for y in range(SIZE):
        for x in range(SIZE):
            brushed = ((x * 7 + y * 3) % 9) / 9.0
            canvas[y][x] = mix(plate, plate_light, 0.12 + 0.18 * brushed)

    noise(canvas, 3, 0.16)

    frame(canvas, (22, 24, 28))
    frame(canvas, plate_dark, 1)
    rect(canvas, 2, 2, SIZE - 3, SIZE - 3, plate)
    frame(canvas, plate_light, 2)

    # recessed switch channel
    rect(canvas, 4, 3, 6, 12, plate_dark)
    rect(canvas, 5, 3, 5, 12, (18, 18, 22))
    rect(canvas, 3, 3, 3, 12, plate_light)

    # lever knob (top = ON, bottom = OFF)
    knob_y = 4 if on else 11
    rect(canvas, 4, knob_y - 1, 6, knob_y + 1, metal)
    put(canvas, 4, knob_y - 1, mix(metal, (255, 255, 255), 0.4))
    put(canvas, 6, knob_y + 1, mix(metal, (60, 62, 70), 0.5))

    # indicator lamp
    disc(canvas, 11.5, 8.0, 2.6, plate_dark, 0.8)
    disc(canvas, 11.5, 8.0, 2.1, led_on if on else led_off, 0.95)
    disc(canvas, 11.5, 8.0, 1.1, led_glow if on else mix(led_off, (255, 180, 180), 0.35), 0.85)
    if on:
        disc(canvas, 11.5, 8.0, 3.6, led_glow, 0.16)

    # tiny label notch under the lamp
    rect(canvas, 10, 12, 13, 12, mix(plate_dark, (0, 0, 0), 0.3))

    return canvas


# ------------------------------------------------------------------------- palette
# One material = one column of shades (darkest to lightest). Textures pick from these
# instead of inventing colours per block, which is what keeps 30 blocks looking like one
# mod. Copper/brass accents are deliberately the only warm colours in the set.
PALETTE: dict[str, tuple[Color, ...]] = {
    "iron_dark": ((30, 32, 37), (54, 58, 66), (78, 83, 92), (104, 110, 120), (140, 146, 158)),
    "canvas": ((150, 144, 122), (176, 168, 144), (204, 197, 174), (216, 210, 190), (236, 231, 214)),
    "sail_red": ((120, 34, 34), (160, 48, 44), (196, 66, 56)),
    "rope": ((104, 88, 60), (132, 112, 78), (158, 136, 96)),
    "copper": ((96, 54, 30), (140, 82, 46), (176, 108, 62), (206, 138, 84)),
}


def shade(color: Color, factor: float) -> Color:
    return (clamp(color[0] * factor), clamp(color[1] * factor), clamp(color[2] * factor))


def weave(canvas: Canvas, base: Color, seed: int) -> None:
    """Plain-weave cloth: alternating over/under threads, plus a little slack."""
    for y in range(SIZE):
        for x in range(SIZE):
            over = (x + y) % 4 < 2
            grain = 1.0 if over else 0.93
            slack = (((x * 13 + y * 7 + seed) % 5) - 2) * 0.012
            canvas[y][x] = shade(base, grain + slack)


def sail() -> Canvas:
    """Cream canvas: horizontal weave, two stitched seams, light top edge, dark hem."""
    edge, seam, mid, light, hi = PALETTE["canvas"]
    canvas = blank(light)

    # plain weave: every other row is a darker thread, with a little slack in it
    for y in range(SIZE):
        for x in range(SIZE):
            slack = (((x * 29 + y * 11) % 7) - 3) * 0.006
            canvas[y][x] = shade(mid if y % 2 == 0 else light, 1.0 + slack)

    # seams: one shadowed thread each, with the cloth bulging slightly either side of it
    for seam_x in (5, 11):
        for y in range(SIZE):
            canvas[y][seam_x] = seam
            canvas[y][seam_x - 1] = shade(canvas[y][seam_x - 1], 1.03)
            canvas[y][seam_x + 1] = shade(canvas[y][seam_x + 1], 1.03)

    # lit top edge, and a hem along the bottom with stitches every other pixel
    for x in range(SIZE):
        canvas[0][x] = hi
        canvas[1][x] = light if x % 2 == 0 else mid
        canvas[15][x] = edge
        canvas[14][x] = shade(edge, 1.18) if x % 2 == 1 else light

    # dark 1px outline down the left and right, so it still reads as a block
    for y in range(SIZE):
        canvas[y][0] = shade(edge, 0.95)
        canvas[y][15] = shade(edge, 0.95)
    return canvas


def main() -> int:
    write_png(os.path.join(OUT_DIR, "physics_switch_off.png"), switch(on=False))
    write_png(os.path.join(OUT_DIR, "physics_switch_on.png"), switch(on=True))
    write_png(os.path.join(OUT_DIR, "sail.png"), sail())
    print(f"wrote 3 textures to {os.path.relpath(OUT_DIR)}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
