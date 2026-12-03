package com.fahriadison.astral.core.model

import androidx.compose.runtime.Immutable
import java.util.Locale

enum class TrackSource {
    LOCAL,
    ONLINE,
}

@Immutable
data class AudioSpec(
    val codec: String,
    val bitDepth: Int? = null,
    val sampleRateHz: Int? = null,
    val bitrateKbps: Int? = null,
    val channelCount: Int? = null,
) {
    fun formatTelemetryLabel(): String {
        val parts = buildList {
            if (codec.isNotBlank()) {
                add(codec.uppercase(Locale.US))
            }
            if (bitDepth != null && bitDepth > 0) {
                add("${bitDepth}-BIT")
            }
            if (sampleRateHz != null && sampleRateHz > 0) {
                val khz = if (sampleRateHz % 1000 == 0) {
                    "${sampleRateHz / 1000}KHZ"
                } else {
                    String.format(Locale.US, "%.1fKHZ", sampleRateHz / 1000.0)
                }
                add(khz)
            }
            if (bitrateKbps != null && bitrateKbps > 0) {
                add("$bitrateKbps KBPS")
            }
        }
        return parts.joinToString(" · ")
    }
}

@Immutable
data class Track(
    val id: String,
    val sourceId: String,
    val uri: String,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: String,
    val durationMs: Long,
    val folderPath: String,
    val trackNumber: Int = 0,
    val dateAddedEpochSec: Long = 0L,
    val dateModifiedSec: Long = 0L,
    val sizeBytes: Long = 0L,
    val mimeType: String = "",
    val artworkUri: String? = null,
    val isFavorite: Boolean = false,
    val audioSpec: AudioSpec? = null,
    val source: TrackSource = TrackSource.LOCAL,
    val artistBrowseId: String? = null,
    val albumBrowseId: String? = null,
    val isVideo: Boolean = false,
    val replayGainTrackDb: Float? = null,
    val replayGainTrackPeak: Float? = null,
    val replayGainAlbumDb: Float? = null,
) {
    val isOnline: Boolean
        get() = source == TrackSource.ONLINE || uri.startsWith("astral://", ignoreCase = true)

    val isYouTubeMusic: Boolean
        get() = sourceId == "online:ytmusic" || uri.startsWith("astral://ytmusic/", ignoreCase = true)

    fun formattedDuration(): String {
        val totalSeconds = (durationMs / 1000L).coerceAtLeast(0L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }
}
