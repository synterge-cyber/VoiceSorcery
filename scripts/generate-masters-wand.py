#!/usr/bin/env python3
"""Generate the original 16x16 Master's Wand sprite (stdlib only)."""
import struct
import zlib
from pathlib import Path

W = H = 16
PALETTE = {
    "v": (38, 23, 64),    # obsidian shaft shadow
    "p": (71, 43, 110),   # obsidian shaft
    "l": (150, 110, 196), # violet pommel glint
    "g": (124, 82, 26),   # dark gold
    "G": (226, 180, 70),  # gold
    "Y": (252, 224, 128), # bright gold
    "c": (92, 166, 228),  # deep crystal cyan
    "C": (140, 224, 250), # crystal cyan
    "B": (210, 250, 255), # ice cyan light
    "x": (255, 255, 255), # white crystal core
}
ART = [
    ".......Ygggg....",
    ".......gGGGG..Y.",
    "......YG..B..Y..",
    "......gG.CxB....",
    ".....YgGcBxCcGg.",
    ".....ggG.cCc.Gg.",
    "......YG..c..GY.",
    ".......gGGGGGg..",
    ".......vpGGgY...",
    "......vpp.......",
    ".....vYGv.......",
    "....vppv........",
    "...vYGv.........",
    "..vppv..........",
    ".vGYv...........",
    ".l..............",
]


def chunk(tag, data):
    return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF)


assert len(ART) == H and all(len(row) == W for row in ART)
raw = bytearray()
for row in ART:
    raw.append(0)
    for ch in row:
        if ch == ".":
            raw.extend((0, 0, 0, 0))
        else:
            raw.extend((*PALETTE[ch], 255))
png = b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", W, H, 8, 6, 0, 0, 0)) + chunk(b"IDAT", zlib.compress(bytes(raw), 9)) + chunk(b"IEND", b"")
out = Path(__file__).resolve().parent.parent / "src/main/resources/assets/voicesorcery/textures/item/masters_wand.png"
out.write_bytes(png)
print("wrote", out, len(png), "bytes")
