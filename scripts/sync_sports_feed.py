import asyncio
import datetime
import os
import re
import sys
import urllib.parse
from pathlib import Path

try:
    from playwright.async_api import async_playwright
except ImportError:
    print("Required package 'playwright' missing. Please run: pip install playwright && playwright install")
    sys.exit(1)

PROJECT_ROOT = Path(__file__).resolve().parent.parent
OUTPUT_FILE = PROJECT_ROOT / "list.txt"

MASTER_STREAM_URL = os.environ.get("SPORTS_FEED_SOURCE", "").rstrip('/') + '/'

LEAGUE_KEYWORDS = [
    ("WNBA", ["wnba"]),
    ("NCAAF", ["ncaaf", "college football", "cfb", "ncaa", "ncaa football", "ncaa-football"]),
    ("NCAAB", ["ncaab", "college basketball", "march madness"]),
    ("NFL", ["nfl", "redzone", "red zone", "super bowl"]),
    ("NBA", ["nba"]),
    ("MLB", ["mlb", "baseball", "world series"]),
    ("NHL", ["nhl", "hockey", "stanley cup"]),
    ("MLS", ["mls"]),
    ("Premier League", ["premier league", "epl"]),
    ("UFC", ["ufc", "mma"]),
    ("F1", ["f1", "formula 1", "formula one", "grand prix"]),
    ("NASCAR", ["nascar"]),
    ("PGA", ["pga", "golf"]),
]

def resolve_league(title: str, url: str) -> str:
    text = (title + " " + url).lower()
    for league, keywords in LEAGUE_KEYWORDS:
        if any(re.search(r"\b" + re.escape(kw) + r"\b", text) for kw in keywords):
            return league
    return "Live Sports"

USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36"
# Game pages checked at the same time (each in its own browser context, so popups and
# captured links can't mix between games). 3 keeps a 60-game run to a few minutes; 4 (with each
# game's server pages) got the PC rate limited by the site on a busy Sunday.
PARALLEL_PAGES = 3
# A game's other "Server N" pages opened at the same time (kept low: 4 games x 3 pages is
# already 12 players, and the PC runs short of memory with more).
SERVERS_AT_ONCE = 3
# Game pages opened per run (live ones first). A Saturday had 22 live college football games
# alone; 80 keeps even a full Saturday-plus-NFL day inside the 30-minute limit.
MAX_GAMES_OPENED = 80

# Every game link on a page with its card's text. A game link is /<sport>/<slug> (sport = one of
# the site's sport pages) or any link whose last part has "-vs-". The card is the largest box
# around the link that holds no other game, so its text is that game's status.
FIND_GAMES_JS = r"""(sports) => {
    const base = location.origin;
    const key = a => a.href.split('#')[0].split('?')[0];
    const isGame = a => {
        if (!a.href || !a.href.startsWith(base)) return false;
        const segs = new URL(a.href).pathname.split('/').filter(Boolean);
        if (segs.length < 2) return false;
        const first = segs[0].toLowerCase();
        if (first.endsWith('-streams') || ['terms', 'privacy', 'dmca', 'contact', 'about-us'].includes(first)) return false;
        return sports.includes(first) || segs[segs.length - 1].includes('-vs-');
    };
    const games = Array.from(document.querySelectorAll('a[href]')).filter(isGame);
    const out = new Map();
    for (const a of games) {
        const k = key(a);
        let card = a;
        while (card.parentElement && card.parentElement !== document.body) {
            const p = card.parentElement;
            if (games.some(x => key(x) !== k && p.contains(x))) break;
            card = p;
        }
        const cardText = (card.innerText || '').trim().replace(/\s+/g, ' ').slice(0, 400);
        const prev = out.get(k);
        if (!prev || cardText.length > prev.card.length)
            out.set(k, {url: k, text: (a.innerText || '').trim().replace(/\s+/g, ' '), card: cardText});
    }
    return Array.from(out.values());
}"""

_SMALL_WORDS = {"vs", "the", "and", "of", "at", "de", "fc", "st"}


def title_for(game: dict) -> str:
    """The link's own text when it names the game, else its address ("lsu-tigers-vs-alabama-crimson-tide-12"
    -> "LSU Tigers vs Alabama Crimson Tide")."""
    text = game.get("text", "")
    if 3 < len(text) < 120 and re.search(r"\bvs\.?\b|\bv\b|@", text, re.I):
        return text
    slug = game["url"].rstrip('/').split('/')[-1]
    slug = re.sub(r"(-\d+)+$", "", slug)
    words = [w for w in slug.split('-') if w]
    return " ".join(w if w in _SMALL_WORDS else (w.upper() if len(w) <= 3 and not w.isdigit() else w.capitalize()) for w in words)


# ---- Second site: live games the first site doesn't have (paywalled there, e.g. college basketball) ----
# Its player only runs inside its own page, so these go in the list as the game page plus "|Web=1",
# and the app opens them in its built-in browser. Matched to ESPN's live games by team names.
SECOND_SOURCE = os.environ.get("SPORTS_FEED_SOURCE_2", "").strip().rstrip('/')
S2_GAME = re.compile(r"/live/([a-z0-9]+)/(\d{4})-(\d{1,2})-(\d{1,2})/([a-z0-9-]+)")
# (list category, ESPN path, scoreboard query, the site's sport page). MLS left out for now (Grant, 2026-11-07).
S2_LEAGUES = [
    ("NCAAB", "basketball/mens-college-basketball", "groups=50&limit=400", "ncaab"),
    ("NCAAF", "football/college-football", "groups=80&limit=300", "ncaaf"),
    ("NBA", "basketball/nba", "", "nba"),
    ("NFL", "football/nfl", "", "nfl"),
    ("NHL", "hockey/nhl", "", "nhl"),
    ("WNBA", "basketball/wnba", "", "wnba"),
]


def _norm(t: str) -> str:
    return " " + re.sub(r"[^a-z0-9]+", " ", (t or "").lower()).strip() + " "


def _espn_live() -> list[dict]:
    """ESPN's live games in S2_LEAGUES: category, both teams' name variants, start day (UTC)."""
    import json
    import urllib.request
    out = []
    today = datetime.datetime.now()
    for cat, path, query, _ in S2_LEAGUES:
        for d in {today.strftime("%Y%m%d"), (today - datetime.timedelta(days=1)).strftime("%Y%m%d")}:
            q = "&".join(x for x in (f"dates={d}", query) if x)
            url = f"https://site.api.espn.com/apis/site/v2/sports/{path}/scoreboard?{q}"
            try:
                with urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": "HubSports-sync"}), timeout=20) as r:
                    events = json.load(r).get("events", [])
            except Exception:
                continue
            for e in events:
                if e.get("status", {}).get("type", {}).get("state") != "in":
                    continue
                comp = (e.get("competitions") or [{}])[0]
                sides = sorted(comp.get("competitors", []), key=lambda c: c.get("homeAway") != "away")
                if len(sides) != 2:
                    continue
                teams = [c.get("team", {}) for c in sides]
                out.append({
                    "id": e.get("id"), "cat": cat,
                    "names": [t.get("displayName", "") for t in teams],
                    "keys": [[_norm(x) for x in {t.get("displayName"), t.get("location"), t.get("shortDisplayName")} if x] for t in teams],
                    "day": (e.get("date") or "")[:10],
                })
    return list({g["id"]: g for g in out}.values())


def _both_in(keys: list[list[str]], text: str) -> bool:
    return all(any(k in text for k in ks) for ks in keys)


async def fill_from_second_site(browser, lines: list[str]) -> None:
    if not SECOND_SOURCE:
        return
    # Lines that point somewhere other than the first site's own game pages are captured streams.
    playable = [_norm(p[1]) for p in (l.split(" | ") for l in lines[1:]) if len(p) >= 3 and not p[2].startswith(MASTER_STREAM_URL)]
    missing = [g for g in _espn_live() if not any(_both_in(g["keys"], t) for t in playable)]
    print(f"Second site: {len(missing)} live games without a stream from the first site")
    if not missing:
        return
    ctx = await browser.new_context(user_agent=USER_AGENT, viewport={"width": 1280, "height": 720})
    try:
        page = await ctx.new_page()
        hrefs = set()
        sports = {s for c, _, _, s in S2_LEAGUES if any(g["cat"] == c for g in missing)}
        for path in [""] + [f"/{s}" for s in sorted(sports)]:
            try:
                await page.goto(SECOND_SOURCE + path + ("/" if not path else ""), timeout=45000, wait_until="domcontentloaded")
                await page.wait_for_timeout(5000)
                for _ in range(8):
                    more = page.get_by_text(re.compile(r"^\s*(load|show) more", re.I)).first
                    if await more.count() == 0:
                        break
                    try:
                        await more.click(timeout=3000)
                        await page.wait_for_timeout(1500)
                    except Exception:
                        break
                hrefs |= set(await page.evaluate("() => Array.from(document.querySelectorAll('a[href]')).map(a => a.href.split('#')[0].split('?')[0])"))
            except Exception as e:
                print(f"  second site page failed: {type(e).__name__}")
        listed = []
        for h in hrefs:
            m = S2_GAME.search(urllib.parse.urlparse(h).path)
            if m:
                day = f"{m.group(2)}-{int(m.group(3)):02d}-{int(m.group(4)):02d}"
                listed.append((h, _norm(m.group(5)), day))
        added = 0
        for g in missing:
            try:
                gday = datetime.date.fromisoformat(g["day"])
            except ValueError:
                gday = None
            for h, slug, day in listed:
                if not _both_in(g["keys"], slug):
                    continue
                if gday and abs((datetime.date.fromisoformat(day) - gday).days) > 1:
                    continue
                title = f"{g['names'][0]} vs {g['names'][1]}".replace("|", "-")
                lines.append(f"{g['cat']} | {title} | {h}|Web=1")
                added += 1
                break
        print(f"Second site: {len(listed)} games listed, {added} added as web pages")
    finally:
        await ctx.close()


async def wait_for_capture(page, captured, seconds):
    for _ in range(seconds * 2):
        if captured():
            return True
        await page.wait_for_timeout(500)
    return bool(captured())


async def capture_stream(browser, match):
    """The game's playlist link and the Referer/Origin its player sent, and how many other
    servers its page offers: {"url", "headers", "servers"} ("url" missing when none was found)."""
    context = await browser.new_context(viewport={'width': 1280, 'height': 720}, user_agent=USER_AGENT)
    found = {}
    info = {}

    def keep(request):
        found["url"] = request.url
        # The video server only answers requests that come from its own player page,
        # so keep the Referer/Origin the player sent (the app and VLC send them back).
        h = request.headers
        found["headers"] = {k: h[k.lower()] for k in ("Referer", "Origin") if h.get(k.lower())}

    # The context sees requests from every page, frame and popup it opens.
    def check_request(request):
        url = request.url
        if not found and ".m3u8" in url and any(m in url for m in ["master", "playlist", "index", "m3u8"]) and not any(chunk in url for chunk in [".ts", ".m4s", "chunks"]):
            keep(request)

    # Some players fetch their playlist from a link without ".m3u8" in it; the server still
    # labels the reply as an HLS playlist, so catch it by that label too.
    def check_response(response):
        if not found and "mpegurl" in response.headers.get("content-type", "").lower():
            keep(response.request)

    context.on("request", check_request)
    context.on("response", check_response)
    try:
        # One stuck page (a script that never yields, a player that never answers) used to hold
        # up the whole run until auto_sync's 30-min cutoff; now it costs at most 2 min.
        await asyncio.wait_for(audit_match(context, match, lambda: found.get("url"), info), 120)
    except Exception:
        pass
    finally:
        try:
            await asyncio.wait_for(context.close(), 15)
        except Exception:
            pass
    return {**found, "servers": info.get("servers", 0), "limited": info.get("limited", False), "paywall": info.get("paywall", False)}


async def audit_match(context, match, captured, info):
    """Opens a game page and pokes its player until it asks for its video (captured() turns truthy).
    If the default player gives nothing, tries the page's other servers."""
    match_page = await context.new_page()
    await match_page.goto(match['url'], timeout=20000, wait_until="domcontentloaded")
    await match_page.wait_for_timeout(2000)
    # Too many pages too fast and the site's Cloudflare answers "Error 1015, you are being rate
    # limited" instead of the game (2026-11-01). Note it so the game is tried again after a pause.
    try:
        head = (await asyncio.wait_for(match_page.evaluate("() => document.body.innerText.slice(0, 400)"), 10)).lower()
    except Exception:
        head = ""
    if "rate limited" in head or "error 1015" in head:
        info["limited"] = True
        return

    # Since 2026-11-01 "Server 1" (the default) plays through a background worker the browser
    # doesn't report, so its link can't be seen; "Server 2"/"Server 3" still use plain HLS.
    # Read their links now: the clicks below often leave the game page. The buttons are drawn by
    # the page's script, late when the PC is busy, so wait for them (games not on yet have none).
    try:
        await match_page.locator("a", has_text=re.compile(r"\bServer \d")).first.wait_for(timeout=8000)
    except Exception:
        pass
    try:
        servers = await asyncio.wait_for(match_page.evaluate("""() => {
            const seen = new Set();
            return Array.from(document.querySelectorAll('a'))
                .filter(a => /\\bServer \\d/.test(a.innerText || '') && a.href && !a.href.startsWith('javascript'))
                .map(a => a.href.split('#')[0])
                .filter(h => h !== location.href.split('#')[0] && !seen.has(h) && seen.add(h));
        }"""), 15)
    except Exception:
        servers = []
    info["servers"] = len(servers)
    # Paywalled games (2026-11: college basketball, MLS, La Liga) show "Unlock Premium" in the
    # player and have no free servers. Grant doesn't want those in the list at all.
    if not servers:
        try:
            body = (await asyncio.wait_for(match_page.evaluate("() => document.body.innerText"), 10)).lower()
        except Exception:
            body = ""
        if "unlock premium" in body:
            info["paywall"] = True
            return

    # Simulated interactions unlock background stream allocations
    click_targets = ["a[href*='stream']", ".play-button", "button", "video", "iframe", "main div a"]
    clicked = False
    for target in click_targets:
        try:
            locator = match_page.locator(target).first
            if await locator.count() > 0:
                await locator.click(timeout=1500, force=True)
                clicked = True
                break
        except Exception:
            pass

    if not clicked:
        await match_page.mouse.click(640, 360)

    # Settle duration permits background rendering pipelines to initialize media links.
    # Up to 12 s: the slowest players that worked asked for their video about 8 s after loading.
    # Pages with other servers: a shorter wait here, those servers are the better bet.
    if await wait_for_capture(match_page, captured, 6 if servers else 12):
        return

    # A few servers at a time: one by one, a page with many (RedZone has 8) ran out of its
    # 90 s before reaching a working one (2026-11-01 15:54 list had no RedZone).
    async def try_server(href):
        server_page = await context.new_page()
        try:
            await server_page.goto(href, timeout=20000, wait_until="domcontentloaded")
            if await wait_for_capture(server_page, captured, 8):
                return
            # The player's play button, below where the pages now put a fake "Chrome Privacy"
            # pop-up (centre of the window); a click there only hit the ad (2026-11-01). Then
            # the centre, in case the pop-up has gone. Players ask for video up to ~15 s later.
            for x, y in ((455, 480), (640, 360)):
                await server_page.mouse.click(x, y)
                if await wait_for_capture(server_page, captured, 8):
                    return
        except Exception:
            pass
        finally:
            try:
                await asyncio.wait_for(server_page.close(), 10)
            except Exception:
                pass

    for i in range(0, len(servers), SERVERS_AT_ONCE):
        await asyncio.gather(*(try_server(h) for h in servers[i:i + SERVERS_AT_ONCE]))
        if captured():
            return


async def main():
    print(f"Connecting to master stream matrix: {MASTER_STREAM_URL}")

    async with async_playwright() as p:
        browser = await p.chromium.launch(headless=False)
        context = await browser.new_context(
            viewport={'width': 1280, 'height': 720},
            user_agent="Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36"
        )
        page = await context.new_page()

        try:
            await page.goto(MASTER_STREAM_URL, timeout=45000, wait_until="load")
            print("Master index page loaded successfully. Extracting Category Portals...")
            await page.wait_for_timeout(4000)
        except Exception as e:
            print(f"Network error loading master stream matrix: {e}")
            await browser.close()
            sys.exit(1)

        # Step 1: Collect Category Portals from the home page screen
        links_data = await page.evaluate("""() => {
            return Array.from(document.querySelectorAll('a')).map(a => ({
                href: a.getAttribute('href'),
                text: a.innerText
            }));
        }""")

        category_links = []
        match_links = []

        for link in links_data:
            href = link.get('href')
            text = link.get('text')
            if href:
                href_lower = href.lower()
                if "-streams" in href_lower and not any(ignore in href_lower for ignore in ["terms", "privacy", "dmca"]):
                    full_cat_url = href if href.startswith("http") else f"{MASTER_STREAM_URL.rstrip('/')}/{href.lstrip('/')}"
                    if full_cat_url not in category_links:
                        category_links.append(full_cat_url)

        print(f"Found {len(category_links)} categories to crawl sequentially...")

        # Step 2: every game on the home page and each sport's page. Since 2026-11 a game is a link
        # /<sport>/<team>-vs-<team>... (RedZone and the like: /<sport>/<event>) inside a card whose
        # text says LIVE, a start time or Final; long lists hide the rest behind "Load more N games".
        # (The old scan took every row/card's text and kept the first 60 entries; with each game
        # collected several times, the NFL/NBA/MLB/NHL pages used up all 60 before college
        # football: on 2026-11-07 none of the 21 live FBS games were checked.)
        sports = [c.rstrip('/').split('/')[-1].replace("-streams", "") for c in category_links]
        games = {}
        for page_url in [MASTER_STREAM_URL] + category_links:
            room_name = page_url.rstrip('/').split('/')[-1] or "home"
            cat_page = await context.new_page()
            try:
                await cat_page.goto(page_url, timeout=25000, wait_until="load")
                await cat_page.wait_for_timeout(3000)
                for _ in range(12):
                    more = cat_page.get_by_text(re.compile(r"^\s*load more", re.I)).first
                    if await more.count() == 0:
                        break
                    await more.click(timeout=4000)
                    await cat_page.wait_for_timeout(2000)
                # A page whose script never yields would hang evaluate() (it has no timeout of its own).
                found_here = await asyncio.wait_for(cat_page.evaluate(FIND_GAMES_JS, sports), 30)
                for g in found_here:
                    known = games.get(g["url"])
                    # The same game can show on several pages; keep the card that says the most.
                    if not known or (not known["card"] and g["card"]):
                        games[g["url"]] = g
                print(f"Room {room_name}: {len(found_here)} games")
            except Exception as e:
                print(f" -> Skipped room due to layout error: {type(e).__name__}")
            finally:
                try:
                    await asyncio.wait_for(cat_page.close(), 10)
                except Exception:
                    pass

        for g in games.values():
            card = g["card"].lower()
            if re.search(r"\blive\b", card):
                g["state"] = "live"
            elif re.search(r"\b(final|ft|ended|finished)\b", card):
                g["state"] = "final"
            elif re.search(r"\d{1,2}:\d{2}|\btoday\b|\btomorrow\b|\b(mon|tue|wed|thu|fri|sat|sun)\w*\b", card):
                g["state"] = "later"
            else:
                g["state"] = "unknown"
            g["title"] = title_for(g)
        counts = {s: sum(1 for g in games.values() if g["state"] == s) for s in ("live", "unknown", "later", "final")}
        print(f"Games: {counts}")
        # (auto_sync_feed's headless launcher replaces the arguments, so the setting can also come by
        # environment: HUB_DISCOVER_ONLY=1.)
        if "--discover-only" in sys.argv or os.environ.get("HUB_DISCOVER_ONLY"):
            # Counts per sport and state only (no titles or links): a quick check of the site's layout.
            per = {}
            for g in games.values():
                sport = g["url"].split("/")[3] if g["url"].count("/") > 3 else "?"
                per.setdefault(sport, {}).setdefault(g["state"], 0)
                per[sport][g["state"]] += 1
            for sport, c in sorted(per.items()):
                print(f"  {sport}: {c}")
            await browser.close()
            return

        # Step 3: open the games that are on (and those whose card didn't say): live first, so a long
        # day can't push them out. Later games go in as placeholders without opening them; the
        # game-time sync runs again when they kick off. Finished games are left out.
        rank = {"live": 0, "unknown": 1}
        to_open = sorted((g for g in games.values() if g["state"] in rank), key=lambda g: rank[g["state"]])[:MAX_GAMES_OPENED]
        placeholders = [g for g in games.values() if g["state"] == "later"]
        match_links = to_open
        print(f"\nOpening {len(to_open)} game pages ({len(placeholders)} later games saved as placeholders)...")
        scraped_channels = ["# Category | Title | StreamURL"]

        gate = asyncio.Semaphore(PARALLEL_PAGES)

        async def audit(match):
            async with gate:
                print(f"Auditing network channels for: {match['title'][:60]}...")
                return await capture_stream(browser, match)

        selected = match_links
        results = await asyncio.gather(*(audit(m) for m in selected))

        # A page with server buttons is a game that's on now. With 4 games (and their server pages
        # and pop-ups) loading at once, slow ones miss their waits (2026-11-01: Nets-Pacers and
        # Oilers-Rangers got links alone, not in the full run), so retry those one at a time.
        # Rate-limited pages too, after a pause so the limit can lift (and one more pause if a page
        # is still limited).
        retry = [i for i, f in enumerate(results) if not f.get("url") and (f.get("servers") or f.get("limited"))]
        if any(results[i].get("limited") for i in retry):
            print("Rate limited by the site; pausing 45 s before retrying.")
            await asyncio.sleep(45)
        for i in retry:
            print(f"Retrying alone: {selected[i]['title'][:60]}...")
            results[i] = await capture_stream(browser, selected[i])
            if results[i].get("limited"):
                await asyncio.sleep(60)
                results[i] = await capture_stream(browser, selected[i])
            await asyncio.sleep(3)

        paywalled = sum(1 for f in results if f.get("paywall") and not f.get("url"))
        if paywalled:
            print(f"Left out {paywalled} paywalled games.")
        # Later games as placeholders, except those also listed under another address whose page
        # turned out paywalled (MLS on 2026-11-07: the live copy was paywalled, the other copy
        # showed a start time and became a "Stream soon" that never got a stream).
        def teams_of(url):
            return frozenset(w for w in url.rstrip('/').split('/')[-1].split('-') if w and w != "vs" and not w.isdigit())
        paywalled_teams = [teams_of(m["url"]) for m, f in zip(selected, results) if f.get("paywall") and not f.get("url")]
        for g in placeholders:
            t = teams_of(g["url"])
            if any(p and (p <= t or t <= p) for p in paywalled_teams):
                continue
            league = resolve_league(g["title"], g["url"])
            scraped_channels.append(f"{league} | {g['title'].replace('|', '-')} | {g['url']}")
        for match, found in zip(selected, results):
            if found.get("paywall") and not found.get("url"):
                continue
            captured_m3u8 = found.get("url")
            captured_headers = found.get("headers", {})
            league = resolve_league(match['title'], match['url'])
            cleaned_title = match['title'].replace("|", "-").strip()

            if captured_m3u8:
                # "link|Referer=...&Origin=..." (values URL-encoded so a "&" or "|" in them can't split the line)
                suffix = "&".join(f"{k}={urllib.parse.quote(v, safe=':/')}" for k, v in captured_headers.items())
                scraped_channels.append(f"{league} | {cleaned_title} | {captured_m3u8}" + (f"|{suffix}" if suffix else ""))
                print(f" -> SUCCESS: Intercepted media streaming hook: {captured_m3u8[:50]}...")
            else:
                scraped_channels.append(f"{league} | {cleaned_title} | {match['url']}")
                print(f" -> Saved as scheduled placeholder event.")

        try:
            await fill_from_second_site(browser, scraped_channels)
        except Exception as e:
            print(f"Second site skipped: {type(e).__name__}")

        if len(scraped_channels) > 1:
            with open(OUTPUT_FILE, "w", encoding="utf-8") as f:
                f.write("\n".join(scraped_channels) + "\n")
            print(f"\nTask complete! Unified list successfully compiled into '{OUTPUT_FILE}'.")
        else:
            print("\nVerification phase complete. No lines were written.")
        await browser.close()

if __name__ == "__main__":
    asyncio.run(main())