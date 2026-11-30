package com.fahriadison.astral.core.model

import android.content.IntentSender
import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable
import kotlin.math.abs

enum class LyricsSource(val attribution: String) {
    NONE(""),
    LOCAL_LRC("Lyrics · .lrc"),
    EMBEDDED_SYNCED("Lyrics · Embedded"),
    EMBEDDED_PLAIN("Lyrics · Embedded (Unsynced)"),
    LRCLIB_SYNCED("Lyrics via LrcLib"),
    LRCLIB_PLAIN("Lyrics via LrcLib"),
}

@Immutable
data class LyricsResult(
    val lines: List<LyricLine> = emptyList(),
    val source: LyricsSource = LyricsSource.NONE,
    val isSynced: Boolean = false,
    val trackId: String? = null,
) {
    fun matchesTrack(activeTrackId: String?): Boolean {
        if (activeTrackId == null) return false
        return trackId == null || trackId == activeTrackId
    }
}

fun selectLyricsForTrack(result: LyricsResult, activeTrackId: String?): LyricsResult {
    return if (result.matchesTrack(activeTrackId)) result else LyricsResult()
}

@Immutable
@Serializable
data class EqPreset(
    val id: String,
    val name: String,
    val bandGainsDb: List<Float>,
    val preampDb: Float = 0f,
)

object EqConstants {
    const val BAND_COUNT = 10
    const val MIN_BAND_GAIN_DB = -15f
    const val MAX_BAND_GAIN_DB = 15f
    const val MIN_PREAMP_DB = -12f
    const val MAX_PREAMP_DB = 12f

    val CENTER_FREQUENCIES_HZ = listOf(31f, 62f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f)
    val BAND_LABELS = listOf("31", "62", "125", "250", "500", "1k", "2k", "4k", "8k", "16k")

    // Geometric midpoints between ISO band centers so DynamicsProcessing EqBand covers true center frequencies.
    val CUTOFF_FREQUENCIES_HZ = listOf(
        43.84f,
        88.03f,
        176.78f,
        353.55f,
        707.11f,
        1414.21f,
        2828.43f,
        5656.85f,
        11313.71f,
        20000f,
    )

    val FLAT_BANDS = List(BAND_COUNT) { 0f }
}

object EqPresets {
    val Flat = EqPreset("flat", "Flat", List(EqConstants.BAND_COUNT) { 0f }, 0f)
    val BassBoost = EqPreset(
        id = "bass_boost",
        name = "Bass Boost",
        bandGainsDb = listOf(5.5f, 4.5f, 3.0f, 1.5f, 0f, 0f, 0f, 0f, 0f, 0f),
        preampDb = -1.5f,
    )
    val BassBooster = EqPreset(
        id = "bass_booster",
        name = "Bass Booster",
        bandGainsDb = listOf(6.5f, 5.5f, 3.5f, 1.5f, 0f, 0f, 0f, 0f, 0f, 0f),
        preampDb = -2.0f,
    )
    val TrebleBoost = EqPreset(
        id = "treble_boost",
        name = "Treble Boost",
        bandGainsDb = listOf(0f, 0f, 0f, 0f, 0f, 1.0f, 2.5f, 4.0f, 5.0f, 5.5f),
        preampDb = -1.5f,
    )
    val Rock = EqPreset(
        id = "rock",
        name = "Rock",
        bandGainsDb = listOf(4.5f, 3.0f, 1.5f, -1.0f, -1.5f, 0.5f, 2.5f, 3.5f, 4.0f, 3.5f),
        preampDb = -1.0f,
    )
    val Pop = EqPreset(
        id = "pop",
        name = "Pop",
        bandGainsDb = listOf(-1.0f, 1.5f, 3.0f, 3.5f, 2.0f, 0f, -1.0f, -1.0f, 1.5f, 2.5f),
        preampDb = -1.0f,
    )
    val Vocal = EqPreset(
        id = "vocal",
        name = "Vocal",
        bandGainsDb = listOf(-2.5f, -1.5f, 0f, 2.5f, 4.0f, 4.0f, 2.5f, 1.0f, 0f, -1.0f),
        preampDb = -1.0f,
    )
    val Dance = EqPreset(
        id = "dance",
        name = "Dance",
        bandGainsDb = listOf(4.5f, 5.0f, 2.5f, 0f, 1.5f, 3.0f, 3.5f, 3.0f, 4.0f, 3.5f),
        preampDb = -1.5f,
    )
    val Electronic = EqPreset(
        id = "electronic",
        name = "Electronic",
        bandGainsDb = listOf(5.0f, 4.0f, 1.5f, -1.0f, 0f, 1.5f, 2.5f, 3.5f, 4.5f, 5.0f),
        preampDb = -1.5f,
    )
    val HipHop = EqPreset(
        id = "hip_hop",
        name = "Hip-Hop",
        bandGainsDb = listOf(5.5f, 5.0f, 3.0f, 0.5f, -1.0f, -0.5f, 1.0f, 2.0f, 2.5f, 3.0f),
        preampDb = -1.5f,
    )
    val Jazz = EqPreset(
        id = "jazz",
        name = "Jazz",
        bandGainsDb = listOf(3.0f, 2.0f, 1.0f, 1.5f, -1.0f, -1.0f, 0.5f, 2.0f, 3.0f, 3.5f),
        preampDb = -0.5f,
    )
    val Classical = EqPreset(
        id = "classical",
        name = "Classical",
        bandGainsDb = listOf(3.5f, 2.5f, 1.0f, 0f, -0.5f, 0f, 1.5f, 2.5f, 3.5f, 4.0f),
        preampDb = -1.0f,
    )
    val Acoustic = EqPreset(
        id = "acoustic",
        name = "Acoustic",
        bandGainsDb = listOf(3.0f, 2.0f, 1.0f, 0.5f, 1.5f, 2.0f, 3.0f, 2.5f, 1.5f, 1.0f),
        preampDb = -1.0f,
    )

    val BUILT_INS = listOf(
        Flat,
        BassBoost,
        BassBooster,
        TrebleBoost,
        Rock,
        Pop,
        Vocal,
        Dance,
        Electronic,
        HipHop,
        Jazz,
        Classical,
        Acoustic,
    )

    fun matchingPresetId(bandGainsDb: List<Float>, preampDb: Float): String {
        if (bandGainsDb.size != EqConstants.BAND_COUNT) return "custom"
        return BUILT_INS.firstOrNull { preset ->
            abs(preset.preampDb - preampDb) < 0.25f &&
                preset.bandGainsDb.indices.all { idx ->
                    abs(preset.bandGainsDb[idx] - bandGainsDb[idx]) < 0.25f
                }
        }?.id ?: "custom"
    }
}

@Immutable
data class EqConfig(
    val enabled: Boolean = false,
    val presetId: String = EqPresets.Flat.id,
    val bandGainsDb: List<Float> = EqConstants.FLAT_BANDS,
    val preampDb: Float = 0f,
)

@Immutable
data class EqualizerRuntimeStatus(
    val isSupported: Boolean = true,
    val usingDynamicsProcessing: Boolean = false,
    val usingLegacyEqualizer: Boolean = false,
    val isAttached: Boolean = false,
    val sessionId: Int = 0,
    val errorMessage: String? = null,
)

enum class SleepTimerType {
    OFF,
    DURATION,
    END_OF_TRACK,
}

@Immutable
data class SleepTimerState(
    val type: SleepTimerType = SleepTimerType.OFF,
    val deadlineElapsedMs: Long? = null,
    val durationMinutes: Int = 0,
) {
    val isActive: Boolean
        get() = type != SleepTimerType.OFF
}

enum class AudioContainerFormat {
    MP3_ID3,
    FLAC,
    MP4_M4A,
    OGG_VORBIS,
    OGG_OPUS,
    WAV_OR_OTHER,
}

@Immutable
data class EditableAudioTags(
    val trackId: String,
    val uri: String,
    val title: String,
    val artist: String,
    val album: String,
    val genre: String,
    val year: String,
    val codecLabel: String,
    val containerFormat: AudioContainerFormat,
    val isWritableFormat: Boolean,
    val readError: String? = null,
)

sealed interface TagWriteOutcome {
    data class Success(val updatedTags: EditableAudioTags) : TagWriteOutcome
    data class NeedsPermission(
        val intentSender: IntentSender,
        val pendingTags: EditableAudioTags,
    ) : TagWriteOutcome
    data class Failure(val message: String) : TagWriteOutcome
}
