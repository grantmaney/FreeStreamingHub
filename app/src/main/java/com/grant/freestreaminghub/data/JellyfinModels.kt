package com.grant.freestreaminghub.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// ---- Network models: Jellyfin's JSON (PascalCase field names) ----

/** Response of GET /Items. */
@Serializable
data class JellyfinItemsResponse(
    @SerialName("Items") val items: List<JellyfinItem> = emptyList(),
    @SerialName("TotalRecordCount") val totalRecordCount: Int = 0,
)

/** One library item. Jellyfin sends many more fields; ignoreUnknownKeys skips them. */
@Serializable
data class JellyfinItem(
    @SerialName("Id") val id: String,
    @SerialName("Name") val name: String = "",
    @SerialName("Type") val type: String = "",
    @SerialName("ProductionYear") val productionYear: Int? = null,
    @SerialName("Overview") val overview: String? = null,
    /** Length in ticks (1 tick = 100 ns, so 10,000 ticks = 1 ms). */
    @SerialName("RunTimeTicks") val runTimeTicks: Long? = null,
    @SerialName("CommunityRating") val communityRating: Double? = null,
    /** Image type ("Primary" = poster) to a cache tag used in image URLs. */
    @SerialName("ImageTags") val imageTags: Map<String, String> = emptyMap(),
    @SerialName("UserData") val userData: JellyfinUserData? = null,
)

/** The user's state for an item (only present when the request is tied to a user). */
@Serializable
data class JellyfinUserData(
    @SerialName("Played") val played: Boolean = false,
    @SerialName("PlaybackPositionTicks") val playbackPositionTicks: Long = 0,
)

// ---- Clean model for the UI ----

enum class MediaKind { Movie, Series, Episode, Other }

/** A server item ready for the UI. Only [isPlayable] items have a stream; a Series opens its episodes. */
data class MediaItemDto(
    val id: String,
    val title: String,
    val kind: MediaKind,
    val year: Int?,
    val overview: String,
    val runtimeMinutes: Int?,
    val rating: Double?,
    /** Poster image URL (Jellyfin serves images without a token), or null if the item has none. */
    val posterUrl: String?,
    val played: Boolean,
    /** Where the user stopped, for resume; 0 if not started. */
    val resumePositionMs: Long,
) {
    val isPlayable: Boolean get() = kind == MediaKind.Movie || kind == MediaKind.Episode
}
