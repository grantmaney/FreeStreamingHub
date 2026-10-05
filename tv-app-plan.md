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
- **Current phase:** Phase 2 (Catalog and Search) in progress: step 1 of 8 done (2026-10-04).
- **Last completed:**
  - Phase 1 complete: dev data isolated under C:\Dev; TV paired over wireless ADB (TCL 55Q77K, Android TV OS 14 / API 34); "Hello Free Streaming Hub!" ran on the TV; private GitHub repo set up
  - Phase 2.1: TMDB API Read Access Token stored in local.properties as TMDB_READ_TOKEN, read by app/build.gradle.kts into BuildConfig (buildFeatures.buildConfig = true); verified on the TV with a temporary token-check screen (loaded/length/JWT shape only, never the value)
  - Project notes: AGP 9 template (Kotlin built in, no kotlin.android plugin); tv-material components need @OptIn(ExperimentalTvMaterial3Api::class)
- **Next step:** Phase 2.2: add the INTERNET permission, Retrofit + OkHttp (bearer-token interceptor) + kotlinx.serialization + ViewModel; fetch TMDB Trending and show titles as plain text on the TV (replaces the token-check screen).
- **Open issues / questions:**
  - Deciding whether to continue in Claude Code; if so, add a deny rule so it can't read local.properties, plus a CLAUDE.md with project rules
  - ADB connect port changes after TV restart or toggling Wireless debugging; check it on the TV each session
  - Optional: DHCP reservation for the TV's IP on the router
  - "New minor Gradle version available" notice: deferred, keeping template versions for now
  - Turn off USB debugging on the TV during long breaks from the project