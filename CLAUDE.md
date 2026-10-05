# Free Streaming Hub: instructions for Claude

A personal Android TV app for Grant's TCL Google TV that brings free, legal content into one interface with one search. It's a learning project.

The full plan, phases, and current Status are in the plan file:
@tv-app-plan.md

Read the Status section before starting any work, and update it at the end of every session.

## About Grant
- Beginner at Android, Kotlin, and Compose. Has a CS degree and a security background, but no mobile dev experience. On Windows.
- Explain the "why" briefly for each change (a few sentences, not essays), especially new libraries, Android concepts, and Compose patterns.
- When something fails, read the actual error output before changing code. Don't guess.

## Hard rules
1. **Never read, print, log, or display the TMDB token.**
   - It lives in `local.properties` as `TMDB_READ_TOKEN` and reaches code only via `BuildConfig.TMDB_READ_TOKEN`.
   - Do not open `local.properties`, generated `BuildConfig` files, or anything under `app/build/`.
   - Do not run commands that would print them (`cat`, `type`, `Get-Content`, `grep`, `findstr`, etc.).
   - Never add logging (including OkHttp's logging interceptor at HEADERS/BODY level) that could output the `Authorization` header.
   - To verify the token loaded, show only safe facts: loaded true/false, length.
   - If you need to know whether the line exists, ask Grant.
2. **The token goes in an `Authorization: Bearer` header** added by an OkHttp interceptor. Never in a URL or query parameter.
3. **Legal sources only:** TMDB metadata, deep links into free official apps, and public-domain Internet Archive films. No scraping, add-ons, or unofficial streams.
4. **Never commit secrets.** Before every commit, check that `local.properties` is not staged.
5. **Keep minSdk = 28.** The TV is Android TV OS 14 (API 34).

## Stack (keep consistent)
- Kotlin, Jetpack Compose for TV (`androidx.tv.material3`), ViewModel, Navigation Compose
- Retrofit + OkHttp + kotlinx.serialization for TMDB; Coil for images
- Media3/ExoPlayer for in-app playback (Phase 4)
- Add every dependency and plugin through `gradle/libs.versions.toml`. Use current stable versions. They must be compatible with the project's AGP/Kotlin versions; the kotlinx.serialization plugin version must match the Kotlin version.
- If a clearly better choice exists for a beginner, explain it and ask before switching.

## Project facts
- Path: `C:\Dev\projects\FreeStreamingHub`. Package: `com.grant.freestreaminghub`.
- AGP 9 template: Kotlin support is built in. There is no `kotlin.android` plugin, so don't add one.
- `compileSdk`/`targetSdk` 37, `minSdk` 28. Kotlin DSL build files with a version catalog.
- tv-material components often need `@OptIn(ExperimentalTvMaterial3Api::class)`.
- Dev data lives under `C:\Dev`:
  - SDK: `C:\Dev\Android\Sdk`
  - Gradle home: `GRADLE_USER_HOME=C:\Dev\gradle`
  - ADB keys: `ANDROID_USER_HOME=C:\Dev\android-user`
  - Don't create or use Android/Gradle folders under the user profile.
- adb: `C:\Dev\Android\Sdk\platform-tools\adb.exe`. The TV is at `192.168.1.66` over wireless debugging.
  - The connect port changes after TV restarts. If `adb devices` shows nothing, ask Grant for the current IP:port shown on the TV, then run `adb connect`.
- If the Gradle wrapper can't find Java, use Android Studio's bundled JDK (`jbr` folder inside the Android Studio install). Confirm the path exists rather than assuming it.

## How to work
- Work in small steps. After each step:
  - build with the Gradle wrapper (`assembleDebug`)
  - install on the TV (`installDebug`) and launch the app
- Verify what's on screen with an adb screenshot (`adb exec-out screencap -p`, saved to a file outside `app/build/`, then view it). If you can't verify something yourself (D-pad feel, focus behavior), tell Grant exactly what to check on the TV and wait for his answer.
- Write complete, working files. Don't leave TODO stubs in code that's supposed to run.
- After each verified step:
  - commit with a clear message (`Phase 2.N: ...`) and push
  - give Grant a 2–4 line summary: what changed, why, and what he should see on the TV
- Remove temporary debug screens (like the token-check screen) once they're no longer needed.
- Ask before deleting files, changing SDK levels, or upgrading Gradle/AGP.

## End of session
Update the **Status** section of `tv-app-plan.md` with:
- current phase and step
- what was completed
- the next step
- open issues

Then commit it.
