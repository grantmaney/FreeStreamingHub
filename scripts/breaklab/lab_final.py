"""Final causal models for the app (exactly what the app computes):
  audio: YAMNet scores of the last 0.975 s each second -> log(score+1e-3) of CLASSES ->
         features = [mean over t-2..t, mean over t-8..t-3]  -> logistic -> la
  video: MobileNetV3-small embedding (224x224, RGB 0..1), L2-normalized, mean of t-1..t -> logistic -> lv
  memory: per-stream kNN of the current normalized embedding vs past confident game/break frames -> kv
  fused log-odds lg = wa*la + wv*lv + wk*kv + bias (picture on screen) or wa2*la + bias2 (sound only),
  then a 2-state HMM forward filter with 'stay'.
Leave-one-stream-out evaluation for both modes, weight grid, then fit on all streams and export JSON.
usage: python -I lab_final.py s02,s03,... out.json"""
import itertools, json, sys
from pathlib import Path
import numpy as np
sys.path.insert(0, str(Path(__file__).parent))
import lab_train4 as T

LAB = T.LAB; BLOCK = T.BLOCK


def build(sid, classes):
    Y = np.load(LAB / "feat" / f"{sid}_yam.npz")["Y"]
    E = np.load(LAB / "feat" / f"{sid}_vis_mnv3s_embed01.npz")["E"]
    n = min(len(Y), len(E))
    A = np.log(Y[:n, classes] + 1e-3)
    Afe = np.hstack([T.win_mean(A, -2, 0), T.win_mean(A, -8, -3)])
    En = E[:n] / (np.linalg.norm(E[:n], axis=1, keepdims=True) + 1e-9)
    Vfe = T.win_mean(En, -1, 0)
    return dict(A=Afe, V=Vfe, Vk=En, y=T.ylab(sid, n))


def bases(data, train, test):
    ytr = np.concatenate([(data[s]["y"][data[s]["y"] >= 0] > 0).astype(float) for s in train])
    mA = T.fit(np.vstack([data[s]["A"][data[s]["y"] >= 0] for s in train]), ytr)
    mV = T.fit(np.vstack([data[s]["V"][data[s]["y"] >= 0] for s in train]), ytr)
    d = data[test]
    la, lv = np.clip(T.logit(mA, d["A"]), -8, 8), np.clip(T.logit(mV, d["V"]), -8, 8)
    kv = T.knn_scores(d["Vk"], 0.5 * la + 0.5 * lv)
    return np.stack([la, lv, kv], 1), mA, mV


def score(Z, data, sids, w, bias, stay):
    fm = mb = 0; per = {}
    lin, lout = [], []
    for s in sids:
        lg = np.clip(Z[s] @ np.array(w) + bias, -10, 10)
        pred = T.hmm_forward(lg, stay) > 0.5
        y = data[s]["y"]
        a, b = (pred & (y == 0)).sum(), (~pred & (y == 1)).sum()
        fm += a; mb += b; per[s] = (int(a), int(b), round(float(pred[y == 2].mean()), 2) if (y == 2).any() else None)
        for i in range(1, len(y)):
            if y[i - 1] == 0 and y[i] == 1:
                j = i
                while j < len(y) and j < i + 120 and not pred[j]: j += 1
                lin.append(round((j - i) * BLOCK, 1))
            if y[i - 1] == 1 and y[i] == 0:
                j = i
                while j < len(y) and j < i + 120 and pred[j]: j += 1
                lout.append(round((j - i) * BLOCK, 1))
    return 2 * fm + mb, int(fm), int(mb), per, sorted(lin), sorted(lout)


def main():
    sids = sys.argv[1].split(",")
    classes = T.pick_classes(sids)
    data = {s: build(s, classes) for s in sids}
    Z = {s: bases(data, [x for x in sids if x != s], s)[0] for s in sids}
    G = sum(int((data[s]["y"] == 0).sum()) for s in sids); B = sum(int((data[s]["y"] == 1).sum()) for s in sids)
    print(f"labelled: game {G} s, commercials {B} s, studio {sum(int((data[s]['y'] == 2).sum()) for s in sids)} s")
    res = {}
    for mode, grid in (("av", itertools.product([0.3, 0.5, 0.8], [0.2, 0.4, 0.7], [0.1, 0.2, 0.4, 0.7], [-1.5, -1, -0.5, 0], [0.95, 0.98])),
                       ("a", itertools.product([0.3, 0.5, 0.8, 1.2], [0], [0], [-1.5, -1, -0.5, 0, 0.5], [0.95, 0.98, 0.99]))):
        best = None
        for wa, wv, wk, bias, stay in grid:
            r = score(Z, data, sids, [wa, wv, wk], bias, stay)
            if best is None or r[0] < best[0][0]:
                best = (r, (wa, wv, wk, bias, stay))
        r, p = best
        res[mode] = p
        print(f"[{mode}] weights {p} | false-mute {r[1]}/{G} s ({r[1] / G:.2%}) | missed-ad {r[2]}/{B} s ({r[2] / B:.2%}) | per stream {r[3]}")
        print(f"   mute delay at break start (s): {r[4]}")
        print(f"   unmute delay at game return (s): {r[5]}")
    # final fit on everything
    ytr = np.concatenate([(data[s]["y"][data[s]["y"] >= 0] > 0).astype(float) for s in sids])
    mA = T.fit(np.vstack([data[s]["A"][data[s]["y"] >= 0] for s in sids]), ytr)
    mV = T.fit(np.vstack([data[s]["V"][data[s]["y"] >= 0] for s in sids]), ytr)
    f = lambda m: dict(mu=[round(float(v), 6) for v in m[0]], sd=[round(float(v), 6) for v in m[1]], w=[round(float(v), 6) for v in m[2]], b=round(float(m[3]), 6))
    out = dict(version=1, classes=classes, audio=f(mA), video=f(mV),
               fuse_av=dict(zip(["wa", "wv", "wk", "bias", "stay"], res["av"])),
               fuse_a=dict(zip(["wa", "wv", "wk", "bias", "stay"], res["a"])),
               knn=dict(k=7, warm=60, cap=400, seed=3.0, scale=20.0))
    Path(sys.argv[2]).write_text(json.dumps(out))
    print("exported", sys.argv[2])


if __name__ == "__main__":
    main()
