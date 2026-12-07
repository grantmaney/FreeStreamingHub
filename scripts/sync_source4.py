"""Stream list from SPORTS_FEED_SOURCE_4 (added 2026-11-14, when the first site started scrambling
most games' playlists).

The site's home page lists every game (live, later today, tomorrow) as a link
/<sport>/<slug>/<id> (fights and shows: /<slug>/<sport>/<slug>) whose text holds the status
("IN PROGRESS", "9:20 - 2ND HALF", a start time, "2 hours ago"). A game page holds a player frame
from another host, and that frame's own setup code names the game's playlist (SOURCE = "...").
The playlist only answers with the player frame as Referer, so each link is saved as
`link|Referer=<player frame>&Origin=<its site>`, like the other sources' links.

No clicking or playing: pages are read as plain HTTP requests, so a run takes a minute or two.
Run through sync_sports_feed.py (which calls main4() when SPORTS_FEED_SOURCE_4 is set); never
print its output, it contains stream links.
"""
import asyncio
import html as htmllib
import json
import os
import re
import urllib.parse
from pathlib import Path

from playwright.async_api import async_playwright

SOURCE4 = os.environ.get("SPORTS_FEED_SOURCE_4", "").strip().rstrip("/")
PROJECT_ROOT = Path(__file__).resolve().parent.parent
OUTPUT_FILE = PROJECT_ROOT / "list.txt"
SUMMARY_FILE = PROJECT_ROOT / "sync_summary.txt"
USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36"
AT_ONCE = 4

# The site's sport part of a game's address -> the league name the app expects in the list.
# ("ncaa" is college basketball here; college football is "cfb".)
SPORT_LEAGUE = {
    "cfb": "NCAAF", "ncaaf": "NCAAF", "ncaa": "NCAAB", "ncaab": "NCAAB", "nfl": "NFL", "nba": "NBA",
    "wnba": "WNBA", "nhl": "NHL", "mlb": "MLB", "mls": "MLS", "f1": "F1", "formula-1": "F1",
    "nascar": "NASCAR", "ufc": "UFC", "mma": "UFC",
}
SPORTS = set(SPORT_LEAGUE) | {"boxing", "aew", "wwe", "soccer", "football", "golf", "tennis", "racing", "motogp", "indycar"}

LIVE_RE = re.compile(r"\b(in progress|live|half|halftime|quarter|q[1-4]|period|[1-3](st|nd|rd) (period|half)|ot|overtime|inning|top|bot|bottom|mid|end of)\b|\bago\b", re.I)
FINAL_RE = re.compile(r"\b(final|ft|ended|finished|full time)\b", re.I)
LATER_RE = re.compile(r"\b\d{1,2}:\d{2}\s*[ap]m\b|\bfrom now\b|\btomorrow\b", re.I)
# Fights/shows show their start as "2 hours ago": past ~6 h they're over.
AGO_RE = re.compile(r"(\d+)\s+(minute|hour|day)s?\s+ago", re.I)


def game_sport(url: str) -> str | None:
    parts = [p for p in urllib.parse.urlparse(url).path.split("/") if p]
    if len(parts) >= 3 and parts[0].lower() in SPORTS:
        return parts[0].lower()
    if len(parts) >= 3 and parts[1].lower() in SPORTS:
        return parts[1].lower()
    return None


def state_of(text: str) -> str:
    # Every card ends in "Live Streams", which says nothing about the game.
    t = re.sub(r"\blive streams?\b", " ", text.lower())
    if FINAL_RE.search(t):
        return "final"
    m = AGO_RE.search(t)
    if m:
        n, unit = int(m.group(1)), m.group(2).lower()
        hours = n / 60 if unit == "minute" else n if unit == "hour" else n * 24
        return "live" if hours <= 6 else "final"
    if re.search(r"\bin progress\b|\bhalf\b|\bquarter\b|\bperiod\b|\binning\b|\bovertime\b|\blive\b", t):
        return "live"
    if LATER_RE.search(t):
        return "later"
    return "live" if LIVE_RE.search(t) else "unknown"


def title_from_card(text: str) -> str:
    """'Brigham Young Cougars IN PROGRESS Baylor Bears Live Streams' -> 'Brigham Young Cougars vs Baylor Bears'."""
    t = re.sub(r"\s*Live Streams?\s*$", "", text.strip(), flags=re.I)
    t = re.sub(r"\s+-\s+\d{1,2}:\d{2}\s*[AP]M\s+ET.*$", "", t)            # "UFC 334 - 05:00 PM ET 2 hours ago"
    parts = re.split(r"\s+(?:IN PROGRESS|FINAL|HALFTIME|\d{1,2}:\d{2}\s*[AP]M|\d{1,2}:\d{2}\s*-\s*[^A-Z]*\d?\w*\s*(?:HALF|QUARTER|PERIOD|QTR|OT)|\d\w*\s+(?:HALF|QUARTER|PERIOD))\s+", t, maxsplit=1)
    return f"{parts[0].strip()} vs {parts[1].strip()}" if len(parts) == 2 and parts[1].strip() else t


def _js_text(raw: str) -> str:
    """A JavaScript string's text: "Montr\\u00e9al" -> "Montréal", "\\/" -> "/", HTML entities decoded."""
    try:
        raw = json.loads('"' + raw.replace('"', '\\"') + '"')
    except ValueError:
        raw = raw.replace("\\/", "/")
    return htmllib.unescape(raw)


def _norm(text: str) -> str:
    return " " + re.sub(r"[^a-z0-9]+", " ", text.lower().replace("&", " and ")).strip() + " "


def espn_live_games() -> list[tuple[set[str], set[str]]]:
    """ESPN's games on right now, as (full team names, nicknames) per game. The site's own status
    can be wrong (2026-11-15: a live Sunday night game was listed as starting at "01:20 AM"), so a
    game ESPN has as live is opened whatever its card says. Empty when ESPN can't be read."""
    import urllib.request
    try:
        from game_time_sync import LEAGUES
    except Exception:  # noqa: BLE001
        return []
    out = []
    for path, query in LEAGUES.items():
        url = f"https://site.api.espn.com/apis/site/v2/sports/{path}/scoreboard" + (f"?{query}" if query else "")
        try:
            with urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": "HubSports-sync"}), timeout=15) as r:
                board = json.load(r)
        except Exception:  # noqa: BLE001 - one league failing shouldn't stop the others
            continue
        for ev in board.get("events", []):
            if ev.get("status", {}).get("type", {}).get("state") != "in":
                continue
            sides = [c.get("team", {}) for c in ((ev.get("competitions") or [{}])[0]).get("competitors", [])]
            full = {_norm(t.get("displayName", "")) for t in sides} - {"  "}
            nick = {_norm(t.get("name", "")) for t in sides} - {"  "}
            out.append((full, nick))
    return out


def espn_says_live(game: dict, live: list) -> bool:
    """A full team name, or both nicknames, in the card's title or the game's address."""
    text = _norm(game["title"] + " " + urllib.parse.urlparse(game["url"]).path.replace("-", " "))
    return any(any(f in text for f in full) or (len(nick) == 2 and all(n in text for n in nick))
               for full, nick in live)


async def read_player(req, game_url: str) -> dict:
    """{'url', 'referer', 'origin', 'title'} of a game page's playlist, or {} when it has none."""
    r = await req.get(game_url, headers={"Referer": "/".join(game_url.split("/")[:3]) + "/"}, timeout=20000)
    if r.status != 200:
        return {}
    page = await r.text()
    frames = [htmllib.unescape(m) for m in re.findall(r"<iframe[^>]+src=[\"']([^\"']+)[\"']", page, re.I)]
    for frame in frames:
        frame = urllib.parse.urljoin(game_url, frame)
        if not frame.startswith("http"):
            continue
        fr = await req.get(frame, headers={"Referer": game_url}, timeout=20000)
        if fr.status != 200:
            continue
        code = await fr.text()
        m = re.search(r"\bSOURCE\s*=\s*[\"']([^\"']+)[\"']", code)
        if not m:
            continue
        src = urllib.parse.urljoin(frame, m.group(1).replace("\\/", "/"))
        t = re.search(r"\bTITLE\s*=\s*[\"']([^\"']+)[\"']", code)
        origin = "/".join(frame.split("/")[:3])
        return {"url": src, "referer": frame, "origin": origin,
                "title": _js_text(t.group(1)) if t else ""}
    return {}


async def playable(req, url: str, headers: dict) -> bool:
    """A real playlist whose first quality level (if it has levels) is a real playlist too."""
    try:
        r = await req.get(url, headers=headers, timeout=15000)
        body = await r.text()
        if r.status != 200 or not body.lstrip().startswith("#EXTM3U"):
            return False
        lines = [l.strip() for l in body.splitlines() if l.strip()]
        if not any(l.startswith("#EXT-X-STREAM-INF") for l in lines):
            return any(not l.startswith("#") for l in lines)
        first = next((l for l in lines if not l.startswith("#")), "")
        if not first:
            return False
        lv = await req.get(urllib.parse.urljoin(r.url, first), headers=headers, timeout=15000)
        return lv.status == 200 and (await lv.text()).lstrip().startswith("#EXTM3U")
    except Exception:
        return False


async def main4() -> None:
    print("Reading the game list...")
    async with async_playwright() as p:
        browser = await p.chromium.launch(headless=False)
        ctx = await browser.new_context(viewport={"width": 1280, "height": 720}, user_agent=USER_AGENT)
        page = await ctx.new_page()
        games: dict[str, dict] = {}
        await page.goto(SOURCE4 + "/", timeout=45000, wait_until="domcontentloaded")
        await page.wait_for_timeout(3000)
        # The address may redirect (another host, www or not); the game links use the one it lands on.
        base = "/".join(page.url.split("/")[:3])
        # The sport pages in the menu, in case one lists games the home page doesn't.
        menu = await page.evaluate("""(base) => [...document.querySelectorAll('a[href]')]
            .map(a => a.href.split('#')[0]).filter(h => h.startsWith(base) && /streams\\d*\\/?$/i.test(h))""", base)
        seen_pages = set()
        for url in [base + "/"] + sorted(set(menu)):
            try:
                if url != base + "/":
                    await page.goto(url, timeout=30000, wait_until="domcontentloaded")
                    await page.wait_for_timeout(1500)
                landed = page.url.split("#")[0].rstrip("/")
                if landed in seen_pages:
                    continue
                seen_pages.add(landed)
                for href, text in await page.evaluate("() => [...document.querySelectorAll('a[href]')].map(a => [a.href.split('#')[0], (a.innerText || '').replace(/\\s+/g, ' ').trim()])"):
                    if not href.startswith(base) or not game_sport(href):
                        continue
                    if href not in games or len(text) > len(games[href]["text"]):
                        games[href] = {"url": href, "text": text, "sport": game_sport(href)}
            except Exception as e:
                print(f"Page skipped: {type(e).__name__}")
        await browser.close()

        live_on_espn = espn_live_games()
        for g in games.values():
            g["state"] = state_of(g["text"])
            g["title"] = title_from_card(g["text"])
            if g["state"] in ("later", "final") and espn_says_live(g, live_on_espn):
                g["state"] = "live"
        counts = {s: sum(1 for g in games.values() if g["state"] == s) for s in ("live", "unknown", "later", "final")}
        print(f"Games: {counts}")
        if os.environ.get("HUB_DISCOVER_ONLY"):
            per = {}
            for g in games.values():
                per.setdefault(g["sport"], {}).setdefault(g["state"], 0)
                per[g["sport"]][g["state"]] += 1
            for sport, c in sorted(per.items()):
                print(f"  {sport}: {c}")
            return

        req = await p.request.new_context(user_agent=USER_AGENT)
        gate = asyncio.Semaphore(AT_ONCE)

        async def check(g):
            async with gate:
                try:
                    info = await read_player(req, g["url"])
                    if info and await playable(req, info["url"], {"Referer": info["referer"], "Origin": info["origin"]}):
                        return info
                except Exception:
                    pass
                return {}

        # Today's not-started games are opened too (up to 60): the site often has the stream up
        # before its card says it started. Sunday night football 2026-12-06 was still "later" on
        # the 5:10 and 5:20 PM syncs, so it had no stream until a phone press at 5:24.
        later_today = [g for g in games.values() if g["state"] == "later" and not re.search(r"\btomorrow\b", g["text"], re.I)]
        to_open = [g for g in games.values() if g["state"] in ("live", "unknown")] + later_today[:60]
        print(f"Checking {len(to_open)} games...")
        results = await asyncio.gather(*(check(g) for g in to_open))
        await req.dispose()

    lines = ["# Category | Title | StreamURL"]
    per = {}
    for g, info in zip(to_open, results):
        league = SPORT_LEAGUE.get(g["sport"]) or "Live Sports"
        title = (info.get("title") or g["title"]).replace("|", "-").strip()
        c = per.setdefault(g["sport"], {"live": 0, "video": 0})
        if g["state"] == "live":
            c["live"] += 1
            c["video"] += bool(info)
        if info:
            suffix = "&".join(f"{k}={urllib.parse.quote(v, safe=':/')}" for k, v in (("Referer", info["referer"]), ("Origin", info["origin"])))
            # The links end in ".../load-playlist", not ".m3u8": Hls=1 tells the app (and the
            # uploader) it's a video playlist, not a web page.
            if ".m3u8" not in info["url"].split("?")[0].lower():
                suffix += "&Hls=1"
            lines.append(f"{league} | {title} | {info['url']}|{suffix}")
        else:
            lines.append(f"{league} | {title} | {g['url']}")
    opened = {g["url"] for g in to_open}
    for g in games.values():
        if g["state"] == "later" and g["url"] not in opened:
            lines.append(f"{SPORT_LEAGUE.get(g['sport']) or 'Live Sports'} | {g['title'].replace('|', '-')} | {g['url']}")
    try:
        SUMMARY_FILE.write_text("; ".join(f"{s} {c['video']}/{c['live']} live" for s, c in sorted(per.items()) if c["live"]), encoding="utf-8")
    except Exception:
        pass
    if len(lines) > 1:
        OUTPUT_FILE.write_text("\n".join(lines) + "\n", encoding="utf-8")
        print(f"Wrote {len(lines) - 1} lines ({sum(bool(r) for r in results)} with video).")
    else:
        print("No games found; nothing written.")
