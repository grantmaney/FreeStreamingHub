"""Watch the emulator for MINUTES: a screenshot every STEP s (small copy kept with the emulator's
clock time), then dump the HubBreaks log. Afterwards build contact sheets with the detector's chance
at each screenshot (red frame = muted/break, green = game).
usage: python -I lab_watch.py NAME MINUTES [STEP]"""
import io, os, re, subprocess, sys, time
from pathlib import Path
from PIL import Image, ImageDraw

ADB = r"C:\Dev\Android\Sdk\platform-tools\adb.exe"
ENV = dict(os.environ, ANDROID_USER_HOME=r"C:\Dev\android-user", ANDROID_SERIAL="emulator-5554")
LAB = Path(r"C:\Dev\breaklab")


def adb(*a, binary=False):
    return subprocess.run([ADB, *a], capture_output=True, env=ENV).stdout if binary else subprocess.run([ADB, *a], capture_output=True, text=True, env=ENV).stdout


def main():
    name, minutes = sys.argv[1], float(sys.argv[2]); step = float(sys.argv[3]) if len(sys.argv) > 3 else 5
    out = LAB / "watch" / name; out.mkdir(parents=True, exist_ok=True)
    end = time.time() + minutes * 60
    shots = []
    while time.time() < end:
        t0 = time.time()
        clock = adb("shell", "date", "+%H:%M:%S").strip()
        png = adb("exec-out", "screencap", "-p", binary=True)
        try:
            im = Image.open(io.BytesIO(png)).convert("RGB").resize((320, 180))
            im.save(out / f"{clock.replace(':', '')}.jpg", quality=80)
            shots.append(clock)
        except Exception:
            pass
        time.sleep(max(0, step - (time.time() - t0)))
    log = adb("logcat", "-d", "-v", "time", "-s", "HubBreaks:I")
    (out / "breaks.log").write_text(log)
    print(name, len(shots), "shots,", log.count("\n"), "log lines")


def sheet(name, cols=12, rows=8):
    d = LAB / "watch" / name
    log = (d / "breaks.log").read_text().splitlines()
    by_sec = {}
    for line in log:
        m = re.search(r"(\d\d:\d\d:\d\d)\.\d+ I/HubBreaks\(\s*\d+\): p=(\w+) t=-?\d+ c=([\d.]+)", line)
        if m:
            by_sec.setdefault(m.group(1), {})[m.group(2)] = float(m.group(3))
    shots = sorted(p for p in d.glob("*.jpg"))
    per = cols * rows
    for k in range(0, len(shots), per):
        S = Image.new("RGB", (cols * 160, rows * 104), "black"); dr = ImageDraw.Draw(S)
        for j, p in enumerate(shots[k:k + per]):
            hh = p.stem; ts = f"{hh[:2]}:{hh[2:4]}:{hh[4:]}"
            im = Image.open(p).resize((160, 90))
            x, y = (j % cols) * 160, (j // cols) * 104
            S.paste(im, (x, y + 14))
            # chance per player at that second (or the closest before)
            cands = [v for s, v in sorted(by_sec.items()) if s <= ts]
            txt = ts
            if cands:
                c = cands[-1]
                txt += " " + " ".join(f"{v:.2f}" for v in c.values())
                if any(v > 0.5 for v in c.values()):
                    dr.rectangle([x, y + 14, x + 159, y + 103], outline="red", width=3)
            dr.text((x + 2, y + 1), txt, fill="yellow")
        S.save(d / f"sheet_{k // per:02d}.png")
        print(d / f"sheet_{k // per:02d}.png")


if __name__ == "__main__":
    if sys.argv[1] == "sheet":
        sheet(sys.argv[2])
    else:
        main()
