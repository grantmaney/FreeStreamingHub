"""Outside watch on the stream search (runs on GitHub's servers every 30 min, .github/workflows/feed-watch.yml).

Since 1.5 (2026-12-13) every copy of the app finds its own streams on the stream site, so the laptop's
stream list and its watchdog are no longer needed. What can still break is the site itself (down,
moved, or a layout change the app's search doesn't understand). This runs the same search the app
does (data/StreamFinder.kt, without the "still moving" part) while ESPN has games on, and alerts
Grant's phone when it finds no working stream at all (tried twice, a minute apart). One alert per
REPEAT_H hours at most, and one "working again" note after; ntfy's own recent messages on the topic
(tagged hub-search-down / hub-search-ok) say what was already sent, so the job keeps no state.

Settings come from the environment (GitHub secrets, never printed):
  HUB_STREAM_SOURCE  the stream site's address (SPORTS_FEED_SOURCE_4 in local.properties)
  HUB_ALERT_TOPIC    the ntfy topic Grant's phone follows
Prints counts only, never the site or any link.

usage: python source_watch.py [--dry-run]"""
import html as htmllib
import json
import os
import re
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

REPEAT_H = 6
MIN_LIVE = 3          # fewer games on than this: nothing to judge by
NTFY = "https://ntfy.sh/"
UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36"
ESPN = ["football/nfl", "basketball/nba", "hockey/nhl", "football/college-football?groups=80",
        "basketball/mens-college-basketball?groups=50"]
SPORTS = {"cfb", "ncaaf", "ncaa", "ncaab", "nfl", "nba", "wnba", "nhl", "mlb", "mls", "f1", "formula-1", "nascar",
          "ufc", "mma", "boxing", "aew", "wwe", "soccer", "football", "golf", "tennis", "racing", "motogp", "indycar"}
LIVE_WORDS = re.compile(r"\bin progress\b|\bhalf\b|\bquarter\b|\bperiod\b|\binning\b|\bovertime\b|\blive\b")
FINAL = re.compile(r"\b(final|ft|ended|finished|full time)\b", re.I)


def get(url, referer=None, origin=None, timeout=20):
    h = {"User-Agent": UA}
    if referer:
        h["Referer"] = referer
    if origin:
        h["Origin"] = origin
    with urllib.request.urlopen(urllib.request.Request(url, headers=h), timeout=timeout) as r:
        return r.geturl(), r.read(3_000_000).decode("utf-8", "replace")


def espn_live():
    n = 0
    for path in ESPN:
        p, _, q = path.partition("?")
        try:
            board = json.loads(get(f"https://site.api.espn.com/apis/site/v2/sports/{p}/scoreboard" + (f"?{q}" if q else ""))[1])
        except Exception:
            continue
        n += sum(1 for ev in board.get("events", []) if ev.get("status", {}).get("type", {}).get("state") == "in")
    return n


def game_sport(url):
    parts = [x for x in urllib.parse.urlparse(url).path.split("/") if x]
    if len(parts) >= 3 and (parts[0].lower() in SPORTS or parts[1].lower() in SPORTS):
        return True
    return False


def cards(page, base):
    out = {}
    for m in re.finditer(r'<a\b([^>]*)>(.*?)</a>', page, re.I | re.S):
        h = re.search(r'\bhref\s*=\s*["\']([^"\']+)["\']', m.group(1), re.I)
        if not h:
            continue
        url = urllib.parse.urljoin(base + "/", htmllib.unescape(h.group(1))).split("#")[0]
        if url.startswith(base) and game_sport(url):
            text = re.sub(r"\s+", " ", htmllib.unescape(re.sub(r"<[^>]+>", " ", m.group(2)))).strip()
            if len(text) >= len(out.get(url, "")):
                out[url] = text
    return out


def is_live(text):
    t = re.sub(r"\blive streams?\b", " ", text.lower())
    if FINAL.search(t):
        return False
    m = re.search(r"(\d+)\s+(minute|hour|day)s?\s+ago", t)
    if m:
        n, unit = int(m.group(1)), m.group(2)
        return (n / 60 if unit == "minute" else n if unit == "hour" else n * 24) <= 6
    return bool(LIVE_WORDS.search(t))


def playlist_ok(game, base):
    _, page = get(game, base + "/")
    for f in re.findall(r"<iframe[^>]+src=[\"']([^\"']+)[\"']", page, re.I)[:6]:
        f = urllib.parse.urljoin(game, htmllib.unescape(f))
        try:
            furl, code = get(f, game)
        except Exception:
            continue
        m = re.search(r"\bSOURCE\s*=\s*[\"']([^\"']+)[\"']", code)
        if not m:
            continue
        src = urllib.parse.urljoin(furl, m.group(1).replace("\\/", "/"))
        try:
            _, body = get(src, furl, "/".join(furl.split("/")[:3]))
        except Exception:
            continue
        if body.lstrip().startswith("#EXTM3U") and "#EXT-X-ENDLIST" not in body:
            return True
    return False


def search(source):
    """(live cards, live cards with a working playlist). Raises when the site can't be read."""
    home_url, home = get(source + "/")
    base = "/".join(home_url.split("/")[:3])
    found = cards(home, base)
    for p in sorted({urllib.parse.urljoin(base + "/", h).split("#")[0] for h in re.findall(r'href=["\']([^"\']*streams\d*/?)["\']', home, re.I)}):
        if p.startswith(base):
            try:
                found.update(cards(get(p, base + "/")[1], base))
            except Exception:
                pass
    live = [u for u, t in found.items() if is_live(t)][:12]
    ok = 0
    for u in live:
        try:
            ok += playlist_ok(u, base)
        except Exception:
            pass
        if ok:
            break
    return len(found), len(live), ok


def last_sent(topic):
    try:
        raw = get(f"{NTFY}{topic}/json?poll=1&since={REPEAT_H}h")[1]
    except Exception:
        return None
    last = None
    for line in raw.splitlines():
        try:
            m = json.loads(line)
        except ValueError:
            continue
        for tag in ("hub-search-down", "hub-search-ok"):
            if tag in (m.get("tags") or []) and (last is None or m.get("time", 0) >= last[1]):
                last = (tag, m.get("time", 0))
    return last


def send(topic, title, text, tag, priority):
    req = urllib.request.Request(NTFY + topic, data=text.encode(), method="POST",
                                 headers={"Title": title, "Tags": tag, "Priority": priority, "User-Agent": "hub-source-watch"})
    urllib.request.urlopen(req, timeout=20).read()


def main():
    dry = "--dry-run" in sys.argv
    source = os.environ.get("HUB_STREAM_SOURCE", "").strip().rstrip("/")
    topic = os.environ.get("HUB_ALERT_TOPIC", "").strip()
    if not source:
        print("no site set (HUB_STREAM_SOURCE)")
        sys.exit(1)
    on = espn_live()
    if on < MIN_LIVE:
        print(f"ESPN live games {on}: nothing to check")
        return
    result, why = None, ""
    for attempt in range(2):
        try:
            cards_n, live_n, ok = search(source)
            result = ok > 0
            why = f"games listed {cards_n}, live {live_n}, working stream found {result}"
        except urllib.error.HTTPError as e:
            result, why = False, f"site answered {e.code}"
        except Exception as e:  # noqa: BLE001
            result, why = False, f"site unreadable ({type(e).__name__})"
        if result:
            break
        if attempt == 0:
            time.sleep(60)
    sent = last_sent(topic) if topic else None
    if not result and (sent is None or sent[0] == "hub-search-ok"):
        action = ("hub-search-down", "Can't find streams",
                  f"{on} games are on but the stream search finds none ({why}). The site may be down or changed.", "high")
    elif result and sent is not None and sent[0] == "hub-search-down":
        action = ("hub-search-ok", "Streams are back", "The stream search works again.", "default")
    else:
        action = None
    print(f"ESPN live {on} | {why} | last note {sent[0] if sent else 'none'} | send {action[0] if action else 'nothing'}")
    if action and not dry:
        if not topic:
            print("no topic set")
            sys.exit(1)
        send(topic, *action[1:3], action[0], action[3])


if __name__ == "__main__":
    main()
