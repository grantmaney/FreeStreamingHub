"""
Turns the stream list (either format the TV app reads) into a standard M3U playlist for phone
players like VLC, which only read M3U. Same rules as the app (data/LiveSportsFeed.kt):
  - only links to the video itself (.m3u8 etc.); placeholder web pages are left out
  - titles cleaned ("In 7 min Bengals Dolphins" -> "Bengals Dolphins", scores and minutes removed)
  - grouped by sport (group-title), the list's own order otherwise
  - each stream tells VLC to send what the TV app sends: a browser User-Agent and the stream's
    own site as Referer, unless the list names its own (via "|Referer=..." or #EXTVLCOPT)

auto_sync_feed.py uploads the result next to the list in the same gist (PLAYLIST_NAME).
Never prints titles or links; to_m3u() only returns text.
"""
import re
import urllib.parse

PLAYLIST_NAME = "hub_sports.m3u"
BROWSER_UA = "Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Mobile/15E148 Safari/604.1"
MEDIA_EXTENSIONS = (".m3u8", ".m3u", ".mpd", ".mp4", ".ts", ".m4s")
KNOWN = ["NFL", "NBA", "MLB", "NHL", "NCAAF", "NCAAB", "MLS", "WNBA", "UFC", "F1", "NASCAR", "PGA"]
VLC_HEADERS = {"http-referrer": "Referer", "http-referer": "Referer", "http-user-agent": "User-Agent", "http-origin": "Origin"}

STATUS_PREFIX = re.compile(
    r"^(?:live\b|(?:starts?\s+)?in\s+\d+\s*(?:min(?:ute)?s?|m|h|hrs?|hours?)\b\.?|(?:today|tonight|tomorrow|tmrw)\b(?:\s+at)?"
    r"(?:\s+\d{1,2}(?::\d{2})?(?:\s*[ap]\.?m\.?)?(?:\s+[ecmp][sd]?t\b)?)?)[\s:•·|\-–—]*",
    re.IGNORECASE,
)
MATCH_MINUTE = re.compile(r"^\d{1,3}'?(?:\s*\+\s*\d{1,2})?'\s*")
SCORE_FIRST = re.compile(r"(?:^|\s)\d{1,3}\s+([A-Za-z][^\d]*?)\s+\d{1,3}\s+([A-Za-z][^\d]*?)\s*$")
SCORE_AFTER = re.compile(r"^([A-Za-z][^\d]*?)\s+\d{1,3}\s+([A-Za-z][^\d]*?)\s+\d{1,3}\s*$")
ATTR = re.compile(r'([A-Za-z0-9_-]+)="([^"]*)"')


def clean_title(raw: str) -> str:
    t = raw.strip()
    while True:
        nxt = STATUS_PREFIX.sub("", t, count=1).strip()
        if nxt == t:
            break
        t = nxt
    t = MATCH_MINUTE.sub("", t, count=1).strip()
    m = SCORE_AFTER.search(t) or SCORE_FIRST.search(t)
    if m:
        t = f"{m.group(1).strip()} vs {m.group(2).strip()}"
    t = re.sub(r"\s+", " ", t).strip().strip("-|•·:–—").strip()
    return t or raw.strip()


def category_of(raw: str | None) -> str:
    c = (raw or "").split("|")[-1].split(";")[-1].strip()
    if not c:
        return "Live"
    return next((k for k in KNOWN if k.lower() == c.lower()), c)


def is_media(url: str) -> bool:
    p = url.split("#")[0].split("?")[0].lower()
    return p.endswith(MEDIA_EXTENSIONS) or ".m3u8/" in p or ".mpd/" in p


def is_url(s: str) -> bool:
    return s.lower().startswith(("https://", "http://"))


def entry(title: str, category: str | None, raw_url: str, logo: str | None, extra: dict) -> dict:
    url, _, piped = raw_url.partition("|")
    headers = dict(extra)
    # "Hls=1": a video playlist whose link doesn't end in .m3u8 (".../load-playlist").
    hls = "hls=1" in [kv.strip().lower() for kv in piped.split("&")]
    for kv in piped.split("&") if piped else []:
        k, _, v = kv.partition("=")
        name = {"referer": "Referer", "referrer": "Referer", "origin": "Origin", "user-agent": "User-Agent"}.get(k.strip().lower())
        v = urllib.parse.unquote(v.strip())
        if name and v:
            headers[name] = v
    return {"title": clean_title(title) or "Live event", "category": category_of(category), "url": url.strip(), "logo": logo, "headers": headers, "hls": hls}


def parse(text: str) -> list[dict]:
    lines = [l.strip().lstrip("﻿") for l in text.splitlines() if l.strip()]
    out = []
    if any(l.upper().startswith("#EXTINF") for l in lines):
        title = category = logo = None
        headers = {}
        for l in lines:
            u = l.upper()
            if u.startswith("#EXTINF"):
                info = l.split(":", 1)[1] if ":" in l else ""
                attrs = {k.lower(): v.strip() for k, v in ATTR.findall(info)}
                rest = ATTR.sub("", info)
                title = rest.split(",", 1)[1].strip() if "," in rest else ""
                title = title or attrs.get("tvg-name")
                category = attrs.get("group-title")
                logo = attrs.get("tvg-logo") if attrs.get("tvg-logo", "").startswith("http") else None
            elif u.startswith("#EXTGRP:"):
                category = l.split(":", 1)[1].strip()
            elif u.startswith("#EXTVLCOPT:"):
                opt = l.split(":", 1)[1]
                name, _, value = opt.partition("=")
                h = VLC_HEADERS.get(name.strip().lower())
                if h and value.strip():
                    headers[h] = value.strip()
            elif l.startswith("#"):
                continue
            else:
                if title is not None and is_url(l):
                    out.append(entry(title, category, l, logo, headers))
                title = category = logo = None
                headers = {}
    else:
        for l in lines:
            if l.startswith("#"):
                continue
            parts = [p.strip() for p in l.split("|")]
            at = next((i for i, p in enumerate(parts) if is_url(p)), -1)
            if at >= 2:
                out.append(entry(parts[1], parts[0], "|".join(parts[at:]), None, {}))
    seen, unique = set(), []
    for e in out:
        if e["url"] not in seen:
            seen.add(e["url"])
            unique.append(e)
    return unique


def to_m3u(text: str) -> tuple[str, int]:
    """(playlist text, number of streams in it). Only playable links, grouped by sport."""
    streams = [e for e in parse(text) if is_media(e["url"]) or e.get("hls")]
    order = []
    for e in streams:
        if e["category"] not in order:
            order.append(e["category"])
    streams.sort(key=lambda e: order.index(e["category"]))
    lines = ["#EXTM3U"]
    for e in streams:
        site = "/".join(e["url"].split("/")[:3])
        referer = e["headers"].get("Referer", site + "/")
        ua = e["headers"].get("User-Agent", BROWSER_UA)
        name = e["title"].replace(",", " ")
        logo = f' tvg-logo="{e["logo"]}"' if e["logo"] else ""
        lines.append(f'#EXTINF:-1 group-title="{e["category"]}"{logo},{name}')
        lines.append(f"#EXTVLCOPT:http-referrer={referer}")
        lines.append(f"#EXTVLCOPT:http-user-agent={ua}")
        lines.append(e["url"])
    return "\n".join(lines) + "\n", len(streams)
