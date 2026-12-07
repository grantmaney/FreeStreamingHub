"""
Game-time stream sync: runs the feed sync while a team you follow is about to play or playing,
until the stream list has a live link for that game, and once for any game that kicked off
after the list was made.

Windows Task Scheduler runs this every 10 minutes (with pythonw, so no window). Each run:
  1. Reads the teams you follow in the TV app (the app writes them to
     /sdcard/Android/data/com.grant.freestreaminghub/files/followed_teams.txt; read over adb).
     If the TV is off or unreachable, the last copy (followed_teams_cache.txt) is used.
  2. Asks ESPN (free, no key) for today's games in every league the app shows.
  3. If a followed team's game starts within 15 minutes or is live, and the list file has no
     live link (.m3u8 etc.) for it yet, runs auto_sync_feed.py (sync + upload to the gist).
     A run is skipped when the list was refreshed in the last 8 minutes; a run stuck for
     18 minutes is stopped (browsers included) so the next check can start a fresh one.
  4. Any other game in those leagues that is live, started after the list was made (so that
     sync couldn't have caught it) and has no live link gets one sync too. A game that was
     already live at the last sync doesn't count again, so a game the source doesn't offer
     free (paywalled soccer, 2026-11-01) can't keep it syncing.
  5. Catch-up: if the list is more than 2 h 15 min old (the 2-hour task missed a run because
     the PC was off, asleep or not signed in yet), runs the sync too.
Otherwise it exits quietly. The 2-hour sync keeps running as before.

Run by hand to see what it would do:  python scripts/game_time_sync.py --check
(prints only team names, game times and yes/no; never links or the list's contents).
"""
import json
import os
import re
import subprocess
import sys
import time
import urllib.request
from datetime import datetime, timedelta, timezone
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import auto_sync_feed as feed  # noqa: E402

ROOT = feed.ROOT
# The laptop kit (scripts/make_laptop_kit.py) carries its own adb next to scripts/, and adb keeps
# the laptop's own key in android-user/ there; this PC uses the SDK's.
_KIT_ADB = ROOT / "platform-tools" / "adb.exe"
ADB = str(_KIT_ADB) if _KIT_ADB.exists() else r"C:\Dev\Android\Sdk\platform-tools\adb.exe"
ADB_HOME = str(ROOT / "android-user") if _KIT_ADB.exists() else r"C:\Dev\android-user"
TV = "192.168.1.66:5555"
TEAMS_ON_TV = "/sdcard/Android/data/com.grant.freestreaminghub/files/followed_teams.txt"
TEAMS_CACHE = ROOT / "followed_teams_cache.txt"

# Same leagues as the app (data/Sports.kt), with each one's extra scoreboard query.
LEAGUES = {
    "football/nfl": "",
    "baseball/mlb": "",
    "basketball/nba": "",
    "hockey/nhl": "",
    "football/college-football": "groups=90&limit=400",  # all of Division I (FBS + FCS)
    "basketball/mens-college-basketball": "groups=50&limit=400",
    "basketball/wnba": "",
    "soccer/usa.1": "",
    "soccer/eng.1": "",
}
BEFORE_START = timedelta(minutes=15)
LIVE_FOR_AT_MOST = timedelta(hours=4)
MIN_GAP_S = 8 * 60
STALE_AFTER_S = 135 * 60
# Normal syncs take 7-13 min. A game-time run stuck longer than this is stopped so the next
# 10-minute check can start a fresh one, instead of waiting out the 30-minute limit.
GAME_TIME_TIMEOUT_S = 18 * 60
# Same rule as the app's LiveSportsFeed.isDirectMedia: a link to a media file is live.
MEDIA_EXTENSIONS = (".m3u8", ".m3u", ".mpd", ".mp4", ".ts", ".m4s")


def followed_teams() -> list[str]:
    """From the TV when it answers (and remember them); otherwise the last remembered list."""
    env = dict(os.environ, ANDROID_USER_HOME=ADB_HOME)
    flags = getattr(subprocess, "CREATE_NO_WINDOW", 0)
    try:
        subprocess.run([ADB, "connect", TV], env=env, capture_output=True, timeout=15, creationflags=flags)
        r = subprocess.run([ADB, "-s", TV, "shell", "cat", TEAMS_ON_TV], env=env, capture_output=True, text=True, timeout=15, creationflags=flags)
        if r.returncode == 0:
            TEAMS_CACHE.write_text(r.stdout, encoding="utf-8")
    except (OSError, subprocess.TimeoutExpired):
        pass
    try:
        return [t.strip() for t in TEAMS_CACHE.read_text(encoding="utf-8").splitlines() if t.strip()]
    except OSError:
        return []


def games_today(teams: set[str]) -> list[dict]:
    """Today's ESPN games: names, nicknames, start time, state, and whether one of [teams] plays."""
    out = []
    for path, query in LEAGUES.items():
        url = f"https://site.api.espn.com/apis/site/v2/sports/{path}/scoreboard" + (f"?{query}" if query else "")
        try:
            with urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": "HubSports-sync"}), timeout=15) as resp:
                board = json.load(resp)
        except Exception:  # noqa: BLE001 - one league failing shouldn't stop the others
            continue
        for ev in board.get("events", []):
            comp = (ev.get("competitions") or [{}])[0]
            sides = [c.get("team", {}) for c in comp.get("competitors", [])]
            mine = [s for s in sides if s.get("displayName") in teams]
            try:
                start = datetime.strptime(ev["date"], "%Y-%m-%dT%H:%MZ").replace(tzinfo=timezone.utc)
            except (KeyError, ValueError):
                continue
            out.append({
                "team": (mine or sides or [{}])[0].get("displayName", "?"),
                "followed": bool(mine),
                "label": ev.get("shortName", "?"),
                "nicknames": [s.get("shortDisplayName") or s.get("name") or "" for s in sides],
                "start": start,
                "state": ev.get("status", {}).get("type", {}).get("state", ""),
            })
    return out


def in_window(game: dict, now: datetime) -> bool:
    since_start = now - game["start"]
    if game["state"] == "in":
        return since_start < LIVE_FOR_AT_MOST
    if game["state"] == "pre":
        return -BEFORE_START <= since_start < LIVE_FOR_AT_MOST
    return False


def live_titles() -> list[str]:
    """Titles of the list's entries that point at a media file (the app plays these as live)."""
    try:
        lines = [l.strip() for l in feed.LIST_FILE.read_text(encoding="utf-8").splitlines() if l.strip()]
    except OSError:
        return []

    def is_media(url: str) -> bool:
        # "page|Web=1": a second-site game page the app plays in its built-in browser.
        # "link|...&Hls=1": a playlist whose address doesn't end in .m3u8 (the fourth site's
        # links). Missed until 2026-12-06, so followed games with a stream re-synced every 10 min.
        flags = [x.strip().lower() for x in url.partition("|")[2].split("&")]
        if "web=1" in flags or "hls=1" in flags:
            return True
        p = url.split("|")[0].split("#")[0].split("?")[0].lower()
        return p.endswith(MEDIA_EXTENSIONS) or ".m3u8/" in p or ".mpd/" in p

    titles = []
    if any(l.upper().startswith("#EXTINF") for l in lines):
        title = None
        for l in lines:
            if l.upper().startswith("#EXTINF"):
                title = l.split(",", 1)[1] if "," in l else ""
            elif not l.startswith("#"):
                if title is not None and is_media(l):
                    titles.append(title)
                title = None
    else:
        for l in lines:
            if l.startswith("#"):
                continue
            parts = [p.strip() for p in l.split("|")]
            url_at = next((i for i, p in enumerate(parts) if p.lower().startswith(("https://", "http://"))), -1)
            if url_at >= 2 and is_media("|".join(parts[url_at:])):
                titles.append(parts[1])
    return titles


def has_stream(game: dict, titles: list[str]) -> bool:
    names = [n.lower() for n in game["nicknames"] if n]
    return any(any(n in t.lower() for n in names) for t in titles)


def quick_capture(wanted: list[list[str]], names: list[str]) -> bool:
    """Opens just these games on the first site, alone, and uploads at once if any got a video
    link (quick_capture.py). True if all of them did, so no full sync is needed."""
    import json
    import os
    import subprocess
    env = dict(os.environ)
    try:
        props = feed.read_properties()
    except OSError:
        props = {}
    # With the fourth site (2026-11-14) a full sync reads every game's link in about a minute, so
    # opening games one by one on the first site isn't needed (that site now scrambles most videos).
    if env.get("SPORTS_FEED_SOURCE_4") or props.get("SPORTS_FEED_SOURCE_4"):
        return False
    for name in ("SPORTS_FEED_SOURCE", "SPORTS_FEED_SOURCE_2"):
        if not env.get(name) and props.get(name):
            env[name] = props[name]
    python = sys.executable.replace("pythonw.exe", "python.exe")
    started = time.time()
    try:
        proc = subprocess.run([python, str(Path(__file__).with_name("quick_capture.py")), json.dumps(wanted)],
                              cwd=feed.ROOT, env=env, capture_output=True, text=True, timeout=8 * 60,
                              creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0))
    except subprocess.TimeoutExpired:
        feed.log(f"quick capture for {', '.join(names)}: stopped after 8 min")
        return False
    # Its output is counts only ("quick capture: 1 of 1 games got a video link").
    last = ([l for l in proc.stdout.splitlines() if l.startswith("quick capture:")] or ["no result"])[-1]
    feed.log(f"quick capture for {', '.join(names)} ({time.time() - started:.0f}s): {last.removeprefix('quick capture: ')}")
    got = re.search(r"(\d+) of \d+ games got", last)
    if got and int(got.group(1)) > 0:
        feed.main(upload_only=True)
    return proc.returncode == 0


def main() -> int:
    check_only = "--check" in sys.argv
    age = time.time() - feed.list_mtime()
    if check_only:
        print(f"list age: {age / 60:.0f} min (catch-up sync after {STALE_AFTER_S // 60} min)")
    elif age > STALE_AFTER_S:
        feed.log(f"catch-up sync: the list is {age / 3600:.1f} h old")
        return feed.main()
    teams = followed_teams()
    if check_only:
        print(f"followed teams: {len(teams)} ({', '.join(teams) or 'none'})")
    now = datetime.now(timezone.utc)
    made = datetime.fromtimestamp(feed.list_mtime(), timezone.utc)
    games = games_today(set(teams))
    titles = live_titles()
    waiting = []
    wanted = []
    for g in games:
        live_link = has_stream(g, titles)
        if g["followed"]:
            window = in_window(g, now)
            if check_only:
                local = g["start"].astimezone().strftime("%a %I:%M %p")
                print(f"  {g['team']}: {local}, state={g['state']}, game-time window={'yes' if window else 'no'}, live link in list={'yes' if live_link else 'no'}")
            if window and not live_link:
                waiting.append(g["team"])
                wanted.append([n for n in g["nicknames"] if n])
        # Any game about to start with no stream yet: the sites often put one up before kickoff,
        # and the app shows it on the game's card as soon as it's in the list. Sunday night
        # football (2026-12-06) only got its stream from a phone press 4 min after kickoff.
        elif g["state"] == "pre" and timedelta(0) <= g["start"] - now <= BEFORE_START and not live_link:
            if check_only:
                print(f"  {g['label']}: starts within {BEFORE_START.seconds // 60} min, no live link")
            waiting.append(g["label"])
            wanted.append([n for n in g["nicknames"] if n])
        # Kicked off after the list was made (5 min slack: links appear around kickoff).
        elif g["state"] == "in" and g["start"] > made - timedelta(minutes=5) and not live_link:
            if check_only:
                print(f"  {g['label']}: live, started after the list was made, no live link")
            waiting.append(g["label"])
            wanted.append([n for n in g["nicknames"] if n])
    if not waiting:
        if check_only:
            print("nothing to do")
        return 0
    if check_only:
        print(f"would sync now for: {', '.join(waiting)}")
        return 0
    # Followed teams' games and games that just kicked off: open those alone first (seconds, and
    # it doesn't miss like a full sync can); the full sync only for games that still have none.
    if quick_capture(wanted, waiting):
        return 0
    if time.time() - feed.list_mtime() < MIN_GAP_S:
        return 0  # just refreshed (by this or the 2-hour task); try again next run
    feed.log(f"game-time sync for {', '.join(waiting)}")
    return feed.main(GAME_TIME_TIMEOUT_S)


if __name__ == "__main__":
    sys.exit(main())
