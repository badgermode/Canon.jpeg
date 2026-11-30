#!/usr/bin/env python3
"""
Builds the app icon's adaptive-icon foreground from tools/icon/chi-rho-source.png.

The source is a dark Chi-Rho on a transparent background; its alpha channel is
used as the shape and filled with the app's ink colour. The symbol is scaled so
that its farthest points stay inside the 66dp "safe zone" circle that every
launcher shape leaves visible, and written for each screen density.

    pip install pillow && python tools/icon/make_icon.py
"""
import math
from pathlib import Path

from PIL import Image

HERE = Path(__file__).resolve().parent
RES = HERE.parent.parent / "app" / "src" / "main" / "res"
INK = (0x2B, 0x26, 0x22)
CANVAS_DP = 108
SAFE_RADIUS_DP = 32.0          # a little inside the 33dp safe-zone radius
DENSITIES = {"mdpi": 1, "hdpi": 1.5, "xhdpi": 2, "xxhdpi": 3, "xxxhdpi": 4}

src = Image.open(HERE / "chi-rho-source.png").convert("RGBA")
alpha = src.getchannel("A")
bbox = alpha.getbbox()
alpha = alpha.crop(bbox)
w, h = alpha.size

# farthest opaque pixel from the glyph's centre decides the scale
cx, cy = w / 2, h / 2
px = alpha.load()
r_max = 0.0
for y in range(0, h, 2):
    for x in range(0, w, 2):
        if px[x, y] > 40:
            r_max = max(r_max, math.hypot(x - cx, y - cy))
scale_dp = SAFE_RADIUS_DP / r_max          # dp per source pixel
glyph_h_dp = h * scale_dp
print(f"glyph {w}x{h}px, farthest point {r_max:.0f}px -> height {glyph_h_dp:.1f}dp of {CANVAS_DP}dp")

for name, d in DENSITIES.items():
    size = round(CANVAS_DP * d)
    gw, gh = max(1, round(w * scale_dp * d)), max(1, round(h * scale_dp * d))
    mask = alpha.resize((gw, gh), Image.LANCZOS)
    glyph = Image.new("RGBA", (gw, gh), INK + (0,))
    glyph.putalpha(mask)
    canvas = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    canvas.alpha_composite(glyph, ((size - gw) // 2, (size - gh) // 2))
    out = RES / f"mipmap-{name}" / "ic_launcher_foreground.png"
    out.parent.mkdir(parents=True, exist_ok=True)
    canvas.save(out, optimize=True)
    print("wrote", out.relative_to(RES.parent.parent.parent.parent), size, "px")
