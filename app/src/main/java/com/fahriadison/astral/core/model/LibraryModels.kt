package com.fahriadison.astral.core.model

import androidx.compose.runtime.Immutable

@Immutable
data class Playlist(
    val id: Long,
    val name: String,
    val trackCount: Int,
    val createdAtEpochMs: Long,
)

@Immutable
data class PlayHistoryEntry(
    val trackId: String,
    val playedAtEpochMs: Long,
    val playCount: Int,
)

@Immutable
data class FolderNode(
    val path: String,
    val name: String,
    val directTrackCount: Int,
    val totalTrackCount: Int,
    val childFolders: List<FolderNode>,
)

@Immutable
data class ScanSummary(
    val totalTracks: Int,
    val addedCount: Int,
    val updatedCount: Int,
    val removedCount: Int,
    val durationMs: Long,
)

@Immutable
data class AlbumSummary(
    val albumId: String,
    val name: String,
    val artist: String,
    val artworkUri: String?,
    val tracks: List<Track>,
    val totalDurationMs: Long,
)

@Immutable
data class ArtistSummary(
    val name: String,
    val albumCount: Int,
    val artworkUri: String?,
    val tracks: List<Track>,
    val albums: List<AlbumSummary>,
)

@Immutable
data class LyricWordSpan(
    val startTimeMs: Long,
    val endTimeMs: Long,
    val text: String,
)

@Immutable
data class LyricLine(
    val timeMs: Long,
    val text: String,
    val words: List<LyricWordSpan> = emptyList(),
)

@Immutable
data class SearchResults(
    val tracks: List<Track> = emptyList(),
    val albums: List<AlbumSummary> = emptyList(),
    val artists: List<ArtistSummary> = emptyList(),
) {
    val isEmpty: Boolean
        get() = tracks.isEmpty() && albums.isEmpty() && artists.isEmpty()
}

enum class LibraryTab(val label: String) {
    TRACKS("Tracks"),
    ALBUMS("Albums"),
    ARTISTS("Artists"),
    PLAYLISTS("Playlists"),
}

enum class TrackSortOrder(val label: String) {
    DATE_ADDED_DESC("Terbaru di-download"),
    TITLE_ASC("Abjad (A-Z)"),
    ARTIST_ASC("Artist"),
    DURATION_DESC("Duration"),
}

enum class AlbumSortOrder(val label: String) {
    TITLE_ASC("Abjad (A-Z)"),
    ARTIST_ASC("Artist"),
    TRACK_COUNT_DESC("Most Tracks"),
}

enum class ArtistSortOrder(val label: String) {
    NAME_ASC("Abjad (A-Z)"),
    TRACK_COUNT_DESC("Most Tracks"),
}

enum class AstralVisualStyle(val label: String) {
    LIQUID_GLASS("Liquid Glass"),
    SOLID("Obsidian Solid"),
}

enum class AstralFontScale(
    val label: String,
    val scale: Float,
) {
    SMALL("Kecil", 0.85f),
    MEDIUM("Sedang", 1.0f),
    LARGE("Besar", 1.15f),
}
