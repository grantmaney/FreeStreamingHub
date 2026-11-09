"""Quick capture: one game's video link from the first site, without a full sync.

game_time_sync.py runs this when a followed team's game is live (or about to start) and the list
has no live link for it. A full sync opens ~3 games at a time with their pop-ups and server pages,
and on 2026-11-08 it missed the Ducks game twice in a row (5:16 and 5:42 PM) while the same game
opened alone gave its video in 4 s. Here only the wanted games are opened, one at a time, up to
4 tries each.

  python scripts/quick_capture.py '[["Ducks", "Kings"], ...]'

Caught links go into quick_links.json ({list line: time caught}); auto_sync_feed.py adds them to
every upload for 3 h unless the list already has a direct link for that game. Prints counts only
(no titles or links). Exit code 0 = every game got a link, 1 = some didn't, 2 = setup failed.
"""
import asyncio
import json
import re
import sys
import time
import urllib.parse
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
QUICK_FILE = ROOT / "quick_links.json"
TRIES = 4
TIME_LIMIT_S = 6 * 60


def _slug_words(url: str) -> str:
    return " " + " ".join(w for w in re.split(r"[^a-z0-9]+", url.rstrip("/").split("/")[-1].lower()) if w) + " "


def _has(nick: str, words: str) -> bool:
    n = " ".join(w for w in re.split(r"[^a-z0-9]+", nick.lower()) if w)
    return bool(n) and f" {n} " in words


async def _find_entries(s, ctx, wanted: list[list[str]]) -> dict[int, list[dict]]:
    """First-site entries per wanted game: both nicknames in the link's address (one is enough if
    no entry has both), live cards first. The home page first; sport pages only if needed."""
    page = await ctx.new_page()
    await page.goto(s.MASTER_STREAM_URL, timeout=45000, wait_until="load")
    await page.wait_for_timeout(3000)
    hrefs = await page.evaluate("() => Array.from(document.querySelectorAll('a')).map(a => a.getAttribute('href') || '')")
    cats = []
    for h in hrefs:
        if "-streams" in h.lower() and not any(x in h.lower() for x in ("terms", "privacy", "dmca")):
            u = h if h.startswith("http") else f"{s.MASTER_STREAM_URL.rstrip('/')}/{h.lstrip('/')}"
            if u not in cats:
                cats.append(u)
    sports = [c.rstrip("/").split("/")[-1].replace("-streams", "") for c in cats]
    games: dict[str, dict] = {}

    def pick() -> dict[int, list[dict]]:
        out = {}
        for i, nicks in enumerate(wanted):
            both = [g for g in games.values() if all(_has(n, _slug_words(g["url"])) for n in nicks if n)]
            one = [g for g in games.values() if any(_has(n, _slug_words(g["url"])) for n in nicks if n)]
            hits = both or one
            hits = [g for g in hits if not re.search(r"\b(final|ft|ended|finished)\b", g["card"].lower())]
            hits.sort(key=lambda g: 0 if re.search(r"\blive\b", g["card"].lower()) else 1)
            if hits:
                out[i] = hits[:2]
        return out

    for url in [s.MASTER_STREAM_URL] + cats:
        p = page if url == s.MASTER_STREAM_URL else await ctx.new_page()
        try:
            if p is not page:
                await p.goto(url, timeout=25000, wait_until="load")
                await p.wait_for_timeout(2500)
            for _ in range(12):
                more = p.get_by_text(re.compile(r"^\s*load more", re.I)).first
                if await more.count() == 0:
                    break
                await more.click(timeout=4000)
                await p.wait_for_timeout(1500)
            for g in await asyncio.wait_for(p.evaluate(s.FIND_GAMES_JS, sports), 30):
                known = games.get(g["url"])
                if not known or (not known["card"] and g["card"]):
                    games[g["url"]] = g
        except Exception:
            pass
        finally:
            if p is not page:
                try:
                    await asyncio.wait_for(p.close(), 10)
                except Exception:
                    pass
        found = pick()
        if len(found) == len(wanted):
            break
    return pick()


async def run(wanted: list[list[str]]) -> int:
    sys.path.insert(0, str(ROOT / "scripts"))
    import sync_sports_feed as s
    from playwright.async_api import async_playwright

    try:
        kept = json.loads(QUICK_FILE.read_text(encoding="utf-8"))
    except (OSError, ValueError):
        kept = {}
    got = 0
    async with async_playwright() as p:
        browser = await p.chromium.launch(headless=True)
        try:
            ctx = await browser.new_context(user_agent=s.USER_AGENT, viewport={"width": 1280, "height": 720})
            entries = await _find_entries(s, ctx, wanted)
            await ctx.close()
            print(f"quick capture: {len(entries)} of {len(wanted)} games listed on the first site")
            for i, cands in entries.items():
                line = None
                for _ in range(TRIES):
                    for g in cands:
                        found = await s.capture_stream(browser, g)
                        if found.get("limited"):
                            await asyncio.sleep(45)
                        if found.get("url"):
                            title = s.title_for(g).replace("|", "-").strip()
                            league = s.resolve_league(title, g["url"])
                            suffix = "&".join(f"{k}={urllib.parse.quote(v, safe=':/')}" for k, v in found.get("headers", {}).items())
                            line = f"{league} | {title} | {found['url']}" + (f"|{suffix}" if suffix else "")
                            break
                        if found.get("paywall"):
                            break
                    if line:
                        break
                    await asyncio.sleep(3)
                if line:
                    kept[line] = time.time()
                    got += 1
        finally:
            await browser.close()
    # Older than 3 h: the game is long over or a fresher link exists.
    kept = {k: v for k, v in kept.items() if time.time() - v < 3 * 3600}
    QUICK_FILE.write_text(json.dumps(kept), encoding="utf-8")
    print(f"quick capture: {got} of {len(wanted)} games got a video link")
    return 0 if got == len(wanted) else 1


def main() -> int:
    try:
        wanted = [[str(n) for n in g] for g in json.loads(sys.argv[1])]
    except (IndexError, ValueError, TypeError):
        print("usage: quick_capture.py '[[\"Ducks\", \"Kings\"], ...]'")
        return 2
    try:
        return asyncio.run(asyncio.wait_for(run(wanted), TIME_LIMIT_S))
    except asyncio.TimeoutError:
        print("quick capture: stopped after the time limit")
        return 1


if __name__ == "__main__":
    sys.exit(main())
