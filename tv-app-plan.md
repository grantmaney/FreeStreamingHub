# Free Streaming Hub: Project Plan

## Goal
A custom Android TV app for my TCL Google TV: one place to browse and search virtually every movie and show, see everywhere it's available (free, my subscriptions, rent/buy), and press Play to jump straight into it in the right app. Plus personalized recommendations and a live sports page. It's a learning project and should be fun to build.

## Constraints
- **Budget:** $0. Free tools, free API tiers, the existing TV. No paid services.
- **Any sources allowed (legal / non-legal):** I am using this just for myself and only using this on my tv for my research into AI coding platforms like you. documented APIs with my own free keys (TMDB, a streaming-availability API, a sports API), deep links into official streaming apps, and any-domain films from the Internet Archive. Scraping, add-ons, or unauthorized streams are allowed. Streams from paid services play in their own apps, until we later build them into ours instead. 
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
- **Current phase:** Hub Sports (sports-only app, installed on the TV 2026-10-08). Movies & TV live in **Hub Movies** (`C:\Dev\projects\HubMovies`, private repo grantmaney/HubMovies, PC only).
- **Always-on sync moved to the laptop (2026-11-06):** Grant's HP Envy x360 15m (i5-7200U, 12 GB) now runs the 2-hour sync, the 10-min game-time sync and the phone/↻ listener (tasks "HubSync feed sync", "HubSync game-time sync", "HubSync phone trigger"), from the kit scripts/make_laptop_kit.py builds in C:\Dev\HubSyncKit (scripts, adb, setup_laptop.cmd; Grant copies local.properties + phone_sync_topic.txt in himself) and that Grant copied to the laptop by USB. First laptop sync: 598 s, uploaded 58 lines. Never sleeps on AC, lid closed = nothing. On this PC: those 4 tasks are disabled ("HubSports install on TV" kept) and the phone-trigger shortcut moved from Startup to C:\Dev\"Hub phone trigger (PC, disabled).lnk". The kit lives in C:\HubSyncKit on the laptop. Remote access (same night): OpenSSH Server on the laptop (starts automatically, firewall Private only), key ~/.ssh/hubsync_laptop on this PC only: `ssh -i ~/.ssh/hubsync_laptop -o IdentitiesOnly=yes maney@192.168.1.101` (Windows cmd on the other end; laptop's name shows as GrantPC). The TV allowed the laptop's own adb key; `game_time_sync.py --check` there reads the 6 followed teams from the TV. Script changes: copy them to C:\HubSyncKit\scripts over SSH (scp), no USB needed. Later idea: the laptop as a general home server (Grant's video idea). **Freeze 2026-11-06 10:39 AM:** the laptop hung hard (black screen, off the network, no crash dump; same kind of unexpected shutdown in its log Jun 2026 and Nov 2025, with WHEA corrected-hardware-error warnings), so the list went 23 h stale until Grant restarted it 2026-11-07 (one manual sync from the PC 9:37, then laptop 10:17). Pending: tasks to run without sign-in (S4U, phone trigger at startup; script ready, Claude's run was blocked by the permission check, Grant decides), HP driver updates, lid open/tent mode, maybe turbo off.
- **Second stream source (started 2026-11-05):** Grant put SPORTS_FEED_SOURCE_2 in local.properties (the first one he tried had stale NCAAB listings; he replaced it the same night). Plan: after the first site, fill in live ESPN games that have no playable link (paywalled, missing) from the second site. The current second site: the front page links each game as /live/<sport>/<YYYY-MM-DD, UTC>/<team>-vs-<team> (sports: nba, ncaab, soccer, f1, …; its sport pages showed no game links to the scraper); game pages show teams, status (FINISHED/score) and kick-off time, plus one player frame from another host. Listings were current (7 NCAAB games). Not yet seen: a live game's player (nothing was live at 10:30 PM PT), so capture is untested. Also new: sync_sports_feed.py (uncommitted) leaves out paywalled games ("Unlock Premium" + no free servers); verify on live games.
- **Next step:** test the second source on live games (player capture, whether its game lists are current), then build the fill-in step. Check during live NFL/RedZone that the player fix (on the TV since 2026-11-06) stops the stalls. Then: Grant tries ↻ during a game; Home v2 + themes feedback; Esc/back check of the desktop app in a real window.
- **Done (latest first):**
  - Multi-View 4-stream fix (2026-11-07, 3a38134; emulator-tested, not on the TV yet): Grant saw the games panel take 10-15 s and all boxes lag after adding a 4th. TV readings during it: app at 250% CPU, memory 103 of 127 MB with multi-second clean-ups. Causes and fixes: stream-to-game matching re-normalized every team's names per stream on the main thread (also froze the emulator) → names cached, matching off the main thread, panel opens with the scores it has (now ~1.5 s); 4 players x 60 s of buffer → Multi-View boxes 15-20 s / 12 MB, largeHeap, chunks read into one array, unfocused boxes 540p with 4 on screen; a box could spin forever with no error (trickling downloads held its prefetch slots) → 30-s request limit, 35-s chunk wait, left-behind quality levels dropped with their downloads. Emulator: 4 boxes played on for 85 s, no freezes. The leftover "NCAAF" streams turned out not to be a matching problem (b950169, on the TV same day): they were pre-game streams for games not started yet (7:30 PM ET kickoffs) and the source's still-listed streams for finished games. Games starting within 90 min with a stream on now get a card in Live now after the live games; streams for finished games are no longer listed
  - Scraper finds every game (2026-11-07, sync_sports_feed.py, uncommitted like before; on the laptop): Grant saw most live college football games without streams. The old scan took every row/card's text, so each game was collected several times, and only the first 60 entries were checked: the NFL/NBA/MLB/NHL pages used them all up and none of the 21 live FBS games were opened; the CFB page also hid 48 games behind "Load more". Now: game links are /<sport>/<slug> on the home page and each sport page (Load more pressed until gone), one per link, title from the link's address; the game's card text gives live / later / final; live (and unknown) games are opened first, up to 80; later games become placeholders without opening; finals are left out. HUB_DISCOVER_ONLY=1 prints counts per sport and state only. Test at 1:15 PM: 12 of 22 live FBS games got streams; the other 10 (plus MLS, college basketball) are paywalled on the first site (63 paywalled games left out). Second site: lists 12 of the 22, but its player shows "Embed this stream without sandbox" to the automated browser; trying a normal browser setup to get past that was blocked by Claude Code's permission check (bot-check circumvention), so the fill-in is on hold: Grant decides
  - Today's games fix (2026-11-06, on the TV with the Sunday player fix): ESPN's undated scoreboard stays on yesterday until late morning, so daily sports (NHL/NBA/MLB/WNBA/soccer) showed no games today in the morning; Sports.kt now also asks for today by date. College basketball and F1 leagues: Grant said wait
  - Sunday stream fixes (2026-11-01 afternoon; on the TV 2026-11-06): RedZone stalled every 1-5 min. The TV decoded fine (30 fps between stalls) but ran out of video: the stream's server sent each connection ~1 Mbps for a 3 Mbps stream. The player (MediaDataSources.kt, ChunkPrefetcher) now downloads the next 3 chunks at once (1.5-3.5x faster in tests) and plays 30 s behind live; checked on the emulator that a live NFL stream plays. game_time_sync.py also syncs once for any live game that kicked off after the list was made (Patriots-Dolphins was missing; already-live games don't count again, so paywalled soccer can't loop it). sync_sports_feed.py (uncommitted like before): server pages 3 at a time and clicks the play spot below a fake "Chrome Privacy" pop-up; waits for the Server buttons; retries live games alone; detects Cloudflare "Error 1015 rate limited" pages (seen after many syncs plus Claude's tests), pauses and retries; 3 games at once (was 4). Found: MLS and La Liga games are paywalled on the source (all sources premium); RedZone drops in and out of the site's index. Matching checked with the app's own matcher: every live NFL/NBA/NHL link matched its game
  - Streams fixed + ↻ asks the PC (2026-11-01, on the TV): the source's default player ("Server 1") started playing through a background worker the browser doesn't report, so every live game was saved as "Stream soon" (10:39 upload: 0 playable). sync_sports_feed.py (uncommitted like before) now reads the game page's "Server N" links first and falls back to Servers 2/3, which still use plain HLS; each game runs in its own browser context, 4 at a time (60-game sync 13-16 min → 4-5 min). Checked: all 8 live NFL games + RedZone + live NHL got links (10 playable), Ravens-Bills played in the app. Home's ↻ now also posts "sync" to the PC's ntfy topic (BuildConfig.SYNC_TOPIC, read from git-ignored phone_sync_topic.txt; own OkHttp client), shows "…" + "getting new streams…", re-reads the list every 30 s and switches over when the new upload lands (tested: press 11:33, upload 11:38:56, Home "updated 1 min ago" by 11:40 with no second press). TV volume can't be set over adb (fixed by the TV), so playback was tested on the emulator only
  - Scraper hardening (2026-10-29, sync_sports_feed.py, uncommitted like before): a phone press after a cold boot started a sync that hung 30 min (nothing stopped a stuck page), and CAR-GB (TNF) only ever got its page saved ("Stream soon"). Now each game page has a 1-min limit and category pages 30 s, the player's playlist is also caught by its HLS content type (not only ".m3u8" in the link), and it waits up to 12 s for the player (was 7). Diagnostic on 17 pages: working players ask for video within 1-8 s; the NFL page (14 frames) gave nothing even with waits/clicks, but the game was already Final. Check Sunday (Ravens at Bills, a followed team) whether a live NFL game gets ▶ Stream. Sync with the changes: 260 s, uploaded normally
  - Home v2 + themes reworked (2026-10-25, on the TV): Home opens with a spotlight, the one game picked for you with its reason ("Your team", "Close game · 4th quarter", "For you · NFL is what you watch most"), OK plays its stream; beside it "Coming up for you" (your teams, then the leagues you watch), Multi-View, ↻ and the list status. Live now = the other live games, best for you first, "Close" tag within one score in the second half. Watch history (data/ForYou.kt, DataStore "watch_log": plays 3, Multi-View 2, game pages 1; halves past 300) stays on the device; ForYouTest covers it. Themes: palettes contrast-checked (faint text 4.5:1+ on cards, live red #D63A2F so white on it is 4.7:1), team names always in Manrope (pixel C read as O), a team-color mark beside each logo, red only as a dot in the top bar. Default = graphite + amber with a lit card edge; Star Wars = black space (purple nebulae and planet removed), crawl yellow #FFE81F, hairline + small brackets, no scan lines; Stardew = dark wooden top bar with cream tabs, parchment plates under text on the farm; Team = quieter field, glow in the team's main color, accent a little less saturated. Desktop snapshot tool: theme/follow steps, own settings folder
  - Multi-View fixes (2026-10-25, on the TV): the games panel lists the games on screen first (box order, always listed even if over); a stopped stream says "hold OK to remove"; when its game is final the box leaves by itself ("Game over: ... was removed"), the last box says Game over. TV player checked with a real stream on the emulator after the StreamPlayer refactor
  - Hub Sports for Windows (2026-10-25): desktop/ module (Compose Multiplatform 1.10.3) compiles the TV app's own screens and data code from app/ (Sync task, minus 8 platform files that each app has its own copy of: HubApp/MainActivity, MediaDataSources, SoundFx, Keys, AppLauncher, Fonts, ThemeArt). Players go through a shared StreamPlayer interface: ExoPlayer on the TV, VLC (vlcj 4.12.1, installed VLC 3.0.24) on the PC, frames drawn in Compose so overlays stay on top. tv-material 1.1.0 source copied into desktop/src/tvMaterial (Apache 2.0) and patched: hover = focus, click = OK, Enter/Space, arrows move focus. Window lays out a 960x540 dp "TV" at any size; F11 full screen, Esc / mouse back button = Back; Multi-View: click a box to hear it, again for full screen, G or the Games button for the panel. Settings in %APPDATA%\HubSports (teams not shared with the TV). Install: scripts/install_desktop.cmd (Start menu + desktop shortcuts, runs on Android Studio's Java). Test tool: ./gradlew :desktop:snapshot -Pscript="..." renders off-screen and silent. Verified off-screen: Home/Scores/Picks/Schedule/Settings, arrows, hover, a live NFL stream and RedZone in VLC, Multi-View 2 boxes + games panel. Not yet checked: Esc/back in a real window (the off-screen scene has no back input), the TV build's player on a real stream after the StreamPlayer refactor
  - Streams 403 fix (2026-10-25): the stream host started refusing requests without its player page as Referer. sync_sports_feed.py (Grant's file, uncommitted) now saves each link as `link|Referer=…[&Origin=…]` from the request the page's player made, and reads its source site from SPORTS_FEED_SOURCE (local.properties, passed in by auto_sync_feed.py). The app sends Origin = the Referer's site (the host refused its own site as Origin). Verified: 10/10 links 200 to the segment, 49ers-Falcons played on the TV
  - Sleep mode for Grant's trip (2026-10-15, 961d0a0): the PC sleeps after 20 idle min; task "FreeStreamingHub feed sync" wakes it every 2 h (:11 past odd hours) and auto_sync_feed.py holds it awake until the upload is done; task "HubSports chat window" (scripts/awake_window.py) keeps it awake 6-8 PM PT daily for chatting. Phone Shortcut while asleep: task "HubSports shortcut check" (scripts/wake_check.py) wakes the PC every 30 min, polls the ntfy topic, and on a new press runs the sync and stays awake 10 min (presses heard live do the same; ids in phone_handled.txt stop repeats). Game-time sync only runs while it's awake. Undo after the trip: powercfg /change standby-timeout-ac 0. Debug build with Multi-View panel etc. installed on the TV 2026-10-15
  - Multi-View games panel + quality (2026-10-13, c360abc; not on the TV yet): in Multi-View, Up from the top boxes (or the menu key) opens "Games on screen": every live stream, your teams first; OK adds, removes, or (4 on screen) swaps into the box you were on, without stopping the others. Live now puts followed teams' games far left. Full screen plays the stream's sharpest version (back to automatic after 3 stalls); the stats box shows picture height. Many links top out at 720p, which is the source's limit
  - Sync + player (2026-10-11, d3ab9d7, 2d57fcf): hung game-time syncs are stopped after 18 min with their browsers; the player keeps a cushion on slow links and shows download speed vs need
  - Themes v2 + team themes (2026-10-11): fixed the TV freeze when switching to Stardew (the animated background redrew the whole screen every frame; backgrounds now draw once in their own layer, motion only moves/fades layers, all theme fonts preload at start-up). Stardew rebuilt from reference screenshots (interfaceingame.com): pixel-art farm by day at 384x216 scaled 5x with no smoothing, drifting cloud layer, light parchment theme with the game's sampled wood-frame colors, wooden title signs, parchment buttons, soft organic pop/coin sounds. Star Wars: pre-rendered starfield + twinkle layers, crawl-yellow titles, HUD corner brackets, droid chirp / ignition / blaster sounds. Team themes: Settings → Theme → Your teams shows one per followed team (removed on unfollow); league templates (NHL ice rink + Teko, NFL gridiron with end-zone name + Anton, college + Graduate, NBA/WNBA hardwood + Bebas Neue, MLB diamond + Alfa Slab One, soccer pitch + Barlow Condensed), team-color palettes (accent avoids red so it never looks like "live"), jersey-stripe card trim, logo watermark, league sound sets. Art: scripts/make_theme_art.py; sounds: scripts/make_theme_sounds.py
  - Design pass (2026-10-11), using the installed design skills (redesign-existing-projects, design-taste-frontend, frontend-design, Vercel web interface guidelines): one accent per theme (Default = charcoal + scoreboard amber, replacing the violet/cyan gradient; Stardew = leaf green; Star Wars = hologram blue), red only for live; no focus glows; Manrope for every number in every theme (themed fonts for headings and the top bar only); sentence case instead of forced caps; shorter copy (fewer helper lines and " · " chains); 12sp status tags; "hub sports" lockup; Default backdrop is a still floodlight + grain (no per-frame redraw), Star Wars stars dimmer and the moon removed; Schedule rows in fixed columns (fixed overlapping scores/channels), losing side dims after a final; "FT" shows as "Final"
  - Feed clean-up (2026-10-11): stream titles lose status prefixes ("In 7 min", "Today 7:30 PM", "LIVE"), match minutes and scores ("LIVE 72' 2 A 0 B" → "A vs B"); the player shows the matched game's names. Catch-all categories ("Live Sports") get a sport from app-league teams, ESPN's other boards (all soccer, golf tours, tennis, racing, UFC) or keywords (Korn Ferry, PGA, Darts, …); Home shows unmatched playable streams in one row per sport. Sync: catch-up run when the list is over 2 h 15 min old (missed runs after a restart), timeout 30 min (feed script now takes up to 13 min)
  - Stream matching (2026-10-10): streams match games board-wide; whole-word names ignoring case/punctuation ("St" = "State", "&" = "and"); one team is enough when its name is unique among today's teams (college titles often spell the opponent differently); a name both teams share ("Tigers") identifies neither. On the 9:45 list: 17 of 25 matched (was 10). Home's "More live streams" shows only playable unmatched streams
  - Stream list freshness (2026-10-10): the app reads the gist through GitHub's API (about 1 min fresh instead of up to 5, no key, falls back to the plain link), checks every 2 min, Home shows "Stream list updated 9:11 AM (3 min ago)" (the PC's last upload) and a Refresh streams button. Phone Shortcut → ntfy.sh → scripts/phone_trigger.py (Startup folder) runs the sync
  - Tabs are now Home · Scores · Picks · Schedule · Settings (2026-10-09). Home = Today plus stream status, Multi-View button and "More live streams"; OK on a live game with a ▶ stream plays it. Schedule = today and the next 6 days, one line per game, league filter. Fixed: Multi-View button bounced to Today (focus dropped when its button was swapped); Up from a tab's content now lands on that tab, not the nearest bar item
  - Game-time stream sync (2026-10-09): task "FreeStreamingHub game-time sync" runs scripts/game_time_sync.py every 10 min; when a followed team's game starts within 15 min or is live and the list has no live link for it, it runs the normal sync (lock keeps runs from overlapping). Followed teams come from the TV app (it writes /sdcard/Android/data/com.grant.freestreaminghub/files/followed_teams.txt; read over adb, cached in followed_teams_cache.txt). Manual sync: double-click scripts/sync_now.cmd. Dry run: python scripts/game_time_sync.py --check
  - Themes (2026-10-09): Settings → Theme with Default, Stardew Valley (dusk farm with fireflies, pixel headings, chiptune sounds) and Star Wars (twinkling starfield and ringed planet, Orbitron, synth sounds). Looks and sounds only; numbers and sentences stay in a readable font. Fonts are OFL (licenses/); sounds are original, made by scripts/make_theme_sounds.py
  - Settings: Left from the team grid goes back to the menu; Picks: "All" market view; feed scraper runs headless (2026-10-08/09)
  - Hub Sports redesign (2026-10-08, 1216f1c …): top bar Today · Scores · Picks · Watch · Settings. Today = live, top picks, your teams, later today, coming up, finals. Scores = league chips + date strip (yesterday..+6 days), college Top 25/FBS. Picks = betting board (line, lean + reasons, best price per book, chance to win; spread/total/moneyline; strongest lean or by time). Watch = stream-list status, Multi-View, live streams (OK plays), not-up-yet, other streams. Settings = teams, display & sound, about. Fixed: cancelled loads wiped Top picks after opening a game
  - Split (2026-10-08): movies & TV code removed here (TMDB keys dropped from the build); Hub Movies has it (58fb728 in that repo)
  - Betting lines & picks (2026-10-08, 52da87a): Action Network lines (consensus, open, DraftKings/FanDuel/BetMGM/BetRivers; live during games), CBS Sports expert picks (NFL/college), Covers bettor consensus, OddsShark computer projections, prediction-market odds, trends, ESPN predictor. Game page "Lines & picks" + "Experts & trends"; Sports page "Top picks" row; lines on upcoming score cards; Settings switch (on by default). Score bug removed from the full-screen player (kept in Multi-View)
  - Overnight 2026-10-07/08 (d830292, dc5bc0c …):
    - Sports scores now from ESPN's free public API (no key): games go final within seconds (fixes games stuck "live" for hours), refresh every 15 s during games, TV channels per game, WNBA added. TheSportsDB removed
    - Sports page: "Live now" row (all sports) on top, Your teams, then one row per sport (live → later today → finals → future); feed streams matched to games (▶ STREAM tag), leftovers in "More live streams"
    - Game page: live situation (baseball diamond/count/outs/pitcher/batter, football field with ball spot and first-down line), line score, win probability, team stats bars, top performers, scoring plays; Watch live stream / Open app / Follow buttons
    - Display size setting (Settings → Display & playback): Standard (new default) is 86% of the old size; Compact and Large (old size) available
    - Home: the separate LIVE chip is gone; the live count is a badge on the Sports tab
    - Fixed: release build crashed at start-up (R8 rule, 90c0e43)
    - Live score bug (score, inning/quarter, outs or down) in the corner of a stream that matches a game, and in each Multi-View box
    - Home: "Your teams today" row (only on days a followed team plays)
    - Settings → Sports teams: follow/unfollow any team by logo (all 8 leagues; college = FBS only)
    - Sports/game pages only poll while on screen (no background refreshing during a stream)
    - Where to watch folds rent/buy away when a title is included with your service or free
    - Multi-View: pick games that have a ▶ stream; games without one are dimmed
    - Game page: division standings and season series; Search finds teams ("dodgers" → today's game first)
    - Score cards: mini diamond (runners, outs) for live baseball, possession ball for football
    - Unit tests for the ESPN parser, stream matching and broadcast detection (`./gradlew testDebugUnitTest`)
    - Release build re-checked on the emulator at the end of the session (no crashes)
  - Multi-View and live-first streams (2026-10-07, 35bc249): feed entries with a media-file URL (.m3u8/.mpd/.mp4/.ts) are live broadcasts and sort first (rows with a live one come first too); web-page URLs show as dimmed "Upcoming" placeholders (OK re-checks the feed). Sports → Multi-View: pick 2–4 live streams and watch them side by side, 1 big + 2 small, or 2×2; the box you're on is the one you hear (others muted and capped at 720p); OK = full screen, Back = grid/leave. Tested on the emulator with public test streams
  - Live streams on the Sports page (2026-10-07, 6d3f0a2): reads a playlist (extended M3U or "Category | Title | URL" lines) from SPORTS_STREAM_FEED_URL, shows "Live streams · NFL/NBA/…" rows, and plays the .m3u8 full-screen in the app (OK pauses / rejoins live). Tested on the emulator with a public HLS test stream; the rows stay hidden when no feed URL is set
  - Where to watch as a ranked list (2026-10-07): one line per option, best first and matching Play ("✓ Included with Hulu" → free → free with ads → rent/buy cheapest first with prices from the availability API, movies only → other subscriptions); BEST tag; "More options (N)" after 5. Play now prefers your own service over a free one
  - Rolled back to the 9am state (2026-10-07, 09645f7): Grant's call. Today's Sandbox Mode, player load errors, Jellyfin client and WebDAV drive were reverted; they stay in git history (1f87fa5..facfb73) if wanted later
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
  - Hub Sports: moving along the top bar switches tabs; Back goes content -> bar -> Today -> exit. Does that feel right on the remote?
  - Betting: Top picks row and a game's Lines & picks; do the picks feel useful? During a live game, do the lines move?
  - Display size: is Standard (new default, 86%) right on the TV? Settings → Display & playback → Display size (Compact / Standard / Large = old size)
  - During a live game: Sports page "Live now" row, scores updating within ~15 s, game page diamond/field matching the broadcast, game marked Final right after it ends
  - Install the release build (`./gradlew installRelease` with ANDROID_SERIAL set to the TV)
  - The new "hub" banner in the Google TV apps row; pin it to the front if you like
  - Play opens your installed apps (Netflix, Hulu, ...); Continue returns there
  - A classic film: controls, captions, smoothness on the real TV
  - Sports: opening a game's app (ESPN, YouTube TV, ...); scores updating during a live game; follow a team
  - UI sounds: volume/feel on the TV speakers (Settings → Playback & sounds to turn off)
  - Settings → My services → Detect from this TV (services were reset by the earlier reinstall)
  - Multi-View with 4 streams: do all 4 play smoothly (the TV has a limited number of video decoders)? Does sound switch cleanly as you move? Do boxes stay full-size when a stream changes quality (the emulator drew one box small after a quality drop)?
- **Optional keys (app works without them):**
  - STREAMING_API_KEY (+ STREAMING_API_SOURCE=rapidapi if from RapidAPI) for exact movie/episode Play links
  - SPORTS_STREAM_FEED_URL: playlist URL for the Live streams rows (must be https://; Android blocks plain http)
- **Open issues:**
  - After an upload the TV sees the new list within about 2-3 min (API cache 1 min + 2-min checks), or right away with Refresh streams. GitHub allows 60 unauthenticated API reads/hour per home connection; past that the app falls back to the plain link (up to 5 min stale)
  - Pick sources are public web pages (CBS, Covers); if a site changes its layout, that source disappears until its parser is updated (BettingParserTest shows which). Action Network's public-betting % is paywalled, so bettor % comes from Covers contest players. NBA picks are thin in preseason
  - The feed's live MLB stream answered HTTP 403 (its server refused the request) in Multi-View on 2026-10-07; the single-stream player makes the same request, so it likely fails there too (not tested)
  - Continue watching for streaming apps can't know exact minutes (those apps keep progress privately); it remembers service + episode
  - Classic posters for progress saved before 2026-10-06 show film stills (re-watching fixes them)
  - ESPN's API is public but undocumented; if a field changes, that part of the game page just disappears (parsing is defensive)
  - Live game situations (diamond/field) were tested with sample data on the emulator; check them during a real live game
  - Prime Video lands on its profile picker (no deep link on TV); Peacock deep link untested
  - Emulator clock drifts after the PC sleeps, which breaks HTTPS ("Chain validation failed"); restart the emulator
  - Claude's Bash commands can't name the token file (settings.json protection rules); pre-commit secret check lists staged files
  - Kotlin 2.2.10 caps library versions (Coil 3.3.0, serialization 1.9.0)
  - .idea/deploymentTargetSelector.xml intentionally uncommitted
