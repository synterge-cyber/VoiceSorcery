#!/usr/bin/env python3
"""Deterministic pixel-art VFX mask generator (VoiceSorcery Phase R1).

Generates the 17 grayscale 128x128 effect/shape masks described in
docs/vfx_spec.md (Mask Contract), the 3 crisp pixel-art Sigil ground decals,
and the 4 Phase R1 pixel-art VFX assets (3 eight-frame 4x2 flipbook sheets
plus the clamped octagonal pixel shockwave ring). Effect masks are authored
on a crisp 32x32 logical grid and upscaled 4x with Image.NEAREST in 4-5
discrete luminance levels (0/90/165/220/255) with 80-85% pure black negative
space and only crisp, thin, well-spaced 1-2px streaks/dashes, zero blur and
zero anti-aliasing.

Also writes alpha-bearing RGBA copies under masks/alpha/ for shaderpacks that
ignore vertex alpha. Every pixel with luminance < 90 becomes fully
transparent white (255, 255, 255, 0). Effect masks keep surviving streak
pixels pre-tinted from the Effect JSON profile (midColor for 90/165,
coreColor for 220/255) at alpha 0.85 (~217); shared shape masks and flipbook
sheets stay white-RGB with alpha = mask luminance (cutoff at < 90). Those
copies let vanilla entity translucency fade by texture alpha while Iris shows
sparse tinted pixel dashes instead of a solid white/brown slab.

Offline and deterministic: fixed seeds, no network, no external art.
Verifies periodicity, borders, pixel-art palettes, flipbook cell borders,
PNG format, and writes a labeled 2x2 tiled preview grid. Exits non-zero if
any validation check fails.
"""

from __future__ import annotations

import io
import json
import os
import struct
import sys
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parent.parent
MASK_DIR = ROOT / "src/main/resources/assets/voicesorcery/textures/spells/masks"
ALPHA_MASK_DIR = MASK_DIR / "alpha"
PREVIEW_PATH = ROOT / "tools/out/vfx_mask_preview.png"

N = 128

# ---------------------------------------------------------------------------
# Deterministic periodic noise primitives
# ---------------------------------------------------------------------------


def _fade(t: np.ndarray) -> np.ndarray:
    return t * t * t * (t * (t * 6.0 - 15.0) + 10.0)


def smoothstep(edge0, edge1, x):
    t = np.clip((x - edge0) / (edge1 - edge0), 0.0, 1.0)
    return t * t * (3.0 - 2.0 * t)


def contrast(x, lo=0.0, hi=1.0):
    return np.clip((x - lo) / (hi - lo), 0.0, 1.0)


def lattice_noise(x, y, fx: int, fy: int, seed: int) -> np.ndarray:
    """Periodic value noise on the unit torus, exact for arbitrary x, y."""
    rng = np.random.default_rng(seed)
    grid = rng.random((fy, fx))
    X = x * fx
    Y = y * fy
    xi = np.floor(X).astype(np.int64)
    yi = np.floor(Y).astype(np.int64)
    tx = _fade(X - xi)
    ty = _fade(Y - yi)
    x0 = np.mod(xi, fx)
    y0 = np.mod(yi, fy)
    x1 = np.mod(x0 + 1, fx)
    y1 = np.mod(y0 + 1, fy)
    n00 = grid[y0, x0]
    n10 = grid[y0, x1]
    n01 = grid[y1, x0]
    n11 = grid[y1, x1]
    nx0 = n00 + (n10 - n00) * tx
    nx1 = n01 + (n11 - n01) * tx
    return nx0 + (nx1 - nx0) * ty


def fbm(x, y, fx: int, fy: int, seed: int, octaves: int = 4,
        persistence: float = 0.5, lacunarity: int = 2) -> np.ndarray:
    total = np.zeros_like(np.asarray(x, dtype=np.float64))
    amp = 1.0
    norm = 0.0
    for o in range(octaves):
        f = lacunarity ** o
        total += amp * lattice_noise(x, y, fx * f, fy * f, seed + 101 * o)
        norm += amp
        amp *= persistence
    return total / norm


def ridged(x, y, fx: int, fy: int, seed: int, octaves: int = 4,
           persistence: float = 0.5) -> np.ndarray:
    total = np.zeros_like(np.asarray(x, dtype=np.float64))
    amp = 1.0
    norm = 0.0
    for o in range(octaves):
        f = 2 ** o
        n = lattice_noise(x, y, fx * f, fy * f, seed + 131 * o)
        total += amp * (1.0 - np.abs(2.0 * n - 1.0))
        norm += amp
        amp *= persistence
    return total / norm


def voronoi(x, y, cells: int, seed: int, jitter: float = 0.85):
    """Periodic Worley/Voronoi: returns (F1, F2, nearest cell value)."""
    rng = np.random.default_rng(seed)
    px = 0.5 + (rng.random((cells, cells)) - 0.5) * jitter
    py = 0.5 + (rng.random((cells, cells)) - 0.5) * jitter
    cval = rng.random((cells, cells))

    X = x * cells
    Y = y * cells
    ix = np.floor(X).astype(np.int64)
    iy = np.floor(Y).astype(np.int64)

    f1 = np.full(X.shape, 1e9, dtype=np.float64)
    f2 = np.full(X.shape, 1e9, dtype=np.float64)
    cv = np.zeros(X.shape, dtype=np.float64)

    for dj in (-1, 0, 1):
        for di in (-1, 0, 1):
            cx = ix + di
            cy = iy + dj
            wx = np.mod(cx, cells)
            wy = np.mod(cy, cells)
            qx = cx + px[wy, wx]
            qy = cy + py[wy, wx]
            d = np.hypot(X - qx, Y - qy)
            nearest = d < f1
            # demote previous nearest to second nearest
            f2 = np.where(nearest, f1, np.minimum(f2, d))
            cv = np.where(nearest, cval[wy, wx], cv)
            f1 = np.where(nearest, d, f1)
    return f1, f2, cv


# ---------------------------------------------------------------------------
# Pixel-art voxel VFX masks (Phase R1 / R3 sparse rewrite)
#
# All Effect masks are authored on a crisp 32x32 logical pixel grid and
# upscaled 4x with Image.NEAREST (zero blur, zero anti-aliasing) using a
# strict 5-level luminance palette: 0 / 90 / 165 / 220 / 255.  Primary masks
# keep ~80-85% pure black negative space and carve bold, continuous horizontal
# 1-2px-tall dashes (4-12px long) in 4-5 cleanly spaced lanes: the beam maps
# mask x along the beam length and mask y across its width, so these read as
# crisp parallel pixel-energy streaks with zero 1x1 confetti dust.
# ---------------------------------------------------------------------------

GRID = 32
EFFECT_LEVELS = (0, 90, 165, 220, 255)
SHEET_PALETTE = (0, 115, 165, 195, 255)
EFFECT_MASK_NAMES = frozenset({
    "ember_mask.png", "gale_mask.png", "rime_mask.png", "shock_mask.png",
    "rend_mask.png", "quake_mask.png", "vortex_mask.png",
    "ember_secondary.png", "gale_secondary.png", "rime_secondary.png",
    "shock_secondary.png", "rend_secondary.png", "quake_secondary.png",
    "vortex_secondary.png",
})
EFFECT_MASK_FILE_TO_ID = {
    f"{effect}{suffix}.png": effect
    for effect in ("ember", "gale", "rime", "shock", "rend", "quake", "vortex")
    for suffix in ("_mask", "_secondary")
}
PIXEL_SHAPE_NAMES = frozenset({"beam_gradient.png", "ring_mask.png", "slash_mask.png"})

# Sparse raster target: 1024 cells -> ~165-178 lit cells = ~82.6-83.9% black.
_SPARSE_TARGET_CELLS = 166
IRIS_MASK_LUMINANCE_CUTOFF = 90
IRIS_MASK_STREAK_ALPHA = 217  # round(255 * 0.85)


def _new_grid(n: int = GRID) -> np.ndarray:
    return np.zeros((n, n), dtype=np.uint8)


def _grid_put(g: np.ndarray, x: int, y: int, value: int, wrap: bool = True) -> None:
    x = int(round(x))
    y = int(round(y))
    n = g.shape[0]
    if wrap:
        x %= n
        y %= n
    elif not (0 <= x < n and 0 <= y < n):
        return
    if value > g[y, x]:
        g[y, x] = int(value)


def _grid_set(g: np.ndarray, x: int, y: int, value: int, wrap: bool = True) -> None:
    x = int(round(x))
    y = int(round(y))
    n = g.shape[0]
    if wrap:
        x %= n
        y %= n
    elif not (0 <= x < n and 0 <= y < n):
        return
    g[y, x] = int(value)


def _grid_line(g: np.ndarray, x0: int, y0: int, x1: int, y1: int,
               value: int, width: int = 1, wrap: bool = True) -> None:
    points = _bresenham_points(int(x0), int(y0), int(x1), int(y1))
    if width <= 1:
        offsets = ((0, 0),)
    elif width == 2:
        offsets = ((0, 0), (1, 0))
    elif width == 3:
        offsets = ((0, 0), (1, 0), (0, 1), (1, 1))
    else:
        r = width // 2
        offsets = tuple(
            (ox, oy)
            for oy in range(-r, r + 1)
            for ox in range(-r, r + 1)
            if abs(ox) + abs(oy) <= r + 1
        )
    for px, py in points:
        for ox, oy in offsets:
            _grid_put(g, px + ox, py + oy, value, wrap)


def _grid_square(g: np.ndarray, x: int, y: int, w: int, h: int,
                 value: int, wrap: bool = True, skip_corners: bool = False) -> None:
    for oy in range(h):
        for ox in range(w):
            if skip_corners and ox in (0, w - 1) and oy in (0, h - 1):
                continue
            _grid_put(g, x + ox, y + oy, value, wrap)


def _upscale_nearest(grid: np.ndarray, factor: int) -> np.ndarray:
    """Upscales a crisp logical pixel grid with PIL's nearest-neighbour filter."""
    h, w = grid.shape
    img = Image.fromarray(np.asarray(grid, dtype=np.uint8), mode="L")
    return np.asarray(img.resize((w * factor, h * factor), Image.NEAREST),
                      dtype=np.uint8).copy()


# ---------------------------------------------------------------------------
# Sparse pixel-dash primitives (32x32 logical grids, XY periodic)
# ---------------------------------------------------------------------------


def _free_spot(g: np.ndarray, rng, avoid_center: bool = False):
    for _ in range(16):
        x = int(rng.integers(0, GRID))
        y = int(rng.integers(0, GRID))
        if avoid_center and np.hypot(x - 15.5, y - 15.5) < 3.0:
            continue
        if g[y, x] == 0:
            return x, y
    return int(rng.integers(0, GRID)), int(rng.integers(0, GRID))


def _merge_wrapped_seam(g: np.ndarray) -> None:
    """Keeps the outer texel ring periodic: first/last logical line identical."""
    g[:, -1] = g[:, 0]
    g[-1, :] = g[0, :]


def _ensure_levels(g: np.ndarray) -> None:
    """Guarantees the strict 4-level nonzero pixel-art palette is represented."""
    present = {int(v) for v in np.unique(g) if int(v) != 0}
    nz = np.argwhere(g > 0)
    if len(nz) == 0:
        return
    for i, lv in enumerate((90, 165, 220, 255)):
        if lv not in present:
            y, x = nz[(i * 11) % len(nz)]
            if lv == 255 or g[y, x] < lv:
                g[int(y), int(x)] = lv
            else:
                _grid_set(g, int(x) + 1, int(y), lv)


def _sparse_fill(seed: int, target: int, painter) -> np.ndarray:
    rng = np.random.default_rng(seed)
    g = _new_grid()
    attempts = 0
    while int(np.count_nonzero(g)) < target and attempts < 6000:
        attempts += 1
        painter(g, rng)
    if attempts >= 6000 and int(np.count_nonzero(g)) < target:
        raise RuntimeError(f"sparse painter {painter.__name__} failed to reach {target}")
    _ensure_levels(g)
    _merge_wrapped_seam(g)
    return g


def _paint_spark_fleck(g: np.ndarray, rng) -> None:
    """1-2px isolated cinder / spark fleck, never a filled sheet."""
    x, y = _free_spot(g, rng)
    roll = rng.random()
    if roll < 0.40:
        # 2px vertical dash with a dim 1px tail.
        _grid_put(g, x, y, 255 if rng.random() < 0.55 else 220)
        _grid_put(g, x, y - 1, 165 if rng.random() < 0.5 else 220)
        if rng.random() < 0.4:
            _grid_put(g, x, y - 2, 90)
    elif roll < 0.75:
        # 2px diagonal ember fleck.
        dx = 1 if rng.random() < 0.5 else -1
        _grid_put(g, x, y, 220 if rng.random() < 0.6 else 255)
        _grid_put(g, x + dx, y - 1, 165)
        if rng.random() < 0.3:
            _grid_put(g, x + dx * 2, y - 2, 90)
    else:
        # Single crisp pixel (plus optional 90-level spark halo).
        _grid_put(g, x, y, int(rng.choice([90, 165, 220, 255])))
        if rng.random() < 0.35:
            _grid_put(g, x + 1, y, 90)


def _horizontal_lane_mask(seed: int, lanes, thickness: int = 2,
                          target: int = _SPARSE_TARGET_CELLS) -> np.ndarray:
    """Paints bold continuous horizontal 1-2px-tall dashes in spaced lanes.

    Lanes sit cleanly inside the 32x32 logical grid with a 2-4px gap between
    dashes and a clean black border (cols 0/31, rows 0/31 stay zero) so the
    texture tiles seamlessly along the beam. Each dash spans 4-12 logical px
    (16-48 authored texels) with a bright head fading to a dim tail; there are
    never isolated 1x1 specks.
    """
    rng = np.random.default_rng(seed)
    g = _new_grid()
    lane_rows = [int(y) for y in lanes]
    cursors = {y: 1 for y in lane_rows}
    active = list(lane_rows)
    max_x = GRID - 2  # last lit column <= 30 (cols 0/31 stay pure black)
    tail_level = {255: 220, 220: 165, 165: 90, 90: 90}
    while int(np.count_nonzero(g)) < target and active:
        progressed = False
        for y in list(active):
            lit = int(np.count_nonzero(g))
            if lit >= target:
                break
            x = cursors[y]
            max_len = max_x - x + 1
            if max_len < 4:
                active.remove(y)
                continue
            remaining = target - lit
            max_for_target = max(4, (remaining + thickness - 1) // thickness)
            max_dash = min(12, max_len, max_for_target)
            if max_dash < 4:
                active.remove(y)
                continue
            length = int(rng.integers(4, max_dash + 1))
            for t in range(length):
                if t == 0:
                    lv = 255
                elif t < length - 2:
                    lv = 220
                elif t == length - 2:
                    lv = 165
                else:
                    lv = 90
                _grid_put(g, x + t, y, lv)
                if thickness >= 2:
                    _grid_put(g, x + t, y + 1, tail_level[lv])
                if thickness >= 3:
                    _grid_put(g, x + t, y + 2, tail_level[tail_level[lv]])
            progressed = True
            gap = int(rng.integers(2, 5))
            cursors[y] = x + length + gap
            if max_x - cursors[y] + 1 < 4:
                active.remove(y)
        if not progressed:
            break
    if int(np.count_nonzero(g)) < target:
        raise RuntimeError(
            f"horizontal lane mask seed={seed} failed to reach {target}")
    _ensure_levels(g)
    _merge_wrapped_seam(g)
    return g


def _ember_grid() -> np.ndarray:
    # 4 steady horizontal ember lanes, thick 2px cores.
    return _horizontal_lane_mask(1101, (3, 10, 17, 24), thickness=2)


def _ember_secondary_grid() -> np.ndarray:
    return _sparse_fill(2101, _SPARSE_TARGET_CELLS, _paint_spark_fleck)


def _gale_grid() -> np.ndarray:
    # 5 crisp horizontal wind-stream lanes.
    return _horizontal_lane_mask(1201, (2, 8, 14, 20, 26), thickness=2)


def _gale_secondary_grid() -> np.ndarray:
    def painter(g, rng):
        x, y = _free_spot(g, rng)
        length = int(rng.integers(2, 5))
        direction = 1 if rng.random() < 0.5 else -1
        for t in range(length):
            lv = 220 if t == 0 else (165 if t < length - 1 else 90)
            _grid_put(g, x + t, y + (direction if t >= length // 2 else 0), lv)
        if rng.random() < 0.35:
            _paint_spark_fleck(g, rng)

    return _sparse_fill(2201, _SPARSE_TARGET_CELLS, painter)


def _rime_grid() -> np.ndarray:
    # 4 crisp horizontal ice-shard lanes.
    return _horizontal_lane_mask(1301, (4, 11, 18, 25), thickness=2)


def _rime_secondary_grid() -> np.ndarray:
    def painter(g, rng):
        x, y = _free_spot(g, rng)
        roll = rng.random()
        if roll < 0.45:
            # 1px micro-frost cross.
            _grid_put(g, x, y, 255 if rng.random() < 0.5 else 220)
            for ox, oy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                if rng.random() < 0.65:
                    _grid_put(g, x + ox, y + oy, 165 if (ox == 0) else 90)
            if rng.random() < 0.3:
                _grid_put(g, x + 1, y + 1, 90)
        else:
            _paint_spark_fleck(g, rng)

    return _sparse_fill(2301, _SPARSE_TARGET_CELLS, painter)


def _shock_grid() -> np.ndarray:
    # 5 crisp horizontal lightning lanes.
    return _horizontal_lane_mask(1401, (3, 9, 15, 21, 27), thickness=2)


def _shock_secondary_grid() -> np.ndarray:
    def painter(g, rng):
        x, y = _free_spot(g, rng)
        if rng.random() < 0.55:
            # 1-2px electric zigzag fleck.
            _grid_put(g, x, y, 255 if rng.random() < 0.4 else 220)
            _grid_put(g, x + 1, y + 1, 165)
            if rng.random() < 0.45:
                _grid_put(g, x, y + 2, 90)
        else:
            _paint_spark_fleck(g, rng)

    return _sparse_fill(2401, _SPARSE_TARGET_CELLS, painter)


def _rend_grid() -> np.ndarray:
    # 4 razor-flat horizontal cut lanes.
    return _horizontal_lane_mask(1501, (5, 12, 19, 26), thickness=2)


def _rend_secondary_grid() -> np.ndarray:
    def painter(g, rng):
        x, y = _free_spot(g, rng)
        slope = 1 if rng.random() < 0.5 else -1
        length = int(rng.integers(1, 4))
        for t in range(length):
            lv = 220 if t == 0 and rng.random() < 0.6 else (165 if t == 0 else 90)
            _grid_put(g, x + t, y + slope * t, lv)
        if rng.random() < 0.25:
            _paint_spark_fleck(g, rng)

    return _sparse_fill(2501, _SPARSE_TARGET_CELLS, painter)


def _quake_grid() -> np.ndarray:
    # 5 heavy horizontal fault-line lanes.
    return _horizontal_lane_mask(1601, (2, 9, 16, 23, 29), thickness=2)


def _quake_secondary_grid() -> np.ndarray:
    def painter(g, rng):
        x, y = _free_spot(g, rng)
        if rng.random() < 0.5:
            # 2px horizontal rubble chip.
            _grid_put(g, x, y, 220 if rng.random() < 0.5 else 255)
            _grid_put(g, x + 1, y, 165 if rng.random() < 0.5 else 90)
        else:
            _paint_spark_fleck(g, rng)

    return _sparse_fill(2601, _SPARSE_TARGET_CELLS, painter)


def _vortex_grid() -> np.ndarray:
    # 5 crisp horizontal vortex-shear lanes.
    return _horizontal_lane_mask(1701, (4, 10, 16, 22, 28), thickness=2)


def _vortex_secondary_grid() -> np.ndarray:
    def painter(g, rng):
        radius = rng.uniform(3.0, 13.0)
        theta = rng.uniform(0.0, 2.0 * np.pi)
        cx = int(round(15.5 + radius * np.cos(theta)))
        cy = int(round(15.5 + radius * np.sin(theta)))
        if np.hypot(cx - 15.5, cy - 15.5) < 2.2:
            return
        lv = int(rng.choice([90, 165, 220, 255], p=[0.22, 0.32, 0.28, 0.18]))
        _grid_put(g, cx, cy, lv)
        if rng.random() < 0.35:
            nx = int(round(15.5 + (radius + 0.9) * np.cos(theta + 0.35)))
            ny = int(round(15.5 + (radius + 0.9) * np.sin(theta + 0.35)))
            _grid_put(g, nx, ny, 90 if lv <= 165 else 165)

    return _sparse_fill(2701, _SPARSE_TARGET_CELLS, painter)


# ---------------------------------------------------------------------------
# Shared pixel-art shape masks
# ---------------------------------------------------------------------------


def _beam_grid() -> np.ndarray:
    cols = np.zeros(GRID, dtype=np.uint8)
    for i in range(GRID):
        d = abs(i - 15.5)
        if d <= 1.5:
            lv = 255
        elif d <= 3.5:
            lv = 220
        elif d <= 4.5:
            lv = 165
        elif d <= 6.5:
            lv = 90
        else:
            lv = 0
        cols[i] = lv
    return np.tile(cols[None, :], (GRID, 1))


def _ring_grid() -> np.ndarray:
    g = _new_grid()
    c = 15.5
    ys, xs = np.mgrid[0:GRID, 0:GRID]
    dx = xs - c
    dy = ys - c
    r = np.hypot(dx, dy)
    g[(r >= 9.6) & (r <= 11.0) & (((xs + ys) % 2) == 0)] = 90
    g[(r >= 8.7) & (r <= 10.0)] = 165
    g[(r >= 7.7) & (r <= 9.2)] = 220
    g[(r >= 8.1) & (r <= 8.9)] = 255
    g[(r >= 5.3) & (r <= 6.3)] = 165
    g[(r >= 5.5) & (r <= 6.0)] = 220
    g[(r >= 4.6) & (r <= 5.0) & (((xs * 3 + ys) % 4) == 0)] = 90
    for ox, oy in [(0, -11), (0, 11), (-11, 0), (11, 0)]:
        cx = int(round(c + ox))
        cy = int(round(c + oy))
        _grid_put(g, cx, cy, 255)
        _grid_put(g, cx + (1 if ox == 0 else 0), cy + (1 if oy == 0 else 0), 220)
    g[0, :] = 0
    g[-1, :] = 0
    g[:, 0] = 0
    g[:, -1] = 0
    return g


def _slash_grid() -> np.ndarray:
    g = _new_grid()
    ys, xs = np.mgrid[0:GRID, 0:GRID]
    dx = (xs + 0.5 - 16.0) / 16.0
    dy = (ys + 0.5 - 16.0) / 16.0
    ang = np.deg2rad(-38.0)
    ca, sa = np.cos(ang), np.sin(ang)
    rx = dx * ca - dy * sa
    ry = dx * sa + dy * ca
    sdf_a = np.hypot(rx - (-0.05), ry - 0.0) - 0.62
    sdf_b = np.hypot(rx - 0.17, ry - 0.02) - 0.60
    sdf = np.maximum(sdf_a, -sdf_b)
    g[sdf <= 0.025] = 165
    g[sdf <= 0.000] = 220
    g[sdf <= -0.030] = 255
    g[(sdf <= 0.020) & (sdf_a <= -0.010)] = 255
    dither = (sdf > 0.020) & (sdf <= 0.060) & (((xs + ys) % 2) == 0)
    g[dither] = 90
    g[0, :] = 0
    g[-1, :] = 0
    g[:, 0] = 0
    g[:, -1] = 0
    return g


def _cached_grid(name: str, builder) -> np.ndarray:
    cache = _GRID_CACHE
    grid = cache.get(name)
    if grid is None:
        grid = builder()
        cache[name] = grid
    return grid


_GRID_CACHE: dict[str, np.ndarray] = {}


def _from_grid(builder, factor: int = 4):
    arr = _cached_grid(f"final:{builder.__name__}", lambda: _upscale_nearest(builder(), factor))
    return arr


def _sample_array(arr: np.ndarray, x, y, periodic_x: bool, periodic_y: bool,
                  uniform_y: bool = False) -> np.ndarray:
    values = arr.astype(np.float64) / 255.0
    n = values.shape[0]
    X, Y = np.broadcast_arrays(np.asarray(x, dtype=np.float64),
                               np.asarray(y, dtype=np.float64))
    if uniform_y:
        ix = np.floor(np.mod(X, 1.0) * n).astype(np.int64) % n
        return np.take(values[0], ix)
    if periodic_x and periodic_y:
        ix = np.floor(np.mod(X, 1.0) * n).astype(np.int64) % n
        iy = np.floor(np.mod(Y, 1.0) * n).astype(np.int64) % n
        return values[iy, ix]
    if periodic_x:
        ix = np.floor(np.mod(X, 1.0) * n).astype(np.int64) % n
        iy = np.floor(Y * n).astype(np.int64)
        valid = (iy >= 0) & (iy < n)
    elif periodic_y:
        ix = np.floor(X * n).astype(np.int64)
        iy = np.floor(np.mod(Y, 1.0) * n).astype(np.int64) % n
        valid = (ix >= 0) & (ix < n)
    else:
        ix = np.floor(X * n).astype(np.int64)
        iy = np.floor(Y * n).astype(np.int64)
        valid = (ix >= 0) & (ix < n) & (iy >= 0) & (iy < n)
    out = np.zeros(X.shape, dtype=np.float64)
    if np.any(valid):
        out[valid] = values[iy[valid], ix[valid]]
    return out


# Public mask samplers consumed by the validator and the generator loop.


def ember_mask(x, y):
    return _sample_array(_from_grid(_ember_grid), x, y, True, True)


def gale_mask(x, y):
    return _sample_array(_from_grid(_gale_grid), x, y, True, True)


def rime_mask(x, y):
    return _sample_array(_from_grid(_rime_grid), x, y, True, True)


def shock_mask(x, y):
    return _sample_array(_from_grid(_shock_grid), x, y, True, True)


def rend_mask(x, y):
    return _sample_array(_from_grid(_rend_grid), x, y, True, True)


def quake_mask(x, y):
    return _sample_array(_from_grid(_quake_grid), x, y, True, True)


def vortex_mask(x, y):
    return _sample_array(_from_grid(_vortex_grid), x, y, True, True)


def ember_secondary(x, y):
    return _sample_array(_from_grid(_ember_secondary_grid), x, y, True, True)


def gale_secondary(x, y):
    return _sample_array(_from_grid(_gale_secondary_grid), x, y, True, True)


def rime_secondary(x, y):
    return _sample_array(_from_grid(_rime_secondary_grid), x, y, True, True)


def shock_secondary(x, y):
    return _sample_array(_from_grid(_shock_secondary_grid), x, y, True, True)


def rend_secondary(x, y):
    return _sample_array(_from_grid(_rend_secondary_grid), x, y, True, True)


def quake_secondary(x, y):
    return _sample_array(_from_grid(_quake_secondary_grid), x, y, True, True)


def vortex_secondary(x, y):
    return _sample_array(_from_grid(_vortex_secondary_grid), x, y, True, True)


def beam_gradient(x, y):
    return _sample_array(_from_grid(_beam_grid), x, y, True, False, uniform_y=True)


def ring_mask(x, y):
    return _sample_array(_from_grid(_ring_grid), x, y, False, False)


def slash_mask(x, y):
    return _sample_array(_from_grid(_slash_grid), x, y, False, False)


# ---------------------------------------------------------------------------
# New pixel-art flipbook sheets & clamped shockwave ring (Phase R1)
# ---------------------------------------------------------------------------

_B = 0
_L = 115
_M = 195
_H = 255


def _center_field():
    ys, xs = np.mgrid[0:32, 0:32]
    dx = xs - 15.5
    dy = ys - 15.5
    return xs, ys, dx, dy


def _burst_frame0() -> np.ndarray:
    g = _new_grid()
    xs, ys, dx, dy = _center_field()
    ax = np.abs(dx)
    ay = np.abs(dy)
    star = (((ax <= 1.0) & (ay <= 5.5)) | ((ay <= 1.0) & (ax <= 5.5))
            | ((ax + ay) <= 4.5))
    star |= ((ax <= 2.0) & (ay <= 2.5)) | ((ay <= 2.0) & (ax <= 2.5))
    star |= ((ax >= 2.5) & (ax <= 3.5) & (ay >= 2.5) & (ay <= 3.5)
             & ((ax + ay) <= 6.2))
    g[star] = 165
    g[star & ((ax + ay) <= 3.8)] = 195
    g[star & ((ax + ay) <= 3.0)] = 255
    g[star & (ax <= 1.5) & (ay <= 1.5)] = 255
    g[star & (ax <= 1.0) & (ay <= 3.5)] = np.maximum(
        g[star & (ax <= 1.0) & (ay <= 3.5)], 195)
    g[star & (ay <= 1.0) & (ax <= 3.5)] = np.maximum(
        g[star & (ay <= 1.0) & (ax <= 3.5)], 195)
    g[star & (ax <= 1.0) & (ay <= 1.5)] = 255
    g[star & (ay <= 1.0) & (ax <= 1.5)] = 255
    return g


def _burst_frame1() -> np.ndarray:
    g = _new_grid()
    xs, ys, dx, dy = _center_field()
    ax = np.abs(dx)
    ay = np.abs(dy)
    arms = ((ax <= 1.0) & (ay <= 9.5)) | ((ay <= 1.0) & (ax <= 9.5))
    diag = (np.abs(ax - ay) <= 0.5) & (ax <= 5.5) & (ay <= 5.5)
    body = (ax + ay <= 5.5) | arms | diag
    notch = ((ax >= 2.5) & (ax <= 3.5) & (ay >= 2.5) & (ay <= 3.5)
             & (np.abs(ax - ay) <= 0.5))
    body &= ~notch
    g[body] = 165
    g[body & ((ax + ay <= 4.0) | arms)] = 195
    g[body & (((ax <= 1.0) & (ay <= 4.5)) | ((ay <= 1.0) & (ax <= 4.5))
              | (ax + ay <= 3.0))] = 195
    g[body & (((ax <= 1.0) & (ay <= 2.0)) | ((ay <= 1.0) & (ax <= 2.0))
              | (ax + ay <= 2.0))] = 255
    tips = body & (((ax <= 1.0) & (ay > 7.5)) | ((ay <= 1.0) & (ax > 7.5)))
    g[tips] = 115
    return g


def _cloud_ring(outer_base: float, hole_r: float, lobe_scale: float,
                phase: float, n_sectors: int = 12, keep_sectors=None,
                rim_w: float = 2.2, outer_w: float = 2.2, rng=None,
                chunk_n: int = 0, inner_rim: bool = True) -> np.ndarray:
    g = _new_grid()
    xs, ys, dx, dy = _center_field()
    ax = np.abs(dx)
    ay = np.abs(dy)
    r = np.hypot(dx, dy)
    theta = np.arctan2(dy, dx)
    sec_f = (theta + np.pi) / (2 * np.pi) * n_sectors + phase
    sector = np.floor(sec_f).astype(int) % n_sectors
    base_offsets = np.array([0.9, 0.1, 1.4, 0.5, 1.1, 0.0,
                             1.5, 0.4, 1.0, 0.2, 1.2, 0.6])
    offsets = np.roll(base_offsets, int(phase * 3) % n_sectors)[sector] * lobe_scale
    outer_r = outer_base + offsets
    r_metric = 0.84 * r + 0.16 * np.maximum(ax, ay)
    ring = (r > hole_r) & (r_metric <= outer_r)
    if keep_sectors is not None:
        ring &= np.isin(sector, keep_sectors)
    if not inner_rim:
        ring &= r > hole_r + 2.0
    g[ring] = 115
    mid = ring & (r_metric <= outer_r - outer_w)
    g[mid] = 195
    if inner_rim:
        inner = mid & (r <= hole_r + rim_w)
        g[inner] = 255
    g[r <= hole_r] = 0
    if rng is not None and chunk_n:
        for _ in range(chunk_n):
            ang = rng.uniform(0, 2 * np.pi)
            rad = rng.uniform(max(hole_r + 2.0, 8.0), 14.2)
            cx = int(round(15.5 + rad * np.cos(ang)))
            cy = int(round(15.5 + rad * np.sin(ang)))
            if 1 <= cx <= 30 and 1 <= cy <= 30:
                size = 2 if rng.random() < 0.45 else 1
                lv = int(rng.choice([115, 195, 255], p=[0.35, 0.45, 0.20]))
                _grid_square(g, cx, cy, size, size, lv,
                             skip_corners=size == 2 and rng.random() < 0.6)
    g[0, :] = 0
    g[-1, :] = 0
    g[:, 0] = 0
    g[:, -1] = 0
    return g


def _burst_frames() -> list[np.ndarray]:
    rng = np.random.default_rng(4101)
    frames = [
        _burst_frame0(),
        _burst_frame1(),
        _cloud_ring(10.5, 2.5, 0.95, 0.15, rim_w=2.2, outer_w=2.2),
        _cloud_ring(12.0, 4.8, 1.0, 0.40),
        _cloud_ring(12.6, 5.8, 0.95, 0.75),
        _cloud_ring(13.1, 6.8, 0.88, 1.10),
        _cloud_ring(12.7, 6.2, 0.95, 0.30,
                    keep_sectors=[0, 1, 3, 4, 5, 7, 8, 10],
                    rim_w=2.0, outer_w=2.2, rng=rng, chunk_n=10),
    ]
    rng2 = np.random.default_rng(4202)
    frames.append(_cloud_ring(12.9, 6.5, 0.85, 0.55,
                              keep_sectors=[1, 2, 5, 6, 9],
                              rim_w=1.2, outer_w=3.0, rng=rng2,
                              chunk_n=16, inner_rim=False))
    return frames


def _slash_frames() -> list[np.ndarray]:
    frames = []
    ys, xs = np.mgrid[0:32, 0:32]
    cx, cy = 15.5, 23.5
    dx = xs - cx
    dy = ys - cy
    r = np.hypot(dx, dy)
    da = np.abs(((np.arctan2(dy, dx) + np.pi / 2 + np.pi) % (2 * np.pi)) - np.pi)
    ang_deg = np.degrees(da)
    signed = np.degrees(np.arctan2(dy, dx) + np.pi / 2)
    configs = [
        (12.0, 13.0, 54, [], 2),
        (11.2, 13.8, 62, [], 5),
        (10.6, 14.4, 68, [], 8),
        (10.8, 14.2, 66, [], 12),
        (11.2, 14.0, 62, [(6, 10), (40, 9)], 16),
        (11.6, 13.8, 60, [(4, 14), (26, 12), (48, 10)], 24),
        (12.0, 13.6, 56, [(0, 18), (22, 14), (42, 12)], 30),
        (12.2, 13.6, 52, [(0, 24), (26, 18), (48, 18)], 38),
    ]
    for fi, (r_in, r_out, max_da, gaps, nf) in enumerate(configs):
        g = _new_grid()
        in_arc = (r >= r_in) & (r <= r_out) & (ang_deg <= max_da)
        for gs, gl in gaps:
            in_arc &= ~((signed >= -max_da + gs) & (signed <= -max_da + gs + gl))
        if fi >= 4:
            jag = ((xs * 3 + ys * 5 + fi) % 7 == 0) & (r > r_out - 1.0)
            in_arc &= ~jag
        mid_r = (r_in + r_out) * 0.5
        thick = r_out - r_in
        g[in_arc] = 115
        g[in_arc & (r >= r_in + 0.8) & (r <= r_out - 0.8)] = 195
        if fi <= 4:
            core = in_arc & (np.abs(r - mid_r) <= max(0.45, thick * 0.22))
            g[core] = 255
        elif fi == 5:
            core = in_arc & (np.abs(r - mid_r) <= 0.45) & (ang_deg < 40)
            g[core] = 255
        rng = np.random.default_rng(5100 + fi)
        for _ in range(nf):
            a_deg = rng.uniform(-max_da, max_da)
            ang = np.radians(a_deg) - np.pi / 2
            rad = rng.uniform(r_in - 1.5, r_out + 2.0)
            fx = int(round(cx + rad * np.cos(ang)))
            fy = int(round(cy + rad * np.sin(ang) + rng.uniform(1.0, 4.0)))
            if 1 <= fx <= 30 and 1 <= fy <= 30:
                size = 2 if rng.random() < 0.3 else 1
                lv = int(rng.choice([115, 165, 195, 255],
                                    p=[0.3, 0.25, 0.3, 0.15]))
                if size == 2:
                    _grid_square(g, fx, fy, 2, 2, lv,
                                 skip_corners=rng.random() < 0.5)
                else:
                    _grid_put(g, fx, fy, lv)
        g[0, :] = 0
        g[-1, :] = 0
        g[:, 0] = 0
        g[:, -1] = 0
        frames.append(g)
    return frames


def _spark_frames() -> list[np.ndarray]:
    frames = []
    ys, xs = np.mgrid[0:32, 0:32]
    dx = xs - 15.5
    dy = ys - 15.5
    ax = np.abs(dx)
    ay = np.abs(dy)
    # Frame 0: 2px cross.
    g = _new_grid()
    cross = ((ax <= 1.0) & (ay <= 3.5)) | ((ay <= 1.0) & (ax <= 3.5))
    g[cross] = 195
    g[cross & (((ax <= 1.0) & (ay <= 1.5)) | ((ay <= 1.0) & (ax <= 1.5)))] = 255
    frames.append(g)
    # Frame 1: small solid 4-point diamond star.
    g = _new_grid()
    star = ax + ay <= 4.5
    g[star] = 115
    g[star & (ax + ay <= 3.5)] = 195
    g[star & (ax + ay <= 2.5)] = 255
    frames.append(g)
    # Frame 2: larger solid star with cardinal spikes.
    g = _new_grid()
    star = ((ax + ay <= 6.5) | ((ax <= 1.0) & (ay <= 8.5))
            | ((ay <= 1.0) & (ax <= 8.5)))
    g[star] = 115
    g[star & ((ax + ay <= 5.5) | ((ax <= 1.0) & (ay <= 6.5))
              | ((ay <= 1.0) & (ax <= 6.5)))] = 195
    g[star & ((ax + ay <= 3.5) | ((ax <= 1.0) & (ay <= 3.5))
              | ((ay <= 1.0) & (ax <= 3.5)))] = 255
    frames.append(g)

    def hollow_star(outer_d, arm_len, arm_w, hole_d, rays=True,
                    break_gaps=0.0, seed=0.0):
        out = _new_grid()
        star = (((ax + ay) <= outer_d) | ((ax <= arm_w) & (ay <= arm_len))
                | ((ay <= arm_w) & (ax <= arm_len)))
        if rays:
            star |= ((np.abs(ax - ay) <= 0.5) & (ax <= outer_d * 0.72)
                     & (ay <= outer_d * 0.72) & (ax >= 2.5))
        star &= ~((ax + ay) <= hole_d)
        if break_gaps > 0:
            ang = np.arctan2(dy, dx)
            gap = np.sin(ang * 5 + seed) > (1.0 - break_gaps)
            star &= ~gap
        out[star] = 115
        body = star & (((ax + ay) <= outer_d - 1.0)
                       | ((ax <= arm_w) & (ay <= arm_len - 2.0))
                       | ((ay <= arm_w) & (ax <= arm_len - 2.0)))
        out[body] = 195
        out[star & (ax + ay <= hole_d + 2.5)] = 255
        spine = star & (((ax <= 1.0) & (ay <= arm_len * 0.65))
                        | ((ay <= 1.0) & (ax <= arm_len * 0.65)))
        out[spine] = np.maximum(out[spine], 195)
        return out

    frames.append(hollow_star(8.5, 10.5, 1.0, 2.5))
    frames.append(hollow_star(9.0, 11.5, 1.0, 4.5, seed=0.8))
    frames.append(hollow_star(8.5, 9.5, 1.0, 5.5, rays=False,
                              break_gaps=0.35, seed=1.7))
    for fi, off, size, lvset in [(6, 9, 2, (255, 195, 115)),
                                 (7, 11, 1, (195, 165, 115))]:
        g = _new_grid()
        for sx in (-1, 1):
            for sy in (-1, 1):
                cx = int(round(15.5 + sx * off))
                cy = int(round(15.5 + sy * off))
                if size == 2:
                    _grid_put(g, cx, cy, lvset[0])
                    _grid_put(g, cx + 1, cy, lvset[1])
                    _grid_put(g, cx, cy + 1, lvset[1])
                    _grid_put(g, cx + 1, cy + 1, lvset[2])
                else:
                    _grid_put(g, cx, cy, lvset[0])
                    _grid_put(g, cx + sx, cy, lvset[1])
                if fi == 6:
                    _grid_put(g, int(round(15.5 + sx * (off - 4))),
                              int(round(15.5 + sy * (off - 4))), 115)
        g[0, :] = 0
        g[-1, :] = 0
        g[:, 0] = 0
        g[:, -1] = 0
        frames.append(g)
    return frames


def _compose_sheet(frames: list[np.ndarray]) -> np.ndarray:
    if len(frames) != 8:
        raise ValueError("flipbook sheets require 8 frames")
    sheet = np.zeros((N, N), dtype=np.uint8)
    for i, frame in enumerate(frames):
        if frame.shape != (32, 32):
            raise ValueError("flipbook frames must be 32x32")
        col = i % 4
        row = i // 4
        sheet[row * 32:(row + 1) * 32, col * 32:(col + 1) * 32] = frame
    return sheet


def _vfx_burst_sheet_array() -> np.ndarray:
    return _compose_sheet(_burst_frames())


def _vfx_slash_sheet_array() -> np.ndarray:
    return _compose_sheet(_slash_frames())


def _vfx_spark_sheet_array() -> np.ndarray:
    return _compose_sheet(_spark_frames())


def _ring_pixel_grid64() -> np.ndarray:
    n = 64
    g = np.zeros((n, n), dtype=np.uint8)
    ys, xs = np.mgrid[0:n, 0:n]
    c = 31.5
    dx = xs - c
    dy = ys - c
    adx = np.abs(dx)
    ady = np.abs(dy)
    octd = np.maximum(np.maximum(adx, ady), (adx + ady) / np.sqrt(2.0))
    main = np.abs(octd - 20.5) <= 0.62
    g[main] = 220
    g[main & (np.abs(octd - 20.5) <= 0.30)] = 255
    outer = (octd > 21.6) & (octd <= 22.6) & (((xs + ys) % 2) == 0)
    g[outer] = 90
    inner = np.abs(octd - 15.0) <= 0.62
    g[inner] = 165
    g[inner & (np.abs(octd - 15.0) <= 0.25)] = 220
    # Symmetric cardinal pixel ticks extending outward from the main ring.
    for y in list(range(6, 12)) + list(range(52, 58)):
        _grid_put(g, 31, y, 255 if y in (6, 57) else 220, wrap=False)
        _grid_put(g, 32, y, 255 if y in (6, 57) else 220, wrap=False)
    for x in list(range(6, 12)) + list(range(52, 58)):
        _grid_put(g, x, 31, 255 if x in (6, 57) else 220, wrap=False)
        _grid_put(g, x, 32, 255 if x in (6, 57) else 220, wrap=False)
    # Short inner-echo cardinal ticks.
    for y in list(range(13, 17)) + list(range(47, 51)):
        _grid_put(g, 31, y, 220, wrap=False)
        _grid_put(g, 32, y, 220, wrap=False)
    for x in list(range(13, 17)) + list(range(47, 51)):
        _grid_put(g, x, 31, 220, wrap=False)
        _grid_put(g, x, 32, 220, wrap=False)
    g[0, :] = 0
    g[-1, :] = 0
    g[:, 0] = 0
    g[:, -1] = 0
    return g


def _vfx_ring_pixel_array() -> np.ndarray:
    return _upscale_nearest(_ring_pixel_grid64(), 2)


_SHEET_CACHE: dict[str, np.ndarray] = {}


def _cached_sheet(name: str, builder) -> np.ndarray:
    arr = _SHEET_CACHE.get(name)
    if arr is None:
        arr = builder()
        _SHEET_CACHE[name] = arr
    return arr


def vfx_burst_sheet(x, y):
    return _sample_array(_cached_sheet("burst", _vfx_burst_sheet_array),
                         x, y, False, False)


def vfx_slash_sheet(x, y):
    return _sample_array(_cached_sheet("slash", _vfx_slash_sheet_array),
                         x, y, False, False)


def vfx_spark_sheet(x, y):
    return _sample_array(_cached_sheet("spark", _vfx_spark_sheet_array),
                         x, y, False, False)


def vfx_ring_pixel(x, y):
    return _sample_array(_cached_sheet("ring_pixel", _vfx_ring_pixel_array),
                         x, y, False, False)


# ---------------------------------------------------------------------------
# Sigil pixel-art ground decals (3) — crisp, un-antialiased 0/175/255
# ---------------------------------------------------------------------------

SIGIL_DECAL_CENTER = 64


def _pixel_indices(x, y):
    """Maps normalized sample coordinates to integer pixel indices plus validity."""
    X, Y = np.broadcast_arrays(np.asarray(x, dtype=np.float64),
                               np.asarray(y, dtype=np.float64))
    ix = np.floor(X * N).astype(np.int64)
    iy = np.floor(Y * N).astype(np.int64)
    valid = (ix >= 0) & (ix < N) & (iy >= 0) & (iy < N)
    return ix, iy, valid


def _bresenham_points(x0: int, y0: int, x1: int, y1: int):
    """Integer Bresenham line samples (inclusive endpoints), deterministic."""
    points = []
    dx = abs(x1 - x0)
    sx = 1 if x0 < x1 else -1
    dy = -abs(y1 - y0)
    sy = 1 if y0 < y1 else -1
    err = dx + dy
    while True:
        points.append((x0, y0))
        if x0 == x1 and y0 == y1:
            break
        e2 = 2 * err
        if e2 >= dy:
            err += dy
            x0 += sx
        if e2 <= dx:
            err += dx
            y0 += sy
    return points


def _plot_pixels(ix, iy, points):
    mask = np.zeros(ix.shape, dtype=bool)
    for px, py in points:
        if 0 <= px < N and 0 <= py < N:
            mask |= (ix == px) & (iy == py)
    return mask


def _finish_sigil_decal(bright, secondary, ix, iy, valid):
    # Generators return normalized 0..1 levels; _to_u8 quantizes to L PNG.
    out = np.zeros(ix.shape, dtype=np.float64)
    out[secondary] = 175.0 / 255.0
    out[bright] = 1.0
    interior = (ix > 0) & (ix < N - 1) & (iy > 0) & (iy < N - 1)
    out[~valid | ~interior] = 0.0
    return np.clip(out, 0.0, 1.0)


_RUNE_PATTERNS = (
    (
        "00100",
        "01110",
        "11011",
        "01110",
        "00100",
    ),
    (
        "10101",
        "01110",
        "11111",
        "01110",
        "10101",
    ),
    (
        "01010",
        "10101",
        "01010",
        "10101",
        "01010",
    ),
    (
        "11111",
        "10001",
        "10101",
        "10001",
        "11111",
    ),
)


def sigil_decal_outer(x, y):
    """Crisp double outer circle, 16 runes, cardinal diamonds and ticks."""
    ix, iy, valid = _pixel_indices(x, y)
    c = SIGIL_DECAL_CENTER
    dx = ix - c
    dy = iy - c
    dist = np.hypot(dx, dy)
    theta = np.arctan2(dy, dx)
    bright = np.zeros(ix.shape, dtype=bool)
    secondary = np.zeros(ix.shape, dtype=bool)

    bright |= np.abs(dist - 58.0) <= 0.65
    bright |= np.abs(dist - 49.0) <= 0.60

    # 16 crisp secondary radial ticks just inside the inner circle.
    tick_band = (dist >= 44.0) & (dist <= 46.4)
    sector = (theta + np.pi) / (2.0 * np.pi) * 16.0
    tick_mask = sector - np.floor(sector) < 0.34
    secondary |= tick_band & tick_mask

    # 16 five-by-five pixel-art arcane runes evenly spaced in the band.
    for i in range(16):
        ang = (i + 0.5) * (2.0 * np.pi / 16.0)
        cx = int(round(c + 53.5 * np.cos(ang)))
        cy = int(round(c + 53.5 * np.sin(ang)))
        pattern = _RUNE_PATTERNS[i % len(_RUNE_PATTERNS)]
        for row, glyph_row in enumerate(pattern):
            for col, glyph in enumerate(glyph_row):
                if glyph == "1":
                    px = cx - 2 + col
                    py = cy - 2 + row
                    bright |= (ix == px) & (iy == py)

    # 4 sharp cardinal pixel diamonds (0 / 90 / 180 / 270 degrees).
    for k in range(4):
        ang = k * (np.pi / 2.0)
        cx = int(round(c + 53.5 * np.cos(ang)))
        cy = int(round(c + 53.5 * np.sin(ang)))
        for oy in range(-3, 4):
            for ox in range(-3, 4):
                if abs(ox) + abs(oy) <= 3:
                    bright |= (ix == cx + ox) & (iy == cy + oy)

    return _finish_sigil_decal(bright, secondary, ix, iy, valid)


def sigil_decal_mid(x, y):
    """Crisp 8-point octagram star, dashed inner circle and 8 tip nodes."""
    ix, iy, valid = _pixel_indices(x, y)
    c = SIGIL_DECAL_CENTER
    dx = ix - c
    dy = iy - c
    dist = np.hypot(dx, dy)
    bright = np.zeros(ix.shape, dtype=bool)
    secondary = np.zeros(ix.shape, dtype=bool)

    # Diamond-oriented square inscribed at r=54 (vertices on cardinal axes).
    d = 54
    diamond_pts = (
        _bresenham_points(c, c - d, c + d, c)
        + _bresenham_points(c + d, c, c, c + d)
        + _bresenham_points(c, c + d, c - d, c)
        + _bresenham_points(c - d, c, c, c - d)
    )
    bright |= _plot_pixels(ix, iy, diamond_pts)

    # Axis-aligned square rotated 45 degrees (corner radius ~= 54).
    s = 38
    square_pts = (
        _bresenham_points(c - s, c - s, c + s, c - s)
        + _bresenham_points(c + s, c - s, c + s, c + s)
        + _bresenham_points(c + s, c + s, c - s, c + s)
        + _bresenham_points(c - s, c + s, c - s, c - s)
    )
    bright |= _plot_pixels(ix, iy, square_pts)

    # Thin dashed inner circle at r=38 (12 dashes around 24 sectors).
    circle_band = np.abs(dist - 38.0) <= 0.62
    theta = np.arctan2(dy, dx)
    sector = np.floor((theta + np.pi) / (2.0 * np.pi) * 24.0).astype(np.int64)
    secondary |= circle_band & ((sector % 2) == 0)

    # 8 tiny diamond vertex nodes at the star tips (r=54, every 45 degrees).
    for k in range(8):
        ang = k * (np.pi / 4.0)
        cx = int(round(c + 54.0 * np.cos(ang)))
        cy = int(round(c + 54.0 * np.sin(ang)))
        for oy in range(-1, 2):
            for ox in range(-1, 2):
                if abs(ox) + abs(oy) <= 1:
                    bright |= (ix == cx + ox) & (iy == cy + oy)

    return _finish_sigil_decal(bright, secondary, ix, iy, valid)


def sigil_decal_inner(x, y):
    """Tight central seal: r=50 ring, 4 cross-ticks, r=26 pixel diamond, hollow core."""
    ix, iy, valid = _pixel_indices(x, y)
    c = SIGIL_DECAL_CENTER
    dx = ix - c
    dy = iy - c
    dist = np.hypot(dx, dy)
    bright = np.zeros(ix.shape, dtype=bool)
    secondary = np.zeros(ix.shape, dtype=bool)

    bright |= np.abs(dist - 50.0) <= 0.65

    # 4 cardinal cross-ticks crossing the ring.
    ticks = []
    for k in range(4):
        ang = k * (np.pi / 2.0)
        ca, sa = np.cos(ang), np.sin(ang)
        x0 = int(round(c + 43.0 * ca))
        y0 = int(round(c + 43.0 * sa))
        x1 = int(round(c + 57.0 * ca))
        y1 = int(round(c + 57.0 * sa))
        ticks.extend(_bresenham_points(x0, y0, x1, y1))
    bright |= _plot_pixels(ix, iy, ticks)

    # Inner pixel diamond outline with vertices at r=26; center stays hollow.
    r = 26
    diamond_pts = (
        _bresenham_points(c, c - r, c + r, c)
        + _bresenham_points(c + r, c, c, c + r)
        + _bresenham_points(c, c + r, c - r, c)
        + _bresenham_points(c - r, c, c, c - r)
    )
    bright |= _plot_pixels(ix, iy, diamond_pts)

    return _finish_sigil_decal(bright, secondary, ix, iy, valid)


# ---------------------------------------------------------------------------
# Registry of outputs
# ---------------------------------------------------------------------------

MASKS = [
    # XY periodic Effect masks
    ("ember_mask.png", ember_mask, "xy"),
    ("gale_mask.png", gale_mask, "xy"),
    ("rime_mask.png", rime_mask, "xy"),
    ("shock_mask.png", shock_mask, "xy"),
    ("rend_mask.png", rend_mask, "xy"),
    ("quake_mask.png", quake_mask, "xy"),
    ("vortex_mask.png", vortex_mask, "xy"),
    ("ember_secondary.png", ember_secondary, "xy"),
    ("gale_secondary.png", gale_secondary, "xy"),
    ("rime_secondary.png", rime_secondary, "xy"),
    ("shock_secondary.png", shock_secondary, "xy"),
    ("rend_secondary.png", rend_secondary, "xy"),
    ("quake_secondary.png", quake_secondary, "xy"),
    ("vortex_secondary.png", vortex_secondary, "xy"),
    # Shared shape masks
    ("beam_gradient.png", beam_gradient, "beam"),
    ("ring_mask.png", ring_mask, "border"),
    ("slash_mask.png", slash_mask, "border"),
    # Sigil crisp pixel-art ground decals
    ("sigil_decal_outer.png", sigil_decal_outer, "border"),
    ("sigil_decal_mid.png", sigil_decal_mid, "border"),
    ("sigil_decal_inner.png", sigil_decal_inner, "border"),
    # Phase R1 pixel-art flipbook sheets (4x2 grid of eight 32x32 frames)
    ("vfx_burst_sheet.png", vfx_burst_sheet, "sheet"),
    ("vfx_slash_sheet.png", vfx_slash_sheet, "sheet"),
    ("vfx_spark_sheet.png", vfx_spark_sheet, "sheet"),
    # Phase R1 clamped pixelated octagonal shockwave ring (authored 64, 2x NEAREST)
    ("vfx_ring_pixel.png", vfx_ring_pixel, "border"),
]


def _sample(fn, xs, ys):
    X, Y = np.meshgrid(xs, ys)
    arr = np.asarray(fn(X, Y), dtype=np.float64)
    return np.clip(arr, 0.0, 1.0)


def _to_u8(arr: np.ndarray) -> np.ndarray:
    return np.clip(np.rint(arr * 255.0), 0, 255).astype(np.uint8)


def generate_array(fn) -> np.ndarray:
    coords = np.arange(N, dtype=np.float64) / N
    return _to_u8(_sample(fn, coords, coords))


def png_ihdr(data: bytes):
    if data[:8] != b"\x89PNG\r\n\x1a\n":
        raise ValueError("not a PNG signature")
    length = struct.unpack(">I", data[8:12])[0]
    if data[12:16] != b"IHDR" or length != 13:
        raise ValueError("missing IHDR chunk")
    width, height, bit_depth, color_type = struct.unpack(">IIBB", data[16:26])
    return width, height, bit_depth, color_type


def check_mask(name: str, fn, kind: str, errors: list[str], png_bytes: bytes) -> dict:
    info = {"name": name, "kind": kind}
    coords = np.arange(N, dtype=np.float64) / N
    arr = _to_u8(_sample(fn, coords, coords))
    info["min"] = int(arr.min())
    info["max"] = int(arr.max())
    info["mean"] = float(arr.mean())
    if int(arr.max()) - int(arr.min()) < 32:
        errors.append(f"{name}: low contrast/dynamic range (min={arr.min()}, max={arr.max()})")

    if kind == "xy":
        # functional periodicity check on the continuous periodic generator
        t = 0.371
        xs = coords + 0.173
        ys = coords + 0.219
        base = _sample(fn, xs, ys)
        modx = _sample(fn, xs + 1.0, ys)
        mody = _sample(fn, xs, ys + 1.0)
        err_x = float(np.max(np.abs(base - modx)))
        err_y = float(np.max(np.abs(base - mody)))
        info["wrap_err"] = max(err_x, err_y)
        if err_x > 1e-9 or err_y > 1e-9:
            errors.append(f"{name}: periodic wrap failed (err_x={err_x:.3e}, err_y={err_y:.3e})")
        # quantized seam continuity sanity check
        seam_x = int(np.max(np.abs(arr[:, 0].astype(int) - arr[:, -1].astype(int))))
        seam_y = int(np.max(np.abs(arr[0, :].astype(int) - arr[-1, :].astype(int))))
        int_x = np.abs(np.diff(arr.astype(int), axis=1))
        int_y = np.abs(np.diff(arr.astype(int), axis=0))
        p99 = max(float(np.percentile(int_x, 99)), float(np.percentile(int_y, 99)))
        seam = max(seam_x, seam_y)
        info["seam_max"] = seam
        if seam > max(8.0, 2.5 * p99 + 4.0):
            errors.append(f"{name}: visible seam discontinuity (seam={seam}, p99={p99:.2f})")
        if name in EFFECT_MASK_NAMES:
            uniq = {int(v) for v in np.unique(arr)}
            zero_frac = float((arr == 0).mean())
            info["zero_frac"] = zero_frac
            info["levels"] = sorted(uniq)
            if not uniq.issubset(set(EFFECT_LEVELS)) or not (4 <= len(uniq) <= 5):
                errors.append(
                    f"{name}: non-pixel-art luminance levels {sorted(uniq)} "
                    f"(expected 4-5 from {EFFECT_LEVELS})"
                )
            if not (0.80 <= zero_frac <= 0.86):
                errors.append(
                    f"{name}: negative space {zero_frac * 100:.1f}% black "
                    "outside 80-85% sparse streak target"
                )

    elif kind == "beam":
        xs = coords
        ys = coords
        row = _sample(fn, xs, np.full_like(xs, 0.25))[0]
        fn_shift_x = _sample(fn, xs + 1.0, np.full_like(xs, 0.25))[0]
        fx = float(np.max(np.abs(row - fn_shift_x)))
        info["wrap_x_err"] = fx
        if fx > 1e-9:
            errors.append(f"{name}: X periodicity failed (err={fx:.3e})")
        # uniform in Y across rows
        fn_y0 = _sample(fn, xs, np.zeros_like(xs))
        fn_y1 = _sample(fn, xs, np.full_like(xs, 0.63))
        fy = float(np.max(np.abs(fn_y0 - fn_y1)))
        info["y_uniform_err"] = fy
        if fy > 1e-12:
            errors.append(f"{name}: not uniform along Y (err={fy:.3e})")
        if not np.all(arr == arr[0:1, :]):
            errors.append(f"{name}: quantized rows differ along Y")
        if int(arr[:, 0].max()) > 2 or int(arr[:, -1].max()) > 2:
            errors.append(f"{name}: left/right edges not black ({arr[:,0].max()}, {arr[:,-1].max()})")
        if int(arr[:, 63].max()) < 250 and int(arr[:, 64].max()) < 250:
            errors.append(f"{name}: center core not bright")
        if not np.all(arr[:, 0] == arr[:, -1]):
            errors.append(f"{name}: left/right columns differ")
        uniq = {int(v) for v in np.unique(arr)}
        if name in PIXEL_SHAPE_NAMES:
            if not uniq.issubset(set(EFFECT_LEVELS)) or len(uniq) > 5:
                errors.append(f"{name}: blurry/non-stepped gradient levels {sorted(uniq)}")

    elif kind == "border":
        borders = {
            "top": arr[0, :],
            "bottom": arr[-1, :],
            "left": arr[:, 0],
            "right": arr[:, -1],
        }
        bad = {k: int(v.max()) for k, v in borders.items() if int(v.max()) != 0}
        info["border_max"] = max(int(v.max()) for v in borders.values())
        if bad:
            errors.append(f"{name}: non-zero border ({bad})")
        # check continuous field at exact border coordinates too
        xs = np.array([0.0, 1.0])
        ys = np.array([0.0, 1.0])
        edge = _sample(fn, xs, ys)
        if float(np.max(edge)) > 1e-9:
            errors.append(f"{name}: field non-zero at texture corner/edge sample ({np.max(edge):.3e})")
        if int(arr.max()) < 220:
            errors.append(f"{name}: shape peak too dim ({arr.max()})")
        if name in PIXEL_SHAPE_NAMES or name == "vfx_ring_pixel.png":
            uniq = {int(v) for v in np.unique(arr)}
            if not uniq.issubset(set(EFFECT_LEVELS)) or len(uniq) > 5:
                errors.append(f"{name}: blurry/non-stepped gradient levels {sorted(uniq)}")

    elif kind == "sheet":
        # 4x2 grid of eight 32x32 crisp pixel-art frames; every cell has a
        # strict zero border, limited flat palette, and live pixels.
        info["border_max"] = max(
            int(arr[0, :].max()), int(arr[-1, :].max()),
            int(arr[:, 0].max()), int(arr[:, -1].max()))
        if info["border_max"] != 0:
            errors.append(f"{name}: non-zero sheet border ({info['border_max']})")
        uniq_all = {int(v) for v in np.unique(arr)}
        info["levels"] = sorted(uniq_all)
        if not uniq_all.issubset(set(SHEET_PALETTE)):
            errors.append(f"{name}: non-palette pixel-art levels {sorted(uniq_all)}")
        frames = []
        for fi in range(8):
            col = fi % 4
            row = fi // 4
            cell = arr[row * 32:(row + 1) * 32, col * 32:(col + 1) * 32]
            frames.append(cell)
            cell_border = max(
                int(cell[0, :].max()), int(cell[-1, :].max()),
                int(cell[:, 0].max()), int(cell[:, -1].max()))
            if cell_border != 0:
                errors.append(f"{name}: frame {fi} has non-zero cell border ({cell_border})")
            if int(cell.max()) == 0:
                errors.append(f"{name}: frame {fi} is empty")
        if name == "vfx_burst_sheet.png":
            for fi in (3, 4, 5):
                cell = frames[fi]
                if not cell[14:18, 14:18].all() == 0:
                    errors.append(f"{name}: frame {fi} center is not punched out")
                levels = {int(v) for v in np.unique(cell)}
                if not {115, 195, 255}.issubset(levels):
                    errors.append(
                        f"{name}: frame {fi} missing 115/195/255 cloud tiers {sorted(levels)}"
                    )
        xs = np.array([0.0, 1.0])
        ys = np.array([0.0, 1.0])
        edge = _sample(fn, xs, ys)
        if float(np.max(edge)) > 1e-9:
            errors.append(f"{name}: field non-zero at texture corner ({np.max(edge):.3e})")

    # PNG format checks on written bytes
    try:
        w, h, bit_depth, color_type = png_ihdr(png_bytes)
        info["png"] = (w, h, bit_depth, color_type)
        if (w, h) != (N, N):
            errors.append(f"{name}: wrong dimensions {w}x{h}")
        if bit_depth != 8 or color_type != 0:
            errors.append(f"{name}: not 8-bit grayscale PNG (depth={bit_depth}, color={color_type})")
        with Image.open(io.BytesIO(png_bytes)) as img:
            if img.size != (N, N):
                errors.append(f"{name}: decoded size {img.size}")
            if img.mode != "L":
                errors.append(f"{name}: decoded mode {img.mode}, expected L")
            decoded = np.asarray(img, dtype=np.uint8)
            if decoded.shape != (N, N) or not np.array_equal(decoded, arr):
                errors.append(f"{name}: decoded PNG does not match generated array")
    except Exception as exc:  # noqa: BLE001
        errors.append(f"{name}: PNG validation failed: {exc}")
    return info


def build_alpha_copy(name: str, arr: np.ndarray,
                     effect_colors: dict[str, dict[str, tuple[int, int, int]]]) -> np.ndarray:
    """Builds the Iris RGBA copy for a mask (thresholded + pre-tinted streaks)."""
    rgba = np.empty((N, N, 4), dtype=np.uint8)
    rgba[:, :, :3] = 255
    rgba[:, :, 3] = 0
    keep = arr >= IRIS_MASK_LUMINANCE_CUTOFF
    if name in EFFECT_MASK_FILE_TO_ID:
        effect_id = EFFECT_MASK_FILE_TO_ID[name]
        colors = effect_colors[effect_id]
        mid = colors["mid"]
        core = colors["core"]
        rgba[keep, 3] = IRIS_MASK_STREAK_ALPHA
        mid_band = keep & (arr < 220)
        core_band = keep & (arr >= 220)
        rgba[mid_band, 0] = mid[0]
        rgba[mid_band, 1] = mid[1]
        rgba[mid_band, 2] = mid[2]
        rgba[core_band, 0] = core[0]
        rgba[core_band, 1] = core[1]
        rgba[core_band, 2] = core[2]
    else:
        rgba[keep, 3] = arr[keep]
    return rgba


def check_alpha_mask(name: str, arr: np.ndarray,
                     effect_colors: dict[str, dict[str, tuple[int, int, int]]],
                     errors: list[str], png_bytes: bytes) -> None:
    """Validates the thresholded/tinted RGBA copy used by Iris fallbacks."""
    try:
        w, h, bit_depth, color_type = png_ihdr(png_bytes)
        if (w, h) != (N, N):
            errors.append(f"{name} (alpha copy): wrong dimensions {w}x{h}")
        if bit_depth != 8 or color_type != 6:
            errors.append(
                f"{name} (alpha copy): not 8-bit RGBA PNG "
                f"(depth={bit_depth}, color={color_type})"
            )
        with Image.open(io.BytesIO(png_bytes)) as img:
            if img.mode != "RGBA":
                errors.append(f"{name} (alpha copy): decoded mode {img.mode}, expected RGBA")
            rgba = np.asarray(img, dtype=np.uint8)
            if rgba.shape != (N, N, 4):
                errors.append(f"{name} (alpha copy): decoded shape {rgba.shape}")
            else:
                expected = build_alpha_copy(name, arr, effect_colors)
                if not np.array_equal(rgba, expected):
                    errors.append(
                        f"{name} (alpha copy): pixels must be thresholded at lum<90 "
                        "and pre-tinted mid/core at alpha 0.85 for effect masks"
                    )
    except Exception as exc:  # noqa: BLE001
        errors.append(f"{name} (alpha copy): PNG validation failed: {exc}")


def load_effect_colors() -> dict[str, dict[str, tuple[int, int, int]]]:
    effect_dir = ROOT / "src/main/resources/assets/voicesorcery/spell_vfx/effects"
    colors: dict[str, dict[str, tuple[int, int, int]]] = {}
    for path in sorted(effect_dir.glob("*.json")):
        data = json.loads(path.read_text(encoding="utf-8"))
        effect_id = str(data["id"]).strip().lower()
        entry: dict[str, tuple[int, int, int]] = {}
        for stop in ("mid", "core"):
            raw = str(data["colors"][stop]).lstrip("#")
            entry[stop] = (int(raw[0:2], 16), int(raw[2:4], 16), int(raw[4:6], 16))
        colors[effect_id] = entry
    return colors


def write_preview(arrays: list[tuple[str, np.ndarray]]) -> None:
    tile = N * 2
    pad = 14
    label_h = 24
    cols = 4
    rows = (len(arrays) + cols - 1) // cols
    cell_w = tile
    cell_h = tile + label_h
    W = cols * cell_w + (cols + 1) * pad
    H = rows * cell_h + (rows + 1) * pad
    canvas = Image.new("RGB", (W, H), (18, 18, 22))
    draw = ImageDraw.Draw(canvas)

    font = None
    for candidate in (
        "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf",
        "/usr/share/fonts/TTF/DejaVuSans.ttf",
    ):
        if os.path.exists(candidate):
            try:
                font = ImageFont.truetype(candidate, 16)
                break
            except OSError:
                font = None
    if font is None:
        font = ImageFont.load_default()

    for idx, (name, arr) in enumerate(arrays):
        r, c = divmod(idx, cols)
        x0 = pad + c * (cell_w + pad)
        y0 = pad + r * (cell_h + pad)
        draw.rectangle([x0, y0, x0 + cell_w - 1, y0 + label_h - 1], fill=(32, 32, 40))
        draw.text((x0 + 6, y0 + 3), name, fill=(235, 235, 240), font=font)
        tiled = np.tile(arr, (2, 2))
        img = Image.fromarray(tiled, mode="L").convert("RGB")
        canvas.paste(img, (x0, y0 + label_h))
        # thin outer border around the 2x2 tile block
        draw.rectangle(
            [x0, y0 + label_h, x0 + tile - 1, y0 + label_h + tile - 1],
            outline=(90, 90, 105),
        )

    PREVIEW_PATH.parent.mkdir(parents=True, exist_ok=True)
    canvas.save(PREVIEW_PATH, format="PNG", optimize=False)


def main() -> int:
    errors: list[str] = []
    MASK_DIR.mkdir(parents=True, exist_ok=True)
    ALPHA_MASK_DIR.mkdir(parents=True, exist_ok=True)

    arrays: list[tuple[str, np.ndarray]] = []
    infos: list[dict] = []
    effect_colors = load_effect_colors()

    for name, fn, kind in MASKS:
        arr = generate_array(fn)
        buf = io.BytesIO()
        Image.fromarray(arr, mode="L").save(buf, format="PNG", optimize=False)
        png_bytes = buf.getvalue()
        out_path = MASK_DIR / name
        out_path.write_bytes(png_bytes)
        info = check_mask(name, fn, kind, errors, png_bytes)
        infos.append(info)
        arrays.append((name, arr))

        rgba = build_alpha_copy(name, arr, effect_colors)
        alpha_buf = io.BytesIO()
        Image.fromarray(rgba, mode="RGBA").save(alpha_buf, format="PNG", optimize=False)
        alpha_bytes = alpha_buf.getvalue()
        (ALPHA_MASK_DIR / name).write_bytes(alpha_bytes)
        check_alpha_mask(name, arr, effect_colors, errors, alpha_bytes)

    # Verify exact expected file sets on disk for both grayscale and alpha copies.
    expected = {name for name, _, _ in MASKS}
    actual = {p.name for p in MASK_DIR.glob("*.png")}
    extra = actual - expected
    missing = expected - actual
    if extra:
        errors.append(f"unexpected extra PNG files in mask dir: {sorted(extra)}")
    if missing:
        errors.append(f"missing mask PNG files: {sorted(missing)}")
    actual_alpha = {p.name for p in ALPHA_MASK_DIR.glob("*.png")}
    extra_alpha = actual_alpha - expected
    missing_alpha = expected - actual_alpha
    if extra_alpha:
        errors.append(f"unexpected extra PNG files in alpha mask dir: {sorted(extra_alpha)}")
    if missing_alpha:
        errors.append(f"missing alpha mask PNG files: {sorted(missing_alpha)}")

    write_preview(arrays)

    if errors:
        print("VFX mask generation FAILED:", file=sys.stderr)
        for e in errors:
            print(f"  - {e}", file=sys.stderr)
        return 1

    print(
        f"Generated {len(infos)} masks in {MASK_DIR.relative_to(ROOT)} "
        f"and alpha copies in {ALPHA_MASK_DIR.relative_to(ROOT)}"
    )
    for info in infos:
        wrap = info.get("wrap_err", info.get("wrap_x_err", info.get("border_max", 0.0)))
        kind = info["kind"]
        extra = ""
        if kind == "xy":
            extra = f" wrap={info['wrap_err']:.2e} seam={info['seam_max']}"
            if "zero_frac" in info:
                extra += f" black={info['zero_frac'] * 100:.1f}% levels={info['levels']}"
        elif kind == "beam":
            extra = f" wrapX={info['wrap_x_err']:.2e} yUnif={info['y_uniform_err']:.2e}"
        else:
            extra = f" borderMax={info['border_max']}"
        print(
            f"  OK {info['name']:<22}"
            f"min={info['min']:>3} max={info['max']:>3} "
            f"mean={info['mean']:6.1f} 8-bit L 128x128{extra}"
        )
    print(f"Preview grid written: {PREVIEW_PATH.relative_to(ROOT)}")
    print("All format, periodicity, and border checks passed.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
