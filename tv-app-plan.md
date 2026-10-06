# Free Streaming Hub: Project Plan

## Goal
A custom Android TV app for my TCL Google TV that brings free, legal content into one clean interface with one search. It's a learning project and should be fun to build.

## Constraints
- **Budget:** $0. Use the existing TV and free tools only.
- **Legal sources only:** TMDB for metadata, free ad-supported services via deep links, and public-domain films from the Internet Archive. No scraping, add-ons, or unauthorized streams.
- **Skill level:** Beginner. Claude explains each step and writes most of the code.

## Setup
- **Dev machine:** Windows PC
- **Test device:** TCL TV with Google TV, installed over Wi-Fi (wireless debugging / ADB)
- **Language & UI:** Kotlin + Jetpack Compose for TV
- **IDE:** Android Studio (free)
- **Data sources:**
  - TMDB API (free key): posters, descriptions, search, and "watch providers" (where each title streams)
  - Internet Archive API: public-domain feature films, playable in-app
- **Playback:** Media3 / ExoPlayer for in-app video (Internet Archive)
- **Free services to hand off to:** Tubi, Pluto TV, The Roku Channel, Plex (free tier), Kanopy (library card), Freevee/Prime free content, YouTube free movies

## How the app works
1. **Browse and search** one combined catalog (TMDB data).
2. **Title page** shows which free services carry it.
3. **"Watch" button** opens that service's app straight to the title (deep link), or opens its app/search if a direct link isn't supported.
4. **Public-domain titles** play directly inside the app.

## Phases
Each phase ends with something that works on the TV.

### Phase 1: Setup and Hello World
- Install Android Studio on Windows
- Enable Developer Options and wireless debugging on the TCL TV
- Connect Android Studio to the TV over Wi-Fi
- Create an Android TV project and run "Hello World" on the TV
- Set up a free GitHub repo for backups and version history (optional, recommended)

### Phase 2: Catalog and Search
- Get a TMDB API key and store it safely (not hard-coded in public code)
- Home screen with Netflix-style rows (Trending, Popular Movies, Popular TV)
- Title detail screen (poster, backdrop, description, year, rating)
- Search screen usable with the TV remote
- Remote/D-pad navigation feels smooth

### Phase 3: "Watch Free" Handoff
- Show free providers per title using TMDB watch-provider data (US region)
- Filter to free/ad-supported providers only
- Research each service's deep-link format; fall back to opening the app if none
- Handle "app not installed" gracefully (offer to open the Play Store)
- Optional: "Free to watch" rows (e.g., Free on Tubi)

### Phase 4: Classics Library (Public Domain)
- Pull public-domain feature films from the Internet Archive
- "Classics" row and detail pages
- In-app playback with ExoPlayer (play/pause, seek, resume)

### Phase 5: Polish
- Watchlist (saved locally on the TV)
- Continue watching (for in-app playback)
- Theme, app icon, and TV banner
- Pin the app to the front of the Google TV apps row

### Later ideas (not now)
- Live TV with antenna + network tuner
- Profiles, recommendations, voice search

## Status (update after every session)
- **Current phase:** Phase 2 (Catalog and Search): steps 2.1–2.8 done and confirmed by Grant on the real remote (2026-10-05). One follow-up step (2.9, smoothness) before Phase 3.
- **Phase 2 step plan:**
  - 2.1 Token in BuildConfig ✅
  - 2.2 Retrofit/OkHttp/serialization + ViewModel; Trending as text ✅
  - 2.3 Home rows (Trending, Popular Movies, Popular TV) with Coil posters ✅
  - 2.4 Navigation Compose (type-safe routes) + basic detail screen ✅
  - 2.5 Detail polish: backdrop, scrims, year/rating/runtime-or-seasons/genres, tagline ✅
  - 2.6 Search screen: debounced search/multi, TV keyboard, poster grid, Search button on home ✅
  - 2.7 Search results open details; keyboard Search key hides the keyboard and focuses the first result ✅
  - 2.8 Focus restore on Back (FocusMemory), initial focus on first Trending poster, Search button white when focused, dark app theme, Retry on errors ✅
  - 2.9 Smoothness: Grant reports up/down on home is laggy and left/right could be smoother and more satisfying
- **Last completed:**
  - Phase 1 complete: dev data isolated under C:\Dev; TV paired over wireless ADB (TCL 55Q77K, Android TV OS 14 / API 34); private GitHub repo set up
  - Phase 2.1–2.8 (commits b687a8c through 5f54ce6); Grant confirmed on the TV: initial focus, Search button colors, keyboard Search key, focus after Back
  - Library choices: Retrofit 3.0.0, OkHttp 5.5.0, kotlinx.serialization 1.9.0, Coil 3.3.0, Navigation 2.10.2, lifecycle 2.11.0, tv-material 1.1.0. Newer serialization/Coil releases need Kotlin 2.3/2.4, but the project is on Kotlin 2.2.10
  - Coil uses its own HTTP client, so the TMDB bearer token is only ever sent to api.themoviedb.org
- **Next step:**
  - Switch to the more automated workflow: an Android TV emulator for day-to-day testing, so the TV stays free, and fewer stop-and-ask points. See CLAUDE.md once it's updated.
  - Phase 2.9 (smoothness), measure first:
    - Likely main cause: everything so far has been a debug build, and Compose is much slower in debug builds. Compare against a release-style build (R8 on, signed with the debug key) before changing code.
    - Then consider a Baseline Profile, smaller image decode sizes, and custom focus/scroll animations (e.g. smoother card scale, scroll that keeps the focused row in a fixed spot).
    - Performance has to be judged on the real TV (the emulator on a PC is faster), so batch it into a TV check for Grant.
  - Then Phase 3: TMDB watch providers (US), filtered to free/ad-supported services, shown on the detail screen
- **Open issues / questions:**
  - Ask Grant: remove the unused tv-foundation (1.0.0-alpha07) dependency? (not answered yet)
  - Kotlin 2.2.10 caps library versions (Coil 3.3.0, serialization 1.9.0). Upgrading Kotlin is a later decision for Grant
  - adb `input keyevent DPAD_CENTER` on the search field also types a "q" into the keyboard; adb-only (the real remote is fine). Test scripts delete it first
  - .idea/deploymentTargetSelector.xml has local IDE changes; intentionally left uncommitted
  - ADB: if `adb devices` is empty, `adb mdns services` often shows the TV's current IP:port without checking the TV (2026-10-05: still 192.168.1.66:44539)
  - Optional: DHCP reservation for the TV's IP on the router
  - "New minor Gradle version available" notice: deferred, keeping template versions for now
  - Turn off USB debugging on the TV during long breaks from the project
