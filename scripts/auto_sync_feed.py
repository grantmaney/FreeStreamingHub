"""
Runs the stream-feed sync and publishes the result to the GitHub gist the TV app reads.

Windows Task Scheduler runs this (with pythonw, so no window pops up):
  1. python scripts/sync_sports_feed.py   (unchanged; writes the list file in the repo root)
  2. uploads that file to the gist via GitHub's API (PATCH /gists/{id}), plus an M3U copy
     (hub_sports.m3u, from feed_to_m3u.py) for phone players like VLC

--upload-only skips step 1 and uploads the list file as it is now.

The PC may be asleep between runs: the task wakes it (Task Scheduler "wake the computer"), this
script keeps it awake until the upload is done (keep_awake), waits for the network to come back,
and Windows puts it back to sleep once it's idle again.

Settings come from local.properties in the repo root:
  GIST_TOKEN              a fine-grained GitHub token with only "Gists: Read and write"
  SPORTS_STREAM_FEED_URL  the gist's raw link the app already uses (gives the gist id and file name)

Safety: the token, the gist link and the list's contents are never printed or logged. The log
(feed_sync.log in the repo root, git-ignored) records only times, success/failure and sizes.
"""
import json
import os
import subprocess
import sys
import time
import urllib.error
import urllib.request
from datetime import datetime
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import feed_to_m3u  # noqa: E402

ROOT = Path(__file__).resolve().parent.parent
LOG = ROOT / "feed_sync.log"
# The sync script can take 10+ minutes on busy sports days; 30 leaves room.
SYNC_TIMEOUT_S = 30 * 60


def log(msg: str) -> None:
    line = f"{datetime.now():%Y-%m-%d %H:%M:%S}  {msg}\n"
    with LOG.open("a", encoding="utf-8") as f:
        f.write(line)
    # Keep the log short: the last 300 lines.
    lines = LOG.read_text(encoding="utf-8").splitlines(keepends=True)
    if len(lines) > 300:
        LOG.write_text("".join(lines[-300:]), encoding="utf-8")


def read_properties() -> dict:
    props = {}
    path = ROOT / "local.properties"
    for raw in path.read_text(encoding="utf-8").splitlines():
        line = raw.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        key, value = line.split("=", 1)
        props[key.strip()] = value.strip()
    return props


def gist_target(feed_url: str) -> tuple[str, str]:
    """(gist id, file name) from https://gist.githubusercontent.com/<user>/<id>/raw[/<rev>]/<file>."""
    parts = feed_url.split("?")[0].rstrip("/").split("/")
    # ['https:', '', 'gist.githubusercontent.com', user, id, 'raw', ..., file]
    if len(parts) < 7 or "gist.githubusercontent.com" not in parts[2] or parts[5] != "raw":
        raise ValueError("SPORTS_STREAM_FEED_URL isn't a gist raw link")
    return parts[4], parts[-1]


# Runs the sync script with every Playwright browser forced headless (no window), without
# changing the script: Playwright's launch functions are wrapped before the script starts.
HEADLESS_LAUNCHER = """
import runpy, sys
for mod in ("playwright.async_api", "playwright.sync_api"):
    try:
        BrowserType = __import__(mod, fromlist=["BrowserType"]).BrowserType
    except Exception:
        continue
    for name in ("launch", "launch_persistent_context"):
        orig = getattr(BrowserType, name)
        if mod.endswith("async_api"):
            async def forced(self, *a, _orig=orig, **k):
                k["headless"] = True
                return await _orig(self, *a, **k)
        else:
            def forced(self, *a, _orig=orig, **k):
                k["headless"] = True
                return _orig(self, *a, **k)
        setattr(BrowserType, name, forced)
sys.path.insert(0, "scripts")
sys.argv = ["scripts/sync_sports_feed.py"]
runpy.run_path("scripts/sync_sports_feed.py", run_name="__main__")
"""


LIST_FILE = ROOT / "list.txt"


def list_lines() -> int:
    """How many entries the list file has now (0 if it's missing)."""
    try:
        text = LIST_FILE.read_text(encoding="utf-8")
    except OSError:
        return 0
    return sum(1 for line in text.splitlines() if line.strip() and not line.startswith("#"))


def list_mtime() -> float:
    try:
        return LIST_FILE.stat().st_mtime
    except OSError:
        return 0.0


def run_sync(timeout_s: int) -> bool:
    """Headless first (no window); a normal run only if that fails or doesn't write a new list.
    A run that hangs past [timeout_s] is stopped and not retried (a second try would usually hang
    too and double the wait; the next scheduled run tries again).
    With --visible, only the normal run (a browser window opens, like running the script by hand)."""
    if "--visible" in sys.argv:
        return run_once(headless=False, timeout_s=timeout_s) == "ok"
    before = list_mtime()
    result = run_once(headless=True, timeout_s=timeout_s)
    if result == "ok" and list_mtime() > before and list_lines() > 0:
        return True
    if result == "timeout":
        return False
    log("sync: headless run failed or found nothing; trying a normal (visible) run")
    return run_once(headless=False, timeout_s=timeout_s) == "ok"


def kill_tree(pid: int) -> None:
    """Stops a process and everything it started (the sync's browser windows included)."""
    subprocess.run(["taskkill", "/PID", str(pid), "/T", "/F"], capture_output=True,
                   creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0))


def run_once(headless: bool, timeout_s: int) -> str:
    """"ok", "failed" or "timeout"."""
    started = time.time()
    python = sys.executable.replace("pythonw.exe", "python.exe")
    args = [python, "-c", HEADLESS_LAUNCHER] if headless else [python, "scripts/sync_sports_feed.py"]
    # The sync script reads its source site from SPORTS_FEED_SOURCE; it's kept private in
    # local.properties, so pass it along unless it's already set in Windows.
    # SPORTS_FEED_SOURCE_2 (the second site, for live games the first one has paywalled) too.
    env = dict(os.environ)
    for name in ("SPORTS_FEED_SOURCE", "SPORTS_FEED_SOURCE_2", "SPORTS_FEED_SOURCE_4"):
        if env.get(name):
            continue
        try:
            source = read_properties().get(name, "")
        except OSError:
            source = ""
        if source:
            env[name] = source
    # The scraper stops opening game pages 8 min before this run's limit (the 18-min game-time runs
    # were cut off with a fixed 22-min budget on 2026-11-14), so it always gets to write its list.
    env.setdefault("HUB_GAMES_BUDGET_S", str(max(5 * 60, timeout_s - 8 * 60)))
    # The sync script's own output isn't kept: it may contain stream links.
    proc = subprocess.Popen(
        args,
        cwd=ROOT,
        env=env,
        stdout=subprocess.DEVNULL,
        stderr=subprocess.DEVNULL,
        creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0),
    )
    try:
        code = proc.wait(timeout=timeout_s)
    except subprocess.TimeoutExpired:
        kill_tree(proc.pid)
        log(f"sync ({'headless' if headless else 'visible'}): stopped, still running after {timeout_s // 60} min")
        return "timeout"
    log(f"sync ({'headless' if headless else 'visible'}): exit code {code} after {time.time() - started:.0f}s")
    return "ok" if code == 0 else "failed"


def upload(token: str, gist_id: str, files: dict[str, str]) -> None:
    body = json.dumps({"files": {name: {"content": content} for name, content in files.items()}}).encode("utf-8")
    req = urllib.request.Request(
        f"https://api.github.com/gists/{gist_id}",
        data=body,
        method="PATCH",
        headers={
            "Authorization": f"Bearer {token}",
            "Accept": "application/vnd.github+json",
            "X-GitHub-Api-Version": "2022-11-28",
            "Content-Type": "application/json",
            "User-Agent": "FreeStreamingHub-feed-sync",
        },
    )
    with urllib.request.urlopen(req, timeout=30) as resp:
        if resp.status != 200:
            raise RuntimeError(f"GitHub answered {resp.status}")


LOCK = ROOT / "feed_sync.lock"


def keep_awake(on: bool) -> None:
    """Tells Windows not to sleep while this run is working (on=False lets it sleep again)."""
    try:
        import ctypes
        ES_CONTINUOUS, ES_SYSTEM_REQUIRED = 0x80000000, 0x00000001
        ctypes.windll.kernel32.SetThreadExecutionState(ES_CONTINUOUS | (ES_SYSTEM_REQUIRED if on else 0))
    except Exception:  # noqa: BLE001 - not on Windows
        pass


def wait_for_network(limit_s: int = 90) -> bool:
    """Right after waking from sleep the network takes a few seconds to come back."""
    end = time.time() + limit_s
    while True:
        try:
            urllib.request.urlopen("https://api.github.com", timeout=5).close()
            return True
        except urllib.error.HTTPError:
            return True  # any answer means the network is up
        except Exception:  # noqa: BLE001
            if time.time() > end:
                return False
            time.sleep(5)


def main(timeout_s: int = SYNC_TIMEOUT_S, upload_only: bool = False) -> int:
    """One sync at a time: the 2-hour task and the game-time task can both call this."""
    try:
        if LOCK.exists() and time.time() - LOCK.stat().st_mtime > SYNC_TIMEOUT_S * 2 + 120:
            LOCK.unlink()  # left behind by a run that was killed
        fd = os.open(LOCK, os.O_CREAT | os.O_EXCL | os.O_WRONLY)
        os.close(fd)
    except FileExistsError:
        log("skipped: another sync is running")
        return 0
    keep_awake(True)
    try:
        if not wait_for_network():
            log("network not up after 90 s; trying anyway")
        return sync_and_upload(timeout_s, upload_only)
    finally:
        keep_awake(False)
        LOCK.unlink(missing_ok=True)


KEPT_FILE = ROOT / "kept_streams.json"
# A working link the source leaves out of one sync stays this long after it was last seen.
KEEP_FOR_S = 3 * 3600
MEDIA_EXTENSIONS = (".m3u8", ".mpd", ".mp4", ".ts")


def _direct_media(line: str) -> str | None:
    """'Category | Title' key of a line with a direct video link (not a Web=1 page), else None."""
    parts = [p.strip() for p in line.split("|", 2)]
    if len(parts) < 3 or line.startswith("#"):
        return None
    url = parts[2].split("|")[0].split("#")[0].split("?")[0].lower()
    flags = [f.strip().lower() for f in parts[2].partition("|")[2].split("&")]
    if not (url.endswith(MEDIA_EXTENSIONS) or ".m3u8/" in url or ".mpd/" in url or "hls=1" in flags):
        return None
    return (parts[0] + "|" + parts[1]).lower()


def finished_games() -> list[tuple[set[str], set[str]]] | None:
    """Today's ESPN games that are over, as (full team names, nicknames) per game, leaving out
    teams that also have a game on now or later. None when ESPN can't be read (then nothing is
    dropped)."""
    from game_time_sync import LEAGUES
    finals, busy, ok = [], set(), False
    for path, query in LEAGUES.items():
        url = f"https://site.api.espn.com/apis/site/v2/sports/{path}/scoreboard" + (f"?{query}" if query else "")
        try:
            with urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": "HubSports-sync"}), timeout=15) as r:
                board = json.load(r)
            ok = True
        except Exception:  # noqa: BLE001 - one league failing shouldn't stop the others
            continue
        for ev in board.get("events", []):
            comp = (ev.get("competitions") or [{}])[0]
            sides = [c.get("team", {}) for c in comp.get("competitors", [])]
            full = {_norm(t.get("displayName", "")) for t in sides} - {""}
            nick = {_norm(t.get("name", "")) for t in sides} - {""}
            if ev.get("status", {}).get("type", {}).get("state") == "post":
                finals.append((full, nick))
            else:
                busy |= full
    return [(f, n) for f, n in finals if not (f & busy)] if ok else None


def _norm(text: str) -> str:
    import re as _re
    return " " + _re.sub(r"[^a-z0-9]+", " ", text.lower().replace("&", " and ")).strip() + " "


def _is_finished(line: str, finals) -> bool:
    """A list line whose title names a finished game: one team's full name, or both nicknames."""
    if not finals:
        return False
    parts = line.split("|", 2)
    if len(parts) < 3:
        return False
    title = _norm(parts[1])
    for full, nick in finals:
        if any(f in title for f in full) or (len(nick) == 2 and all(n in title for n in nick)):
            return True
    return False


def carry_over(old: str, new: str, finals=None) -> tuple[str, int]:
    """Adds back direct links from the last list that this sync didn't find (NFL RedZone drops in
    and out of the source's index, and a busy page can miss a game), for up to KEEP_FOR_S after
    the sync that last saw them, unless ESPN says that game is over ([finals]). Returns the new
    content and how many lines were kept."""
    now = time.time()
    try:
        kept = json.loads(KEPT_FILE.read_text(encoding="utf-8"))
    except (OSError, ValueError):
        kept = {}
    have = {k for k in map(_direct_media, new.splitlines()) if k}
    carried, still = [], {}
    for line in old.splitlines():
        key = _direct_media(line)
        if not key or key in have or _is_finished(line, finals):
            continue
        since = kept.get(line, now)
        if now - since < KEEP_FOR_S:
            carried.append(line)
            still[line] = since
            have.add(key)
    try:
        KEPT_FILE.write_text(json.dumps(still), encoding="utf-8")
    except OSError:
        pass
    if not carried:
        return new, 0
    return new.rstrip("\n") + "\n" + "\n".join(carried) + "\n", len(carried)


QUICK_FILE = ROOT / "quick_links.json"


def add_quick(content: str, finals=None) -> tuple[str, int]:
    """Adds links quick_capture.py caught (one game at a time, for followed teams) in the last 3 h,
    unless the list already has a direct link for that game."""
    try:
        quick = json.loads(QUICK_FILE.read_text(encoding="utf-8"))
    except (OSError, ValueError):
        return content, 0
    now = time.time()
    # Caught in the last 30 min: checked to play, so it replaces the list's line for that game
    # (2026-11-08: the list's Ducks link was an empty playlist). Older: only fills a gap.
    fresh = {_direct_media(l) for l, t in quick.items() if now - t < 30 * 60 and _direct_media(l)}
    lines = [l for l in content.splitlines() if _direct_media(l) not in fresh]
    have = {k for k in map(_direct_media, lines) if k}
    add = [l for l, t in quick.items() if now - t < KEEP_FOR_S and _direct_media(l) and _direct_media(l) not in have
           and not _is_finished(l, finals)]
    if not add:
        return content, 0
    return "\n".join(lines).rstrip("\n") + "\n" + "\n".join(add) + "\n", len(add)


def sync_and_upload(timeout_s: int, upload_only: bool = False) -> int:
    try:
        props = read_properties()
        token = props.get("GIST_TOKEN", "")
        feed_url = props.get("SPORTS_STREAM_FEED_URL", "")
        if not token:
            log("skipped: GIST_TOKEN isn't set in local.properties")
            return 1
        gist_id, file_name = gist_target(feed_url)
    except Exception as e:  # noqa: BLE001 - message never includes values
        log(f"setup failed: {type(e).__name__}")
        return 1

    try:
        previous = (ROOT / file_name).read_text(encoding="utf-8")
    except OSError:
        previous = ""
    if not upload_only and "--upload-only" not in sys.argv and not run_sync(timeout_s):
        log("upload skipped: sync failed, the gist keeps the last good list")
        return 1

    list_file = ROOT / file_name
    try:
        content = list_file.read_text(encoding="utf-8")
    except OSError as e:
        log(f"upload skipped: couldn't read the list file ({type(e).__name__})")
        return 1
    entries = sum(1 for line in content.splitlines() if line.strip() and not line.startswith("#"))
    if entries == 0:
        # Don't wipe the gist with an empty list (e.g. a sync that found nothing).
        log("upload skipped: the new list is empty, the gist keeps the last good list")
        return 1
    # Links kept from earlier lists stop once ESPN has the game as final (2026-11-14: links for
    # finished games stayed up to 3 h).
    finals = finished_games()
    content, kept_count = carry_over(previous, content, finals)
    content, quick_count = add_quick(content, finals)
    if kept_count or quick_count:
        list_file.write_text(content, encoding="utf-8")
    if kept_count:
        log(f"kept {kept_count} links from the last list that this sync didn't find")
    if quick_count:
        log(f"added {quick_count} quick-capture links")
    entries += kept_count + quick_count

    files = {file_name: content}
    try:
        playlist, streams = feed_to_m3u.to_m3u(content)
        files[feed_to_m3u.PLAYLIST_NAME] = playlist
    except Exception as e:  # noqa: BLE001 - the list still uploads without the phone copy
        streams = -1
        log(f"phone playlist skipped: {type(e).__name__}")
    try:
        upload(token, gist_id, files)
    except urllib.error.HTTPError as e:
        hint = {401: " (token wrong or expired)", 403: " (token lacks Gists: Read and write)", 404: " (gist not found for this token)"}.get(e.code, "")
        log(f"upload failed: HTTP {e.code}{hint}")
        return 1
    except Exception as e:  # noqa: BLE001
        log(f"upload failed: {type(e).__name__}")
        return 1
    log(f"uploaded: {entries} lines, {len(content.encode('utf-8'))} bytes" + (f"; phone playlist: {streams} streams" if streams >= 0 else ""))
    # Counts per sport from the sync (no titles or links), e.g. "nhl 5/6 live, 1 missed".
    summary = ROOT / "sync_summary.txt"
    try:
        if summary.stat().st_mtime > time.time() - timeout_s - 60:
            log("live games with video: " + summary.read_text(encoding="utf-8").strip()[:400])
    except OSError:
        pass
    return 0


if __name__ == "__main__":
    sys.exit(main())
