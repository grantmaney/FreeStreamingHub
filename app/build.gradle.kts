import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// Read secrets from local.properties (git-ignored, never committed).
// trim() guards against stray spaces at the end of the pasted token.
val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
// URL of the live-stream playlist (the gist the feed sync publishes to).
// Treated like a key: it can carry an access token, so it's never logged. Escaped for the Java string.
val sportsStreamFeedUrl: String = localProps.getProperty("SPORTS_STREAM_FEED_URL", "").trim()
    .replace("\\", "\\\\").replace("\"", "\\\"")
// The stream site the app reads game links from (data/StreamSite.kt; the laptop's scraper read
// the same property). Treated like a key: never logged or shown.
val sportsFeedSource: String = localProps.getProperty("SPORTS_FEED_SOURCE_4", "").trim()
    .replace("\\", "\\\\").replace("\"", "\\\"")

android {
    namespace = "com.grant.freestreaminghub"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.grant.freestreaminghub"
        minSdk = 28
        targetSdk = 37
        // Raise versionCode with every build that goes on a TV: Google TV's home screen caches an
        // app's name and banner per versionCode, so the rename to Box Seat never showed (2026-12-03).
        versionCode = 7
        versionName = "1.4.2"

        // Generates BuildConfig.SPORTS_STREAM_FEED_URL at build time.
        // The generated file lives under app/build/, which is git-ignored.
        buildConfigField("String", "SPORTS_STREAM_FEED_URL", "\"$sportsStreamFeedUrl\"")
        buildConfigField("String", "SPORTS_FEED_SOURCE", "\"$sportsFeedSource\"")
    }

    // The app's permanent signing key (2026-12-03), outside the repo in C:\Dev\keys with its
    // password in a file next to it (never printed). Every update must be signed with it, or
    // phones and TVs refuse to install it over the old one: back the folder up. Machines without
    // it sign release builds with the debug key instead (fine for testing, not for sharing).
    val releaseKey = file("C:/Dev/keys/sportslive-release.jks")
    val releasePass = file("C:/Dev/keys/sportslive-release.pass")
    signingConfigs {
        if (releaseKey.exists() && releasePass.exists()) {
            create("release") {
                storeFile = releaseKey
                storePassword = releasePass.readText().trim()
                keyAlias = "sportslive"
                keyPassword = releasePass.readText().trim()
            }
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
            optimization {
                enable = true
                packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**")
            }
            proguardFiles("proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true   // Off by default in new projects; needed for BuildConfig fields
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.tv.material)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.ui)
    implementation(libs.androidx.media3.exoplayer.hls)   // HLS (.m3u8) live streams
    implementation(libs.litert)   // on-device models for commercial-break detection
    implementation(libs.androidx.media3.datasource.okhttp)   // stream downloads over OkHttp (reused connections, HTTP/2)
    implementation(libs.retrofit)
    implementation(libs.retrofit.converter.kotlinx.serialization)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}