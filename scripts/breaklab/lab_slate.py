"""NFL+ 'COMMERCIAL BREAK IN PROGRESS' slate: a fixed white-text template on the app's 224x224 picture.
Builds the text mask from known slate seconds of s15, then scores every second of the given recordings.
usage: python -I lab_slate.py"""
import json, sys
from pathlib import Path
import numpy as np
LAB = Path(r"C:\Dev\breaklab"); S = LAB / "slate"
N = 224 * 224
def frames(s):
    a = np.fromfile(S / f"{s}.gray", np.uint8); return a[: len(a) // N * N].reshape(-1, 224, 224).astype(np.float32)
# box region in 224 coords (text sits x 425-850, y 322-390 of 1280x720)
Y0, Y1, X0, X1 = 92, 142, 66, 158
f15 = frames("s15")
known = list(range(2, 46))
R = f15[known, Y0:Y1, X0:X1]
mu, sd = R.mean(0), R.std(0)
text = (mu > 170) & (sd < 30)
print("text pixels", int(text.sum()), "of", text.size)
# background pixels: inside the box, darker on average and not text
bg = (mu < 120)
def score(F):
    r = F[:, Y0:Y1, X0:X1]
    t = r[:, text].mean(1); b = r[:, bg].mean(1)
    tmin = np.percentile(r[:, text], 20, axis=1)  # most text pixels must be bright, not just a few
    return (np.minimum(t, tmin + 30) - b) / 255.0
L = json.loads((LAB / "labels.json").read_text())
def lab(s, n):
    y = np.zeros(n, int); y[np.arange(n) >= L[s]["end"]] = -1
    for a, b, k in L[s]["ranges"]:
        y[a:b + 1] = {"B": 1, "I": 0, "X": -1}[k]
    return y
out = {}
for s in ("s15", "s10", "s14", "s11"):
    F = f15 if s == "s15" else frames(s)
    sc = score(F); y = lab(s, len(sc)); out[s] = sc
    g = sc[y == 0]; b = sc[y == 1]
    print(s, "game: max %.3f p99.9 %.3f p99 %.3f | break: p50 %.3f, share >0.25 %.2f, >0.35 %.2f" % (g.max(), np.percentile(g, 99.9), np.percentile(g, 99), np.median(b), (b > 0.25).mean(), (b > 0.35).mean()))
    print("   game seconds over 0.25:", np.where((y == 0) & (sc > 0.25))[0][:20])
np.savez(S / "template.npz", text=text, bg=bg, box=np.array([Y0, Y1, X0, X1]))
np.savez(S / "scores.npz", **out)

# ---- export into the app's model.json (indices into the 224 x 224 picture, row-major)
sc = out["s15"]; m = sc > 0.4
print("slate seconds score median %.3f, p5 %.3f" % (np.median(sc[m]), np.percentile(sc[m], 5)))
yy, xx = np.nonzero(text); ty = ((yy + Y0) * 224 + (xx + X0)).tolist()
yy, xx = np.nonzero(bg); by = ((yy + Y0) * 224 + (xx + X0)).tolist()
mp = Path(__file__).parents[2] / "app/src/main/assets/breaks/model.json"
model = json.loads(mp.read_text())
model["slates"] = [dict(name="nfl-plus-commercial-break", text=ty, bg=by, threshold=0.4)]
mp.write_text(json.dumps(model))
print("slate template written:", len(ty), "text px,", len(by), "background px")
