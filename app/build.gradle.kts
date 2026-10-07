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
val tmdbReadToken: String = localProps.getProperty("TMDB_READ_TOKEN", "").trim()
// Optional: Streaming Availability API key for exact Play links (Phase 5). Without it, Play opens the app.
val streamingApiKey: String = localProps.getProperty("STREAMING_API_KEY", "").trim()
// "direct" = key from developers.movieofthenight.com; "rapidapi" = key from rapidapi.com.
val streamingApiSource: String = localProps.getProperty("STREAMING_API_SOURCE", "direct").trim()
// Optional: personal TheSportsDB key. Blank = TheSportsDB's public free key (Sports.kt).
val sportsDbKey: String = localProps.getProperty("SPORTSDB_KEY", "").trim()
// Developer Sandbox Mode: the one host that gets the client headers (not a secret).
// From local.properties, or -PSANDBOX_HOST=... on the Gradle command line. Blank = headers go nowhere.
val sandboxHost: String = (localProps.getProperty("SANDBOX_HOST") ?: providers.gradleProperty("SANDBOX_HOST").orNull ?: "").trim()

android {
    namespace = "com.grant.freestreaminghub"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.grant.freestreaminghub"
        minSdk = 28
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        // Generates BuildConfig.TMDB_READ_TOKEN at build time.
        // The generated file lives under app/build/, which is git-ignored.
        buildConfigField("String", "TMDB_READ_TOKEN", "\"$tmdbReadToken\"")
        buildConfigField("String", "STREAMING_API_KEY", "\"$streamingApiKey\"")
        buildConfigField("String", "STREAMING_API_SOURCE", "\"$streamingApiSource\"")
        buildConfigField("String", "SANDBOX_HOST", "\"$sandboxHost\"")
        buildConfigField("String", "SPORTSDB_KEY", "\"$sportsDbKey\"")
    }

    buildTypes {
        release {
            // Personal app, never published: sign release builds with the debug key so the
            // optimized build installs on the emulator/TV without a separate release keystore.
            signingConfig = signingConfigs.getByName("debug")
            optimization {
                enable = true
                packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**")
            }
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
    implementation(libs.androidx.media3.datasource.okhttp)
    implementation(libs.androidx.media3.exoplayer.hls)
    implementation(libs.retrofit)
    implementation(libs.retrofit.converter.kotlinx.serialization)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    testImplementation(libs.junit)
    testImplementation(libs.okhttp.mockwebserver)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}