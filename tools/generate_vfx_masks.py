#!/usr/bin/env python3
"""Deterministic procedural VFX mask generator (VoiceSorcery Phase 1).

Generates the 17 grayscale 128x128 masks described in docs/vfx_spec.md
(Mask Contract), verifies periodicity / borders / PNG format, and writes a
labeled 2x2 tiled preview grid to tools/out/vfx_mask_preview.png.

Also writes alpha-bearing RGBA copies under masks/alpha/ for shaderpacks that
ignore vertex alpha: RGB is white and alpha is the mask luminance. Those
copies let vanilla entity translucency fade by texture alpha instead of
turning dark mask values into opaque black geometry.

Offline and deterministic: fixed seeds, no network, no external art.
Exits non-zero if any validation check fails.
"""

from __future__ import annotations

import io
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
# Primary Effect masks (7) — all XY periodic
# ---------------------------------------------------------------------------


def ember_mask(x, y):
    """Multi-octave curled fBm flame streaks with vertical flow."""
    wx = (fbm(x, y, 4, 3, 1101, 3) - 0.5) * 0.24
    wy = (fbm(x, y, 4, 3, 1102, 3) - 0.5) * 0.16
    cx = x + wx + 0.045 * np.sin(2.0 * np.pi * (2.0 * y + 3.0 * wx))
    cy = y + wy
    body = ridged(cx, cy, 4, 2, 1103, 4)
    flame = body ** 2.1
    licking = ridged(cx + 0.03 * wx, cy, 8, 3, 1104, 3) ** 3.0
    base = fbm(cx, cy, 3, 2, 1105, 3)
    val = 0.66 * flame + 0.34 * licking * (0.45 + 0.55 * base) + 0.22 * base
    return smoothstep(0.32, 0.86, val)


def gale_mask(x, y):
    """Soft directional wind-shear streaks."""
    warp_x = (fbm(x, y, 3, 4, 1201, 4) - 0.5) * 0.30
    warp_y = (fbm(x, y, 2, 6, 1204, 3) - 0.5) * 0.22
    v = y + warp_y
    s1 = fbm(x + 0.14 * warp_x, v, 2, 9, 1202, 4, persistence=0.55)
    s2 = fbm(x + 0.14 * warp_x, v, 4, 18, 1203, 3, persistence=0.55)
    val = 0.72 * s1 + 0.28 * s2
    return smoothstep(0.32, 0.80, val)


def rime_mask(x, y):
    """Sharp periodic Voronoi/Worley crystalline facets."""
    f1, f2, cv = voronoi(x, y, 7, 1301, jitter=0.78)
    edge = f2 - f1
    rim = 1.0 - smoothstep(0.0, 0.075, edge)
    # flat faceted brightness per cell, slight planar falloff from cell center
    facet = 0.12 + 0.60 * cv + 0.10 * (1.0 - np.clip(f1, 0.0, 1.0))
    val = facet + 0.78 * rim ** 0.8
    return smoothstep(0.18, 0.92, np.clip(val, 0.0, 1.0))


def shock_mask(x, y):
    """High-contrast ridged branching plasma noise."""
    wx = (fbm(x, y, 4, 4, 1401, 3) - 0.5) * 0.24
    wy = (fbm(x, y, 4, 4, 1402, 3) - 0.5) * 0.24
    r1 = ridged(x + wx, y + wy, 4, 4, 1403, 4)
    r2 = ridged(x - wy * 1.2, y + wx * 1.2, 6, 3, 1404, 3)
    branch = np.maximum(r1, 0.96 * r2)
    core = smoothstep(0.74, 0.975, branch)
    fine = smoothstep(0.80, 0.99, ridged(x + wx * 1.8, y + wy * 1.8, 10, 10, 1405, 2))
    glow = smoothstep(0.55, 0.85, branch) * 0.28
    val = 0.95 * core + 0.36 * fine + glow
    return smoothstep(0.10, 0.88, np.clip(val, 0.0, 1.0))


def rend_mask(x, y):
    """Sharp diagonal razor-slash streaks."""
    u = np.mod(x + y, 1.0)   # runs along the slash (slope +1)
    v = np.mod(x - y, 1.0)   # crosses the slashes
    warp = (fbm(u, v, 3, 3, 1501, 3) - 0.5) * 0.16
    vw = v + warp
    razor = smoothstep(0.54, 0.92, ridged(u, vw, 3, 11, 1502, 4)) * 0.85
    fine = smoothstep(0.60, 0.95, ridged(u, vw, 4, 22, 1503, 3)) * 0.40
    return smoothstep(0.10, 0.88, np.clip(razor + fine, 0.0, 1.0))


def quake_mask(x, y):
    """Wide dark tectonic Voronoi fissure lines on bright stone veins."""
    f1, f2, cv = voronoi(x, y, 6, 1601, jitter=0.9)
    edge = f2 - f1
    # wide dark fissure along cell boundaries
    fissure = smoothstep(0.02, 0.25, edge)
    stone = fbm(x, y, 7, 7, 1602, 4, persistence=0.55)
    veins = ridged(x, y, 5, 5, 1603, 4) ** 2.5
    body = 0.18 + 0.40 * stone + 0.62 * veins + 0.12 * cv
    # secondary hairline cracks darken stone slightly
    f1b, f2b, _ = voronoi(x, y, 14, 1604, jitter=0.9)
    hairlines = smoothstep(0.0, 0.05, f2b - f1b)
    val = np.clip(body, 0.0, 1.0) * fissure * (0.55 + 0.45 * hairlines)
    return smoothstep(0.10, 0.80, val)


def vortex_mask(x, y):
    """Radial logarithmic spiral turbulence centered at (64, 64)."""
    ux = np.mod(x, 1.0) - 0.5
    uy = np.mod(y, 1.0) - 0.5
    r = np.hypot(ux, uy) * 2.0
    theta = np.arctan2(uy, ux)
    turb = (fbm(x, y, 4, 4, 1701, 3) - 0.5) * 1.5
    phase = 3.0 * theta + 9.5 * np.log(r + 0.13) + 2.2 * turb
    arms = (0.5 + 0.5 * np.sin(phase)) ** 3.4
    radial = 0.35 + 0.65 * np.exp(-((r / 0.78) ** 2))
    spiral = np.clip(arms * radial + 0.22 * (turb + 0.5) + 0.08, 0.0, 1.0)
    base = smoothstep(0.25, 0.75, fbm(x, y, 6, 6, 1702, 4))
    m = np.maximum(np.abs(ux), np.abs(uy)) * 2.0
    w = 1.0 - smoothstep(0.62, 0.92, m)
    val = w * spiral + (1.0 - w) * base
    return smoothstep(0.12, 0.88, val)


# ---------------------------------------------------------------------------
# Secondary Effect masks (7) — all XY periodic, fine complementary detail
# ---------------------------------------------------------------------------


def ember_secondary(x, y):
    """Fine ember sparks / cellular glow detail."""
    f1, _, cv = voronoi(x, y, 16, 2101, jitter=0.98)
    radius = 0.05 + 0.22 * cv * cv
    spark = np.exp(-((f1 / radius) ** 2)) * (0.25 + 0.75 * cv)
    glow = np.exp(-((f1 / 0.48) ** 2)) * 0.32
    fine = fbm(x, y, 16, 16, 2102, 3)
    val = 0.95 * spark + 0.50 * glow * (0.4 + 0.6 * fine) + 0.18 * fine * (0.4 + 0.6 * cv)
    return smoothstep(0.12, 0.78, np.clip(val, 0.0, 1.0))


def gale_secondary(x, y):
    """Fine wind-ripple / flow detail."""
    warp = (fbm(x, y, 4, 4, 2201, 3) - 0.5) * 0.22
    v = y + warp
    flow1 = fbm(x, v, 4, 22, 2202, 3, persistence=0.55)
    flow2 = fbm(x, v, 8, 36, 2203, 2)
    ripple = ridged(x, v, 4, 16, 2204, 3) ** 3.0
    val = 0.62 * flow1 + 0.28 * flow2 + 0.34 * ripple
    return smoothstep(0.30, 0.85, val)


def rime_secondary(x, y):
    """Fine micro-frost crystal detail."""
    f1, f2, cv = voronoi(x, y, 11, 2301, jitter=0.9)
    edge = f2 - f1
    lines = 1.0 - smoothstep(0.0, 0.07, edge)
    facet = 0.14 + 0.52 * cv
    sparkle = np.exp(-((f1 / (0.08 + 0.10 * cv)) ** 2)) * (0.3 + 0.7 * cv)
    grain = fbm(x, y, 18, 18, 2302, 2)
    val = 0.72 * lines + 0.52 * facet + 0.38 * sparkle + 0.08 * grain
    return smoothstep(0.22, 0.88, np.clip(val, 0.0, 1.0))


def shock_secondary(x, y):
    """Fine filament / arc detail."""
    wx = (fbm(x, y, 5, 5, 2401, 3) - 0.5) * 0.24
    wy = (fbm(x, y, 5, 5, 2402, 3) - 0.5) * 0.24
    r1 = ridged(x + wx, y + wy, 6, 6, 2403, 3)
    r2 = ridged(x - wy * 1.3, y + wx * 1.3, 10, 8, 2404, 2)
    arc1 = smoothstep(0.68, 0.96, r1)
    arc2 = smoothstep(0.72, 0.97, r2)
    val = 0.86 * arc1 + 0.52 * arc2
    return smoothstep(0.10, 0.88, np.clip(val, 0.0, 1.0))


def rend_secondary(x, y):
    """Fine secondary slash / cut detail."""
    u = np.mod(x + y, 1.0)
    v = np.mod(x - y, 1.0)
    warp = (fbm(u, v, 3, 3, 2501, 3) - 0.5) * 0.10
    vw = v + warp
    cut1 = smoothstep(0.56, 0.93, ridged(u, vw, 4, 20, 2502, 3))
    u2, v2 = v, u
    cut2 = smoothstep(0.60, 0.94, ridged(u2, v2 + warp, 5, 18, 2503, 3))
    val = 0.78 * cut1 + 0.36 * cut2
    return smoothstep(0.12, 0.88, np.clip(val, 0.0, 1.0))


def quake_secondary(x, y):
    """Fine gravel / joint fracture detail."""
    f1, f2, cv = voronoi(x, y, 12, 2601, jitter=0.92)
    edge = f2 - f1
    joints = 1.0 - smoothstep(0.0, 0.085, edge)
    gravel = fbm(x, y, 16, 16, 2602, 3, persistence=0.5)
    grit = fbm(x, y, 30, 30, 2603, 2)
    val = 0.78 * joints + 0.30 * gravel + 0.16 * grit + 0.08 * cv
    return smoothstep(0.22, 0.84, np.clip(val, 0.0, 1.0))


def vortex_secondary(x, y):
    """Fine spiral filament detail."""
    ux = np.mod(x, 1.0) - 0.5
    uy = np.mod(y, 1.0) - 0.5
    r = np.hypot(ux, uy) * 2.0
    theta = np.arctan2(uy, ux)
    turb = (fbm(x, y, 5, 5, 2701, 3) - 0.5) * 1.8
    phase1 = 5.0 * theta + 17.0 * np.log(r + 0.10) + 2.8 * turb
    phase2 = 9.0 * theta + 27.0 * np.log(r + 0.07) + 3.4 * turb
    fil1 = (0.5 + 0.5 * np.sin(phase1)) ** 5.0
    fil2 = (0.5 + 0.5 * np.sin(phase2)) ** 6.0
    radial = 0.30 + 0.70 * np.exp(-((r / 0.80) ** 2))
    spiral = np.clip((0.75 * fil1 + 0.45 * fil2) * radial + 0.10, 0.0, 1.0)
    base = smoothstep(0.25, 0.75, fbm(x, y, 9, 9, 2702, 3))
    m = np.maximum(np.abs(ux), np.abs(uy)) * 2.0
    w = 1.0 - smoothstep(0.62, 0.92, m)
    val = w * spiral + (1.0 - w) * base
    return smoothstep(0.14, 0.88, val)


# ---------------------------------------------------------------------------
# Shared shape masks (3)
# ---------------------------------------------------------------------------


def beam_gradient(x, y):
    """Bright vertical core at center X fading to black at edges; constant in Y.

    Periodic in X, uniform in Y.
    """
    dx = np.mod(x, 1.0) - 0.5
    core = np.exp(-((dx / 0.085) ** 2))
    glow = np.exp(-((dx / 0.24) ** 2))
    edge_fade = 1.0 - smoothstep(0.38, 0.5, np.abs(dx))
    val = (0.78 * core + 0.22 * glow) * edge_fade
    return np.clip(val, 0.0, 1.0)


def ring_mask(x, y):
    """Crisp concentric energy ring with soft outer falloff, centered."""
    # coords normalized to [-1, 1] across the texture with center at 63.5
    dx = (x - 0.5) * 2.0
    dy = (y - 0.5) * 2.0
    r = np.hypot(dx, dy)
    main_ring = np.exp(-(((r - 0.58) / 0.038) ** 2))
    inner_ring = 0.34 * np.exp(-(((r - 0.34) / 0.026) ** 2))
    inner_glow = 0.16 * np.exp(-(((r - 0.58) / 0.10) ** 2))
    outer = 0.55 * np.where(
        r >= 0.58,
        np.exp(-((np.clip(r - 0.58, 0.0, None) / 0.135) ** 1.5)),
        0.0,
    )
    val = main_ring + inner_ring + inner_glow + outer
    window = 1.0 - smoothstep(0.78, 0.93, r)
    return np.clip(val * window, 0.0, 1.0)


def slash_mask(x, y):
    """Tapered crescent arc alpha mask, zero at all texture edges."""
    dx = (x - 0.5) * 2.0
    dy = (y - 0.5) * 2.0
    # diagonal slash orientation
    ang = np.deg2rad(-38.0)
    ca, sa = np.cos(ang), np.sin(ang)
    rx = dx * ca - dy * sa
    ry = dx * sa + dy * ca
    # crescent = inside disk A minus inside shifted disk B
    RA, RB = 0.62, 0.60
    ax, ay = -0.05, 0.0
    bx, by = 0.17, 0.02
    sdf_a = np.hypot(rx - ax, ry - ay) - RA
    sdf_b = np.hypot(rx - bx, ry - by) - RB
    sdf = np.maximum(sdf_a, -sdf_b)
    body = 1.0 - smoothstep(-0.060, 0.015, sdf)
    # crisp bright outer edge inside the crescent
    outer_edge = 1.0 - smoothstep(-0.032, 0.004, sdf_a)
    val = np.clip(0.78 * body + 0.30 * outer_edge * body, 0.0, 1.0)
    # guaranteed zero border window
    border = np.minimum.reduce([x, 1.0 - x, y, 1.0 - y])
    win = smoothstep(0.0, 0.045, border)
    return np.clip(val * win, 0.0, 1.0)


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


def check_alpha_mask(name: str, arr: np.ndarray, errors: list[str], png_bytes: bytes) -> None:
    """Validates the RGBA white-RGB / mask-alpha copy used by Iris fallbacks."""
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
                if not np.all(rgba[:, :, :3] == 255):
                    errors.append(f"{name} (alpha copy): RGB channels must be white")
                if not np.array_equal(rgba[:, :, 3], arr):
                    errors.append(f"{name} (alpha copy): alpha channel must match mask luminance")
    except Exception as exc:  # noqa: BLE001
        errors.append(f"{name} (alpha copy): PNG validation failed: {exc}")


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

        rgba = np.empty((N, N, 4), dtype=np.uint8)
        rgba[:, :, :3] = 255
        rgba[:, :, 3] = arr
        alpha_buf = io.BytesIO()
        Image.fromarray(rgba, mode="RGBA").save(alpha_buf, format="PNG", optimize=False)
        alpha_bytes = alpha_buf.getvalue()
        (ALPHA_MASK_DIR / name).write_bytes(alpha_bytes)
        check_alpha_mask(name, arr, errors, alpha_bytes)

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
