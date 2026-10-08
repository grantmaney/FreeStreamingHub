#!/usr/bin/env python3
"""
Converts a live-stream manifest into the app's simple feed format and writes it to list.txt.

    python scripts/sync_sports_feed.py <source>
    python scripts/sync_sports_feed.py            (uses the SPORTS_FEED_SOURCE environment variable)

<source> is an https:// / http:// URL or a local file path. Input formats understood (the same
ones the app's LiveSportsFeedRepository reads):
  - Extended M3U:   #EXTINF:-1 tvg-logo="..." group-title="NFL",Team A vs Team B
                    https://example.com/live/abc.m3u8
                    (a #EXTGRP:NFL line before the URL also sets the category)
  - Pipe lines:     NFL | Team A vs Team B | https://example.com/live/abc.m3u8

Each stream is put into a league bucket by matching keywords in its category and title, then
written to list.txt at the project root, one per line, grouped by league:

    Category | Title | StreamURL

The source URL is treated like a key (it may carry an access token): it is never printed.
"""

import os
import re
import sys
import urllib.error
import urllib.request
from pathlib import Path

PROJECT_ROOT = Path(__file__).resolve().parent.parent
OUTPUT_FILE = PROJECT_ROOT / "list.txt"

# Same cap as the app: feeds are small text files.
MAX_BYTES = 2 * 1024 * 1024
TIMEOUT_SECONDS = 15

# League buckets, checked in order (WNBA before NBA, college before pro). Each keyword is
# matched as a whole word, case-insensitively, against the category and then the title.
LEAGUE_KEYWORDS = [
    ("WNBA", ["wnba"]),
    ("NCAAF", ["ncaaf", "college football", "cfb"]),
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
LEAGUE_ORDER = [name for name, _ in LEAGUE_KEYWORDS]

_LEAGUE_PATTERNS = [
    (name, re.compile(r"\b(?:" + "|".join(re.escape(k) for k in keywords) + r")\b", re.IGNORECASE))
    for name, keywords in LEAGUE_KEYWORDS
]
_ATTR_RE = re.compile(r'([A-Za-z0-9_-]+)="([^"]*)"')
_SPACES_RE = re.compile(r"\s+")


def read_source(source: str) -> str:
    """Downloads a URL or reads a local file, as UTF-8 text, up to MAX_BYTES."""
    if source.lower().startswith(("https://", "http://")):
        request = urllib.request.Request(source, headers={"Accept": "*/*", "User-Agent": "FreeStreamingHub-sync/1.0"})
        try:
            with urllib.request.urlopen(request, timeout=TIMEOUT_SECONDS) as response:
                data = response.read(MAX_BYTES + 1)
        except urllib.error.HTTPError as e:
            # Report only the status code, never the URL.
            raise SystemExit(f"The feed source answered with HTTP {e.code}.") from None
        except urllib.error.URLError as e:
            raise SystemExit(f"Couldn't reach the feed source ({type(e.reason).__name__}).") from None
        except TimeoutError:
            raise SystemExit("The feed source took too long to answer.") from None
    else:
        path = Path(source)
        if not path.is_file():
            raise SystemExit("The feed source is neither an http(s) URL nor an existing file.")
        with path.open("rb") as f:
            data = f.read(MAX_BYTES + 1)
    if len(data) > MAX_BYTES:
        raise SystemExit("The feed source is larger than 2 MB; that's not a playlist.")
    return data.decode("utf-8", errors="replace")


def clean(text: str | None) -> str:
    """Collapses whitespace and removes '|' so a field can't break the pipe format."""
    if not text:
        return ""
    return _SPACES_RE.sub(" ", text.replace("|", "-")).strip()


def is_stream_url(s: str) -> bool:
    return s.lower().startswith(("https://", "http://")) and not any(c.isspace() or c == "|" for c in s)


def parse_m3u(lines: list[str]) -> list[tuple[str, str, str]]:
    """Returns (raw category, title, url) for each #EXTINF entry followed by a stream URL."""
    out = []
    title = category = None
    for line in lines:
        if line.upper().startswith("#EXTINF"):
            info = line.split(":", 1)[1] if ":" in line else ""
            attrs = {k.lower(): v.strip() for k, v in _ATTR_RE.findall(info)}
            # The title follows the first comma outside the quoted attributes.
            rest = _ATTR_RE.sub("", info)
            title = rest.split(",", 1)[1].strip() if "," in rest else ""
            title = title or attrs.get("tvg-name", "")
            category = attrs.get("group-title")
        elif line.upper().startswith("#EXTGRP:"):
            category = line.split(":", 1)[1].strip()
        elif line.startswith("#"):
            continue  # #EXTM3U, #EXTVLCOPT, comments
        else:
            if title is not None and is_stream_url(line):
                out.append((category or "", title, line))
            title = category = None
    return out


def parse_pipes(lines: list[str]) -> list[tuple[str, str, str]]:
    """Returns (raw category, title, url) for each 'Category | Title | URL' line."""
    out = []
    for line in lines:
        if line.startswith("#"):
            continue
        parts = [p.strip() for p in line.split("|")]
        if len(parts) >= 3 and is_stream_url(parts[-1]):
            out.append((parts[0], " - ".join(parts[1:-1]), parts[-1]))
    return out


def parse(text: str) -> list[tuple[str, str, str]]:
    lines = [ln.strip().lstrip("﻿") for ln in text.splitlines()]
    lines = [ln for ln in lines if ln]
    if any(ln.upper().startswith("#EXTINF") for ln in lines):
        return parse_m3u(lines)
    return parse_pipes(lines)


def classify(raw_category: str, title: str) -> str:
    """Picks a league bucket from keywords; falls back to the feed's own category, then 'Live'."""
    for text in (raw_category, title):
        for name, pattern in _LEAGUE_PATTERNS:
            if text and pattern.search(text):
                return name
    # Keep the feed's own category (last part of "American Football | NFL"-style paths).
    own = clean(re.split(r"[|;]", raw_category)[-1]) if raw_category else ""
    return own or "Live"


def build(entries: list[tuple[str, str, str]]) -> dict[str, list[tuple[str, str]]]:
    """Groups entries into {category: [(title, url), ...]}, dropping repeated stream URLs."""
    buckets: dict[str, list[tuple[str, str]]] = {}
    seen = set()
    for raw_category, title, url in entries:
        if url in seen:
            continue
        seen.add(url)
        category = classify(raw_category, title)
        buckets.setdefault(category, []).append((clean(title) or "Live event", url))
    return buckets


def sort_key(category: str):
    """Known leagues first in LEAGUE_ORDER, then other categories alphabetically, 'Live' last."""
    if category in LEAGUE_ORDER:
        return (0, LEAGUE_ORDER.index(category), "")
    return (2 if category == "Live" else 1, 0, category.lower())


def write_output(buckets: dict[str, list[tuple[str, str]]], path: Path) -> int:
    lines = ["# Free Streaming Hub live feed: Category | Title | StreamURL"]
    for category in sorted(buckets, key=sort_key):
        for title, url in sorted(buckets[category], key=lambda e: e[0].lower()):
            lines.append(f"{category} | {title} | {url}")
    # Write to a temp file first so a failed run never leaves a half-written list.txt.
    tmp = path.with_suffix(".tmp")
    tmp.write_text("\n".join(lines) + "\n", encoding="utf-8", newline="\n")
    tmp.replace(path)
    return len(lines) - 1


def main() -> None:
    source = sys.argv[1] if len(sys.argv) > 1 else os.environ.get("SPORTS_FEED_SOURCE", "")
    if not source.strip():
        raise SystemExit("Usage: python scripts/sync_sports_feed.py <url-or-file>  (or set SPORTS_FEED_SOURCE)")

    entries = parse(read_source(source.strip()))
    buckets = build(entries)
    count = write_output(buckets, OUTPUT_FILE)

    print(f"Wrote {count} streams to {OUTPUT_FILE.name}")
    for category in sorted(buckets, key=sort_key):
        print(f"  {category}: {len(buckets[category])}")


if __name__ == "__main__":
    main()
