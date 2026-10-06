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
- **Current phase:** Phases 3–7 built and checked on the emulator (2026-10-05). Working through Grant's latest requests (below), then Phase 8 (sports) and Phase 9 (polish). Grant said: keep rolling into new phases without stopping; only stop for the CLAUDE.md stop points.
- **Done:**
  - Phase 2.9 smoothness (release build, pinned-focus scrolling); Grant approved on TV
  - Phase 3 Where to Watch (26de7a0, 709155f, 1d1de2a): providers per title, open service app, Play Store fallback, seasons/episodes
  - Phase 4 (6b0e63f): Settings (my services, DataStore), personalized Home rows, Browse with filters, FREE badges
  - Phase 5 (ed30f61): Play button; exact movie/episode links via Streaming Availability API when STREAMING_API_KEY is set (Grant hasn't added a key yet)
  - Phase 6 (16bbf82): Classics (Internet Archive) with TMDB posters, in-app Media3 player, resume, Continue watching row
  - Phase 7 (a706c2e): watchlist, viewing history, Top picks / Because you looked at X. Quiz removed at Grant's request
- **Grant's open requests (2026-10-05):**
  - DONE: redesign (Manrope font, Hub palette, immersive Home with hero, pill buttons; ee5c64d, 948cffe)
  - DONE, Settings verified on emulator: Playback settings (auto-play next, captions on/off, size, color, background, live preview)
  - BUILT, NOT YET TESTED (c30d080): new Compose player (title overlay, scrubber where Left/Right always skip 10 s, buttons row, CC toggle, Next film, 5 s Up next countdown); IA machine captions with timestamps fixed; queue = rest of the row. Next: play a classic on the emulator and verify
  - TODO: Continue watching for streaming titles (record service + episode on Play; Continue returns to that episode; remove option on detail). Only in-app classics have exact progress
  - Decided: no in-app classic TV series (IA classic_tv is mostly copyrighted uploads); auto-play goes to the next classic film
  - Then Phase 8 live sports (needs Grant's free sports API key), Phase 9 polish (icon/banner, About)
- **Needs Grant (non-blocking):**
  - STREAMING_API_KEY in local.properties for exact Play links (free tier at developers.movieofthenight.com or RapidAPI "Streaming Availability"; if from RapidAPI also set STREAMING_API_SOURCE=rapidapi)
  - Sports API key when Phase 8 starts
  - End-of-phase TV checks (deep links into installed apps; real performance)
- **Open issues:**
  - Claude's Bash commands can't name the token file (settings.json protection rules); pre-commit secret check lists staged files instead
  - Kotlin 2.2.10 caps library versions (Coil 3.3.0, serialization 1.9.0)
  - adb DPAD_CENTER on the search field types a stray "q" (adb-only)
  - .idea/deploymentTargetSelector.xml intentionally uncommitted
  - ADB: `adb mdns services` finds the TV's IP:port; emulator AVD hub_tv34 needs ANDROID_AVD_HOME
