#!/usr/bin/env python3
"""Generate legacy launcher PNGs (pre-API-26) from the vector design.

The repository ships only vector/SVG icon sources
(app/src/main/res/drawable/ic_launcher_*.xml, assets/icon.svg).
Android 7.x (API 24-25, lite edition) cannot use adaptive icons, so
build.sh runs this script to rasterise the same "L + compass needle"
mark into build/generated-res/mipmap-*/ at build time. The PNGs are
build output and are never committed. Standard library only.

Usage: generate_launcher_icons.py <output-res-dir>
"""
import math
import pathlib
import struct
import sys
import zlib

# (density dir, pixel size)
DENSITIES = [
    ("mipmap-mdpi", 48),
    ("mipmap-hdpi", 72),
    ("mipmap-xhdpi", 96),
    ("mipmap-xxhdpi", 144),
    ("mipmap-xxxhdpi", 192),
]

# Design space is 108x108, matching the vector drawables.
L_POLYGON = [(30.7, 27.2), (41.1, 27.2), (41.1, 72.7),
             (78.4, 72.7), (78.4, 83.5), (30.7, 83.5)]
NEEDLE_A = [(52.6, 64.9), (72.8, 51.0), (65.0, 66.2)]
NEEDLE_B = [(52.6, 64.9), (65.0, 66.2), (46.5, 74.8)]

VARIANTS = {
    # name: (background, L colour, needle A, needle B, round?)
    "ic_launcher": ((250, 250, 248), (16, 19, 26), (107, 114, 128), (16, 19, 26), False),
    "ic_launcher_round": ((250, 250, 248), (16, 19, 26), (107, 114, 128), (16, 19, 26), True),
    "ic_launcher_dark": ((16, 19, 26), (250, 250, 248), (154, 163, 178), (201, 206, 214), False),
    "ic_launcher_dark_round": ((16, 19, 26), (250, 250, 248), (154, 163, 178), (201, 206, 214), True),
}


def inside_polygon(x, y, polygon):
    inside = False
    n = len(polygon)
    for i in range(n):
        x1, y1 = polygon[i]
        x2, y2 = polygon[(i + 1) % n]
        if (y1 > y) != (y2 > y):
            if x < (x2 - x1) * (y - y1) / (y2 - y1) + x1:
                inside = not inside
    return inside


def render(size, bg, l_colour, needle_a, needle_b, round_icon):
    rows = []
    scale = 108.0 / size
    for py in range(size):
        row = []
        y = (py + 0.5) * scale
        for px in range(size):
            x = (px + 0.5) * scale
            if round_icon and math.hypot(x - 54, y - 54) > 54:
                row.append((0, 0, 0, 0))
                continue
            colour = bg
            if inside_polygon(x, y, L_POLYGON):
                colour = l_colour
            if inside_polygon(x, y, NEEDLE_A):
                colour = needle_a
            if inside_polygon(x, y, NEEDLE_B):
                colour = needle_b
            row.append(colour + (255,))
        rows.append(row)
    return rows


def png_bytes(width, height, rows):
    raw = b"".join(
        b"\x00" + b"".join(bytes(pixel) for pixel in row) for row in rows)

    def chunk(kind, data):
        return (struct.pack(">I", len(data)) + kind + data
                + struct.pack(">I", zlib.crc32(kind + data) & 0xFFFFFFFF))

    ihdr = struct.pack(">IIBBBBB", width, height, 8, 6, 0, 0, 0)
    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", ihdr)
            + chunk(b"IDAT", zlib.compress(raw, 9)) + chunk(b"IEND", b""))


def main():
    if len(sys.argv) != 2:
        raise SystemExit("usage: generate_launcher_icons.py <output-res-dir>")
    out_root = pathlib.Path(sys.argv[1])
    for density, size in DENSITIES:
        for name, (bg, l_colour, na, nb, round_icon) in VARIANTS.items():
            dest = out_root / density / (name + ".png")
            dest.parent.mkdir(parents=True, exist_ok=True)
            dest.write_bytes(png_bytes(
                size, size, render(size, bg, l_colour, na, nb, round_icon)))
    print("launcher PNGs generated under", out_root)


if __name__ == "__main__":
    main()
