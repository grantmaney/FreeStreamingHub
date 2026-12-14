"""Python twin of the app's BreakDetector (same math, same order), driven by the exported model json.
Also writes a golden file for the Kotlin unit test:
  golden.bin = int32 -2 (format 2), int32 n, then per check: int32 seconds since the last check, 521 f32 scores,
  1024 f32 embedding, f32 expected chance. Checks come every 2 s, with stretches every 5 s, like the app.
usage: python -I lab_sim.py model.json sid start end golden.bin"""
import json, struct, sys
from pathlib import Path
import numpy as np

LAB = Path(r"C:\Dev\breaklab")


class Detector:
    def __init__(self, m):
        self.m = m; self.cls = m["classes"]; self.nc = len(self.cls)
        self.sound = []; self.prev = None; self.G = []; self.B = []; self.pic = 0; self.p = 0.5; self.view = []
        self.inb = None; self.strong = 0; self.armed = False; self.lens = []

    @staticmethod
    def lin(L, x):
        return float(np.sum((np.asarray(x, np.float32) - np.asarray(L["mu"], np.float32)) / np.asarray(L["sd"], np.float32) * np.asarray(L["w"], np.float32)) + L["b"])

    def step(self, scores, emb, dt=1, slate=False):  # dt = seconds since the last check (stickiness is per second)
        m = self.m; nc = self.nc
        logs = np.log(np.asarray(scores, np.float32)[self.cls] + np.float32(1e-3)).astype(np.float32)
        self.sound.append(logs); self.sound = self.sound[-9:]
        n = len(self.sound)
        f = np.zeros(2 * nc, np.float32)
        a, b = max(n - 3, 0), n
        if b > a: f[:nc] = np.mean(self.sound[a:b], 0)
        a, b = max(n - 9, 0), max(n - 3, 0)
        if b > a: f[nc:] = np.mean(self.sound[a:b], 0)
        la = float(np.clip(self.lin(m["audio"], f), -8, 8))
        if emb is not None:
            e = np.asarray(emb, np.float32); e = e / (np.sqrt(np.dot(e.astype(np.float64), e)) + 1e-9)
            avg = e if self.prev is None else (e + self.prev) / 2
            self.prev = e
            lv = float(np.clip(self.lin(m["video"], avg), -8, 8))
            k = m["knn"]
            kv = 0.0
            if self.pic >= k["warm"] and len(self.G) >= 10 and len(self.B) >= 10:
                def top(mem):
                    s = np.sort(np.array(mem) @ e.astype(np.float64))[-k["k"]:]
                    return s.mean()
                kv = (top(self.B) - top(self.G)) * k["scale"]
            seed = 0.5 * la + 0.5 * lv
            if seed < -k["seed"]: self.G.append(e); self.G = self.G[-k["cap"]:]
            elif seed > k["seed"]: self.B.append(e); self.B = self.B[-k["cap"]:]
            self.pic += 1
            fz = m["fuse_av"]
            s = fz["wa"] * la + fz["wv"] * lv + fz["wk"] * kv + fz["bias"]
            self.view.append(lv + kv); self.view = self.view[-3:]
            if fz.get("gate") is not None:  # clearly-game picture overrules break-like sound
                s = min(s, max(fz["gate"] + fz.get("gateK", 0.0) * sum(self.view) / 3.0, -10.0))
            lg = float(np.clip(s, -10, 10)); stay, sb = fz["stay"], fz.get("stayBreak", fz["stay"])
        else:
            self.prev = None; self.view = []
            fz = m["fuse_a"]
            lg = float(np.clip(fz["wa"] * la + fz["bias"], -10, 10)); stay, sb = fz["stay"], fz.get("stayBreak", fz["stay"])
        dt = min(max(int(dt), 1), 10)
        h = m.get("hold")  # hold early in a break (BreakDetector.kt, lab_bug.py "hold only")
        if h and self.p > 0.5 and self.inb is not None:
            self.inb += dt
            if lg > h["hi"]: self.strong += 1
            if slate or self.strong >= h["arm"]: self.armed = True
            usual = float(np.mean(self.lens)) if self.lens else h["prior"]
            if self.armed and self.inb < h["frac"] * usual and lg > -h["strong"]: lg = max(lg, 0.0)
        stay, sb = stay ** dt, sb ** dt
        prior = self.p * sb + (1 - self.p) * (1 - stay)
        lo = np.log(prior / (1 - prior)) + lg
        q = float(np.clip(1 / (1 + np.exp(-np.clip(lo, -30, 30))), 1e-3, 1 - 1e-3))
        if h:
            if q > 0.5 >= self.p:
                self.inb = 0.0; self.strong = 0; self.armed = False
            elif q <= 0.5 < self.p:
                if self.inb is not None and self.inb >= h["minLength"]:
                    self.lens.append(self.inb); self.lens = self.lens[-h["keep"]:]
                self.inb = None
        self.p = q
        return self.p


def main():
    m = json.loads(Path(sys.argv[1]).read_text()); sid = sys.argv[2]; a, b = int(sys.argv[3]), int(sys.argv[4])
    Y = np.load(LAB / "feat" / f"{sid}_yam.npz")["Y"]; E = np.load(LAB / "feat" / f"{sid}_vis_mnv3s_embed01.npz")["E"]
    d = Detector(m)
    # The app's schedule: every 2 s, every 5 s in every 3rd minute (a Multi-View box you're not on).
    times, i = [], a
    while i < b:
        times.append(i); i += 5 if (i // 60) % 3 == 2 else 2
    with open(sys.argv[5], "wb") as f:
        f.write(struct.pack("<i", -2)); f.write(struct.pack("<i", len(times)))
        prev = None
        for i in times:
            dt = 1 if prev is None else i - prev; prev = i
            emb = None if (i // 60) % 5 == 4 else E[i]  # every 5th minute without a picture, to test both modes
            p = d.step(Y[i], emb, dt)
            f.write(struct.pack("<i", dt))
            f.write(np.asarray(Y[i], "<f4").tobytes()); f.write((np.asarray(emb, "<f4") if emb is not None else np.full(1024, np.nan, "<f4")).tobytes())
            f.write(struct.pack("<f", p))
    print("wrote", len(times), "checks")


if __name__ == "__main__":
    main()
