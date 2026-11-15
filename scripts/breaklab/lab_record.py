"""Break lab: record live streams from the current gist list so their commercial breaks can be studied.

Downloads the list (never printed) to C:\\Dev\\breaklab\\list_now.txt, finds direct live HLS streams in
the wanted leagues, checks each one answers, and records up to N of them with ffmpeg (stream copy, HLS
segments + a playlist, so they can be replayed later as fake-live streams). Prints only
index, league and status. A private index file (streams.json) keeps what's needed to reconnect.

usage: python lab_record.py N MINUTES [leagues comma-separated]
"""
import json, os, re, subprocess, sys, time, urllib.parse, urllib.request
from pathlib import Path

sys.path.insert(0, r"C:\Dev\projects\FreeStreamingHub\scripts")
import auto_sync_feed

LAB = Path(r"C:\Dev\breaklab")
REC = LAB / "rec"
UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Safari/537.36"
FFMPEG = r"C:\ffmpeg\ffmpeg-9.0.1-essentials_build\bin\ffmpeg.exe"


def fetch_list() -> str:
    props = auto_sync_feed.read_properties()
    url = props["SPORTS_STREAM_FEED_URL"]
    with urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": UA, "Cache-Control": "no-cache"}), timeout=30) as r:
        text = r.read().decode("utf-8", "replace")
    (LAB / "list_now.txt").write_text(text, encoding="utf-8")
    return text


def entries(text: str):
    out = []
    for line in text.splitlines():
        if line.startswith("#") or " | " not in line:
            continue
        parts = [p.strip() for p in line.split(" | ")]
        if len(parts) < 3:
            continue
        url, _, extra = parts[2].partition("|")
        flags = extra.lower()
        # Newer links end in ".../load-playlist" and carry Hls=1 instead of ".m3u8".
        if (".m3u8" not in url.lower() and "hls=1" not in flags) or "web=1" in flags:
            continue
        headers = {"User-Agent": UA}
        for kv in extra.split("&"):
            if "=" in kv:
                k, v = kv.split("=", 1)
                if k.lower() not in ("hls", "web"):
                    headers[k] = urllib.parse.unquote(v)
        if "Referer" in headers and "Origin" not in headers:
            p = urllib.parse.urlparse(headers["Referer"])
            headers["Origin"] = f"{p.scheme}://{p.netloc}"
        out.append({"league": parts[0], "title": parts[1], "url": url, "headers": headers})
    return out


def get(url, headers, timeout=15):
    with urllib.request.urlopen(urllib.request.Request(url, headers=headers), timeout=timeout) as r:
        return r.read().decode("utf-8", "replace")


def media_playlist(url, headers):
    """Pick the variant closest to 720p (enough to judge, lighter than 1080p)."""
    text = get(url, headers)
    if "#EXT-X-STREAM-INF" not in text:
        return url, text
    lines = [l.strip() for l in text.splitlines()]
    best, best_score = None, None
    for i, l in enumerate(lines):
        if l.startswith("#EXT-X-STREAM-INF") and i + 1 < len(lines):
            h = 0
            if "RESOLUTION=" in l:
                try:
                    h = int(l.split("RESOLUTION=")[1].split(",")[0].split("x")[1])
                except Exception:
                    h = 0
            score = abs(h - 720) if h else 9999
            if best_score is None or score < best_score:
                best, best_score = lines[i + 1], score
    media = urllib.parse.urljoin(url, best)
    return media, get(media, headers)


def main():
    n = int(sys.argv[1]); minutes = float(sys.argv[2])
    leagues = [l.strip().lower() for l in (sys.argv[3] if len(sys.argv) > 3 else "nba,nhl,ncaab,college basketball,ncaaf,nfl").split(",")]
    LAB.mkdir(exist_ok=True); REC.mkdir(exist_ok=True)
    found = [e for e in entries(fetch_list()) if any(l in e["league"].lower() for l in leagues)]
    print("direct streams in wanted leagues:", len(found))
    index_file = LAB / "streams.json"
    known = json.loads(index_file.read_text()) if index_file.exists() else []
    picked = []
    for e in found:
        if len(picked) >= n:
            break
        try:
            media, text = media_playlist(e["url"], e["headers"])
        except Exception as ex:
            print("  skip (", e["league"], "):", type(ex).__name__)
            continue
        segs = [l for l in text.splitlines() if l and not l.startswith("#")]
        if re.search(r"#EXT-X-KEY:.*METHOD=(?!NONE)", text):
            print("  skip (", e["league"], "): encrypted")
            continue
        if "#EXT-X-ENDLIST" in text or not segs:
            print("  skip (", e["league"], "): not live")
            continue
        e["media"] = media
        picked.append(e)
    procs = []
    start = time.time()
    for e in picked:
        idx = len(known)
        d = REC / f"s{idx:02d}"
        d.mkdir(exist_ok=True)
        e.update({"idx": idx, "dir": str(d), "started": start})
        known.append(e)
        hdr = "".join(f"{k}: {v}\r\n" for k, v in e["headers"].items() if k != "User-Agent")
        cmd = [FFMPEG, "-hide_banner", "-loglevel", "error", "-user_agent", UA, "-headers", hdr,
               "-reconnect", "1", "-reconnect_streamed", "1", "-reconnect_delay_max", "10",
               "-allowed_extensions", "ALL", "-allowed_segment_extensions", "ALL", "-extension_picky", "0",
               "-live_start_index", "-1", "-f", "hls", "-i", e["media"], "-map", "0:v:0?", "-map", "0:a:0?", "-c", "copy",
               "-t", str(int(minutes * 60)),
               "-f", "hls", "-hls_time", "4", "-hls_list_size", "0", "-hls_flags", "program_date_time",
               "-hls_segment_filename", str(d / "seg_%05d.ts"), str(d / "index.m3u8")]
        log = open(d / "ffmpeg.log", "w")
        procs.append((e, subprocess.Popen(cmd, stdout=log, stderr=log)))
        print(f"  recording s{idx:02d} ({e['league']})")
    index_file.write_text(json.dumps(known, indent=1))
    # Monitor: report segment counts every 5 min (no names).
    while any(p.poll() is None for _, p in procs):
        time.sleep(300)
        print(time.strftime("%H:%M"), " ".join(f"s{e['idx']:02d}:{len(list(Path(e['dir']).glob('seg_*.ts')))}{'' if p.poll() is None else '(done)'}" for e, p in procs), flush=True)
    print("all recordings finished")


if __name__ == "__main__":
    main()
