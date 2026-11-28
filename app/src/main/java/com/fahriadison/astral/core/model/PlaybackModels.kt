package com.fahriadison.astral.core.model

import androidx.compose.runtime.Immutable

enum class RepeatMode(val label: String) {
    OFF("Repeat Off"),
    ALL("Repeat All"),
    ONE("Repeat One");

    fun next(): RepeatMode {
        return when (this) {
            OFF -> ALL
            ALL -> ONE
            ONE -> OFF
        }
    }
}

enum class QueueTier(val label: String) {
    USER_QUEUE("Antrean Anda"),
    CONTEXT("Berikutnya"),
    AUTOPLAY("Autoplay / Radio"),
}

@Immutable
data class QueueEntry(
    val entryId: String,
    val track: Track,
    val tier: QueueTier = QueueTier.CONTEXT,
)

@Immutable
data class PlaybackState(
    val queue: List<QueueEntry> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val isShuffled: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val playbackSpeed: Float = 1.0f,
    val preservePitch: Boolean = true,
    val skipSilenceEnabled: Boolean = false,
    val sourceLabel: String = "LIBRARY",
    val activeAudioSpec: AudioSpec? = null,
    val waveformAmplitudes: FloatArray = FloatArray(0),
    val isWaveformLoading: Boolean = false,
    val lyricsLines: List<LyricLine> = emptyList(),
    val dynamicAccentArgb: Int? = null,
    val playbackError: String? = null,
) {
    val currentEntry: QueueEntry?
        get() = queue.getOrNull(currentIndex)

    val currentTrack: Track?
        get() = currentEntry?.track

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PlaybackState) return false
        return queue == other.queue &&
            currentIndex == other.currentIndex &&
            isPlaying == other.isPlaying &&
            isBuffering == other.isBuffering &&
            positionMs == other.positionMs &&
            durationMs == other.durationMs &&
            isShuffled == other.isShuffled &&
            repeatMode == other.repeatMode &&
            playbackSpeed == other.playbackSpeed &&
            preservePitch == other.preservePitch &&
            skipSilenceEnabled == other.skipSilenceEnabled &&
            sourceLabel == other.sourceLabel &&
            activeAudioSpec == other.activeAudioSpec &&
            waveformAmplitudes.contentEquals(other.waveformAmplitudes) &&
            isWaveformLoading == other.isWaveformLoading &&
            lyricsLines == other.lyricsLines &&
            dynamicAccentArgb == other.dynamicAccentArgb &&
            playbackError == other.playbackError
    }

    override fun hashCode(): Int {
        var result = queue.hashCode()
        result = 31 * result + currentIndex
        result = 31 * result + isPlaying.hashCode()
        result = 31 * result + isBuffering.hashCode()
        result = 31 * result + positionMs.hashCode()
        result = 31 * result + durationMs.hashCode()
        result = 31 * result + isShuffled.hashCode()
        result = 31 * result + repeatMode.hashCode()
        result = 31 * result + playbackSpeed.hashCode()
        result = 31 * result + preservePitch.hashCode()
        result = 31 * result + skipSilenceEnabled.hashCode()
        result = 31 * result + sourceLabel.hashCode()
        result = 31 * result + (activeAudioSpec?.hashCode() ?: 0)
        result = 31 * result + waveformAmplitudes.contentHashCode()
        result = 31 * result + isWaveformLoading.hashCode()
        result = 31 * result + lyricsLines.hashCode()
        result = 31 * result + (dynamicAccentArgb ?: 0)
        result = 31 * result + (playbackError?.hashCode() ?: 0)
        return result
    }
}
