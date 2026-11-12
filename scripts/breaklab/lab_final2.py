"""v2: same features as v1 (the app computes them), more labelled data, an asymmetric filter
(how sticky "game" is vs how sticky "break" is), and a held-out test on labels_test.json.
usage: python -I lab_final2.py s02,s03,s05,s06,s07,s08 out.json"""
import itertools, json, sys
from pathlib import Path
import numpy as np
sys.path.insert(0, str(Path(__file__).parent))
import lab_train4 as T
import lab_final as F

LAB = T.LAB; BLOCK = T.BLOCK
TEST = json.loads((LAB / "labels_test.json").read_text())


def hmm2(lg, stay_g, stay_b):
    p = np.empty(len(lg)); cur = 0.5
    for i, l in enumerate(lg):
        prior = cur * stay_b + (1 - cur) * (1 - stay_g)
        lo = np.log(prior / (1 - prior)) + l
        cur = 1 / (1 + np.exp(-np.clip(lo, -30, 30)))
        cur = min(max(cur, 1e-3), 1 - 1e-3)
        p[i] = cur
    return p


def score(Z, ys, w, bias, sg, sb):
    fm = mb = 0; lin, lout = [], []
    for s in Z:
        pred = hmm2(np.clip(Z[s] @ np.array(w) + bias, -10, 10), sg, sb) > 0.5
        y = ys[s]
        fm += (pred & (y == 0)).sum(); mb += (~pred & (y == 1)).sum()
        for i in range(1, len(y)):
            if y[i - 1] == 0 and y[i] == 1:
                j = i
                while j < len(y) and j < i + 120 and not pred[j]: j += 1
                lin.append(round((j - i) * BLOCK, 1))
            if y[i - 1] == 1 and y[i] == 0:
                j = i
                while j < len(y) and j < i + 120 and pred[j]: j += 1
                lout.append(round((j - i) * BLOCK, 1))
    # false mutes cost 3x a missed commercial second; slow unmutes cost extra
    return 3 * fm + mb + sum(max(0, x - 3) for x in lout), int(fm), int(mb), sorted(lin), sorted(lout)


def test_labels(sid, n):
    t = np.arange(n) * BLOCK
    L = TEST[sid]
    y = np.full(n, -1)
    y[(t >= L["start"]) & (t < L["end"])] = 0
    for a, b, k in L["ranges"]:
        y[(t >= a) & (t < b + 1) & (t >= L["start"]) & (t < L["end"])] = {"B": 1, "I": T.STUDIO, "X": -1}[k]
    return y


def main():
    sids = sys.argv[1].split(",")
    classes = T.pick_classes(sids)
    data = {s: F.build(s, classes) for s in sids}
    G = sum(int((data[s]["y"] == 0).sum()) for s in sids); B = sum(int((data[s]["y"] == 1).sum()) for s in sids)
    print(f"training labels: game {G} s, commercials {B} s, studio {sum(int((data[s]['y'] == 2).sum()) for s in sids)} s")
    Z = {s: F.bases(data, [x for x in sids if x != s], s)[0] for s in sids}
    ys = {s: data[s]["y"] for s in sids}
    res = {}
    grids = {
        "av": itertools.product([0.3, 0.5, 0.8], [0.4, 0.7, 1.0], [0.1, 0.2, 0.4], [-2, -1.5, -1, -0.5], [0.97, 0.99, 0.995], [0.9, 0.95, 0.98]),
        "a": itertools.product([0.3, 0.5, 0.8, 1.2], [0], [0], [-1.5, -1, -0.5, 0, 0.5], [0.97, 0.99, 0.995], [0.9, 0.95, 0.98, 0.99]),
    }
    for mode, grid in grids.items():
        best = None
        for wa, wv, wk, bias, sg, sb in grid:
            r = score(Z, ys, [wa, wv, wk], bias, sg, sb)
            if best is None or r[0] < best[0][0]:
                best = (r, (wa, wv, wk, bias, sg, sb))
        r, p = best; res[mode] = p
        print(f"[{mode}] LOSO weights {p} | false-mute {r[1]}/{G} s ({r[1] / G:.2%}) | missed-ad {r[2]}/{B} s ({r[2] / B:.2%})")
        print(f"   mute delay (s): {r[3]}\n   unmute delay (s): {r[4]}")
    # final models on all training data
    ytr = np.concatenate([(data[s]["y"][data[s]["y"] >= 0] > 0).astype(float) for s in sids])
    mA = T.fit(np.vstack([data[s]["A"][data[s]["y"] >= 0] for s in sids]), ytr)
    mV = T.fit(np.vstack([data[s]["V"][data[s]["y"] >= 0] for s in sids]), ytr)
    # held-out test
    for sid in [k for k in TEST if not k.startswith("_")]:
        d = F.build(sid, classes)
        yt = test_labels(sid, len(d["y"]))
        la, lv = np.clip(T.logit(mA, d["A"]), -8, 8), np.clip(T.logit(mV, d["V"]), -8, 8)
        kv = T.knn_scores(d["Vk"], 0.5 * la + 0.5 * lv)
        for mode in ("av", "a"):
            wa, wv, wk, bias, sg, sb = res[mode]
            Zt = np.stack([la, lv if mode == "av" else 0 * lv, kv if mode == "av" else 0 * kv], 1)
            r = score({sid: Zt}, {sid: yt}, [wa, wv, wk], bias, sg, sb)
            g = int((yt == 0).sum()); b = int((yt == 1).sum())
            print(f"TEST {sid} [{mode}]: false-mute {r[1]}/{g} s ({r[1] / g:.2%}) | missed-ad {r[2]}/{b} s ({r[2] / b:.2%}) | mute delay {r[3]} | unmute delay {r[4]}")
    f = lambda m: dict(mu=[round(float(v), 6) for v in m[0]], sd=[round(float(v), 6) for v in m[1]], w=[round(float(v), 6) for v in m[2]], b=round(float(m[3]), 6))
    fz = lambda p: dict(zip(["wa", "wv", "wk", "bias", "stay", "stayBreak"], p))
    # picture gate (2026-11-12, tuned on the same leave-one-stream-out scores): a clearly-game picture
    # overrules break-like sound (challenges / video reviews sound like commercials)
    out = dict(version=3, classes=classes, audio=f(mA), video=f(mV), fuse_av={**fz(res["av"]), "gate": 0.0, "gateK": 1.0}, fuse_a=fz(res["a"]),
               knn=dict(k=7, warm=60, cap=400, seed=3.0, scale=20.0))
    Path(sys.argv[2]).write_text(json.dumps(out))
    print("exported", sys.argv[2])


if __name__ == "__main__":
    main()
