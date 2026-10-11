"""
Draws the pixel-art backgrounds for the themes (original art, made here; nothing is copied from
any game or film). Writes to app/src/main/res/drawable-nodpi/. Run: python scripts/make_theme_art.py

Stardew Valley (inspired): a bright day on a farm at 384x216, shown scaled 5x with no smoothing
(1920x1080 on the TV), so every pixel is a crisp block like the game's sprites.
  bg_stardew.png         sky, hills, tree line, field, crops, fence, farmhouse
  bg_stardew_clouds.png  puffy clouds on a transparent strip twice the screen width, scrolled slowly
Star Wars (inspired): bg_starwars.jpg, a 1920x1080 starfield with nebulae and a ringed planet,
drawn once here instead of on every frame on the TV.
"""
import math
import random
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter

OUT = Path(__file__).resolve().parent.parent / "app/src/main/res/drawable-nodpi"
OUT.mkdir(parents=True, exist_ok=True)
W, H = 384, 216


def hexc(s):
    s = s.lstrip("#")
    return tuple(int(s[i:i + 2], 16) for i in (0, 2, 4))


def lerp(a, b, t):
    return tuple(round(a[i] + (b[i] - a[i]) * t) for i in range(3))


# ---------------------------------------------------------------- Stardew: farm by day
def stardew():
    rnd = random.Random(3)
    img = Image.new("RGB", (W, H))
    px = img.load()
    # Sky in flat bands (pixel art has no smooth gradients), bright blue to aqua at the horizon.
    sky = [hexc(c) for c in ("2F8FE8", "3A9DEE", "47ABF0", "55B9F1", "62C6EF", "72D3EC", "84DFE6", "97E9DF")]
    horizon = 132
    for y in range(horizon):
        band = min(len(sky) - 1, int(y / horizon * len(sky)))
        for x in range(W):
            px[x, y] = sky[band]
    d = ImageDraw.Draw(img)

    # Far hills: soft blue-green, then a nearer green ridge.
    def ridge(base, amp, freq, phase, color, rough=2):
        for x in range(W):
            y0 = int(base + amp * math.sin(x / W * freq * math.tau + phase) + rnd.randint(0, rough) * 0)
            for y in range(y0, H):
                px[x, y] = color

    ridge(118, 7, 1.6, 0.4, hexc("7CB9B0"))
    ridge(124, 5, 2.7, 2.0, hexc("5E9E86"))
    # Tree line: rounded canopies, a lit top edge and a shaded underside.
    canopy, lit, shade = hexc("2E7A3A"), hexc("4A9A44"), hexc("1F5A2C")
    x = -6
    while x < W + 6:
        r = rnd.randint(6, 10)
        cx, cy = x, 128 + rnd.randint(-2, 3)
        d.ellipse([cx - r, cy - r, cx + r, cy + r], fill=canopy)
        d.arc([cx - r, cy - r, cx + r, cy + r], 200, 330, fill=lit, width=2)
        x += r + rnd.randint(2, 6)
    d.rectangle([0, 132, W, 138], fill=shade)
    # Field: grass with flecks.
    grass, g_dark, g_light = hexc("6DBB3C"), hexc("5AA632"), hexc("86CC4E")
    d.rectangle([0, 138, W, H], fill=grass)
    for _ in range(900):
        gx, gy = rnd.randrange(W), rnd.randrange(139, H)
        px[gx, gy] = g_dark if rnd.random() < 0.6 else g_light
    # Tilled soil with rows of crops, bottom right (the left side is kept calm: text sits there).
    soil, soil_dark = hexc("8A5A32"), hexc("6E4424")
    d.rectangle([214, 168, 362, 206], fill=soil)
    for row in range(5):
        y = 171 + row * 7
        d.line([216, y + 4, 360, y + 4], fill=soil_dark)
        for cx in range(220, 358, 9):
            kind = (row + cx // 9) % 3
            if kind == 0:   # sprout
                px[cx, y + 2] = hexc("4FA83A"); px[cx - 1, y + 1] = hexc("6FCB4A"); px[cx + 1, y + 1] = hexc("6FCB4A")
            elif kind == 1:  # leafy crop
                d.rectangle([cx - 2, y - 1, cx + 2, y + 2], fill=hexc("3E9A34"))
                px[cx, y - 2] = hexc("7AD655")
            else:            # ripe pumpkin-orange crop
                d.rectangle([cx - 2, y, cx + 1, y + 2], fill=hexc("E8862A"))
                px[cx - 1, y - 1] = hexc("3E9A34")
    # Wooden fence across the field.
    post, post_dark, rail = hexc("A8662E"), hexc("6E3C17"), hexc("C07A3A")
    fy = 152
    d.rectangle([0, fy + 2, W, fy + 3], fill=rail)
    d.rectangle([0, fy + 7, W, fy + 8], fill=rail)
    d.line([0, fy + 4, W, fy + 4], fill=post_dark)
    for fx in range(4, W, 16):
        d.rectangle([fx, fy - 2, fx + 2, fy + 11], fill=post)
        d.line([fx + 3, fy - 1, fx + 3, fy + 11], fill=post_dark)
        px[fx + 1, fy - 3] = post
    # Farmhouse, right side.
    hx, hy = 300, 120
    d.rectangle([hx, hy + 12, hx + 40, hy + 34], fill=hexc("C98B4A"))       # wall
    for wy in range(hy + 14, hy + 34, 3):
        d.line([hx, wy, hx + 40, wy], fill=hexc("B0763C"))                     # planks
    d.polygon([(hx - 4, hy + 13), (hx + 20, hy - 2), (hx + 44, hy + 13)], fill=hexc("B03A2E"))  # roof
    d.line([(hx - 4, hy + 13), (hx + 20, hy - 2)], fill=hexc("8A2A22"))
    d.line([(hx + 20, hy - 2), (hx + 44, hy + 13)], fill=hexc("8A2A22"))
    d.rectangle([hx + 16, hy + 22, hx + 24, hy + 34], fill=hexc("6E3C17"))  # door
    d.rectangle([hx + 5, hy + 18, hx + 12, hy + 24], fill=hexc("9BD8F0"))   # window
    d.rectangle([hx + 28, hy + 18, hx + 35, hy + 24], fill=hexc("9BD8F0"))
    d.rectangle([hx + 30, hy - 2, hx + 34, hy + 6], fill=hexc("7A7A7A"))    # chimney
    # A few flowers in the grass.
    for _ in range(40):
        fx, fy2 = rnd.randrange(40, 200), rnd.randrange(160, 214)
        px[fx, fy2] = rnd.choice([hexc("F6E05E"), hexc("F28AB0"), hexc("FFFFFF")])
    img.save(OUT / "bg_stardew.png", optimize=True)


def cloud(d, cx, cy, size, rnd):
    """A puffy pixel cloud: overlapping round puffs, white with a light-blue shaded underside."""
    white, shade = hexc("EAF5FE"), hexc("C1E0FD")
    puffs = [(cx + rnd.randint(-size, size), cy + rnd.randint(-size // 3, size // 4), rnd.randint(size // 2, size)) for _ in range(6)]
    for x, y, r in puffs:
        d.ellipse([x - r, y - r + 2, x + r, y + r + 2], fill=shade + (255,))
    for x, y, r in puffs:
        d.ellipse([x - r, y - r, x + r, y + r - 2], fill=white + (255,))
    d.rectangle([cx - size - 2, cy + size // 3, cx + size + 2, cy + size // 3 + 2], fill=shade + (255,))


def stardew_clouds():
    rnd = random.Random(9)
    strip = Image.new("RGBA", (W * 2, H), (0, 0, 0, 0))
    d = ImageDraw.Draw(strip)
    # Clouds stay in the middle of the sky (y 40-100), away from the top bar's text.
    x = 20
    while x < W * 2 - 30:
        cloud(d, x, rnd.randint(46, 98), rnd.randint(7, 13), rnd)
        x += rnd.randint(70, 120)
    strip.save(OUT / "bg_stardew_clouds.png", optimize=True)


# ---------------------------------------------------------------- Star Wars: deep space
def starwars():
    rnd = random.Random(42)
    SW, SH = 1920, 1080
    img = Image.new("RGB", (SW, SH), hexc("04050A"))
    # Nebulae: big soft blobs, blurred.
    neb = Image.new("RGB", (SW // 4, SH // 4), (0, 0, 0))
    nd = ImageDraw.Draw(neb)
    for cx, cy, r, col in [(90, 60, 90, (40, 26, 70)), (330, 190, 110, (16, 34, 70)), (420, 40, 60, (50, 20, 40))]:
        nd.ellipse([cx - r, cy - r, cx + r, cy + r], fill=col)
    neb = neb.filter(ImageFilter.GaussianBlur(28)).resize((SW, SH), Image.BILINEAR)
    img = Image.blend(img, neb, 0.55)
    d = ImageDraw.Draw(img)
    # Stars: many faint, a few bright with a cross glint. Kept dim so text on top always wins.
    for _ in range(1400):
        x, y = rnd.randrange(SW), rnd.randrange(SH)
        b = int(60 + rnd.random() ** 3 * 150)
        warm = rnd.random() < 0.15
        d.point((x, y), fill=(b, int(b * (0.92 if warm else 1)), int(b * (0.75 if warm else 1))))
    for _ in range(30):
        # Bright glinting stars only on the right and in the bottom margin, away from text.
        x, y = (rnd.randrange(int(SW * 0.6), SW), rnd.randrange(SH)) if rnd.random() < 0.8 else (rnd.randrange(SW), rnd.randrange(int(SH * 0.92), SH))
        d.ellipse([x - 1, y - 1, x + 1, y + 1], fill=(225, 230, 240))
        d.line([x - 5, y, x + 5, y], fill=(110, 120, 140))
        d.line([x, y - 5, x, y + 5], fill=(110, 120, 140))
    # Ringed planet, half off the bottom-right corner.
    pcx, pcy, pr = int(SW * 0.9), int(SH * 1.03), int(SH * 0.34)
    planet = Image.new("RGBA", (SW, SH), (0, 0, 0, 0))
    pd = ImageDraw.Draw(planet)
    for i in range(pr, 0, -2):
        t = i / pr
        col = lerp(hexc("3A5A8C"), hexc("070A12"), min(1, (1 - t) * 0.2 + max(0, (pcx - pcx) / pr)))
        pd.ellipse([pcx - i - int((1 - t) * pr * 0.3), pcy - i - int((1 - t) * pr * 0.3), pcx + i - int((1 - t) * pr * 0.3), pcy + i - int((1 - t) * pr * 0.3)], fill=lerp(hexc("0A0F1C"), hexc("456CA8"), t ** 3) + (255,))
    img.paste(planet, (0, 0), planet)
    ring = Image.new("RGBA", (SW, SH), (0, 0, 0, 0))
    rd = ImageDraw.Draw(ring)
    rd.ellipse([pcx - int(pr * 1.8), pcy - int(pr * 0.3), pcx + int(pr * 1.8), pcy + int(pr * 0.3)], outline=(79, 195, 247, 90), width=4)
    rd.ellipse([pcx - int(pr * 2.0), pcy - int(pr * 0.36), pcx + int(pr * 2.0), pcy + int(pr * 0.36)], outline=(79, 195, 247, 45), width=2)
    ring = ring.rotate(14, center=(pcx, pcy))
    img.paste(ring, (0, 0), ring)
    img.save(OUT / "bg_starwars.jpg", quality=86, optimize=True)


stardew()
stardew_clouds()
starwars()
for f in ("bg_stardew.png", "bg_stardew_clouds.png", "bg_starwars.jpg"):
    print(f, (OUT / f).stat().st_size, "bytes")
