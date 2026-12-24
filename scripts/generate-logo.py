#!/usr/bin/env python3
"""Generate every Easy Dev icon from packaging/logo-source.jpg.b64.

The uploaded source is a portrait JPEG with the square silver-e icon centered
on white. Keeping the small source as text lets CI regenerate the exact same
Android, Windows, packaging and site icons before each build.
Requires Pillow (workflows install it).
"""
import base64
import io
from pathlib import Path

from PIL import Image, ImageDraw, ImageEnhance, ImageFilter

ROOT = Path(__file__).resolve().parents[1]
raw = base64.b64decode((ROOT / "packaging/logo-source.jpg.b64").read_text())
src = Image.open(io.BytesIO(raw)).convert("RGB")
# Detected icon bbox in the 184x244 upload: x 8..161, y 52..204.
icon = src.crop((8, 52, 162, 205)).resize((1024, 1024), Image.LANCZOS)
icon = ImageEnhance.Contrast(icon).enhance(1.03)
icon = icon.filter(ImageFilter.UnsharpMask(radius=2, percent=65, threshold=2)).convert("RGBA")
mask = Image.new("L", (1024, 1024), 0)
ImageDraw.Draw(mask).rounded_rectangle((2, 2, 1021, 1021), radius=185, fill=255)
icon.putalpha(mask)


def save(image, relative, size=None):
    path = ROOT / relative
    path.parent.mkdir(parents=True, exist_ok=True)
    out = image.resize((size, size), Image.LANCZOS) if size else image
    out.save(path, optimize=True)


for path in [
    "packages/desktop/build/icon.png",
    "packaging/icon.png",
    "packages/mobile/resources/icon.png",
]:
    save(icon, path, 1024)

opaque = Image.new("RGBA", (1024, 1024), (0, 0, 0, 255))
opaque.alpha_composite(icon)
for path, size in [
    ("packages/companion/src/main/resources/static/logo.png", 512),
    ("packages/companion/src/main/resources/static/apple-touch-icon.png", 180),
    ("packages/companion/src/main/resources/static/favicon.png", 64),
]:
    save(opaque.convert("RGB"), path, size)

for path in ["packages/desktop/build/icon.ico", "packaging/icon.ico"]:
    icon.save(
        ROOT / path,
        format="ICO",
        sizes=[(16, 16), (24, 24), (32, 32), (48, 48), (64, 64), (128, 128), (256, 256)],
    )

round_icon = opaque.copy()
round_mask = Image.new("L", (1024, 1024), 0)
ImageDraw.Draw(round_mask).ellipse((0, 0, 1023, 1023), fill=255)
round_icon.putalpha(round_mask)

foreground = Image.new("RGBA", (1024, 1024), (0, 0, 0, 0))
foreground.alpha_composite(icon.resize((840, 840), Image.LANCZOS), (92, 92))

for root in [
    "packages/mobile-native/app/src/main/res",
    "packages/mobile/android/app/src/main/res",
]:
    for density, size in {
        "mdpi": 48,
        "hdpi": 72,
        "xhdpi": 96,
        "xxhdpi": 144,
        "xxxhdpi": 192,
    }.items():
        base = f"{root}/mipmap-{density}"
        save(icon, f"{base}/ic_launcher.png", size)
        save(round_icon, f"{base}/ic_launcher_round.png", size)
        save(foreground, f"{base}/ic_launcher_foreground.png", size)

print("Easy Dev logo icons generated")
