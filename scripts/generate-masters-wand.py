#!/usr/bin/env python3
"""Generate the original 32x32 Master's Wand sprite (stdlib only)."""
import struct
import zlib
from pathlib import Path

W = H = 32
PX = [[(0, 0, 0, 0) for _ in range(W)] for _ in range(H)]


def put(x, y, rgb, a=255):
    if 0 <= x < W and 0 <= y < H:
        PX[y][x] = (rgb[0], rgb[1], rgb[2], a)


def line(x0, y0, x1, y1, rgb, thick=1):
    steps = max(abs(x1 - x0), abs(y1 - y0), 1)
    for i in range(steps + 1):
        x = round(x0 + (x1 - x0) * i / steps)
        y = round(y0 + (y1 - y0) * i / steps)
        for dx in range(thick):
            for dy in range(thick):
                put(x + dx, y + dy, rgb)


def ring(cx, cy, r, rgb, inner=0):
    for y in range(H):
        for x in range(W):
            d = ((x - cx) ** 2 + (y - cy) ** 2) ** 0.5
            if inner <= d <= r:
                put(x, y, rgb)


# Dark obsidian-violet shaft (lower-left to upper-right, 3px wide).
line(4, 29, 19, 14, (17, 10, 30), 3)
line(5, 28, 19, 14, (38, 23, 64), 2)
line(6, 27, 18, 15, (71, 43, 110), 1)
# Wrapped grip bands near the base.
for i, (x, y) in enumerate([(5, 27), (7, 25), (9, 23), (11, 21)]):
    put(x, y, (196, 154, 66) if i % 2 == 0 else (120, 86, 34))
    put(x + 1, y + 1, (236, 202, 110) if i % 2 == 0 else (150, 110, 48))
# Gold collar at the head junction.
line(17, 16, 20, 13, (228, 188, 84), 2)
line(18, 17, 21, 14, (128, 88, 30), 1)

# Ornate gold crescent/prong head (asymmetric, opening up-right).
ring(23, 9, 8.2, (226, 180, 70), 6.3)
ring(23, 9, 6.3, (124, 82, 26), 5.5)
ring(24, 9, 7.5, (252, 224, 128), 6.8)
# Crescent cut-out: erase part of the ring so it opens around the crystal.
for y in range(4, 12):
    for x in range(22, 30):
        if ((x - 25) ** 2 + (y - 8) ** 2) ** 0.5 <= 4.4:
            put(x, y, (0, 0, 0, 0))
# Gold prongs/claws bracing the crystal.
for (x, y) in [(19, 4), (18, 5), (18, 6), (19, 8), (20, 10), (21, 12), (23, 13),
               (25, 13), (28, 12), (29, 10), (30, 8), (29, 6), (27, 4)]:
    put(x, y, (246, 208, 100))
    put(x, y + 1, (132, 88, 28))

# Prismatic cyan-white crystal core.
for (x, y, c) in [
    (22, 6, (200, 250, 255)), (23, 6, (236, 255, 255)), (24, 6, (160, 230, 250)),
    (21, 7, (140, 224, 250)), (22, 7, (250, 255, 255)), (23, 7, (255, 255, 255)),
    (24, 7, (190, 244, 255)), (25, 7, (112, 198, 240)),
    (21, 8, (100, 188, 238)), (22, 8, (210, 250, 255)), (23, 8, (255, 255, 255)),
    (24, 8, (210, 248, 255)), (25, 8, (96, 176, 234)),
    (22, 9, (126, 208, 246)), (23, 9, (210, 250, 255)), (24, 9, (146, 220, 248)),
    (23, 10, (92, 166, 228)),
]:
    put(x, y, c)
# Small gold orbit rings around the crystal.
for (x, y) in [(20, 9), (21, 11), (25, 11), (27, 8), (26, 5), (20, 6)]:
    put(x, y, (255, 230, 140))
# Subtle sparkle mica on the shaft and head.
for (x, y, c) in [(8, 29, (150, 116, 196)), (14, 21, (110, 82, 158)),
                  (16, 18, (176, 140, 228)), (28, 3, (255, 246, 190))]:
    put(x, y, c)


def chunk(tag, data):
    return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF)


raw = bytearray()
for row in PX:
    raw.append(0)
    for r, g, b, a in row:
        raw.extend((r, g, b, a))
png = b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", W, H, 8, 6, 0, 0, 0)) + chunk(b"IDAT", zlib.compress(bytes(raw), 9)) + chunk(b"IEND", b"")
out = Path(__file__).resolve().parent.parent / "src/main/resources/assets/voicesorcery/textures/item/masters_wand.png"
out.write_bytes(png)
print("wrote", out, len(png), "bytes")
