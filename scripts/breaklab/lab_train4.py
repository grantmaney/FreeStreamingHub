"""v4: generic audio+video logistic models with short windows, plus per-stream memory (kNN over this
stream's own confidently-classified past frames/sounds), fused by stacking, HMM forward filter.
Leave-one-stream-out (the stacker is also trained without the test stream).
env: VIS=mnv3s_embed01 LOOK=10 STAY=0.97"""
import json, os, sys
from pathlib import Path
import numpy as np

LAB = Path(r"C:\Dev\breaklab")
BLOCK = 31 * 512 / 16000
LOOK = int(os.environ.get("LOOK", "10"))
STAY = float(os.environ.get("STAY", "0.97"))
VIS = os.environ.get("VIS", "mnv3s_embed01")
USE = os.environ.get("USE", "a,v,ka,kv").split(",")
L = json.loads((LAB / "labels.json").read_text())
YCLS = None


# Studio / intermission shows: 0 = game (sound stays on; Grant's call 2026-11-12, only ads are muted),
# 2 = its own class, trained as a break (v1/v2 models).
STUDIO = 0


def ylab(sid, n):
    y = np.full(n, -1)
    t = np.arange(n) * BLOCK
    y[t < L[sid]["end"]] = 0
    for a, b, k in L[sid]["ranges"]:
        y[(t >= a) & (t < b + 1)] = {"B": 1, "I": STUDIO, "X": -1}[k]
    return y


def win_mean(X, a, b):
    n, d = X.shape
    cs = np.vstack([np.zeros((1, d)), np.cumsum(X, 0)])
    lo = np.clip(np.arange(n) + a, 0, n); hi = np.clip(np.arange(n) + b + 1, 0, n)
    return (cs[hi] - cs[lo]) / np.maximum(hi - lo, 1)[:, None]


def pick_classes(sids):
    m = np.zeros(521)
    for s in sids:
        m = np.maximum(m, np.load(LAB / "feat" / f"{s}_yam.npz")["Y"].mean(0))
    return [int(i) for i in np.where(m > 0.01)[0]]


def build(sid):
    Y = np.load(LAB / "feat" / f"{sid}_yam.npz")["Y"]
    E = np.load(LAB / "feat" / f"{sid}_vis_{VIS}.npz")["E"]
    n = min(len(Y), len(E))
    A = np.log(Y[:n, YCLS] + 1e-3)
    Afe = np.hstack([win_mean(A, -2, 2), win_mean(A, -6, -1), win_mean(A, 1, LOOK)])
    Araw = np.log(Y[:n] + 1e-3)  # for kNN
    Araw = win_mean(Araw, -1, 1)
    Araw = Araw - Araw.mean(1, keepdims=True)
    Araw /= np.linalg.norm(Araw, axis=1, keepdims=True) + 1e-9
    En = E[:n] / (np.linalg.norm(E[:n], axis=1, keepdims=True) + 1e-9)
    Vfe = win_mean(En, -1, 0)
    return dict(A=Afe, V=Vfe, Ak=Araw, Vk=En, y=ylab(sid, n))


def fit(X, y, l2=3e-2, it=1500, lr=0.2):
    mu, sd = X.mean(0), X.std(0) + 1e-6
    Z = (X - mu) / sd
    w = np.zeros(Z.shape[1]); b = 0.0
    sw = np.where(y == 1, 0.5 / y.mean(), 0.5 / (1 - y.mean()))
    for _ in range(it):
        p = 1 / (1 + np.exp(-(Z @ w + b)))
        g = (p - y) * sw
        w -= lr * (Z.T @ g / len(y) + l2 * w); b -= lr * g.mean()
    return mu, sd, w, b


def logit(m, X):
    mu, sd, w, b = m
    return ((X - mu) / sd) @ w + b


def knn_scores(F, seed, k=7, warm=60, cap=400):
    """Causal per-stream memory: at each second, compare F[i] with stored past items labelled by
    the seed log-odds (confident only). Returns log-odds-like score (0 when not enough memory)."""
    n = len(F)
    out = np.zeros(n)
    G, B = [], []
    for i in range(n):
        if len(G) >= 10 and len(B) >= 10 and i >= warm:
            gs = np.sort(np.array(G[-cap:]) @ F[i])[-k:].mean()
            bs = np.sort(np.array(B[-cap:]) @ F[i])[-k:].mean()
            out[i] = (bs - gs) * 20
        s = seed[i]
        if s < -3: G.append(F[i])
        elif s > 3: B.append(F[i])
    return out


def hmm_forward(lg, stay):
    p = np.empty(len(lg)); cur = 0.5
    for i, l in enumerate(lg):
        prior = cur * stay + (1 - cur) * (1 - stay)
        lo = np.log(prior / (1 - prior)) + l
        cur = 1 / (1 + np.exp(-np.clip(lo, -30, 30)))
        cur = min(max(cur, 1e-3), 1 - 1e-3)
        p[i] = cur
    return p


def runs(mask):
    out, i = [], 0
    while i < len(mask):
        if mask[i]:
            j = i
            while j < len(mask) and mask[j]: j += 1
            out.append((i, j)); i = j
        else: i += 1
    return out


def base_logits(data, train, test):
    ytr = np.concatenate([(data[s]["y"][data[s]["y"] >= 0] > 0).astype(float) for s in train])
    mA = fit(np.vstack([data[s]["A"][data[s]["y"] >= 0] for s in train]), ytr)
    mV = fit(np.vstack([data[s]["V"][data[s]["y"] >= 0] for s in train]), ytr)
    d = data[test]
    la, lv = np.clip(logit(mA, d["A"]), -8, 8), np.clip(logit(mV, d["V"]), -8, 8)
    seed = 0.5 * la + 0.5 * lv
    ka = knn_scores(d["Ak"], seed); kv = knn_scores(d["Vk"], seed)
    cols = {"a": la, "v": lv, "ka": ka, "kv": kv}
    out = []
    for u in USE:
        c = cols[u]
        if SPLIT:
            out += [np.maximum(c, 0), np.minimum(c, 0)]
        else:
            out.append(c)
    return np.stack(out, 1)


SPLIT = os.environ.get("SPLIT", "1") == "1"


def main():
    global YCLS
    sids = sys.argv[1].split(",")
    YCLS = pick_classes(sids)
    data = {s: build(s) for s in sids}
    # inner logits for stacking: for each training stream, base models trained without it
    tot = dict(ok=0, n=0, fm=0, g=0, mb=0, b=0)
    lat_in, lat_out = [], []
    for test in sids:
        train = [s for s in sids if s != test]
        Zs, ys = [], []
        for v in train:
            inner = [s for s in train if s != v]
            Z = base_logits(data, inner, v); y = data[v]["y"]
            Zs.append(Z[y >= 0]); ys.append((y[y >= 0] > 0).astype(float))
        st = fit(np.vstack(Zs), np.concatenate(ys), l2=1e-3)
        Z = base_logits(data, train, test)
        y = data[test]["y"]
        lg = np.clip(logit(st, Z), -10, 10)
        p = hmm_forward(lg, STAY)
        pred = p > 0.5
        ok = y >= 0; truth = y > 0
        err = (pred != truth) & ok
        gm = y == 0; bm = y == 1
        tot["ok"] += (~err & ok).sum(); tot["n"] += ok.sum()
        tot["fm"] += (pred & gm).sum(); tot["g"] += gm.sum(); tot["mb"] += (~pred & bm).sum(); tot["b"] += bm.sum()
        for i in range(1, len(y)):
            if y[i - 1] == 0 and y[i] == 1:
                j = i
                while j < len(y) and j < i + 120 and not pred[j]: j += 1
                lat_in.append((j - i) * BLOCK)
            if y[i - 1] == 1 and y[i] == 0:
                j = i
                while j < len(y) and j < i + 120 and pred[j]: j += 1
                lat_out.append(((j - i) * BLOCK, test, round(i * BLOCK)))
        fr = [(round(a * BLOCK), round(b * BLOCK)) for a, b in runs(pred & gm) if b - a >= 2]
        mr = [(round(a * BLOCK), round(b * BLOCK)) for a, b in runs(~pred & bm) if b - a >= 3]
        print(f"{test}: acc {1 - err.sum() / ok.sum():.3f} | false-mute s {(pred & gm).sum()}/{gm.sum()} {fr[:10]} | missed-ad s {(~pred & bm).sum()}/{bm.sum()} {mr[:8]} | studio muted {pred[y == 2].mean() if (y == 2).any() else float('nan'):.2f} | w {np.round(st[2], 2)}")
    print(f"OVERALL {USE} LOOK={LOOK} STAY={STAY}: acc {tot['ok'] / tot['n']:.4f} | false-mute {tot['fm']}/{tot['g']} ({tot['fm'] / tot['g']:.2%}) | missed-ad {tot['mb']}/{tot['b']} ({tot['mb'] / tot['b']:.2%})")
    print("  mute latency:", sorted(round(x, 1) for x in lat_in))
    print("  unmute latency:", sorted((round(x, 1), s, t) for x, s, t in lat_out))


if __name__ == "__main__":
    main()
