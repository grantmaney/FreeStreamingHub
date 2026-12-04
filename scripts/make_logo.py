"""
Draws Box Seat's app icon and TV banner (original art, made here). Run: python scripts/make_logo.py

The mark: four screens in a 2x2 grid (Multi-View), the top-left one lit in scoreboard amber with
a play triangle: your seat, the game you're watching. Graphite like the app's Default theme.
Writes:
  app/src/main/res/mipmap-*/ic_launcher.png    48-192 px (the TV's app list and the PC window)
  app/src/main/res/drawable-xhdpi/tv_banner.png 640x360 (the Google TV apps row)
"""
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parent.parent
RES = ROOT / "app/src/main/res"
FONT = RES / "font/manrope.ttf"

INK = (11, 14, 19)
SURFACE = (24, 29, 40)
TILE = (42, 49, 64)
AMBER = (242, 179, 61)
TEXT = (238, 241, 246)
DIM = (169, 177, 191)
S = 4  # supersampling


def mark(draw, x, y, size):
    """The 2x2 grid of screens, [size] wide, top-left corner at (x, y)."""
    gap = size * 0.09
    t = (size - gap) / 2
    r = t * 0.2
    for i in range(2):
        for j in range(2):
            x0 = x + i * (t + gap)
            y0 = y + j * (t + gap)
            lit = i == 0 and j == 0
            draw.rounded_rectangle([x0, y0, x0 + t, y0 + t], radius=r, fill=AMBER if lit else TILE)
            if lit:
                # Play triangle, optically centered (nudged right).
                cx, cy, h = x0 + t * 0.53, y0 + t / 2, t * 0.36
                draw.polygon([(cx - h * 0.42, cy - h / 2), (cx - h * 0.42, cy + h / 2), (cx + h * 0.5, cy)], fill=INK)


def background(w, h, radius=0):
    img = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    grad = Image.new("RGBA", (w, h))
    gd = ImageDraw.Draw(grad)
    for yy in range(h):
        k = yy / max(1, h - 1)
        c = tuple(round(SURFACE[i] + (INK[i] - SURFACE[i]) * k) for i in range(3))
        gd.line([(0, yy), (w, yy)], fill=c + (255,))
    mask = Image.new("L", (w, h), 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, w - 1, h - 1], radius=radius, fill=255)
    img.paste(grad, (0, 0), mask)
    return img


def icon(px):
    n = px * S
    img = background(n, n, radius=int(n * 0.22))
    m = n * 0.56
    mark(ImageDraw.Draw(img), (n - m) / 2, (n - m) / 2, m)
    return img.resize((px, px), Image.LANCZOS)


def font(weight, size):
    f = ImageFont.truetype(str(FONT), size)
    try:
        f.set_variation_by_axes([weight])
    except Exception:
        pass
    return f


def banner():
    w, h = 640 * S, 360 * S
    img = background(w, h).convert("RGB")
    d = ImageDraw.Draw(img)
    m = h * 0.40
    bold, light = font(800, int(h * 0.20)), font(400, int(h * 0.20))
    w1 = d.textlength("box", font=bold)
    w2 = d.textlength("seat", font=light)
    gap = h * 0.09
    total = m + gap + w1 + h * 0.025 + w2
    x = (w - total) / 2
    mark(d, x, (h - m) / 2, m)
    tx = x + m + gap
    # Baseline so the lowercase x-height sits centered on the mark.
    ty = h / 2 - h * 0.135
    d.text((tx, ty), "box", font=bold, fill=TEXT)
    d.text((tx + w1 + h * 0.025, ty), "seat", font=light, fill=DIM)
    return img.resize((640, 360), Image.LANCZOS)


for folder, px in {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}.items():
    icon(px).save(RES / f"mipmap-{folder}/ic_launcher.png", optimize=True)
banner().save(RES / "drawable-xhdpi/tv_banner.png", optimize=True)
icon(512).save(ROOT / "scripts/logo_preview.png")
print("icons, banner and scripts/logo_preview.png written")
