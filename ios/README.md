# Sports LIVE for iPhone and iPad

The watching side of Sports LIVE on the phone (SwiftUI, iOS 17+): games streaming now with live
scores (ESPN), the player, Multi-View (up to 4 games), Chromecast and AirPlay. Built for free on
GitHub's Macs (`.github/workflows/ios.yml`) and installed with AltStore, like Reaper.
The Android TV app (app/) and the Windows app (desktop/) are separate and unchanged by this folder.

## Get the app file
GitHub → grantmaney/FreeStreamingHub → branch **ios-ci** → `SportsLive.ipa` (rebuilt on every
iOS change; `iphone-*.png` / `ipad-*.png` there are screenshots from that build).

## Install (AltStore is already set up for Reaper)
1. On the iPhone, in Safari: github.com/grantmaney/FreeStreamingHub › branch **ios-ci** ›
   `SportsLive.ipa` › View raw (or the download button) › Download.
2. **AltStore** › My Apps › **+** › Browse › On My iPhone › Downloads › `SportsLive.ipa`.
   The Mac must be awake with AltServer running, on the same Wi-Fi.
3. A free Apple ID allows 3 sideloaded apps (AltStore, Reaper and Sports LIVE fit exactly).

## First start
Settings (gear, top right) › **Stream site**: type the same address the TV app uses
(`SPORTS_FEED_SOURCE_4` in local.properties on the PC). It stays in the phone's Keychain; it's
never in this repo or the build.

## Watching
- **One game:** tap a game. Cast or AirPlay buttons are in the player's top bar; while a
  Chromecast plays it, the phone is a remote (play/pause, mute).
- **Multi-View:** Home › **Multi-View** › pick 2-4 games › Watch. Tap a box to hear it, double-tap
  to make it big. On a TV: Control Center › **Screen Mirroring** › the TV, then open Multi-View:
  the grid fills the TV and the phone shows the controls. (Chromecast plays one game at a time.)
- Keep the app open while casting: the TV gets the game through the phone (StreamProxy adds the
  headers the stream servers want).
- If casting doesn't play: Settings › **Casting check**, screenshot it.

## Not in this version
Scores/Picks/game pages, and the commercial (ad) checker: planned next (sound from the stream's
audio pieces + the TV's YAMNet/MobileNet models; sound only while casting).
