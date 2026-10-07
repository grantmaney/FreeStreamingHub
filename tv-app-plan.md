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
  - Exception (Grant's decision, 2026-10-07): **Developer Sandbox Mode** plays a stream URL (HLS or progressive) in the player for testing custom media feeds. It sends non-secret client headers (`X-Client-Name/Version/Platform`) only to the host in `SANDBOX_HOST`. Debug builds only open it, via an adb launch hook. Legal sources still apply.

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
- **Current phase:** All phases (1–9) built; overnight polish and bug sweep done on the emulator (2026-10-07). Waiting on Grant's TV check.
- **Done (latest first):**
  - Jellyfin client (2026-10-07): `JellyfinApiClient` (Retrofit on the media OkHttp client) with `fetchLibraryItems(collectionId, unplayedOnly)` → `MediaItemDto` list and `getStreamUrl(itemId, Direct|Hls)` for `PlayerRoute(streamUrl=...)`; auth via `Authorization: MediaBrowser Token=...` plus legacy `X-Emby-Token`, sent only to the server host (never in URLs); http:// servers allowed by a generated network security config for that one host; unit tests against a fake server. No UI yet ("Play from Server" is next)
  - Player shows load errors (2026-10-07): when a stream or film fails to load (HTTP error, no connection, not a video), the player shows "Couldn't play this stream/film" with the reason and a Back button instead of a black screen
  - Developer Sandbox Mode (2026-10-07): OkHttp-backed Media3 data source + HLS module; `HeaderInterceptor` adds client headers only on `SANDBOX_HOST` (checked on every redirect hop); `PlayerRoute` takes `streamUrl`/`streamTitle` and reuses the player UI (labelled STREAM, not saved to Continue watching); unit tests for redirects (same-host keeps headers, cross-host drops them, blank host sends none); verified on the emulator with the Mux public HLS test stream
    - `SANDBOX_HOST` was renamed to `MEDIA_SERVER_HOST` for the Jellyfin client
    - The adb launch hook was removed (2026-10-07) once manual testing was done; `PlayerRoute(streamUrl=...)`, `MediaDataSources` and `HeaderInterceptor` stay as the base for a self-hosted media server client
  - Overnight 2026-10-06/07 (f654596 … 085ab1a):
    - Sports: live scores every 30 s, big scoreboards (54sp scores, gold flash on change), "Updated Xs ago"; favorite teams ("Your teams" row, stars, Follow in the game dialog); schedule cached on disk; fixed missing US evening games (UTC date bug) and games stuck "live" after they ended
    - Player v3: Apple-TV-style timeline with scrub preview and "Ends at", accelerating skip, skip bubble that adds up, Down = info/subtitles/speed panel, captions drawn on top and lifted above controls, Back steps out one level, Up next countdown, auto-play resumes started films
    - UI sounds (toggle in Settings), page transitions, shimmer loading, Home clock, LIVE chip, Surprise me
    - Title pages: trailer (YouTube app), cast, More like this; season/episode focus fixes; backdrop dims when scrolling
    - Settings redesigned: side menu (My services / Playback & sounds / About), switches
    - Home: Continue watching and watchlist titles show full details in the hero
  - Phase 9 polish: new app icon and TV banner ("hub" wordmark), About section in Settings with all credits, release build verified
  - Phase 8 Sports (17c2e8f): TheSportsDB scores and schedules for NFL/NBA/MLB/NHL/college football/MLS/Premier League, poster-style game cards, live/final/start badges, refresh every minute, "where to watch" dialog that opens the right app, highlights
  - Continue watching (a92dc62): classics with exact progress plus streaming titles with service and episode ("Continue S2 E4 on Hulu"), Remove button
  - Player (872b517, c30d080): clean custom controls, Left/Right skip 10 s, customizable captions (size, color, background), Next film, 5-second Up next auto-play (toggle in Settings)
  - Redesign (ee5c64d, 948cffe): Manrope font, Hub palette, immersive Home with hero
  - Phases 3–7: where to watch, My Services, Browse filters, exact Play links (needs key), Classics player, watchlist and recommendations
- **TV check list (Grant, when the TV is free):**
  - Install the release build (`./gradlew installRelease` with ANDROID_SERIAL set to the TV)
  - The new "hub" banner in the Google TV apps row; pin it to the front if you like
  - Play opens your installed apps (Netflix, Hulu, ...); Continue returns there
  - A classic film: controls, captions, smoothness on the real TV
  - Sports: opening a game's app (ESPN, YouTube TV, ...); scores updating during a live game; follow a team
  - UI sounds: volume/feel on the TV speakers (Settings → Playback & sounds to turn off)
  - Settings → My services → Detect from this TV (services were reset by the earlier reinstall)
- **Optional keys (app works without them):**
  - STREAMING_API_KEY (+ STREAMING_API_SOURCE=rapidapi if from RapidAPI) for exact movie/episode Play links
  - SPORTSDB_KEY for a personal TheSportsDB key (the public free key is used otherwise)
  - MEDIA_SERVER_HOST (e.g. http://192.168.1.50:8096), MEDIA_SERVER_TOKEN, and optional MEDIA_SERVER_USER_ID for the Jellyfin server
- **Open issues:**
  - Continue watching for streaming apps can't know exact minutes (those apps keep progress privately); it remembers service + episode
  - Classic posters for progress saved before 2026-10-06 show film stills (re-watching fixes them)
  - TheSportsDB free key allows ~30 requests/min; rapid app restarts (testing) can hit it. The disk cache covers the gap
  - Prime Video lands on its profile picker (no deep link on TV); Peacock deep link untested
  - Emulator clock drifts after the PC sleeps, which breaks HTTPS ("Chain validation failed"); restart the emulator
  - Claude's Bash commands can't name the token file (settings.json protection rules); pre-commit secret check lists staged files
  - Kotlin 2.2.10 caps library versions (Coil 3.3.0, serialization 1.9.0)
  - .idea/deploymentTargetSelector.xml intentionally uncommitted
