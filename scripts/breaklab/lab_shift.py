"""Best time shift between the app's log clock and the labels, per stream (agreement of c>0.5 with B/G)."""
import json, re, sys
from collections import defaultdict
from pathlib import Path
sys.path.insert(0, str(Path(__file__).parent))
from lab_eval_app import label

rows = defaultdict(list)
for line in Path(sys.argv[1]).read_text().splitlines():
    m = re.search(r"t=(\d+) c=([\d.]+)", line)
    if m and int(m.group(1)) >= 1_000_000_000:
        t = int(m.group(1)); rows[f"s{t // 1_000_000_000:02d}"].append(((t % 1_000_000_000) / 1000, float(m.group(2)) > 0.5))
for sid, r in rows.items():
    best = []
    for sh in range(-60, 61, 2):
        ok = n = 0
        for t, on in r:
            k = label(sid, t + sh)
            if k in ("G", "B"):
                n += 1; ok += (k == "B") == on
        if n: best.append((ok / n, sh))
    best.sort(reverse=True)
    print(sid, "best shifts (agreement, seconds to add to app clock):", [(round(a, 3), s) for a, s in best[:5]], "shift 0:", [round(a, 3) for a, s in best if s == 0])
