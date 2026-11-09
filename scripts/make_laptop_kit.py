"""
Builds the laptop kit: everything the always-on stream sync needs, in one folder to copy to
another Windows machine (Grant's HP laptop since 2026-11-06), so this PC doesn't have to stay on.

    python scripts/make_laptop_kit.py      -> C:\\Dev\\HubSyncKit

The kit holds:
  scripts/         the sync scripts (2-hour sync + upload, game-time sync, phone trigger)
  platform-tools/  adb, so the game-time sync can read followed teams from the TV
  android-user/    empty: adb makes the laptop its own key there on first use, and the TV asks
                   once "Allow debugging?" (this PC's key is never copied)
  followed_teams_cache.txt, phone_handled.txt   state, so nothing re-runs on the laptop
  setup_laptop.cmd / setup_laptop.ps1           one-click install on the laptop

Secrets are never touched by this script: Grant copies local.properties and phone_sync_topic.txt
into the kit himself (Claude never opens them), and a rebuild leaves them where they are.
setup_laptop.ps1 stops if they're missing. Rebuild and copy scripts/ again whenever a sync
script changes.
"""
import shutil
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
KIT = Path(r"C:\Dev\HubSyncKit")
SCRIPTS = ["auto_sync_feed.py", "sync_sports_feed.py", "game_time_sync.py", "feed_to_m3u.py",
           "phone_trigger.py", "awake_window.py", "weekend_sync.py", "quick_capture.py"]
SETUP = ["setup_laptop.ps1", "setup_laptop.cmd"]
ADB_FILES = ["adb.exe", "AdbWinApi.dll", "AdbWinUsbApi.dll"]
SDK_TOOLS = Path(r"C:\Dev\Android\Sdk\platform-tools")
STATE = ["followed_teams_cache.txt", "phone_handled.txt"]


def fresh_dir(path: Path) -> Path:
    if path.exists():
        shutil.rmtree(path)
    path.mkdir(parents=True)
    return path


def main() -> None:
    KIT.mkdir(parents=True, exist_ok=True)
    scripts = fresh_dir(KIT / "scripts")
    for name in SCRIPTS:
        shutil.copy2(ROOT / "scripts" / name, scripts / name)
    for name in SETUP:
        shutil.copy2(ROOT / "scripts" / name, KIT / name)
    tools = fresh_dir(KIT / "platform-tools")
    for name in ADB_FILES:
        shutil.copy2(SDK_TOOLS / name, tools / name)
    (KIT / "android-user").mkdir(exist_ok=True)
    for name in STATE:
        if (ROOT / name).exists():
            shutil.copy2(ROOT / name, KIT / name)
    print(f"Kit ready: {KIT}")
    missing = [n for n in ("local.properties", "phone_sync_topic.txt") if not (KIT / n).exists()]
    if missing:
        print("Still to copy in by hand: " + ", ".join(missing))


if __name__ == "__main__":
    main()
