package com.fahriadison.astral.core.model

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

enum class StreamAudioQuality(
    val label: String,
    val maxKbps: Int,
    val detail: String,
) {
    HIGH("High", Int.MAX_VALUE, "Kualitas terbaik (Opus/M4A ~128-256 kbps)"),
    MEDIUM("Medium", 145, "Seimbang (~128 kbps Opus/M4A)"),
    LOW("Low", 72, "Hemat kuota (~48-64 kbps)"),
}

enum class YtSearchFilter(
    val label: String,
    val params: String?,
) {
    ALL("Semua", null),
    SONGS("Lagu", "EgWKAQIIAWoKEAkQChAFEAMQBA=="),
    VIDEOS("Video", "EgWKAQIQAWoKEAkQChAFEAMQBA=="),
    ALBUMS("Album", "EgWKAQIYAWoKEAkQChAFEAMQBA=="),
    ARTISTS("Artis", "EgWKAQIgAWoKEAkQChAFEAMQBA=="),
    PLAYLISTS("Playlist", "EgWKAQIoAWoKEAkQChAFEAMQBA=="),
}

enum class YtBrowseKind {
    ALBUM,
    ARTIST,
    PLAYLIST,
    RADIO,
    TRACK,
    OTHER,
}

@Immutable
data class YtShelfItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val artworkUrl: String?,
    val videoId: String?,
    val browseId: String?,
    val playlistId: String? = null,
    val kind: YtBrowseKind,
    val durationMs: Long = 0L,
    val artistBrowseId: String? = null,
    val albumBrowseId: String? = null,
    val isVideo: Boolean = false,
)

@Immutable
data class YtHomeShelf(
    val title: String,
    val subtitle: String = "",
    val items: List<YtShelfItem>,
    val isListLayout: Boolean = false,
)

@Immutable
data class YtBrowseDetail(
    val browseId: String,
    val title: String,
    val subtitle: String,
    val artworkUrl: String?,
    val kind: YtBrowseKind,
    val description: String? = null,
    val subscriberCountText: String? = null,
    val radioPlaylistId: String? = null,
    val radioVideoId: String? = null,
    val tracks: List<Track> = emptyList(),
    val shelves: List<YtHomeShelf> = emptyList(),
    val continuationToken: String? = null,
)

@Immutable
data class YtSearchPage(
    val tracks: List<Track> = emptyList(),
    val videos: List<Track> = emptyList(),
    val albums: List<YtShelfItem> = emptyList(),
    val artists: List<YtShelfItem> = emptyList(),
    val playlists: List<YtShelfItem> = emptyList(),
    val continuationToken: String? = null,
) {
    val isEmpty: Boolean
        get() = tracks.isEmpty() &&
            videos.isEmpty() &&
            albums.isEmpty() &&
            artists.isEmpty() &&
            playlists.isEmpty()
}

@Serializable
data class YtResolvedStream(
    val url: String,
    val headers: Map<String, String>,
    val codec: String,
    val bitrateKbps: Int?,
    val sampleRateHz: Int?,
    val channelCount: Int?,
    val mimeType: String,
    val clientProfile: String,
    val durationMs: Long = 0L,
    val expiresAtMs: Long = 0L,
)
