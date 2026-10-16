"""
Lets the phone Shortcut reach this PC while it's asleep.

A sleeping PC is off the network, so phone_trigger.py can't hear the Shortcut. Instead, task
"HubSports shortcut check" wakes the PC every 30 minutes and runs this (pythonw, no window):
  1. asks ntfy.sh for messages on the Shortcut's topic since the last check (ntfy keeps them
     for hours, so a press while the PC slept is waiting there)
  2. if there's a new "sync": keeps the PC awake 10 minutes (awake_window.py 10, so Grant can
     reach Claude Code from his phone), tells the phone, and runs the stream sync
  3. otherwise exits at once and Windows puts the PC back to sleep in a minute or two

Each request runs once: handled message ids are kept in phone_handled.txt (git-ignored), which
phone_trigger.py also writes, so a press heard live while awake isn't run again here.
Never prints or logs the topic.
"""
import json
import sys
import time
import urllib.request
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import auto_sync_feed as feed  # noqa: E402
import phone_trigger as phone  # noqa: E402

STATE = feed.ROOT / "wake_check_state.txt"  # time of the last check


def pending(topic: str, since: int) -> list[dict]:
    req = urllib.request.Request(f"{phone.SERVER}/{topic}/json?poll=1&since={since}", headers={"User-Agent": "HubSports-wake-check"})
    with urllib.request.urlopen(req, timeout=30) as resp:
        events = [json.loads(line) for line in resp.read().decode("utf-8").splitlines() if line.strip()]
    done = phone.handled()
    return [e for e in events if e.get("event") == "message" and "sync" in str(e.get("message", "")).lower() and e.get("id") not in done]


def main() -> int:
    feed.keep_awake(True)  # finish this check before Windows sleeps again
    try:
        now = int(time.time())
        try:
            since = int(STATE.read_text(encoding="utf-8").strip())
        except (OSError, ValueError):
            since = now - 35 * 60
        if not feed.wait_for_network(60):
            return 1  # STATE unchanged: the next check looks back to here
        topic = phone.topic()
        try:
            requests = pending(topic, since - 60)  # a minute of overlap; ids stop repeats
        except Exception as e:  # noqa: BLE001
            feed.log(f"wake check: couldn't reach ntfy ({type(e).__name__})")
            return 1
        STATE.write_text(str(now), encoding="utf-8")
        if not requests:
            return 0
        for e in requests:
            phone.mark_handled(str(e.get("id")))
        feed.log("phone: request found after sleep, awake 10 min")
        phone.stay_awake()
        phone.post(topic + "-done", f"PC is awake for {phone.AWAKE_MIN} min. Syncing the stream list...", "Hub Sports")
        code = feed.main()
        phone.post(topic + "-done", phone.result_text() if code == 0 else "Sync failed: " + phone.result_text(), "Hub Sports")
        return 0
    finally:
        feed.keep_awake(False)


if __name__ == "__main__":
    sys.exit(main())
