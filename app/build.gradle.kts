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
// Optional: self-hosted Jellyfin server. MEDIA_SERVER_HOST is its address, e.g. http://192.168.1.50:8096,
// https://jellyfin.example.com, or a bare host/IP (= http on Jellyfin's port 8096). Blank = no media server.
val mediaServerHost: String = localProps.getProperty("MEDIA_SERVER_HOST", "").trim()
// Its access token (Jellyfin Dashboard → API Keys, or a user's token). Sent only to MEDIA_SERVER_HOST.
val mediaServerToken: String = localProps.getProperty("MEDIA_SERVER_TOKEN", "").trim()
// Optional: the Jellyfin user whose library/played state to use. Needed with a Dashboard API key
// (which isn't tied to a user); leave blank with a user's own token.
val mediaServerUserId: String = localProps.getProperty("MEDIA_SERVER_USER_ID", "").trim()

// Optional: a WebDAV drive (NAS, Nextcloud, rclone serve webdav, ...). WEBDAV_SERVER_URL is the folder to
// open first, e.g. https://cloud.example.com/remote.php/dav/files/grant/Movies/. Blank = no drive.
// WEBDAV_USERNAME/WEBDAV_PASSWORD are sent as Basic auth, only to that host.
val webDavServerUrl: String = localProps.getProperty("WEBDAV_SERVER_URL", "").trim()
val webDavUsername: String = localProps.getProperty("WEBDAV_USERNAME", "").trim()
val webDavPassword: String = localProps.getProperty("WEBDAV_PASSWORD", "")

/** Escapes a value for a BuildConfig string literal, so a password with " or \ doesn't break the build. */
fun String.escapeForBuildConfig(): String = replace("\\", "\\\\").replace("\"", "\\\"").replace("$", "\\$")

// Android 9+ blocks plain http:// by default. If a server is http://, allow it for that one host only.
// (Bare hosts count as http.) The host must look like a host name or IPv4 address to be written into the XML.
fun cleartextHostOf(address: String): String? = address
    .takeUnless { it.isBlank() || it.startsWith("https://", ignoreCase = true) }
    ?.substringAfter("://")?.substringBefore('/')?.substringBefore(':')
    ?.takeIf { Regex("^[A-Za-z0-9.-]+$").matches(it) }
val cleartextHostList: List<String> =
    listOfNotNull(cleartextHostOf(mediaServerHost), cleartextHostOf(webDavServerUrl)).distinct()

/** Writes res/xml/network_security_config.xml: cleartext allowed only for [cleartextHosts] (none if empty). */
abstract class NetworkSecurityConfigTask : DefaultTask() {
    @get:Input abstract val cleartextHosts: ListProperty<String>
    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    @TaskAction
    fun generate() {
        val hosts = cleartextHosts.get()
        val domainConfig = if (hosts.isEmpty()) "" else buildString {
            append("    <domain-config cleartextTrafficPermitted=\"true\">\n")
            hosts.forEach { append("        <domain includeSubdomains=\"false\">$it</domain>\n") }
            append("    </domain-config>\n")
        }
        val file = outputDir.file("xml/network_security_config.xml").get().asFile
        file.parentFile.mkdirs()
        file.writeText("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<network-security-config>\n$domainConfig</network-security-config>\n")
    }
}

val networkSecurityConfig = tasks.register<NetworkSecurityConfigTask>("generateNetworkSecurityConfig") {
    cleartextHosts.set(cleartextHostList)
    outputDir.set(layout.buildDirectory.dir("generated/networkSecurityConfig"))
}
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
        buildConfigField("String", "MEDIA_SERVER_HOST", "\"$mediaServerHost\"")
        buildConfigField("String", "MEDIA_SERVER_TOKEN", "\"$mediaServerToken\"")
        buildConfigField("String", "MEDIA_SERVER_USER_ID", "\"$mediaServerUserId\"")
        buildConfigField("String", "SPORTSDB_KEY", "\"$sportsDbKey\"")
        buildConfigField("String", "WEBDAV_SERVER_URL", "\"${webDavServerUrl.escapeForBuildConfig()}\"")
        buildConfigField("String", "WEBDAV_USERNAME", "\"${webDavUsername.escapeForBuildConfig()}\"")
        buildConfigField("String", "WEBDAV_PASSWORD", "\"${webDavPassword.escapeForBuildConfig()}\"")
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

// Adds the generated network_security_config.xml to every build variant's resources.
androidComponents {
    onVariants { variant ->
        variant.sources.res?.addGeneratedSourceDirectory(networkSecurityConfig, NetworkSecurityConfigTask::outputDir)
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