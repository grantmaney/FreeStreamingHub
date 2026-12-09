"""Outside watchdog for the stream list (runs on GitHub's servers every 30 min, .github/workflows/feed-watch.yml).

The laptop's own watchdog can't report the laptop being off (2026-12-08: it lost power and no alert
came). This checks the stream-list gist's last update from outside the house and sends one ntfy
alert when it's older than STALE_MIN, then one "updating again" note once it's fresh. ntfy's own
recent messages on the topic (tagged hub-stale / hub-ok) say what was already sent, so the job keeps
no state and never repeats an alert within REPEAT_H hours.

Settings come from the environment (GitHub secrets, never printed):
  HUB_FEED_GIST_ID  the stream-list gist's id
  HUB_ALERT_TOPIC   the ntfy topic Grant's phone follows
  GITHUB_TOKEN      optional, so gist reads don't share GitHub's per-address limit
usage: python feed_watch.py [--dry-run] [--age-min N]   (--age-min skips the gist read, for testing)"""
import json, os, sys, time, urllib.request
from datetime import datetime, timezone

STALE_MIN = 165      # the sync runs every 2 h and takes up to ~30 min
REPEAT_H = 6         # a still-stale list is reported again after this long
NTFY = "https://ntfy.sh/"


def get(url, headers=None, timeout=20):
    req = urllib.request.Request(url, headers={"User-Agent": "hub-feed-watch", **(headers or {})})
    with urllib.request.urlopen(req, timeout=timeout) as r:
        return r.read().decode()


def list_age_min():
    gist = os.environ["HUB_FEED_GIST_ID"].strip()
    h = {"Accept": "application/vnd.github+json"}
    if os.environ.get("GITHUB_TOKEN"):
        h["Authorization"] = "Bearer " + os.environ["GITHUB_TOKEN"]
    at = json.loads(get("https://api.github.com/gists/" + gist, h))["updated_at"]
    t = datetime.fromisoformat(at.replace("Z", "+00:00"))
    return (datetime.now(timezone.utc) - t).total_seconds() / 60


def last_sent(topic):
    """The newest hub-stale / hub-ok message on the topic within REPEAT_H hours: (tag, unix time) or None."""
    try:
        raw = get(f"{NTFY}{topic}/json?poll=1&since={REPEAT_H}h")
    except Exception:
        return None
    last = None
    for line in raw.splitlines():
        try:
            m = json.loads(line)
        except ValueError:
            continue
        tags = m.get("tags") or []
        for tag in ("hub-stale", "hub-ok"):
            if tag in tags and (last is None or m.get("time", 0) >= last[1]):
                last = (tag, m.get("time", 0))
    return last


def send(topic, title, text, tag, priority):
    req = urllib.request.Request(NTFY + topic, data=text.encode(), method="POST", headers={
        "Title": title, "Tags": tag, "Priority": priority, "User-Agent": "hub-feed-watch"})
    urllib.request.urlopen(req, timeout=20).read()


def main():
    dry = "--dry-run" in sys.argv
    if "--age-min" in sys.argv:
        age = float(sys.argv[sys.argv.index("--age-min") + 1])
    else:
        try:
            age = list_age_min()
        except Exception as e:
            # Can't tell (GitHub hiccup): say nothing rather than a false alarm.
            print("could not read the list's age:", type(e).__name__)
            return
    topic = os.environ.get("HUB_ALERT_TOPIC", "").strip()
    sent = last_sent(topic) if topic else None
    stale = age > STALE_MIN
    hours, mins = int(age // 60), int(age % 60)
    if stale and (sent is None or sent[0] == "hub-ok"):
        action = ("hub-stale", "Stream list is out of date",
                  f"No new streams for {hours} h {mins} min. Is the laptop on and plugged in?", "high")
    elif not stale and sent is not None and sent[0] == "hub-stale":
        action = ("hub-ok", "Stream list is updating again", "The sync is back.", "default")
    else:
        action = None
    print(f"list age {age:.0f} min | stale {stale} | last note {sent[0] if sent else 'none'} | send {action[0] if action else 'nothing'}")
    if action and not dry:
        if not topic:
            print("no topic set"); sys.exit(1)
        tag, title, text, prio = action
        send(topic, title, text, tag, prio)


if __name__ == "__main__":
    main()
