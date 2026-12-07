"""Leave-one-stream-out check of the app's whole decision (fusion + picture gate + filter), and of
variants for the two problems Grant saw 2026-12-06: NFL "commercial break" slates over football
pictures stay loud (the picture gate holds the score down), and ads that flick back to "game"
mid-break.
usage: python -I lab_gate.py s02,s03,...  [variant ...]"""
import json, sys
from pathlib import Path
import numpy as np
sys.path.insert(0, str(Path(__file__).parent))
import lab_train4 as T
import lab_final as F

BLOCK = T.BLOCK


def run(Z, v):
    """Z: [la, lv, kv] per second. v: variant dict. Returns p per second (checks every v['dt'] s, held between)."""
    la, lv, kv = Z[:, 0], Z[:, 1], Z[:, 2]
    n = len(la); out = np.empty(n); p = 0.5; view = []
    dt = v.get("dt", 2)
    for i in range(n):
        if i % dt:
            out[i] = p; continue
        inb = p > 0.5
        wa, wv, wk, bias = v["w_b"] if (inb and "w_b" in v) else v["w"]
        s = wa * la[i] + wv * lv[i] + wk * kv[i] + bias
        view.append(lv[i] + kv[i]); view = view[-3:]
        g = v.get("gate")
        if g is not None and not (inb and v.get("gate_off_in_break")):
            cap = g + v.get("gateK", 1.0) * sum(view) / 3.0
            # sound clearly a commercial (music, studio) lifts the cap
            if v.get("lift") is not None: cap += max(0.0, la[i] - v["lift"]) * v.get("liftK", 1.0)
            s = min(s, max(cap, -10.0))
        lg = float(np.clip(s, -10, 10))
        sg, sb = v["stay"] ** dt, v["stayBreak"] ** dt
        prior = p * sb + (1 - p) * (1 - sg)
        lo = np.log(prior / (1 - prior)) + lg
        p = float(np.clip(1 / (1 + np.exp(-np.clip(lo, -30, 30))), 1e-3, 1 - 1e-3))
        out[i] = p
    return out


def evaluate(Zs, ys, v, verbose=False):
    fm = mb = G = B = 0; lout = []; flick = 0; per = {}
    for s in Zs:
        pred = run(Zs[s], v) > 0.5; y = ys[s]
        a = int((pred & (y == 0)).sum()); b = int((~pred & (y == 1)).sum())
        fm += a; mb += b; G += int((y == 0).sum()); B += int((y == 1).sum())
        per[s] = (a, b, int((y == 1).sum()))
        # flicks: back to "game" inside a labelled break after it had muted
        for i0, i1 in T.runs(y == 1):
            seg = pred[i0:i1]
            if seg.any():
                first = int(np.argmax(seg)); flick += int((~seg[first:]).sum())
        for i in range(1, len(y)):
            if y[i - 1] == 1 and y[i] == 0:
                j = i
                while j < len(y) and j < i + 120 and pred[j]: j += 1
                lout.append(round((j - i) * BLOCK, 1))
    cost = 3 * fm + mb + sum(max(0, x - 4) * 3 for x in lout)
    if verbose:
        print(f"   per stream (false-mute s, missed-ad s / ad s): {per}")
        print(f"   unmute delays over 4 s: {sorted(x for x in lout if x > 4)}")
    return cost, fm, G, mb, B, flick


def main():
    sids = sys.argv[1].split(",")
    classes = T.pick_classes(sids)
    data = {s: F.build(s, classes) for s in sids}
    Zs = {s: F.bases(data, [x for x in sids if x != s], s)[0] for s in sids}
    ys = {s: data[s]["y"] for s in sids}
    np.savez(T.LAB / "gate_cache.npz", **{f"Z_{s}": Zs[s] for s in sids}, **{f"y_{s}": ys[s] for s in sids})
    m = json.loads((Path(__file__).parents[2] / "app/src/main/assets/breaks/model.json").read_text())
    f = m["fuse_av"]
    base = dict(w=(f["wa"], f["wv"], f["wk"], f["bias"]), stay=f["stay"], stayBreak=f["stayBreak"], gate=f["gate"], gateK=f["gateK"])
    show(Zs, ys, "app now", base)
    show(Zs, ys, "no gate", {**base, "gate": None})
    show(Zs, ys, "gate off once in a break", {**base, "gate_off_in_break": True})


def show(Zs, ys, name, v):
    c, fm, G, mb, B, fl = evaluate(Zs, ys, v, verbose=True)
    print(f"{name}: cost {c:.0f} | false-mute {fm}/{G} ({fm / G:.2%}) | ads heard {mb}/{B} ({mb / B:.1%}) | flick-backs {fl} s")


if __name__ == "__main__":
    main()
