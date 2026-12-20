#!/bin/bash
# Builds the Fire OS 6 version of Sports LIVE on a Mac and installs it on a Fire Stick over Wi-Fi.
# Usage: bash scripts/install_firestick_mac.sh <fire stick IP>
# Fire Stick first: Settings > My Fire TV > Developer Options > ADB debugging On; IP is under About > Network.
# Copies built on a Mac are signed with the Mac's key: the first update from the PC's key needs
# Sports LIVE uninstalled on the stick once (see tv-app-plan.md, Fire Stick).
set -e
cd "$(dirname "$0")/.."
IP="$1"
[ -n "$IP" ] || { echo "Give the Fire Stick's IP address, e.g.: bash scripts/install_firestick_mac.sh 192.168.1.50"; exit 1; }
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
export ANDROID_HOME="$HOME/Library/Android/sdk"
ADB="$ANDROID_HOME/platform-tools/adb"

# The stream site goes into local.properties (git-ignored) once; it's typed in hidden and never shown.
if ! grep -q '^SPORTS_FEED_SOURCE_4=.' local.properties 2>/dev/null; then
  echo "Type the stream site address (the same one the TV app uses; nothing shows as you type), then Return:"
  read -r -s SITE; echo
  [ -n "$SITE" ] || { echo "Nothing typed; stopping."; exit 1; }
  echo "sdk.dir=$ANDROID_HOME" >> local.properties
  printf 'SPORTS_FEED_SOURCE_4=%s\n' "$SITE" >> local.properties
  unset SITE
  echo "Saved."
fi

echo "Building the Fire Stick version (a few minutes)…"
sh ./gradlew --no-daemon -q :app:assembleRelease -PfireOs6 2>&1 | grep -v -i 'http' || true
APK=app/build/outputs/apk/release/app-release.apk
[ -f "$APK" ] || { echo "The build didn't finish; see the messages above."; exit 1; }

echo "Connecting to the Fire Stick (if the TV asks to allow USB debugging, choose Always allow, then OK)…"
"$ADB" connect "$IP:5555"
sleep 2
"$ADB" -s "$IP:5555" install -r "$APK" && echo "Done: Sports LIVE is in Your Apps on the Fire Stick."
