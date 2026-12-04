"""
Draws Sports LIVE's app icon and TV banner (original art, made here). Run: python scripts/make_logo.py

The mark: a white play button with a red "on air" dot and a broadcast ring at its top right:
a game, live. Graphite like the app's Default theme; the red is the app's live red.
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
SURFACE = (26, 31, 43)
TEXT = (238, 241, 246)
RED = (214, 58, 47)
S = 4  # supersampling


def rounded_triangle(draw, cx, cy, h, fill):
    """A play triangle with softened corners (drawn as a polygon plus corner circles)."""
    r = h * 0.11
    pts = [(cx - h * 0.40, cy - h / 2), (cx - h * 0.40, cy + h / 2), (cx + h * 0.48, cy)]
    # Inset the corners by r, fill, then round them.
    import math
    def toward(p, q, d):
        dx, dy = q[0] - p[0], q[1] - p[1]
        L = math.hypot(dx, dy)
        return (p[0] + dx / L * d, p[1] + dy / L * d)
    centroid = (sum(p[0] for p in pts) / 3, sum(p[1] for p in pts) / 3)
    inner = [toward(p, centroid, r * 2.0) for p in pts]
    draw.polygon(pts, fill=fill)
    for p, q in zip(pts, inner):
        # Cut the sharp tip and replace it with a circle.
        draw.ellipse([q[0] - r, q[1] - r, q[0] + r, q[1] + r], fill=fill)
    return pts


def mark(img, x, y, size):
    """The mark in a [size] square at (x, y): play button + live dot with a broadcast ring."""
    d = ImageDraw.Draw(img)
    h = size * 0.62
    cx, cy = x + size * 0.47, y + size * 0.55
    # Soft-cornered triangle: draw big, mask corners by redrawing with a rounded join.
    tri = Image.new("L", img.size, 0)
    td = ImageDraw.Draw(tri)
    pts = [(cx - h * 0.40, cy - h / 2), (cx - h * 0.40, cy + h / 2), (cx + h * 0.48, cy)]
    td.polygon(pts, fill=255)
    td.line(pts + [pts[0]], fill=255, width=int(h * 0.16), joint="curve")
    for p in pts:
        r = h * 0.08
        td.ellipse([p[0] - r, p[1] - r, p[0] + r, p[1] + r], fill=255)
    img.paste(TEXT + (255,) if img.mode == "RGBA" else TEXT, (0, 0), tri)
    # Live dot + ring, top right.
    dx, dy, r = x + size * 0.80, y + size * 0.20, size * 0.085
    ring = r * 1.95
    w = max(1, int(size * 0.035))
    d.arc([dx - ring, dy - ring, dx + ring, dy + ring], start=200, end=340, fill=RED, width=w)
    d.arc([dx - ring, dy - ring, dx + ring, dy + ring], start=20, end=160, fill=RED, width=w)
    d.ellipse([dx - r, dy - r, dx + r, dy + r], fill=RED)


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
    m = n * 0.66
    mark(img, (n - m) / 2, (n - m) / 2, m)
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
    img = background(w, h)
    d = ImageDraw.Draw(img)
    m = h * 0.36
    word = font(800, int(h * 0.19))
    live = font(800, int(h * 0.105))
    ww = d.textlength("Sports", font=word)
    lw = d.textlength("LIVE", font=live)
    padx, pady = h * 0.035, h * 0.02
    pill_w = lw + padx * 2
    gap, gap2 = h * 0.07, h * 0.035
    total = m + gap + ww + gap2 + pill_w
    x = (w - total) / 2
    mark(img, x, (h - m) / 2, m)
    tx = x + m + gap
    # Center the word's cap height on the banner's middle.
    top, bottom = word.getbbox("S")[1], word.getbbox("S")[3]
    ty = h / 2 - (top + bottom) / 2
    d.text((tx, ty), "Sports", font=word, fill=TEXT)
    # LIVE in a red pill, sitting on the same middle line.
    px0 = tx + ww + gap2
    lt, lb = live.getbbox("LIVE")[1], live.getbbox("LIVE")[3]
    ph = (lb - lt) + pady * 2 + h * 0.03
    py0 = h / 2 - ph / 2
    d.rounded_rectangle([px0, py0, px0 + pill_w, py0 + ph], radius=h * 0.03, fill=RED)
    d.text((px0 + padx, h / 2 - (lt + lb) / 2), "LIVE", font=live, fill=(255, 255, 255))
    return img.convert("RGB").resize((640, 360), Image.LANCZOS)


if __name__ == "__main__":
    for folder, px in {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}.items():
        icon(px).save(RES / f"mipmap-{folder}/ic_launcher.png", optimize=True)
    banner().save(RES / "drawable-xhdpi/tv_banner.png", optimize=True)
    print("icons and banner written")
