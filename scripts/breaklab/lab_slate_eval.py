r"""How much the slate check helps on a recording (leave-one-stream-out scores from lab_gate.py's cache).
usage: python -I lab_slate_eval.py s15   (needs C:\Dev\breaklab\slate\<sid>a.rgb, frames on the lab timeline)"""
import json, sys
from pathlib import Path
import numpy as np
sys.path.insert(0, str(Path(__file__).parent))
import lab_gate as G
LAB = Path(r"C:\Dev\breaklab"); sid = sys.argv[1]
m = json.loads((Path(__file__).parents[2] / "app/src/main/assets/breaks/model.json").read_text())
sl = m["slates"][0]; T = np.array(sl["text"]); B = np.array(sl["bg"])
raw = np.memmap(LAB / "slate" / f"{sid}a.rgb", np.uint8, "r"); n = len(raw) // (224 * 224 * 3)
fr = raw[: n * 224 * 224 * 3].reshape(n, 224 * 224, 3)
def luma(px): return 16 + 0.257 * px[..., 0] + 0.504 * px[..., 1] + 0.098 * px[..., 2]
sc = np.empty(n)
for i in range(n):
    t = luma(fr[i, T].astype(np.float32)); b = luma(fr[i, B].astype(np.float32)).mean()
    sc[i] = (min(t.mean(), np.percentile(t, 20, method="lower") + 30) - b) / 255
slate = sc >= sl["threshold"]
c = np.load(LAB / "gate_cache.npz"); Z = c["Z_" + sid]; y = c["y_" + sid]
k = min(len(Z), len(slate)); Z, y, slate = Z[:k], y[:k], slate[:k]
print(f"{sid}: slate seconds {slate.sum()} | in labelled breaks {int((slate & (y == 1)).sum())} | in labelled game {int((slate & (y == 0)).sum())} | break seconds {(y == 1).sum()}")
f = m["fuse_av"]
v = dict(w=(f["wa"], f["wv"], f["wk"], f["bias"]), stay=f["stay"], stayBreak=f["stayBreak"], gate=f["gate"], gateK=f["gateK"])
for name, use in (("without slate check", False), ("with slate check", True)):
    if not use:
        p = G.run(Z, v)
    else:
        # same filter, slate seconds forced to strong break evidence (BreakDetector.SLATE_LOGIT)
        la, lv, kv = Z[:, 0], Z[:, 1], Z[:, 2]; out = np.empty(k); pp = 0.5; view = []
        for i in range(k):
            if i % 2: out[i] = pp; continue
            s = f["wa"] * la[i] + f["wv"] * lv[i] + f["wk"] * kv[i] + f["bias"]
            view.append(lv[i] + kv[i]); view = view[-3:]
            s = min(s, max(f["gate"] + f["gateK"] * sum(view) / 3, -10))
            lg = 6.0 if slate[i] else float(np.clip(s, -10, 10))
            sg, sb = f["stay"] ** 2, f["stayBreak"] ** 2
            prior = pp * sb + (1 - pp) * (1 - sg); lo = np.log(prior / (1 - prior)) + lg
            pp = float(np.clip(1 / (1 + np.exp(-np.clip(lo, -30, 30))), 1e-3, 1 - 1e-3)); out[i] = pp
        p = out
    pred = p > 0.5
    print(f"  {name}: ads heard {int((~pred & (y == 1)).sum())}/{int((y == 1).sum())} s | slate seconds heard {int((~pred & slate & (y == 1)).sum())} | false mutes {int((pred & (y == 0)).sum())} s")
