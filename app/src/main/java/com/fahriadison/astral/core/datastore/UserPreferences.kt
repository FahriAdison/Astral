package com.fahriadison.astral.core.datastore

import androidx.compose.runtime.Immutable
import com.fahriadison.astral.core.model.AlbumSortOrder
import com.fahriadison.astral.core.model.ArtistSortOrder
import com.fahriadison.astral.core.model.AstralFontScale
import com.fahriadison.astral.core.model.AstralVisualStyle
import com.fahriadison.astral.core.model.EqConfig
import com.fahriadison.astral.core.model.EqPreset
import com.fahriadison.astral.core.model.QueueTier
import com.fahriadison.astral.core.model.RepeatMode
import com.fahriadison.astral.core.model.ReplayGainMode
import com.fahriadison.astral.core.model.StreamAudioQuality
import com.fahriadison.astral.core.model.TrackSortOrder

@Immutable
data class UserPreferences(
    val visualStyle: AstralVisualStyle = AstralVisualStyle.LIQUID_GLASS,
    val fontScale: AstralFontScale = AstralFontScale.MEDIUM,
    val usePureBlack: Boolean = false,
    val dynamicArtworkAccent: Boolean = true,
    val fullScreenArtworkBackdrop: Boolean = true,
    val customPlayerBackdropUri: String? = null,
    val customAppWallpaperUri: String? = null,
    val hasRequestedAudioPermission: Boolean = false,
    val minDurationSeconds: Int = 15,
    val includedFolders: Set<String> = emptySet(),
    val excludedFolders: Set<String> = emptySet(),
    val pauseOnHeadsetDisconnect: Boolean = true,
    val resumeOnHeadsetConnect: Boolean = false,
    val broadcastPlaybackStatus: Boolean = false,
    val splitMultiArtists: Boolean = true,
    val crossfadeSeconds: Int = 0,
    val rememberLastQueue: Boolean = true,
    val lastQueueTrackIds: List<String> = emptyList(),
    val lastOriginalQueueTrackIds: List<String> = emptyList(),
    val lastQueueTiers: List<QueueTier> = emptyList(),
    val lastOriginalQueueTiers: List<QueueTier> = emptyList(),
    val lastQueueIndex: Int = 0,
    val lastTrackId: String? = null,
    val lastPositionMs: Long = 0L,
    val lastShuffleEnabled: Boolean = false,
    val lastRepeatMode: RepeatMode = RepeatMode.OFF,
    val lastSourceLabel: String = "LIBRARY",
    val lastScanEpochMs: Long = 0L,
    val eqConfig: EqConfig = EqConfig(),
    val customEqPresets: List<EqPreset> = emptyList(),
    val audioBoostPercent: Int = 100,
    val replayGainEnabled: Boolean = false,
    val replayGainMode: ReplayGainMode = ReplayGainMode.TRACK,
    val playbackSpeed: Float = 1.0f,
    val preservePitch: Boolean = true,
    val skipSilenceEnabled: Boolean = false,
    val totalListenedMs: Long = 0L,
    val usbDacBitPerfectEnabled: Boolean = false,
    val onlineLyricsEnabled: Boolean = true,
    val ytMusicEnabled: Boolean = true,
    val ytAudioQualityWifi: StreamAudioQuality = StreamAudioQuality.HIGH,
    val ytAudioQualityCellular: StreamAudioQuality = StreamAudioQuality.MEDIUM,
    val saveSearchHistory: Boolean = true,
    val searchHistory: List<String> = emptyList(),
    val ignoredUpdateVersion: String? = null,
    val libraryTrackSortOrder: TrackSortOrder = TrackSortOrder.DATE_ADDED_DESC,
    val libraryAlbumSortOrder: AlbumSortOrder = AlbumSortOrder.TITLE_ASC,
    val libraryArtistSortOrder: ArtistSortOrder = ArtistSortOrder.NAME_ASC,
)
