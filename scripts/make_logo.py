"""
Draws Sports LIVE's app icon, TV banner and desktop icons (original art, made here).
Run: python scripts/make_logo.py

The mark: "Four sports", four dark tiles holding a football, a basketball, a hockey puck and a
baseball in flat clipart colours, with a red live dot. Designed on the 2026-12-14 logo canvas.
Two drawings of it:
  detailed: laces, seams and stitches, for 48 px and up
  bold:     the same balls with only their biggest marks, for 32 px and down (and the in-app
            LogoMark in HubUi.kt, which draws the bold one at ~26 dp)
Writes:
  app/src/main/res/mipmap-*/ic_launcher.png      48-192 px (the TV's app list)
  app/src/main/res/drawable-xhdpi/tv_banner.png  640x360 (the Google TV apps row)
  desktop/src/main/resources/logo_window.png     64 px bold (the PC window and taskbar)
  desktop/src/main/resources/HubSports.ico       256/48 detailed + 32/24/16 bold (PC shortcuts)
"""
import math
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parent.parent
RES = ROOT / "app/src/main/res"
DESK = ROOT / "desktop/src/main/resources"
FONT = RES / "font/manrope.ttf"

INK = (11, 14, 19)
SURFACE = (20, 24, 33)        # #141821, the icon's square
TILE = (29, 34, 48)           # #1D2230
TEXT = (238, 241, 246)
RED = (214, 58, 47)           # the app's live red
LEATHER = (139, 74, 38)       # #8B4A26
ORANGE = (232, 119, 46)       # #E8772E
SEAM = (42, 22, 8)            # #2A1608
PUCK = (10, 12, 16)
PUCK_TOP = (43, 48, 56)
RIM = (107, 114, 128)
WHITE = (255, 255, 255)
STITCH = (208, 49, 45)        # #D0312D
S = 4  # supersampling


class Pen:
    """Draws in the design's 100x100 units onto [img] at (ox, oy), [size] px across."""

    def __init__(self, img, ox, oy, size):
        self.d = ImageDraw.Draw(img)
        self.ox, self.oy, self.k = ox, oy, size / 100.0
        self.rot = None

    def p(self, x, y):
        if self.rot:
            a, cx, cy = self.rot
            dx, dy = x - cx, y - cy
            x, y = cx + dx * math.cos(a) - dy * math.sin(a), cy + dx * math.sin(a) + dy * math.cos(a)
        return (self.ox + x * self.k, self.oy + y * self.k)

    def w(self, u):
        return max(1, round(u * self.k))

    def rrect(self, x, y, w, h, r, fill):
        a, b = self.p(x, y), self.p(x + w, y + h)
        self.d.rounded_rectangle([a, b], radius=r * self.k, fill=fill)

    def circle(self, cx, cy, r, fill=None, outline=None, width=0):
        c = self.p(cx, cy)
        rr = r * self.k
        self.d.ellipse([c[0] - rr, c[1] - rr, c[0] + rr, c[1] + rr], fill=fill,
                       outline=outline, width=self.w(width) if outline else 0)

    def ellipse(self, cx, cy, rx, ry, fill=None, outline=None, width=0):
        a, b = self.p(cx - rx, cy - ry), self.p(cx + rx, cy + ry)
        self.d.ellipse([a, b], fill=fill, outline=outline, width=self.w(width) if outline else 0)

    @staticmethod
    def quad(p0, p1, p2, n=28):
        return [((1 - t) ** 2 * p0[0] + 2 * t * (1 - t) * p1[0] + t * t * p2[0],
                 (1 - t) ** 2 * p0[1] + 2 * t * (1 - t) * p1[1] + t * t * p2[1])
                for t in (i / n for i in range(n + 1))]

    def poly(self, pts, fill):
        self.d.polygon([self.p(*q) for q in pts], fill=fill)

    def line(self, pts, color, width, round_cap=False):
        xy = [self.p(*q) for q in pts]
        self.d.line(xy, fill=color, width=self.w(width), joint="curve")
        if round_cap:
            r = width * self.k / 2
            for c in (xy[0], xy[-1]):
                self.d.ellipse([c[0] - r, c[1] - r, c[0] + r, c[1] + r], fill=color)


def football(pen, cx, cy, half, detailed):
    """A brown football with pointed tips, tilted 30 degrees; [half] = half its length."""
    pen.rot = (math.radians(-30), cx, cy)
    bulge = half * 0.97
    top = Pen.quad((cx - half, cy), (cx, cy - bulge), (cx + half, cy))
    bottom = Pen.quad((cx + half, cy), (cx, cy + bulge), (cx - half, cy))
    pen.poly(top + bottom, LEATHER)
    if detailed:
        for sx in (-1, 1):
            x = cx + sx * half * 0.65
            pen.line(Pen.quad((x, cy - 3.9), (x - sx * 1.6, cy), (x, cy + 3.9)), WHITE, 1.8)
        pen.line([(cx - 5, cy), (cx + 5, cy)], WHITE, 1.6, round_cap=True)
        for dx in (-3.4, -1, 1.4, 3.8):
            pen.line([(cx + dx, cy - 2), (cx + dx, cy + 2)], WHITE, 1.4, round_cap=True)
    else:
        pen.line([(cx - 7, cy), (cx + 7, cy)], WHITE, 3, round_cap=True)
    pen.rot = None


def basketball(pen, cx, cy, r, detailed):
    pen.circle(cx, cy, r, fill=ORANGE)
    w = 1.5 if detailed else 2.6
    pen.line([(cx - r, cy), (cx + r, cy)], SEAM, w)
    pen.line([(cx, cy - r), (cx, cy + r)], SEAM, w)
    if detailed:
        for sx in (-1, 1):
            x = cx + sx * r * 0.72
            pen.line(Pen.quad((x, cy - r * 0.71), (x - sx * r * 0.46, cy), (x, cy + r * 0.71)), SEAM, w)


def puck(pen, cx, cy, rx, ry, depth, detailed):
    """A black puck seen from a little above: bottom rim, side, lighter top, grey outline."""
    rim_w = 1 if detailed else 1.5
    rim = RIM if detailed else (138, 147, 163)
    top_fill = PUCK_TOP if detailed else (58, 64, 74)
    pen.ellipse(cx, cy + depth, rx, ry, fill=PUCK, outline=rim, width=rim_w)
    pen.poly([(cx - rx, cy), (cx + rx, cy), (cx + rx, cy + depth), (cx - rx, cy + depth)], PUCK)
    pen.line([(cx - rx, cy), (cx - rx, cy + depth)], rim, rim_w)
    pen.line([(cx + rx, cy), (cx + rx, cy + depth)], rim, rim_w)
    pen.ellipse(cx, cy, rx, ry, fill=top_fill, outline=rim, width=rim_w)


def baseball(pen, cx, cy, r, detailed):
    pen.circle(cx, cy, r, fill=WHITE)
    w = 1.4 if detailed else 2.8
    for sx in (-1, 1):
        x0 = cx + sx * r * 0.68
        a, b, c = (x0, cy - r * 0.68), (x0 - sx * r * 0.44, cy), (x0, cy + r * 0.68)
        pen.line(Pen.quad(a, b, c), STITCH, w)
        if detailed:
            for i in range(5):
                t = 0.14 + i * 0.18
                x = (1 - t) ** 2 * a[0] + 2 * t * (1 - t) * b[0] + t * t * c[0]
                y = (1 - t) ** 2 * a[1] + 2 * t * (1 - t) * b[1] + t * t * c[1]
                pen.line([(x - 2, y), (x + 2, y)], STITCH, 1.1, round_cap=True)


def mark(img, x, y, size, detailed=True, square=True):
    """The mark in a [size] square at (x, y). [square] = the dark rounded square behind it."""
    pen = Pen(img, x, y, size)
    if square:
        pen.rrect(0, 0, 100, 100, 22, SURFACE)
    if detailed:
        for tx, ty in ((10, 10), (52, 10), (10, 52), (52, 52)):
            pen.rrect(tx, ty, 38, 38, 7, TILE)
        football(pen, 29, 29, 14.5, True)
        basketball(pen, 71, 29, 13, True)
        puck(pen, 29, 68, 12.5, 4.5, 7, True)
        baseball(pen, 71, 71, 12.5, True)
        # Live dot, with a ring of the square's colour so it stands off the tile.
        pen.circle(88, 12, 8.5, fill=SURFACE if square else INK)
        pen.circle(88, 12, 6, fill=RED)
    else:
        for tx, ty in ((8, 8), (52, 8), (8, 52), (52, 52)):
            pen.rrect(tx, ty, 40, 40, 6, TILE)
        football(pen, 28, 28, 16, False)
        basketball(pen, 72, 28, 15, False)
        puck(pen, 28, 67, 15, 5.5, 9, False)
        baseball(pen, 72, 72, 15, False)


def icon(px, detailed):
    n = px * S
    img = Image.new("RGBA", (n, n), (0, 0, 0, 0))
    mark(img, 0, 0, n, detailed)
    return img.resize((px, px), Image.LANCZOS)


def background(w, h):
    img = Image.new("RGBA", (w, h))
    gd = ImageDraw.Draw(img)
    for yy in range(h):
        k = yy / max(1, h - 1)
        c = tuple(round(SURFACE[i] + (INK[i] - SURFACE[i]) * k) for i in range(3))
        gd.line([(0, yy), (w, yy)], fill=c + (255,))
    return img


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
    m = h * 0.50
    word = font(800, int(h * 0.19))
    live = font(800, int(h * 0.105))
    ww = d.textlength("Sports", font=word)
    lw = d.textlength("LIVE", font=live)
    padx, pady = h * 0.035, h * 0.02
    pill_w = lw + padx * 2
    gap, gap2 = h * 0.06, h * 0.035
    total = m + gap + ww + gap2 + pill_w
    x = (w - total) / 2
    mark(img, x, (h - m) / 2, m, detailed=True, square=False)
    tx = x + m + gap
    top, bottom = word.getbbox("S")[1], word.getbbox("S")[3]
    d.text((tx, h / 2 - (top + bottom) / 2), "Sports", font=word, fill=TEXT)
    px0 = tx + ww + gap2
    lt, lb = live.getbbox("LIVE")[1], live.getbbox("LIVE")[3]
    ph = (lb - lt) + pady * 2 + h * 0.03
    py0 = h / 2 - ph / 2
    d.rounded_rectangle([px0, py0, px0 + pill_w, py0 + ph], radius=h * 0.03, fill=RED)
    d.text((px0 + padx, h / 2 - (lt + lb) / 2), "LIVE", font=live, fill=WHITE)
    return img.convert("RGB").resize((640, 360), Image.LANCZOS)


if __name__ == "__main__":
    for folder, px in {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}.items():
        icon(px, detailed=True).save(RES / f"mipmap-{folder}/ic_launcher.png", optimize=True)
    banner().save(RES / "drawable-xhdpi/tv_banner.png", optimize=True)
    DESK.mkdir(parents=True, exist_ok=True)
    icon(64, detailed=False).save(DESK / "logo_window.png", optimize=True)
    sizes = [(256, True), (48, True), (32, False), (24, False), (16, False)]
    imgs = [icon(px, det) for px, det in sizes]
    imgs[0].save(DESK / "HubSports.ico", sizes=[(px, px) for px, _ in sizes], append_images=imgs[1:])
    print("icons, banner and desktop icons written")
