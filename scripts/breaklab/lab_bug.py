"""Score bug as a second opinion (2026-12-07, Grant's idea: hold a break for about as long as this
stream's breaks usually last, and only let strong evidence end it early).

Each stream learns where its score bug is: pixels with a sharp edge in nearly every "game" picture
and not in "break" pictures (watermarks and frames that stay on during breaks drop out). The bug's
share of those edges visible now says "the game is on" (ads, even football-looking ones, have no
bug). Then:
  - break hold: once a break is confirmed (a few strongly ad-like checks, a slate, or the bug gone),
    game-looking checks can't end it before HOLD x this stream's usual break length, unless the
    bug is back (2 checks in a row);
  - bug back while muted: strong game evidence (also ends wrong mutes during play quickly).
Frames: C:\\Dev\\breaklab\\bug\\<sid>.y (224 x 224 luma, one per block, from ffmpeg format=gray).
Scores: leave-one-stream-out base scores from lab_gate.py's cache.
usage: python -I lab_bug.py [sid ...]"""
import json, sys
from pathlib import Path
import numpy as np
sys.path.insert(0, str(Path(__file__).parent))
import lab_train4 as T

LAB = T.LAB; BLOCK = T.BLOCK; S = 224
MODEL = json.loads((Path(__file__).parents[2] / "app/src/main/assets/breaks/model.json").read_text())


def frames(sid):
    raw = np.memmap(LAB / "bug" / f"{sid}.y", np.uint8, "r")
    n = len(raw) // (S * S)
    return raw[: n * S * S].reshape(n, S, S)


def edges(y, thr):
    """Sharp-edge map: horizontal + vertical brightness steps over thr (0..255)."""
    y = y.astype(np.int16)
    e = np.zeros((S, S), bool)
    e[:, :-1] |= np.abs(y[:, 1:] - y[:, :-1]) > thr
    e[:-1, :] |= np.abs(y[1:, :] - y[:-1, :]) > thr
    return e


def slate_scores(fr):
    sl = MODEL["slates"][0]; t = np.array(sl["text"]); b = np.array(sl["bg"])
    out = np.empty(len(fr))
    for i in range(len(fr)):
        f = fr[i].reshape(-1).astype(np.float32)
        tv = f[t]; out[i] = (min(tv.mean(), np.percentile(tv, 20, method="lower") + 30) - f[b].mean()) / 255
    return out >= sl["threshold"]


class Bug:
    def __init__(self, c):
        self.c = c; self.g = np.zeros((S, S), np.float32); self.b = np.zeros((S, S), np.float32)
        self.gn = 0; self.bn = 0; self.mask = None

    def learn(self, e, state):
        c = self.c
        if state == "game":
            self.gn += 1; a = max(1 / self.gn, 1 / c["win"]); self.g += a * (e - self.g)
        elif state == "break":
            self.bn += 1; a = max(1 / self.bn, 1 / c["win"]); self.b += a * (e - self.b)
        m = self.g > c["keep"]
        if self.bn >= c["bmin"]: m &= self.b < c["drop"]
        self.mask = m if self.gn >= c["gmin"] and m.sum() >= c["px"] else None

    def score(self, e):
        return None if self.mask is None else float(e[self.mask].mean())


def run(Z, fr, slate, c):
    """App-faithful decision (checks every 2 s) with the bug and the hold. Returns p per block and bug scores."""
    f = MODEL["fuse_av"]; la, lv, kv = Z[:, 0], Z[:, 1], Z[:, 2]
    n = min(len(Z), len(fr)); out = np.empty(n); bs = np.full(n, np.nan); p = 0.5; view = []
    bug = Bug(c); start = None; lens = []; strong = 0; on_run = 0; off_run = 0; armed = False
    for i in range(n):
        if i % 2: out[i] = p; continue
        s = f["wa"] * la[i] + f["wv"] * lv[i] + f["wk"] * kv[i] + f["bias"]
        view.append(lv[i] + kv[i]); view = view[-3:]
        s = min(s, max(f["gate"] + f["gateK"] * sum(view) / 3, -10.0))
        lg = 6.0 if slate[i] else float(np.clip(s, -10, 10))
        e = edges(fr[i], c["ethr"]) if c.get("bug", True) else None
        sc = bug.score(e) if e is not None else None
        if sc is not None: bs[i] = sc
        on_run = on_run + 1 if (sc is not None and sc >= c["on"]) else 0
        off_run = off_run + 1 if (sc is not None and sc <= c["off"]) else 0
        if p > 0.5 and start is not None:
            el = (i - start) * BLOCK
            if lg > c["hi"]: strong += 1
            if slate[i] or strong >= c["arm"] or off_run >= 2: armed = True
            avg = np.mean(lens[-5:]) if lens else c["prior"]
            if on_run >= 2:
                lg = min(lg, -c["esc"])                       # the bug is back: the game is on
            elif armed and el < c["hold"] * avg and lg > -c["strong"]:
                lg = max(lg, 0.0)                             # held: game-looking evidence ignored
        elif p <= 0.5 and on_run >= 1 and c.get("cap") is not None:
            lg = min(lg, c["cap"])                            # bug on screen: not a break
        sg, sb = f["stay"] ** 2, f["stayBreak"] ** 2
        prior = p * sb + (1 - p) * (1 - sg)
        lo = np.log(prior / (1 - prior)) + lg
        q = float(np.clip(1 / (1 + np.exp(-np.clip(lo, -30, 30))), 1e-3, 1 - 1e-3))
        if q > 0.5 >= p: start = i; strong = 0; armed = False
        if q <= 0.5 < p and start is not None:
            L = (i - start) * BLOCK
            if L >= 60: lens.append(L)
            start = None
        p = q; out[i] = p
        # learn from checks the detector is sure about (never from the slate's own frames as "game")
        if e is not None:
            bug.learn(e, "game" if p < c["gp"] and not slate[i] else "break" if (p > c["bp"] or slate[i]) else None)
    return out[:n], bs[:n]


def evaluate(data, c, verbose=False):
    fm = mb = G = B = fl = 0; longfm = []; per = {}
    for s, (Z, y, fr, sl) in data.items():
        p, _ = run(Z, fr, sl, c); n = len(p); y = y[:n]; pred = p > 0.5
        a = int((pred & (y == 0)).sum()); b = int((~pred & (y == 1)).sum())
        fm += a; mb += b; G += int((y == 0).sum()); B += int((y == 1).sum()); per[s] = (a, b, int((y == 1).sum()))
        for i0, i1 in T.runs(y == 1):
            seg = pred[i0:i1]
            if seg.any(): k = int(np.argmax(seg)); fl += int((~seg[k:]).sum())
        longfm += [round((i1 - i0) * BLOCK) for i0, i1 in T.runs(pred & (y == 0)) if (i1 - i0) * BLOCK > 15]
    if verbose: print("   per stream (false-mute s, ads heard s / ad s):", per)
    return fm, G, mb, B, fl, sorted(longfm)


BASE = dict(ethr=24, win=150, keep=0.8, drop=0.3, bmin=10, gmin=30, px=25, on=0.6, off=0.3, gp=0.2, bp=0.8,
            hi=3, arm=5, prior=150, hold=0.75, strong=5, esc=6, cap=None)


def load(sids):
    c = np.load(LAB / "gate_cache.npz"); data = {}
    for s in sids:
        fr = frames(s); data[s] = (c["Z_" + s], c["y_" + s], fr, slate_scores(fr))
    return data


def show(data, name, c, verbose=False):
    fm, G, mb, B, fl, lf = evaluate(data, c, verbose)
    print(f"{name:40s} false-mute {fm:4d} s ({fm / G:.2%}) | ads heard {mb:4d} ({mb / B:.1%}) | flick-backs {fl:4d} s | wrong mutes >15 s: {lf}", flush=True)


if __name__ == "__main__":
    c = np.load(LAB / "gate_cache.npz")
    sids = sys.argv[1:] or [k[2:] for k in c.files if k.startswith("Z_")]
    data = load(sids)
    show(data, "app now (no bug, no hold)", {**BASE, "bug": False, "arm": 10 ** 9, "hi": 99})
    show(data, "hold only (no bug)", {**BASE, "bug": False, "strong": 3})
    show(data, "bug + hold", BASE, True)
    show(data, "bug + hold + bug caps game", {**BASE, "cap": 0.0}, True)
