package com.grant.freestreaminghub.data

import com.grant.freestreaminghub.BuildConfig
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request

/** The newest version on offer: sportslive_update.json in the same gist as the stream list. */
@Serializable
data class UpdateInfo(val versionCode: Int, val versionName: String, val apk: String, val notes: String = "")

/**
 * Updates inside the app, for people who got it with Downloader (no Play Store): checks a small
 * JSON file next to the stream list (scripts/publish_update.py writes it), and when there's a
 * newer version, downloads it and hands it to Android's installer (AppInstaller). Android asks
 * once to confirm, and only installs it if it's signed with the same key as the app already on
 * the TV, so nobody else can push an "update".
 */
object Updates {
    sealed interface State {
        data object Idle : State
        data class Available(val info: UpdateInfo) : State
        data class Downloading(val info: UpdateInfo, val percent: Int) : State
        /** Android needs "install unknown apps" turned on for Sports LIVE first. */
        data class NeedsPermission(val info: UpdateInfo) : State
        /** Handed to Android's installer; its confirm screen is up. */
        data class Installing(val info: UpdateInfo) : State
        data class Failed(val info: UpdateInfo, val message: String) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state

    /** The version you said "Later" to this run; the prompt stays away until the next start. */
    val dismissed = MutableStateFlow<Int?>(null)

    /** When the last check ran and whether it reached the file ("Up to date" vs "couldn't check"). */
    @Volatile var lastCheckOk: Boolean? = null
        private set

    private val client by lazy {
        OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()
    }
    private val json = Json { ignoreUnknownKeys = true }

    /** https://gist.githubusercontent.com/<user>/<id>/raw/sportslive_update.json, from the stream list's link. */
    internal fun infoUrl(feedUrl: String): String? {
        val parts = feedUrl.substringBefore('?').trimEnd('/').split('/')
        if (parts.size < 7 || !parts[2].contains("gist.githubusercontent.com") || parts[5] != "raw") return null
        return "https://gist.githubusercontent.com/${parts[3]}/${parts[4]}/raw/$FILE"
    }

    const val FILE = "sportslive_update.json"

    /** Looks for a newer version (quietly does nothing where updates aren't possible). */
    suspend fun check() = withContext(Dispatchers.IO) {
        if (!AppInstaller.supported) return@withContext
        val url = infoUrl(BuildConfig.SPORTS_STREAM_FEED_URL) ?: return@withContext
        val info = runCatching {
            client.newCall(Request.Builder().url(url).header("Cache-Control", "no-cache").build()).execute().use { r ->
                if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                json.decodeFromString(UpdateInfo.serializer(), r.body.string())
            }
        }.getOrNull()
        lastCheckOk = info != null
        if (info == null) return@withContext
        val busy = _state.value.let { it is State.Downloading || it is State.Installing }
        if (!busy) _state.value = if (info.versionCode > AppInstaller.versionCode) State.Available(info) else State.Idle
    }

    /** Downloads [info]'s app file and starts Android's installer. */
    suspend fun install(info: UpdateInfo) = withContext(Dispatchers.IO) {
        if (!AppInstaller.canInstall()) {
            _state.value = State.NeedsPermission(info)
            AppInstaller.openPermissionSettings()
            return@withContext
        }
        _state.value = State.Downloading(info, 0)
        try {
            val file = AppInstaller.downloadFile()
            client.newCall(Request.Builder().url(info.apk).build()).execute().use { r ->
                if (!r.isSuccessful) throw IOException("download failed (HTTP ${r.code})")
                val total = r.body.contentLength()
                r.body.byteStream().use { input ->
                    file.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        var done = 0L
                        var lastPct = -1
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            done += n
                            val pct = if (total > 0) (done * 100 / total).toInt() else 0
                            if (pct != lastPct) { lastPct = pct; _state.value = State.Downloading(info, pct) }
                        }
                    }
                }
            }
            checkDownloaded(file, info)
            _state.value = State.Installing(info)
            AppInstaller.install(file)
        } catch (e: Exception) {
            _state.value = State.Failed(info, e.message ?: "something went wrong")
        }
    }

    /** It must really be Sports LIVE and the version promised (else it's a bad download). */
    private fun checkDownloaded(file: File, info: UpdateInfo) {
        val code = AppInstaller.archiveVersionCode(file) ?: throw IOException("the download isn't a working app file")
        if (code < info.versionCode) throw IOException("the download is an older version")
    }

    /** The installer said no (cancelled, or a different signing key). */
    fun installFailed(message: String) {
        val info = when (val s = _state.value) {
            is State.Installing -> s.info
            is State.Downloading -> s.info
            else -> return
        }
        _state.value = State.Failed(info, message)
    }

    /** Back from the "install unknown apps" screen: try again if it's on now. */
    fun retryAfterPermission(): UpdateInfo? = (_state.value as? State.NeedsPermission)?.info?.takeIf { AppInstaller.canInstall() }

    fun later(info: UpdateInfo) {
        dismissed.value = info.versionCode
        _state.value = State.Available(info)
    }
}
