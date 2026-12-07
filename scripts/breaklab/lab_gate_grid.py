import itertools, json, sys
from pathlib import Path
import numpy as np
sys.path.insert(0, str(Path(__file__).parent))
import lab_gate as G
c = np.load(r"C:\Dev\breaklab\gate_cache.npz")
sids = sorted({k[2:] for k in c.files})
Zs = {s: c["Z_" + s] for s in sids}; ys = {s: c["y_" + s] for s in sids}
base = dict(w=(0.3, 1.0, 0.1, -2.0), stay=0.97, stayBreak=0.95, gate=0.0, gateK=1.0)
r = G.evaluate(Zs, ys, base); print("base", r)
best = []
for wa, wv, bias, sb, goff in itertools.product([0.3, 0.6, 1.0], [0.4, 0.7, 1.0], [-2, -1, 0, 1], [0.95, 0.98, 0.99], [False, True]):
    v = {**base, "w_b": (wa, wv, 0.1, bias), "stayBreak": sb, "gate_off_in_break": goff}
    r = G.evaluate(Zs, ys, v)
    if r[1] <= 430: best.append((r[0], r, (wa, wv, bias, sb, goff)))
best.sort(key=lambda x: x[0])
for b in best[:8]: print(b)
