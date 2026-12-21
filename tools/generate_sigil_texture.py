#!/usr/bin/env python3
"""Deterministic 128x128 neutral-grayscale texture generator for sigil_rings.

Paints the compact rebuilt GeckoLib model:
- dark obsidian/slate crystal interiors with 1px pure-white facet edges and a
  1px vertical core slit (only those >= 205 pixels feed GeckoLib bloom),
- mid-dark gyroscopic ring strips with a crisp #F2F2F2 highlight edge,
- bright cardinal diamond nodes and inner rune shards with #686868 cores.

Unused canvas stays fully transparent. Every visible pixel satisfies R == G == B.
"""

from __future__ import annotations

import math
from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parent.parent
OUT_PATH = (ROOT / "src/main/resources/assets/voicesorcery/textures/spells/models/"
            "sigil_rings.png")
SIZE = 128

# Box-UV footprints (uv origin + cube size in model pixels) from the rebuilt
# sigil_rings.geo.json. Box UV width = 2 * (sizeX + sizeZ), height = sizeY + sizeZ.
CRYSTAL_BOXES = [
    ((0, 0), (1.5, 2.6, 1.5)),
    ((10, 0), (3.0, 2.8, 3.0)),
    ((0, 10), (4.2, 6.8, 4.2)),
    ((20, 10), (4.0, 5.6, 4.0)),
    ((26, 0), (3.0, 2.8, 3.0)),
    ((42, 0), (1.5, 2.6, 1.5)),
]
RING_BOXES = [
    ((0, 26), (8.8, 0.65, 0.8)),
    ((0, 32), (0.8, 0.65, 8.8)),
    ((0, 44), (6.1, 0.55, 0.65)),
    ((0, 50), (0.65, 0.55, 6.1)),
]
NODE_BOXES = [
    ((24, 26), (1.5, 0.9, 1.5)),
]
SHARD_BOXES = [
    ((20, 44), (1.0, 3.0, 1.0)),
]

DARK_BASE = 0x45  # within #3A3A3A..#585858
DARK_ALT = 0x3E   # subtle obsidian facet shading
EDGE_WHITE = 0xFF
RING_BASE = 0x6A   # within #5A5A5A..#787878
RING_SHADE = 0x5E  # bottom edge shading
RING_EDGE = 0xF2
NODE_WHITE = 0xF4
NODE_ALT = 0xFF
SHARD_WHITE = 0xF5
CORE_DARK = 0x68


def box_rect(uv, size):
    u, v = uv
    sx, sy, sz = size
    w = max(1, math.ceil(2.0 * (sx + sz) - 1e-6))
    h = max(1, math.ceil(sy + sz - 1e-6))
    return u, v, u + w, v + h  # half-open [x0, x1) x [y0, y1)


def set_px(pixels, x, y, luma):
    if 0 <= x < SIZE and 0 <= y < SIZE:
        g = max(0, min(255, int(luma)))
        pixels[y][x] = (g, g, g, 255)


def fill_rect(pixels, rect, luma):
    x0, y0, x1, y1 = rect
    for y in range(y0, y1):
        for x in range(x0, x1):
            set_px(pixels, x, y, luma)


def stroke_rect(pixels, rect, luma):
    x0, y0, x1, y1 = rect
    for y in range(y0, y1):
        for x in range(x0, x1):
            if x == x0 or x == x1 - 1 or y == y0 or y == y1 - 1:
                set_px(pixels, x, y, luma)


def fill_halo(pixels, rect, luma):
    """1px solid padding so linear box-UV boundary samples never bleed alpha."""
    x0, y0, x1, y1 = rect
    for y in range(y0 - 1, y1 + 1):
        for x in range(x0 - 1, x1 + 1):
            if x0 <= x < x1 and y0 <= y < y1:
                continue
            set_px(pixels, x, y, luma)


def paint_crystal_box(pixels, uv, size):
    rect = box_rect(uv, size)
    x0, y0, x1, y1 = rect
    # Dark faceted slate interior, staying strictly inside #3A..#58.
    fill_rect(pixels, rect, DARK_BASE)
    for y in range(y0 + 1, y1 - 1):
        for x in range(x0 + 1, x1 - 1):
            if (x + y) % 2 == 0:
                set_px(pixels, x, y, DARK_ALT)
    # Razor-sharp 1px bright facet-edge border around the crystal layer footprint.
    stroke_rect(pixels, rect, EDGE_WHITE)
    # Thin 1px bright vertical core slit down the middle of the facet.
    slit_x = x0 + (x1 - x0 - 1) // 2
    for y in range(y0 + 1, y1 - 1):
        set_px(pixels, slit_x, y, EDGE_WHITE)
    # Solid white 1px halo keeps linear edge sampling pure white, not alpha-blended.
    fill_halo(pixels, rect, EDGE_WHITE)


def paint_ring_box(pixels, uv, size):
    x0, y0, x1, y1 = box_rect(uv, size)
    fill_rect(pixels, (x0, y0, x1, y1), RING_BASE)
    # Crisp bright top/outer highlight strip.
    for x in range(x0, x1):
        set_px(pixels, x, y0, RING_EDGE)
    # Slightly darker lower strip for a razor-thin bevel.
    if y1 - y0 >= 2:
        for x in range(x0, x1):
            set_px(pixels, x, y1 - 1, RING_SHADE)
    # Pad top with the highlight strip and edges with ring gray.
    for x in range(x0 - 1, x1 + 1):
        set_px(pixels, x, y0 - 1, RING_EDGE)
        set_px(pixels, x, y1, RING_SHADE)
    for y in range(y0, y1):
        set_px(pixels, x0 - 1, y, RING_BASE)
        set_px(pixels, x1, y, RING_BASE)


def paint_node_box(pixels, uv, size):
    x0, y0, x1, y1 = box_rect(uv, size)
    w = x1 - x0
    h = y1 - y0
    fill_rect(pixels, (x0, y0, x1, y1), NODE_WHITE)
    # Bright corner tips.
    for cx, cy in ((x0, y0), (x1 - 1, y0), (x0, y1 - 1), (x1 - 1, y1 - 1)):
        set_px(pixels, cx, cy, NODE_ALT)
    # Dark center core (#686868) surrounded by bright white node.
    core_w = max(1, w // 3)
    core_h = max(1, h // 3 if h >= 3 else 1)
    cx0 = x0 + (w - core_w) // 2
    cy0 = y0 + (h - core_h) // 2
    fill_rect(pixels, (cx0, cy0, cx0 + core_w, cy0 + core_h), CORE_DARK)
    fill_halo(pixels, (x0, y0, x1, y1), NODE_WHITE)


def paint_shard_box(pixels, uv, size):
    x0, y0, x1, y1 = box_rect(uv, size)
    w = x1 - x0
    h = y1 - y0
    fill_rect(pixels, (x0, y0, x1, y1), SHARD_WHITE)
    stroke_rect(pixels, (x0, y0, x1, y1), NODE_ALT)
    # Dark center core (#686868) on the 4x4 shard face.
    if w >= 3 and h >= 3:
        fill_rect(pixels, (x0 + 1, y0 + 1, x1 - 1, y1 - 1), CORE_DARK)
    else:
        set_px(pixels, x0 + w // 2, y0 + h // 2, CORE_DARK)
    fill_halo(pixels, (x0, y0, x1, y1), NODE_ALT)


def build():
    pixels = [[(0, 0, 0, 0) for _ in range(SIZE)] for _ in range(SIZE)]
    for uv, size in CRYSTAL_BOXES:
        paint_crystal_box(pixels, uv, size)
    for uv, size in RING_BOXES:
        paint_ring_box(pixels, uv, size)
    for uv, size in NODE_BOXES:
        paint_node_box(pixels, uv, size)
    for uv, size in SHARD_BOXES:
        paint_shard_box(pixels, uv, size)
    image = Image.new("RGBA", (SIZE, SIZE), (0, 0, 0, 0))
    image.putdata([pixel for row in pixels for pixel in row])
    return image


def main() -> int:
    OUT_PATH.parent.mkdir(parents=True, exist_ok=True)
    image = build()
    image.save(OUT_PATH, format="PNG", optimize=False)
    print(f"Wrote {OUT_PATH.relative_to(ROOT)} ({SIZE}x{SIZE} RGBA neutral grayscale)")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
