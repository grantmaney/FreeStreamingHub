# tv-material for the desktop app

The source of `androidx.tv:tv-material:1.1.0` (Apache License 2.0, see LICENSE.txt), copied from
Google's sources jar so the TV app's screens compile unchanged on Windows. The library itself
only ships for Android.

Changes from the original:
- `Carousel.kt` removed (Android-only, and the app doesn't use it).
- `API_28_OR_ABOVE.kt`: always true (there's no Android version on a PC).
- `SurfaceImpl.kt` `handleDPadEnter`: reads Compose key events instead of Android's native ones
  (Enter / Space click; held for half a second = long click), and adds the mouse: hovering a
  card or button focuses it (like moving to it with the remote) and clicking it presses it.
