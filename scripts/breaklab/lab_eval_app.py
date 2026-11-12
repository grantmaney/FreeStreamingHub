"""Score the APP's own decisions (HubBreaks log from a replay test) against the labels.
t= in the log is ms of the replayed stream's clock: sid number x 1e9 + recording ms.
usage: python -I lab_eval_app.py breaks.log"""
import json, re, sys
from collections import defaultdict
from pathlib import Path

L = json.loads(Path(r"C:\Dev\breaklab\labels.json").read_text())
TEST = json.loads(Path(r"C:\Dev\breaklab\labels_test.json").read_text())


def label(sid, t):
    tl = TEST.get(sid)
    if tl and tl["start"] <= t < tl["end"]:
        for a, b, k in tl["ranges"]:
            if a <= t < b + 1:
                return k
        return "G"
    lab = L.get(sid)
    if not lab or t >= lab["end"]:
        return None
    for a, b, k in lab["ranges"]:
        if a <= t < b + 1:
            return k
    return "G"


def main():
    rows = defaultdict(list)
    for line in Path(sys.argv[1]).read_text().splitlines():
        m = re.search(r"p=(\w+) t=(\d+) c=([\d.]+) a=(-?[\d.]+) v=(\S+) k=(-?[\d.]+)", line)
        if not m or int(m.group(2)) < 1_000_000_000:
            continue
        t = int(m.group(2)); sid = f"s{t // 1_000_000_000:02d}"; sec = (t % 1_000_000_000) / 1000
        rows[(m.group(1), sid)].append((sec, float(m.group(3)), m.group(5) != "-"))
    for (p, sid), r in rows.items():
        r.sort()
        n = fm = g = mb = b = 0; studio = []; pics = sum(1 for x in r if x[2])
        trans = []
        prev = None
        for sec, c, pic in r:
            k = label(sid, sec)
            on = c > 0.5
            if k is None or k == "X":
                prev = None; continue
            if k == "G":
                g += 1; fm += on
            elif k == "B":
                b += 1; mb += not on
            else:
                studio.append(on)
            if prev is not None and prev != k and {prev, k} == {"G", "B"}:
                trans.append((sec, prev + ">" + k))
            prev = k
        # latency at each labelled transition: seconds until the decision matches
        lat = []
        for ts, kind in trans:
            want = kind.endswith("B")
            later = [(s, c) for s, c, _ in r if s >= ts]
            hit = next((s for s, c in later if (c > 0.5) == want), None)
            lat.append((round(ts), kind, None if hit is None else round(hit - ts, 1)))
        span = f"{r[0][0]:.0f}-{r[-1][0]:.0f}s"
        print(f"player {p} on {sid} ({span}, {len(r)} s analysed, picture in {pics}): "
              f"false mutes {fm}/{g} s game ({fm / max(g, 1):.1%}) | missed {mb}/{b} s commercials ({mb / max(b, 1):.1%}) | studio muted {sum(studio)}/{len(studio)}")
        print("   transitions (time, kind, delay s):", lat)


if __name__ == "__main__":
    main()
