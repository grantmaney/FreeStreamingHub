# Free Streaming Hub: Project Plan

## Goal
A custom Android TV app for my TCL Google TV: one place to browse and search virtually every movie and show, see everywhere it's available (free, my subscriptions, rent/buy), and press Play to jump straight into it in the right app. Plus personalized recommendations and a live sports page. It's a learning project and should be fun to build.

## Constraints
- **Budget:** $0. Free tools, free API tiers, the existing TV. No paid services.
- **Legal sources only:** documented APIs with my own free keys (TMDB, a streaming-availability API, a sports API), deep links into official streaming apps, and public-domain films from the Internet Archive. No scraping, add-ons, or unauthorized streams. Streams from paid services play in their own apps, never inside ours.
- **Attribution:** TMDB requires its logo/notice; TMDB's watch-provider data comes from JustWatch, which must be credited where it's shown.
- **Skill level:** Beginner. Claude explains each step briefly and writes the code.

## Setup
- **Dev machine:** Windows PC (AMD Ryzen 5 5600X)
- **Day-to-day testing:** Android TV emulator on the PC (Google TV image, Android 14 / API 34, 1080p), run headless so Grant's TV stays free
- **Real device:** TCL 55Q77K Google TV (Android TV OS 14 / API 34) over wireless ADB, used for end-of-phase TV checks and things the emulator can't do (installed streaming apps, real performance)
- **Language & UI:** Kotlin + Jetpack Compose for TV
- **Data sources:**
  - TMDB API (free key): metadata, search, discover/filters, recommendations, watch providers per title (US)
  - Streaming-availability API (free tier, key TBD in Phase 5): per-service deep links to the exact movie/episode
  - Sports API (free tier, key TBD in Phase 8): live scores, schedules, broadcast channels
  - Internet Archive API: public-domain feature films, playable in-app
- **Playback:** Media3 / ExoPlayer only for Internet Archive films; everything else opens in the service's app

## How the app works
1. **Browse and search** virtually every movie and show (TMDB).
2. **Title page** shows everywhere it's available: free, on my services, other subscriptions, rent, buy.
3. **Play** opens the service's app straight to the movie or episode; rent/buy opens Apple TV or Prime Video; if an app isn't installed, offer the Play Store.
4. **My services** (set in Settings) personalize the home page and filters, but search always covers everything.
5. **For you:** a short taste quiz on first launch plus my activity drive recommendations (no paid AI).
6. **Live sports:** current games as poster-style cards with scores and channels; select one to open the app that's carrying it.
7. **Public-domain classics** play right inside the app.

## Phases
Each phase ends with something that works, checked on the emulator during development and by Grant on the TV at the end of the phase (a short "TV check" list).

### Phase 1: Setup and Hello World ✅

### Phase 2: Catalog and Search ✅ (2.9 smoothness pending)
- Home rows, detail screen, search, D-pad navigation (2.1–2.8 done)
- 2.9: smoothness: measure debug vs release-style build, then fix (baseline profile, image sizes, focus/scroll animations); remove unused tv-foundation

### Phase 3: Where to Watch
- TMDB watch providers (US) on the detail screen, grouped: Free, Free with ads, Subscription, Rent, Buy, with service logos and JustWatch credit
- TV shows: seasons and episodes on the detail screen
- Play button per service: open the service's app (launch intent / known deep-link formats), fall back to its web URL; rent/buy goes to Apple TV or Prime Video
- "App not installed": offer the Play Store page

### Phase 4: My Services, Settings, and Filters
- Settings screen: pick my streaming services (saved on the TV with DataStore), region (US default)
- Home: "On your services" rows per service, "Free right now", "Leaving soon"/"New on" when the data supports it
- Filters on browse/search: my services only, free only, movie/TV, genre, decade, rating, runtime
- Badges on posters (e.g. "On Netflix", "Free")

### Phase 5: Exact Play Links
- Pick a free-tier streaming-availability API (research: free limits, coverage, episode-level links); Grant signs up and adds the key to local.properties
- Play goes straight to the movie or the specific episode; cache responses to stay inside free limits
- Fallbacks stay in place when a link is missing

### Phase 6: Classics Library (Public Domain)
- Internet Archive public-domain feature films: "Classics" row and detail pages
- In-app playback with ExoPlayer (play/pause, seek, resume)

### Phase 7: For You (personalization, no paid AI)
- First-launch taste quiz (genres, moods, favorite titles), skippable and redoable from Settings
- Local activity tracking (opened, played, watchlisted) feeds a taste profile on the TV
- "For you" and "Because you watched X" rows from TMDB recommendations, weighted to my services
- Watchlist and continue watching

### Phase 8: Live Sports
- Pick a free-tier sports API (research: leagues, refresh limits, broadcast info); Grant signs up and adds the key
- Sports page: live and upcoming games as poster-style cards (team logos, score, clock, channel), filter by league, favorite teams
- Select a game: open the app carrying it (YouTube TV, Prime Video, ESPN, Peacock, etc.) when installed, otherwise show where it's on

### Phase 9: Polish
- App icon, TV banner, theme pass, About screen with TMDB/JustWatch attribution
- Performance pass on the TV; pin the app to the front of the Google TV apps row

### Later ideas (not now)
- Live TV with antenna + network tuner
- Profiles, voice search
- Optional real AI recommendations (would need a paid API)

## Status (update after every session)
- **Current phase:** Phase 3 (Where to Watch) built and checked on the emulator (2026-10-05). Next: Phase 4 (My Services, Settings, Filters) after Grant's go-ahead.
- **Last completed:**
  - Phases 1–2 complete. Phase 2.9: debug-vs-release measurement (most lag was the debug build), release builds signed with the debug key, pinned-focus scrolling, new poster focus look, no page jump when moving up to Search (Grant approved on the TV)
  - Phase 3.1–3.2 (26de7a0): "Where to watch" on detail pages (Free, Free with ads, Stream, Rent or buy) with service logos and JustWatch credit; selecting a service opens its Android TV app (33 package names checked on Google Play; Amazon/Roku/Apple channels open their host app); a "Get the app" dialog opens the Play Store when an app is missing, or a Play Store search for unknown services
  - Phase 3.3 (709155f): seasons and episodes for TV shows (season chips, episode cards, focused episode description); OK on an episode opens the cheapest listed service
  - Phase 3.4: TMDB/JustWatch attribution footer on home; release build re-verified on the emulator
  - Emulator: AVD `hub_tv34`; runs windowed so Grant can watch. Grant's TV is in use, so no TV installs until he says
- **TV check list for Phase 3 (when the TV is free):**
  - Open a title on a service you have installed (e.g. Netflix, Hulu, Prime Video): does Play open that app?
  - Open a title on a service you don't have: does "Get it on Google Play" go to that app's page?
  - On a TV show, does moving between Where to watch, seasons, and episodes feel smooth?
- **Next step:** Phase 4: Settings screen (pick my services, saved with DataStore), "On your services" rows on home, filters (my services only, free only, movie/TV, genre, decade, rating), badges on posters
- **Open issues / questions:**
  - Play opens the service's app home for now; exact title/episode deep links come in Phase 5 (needs a free availability-API key from Grant)
  - TNT, TBS, truTV and a few others (Philo, fubo, MGM+, BritBox) have no verified TV package yet, so they fall back to a Play Store search
  - Claude's Bash commands can't mention the token file by name (settings.json protection rules block them); the pre-commit secret check lists staged files instead
  - Kotlin 2.2.10 caps library versions (Coil 3.3.0, serialization 1.9.0). Upgrading Kotlin is a later decision for Grant
  - adb `input keyevent DPAD_CENTER` on the search field also types a "q" into the keyboard; adb-only (the real remote is fine)
  - .idea/deploymentTargetSelector.xml has local IDE changes; intentionally left uncommitted
  - ADB: if `adb devices` is empty, `adb mdns services` often shows the TV's current IP:port (2026-10-05: 192.168.1.66:44539)
  - Optional: DHCP reservation for the TV's IP on the router
  - Turn off USB debugging on the TV during long breaks from the project
