"""Weekend pre-game sync: a fresh stream list just before the first games.

Laptop tasks (Pacific time):
  "HubSync Sunday NFL"   Sundays 9:40 AM   -> python weekend_sync.py nfl   (NFL kicks off 10:00 AM)
  "HubSync Saturday CFB" Saturdays 8:40 AM -> python weekend_sync.py cfb   (first college games 9:00 AM)

A sync takes 8-15 minutes, so the list is up by about 9:55 / 8:55. Earlier than that, the game
streams usually aren't posted yet. Outside the season it does nothing. The sync itself is
auto_sync_feed.py, whose lock skips this run if another sync is already going.
"""
import datetime
import subprocess
import sys
from pathlib import Path

SCRIPTS = Path(__file__).resolve().parent

# (first month, day), (last month, day): the season crosses New Year.
SEASONS = {
    "nfl": ((9, 1), (2, 15)),   # opening week through the Super Bowl
    "cfb": ((8, 20), (1, 20)),  # week 0 through the bowls and the title game
}


def in_season(league: str, today: datetime.date) -> bool:
    (m1, d1), (m2, d2) = SEASONS[league]
    md = (today.month, today.day)
    return md >= (m1, d1) or md <= (m2, d2)


def main() -> int:
    league = sys.argv[1].lower() if len(sys.argv) > 1 else ""
    if league not in SEASONS:
        print("usage: weekend_sync.py nfl|cfb")
        return 2
    if not in_season(league, datetime.date.today()):
        return 0
    python = sys.executable.replace("pythonw.exe", "python.exe")
    return subprocess.call([python, str(SCRIPTS / "auto_sync_feed.py")], cwd=SCRIPTS.parent,
                           creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0))


if __name__ == "__main__":
    sys.exit(main())
