"""
Lets an iPhone Shortcut start the stream-list sync on this PC (same as scripts/sync_now.cmd).

How it works: the phone posts the word "sync" to a private ntfy.sh topic (a free relay; no
account). This script, started at logon by Task Scheduler (pythonw, no window), keeps a
connection open to that topic and runs auto_sync_feed.py when the message arrives. When the
sync finishes it posts the result ("Synced: 15 streams") to <topic>-done, which the ntfy app on
the phone can show as a notification. Nothing on this PC is opened to the network.

The topic name is the secret: it's random, lives in phone_sync_topic.txt (git-ignored, created
on first run) and is never printed or logged. Only "sync" requests newer than 10 minutes run,
and at most one sync every 3 minutes. Each request also keeps the PC awake 10 minutes, so
Grant can reach Claude Code from his phone. While the PC sleeps, wake_check.py picks requests up.
"""
import json
import secrets
import subprocess
import sys
import time
import urllib.request
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import auto_sync_feed as feed  # noqa: E402

TOPIC_FILE = feed.ROOT / "phone_sync_topic.txt"
SERVER = "https://ntfy.sh"
MAX_AGE_S = 10 * 60
MIN_GAP_S = 3 * 60
HANDLED = feed.ROOT / "phone_handled.txt"  # request ids already run (shared with wake_check.py)
AWAKE_MIN = 10


def handled() -> set[str]:
    try:
        return set(HANDLED.read_text(encoding="utf-8").split())
    except OSError:
        return set()


def mark_handled(msg_id: str) -> None:
    ids = (HANDLED.read_text(encoding="utf-8").split() if HANDLED.exists() else []) + [msg_id]
    HANDLED.write_text("\n".join(ids[-100:]) + "\n", encoding="utf-8")


def stay_awake(minutes: int = AWAKE_MIN) -> None:
    """Starts awake_window.py on its own, so the PC stays up after the sync ends."""
    pythonw = sys.executable.replace("python.exe", "pythonw.exe")
    subprocess.Popen([pythonw, str(Path(__file__).with_name("awake_window.py")), str(minutes)], cwd=feed.ROOT,
                     creationflags=getattr(subprocess, "DETACHED_PROCESS", 0) | getattr(subprocess, "CREATE_NO_WINDOW", 0))


def topic() -> str:
    if not TOPIC_FILE.exists():
        TOPIC_FILE.write_text("hubsync-" + secrets.token_urlsafe(18).replace("_", "x").replace("-", "y") + "\n", encoding="utf-8")
    return TOPIC_FILE.read_text(encoding="utf-8").strip()


def post(t: str, text: str, title: str) -> None:
    req = urllib.request.Request(f"{SERVER}/{t}", data=text.encode("utf-8"), method="POST", headers={"Title": title, "User-Agent": "HubSports-phone-trigger"})
    try:
        urllib.request.urlopen(req, timeout=20).close()
    except Exception:  # noqa: BLE001 - a missed "done" notice isn't worth failing over
        pass


def result_text() -> str:
    """The last log line, in plain words (the log holds only times, counts and sizes)."""
    try:
        last = feed.LOG.read_text(encoding="utf-8").strip().splitlines()[-1]
    except (OSError, IndexError):
        return "Finished (no log)"
    msg = last.split("  ", 1)[-1]
    if msg.startswith("uploaded:"):
        return "Synced: " + msg.split(":", 1)[1].split(",")[0].strip().replace("lines", "streams")
    return msg


def listen(t: str) -> None:
    last_run = 0.0
    req = urllib.request.Request(f"{SERVER}/{t}/json", headers={"User-Agent": "HubSports-phone-trigger"})
    # A long-lived stream: one JSON object per line (keepalives every ~45 s).
    with urllib.request.urlopen(req, timeout=120) as resp:
        for raw in resp:
            try:
                ev = json.loads(raw)
            except ValueError:
                continue
            if ev.get("event") != "message" or "sync" not in str(ev.get("message", "")).lower():
                continue
            if time.time() - float(ev.get("time", 0)) > MAX_AGE_S or str(ev.get("id")) in handled():
                continue
            mark_handled(str(ev.get("id")))
            stay_awake()
            if time.time() - last_run < MIN_GAP_S:
                post(t + "-done", "A sync just ran; try again in a few minutes.", "Hub Sports")
                continue
            last_run = time.time()
            feed.log("phone: sync requested")
            post(t + "-done", "Syncing the stream list (about 2 minutes)...", "Hub Sports")
            # A fresh process each time: this listener runs for days, and calling the sync code
            # it loaded at start-up kept using outdated code after updates (2026-11-14).
            code = subprocess.run([sys.executable, str(Path(__file__).with_name("auto_sync_feed.py"))],
                                  cwd=feed.ROOT, creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0)).returncode
            post(t + "-done", result_text() if code == 0 else "Sync failed: " + result_text(), "Hub Sports")


def main() -> int:
    t = topic()
    wait = 5
    while True:
        try:
            listen(t)
            wait = 5
        except Exception:  # noqa: BLE001 - network drops, PC sleep: reconnect with backoff
            time.sleep(wait)
            wait = min(wait * 2, 300)


if __name__ == "__main__":
    sys.exit(main())
