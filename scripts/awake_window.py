"""
Keeps the PC awake for a while so Grant can chat with Claude Code from his phone while it's
otherwise sleeping between stream syncs (the daily "chat window").

Task "HubSports chat window" wakes the PC and runs this every day (pythonw, no window):
  python scripts/awake_window.py [minutes]     (default 120)

When the time is up, Windows puts the PC back to sleep once it's idle. To end the window early,
end the task in Task Scheduler (or close this pythonw process). Log: awake.log (git-ignored).
"""
import sys
import time
from datetime import datetime, timedelta
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import auto_sync_feed as feed  # noqa: E402

LOG = feed.ROOT / "awake.log"


def log(msg: str) -> None:
    with LOG.open("a", encoding="utf-8") as f:
        f.write(f"{datetime.now():%Y-%m-%d %H:%M:%S}  {msg}\n")


def main() -> int:
    minutes = int(sys.argv[1]) if len(sys.argv) > 1 else 120
    until = datetime.now() + timedelta(minutes=minutes)
    log(f"awake until {until:%H:%M}")
    feed.keep_awake(True)
    try:
        while datetime.now() < until:
            time.sleep(30)
    finally:
        feed.keep_awake(False)
    log("window over, the PC may sleep")
    return 0


if __name__ == "__main__":
    sys.exit(main())
