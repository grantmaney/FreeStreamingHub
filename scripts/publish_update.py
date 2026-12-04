r"""
Tells everyone's Sports LIVE about a new version: writes sportslive_update.json into the same
gist as the stream list (the app checks it at start and every 6 hours, data/Updates.kt).

  python scripts/publish_update.py --code 3 --name 1.2 --notes "..."

Steps for a release (Claude does them):
  1. raise versionCode/versionName in app/build.gradle.kts, ./gradlew assembleRelease
     (signed with C:\Dev\keys\sportslive-release.jks; back that folder up)
  2. run this script: it pushes the APK as SportsLIVE.apk into a secret gist of its own (made
     on the first run; its id is kept in scripts/release_gist.txt, git-ignored), whose raw link
     never changes (the Downloader code points at it), then writes sportslive_update.json.

Uses GIST_TOKEN and SPORTS_STREAM_FEED_URL from local.properties; prints neither.
"""
import argparse
import base64
import json
import os
import shutil
import subprocess
import sys
import tempfile
import urllib.request
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from auto_sync_feed import gist_target, read_properties, upload  # noqa: E402

FILE = "sportslive_update.json"
APK_NAME = "SportsLIVE.apk"
ROOT = Path(__file__).resolve().parent.parent
APK = ROOT / "app/build/outputs/apk/release/app-release.apk"
RELEASE_GIST = Path(__file__).resolve().parent / "release_gist.txt"


def api(token: str, method: str, url: str, body: dict | None = None) -> dict:
    req = urllib.request.Request(
        url,
        data=json.dumps(body).encode() if body is not None else None,
        method=method,
        headers={
            "Authorization": f"Bearer {token}",
            "Accept": "application/vnd.github+json",
            "X-GitHub-Api-Version": "2022-11-28",
            "Content-Type": "application/json",
            "User-Agent": "SportsLIVE-release",
        },
    )
    with urllib.request.urlopen(req, timeout=60) as r:
        return json.loads(r.read() or b"{}")


def release_gist(token: str) -> tuple[str, str]:
    """(gist id, owner): made once, secret (unlisted), holds only the app file and a note."""
    if RELEASE_GIST.exists():
        gid, owner = RELEASE_GIST.read_text().split()
        return gid, owner
    g = api(token, "POST", "https://api.github.com/gists", {
        "description": "Sports LIVE app download",
        "public": False,
        "files": {"README.txt": {"content": "Sports LIVE for Android TV / Google TV. Install with the Downloader app.\n"}},
    })
    RELEASE_GIST.write_text(f"{g['id']} {g['owner']['login']}\n")
    return g["id"], g["owner"]["login"]


def push_apk(token: str, gist_id: str, apk: Path, owner: str = "x-access-token") -> None:
    """Commits the APK into the gist's git repo (the API can't take binary files). The token goes
    in a header for this one command only; it's never written to disk or printed."""
    auth = base64.b64encode(f"{owner}:{token}".encode()).decode()
    env = dict(os.environ, GIT_TERMINAL_PROMPT="0", GCM_INTERACTIVE="never")
    git = ["git", "-c", "credential.helper=", "-c", f"http.extraHeader=Authorization: Basic {auth}"]
    with tempfile.TemporaryDirectory() as tmp:
        repo = Path(tmp) / "g"
        def run(*args, cwd=None):
            r = subprocess.run(git + list(args), cwd=cwd, env=env, capture_output=True, text=True)
            if r.returncode != 0:
                # git's message without anything token-like
                msg = (r.stderr or r.stdout).replace(auth, "***").replace(token, "***").strip().splitlines()
                raise RuntimeError(f"git {args[0]} failed: " + (msg[-1] if msg else "no message"))
        run("clone", "--depth", "1", f"https://gist.github.com/{gist_id}.git", str(repo))
        shutil.copyfile(apk, repo / APK_NAME)
        subprocess.run(["git", "add", APK_NAME], cwd=repo, check=True)
        subprocess.run(["git", "-c", "user.name=Sports LIVE", "-c", "user.email=release@localhost", "commit", "-q", "-m", "Sports LIVE app"], cwd=repo, check=True)
        try:
            run("push", "-q", "origin", "HEAD", cwd=repo)
        except RuntimeError:
            # A fine-grained token can't push to a gist over git. Fall back to this PC's own GitHub
            # sign-in (Git Credential Manager; may open a sign-in window the first time).
            print("gist token can't push files; using this PC's GitHub sign-in instead")
            subprocess.run(["git", "push", "-q", "origin", "HEAD"], cwd=repo, check=True)


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--code", type=int, required=True, help="versionCode of the new build")
    ap.add_argument("--name", required=True, help="versionName, e.g. 1.2")
    ap.add_argument("--apk", default=str(APK), help="the signed release APK (default: the last assembleRelease)")
    ap.add_argument("--notes", default="", help="one short line about what's new")
    a = ap.parse_args()
    props = read_properties()
    token = props.get("GIST_TOKEN", "").strip()
    feed = props.get("SPORTS_STREAM_FEED_URL", "").strip()
    if not token or not feed:
        print("GIST_TOKEN or SPORTS_STREAM_FEED_URL missing from local.properties")
        return 1
    gist_id, _ = gist_target(feed)
    rel_id, owner = release_gist(token)
    push_apk(token, rel_id, Path(a.apk), owner)
    link = f"https://gist.githubusercontent.com/{owner}/{rel_id}/raw/{APK_NAME}"
    print(f"app file uploaded: {link}")
    info = {"versionCode": a.code, "versionName": a.name, "apk": link, "notes": a.notes}
    upload(token, gist_id, {FILE: json.dumps(info, indent=2)})
    print(f"published version {a.name} (code {a.code})")
    return 0


if __name__ == "__main__":
    sys.exit(main())
