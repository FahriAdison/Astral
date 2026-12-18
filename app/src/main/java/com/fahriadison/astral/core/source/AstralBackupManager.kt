package com.fahriadison.astral.core.source

import com.fahriadison.astral.core.datastore.UserPreferences
import com.fahriadison.astral.core.datastore.UserPreferencesRepository
import com.fahriadison.astral.core.model.AstralFontScale
import com.fahriadison.astral.core.model.AstralVisualStyle
import com.fahriadison.astral.core.model.EqConfig
import com.fahriadison.astral.core.model.EqConstants
import com.fahriadison.astral.core.model.EqPreset
import com.fahriadison.astral.core.model.Playlist
import com.fahriadison.astral.core.model.ReplayGainMode
import com.fahriadison.astral.core.model.StreamAudioQuality
import com.fahriadison.astral.core.model.Track
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.Locale

@Serializable
data class AstralBackupTrackRef(
    val trackId: String,
    val uri: String = "",
    val title: String = "",
    val artist: String = "",
    val album: String = "",
)

@Serializable
data class AstralBackupPlaylist(
    val name: String,
    val createdAtEpochMs: Long = 0L,
    val tracks: List<AstralBackupTrackRef> = emptyList(),
)

@Serializable
data class AstralBackupEqConfig(
    val enabled: Boolean = false,
    val presetId: String = "flat",
    val bandGainsDb: List<Float> = emptyList(),
    val preampDb: Float = 0f,
)

@Serializable
data class AstralBackupPreferences(
    val visualStyle: String = AstralVisualStyle.LIQUID_GLASS.name,
    val fontScale: String = AstralFontScale.MEDIUM.name,
    val usePureBlack: Boolean = false,
    val dynamicArtworkAccent: Boolean = true,
    val fullScreenArtworkBackdrop: Boolean = true,
    val minDurationSeconds: Int = 15,
    val includedFolders: Set<String> = emptySet(),
    val excludedFolders: Set<String> = emptySet(),
    val pauseOnHeadsetDisconnect: Boolean = true,
    val resumeOnHeadsetConnect: Boolean = false,
    val broadcastPlaybackStatus: Boolean = false,
    val splitMultiArtists: Boolean = true,
    val crossfadeSeconds: Int = 0,
    val rememberLastQueue: Boolean = true,
    val audioBoostPercent: Int = 100,
    val replayGainEnabled: Boolean = false,
    val replayGainMode: String = ReplayGainMode.TRACK.name,
    val playbackSpeed: Float = 1.0f,
    val preservePitch: Boolean = true,
    val skipSilenceEnabled: Boolean = false,
    val usbDacBitPerfectEnabled: Boolean = false,
    val onlineLyricsEnabled: Boolean = true,
    val ytMusicEnabled: Boolean = true,
    val ytAudioQualityWifi: String = StreamAudioQuality.HIGH.name,
    val ytAudioQualityCellular: String = StreamAudioQuality.MEDIUM.name,
)

@Serializable
data class AstralBackupPayload(
    val app: String = "Astral",
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val exportedAtEpochMs: Long = 0L,
    val preferences: AstralBackupPreferences = AstralBackupPreferences(),
    val eqConfig: AstralBackupEqConfig = AstralBackupEqConfig(),
    val customEqPresets: List<EqPreset> = emptyList(),
    val favoriteTracks: List<AstralBackupTrackRef> = emptyList(),
    val playlists: List<AstralBackupPlaylist> = emptyList(),
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
    }
}

data class AstralRestoreSummary(
    val playlistsRestored: Int,
    val favoritesRestored: Int,
    val customPresetsRestored: Int,
)

object AstralBackupManager {

    private const val MAX_BACKUP_JSON_CHARS = 5 * 1024 * 1024

    private val backupJson = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun buildPayload(
        preferences: UserPreferences,
        favoriteTracks: List<Track>,
        playlistsWithTracks: List<Pair<Playlist, List<Track>>>,
        exportedAtEpochMs: Long = System.currentTimeMillis(),
    ): AstralBackupPayload {
        return AstralBackupPayload(
            exportedAtEpochMs = exportedAtEpochMs,
            preferences = AstralBackupPreferences(
                visualStyle = preferences.visualStyle.name,
                fontScale = preferences.fontScale.name,
                usePureBlack = preferences.usePureBlack,
                dynamicArtworkAccent = preferences.dynamicArtworkAccent,
                fullScreenArtworkBackdrop = preferences.fullScreenArtworkBackdrop,
                minDurationSeconds = preferences.minDurationSeconds,
                includedFolders = preferences.includedFolders,
                excludedFolders = preferences.excludedFolders,
                pauseOnHeadsetDisconnect = preferences.pauseOnHeadsetDisconnect,
                resumeOnHeadsetConnect = preferences.resumeOnHeadsetConnect,
                broadcastPlaybackStatus = preferences.broadcastPlaybackStatus,
                splitMultiArtists = preferences.splitMultiArtists,
                crossfadeSeconds = preferences.crossfadeSeconds,
                rememberLastQueue = preferences.rememberLastQueue,
                audioBoostPercent = preferences.audioBoostPercent,
                replayGainEnabled = preferences.replayGainEnabled,
                replayGainMode = preferences.replayGainMode.name,
                playbackSpeed = UserPreferencesRepository.snapPlaybackSpeed(preferences.playbackSpeed),
                preservePitch = preferences.preservePitch,
                skipSilenceEnabled = preferences.skipSilenceEnabled,
                usbDacBitPerfectEnabled = preferences.usbDacBitPerfectEnabled,
                onlineLyricsEnabled = preferences.onlineLyricsEnabled,
                ytMusicEnabled = preferences.ytMusicEnabled,
                ytAudioQualityWifi = preferences.ytAudioQualityWifi.name,
                ytAudioQualityCellular = preferences.ytAudioQualityCellular.name,
            ),
            eqConfig = AstralBackupEqConfig(
                enabled = preferences.eqConfig.enabled,
                presetId = preferences.eqConfig.presetId,
                bandGainsDb = preferences.eqConfig.bandGainsDb,
                preampDb = preferences.eqConfig.preampDb,
            ),
            customEqPresets = preferences.customEqPresets,
            favoriteTracks = favoriteTracks.map(::toTrackRef),
            playlists = playlistsWithTracks.map { (playlist, tracks) ->
                AstralBackupPlaylist(
                    name = playlist.name,
                    createdAtEpochMs = playlist.createdAtEpochMs,
                    tracks = tracks.map(::toTrackRef),
                )
            },
        )
    }

    fun encodeJson(payload: AstralBackupPayload): String =
        backupJson.encodeToString(payload)

    fun decodeJson(rawJson: String): AstralBackupPayload? {
        if (rawJson.isBlank() || rawJson.length > MAX_BACKUP_JSON_CHARS) return null
        val parsed = runCatching { backupJson.decodeFromString<AstralBackupPayload>(rawJson) }.getOrNull()
            ?: return null
        if (parsed.schemaVersion !in 1..AstralBackupPayload.CURRENT_SCHEMA_VERSION) return null
        if (!parsed.app.equals("Astral", ignoreCase = true)) return null
        return parsed
    }

    fun toEqConfig(backupEq: AstralBackupEqConfig): EqConfig {
        val bands = List(EqConstants.BAND_COUNT) { idx ->
            (backupEq.bandGainsDb.getOrNull(idx) ?: 0f)
                .coerceIn(EqConstants.MIN_BAND_GAIN_DB, EqConstants.MAX_BAND_GAIN_DB)
        }
        return EqConfig(
            enabled = backupEq.enabled,
            presetId = backupEq.presetId.ifBlank { "flat" },
            bandGainsDb = bands,
            preampDb = backupEq.preampDb.coerceIn(EqConstants.MIN_PREAMP_DB, EqConstants.MAX_PREAMP_DB),
        )
    }

    fun buildTrackLookupIndex(libraryTracks: List<Track>): TrackLookupIndex {
        val byId = HashMap<String, String>(libraryTracks.size)
        val byUri = HashMap<String, String>(libraryTracks.size)
        val bySignature = HashMap<String, String>(libraryTracks.size)
        for (track in libraryTracks) {
            byId[track.id] = track.id
            if (track.uri.isNotBlank()) byUri[track.uri] = track.id
            bySignature[signatureKey(track.title, track.artist, track.album)] = track.id
        }
        return TrackLookupIndex(byId, byUri, bySignature, libraryTracks)
    }

    class TrackLookupIndex(
        private val byId: Map<String, String>,
        private val byUri: Map<String, String>,
        private val bySignature: Map<String, String>,
        private val tracks: List<Track> = emptyList(),
    ) {
        private val byIdTrack: Map<String, Track> = tracks.associateBy { it.id }

        fun findMatch(ref: AstralBackupTrackRef): String? {
            return byId[ref.trackId]
                ?: ref.uri.takeIf { it.isNotBlank() }?.let { byUri[it] }
                ?: signatureKey(ref.title, ref.artist, ref.album).let { bySignature[it] }
        }

        fun resolveM3uEntry(entry: M3u8ParsedEntry): Track? {
            val rawLoc = entry.rawLocation.trim()
            if (rawLoc.isEmpty()) return null

            // 1. Exact URI match
            byUri[rawLoc]?.let { id -> return byIdTrack[id] }

            // 2. Normalized relative path / filename suffix match against folderPath + title
            val cleanedLoc = rawLoc
                .removePrefix("file://")
                .replace('\\', '/')
                .trimStart('/')
            val locFileNameNoExt = cleanedLoc.substringAfterLast('/').substringBeforeLast('.').trim()
            val locParentFolder = cleanedLoc.substringBeforeLast('/', "").trim('/')

            if (locFileNameNoExt.isNotEmpty()) {
                val pathMatch = tracks.firstOrNull { track ->
                    if (track.isOnline) return@firstOrNull false
                    val trackTitleClean = track.title.trim()
                    val folderClean = track.folderPath.replace('\\', '/').trim('/')
                    val titleMatches = trackTitleClean.equals(locFileNameNoExt, ignoreCase = true) ||
                        locFileNameNoExt.contains(trackTitleClean, ignoreCase = true)
                    if (!titleMatches) return@firstOrNull false
                    if (locParentFolder.isEmpty()) {
                        true
                    } else {
                        folderClean.endsWith(locParentFolder, ignoreCase = true) ||
                            locParentFolder.endsWith(folderClean, ignoreCase = true)
                    }
                }
                if (pathMatch != null) return pathMatch
            }

            // 3. Fallback by #EXTINF title + artist + optional duration tolerance (±3s)
            val extTitle = entry.extInfTitle?.trim().orEmpty()
            if (extTitle.isNotEmpty()) {
                val extArtist = entry.extInfArtist?.trim().orEmpty()
                val extDurMs = entry.durationSec?.let { it * 1000L }
                val metaMatch = tracks.firstOrNull { track ->
                    val titleOk = track.title.trim().equals(extTitle, ignoreCase = true)
                    val artistOk = extArtist.isEmpty() ||
                        track.artist.trim().equals(extArtist, ignoreCase = true)
                    val durationOk = extDurMs == null || extDurMs <= 0L ||
                        kotlin.math.abs(track.durationMs - extDurMs) <= 3_000L
                    titleOk && artistOk && durationOk
                }
                if (metaMatch != null) return metaMatch
            }

            return null
        }
    }

    private fun toTrackRef(track: Track): AstralBackupTrackRef = AstralBackupTrackRef(
        trackId = track.id,
        uri = track.uri,
        title = track.title,
        artist = track.artist,
        album = track.album,
    )

    private fun signatureKey(title: String, artist: String, album: String): String {
        return "${title.trim().lowercase(Locale.ROOT)}|${artist.trim().lowercase(Locale.ROOT)}|${album.trim().lowercase(Locale.ROOT)}"
    }
}
