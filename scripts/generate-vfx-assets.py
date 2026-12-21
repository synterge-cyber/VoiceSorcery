#!/usr/bin/env python3
"""Deterministically generate VoiceSorcery's original in-house VFX sprites.

Stdlib only; no external art or network access. Produces power-of-two RGBA
PNGs under src/main/resources/assets/voicesorcery/textures/vfx/:
  - rune_ring.png     128x128 outer rotating rune circle
  - rune_band.png     128x128 inner rotating band
  - glyph_atlas.png   256x128, 4x2 grid of 64x64 effect motif glyphs
  - glow.png           64x64 radial glow / impact flare
  - streak.png         64x64 tapered beam / falling streak sprite
"""
from __future__ import annotations

import math
import struct
import zlib
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "src/main/resources/assets/voicesorcery/textures/vfx"


class Canvas:
    def __init__(self, w: int, h: int) -> None:
        self.w = w
        self.h = h
        self.px = [[(0, 0, 0, 0) for _ in range(w)] for _ in range(h)]

    def blend(self, x: int, y: int, rgba: tuple[int, int, int, int]) -> None:
        if not (0 <= x < self.w and 0 <= y < self.h):
            return
        r, g, b, a = rgba
        if a <= 0:
            return
        dr, dg, db, da = self.px[y][x]
        if a >= 255 or da == 0:
            self.px[y][x] = (r, g, b, max(da, a) if a == 255 else a)
            return
        sa = a / 255.0
        da_f = da / 255.0
        out_a = sa + da_f * (1.0 - sa)
        if out_a <= 0:
            return
        rr = int(round((r * sa + dr * da_f * (1.0 - sa)) / out_a))
        gg = int(round((g * sa + dg * da_f * (1.0 - sa)) / out_a))
        bb = int(round((b * sa + db * da_f * (1.0 - sa)) / out_a))
        self.px[y][x] = (rr, gg, bb, int(round(out_a * 255)))

    def write_png(self, path: Path) -> None:
        raw = bytearray()
        for row in self.px:
            raw.append(0)
            for r, g, b, a in row:
                raw.extend((r & 255, g & 255, b & 255, a & 255))

        def chunk(tag: bytes, data: bytes) -> bytes:
            return (
                struct.pack(">I", len(data))
                + tag
                + data
                + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF)
            )

        ihdr = struct.pack(">IIBBBBB", self.w, self.h, 8, 6, 0, 0, 0)
        png = b"\x89PNG\r\n\x1a\n"
        png += chunk(b"IHDR", ihdr)
        png += chunk(b"IDAT", zlib.compress(bytes(raw), 9))
        png += chunk(b"IEND", b"")
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(png)


def clamp01(v: float) -> float:
    return 0.0 if v < 0.0 else 1.0 if v > 1.0 else v


def seg_dist(px: float, py: float, ax: float, ay: float, bx: float, by: float) -> float:
    dx = bx - ax
    dy = by - ay
    l2 = dx * dx + dy * dy
    if l2 <= 1e-9:
        return math.hypot(px - ax, py - ay)
    t = clamp01(((px - ax) * dx + (py - ay) * dy) / l2)
    return math.hypot(px - (ax + dx * t), py - (ay + dy * t))


def draw_line(c: Canvas, ax: float, ay: float, bx: float, by: float, width: float, alpha: float = 255.0) -> None:
    pad = width + 1.0
    x0 = max(0, int(math.floor(min(ax, bx) - pad)))
    x1 = min(c.w - 1, int(math.ceil(max(ax, bx) + pad)))
    y0 = max(0, int(math.floor(min(ay, by) - pad)))
    y1 = min(c.h - 1, int(math.ceil(max(ay, by) + pad)))
    half = width * 0.5
    for y in range(y0, y1 + 1):
        for x in range(x0, x1 + 1):
            d = seg_dist(x + 0.5, y + 0.5, ax, ay, bx, by)
            if d <= half + 0.75:
                cov = clamp01(half + 0.75 - d)
                c.blend(x, y, (255, 255, 255, int(round(alpha * cov))))


def draw_ring(
    c: Canvas,
    cx: float,
    cy: float,
    r_in: float,
    r_out: float,
    alpha: float = 255.0,
    dash: int = 0,
    dash_sweep: float = 0.0,
) -> None:
    for y in range(c.h):
        for x in range(c.w):
            dx = x + 0.5 - cx
            dy = y + 0.5 - cy
            r = math.hypot(dx, dy)
            if r_in - 0.8 <= r <= r_out + 0.8:
                cov = clamp01(min(r - (r_in - 0.8), (r_out + 0.8) - r))
                if dash > 0:
                    angle = (math.atan2(dy, dx) + math.pi) / (2.0 * math.pi)
                    phase = (angle * dash) % 1.0
                    if dash_sweep > 0 and phase > dash_sweep:
                        continue
                    cov *= clamp01(min(phase / 0.08, (dash_sweep - phase) / 0.08)) if dash_sweep > 0 else 1.0
                c.blend(x, y, (255, 255, 255, int(round(alpha * cov))))


def draw_disc(c: Canvas, cx: float, cy: float, radius: float, alpha: float) -> None:
    for y in range(c.h):
        for x in range(c.w):
            d = math.hypot(x + 0.5 - cx, y + 0.5 - cy)
            if d <= radius + 0.75:
                cov = clamp01(radius + 0.75 - d)
                c.blend(x, y, (255, 255, 255, int(round(alpha * cov))))


def make_rune_ring() -> Canvas:
    c = Canvas(128, 128)
    cx = cy = 64.0
    draw_ring(c, cx, cy, 54.0, 59.0, 240.0)
    draw_ring(c, cx, cy, 49.0, 51.0, 150.0)
    draw_ring(c, cx, cy, 30.0, 31.5, 120.0)
    # Radial ticks and cardinal diamonds.
    for i in range(24):
        a = (math.pi * 2.0 * i) / 24.0
        r0 = 40.0 if i % 2 == 0 else 44.0
        r1 = 49.0
        draw_line(
            c,
            cx + math.cos(a) * r0,
            cy + math.sin(a) * r0,
            cx + math.cos(a) * r1,
            cy + math.sin(a) * r1,
            1.4 if i % 2 == 0 else 1.0,
            210.0,
        )
    for i in range(4):
        a = (math.pi * 2.0 * i) / 4.0 + math.pi / 4.0
        px = cx + math.cos(a) * 42.0
        py = cy + math.sin(a) * 42.0
        for (ox, oy) in ((0, -4), (4, 0), (0, 4), (-4, 0), (0, -4)):
            draw_line(c, px + ox, py + oy, px + (4 if ox == 0 and oy == -4 else 0), py, 1.0, 0.0)
        draw_line(c, px, py - 4, px + 4, py, 1.4, 230.0)
        draw_line(c, px + 4, py, px, py + 4, 1.4, 230.0)
        draw_line(c, px, py + 4, px - 4, py, 1.4, 230.0)
        draw_line(c, px - 4, py, px, py - 4, 1.4, 230.0)
    # Inner rune dashes around the 30px circle.
    draw_ring(c, cx, cy, 32.5, 35.0, 180.0, dash=16, dash_sweep=0.46)
    return c


def make_rune_band() -> Canvas:
    c = Canvas(128, 128)
    cx = cy = 64.0
    draw_ring(c, cx, cy, 50.0, 53.0, 170.0, dash=20, dash_sweep=0.55)
    draw_ring(c, cx, cy, 45.0, 46.2, 110.0)
    draw_ring(c, cx, cy, 38.0, 39.0, 90.0)
    for i in range(10):
        a = (math.pi * 2.0 * i) / 10.0
        px = cx + math.cos(a) * 47.5
        py = cy + math.sin(a) * 47.5
        draw_disc(c, px, py, 2.2, 210.0)
    return c


def make_glow() -> Canvas:
    """Clean pure-white radial RGBA glow with zero-alpha borders and zero seams."""
    c = Canvas(64, 64)
    cx = cy = 31.5
    for y in range(64):
        for x in range(64):
            r = math.hypot(x - cx, y - cy) / 31.0
            if r >= 0.98:
                a = 0
            else:
                t = clamp01(1.0 - r)
                a = int(round(255.0 * (t ** 2.2)))
            # Keep the central 2x2 texels fully opaque so UV (0.5, 0.5)
            # flat fills (Beam emitPixelGroundPool) stay (255, 255, 255, 255).
            if x in (31, 32) and y in (31, 32):
                a = 255
            # Every pixel keeps pure white RGB, including fully transparent
            # border texels, so no burned-in black RGB can ever produce boxes.
            c.px[y][x] = (255, 255, 255, a)
    return c


def make_streak() -> Canvas:
    c = Canvas(64, 64)
    for y in range(64):
        v = abs((y + 0.5) - 32.0) / 32.0
        if v >= 1.0:
            continue
        across = (1.0 - v) ** 2.0
        for x in range(64):
            u = (x + 0.5) / 64.0
            along = math.sin(math.pi * u) ** 0.45
            tip = 1.0 if 0.08 < u < 0.96 else 0.35
            a = clamp01(across * along * tip)
            if a > 0.004:
                c.blend(x, y, (255, 255, 255, int(round(a * 240.0))))
    return c


def draw_glyph(cell: Canvas, motif: int) -> None:
    ox = (motif % 4) * 64.0
    oy = (motif // 4) * 64.0
    cx = ox + 32.0
    cy = oy + 32.0

    def line(ax: float, ay: float, bx: float, by: float, w: float = 2.0, a: float = 240.0) -> None:
        draw_line(cell, ox + ax, oy + ay, ox + bx, oy + by, w, a)

    def ring(ri: float, ro: float, a: float = 220.0, dash: int = 0, sweep: float = 0.0) -> None:
        draw_ring(cell, cx, cy, ri, ro, a, dash, sweep)

    if motif == 0:  # Flame: teardrop + inner spark
        pts = [(32, 9), (24, 27), (21, 39), (26, 51), (32, 55), (38, 51), (43, 39), (40, 27), (32, 9)]
        for i in range(len(pts) - 1):
            line(pts[i][0], pts[i][1], pts[i + 1][0], pts[i + 1][1], 2.2)
        line(32, 27, 28, 41, 2.0)
        line(28, 41, 32, 48, 2.0)
        line(32, 48, 37, 40, 2.0)
        line(37, 40, 32, 27, 2.0)
        line(32, 4, 32, 10, 1.5)
    elif motif == 1:  # Gust: curling wind lines
        for k, r in enumerate((18.0, 12.0, 6.0)):
            pts = []
            for i in range(0, 31):
                t = i / 30.0
                a = -0.5 + t * 1.75 * math.pi + k * 0.7
                rr = r * (1.0 - 0.58 * t)
                pts.append((32 + math.cos(a) * rr, 32 + math.sin(a) * rr))
            for i in range(len(pts) - 1):
                line(pts[i][0], pts[i][1], pts[i + 1][0], pts[i + 1][1], 2.0)
        line(13, 15, 27, 15, 1.6, 180.0)
        line(39, 50, 53, 50, 1.6, 180.0)
    elif motif == 2:  # Snowflake / crystal
        for i in range(6):
            a = math.pi * i / 3.0 + math.pi / 6.0
            ex = 32 + math.cos(a) * 23
            ey = 32 + math.sin(a) * 23
            line(32, 32, ex, ey, 2.1)
            for s in (-1, 1):
                ba = a + s * math.pi / 4.0
                bx = 32 + math.cos(a) * 14
                by = 32 + math.sin(a) * 14
                line(bx, by, bx + math.cos(ba) * 8, by + math.sin(ba) * 8, 1.6)
        ring(4.0, 6.0, 190.0)
    elif motif == 3:  # Lightning bolt
        pts = [(36, 6), (20, 30), (31, 30), (25, 57), (46, 26), (34, 26), (42, 6)]
        for i in range(len(pts) - 1):
            line(pts[i][0], pts[i][1], pts[i + 1][0], pts[i + 1][1], 2.3)
        line(13, 40, 21, 36, 1.4, 170.0)
        line(45, 18, 53, 14, 1.4, 170.0)
    elif motif == 4:  # Rend/razor slashes
        for off in (-10, 0, 10):
            line(16 + off, 50, 42 + off, 14, 2.2)
            line(20 + off, 52, 45 + off, 19, 1.2, 170.0)
        line(12, 13, 27, 13, 1.5, 170.0)
        line(39, 52, 54, 52, 1.5, 170.0)
    elif motif == 5:  # Quake/seismic rings + crack
        for r in (22.0, 15.0, 8.0):
            pts = []
            for i in range(0, 49):
                a = math.pi * 2.0 * i / 48.0
                jitter = 1.8 if (i % 8 in (3, 4)) else 0.0
                pts.append((32 + math.cos(a) * (r + jitter), 32 + math.sin(a) * (r - jitter * 0.5)))
            for i in range(len(pts) - 1):
                line(pts[i][0], pts[i][1], pts[i + 1][0], pts[i + 1][1], 1.8)
        line(32, 10, 27, 26, 1.8)
        line(27, 26, 36, 34, 1.8)
        line(36, 34, 29, 41, 1.8)
        line(29, 41, 35, 55, 1.8)
    elif motif == 6:  # Vortex spiral
        pts = []
        for i in range(0, 61):
            t = i / 60.0
            a = t * math.pi * 3.0
            r = 4.0 + t * 22.0
            pts.append((32 + math.cos(a) * r, 32 + math.sin(a) * r))
        for i in range(len(pts) - 1):
            line(pts[i][0], pts[i][1], pts[i + 1][0], pts[i + 1][1], 2.1)
        ring(23.0, 24.2, 140.0, dash=8, sweep=0.6)
        draw_disc(cell, cx, cy, 2.6, 230.0)
    else:  # Arcane 8-point star + orbit circle
        ring(21.0, 22.5, 150.0)
        for i in range(8):
            a = math.pi * 2.0 * i / 8.0
            r = 23.0 if i % 2 == 0 else 13.0
            px = 32 + math.cos(a) * r
            py = 32 + math.sin(a) * r
            line(32, 32, px, py, 1.8)
        for i in range(8):
            a = math.pi * 2.0 * i / 8.0
            b = math.pi * 2.0 * (i + 2) / 8.0
            line(32 + math.cos(a) * 15, 32 + math.sin(a) * 15,
                 32 + math.cos(b) * 15, 32 + math.sin(b) * 15, 1.3, 180.0)
        draw_disc(cell, cx, cy, 3.0, 230.0)


def make_glyph_atlas() -> Canvas:
    c = Canvas(256, 128)
    for motif in range(8):
        draw_glyph(c, motif)
    return c


def main() -> None:
    OUT.mkdir(parents=True, exist_ok=True)
    make_rune_ring().write_png(OUT / "rune_ring.png")
    make_rune_band().write_png(OUT / "rune_band.png")
    make_glow().write_png(OUT / "glow.png")
    make_streak().write_png(OUT / "streak.png")
    make_glyph_atlas().write_png(OUT / "glyph_atlas.png")
    for name in ("rune_ring.png", "rune_band.png", "glow.png", "streak.png", "glyph_atlas.png"):
        path = OUT / name
        print(f"wrote {path.relative_to(ROOT)} ({path.stat().st_size} bytes)")


if __name__ == "__main__":
    main()
