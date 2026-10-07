package com.grant.freestreaminghub.data

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.Locale

enum class DriveItemKind { Folder, Video, File }

/** A tile in the Drive grid. [url] is a folder to open or a file to stream; it never carries credentials. */
data class DriveItem(
    val name: String,
    val url: String,
    val kind: DriveItemKind,
    val sizeBytes: Long?,
) {
    /** "MKV", "MP4", ... for the tile's label; empty when the name has no extension. */
    val extension: String get() = name.substringAfterLast('.', "").uppercase(Locale.US)
    val sizeLabel: String? get() = sizeBytes?.let(::formatFileSize)
}

/** Turns WebDAV listings into Drive grid items: folders first, then files, each A to Z. */
class WebDavRepository(private val client: WebDavClient) {

    val rootUrl: String get() = client.rootUrl.toString()

    /** The items in [folderUrl] (null = the top folder). Hidden files (".DS_Store", ...) are left out. */
    suspend fun folder(folderUrl: String? = null): Result<List<DriveItem>> {
        val url = if (folderUrl == null) client.rootUrl else folderUrl.toHttpUrlOrNull()
            ?: return Result.failure(IllegalArgumentException("Not a valid folder address."))
        return client.list(url).map { entries ->
            entries
                .filterNot { it.name.startsWith(".") }
                .map { it.toDriveItem() }
                .sortedWith(compareBy<DriveItem> { it.kind != DriveItemKind.Folder }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name })
        }
    }

    private fun WebDavEntry.toDriveItem() = DriveItem(
        name = name,
        url = url.toString(),
        kind = when {
            isFolder -> DriveItemKind.Folder
            VideoFiles.isVideo(name, contentType) -> DriveItemKind.Video
            else -> DriveItemKind.File
        },
        sizeBytes = size,
    )
}

/** Which files the player can open. Media3 reads these containers without extra extensions. */
object VideoFiles {
    val extensions = setOf("mp4", "m4v", "mkv", "webm", "mov", "ts", "m2ts", "avi", "m3u8")

    fun isVideo(name: String, contentType: String? = null): Boolean =
        name.substringAfterLast('.', "").lowercase(Locale.US) in extensions ||
            contentType?.startsWith("video/", ignoreCase = true) == true
}

/** 1,536 → "1.5 KB"; 4,700,000,000 → "4.4 GB". Binary units, which is what file managers show. */
fun formatFileSize(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val units = listOf("KB", "MB", "GB", "TB")
    var value = bytes / 1024.0
    var unit = 0
    while (value >= 1024 && unit < units.lastIndex) {
        value /= 1024
        unit++
    }
    return if (value < 10) String.format(Locale.US, "%.1f %s", value, units[unit])
    else String.format(Locale.US, "%.0f %s", value, units[unit])
}
