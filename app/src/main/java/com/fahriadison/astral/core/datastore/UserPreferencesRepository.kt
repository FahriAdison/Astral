package com.fahriadison.astral.core.datastore

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.fahriadison.astral.core.model.AlbumSortOrder
import com.fahriadison.astral.core.model.ArtistSortOrder
import com.fahriadison.astral.core.model.AstralFontScale
import com.fahriadison.astral.core.model.AstralVisualStyle
import com.fahriadison.astral.core.model.EqConfig
import com.fahriadison.astral.core.model.EqConstants
import com.fahriadison.astral.core.model.EqPreset
import com.fahriadison.astral.core.model.EqPresets
import com.fahriadison.astral.core.model.QueueTier
import com.fahriadison.astral.core.model.RepeatMode
import com.fahriadison.astral.core.model.ReplayGainMode
import com.fahriadison.astral.core.model.StreamAudioQuality
import com.fahriadison.astral.core.model.Track
import com.fahriadison.astral.core.model.TrackSortOrder
import com.fahriadison.astral.core.model.YtResolvedStream
import com.fahriadison.astral.core.source.AstralBackupPreferences
import com.fahriadison.astral.core.source.AudioFileFilter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.text.Normalizer
import java.util.Locale
import kotlin.math.roundToInt

@Serializable
data class PersistedYtStreamEntry(
    val videoId: String,
    val qualityName: String,
    val stream: YtResolvedStream,
)

@Serializable
data class PlayHistorySnapshot(
    val trackId: String,
    val title: String,
    val artist: String,
    val album: String = "YouTube Music",
    val artworkUri: String? = null,
    val durationMs: Long = 0L,
    val isVideo: Boolean = false,
    val isOnline: Boolean = false,
    val uri: String = "",
    val playedAtEpochMs: Long = 0L,
)

private val Context.astralDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "astral_preferences",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

private val Context.searchHistoryDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "astral_search_history",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

class UserPreferencesRepository(context: Context) {

    private val appContext = context.applicationContext
    private val dataStore = appContext.astralDataStore
    private val searchHistoryStore = appContext.searchHistoryDataStore
    private val json by lazy { Json { ignoreUnknownKeys = true } }

    val preferences: Flow<UserPreferences> = combine(
        dataStore.data.catch { exception ->
            if (exception is CancellationException) throw exception
            emit(emptyPreferences())
        },
        searchHistoryStore.data.catch { exception ->
            if (exception is CancellationException) throw exception
            emit(emptyPreferences())
        },
    ) { prefs, historyPrefs ->
        try {
            val rawHistory = historyPrefs[Keys.SEARCH_HISTORY_JSON] ?: prefs[Keys.SEARCH_HISTORY_JSON]
            UserPreferences(
                visualStyle = decodeVisualStyle(prefs[Keys.VISUAL_STYLE]),
                fontScale = decodeFontScale(prefs[Keys.FONT_SCALE]),
                usePureBlack = prefs[Keys.USE_PURE_BLACK] ?: false,
                dynamicArtworkAccent = prefs[Keys.DYNAMIC_ARTWORK_ACCENT] ?: true,
                fullScreenArtworkBackdrop = prefs[Keys.FULLSCREEN_ARTWORK_BACKDROP] ?: true,
                customPlayerBackdropUri = prefs[Keys.CUSTOM_PLAYER_BACKDROP_URI],
                customAppWallpaperUri = prefs[Keys.CUSTOM_APP_WALLPAPER_URI],
                hasRequestedAudioPermission = prefs[Keys.HAS_REQUESTED_AUDIO_PERMISSION] ?: false,
                minDurationSeconds = prefs[Keys.MIN_DURATION_SECONDS] ?: 15,
                includedFolders = prefs[Keys.INCLUDED_FOLDERS] ?: emptySet(),
                excludedFolders = prefs[Keys.EXCLUDED_FOLDERS] ?: emptySet(),
                pauseOnHeadsetDisconnect = prefs[Keys.PAUSE_ON_HEADSET_DISCONNECT] ?: true,
                resumeOnHeadsetConnect = prefs[Keys.RESUME_ON_HEADSET_CONNECT] ?: false,
                broadcastPlaybackStatus = prefs[Keys.BROADCAST_PLAYBACK_STATUS] ?: false,
                splitMultiArtists = prefs[Keys.SPLIT_MULTI_ARTISTS] ?: true,
                crossfadeSeconds = (prefs[Keys.CROSSFADE_SECONDS] ?: 0).coerceIn(0, 12),
                rememberLastQueue = prefs[Keys.REMEMBER_LAST_QUEUE] ?: true,
                lastQueueTrackIds = decodeQueue(prefs[Keys.LAST_QUEUE_IDS_JSON]),
                lastOriginalQueueTrackIds = decodeQueue(prefs[Keys.LAST_ORIGINAL_QUEUE_IDS_JSON]),
                lastQueueTiers = decodeQueueTiers(prefs[Keys.LAST_QUEUE_TIERS_JSON]),
                lastOriginalQueueTiers = decodeQueueTiers(prefs[Keys.LAST_ORIGINAL_QUEUE_TIERS_JSON]),
                lastQueueIndex = prefs[Keys.LAST_QUEUE_INDEX] ?: 0,
                lastTrackId = prefs[Keys.LAST_TRACK_ID],
                lastPositionMs = prefs[Keys.LAST_POSITION_MS] ?: 0L,
                lastShuffleEnabled = prefs[Keys.LAST_SHUFFLE_ENABLED] ?: false,
                lastRepeatMode = decodeRepeatMode(prefs[Keys.LAST_REPEAT_MODE]),
                lastSourceLabel = prefs[Keys.LAST_SOURCE_LABEL] ?: "LIBRARY",
                lastScanEpochMs = prefs[Keys.LAST_SCAN_EPOCH_MS] ?: 0L,
                eqConfig = decodeEqConfig(prefs),
                customEqPresets = decodeCustomEqPresets(prefs[Keys.CUSTOM_EQ_PRESETS_JSON]),
                audioBoostPercent = (prefs[Keys.AUDIO_BOOST_PERCENT] ?: 100).coerceIn(100, 200),
                replayGainEnabled = prefs[Keys.REPLAY_GAIN_ENABLED] ?: false,
                replayGainMode = decodeReplayGainMode(prefs[Keys.REPLAY_GAIN_MODE]),
                playbackSpeed = snapPlaybackSpeed(prefs[Keys.PLAYBACK_SPEED] ?: 1.0f),
                preservePitch = prefs[Keys.PRESERVE_PITCH] ?: true,
                skipSilenceEnabled = prefs[Keys.SKIP_SILENCE_ENABLED] ?: false,
                totalListenedMs = prefs[Keys.TOTAL_LISTENED_MS] ?: 0L,
                usbDacBitPerfectEnabled = prefs[Keys.USB_DAC_BIT_PERFECT] ?: false,
                onlineLyricsEnabled = prefs[Keys.ONLINE_LYRICS_ENABLED] ?: true,
                ytMusicEnabled = prefs[Keys.YT_MUSIC_ENABLED] ?: true,
                ytAudioQualityWifi = decodeStreamQuality(
                    prefs[Keys.YT_AUDIO_QUALITY_WIFI],
                    StreamAudioQuality.HIGH,
                ),
                ytAudioQualityCellular = decodeStreamQuality(
                    prefs[Keys.YT_AUDIO_QUALITY_CELLULAR],
                    StreamAudioQuality.MEDIUM,
                ),
                saveSearchHistory = prefs[Keys.SAVE_SEARCH_HISTORY] ?: true,
                searchHistory = decodeQueue(rawHistory),
                ignoredUpdateVersion = prefs[Keys.IGNORED_UPDATE_VERSION],
                libraryTrackSortOrder = readTrackSortOrder(prefs),
                libraryAlbumSortOrder = readAlbumSortOrder(prefs),
                libraryArtistSortOrder = readArtistSortOrder(prefs),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            UserPreferences()
        }
    }

    val eqConfigFlow: Flow<EqConfig> = preferences
        .map { it.eqConfig }
        .distinctUntilChanged()

    val totalListenedMsFlow: Flow<Long> = preferences
        .map { it.totalListenedMs }
        .distinctUntilChanged()

    val trackLastPlayedMsFlow: Flow<Map<String, Long>> = dataStore.data
        .catch { exception ->
            if (exception is CancellationException) throw exception
            emit(emptyPreferences())
        }
        .map { prefs -> decodeTrackLastPlayed(prefs[Keys.TRACK_LAST_PLAYED_JSON]) }
        .distinctUntilChanged()

    val playHistorySnapshotsFlow: Flow<List<PlayHistorySnapshot>> = dataStore.data
        .catch { exception ->
            if (exception is CancellationException) throw exception
            emit(emptyPreferences())
        }
        .map { prefs -> decodePlayHistorySnapshots(prefs[Keys.PLAY_HISTORY_SNAPSHOTS_JSON]) }
        .distinctUntilChanged()

    suspend fun setVisualStyle(style: AstralVisualStyle) {
        dataStore.edit { it[Keys.VISUAL_STYLE] = style.name }
    }

    suspend fun setFontScale(fontScale: AstralFontScale) {
        dataStore.edit { it[Keys.FONT_SCALE] = fontScale.name }
    }

    suspend fun setUsePureBlack(enabled: Boolean) {
        dataStore.edit { it[Keys.USE_PURE_BLACK] = enabled }
    }

    suspend fun setDynamicArtworkAccent(enabled: Boolean) {
        dataStore.edit { it[Keys.DYNAMIC_ARTWORK_ACCENT] = enabled }
    }

    suspend fun setFullScreenArtworkBackdrop(enabled: Boolean) {
        dataStore.edit { it[Keys.FULLSCREEN_ARTWORK_BACKDROP] = enabled }
    }

    suspend fun setCustomPlayerBackdropUri(uri: Uri?) {
        saveCustomImagePreference(
            uri = uri,
            key = Keys.CUSTOM_PLAYER_BACKDROP_URI,
            localFilePrefix = "player_backdrop",
        )
    }

    suspend fun setCustomAppWallpaperUri(uri: Uri?) {
        saveCustomImagePreference(
            uri = uri,
            key = Keys.CUSTOM_APP_WALLPAPER_URI,
            localFilePrefix = "app_wallpaper",
        )
    }

    private suspend fun saveCustomImagePreference(
        uri: Uri?,
        key: Preferences.Key<String>,
        localFilePrefix: String,
    ) {
        if (uri == null) {
            withContext(Dispatchers.IO) {
                deleteCustomThemeFiles(localFilePrefix)
            }
            dataStore.edit { it.remove(key) }
            return
        }
        val persisted = withContext(Dispatchers.IO) {
            runCatching {
                appContext.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
                true
            }.getOrDefault(false)
        }

        val storedUri = if (persisted) {
            withContext(Dispatchers.IO) {
                deleteCustomThemeFiles(localFilePrefix)
            }
            uri.toString()
        } else {
            // Photo Picker URIs may omit persistable grants; cache locally with a timestamped name to bust Coil cache.
            copyPickedImageToInternalStorage(uri, localFilePrefix) ?: uri.toString()
        }
        dataStore.edit { it[key] = storedUri }
    }

    private fun deleteCustomThemeFiles(prefix: String, keepFileName: String? = null) {
        val dir = File(appContext.filesDir, "custom_theme")
        if (!dir.isDirectory) return
        dir.listFiles()?.forEach { file ->
            val matches = file.name == "$prefix.jpg" ||
                (file.name.startsWith("${prefix}_") && file.name.endsWith(".jpg"))
            if (matches && file.name != keepFileName) {
                runCatching { file.delete() }
            }
        }
    }

    private suspend fun copyPickedImageToInternalStorage(
        uri: Uri,
        filePrefix: String,
    ): String? = withContext(Dispatchers.IO) {
        runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            appContext.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null

            var sample = 1
            while (bounds.outWidth / sample > 1600 || bounds.outHeight / sample > 1600) {
                sample *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val bitmap = appContext.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
            } ?: return@runCatching null

            val dir = File(appContext.filesDir, "custom_theme").apply { mkdirs() }
            val timestampedName = "${filePrefix}_${System.currentTimeMillis()}.jpg"
            val outFile = File(dir, timestampedName)
            FileOutputStream(outFile).use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
            }
            if (!bitmap.isRecycled) {
                bitmap.recycle()
            }
            deleteCustomThemeFiles(filePrefix, keepFileName = timestampedName)
            Uri.fromFile(outFile).toString()
        }.getOrNull()
    }

    suspend fun setHasRequestedAudioPermission(requested: Boolean) {
        dataStore.edit { it[Keys.HAS_REQUESTED_AUDIO_PERMISSION] = requested }
    }

    suspend fun setMinDurationSeconds(seconds: Int) {
        dataStore.edit { it[Keys.MIN_DURATION_SECONDS] = seconds.coerceAtLeast(0) }
    }

    suspend fun addIncludedFolder(path: String) {
        val normalized = normalizeFolderPath(path) ?: return
        dataStore.edit { prefs ->
            val current = prefs[Keys.INCLUDED_FOLDERS].orEmpty()
                .filterNot { it.equals(normalized, ignoreCase = true) }
                .toSet()
            prefs[Keys.INCLUDED_FOLDERS] = current + normalized
        }
    }

    suspend fun removeIncludedFolder(path: String) {
        val normalized = normalizeFolderPath(path)
        dataStore.edit { prefs ->
            val current = prefs[Keys.INCLUDED_FOLDERS].orEmpty()
            prefs[Keys.INCLUDED_FOLDERS] = current.filterNot { existing ->
                existing == path || (normalized != null && AudioFileFilter.normalizePath(existing).equals(normalized, ignoreCase = true))
            }.toSet()
        }
    }

    suspend fun addExcludedFolder(path: String) {
        val normalized = normalizeFolderPath(path) ?: return
        dataStore.edit { prefs ->
            val current = prefs[Keys.EXCLUDED_FOLDERS].orEmpty()
                .filterNot { it.equals(normalized, ignoreCase = true) }
                .toSet()
            prefs[Keys.EXCLUDED_FOLDERS] = current + normalized
        }
    }

    suspend fun removeExcludedFolder(path: String) {
        val normalized = normalizeFolderPath(path)
        dataStore.edit { prefs ->
            val current = prefs[Keys.EXCLUDED_FOLDERS].orEmpty()
            prefs[Keys.EXCLUDED_FOLDERS] = current.filterNot { existing ->
                existing == path || (normalized != null && AudioFileFilter.normalizePath(existing).equals(normalized, ignoreCase = true))
            }.toSet()
        }
    }

    suspend fun setPauseOnHeadsetDisconnect(enabled: Boolean) {
        dataStore.edit { it[Keys.PAUSE_ON_HEADSET_DISCONNECT] = enabled }
    }

    suspend fun setResumeOnHeadsetConnect(enabled: Boolean) {
        dataStore.edit { it[Keys.RESUME_ON_HEADSET_CONNECT] = enabled }
    }

    suspend fun setBroadcastPlaybackStatus(enabled: Boolean) {
        dataStore.edit { it[Keys.BROADCAST_PLAYBACK_STATUS] = enabled }
    }

    suspend fun setSplitMultiArtists(enabled: Boolean) {
        dataStore.edit { it[Keys.SPLIT_MULTI_ARTISTS] = enabled }
    }

    suspend fun setCrossfadeSeconds(seconds: Int) {
        dataStore.edit { it[Keys.CROSSFADE_SECONDS] = seconds.coerceIn(0, 12) }
    }

    suspend fun setIgnoredUpdateVersion(version: String?) {
        dataStore.edit { prefs ->
            val cleaned = version?.trim()?.takeIf { it.isNotBlank() }
            if (cleaned == null) {
                prefs.remove(Keys.IGNORED_UPDATE_VERSION)
            } else {
                prefs[Keys.IGNORED_UPDATE_VERSION] = cleaned
            }
        }
    }

    suspend fun setRememberLastQueue(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.REMEMBER_LAST_QUEUE] = enabled
            if (!enabled) {
                clearSessionKeys(prefs)
            }
        }
    }

    suspend fun saveLastPlaybackSession(
        queueTrackIds: List<String>,
        originalQueueTrackIds: List<String>,
        queueTiers: List<QueueTier> = emptyList(),
        originalQueueTiers: List<QueueTier> = emptyList(),
        currentIndex: Int,
        trackId: String?,
        positionMs: Long,
        isShuffled: Boolean,
        repeatMode: RepeatMode,
        sourceLabel: String,
    ) {
        dataStore.edit { prefs ->
            prefs[Keys.LAST_QUEUE_IDS_JSON] = json.encodeToString(queueTrackIds)
            prefs[Keys.LAST_ORIGINAL_QUEUE_IDS_JSON] = json.encodeToString(originalQueueTrackIds)
            prefs[Keys.LAST_QUEUE_TIERS_JSON] = json.encodeToString(queueTiers.map { it.name })
            prefs[Keys.LAST_ORIGINAL_QUEUE_TIERS_JSON] = json.encodeToString(originalQueueTiers.map { it.name })
            prefs[Keys.LAST_QUEUE_INDEX] = currentIndex.coerceAtLeast(0)
            if (trackId != null) {
                prefs[Keys.LAST_TRACK_ID] = trackId
            } else {
                prefs.remove(Keys.LAST_TRACK_ID)
            }
            prefs[Keys.LAST_POSITION_MS] = positionMs.coerceAtLeast(0L)
            prefs[Keys.LAST_SHUFFLE_ENABLED] = isShuffled
            prefs[Keys.LAST_REPEAT_MODE] = repeatMode.name
            prefs[Keys.LAST_SOURCE_LABEL] = sourceLabel
        }
    }

    suspend fun clearPlaybackSession() {
        dataStore.edit { prefs ->
            clearSessionKeys(prefs)
        }
    }

    suspend fun setEqConfig(config: EqConfig) {
        val clampedBands = List(EqConstants.BAND_COUNT) { idx ->
            (config.bandGainsDb.getOrNull(idx) ?: 0f)
                .coerceIn(EqConstants.MIN_BAND_GAIN_DB, EqConstants.MAX_BAND_GAIN_DB)
        }
        val clampedPreamp = config.preampDb.coerceIn(EqConstants.MIN_PREAMP_DB, EqConstants.MAX_PREAMP_DB)
        dataStore.edit { prefs ->
            prefs[Keys.EQ_ENABLED] = config.enabled
            prefs[Keys.EQ_PRESET_ID] = config.presetId
            prefs[Keys.EQ_BANDS_JSON] = json.encodeToString(clampedBands)
            prefs[Keys.EQ_PREAMP_DB] = clampedPreamp
        }
    }

    suspend fun setAudioBoostPercent(percent: Int) {
        val clamped = (percent.coerceIn(100, 200) / 5) * 5
        dataStore.edit { it[Keys.AUDIO_BOOST_PERCENT] = clamped }
    }

    suspend fun setReplayGainEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.REPLAY_GAIN_ENABLED] = enabled }
    }

    suspend fun setReplayGainMode(mode: ReplayGainMode) {
        dataStore.edit { it[Keys.REPLAY_GAIN_MODE] = mode.name }
    }

    suspend fun setPlaybackSpeed(speed: Float) {
        dataStore.edit { it[Keys.PLAYBACK_SPEED] = snapPlaybackSpeed(speed) }
    }

    suspend fun setPreservePitch(preserve: Boolean) {
        dataStore.edit { it[Keys.PRESERVE_PITCH] = preserve }
    }

    suspend fun setSkipSilenceEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.SKIP_SILENCE_ENABLED] = enabled }
    }

    suspend fun saveCustomEqPreset(preset: EqPreset) {
        val cleanName = preset.name.trim()
        if (cleanName.isEmpty()) return
        val normalizedBands = List(EqConstants.BAND_COUNT) { idx ->
            (preset.bandGainsDb.getOrNull(idx) ?: 0f)
                .coerceIn(EqConstants.MIN_BAND_GAIN_DB, EqConstants.MAX_BAND_GAIN_DB)
        }
        val cleanPreset = EqPreset(
            id = preset.id.trim().ifBlank { "custom_${System.currentTimeMillis()}" },
            name = cleanName,
            bandGainsDb = normalizedBands,
            preampDb = preset.preampDb.coerceIn(EqConstants.MIN_PREAMP_DB, EqConstants.MAX_PREAMP_DB),
        )
        dataStore.edit { prefs ->
            val current = decodeCustomEqPresets(prefs[Keys.CUSTOM_EQ_PRESETS_JSON])
                .filterNot { it.id == cleanPreset.id || it.name.equals(cleanPreset.name, ignoreCase = true) }
            prefs[Keys.CUSTOM_EQ_PRESETS_JSON] = json.encodeToString(current + cleanPreset)
        }
    }

    suspend fun deleteCustomEqPreset(presetId: String) {
        dataStore.edit { prefs ->
            val updated = decodeCustomEqPresets(prefs[Keys.CUSTOM_EQ_PRESETS_JSON])
                .filterNot { it.id == presetId }
            prefs[Keys.CUSTOM_EQ_PRESETS_JSON] = json.encodeToString(updated)
        }
    }

    suspend fun replaceCustomEqPresets(presets: List<EqPreset>) {
        val cleaned = sanitizeCustomPresets(presets)
        dataStore.edit { prefs ->
            prefs[Keys.CUSTOM_EQ_PRESETS_JSON] = json.encodeToString(cleaned)
        }
    }

    suspend fun restoreFromBackup(
        backupPrefs: AstralBackupPreferences,
        eqConfig: EqConfig,
        customEqPresets: List<EqPreset>,
    ): Int {
        val cleanedPresets = sanitizeCustomPresets(customEqPresets)
        val clampedBands = List(EqConstants.BAND_COUNT) { idx ->
            (eqConfig.bandGainsDb.getOrNull(idx) ?: 0f)
                .coerceIn(EqConstants.MIN_BAND_GAIN_DB, EqConstants.MAX_BAND_GAIN_DB)
        }
        val included = backupPrefs.includedFolders.mapNotNull(::normalizeFolderPath).toSet()
        val excluded = backupPrefs.excludedFolders.mapNotNull(::normalizeFolderPath).toSet()

        dataStore.edit { prefs ->
            prefs[Keys.VISUAL_STYLE] = decodeVisualStyle(backupPrefs.visualStyle).name
            prefs[Keys.FONT_SCALE] = decodeFontScale(backupPrefs.fontScale).name
            prefs[Keys.USE_PURE_BLACK] = backupPrefs.usePureBlack
            prefs[Keys.DYNAMIC_ARTWORK_ACCENT] = backupPrefs.dynamicArtworkAccent
            prefs[Keys.FULLSCREEN_ARTWORK_BACKDROP] = backupPrefs.fullScreenArtworkBackdrop
            prefs[Keys.MIN_DURATION_SECONDS] = backupPrefs.minDurationSeconds.coerceAtLeast(0)
            prefs[Keys.INCLUDED_FOLDERS] = included
            prefs[Keys.EXCLUDED_FOLDERS] = excluded
            prefs[Keys.PAUSE_ON_HEADSET_DISCONNECT] = backupPrefs.pauseOnHeadsetDisconnect
            prefs[Keys.RESUME_ON_HEADSET_CONNECT] = backupPrefs.resumeOnHeadsetConnect
            prefs[Keys.BROADCAST_PLAYBACK_STATUS] = backupPrefs.broadcastPlaybackStatus
            prefs[Keys.SPLIT_MULTI_ARTISTS] = backupPrefs.splitMultiArtists
            prefs[Keys.CROSSFADE_SECONDS] = backupPrefs.crossfadeSeconds.coerceIn(0, 12)
            prefs[Keys.REMEMBER_LAST_QUEUE] = backupPrefs.rememberLastQueue
            prefs[Keys.AUDIO_BOOST_PERCENT] = ((backupPrefs.audioBoostPercent.coerceIn(100, 200) / 5) * 5)
            prefs[Keys.REPLAY_GAIN_ENABLED] = backupPrefs.replayGainEnabled
            prefs[Keys.REPLAY_GAIN_MODE] = decodeReplayGainMode(backupPrefs.replayGainMode).name
            prefs[Keys.PLAYBACK_SPEED] = snapPlaybackSpeed(backupPrefs.playbackSpeed)
            prefs[Keys.PRESERVE_PITCH] = backupPrefs.preservePitch
            prefs[Keys.SKIP_SILENCE_ENABLED] = backupPrefs.skipSilenceEnabled
            prefs[Keys.USB_DAC_BIT_PERFECT] = backupPrefs.usbDacBitPerfectEnabled
            prefs[Keys.ONLINE_LYRICS_ENABLED] = backupPrefs.onlineLyricsEnabled
            prefs[Keys.YT_MUSIC_ENABLED] = backupPrefs.ytMusicEnabled
            prefs[Keys.YT_AUDIO_QUALITY_WIFI] = decodeStreamQuality(backupPrefs.ytAudioQualityWifi, StreamAudioQuality.HIGH).name
            prefs[Keys.YT_AUDIO_QUALITY_CELLULAR] = decodeStreamQuality(backupPrefs.ytAudioQualityCellular, StreamAudioQuality.MEDIUM).name

            prefs[Keys.EQ_ENABLED] = eqConfig.enabled
            prefs[Keys.EQ_PRESET_ID] = eqConfig.presetId
            prefs[Keys.EQ_BANDS_JSON] = json.encodeToString(clampedBands)
            prefs[Keys.EQ_PREAMP_DB] = eqConfig.preampDb.coerceIn(EqConstants.MIN_PREAMP_DB, EqConstants.MAX_PREAMP_DB)
            prefs[Keys.CUSTOM_EQ_PRESETS_JSON] = json.encodeToString(cleanedPresets)
        }
        return cleanedPresets.size
    }

    private fun sanitizeCustomPresets(presets: List<EqPreset>): List<EqPreset> {
        return presets.mapNotNull { preset ->
            val name = preset.name.trim()
            if (name.isEmpty()) {
                null
            } else {
                EqPreset(
                    id = "custom_" + preset.id.trim()
                        .removePrefix("custom_")
                        .ifBlank { name.hashCode().toString() },
                    name = name,
                    bandGainsDb = List(EqConstants.BAND_COUNT) { idx ->
                        (preset.bandGainsDb.getOrNull(idx) ?: 0f)
                            .coerceIn(EqConstants.MIN_BAND_GAIN_DB, EqConstants.MAX_BAND_GAIN_DB)
                    },
                    preampDb = preset.preampDb.coerceIn(EqConstants.MIN_PREAMP_DB, EqConstants.MAX_PREAMP_DB),
                )
            }
        }
    }

    suspend fun addListenedMs(deltaMs: Long) {
        if (deltaMs <= 0L) return
        dataStore.edit { prefs ->
            val updated = (prefs[Keys.TOTAL_LISTENED_MS] ?: 0L) + deltaMs
            prefs[Keys.TOTAL_LISTENED_MS] = updated.coerceAtLeast(0L)
        }
    }

    suspend fun setUsbDacBitPerfectEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.USB_DAC_BIT_PERFECT] = enabled }
    }

    suspend fun setOnlineLyricsEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.ONLINE_LYRICS_ENABLED] = enabled }
    }

    suspend fun setYtMusicEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.YT_MUSIC_ENABLED] = enabled }
    }

    suspend fun setYtAudioQualityWifi(quality: StreamAudioQuality) {
        dataStore.edit { it[Keys.YT_AUDIO_QUALITY_WIFI] = quality.name }
    }

    suspend fun setYtAudioQualityCellular(quality: StreamAudioQuality) {
        dataStore.edit { it[Keys.YT_AUDIO_QUALITY_CELLULAR] = quality.name }
    }

    private fun clearSessionKeys(prefs: androidx.datastore.preferences.core.MutablePreferences) {
        prefs.remove(Keys.LAST_QUEUE_IDS_JSON)
        prefs.remove(Keys.LAST_ORIGINAL_QUEUE_IDS_JSON)
        prefs.remove(Keys.LAST_QUEUE_TIERS_JSON)
        prefs.remove(Keys.LAST_ORIGINAL_QUEUE_TIERS_JSON)
        prefs.remove(Keys.LAST_QUEUE_INDEX)
        prefs.remove(Keys.LAST_TRACK_ID)
        prefs.remove(Keys.LAST_POSITION_MS)
        prefs.remove(Keys.LAST_SHUFFLE_ENABLED)
        prefs.remove(Keys.LAST_REPEAT_MODE)
        prefs.remove(Keys.LAST_SOURCE_LABEL)
    }

    suspend fun setLastScanEpochMs(epochMs: Long) {
        dataStore.edit { it[Keys.LAST_SCAN_EPOCH_MS] = epochMs }
    }

    suspend fun getPersistedYtStreams(nowMs: Long = System.currentTimeMillis()): List<PersistedYtStreamEntry> {
        val raw = runCatching { dataStore.data.first()[Keys.CACHED_YT_STREAMS_JSON] }.getOrNull()
        return decodePersistedYtStreams(raw).filter { it.stream.expiresAtMs > nowMs }
    }

    suspend fun upsertPersistedYtStream(
        videoId: String,
        qualityName: String,
        stream: YtResolvedStream,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        if (videoId.isBlank() || stream.expiresAtMs <= nowMs) return
        dataStore.edit { prefs ->
            val current = decodePersistedYtStreams(prefs[Keys.CACHED_YT_STREAMS_JSON])
                .filter { it.stream.expiresAtMs > nowMs && !(it.videoId == videoId && it.qualityName == qualityName) }
            val updated = (current + PersistedYtStreamEntry(videoId, qualityName, stream)).takeLast(8)
            prefs[Keys.CACHED_YT_STREAMS_JSON] = json.encodeToString(updated)
        }
    }

    suspend fun evictPersistedYtStream(videoId: String? = null) {
        dataStore.edit { prefs ->
            if (videoId.isNullOrBlank()) {
                prefs.remove(Keys.CACHED_YT_STREAMS_JSON)
            } else {
                val filtered = decodePersistedYtStreams(prefs[Keys.CACHED_YT_STREAMS_JSON])
                    .filterNot { it.videoId == videoId }
                prefs[Keys.CACHED_YT_STREAMS_JSON] = json.encodeToString(filtered)
            }
        }
    }

    private fun decodePersistedYtStreams(raw: String?): List<PersistedYtStreamEntry> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<PersistedYtStreamEntry>>(raw) }.getOrDefault(emptyList())
    }

    suspend fun recordTrackPlay(
        trackId: String,
        playedAtEpochMs: Long = System.currentTimeMillis(),
        snapshot: PlayHistorySnapshot? = null,
    ) {
        if (trackId.isBlank() || playedAtEpochMs <= 0L) return
        dataStore.edit { prefs ->
            val current = decodeTrackLastPlayed(prefs[Keys.TRACK_LAST_PLAYED_JSON]).toMutableMap()
            current[trackId] = playedAtEpochMs
            val trimmed = if (current.size > MAX_TRACK_LAST_PLAYED_ENTRIES) {
                current.entries
                    .sortedByDescending { it.value }
                    .take(MAX_TRACK_LAST_PLAYED_ENTRIES)
                    .associate { it.key to it.value }
            } else {
                current
            }
            prefs[Keys.TRACK_LAST_PLAYED_JSON] = json.encodeToString(trimmed)

            if (snapshot != null) {
                val existingSnapshots = decodePlayHistorySnapshots(prefs[Keys.PLAY_HISTORY_SNAPSHOTS_JSON])
                val updatedSnapshots = (
                    listOf(snapshot.copy(playedAtEpochMs = playedAtEpochMs)) +
                        existingSnapshots.filterNot { it.trackId == snapshot.trackId }
                    ).take(MAX_PLAY_HISTORY_SNAPSHOTS)
                prefs[Keys.PLAY_HISTORY_SNAPSHOTS_JSON] = json.encodeToString(updatedSnapshots)
            }
        }
    }

    suspend fun recordTrackPlay(
        track: Track,
        playedAtEpochMs: Long = System.currentTimeMillis(),
    ) {
        val snap = PlayHistorySnapshot(
            trackId = track.id,
            title = track.title,
            artist = track.artist,
            album = track.album,
            artworkUri = track.artworkUri,
            durationMs = track.durationMs,
            isVideo = track.isVideo,
            isOnline = track.isOnline,
            uri = track.uri,
            playedAtEpochMs = playedAtEpochMs,
        )
        recordTrackPlay(trackId = track.id, playedAtEpochMs = playedAtEpochMs, snapshot = snap)
    }

    private fun decodeTrackLastPlayed(raw: String?): Map<String, Long> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching { json.decodeFromString<Map<String, Long>>(raw) }.getOrDefault(emptyMap())
    }

    private fun decodePlayHistorySnapshots(raw: String?): List<PlayHistorySnapshot> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<PlayHistorySnapshot>>(raw) }.getOrDefault(emptyList())
    }

    suspend fun setSaveSearchHistory(enabled: Boolean) {
        dataStore.edit { it[Keys.SAVE_SEARCH_HISTORY] = enabled }
    }

    suspend fun addSearchHistoryQuery(rawQuery: String) {
        val clean = normalizeSearchHistoryDisplay(rawQuery)
        if (normalizeSearchHistoryKey(clean).length < 2) return
        val mainPrefs = runCatching { dataStore.data.first() }.getOrNull()
        val legacyRaw = mainPrefs?.get(Keys.SEARCH_HISTORY_JSON)
        searchHistoryStore.edit { prefs ->
            // Re-check the toggle inside edit to close the read-write race window.
            val saveEnabled = runCatching { dataStore.data.first() }.getOrNull()
                ?.get(Keys.SAVE_SEARCH_HISTORY) ?: true
            if (!saveEnabled) return@edit
            val current = decodeQueue(prefs[Keys.SEARCH_HISTORY_JSON] ?: legacyRaw)
            val updated = updateSearchHistoryLru(current, clean, MAX_SEARCH_HISTORY)
            prefs[Keys.SEARCH_HISTORY_JSON] = json.encodeToString(updated)
        }
        if (legacyRaw != null) {
            dataStore.edit { it.remove(Keys.SEARCH_HISTORY_JSON) }
        }
    }

    suspend fun removeSearchHistoryQuery(query: String) {
        val targetKey = normalizeSearchHistoryKey(query)
        if (targetKey.isEmpty()) return
        val legacyRaw = runCatching { dataStore.data.first()[Keys.SEARCH_HISTORY_JSON] }.getOrNull()
        searchHistoryStore.edit { prefs ->
            val updated = decodeQueue(prefs[Keys.SEARCH_HISTORY_JSON] ?: legacyRaw)
                .filterNot { normalizeSearchHistoryKey(it) == targetKey }
            prefs[Keys.SEARCH_HISTORY_JSON] = json.encodeToString(updated)
        }
        if (legacyRaw != null) {
            dataStore.edit { it.remove(Keys.SEARCH_HISTORY_JSON) }
        }
    }

    suspend fun clearSearchHistory() {
        searchHistoryStore.edit { it.remove(Keys.SEARCH_HISTORY_JSON) }
        dataStore.edit { it.remove(Keys.SEARCH_HISTORY_JSON) }
    }

    suspend fun setLibraryTrackSortOrder(order: TrackSortOrder) {
        saveTrackSortOrder(dataStore, order)
    }

    suspend fun setLibraryAlbumSortOrder(order: AlbumSortOrder) {
        saveAlbumSortOrder(dataStore, order)
    }

    suspend fun setLibraryArtistSortOrder(order: ArtistSortOrder) {
        saveArtistSortOrder(dataStore, order)
    }

    private fun decodeQueue(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<String>>(raw) }.getOrDefault(emptyList())
    }

    private fun decodeQueueTiers(raw: String?): List<QueueTier> {
        if (raw.isNullOrBlank()) return emptyList()
        val names = runCatching { json.decodeFromString<List<String>>(raw) }.getOrNull() ?: return emptyList()
        return names.map { name ->
            runCatching { QueueTier.valueOf(name) }.getOrDefault(QueueTier.CONTEXT)
        }
    }

    private fun decodeEqConfig(prefs: Preferences): EqConfig {
        val enabled = prefs[Keys.EQ_ENABLED] ?: false
        val presetId = prefs[Keys.EQ_PRESET_ID] ?: EqPresets.Flat.id
        val preampDb = (prefs[Keys.EQ_PREAMP_DB] ?: 0f)
            .coerceIn(EqConstants.MIN_PREAMP_DB, EqConstants.MAX_PREAMP_DB)
        val rawBands = prefs[Keys.EQ_BANDS_JSON]
        val parsed = if (rawBands.isNullOrBlank()) {
            EqConstants.FLAT_BANDS
        } else {
            runCatching { json.decodeFromString<List<Float>>(rawBands) }.getOrNull()
        }
        val bands = List(EqConstants.BAND_COUNT) { idx ->
            (parsed?.getOrNull(idx) ?: 0f)
                .coerceIn(EqConstants.MIN_BAND_GAIN_DB, EqConstants.MAX_BAND_GAIN_DB)
        }
        return EqConfig(
            enabled = enabled,
            presetId = presetId,
            bandGainsDb = bands,
            preampDb = preampDb,
        )
    }

    private fun decodeRepeatMode(raw: String?): RepeatMode {
        if (raw.isNullOrBlank()) return RepeatMode.OFF
        return runCatching { RepeatMode.valueOf(raw) }.getOrDefault(RepeatMode.OFF)
    }

    private fun decodeReplayGainMode(raw: String?): ReplayGainMode {
        if (raw.isNullOrBlank()) return ReplayGainMode.TRACK
        return runCatching { ReplayGainMode.valueOf(raw) }.getOrDefault(ReplayGainMode.TRACK)
    }

    private fun decodeVisualStyle(raw: String?): AstralVisualStyle {
        if (raw.isNullOrBlank()) return AstralVisualStyle.LIQUID_GLASS
        return runCatching { AstralVisualStyle.valueOf(raw) }.getOrDefault(AstralVisualStyle.LIQUID_GLASS)
    }

    private fun decodeFontScale(raw: String?): AstralFontScale {
        if (raw.isNullOrBlank()) return AstralFontScale.MEDIUM
        return runCatching { AstralFontScale.valueOf(raw) }.getOrDefault(AstralFontScale.MEDIUM)
    }

    private fun decodeStreamQuality(
        raw: String?,
        fallback: StreamAudioQuality,
    ): StreamAudioQuality {
        if (raw.isNullOrBlank()) return fallback
        return runCatching { StreamAudioQuality.valueOf(raw) }.getOrDefault(fallback)
    }

    private fun normalizeFolderPath(raw: String): String? {
        val normalized = AudioFileFilter.normalizePath(raw)
        return normalized.takeIf { it.isNotEmpty() }
    }

    private fun decodeCustomEqPresets(raw: String?): List<EqPreset> {
        if (raw.isNullOrBlank()) return emptyList()
        val decoded = runCatching { json.decodeFromString<List<EqPreset>>(raw) }.getOrNull() ?: return emptyList()
        return decoded.mapNotNull { preset ->
            val name = preset.name.trim()
            if (name.isEmpty()) {
                null
            } else {
                preset.copy(
                    id = preset.id.trim().ifBlank { "custom_${name.hashCode()}" },
                    name = name,
                    bandGainsDb = List(EqConstants.BAND_COUNT) { idx ->
                        (preset.bandGainsDb.getOrNull(idx) ?: 0f)
                            .coerceIn(EqConstants.MIN_BAND_GAIN_DB, EqConstants.MAX_BAND_GAIN_DB)
                    },
                    preampDb = preset.preampDb.coerceIn(EqConstants.MIN_PREAMP_DB, EqConstants.MAX_PREAMP_DB),
                )
            }
        }
    }

    companion object {
        private const val MAX_TRACK_LAST_PLAYED_ENTRIES = 250
        private const val MAX_PLAY_HISTORY_SNAPSHOTS = 200
        const val MAX_SEARCH_HISTORY = 10
        private val MULTI_SPACE_REGEX = Regex("""\s+""")

        fun normalizeSearchHistoryDisplay(raw: String): String {
            return Normalizer.normalize(raw, Normalizer.Form.NFKC)
                .trim()
                .replace(MULTI_SPACE_REGEX, " ")
        }

        fun normalizeSearchHistoryKey(raw: String): String {
            return normalizeSearchHistoryDisplay(raw).lowercase(Locale.ROOT)
        }

        fun updateSearchHistoryLru(
            existing: List<String>,
            newQuery: String,
            maxSize: Int = MAX_SEARCH_HISTORY,
        ): List<String> {
            val clean = normalizeSearchHistoryDisplay(newQuery)
            val targetKey = normalizeSearchHistoryKey(clean)
            if (targetKey.isEmpty() || maxSize <= 0) return existing.take(maxSize.coerceAtLeast(0))
            val seen = HashSet<String>()
            seen.add(targetKey)
            val tail = ArrayList<String>(existing.size)
            for (item in existing) {
                val itemDisplay = normalizeSearchHistoryDisplay(item)
                val itemKey = normalizeSearchHistoryKey(itemDisplay)
                if (itemKey.isNotEmpty() && seen.add(itemKey)) {
                    tail.add(itemDisplay)
                }
            }
            return (listOf(clean) + tail).take(maxSize)
        }

        fun snapPlaybackSpeed(speed: Float): Float {
            if (!speed.isFinite()) return 1.0f
            return ((speed.coerceIn(0.5f, 2.0f) * 4f).roundToInt() / 4f).coerceIn(0.5f, 2.0f)
        }

        private inline fun <reified T : Enum<T>> decodeEnum(raw: String?, fallback: T): T {
            if (raw.isNullOrBlank()) return fallback
            return runCatching { enumValueOf<T>(raw) }.getOrDefault(fallback)
        }

        internal fun readTrackSortOrder(prefs: Preferences): TrackSortOrder =
            decodeEnum(prefs[Keys.LIBRARY_TRACK_SORT_ORDER], TrackSortOrder.DATE_ADDED_DESC)

        internal suspend fun saveTrackSortOrder(store: DataStore<Preferences>, order: TrackSortOrder) {
            store.edit { it[Keys.LIBRARY_TRACK_SORT_ORDER] = order.name }
        }

        internal fun readAlbumSortOrder(prefs: Preferences): AlbumSortOrder =
            decodeEnum(prefs[Keys.LIBRARY_ALBUM_SORT_ORDER], AlbumSortOrder.TITLE_ASC)

        internal suspend fun saveAlbumSortOrder(store: DataStore<Preferences>, order: AlbumSortOrder) {
            store.edit { it[Keys.LIBRARY_ALBUM_SORT_ORDER] = order.name }
        }

        internal fun readArtistSortOrder(prefs: Preferences): ArtistSortOrder =
            decodeEnum(prefs[Keys.LIBRARY_ARTIST_SORT_ORDER], ArtistSortOrder.NAME_ASC)

        internal suspend fun saveArtistSortOrder(store: DataStore<Preferences>, order: ArtistSortOrder) {
            store.edit { it[Keys.LIBRARY_ARTIST_SORT_ORDER] = order.name }
        }
    }

    private object Keys {
        val VISUAL_STYLE = stringPreferencesKey("visual_style")
        val FONT_SCALE = stringPreferencesKey("font_scale")
        val USE_PURE_BLACK = booleanPreferencesKey("use_pure_black")
        val DYNAMIC_ARTWORK_ACCENT = booleanPreferencesKey("dynamic_artwork_accent")
        val FULLSCREEN_ARTWORK_BACKDROP = booleanPreferencesKey("fullscreen_artwork_backdrop")
        val CUSTOM_PLAYER_BACKDROP_URI = stringPreferencesKey("custom_player_backdrop_uri")
        val CUSTOM_APP_WALLPAPER_URI = stringPreferencesKey("custom_app_wallpaper_uri")
        val HAS_REQUESTED_AUDIO_PERMISSION = booleanPreferencesKey("has_requested_audio_permission")
        val MIN_DURATION_SECONDS = intPreferencesKey("min_duration_seconds")
        val INCLUDED_FOLDERS = stringSetPreferencesKey("included_folders")
        val EXCLUDED_FOLDERS = stringSetPreferencesKey("excluded_folders")
        val PAUSE_ON_HEADSET_DISCONNECT = booleanPreferencesKey("pause_on_headset_disconnect")
        val RESUME_ON_HEADSET_CONNECT = booleanPreferencesKey("resume_on_headset_connect")
        val BROADCAST_PLAYBACK_STATUS = booleanPreferencesKey("broadcast_playback_status")
        val SPLIT_MULTI_ARTISTS = booleanPreferencesKey("split_multi_artists")
        val CROSSFADE_SECONDS = intPreferencesKey("crossfade_seconds")
        val REMEMBER_LAST_QUEUE = booleanPreferencesKey("remember_last_queue")
        val LAST_QUEUE_IDS_JSON = stringPreferencesKey("last_queue_ids_json")
        val LAST_ORIGINAL_QUEUE_IDS_JSON = stringPreferencesKey("last_original_queue_ids_json")
        val LAST_QUEUE_TIERS_JSON = stringPreferencesKey("last_queue_tiers_json")
        val LAST_ORIGINAL_QUEUE_TIERS_JSON = stringPreferencesKey("last_original_queue_tiers_json")
        val LAST_QUEUE_INDEX = intPreferencesKey("last_queue_index")
        val LAST_TRACK_ID = stringPreferencesKey("last_track_id")
        val LAST_POSITION_MS = longPreferencesKey("last_position_ms")
        val LAST_SHUFFLE_ENABLED = booleanPreferencesKey("last_shuffle_enabled")
        val LAST_REPEAT_MODE = stringPreferencesKey("last_repeat_mode")
        val LAST_SOURCE_LABEL = stringPreferencesKey("last_source_label")
        val LAST_SCAN_EPOCH_MS = longPreferencesKey("last_scan_epoch_ms")
        val EQ_ENABLED = booleanPreferencesKey("eq_enabled")
        val EQ_PRESET_ID = stringPreferencesKey("eq_preset_id")
        val EQ_BANDS_JSON = stringPreferencesKey("eq_bands_json")
        val EQ_PREAMP_DB = floatPreferencesKey("eq_preamp_db")
        val CUSTOM_EQ_PRESETS_JSON = stringPreferencesKey("custom_eq_presets_json")
        val AUDIO_BOOST_PERCENT = intPreferencesKey("audio_boost_percent")
        val REPLAY_GAIN_ENABLED = booleanPreferencesKey("replay_gain_enabled")
        val REPLAY_GAIN_MODE = stringPreferencesKey("replay_gain_mode")
        val PLAYBACK_SPEED = floatPreferencesKey("playback_speed")
        val PRESERVE_PITCH = booleanPreferencesKey("preserve_pitch")
        val SKIP_SILENCE_ENABLED = booleanPreferencesKey("skip_silence_enabled")
        val TOTAL_LISTENED_MS = longPreferencesKey("total_listened_ms")
        val USB_DAC_BIT_PERFECT = booleanPreferencesKey("usb_dac_bit_perfect")
        val ONLINE_LYRICS_ENABLED = booleanPreferencesKey("online_lyrics_enabled")
        val YT_MUSIC_ENABLED = booleanPreferencesKey("yt_music_enabled")
        val YT_AUDIO_QUALITY_WIFI = stringPreferencesKey("yt_audio_quality_wifi")
        val YT_AUDIO_QUALITY_CELLULAR = stringPreferencesKey("yt_audio_quality_cellular")
        val CACHED_YT_STREAMS_JSON = stringPreferencesKey("cached_yt_streams_json")
        val TRACK_LAST_PLAYED_JSON = stringPreferencesKey("track_last_played_json")
        val PLAY_HISTORY_SNAPSHOTS_JSON = stringPreferencesKey("play_history_snapshots_json")
        val SAVE_SEARCH_HISTORY = booleanPreferencesKey("save_search_history")
        val SEARCH_HISTORY_JSON = stringPreferencesKey("search_history_json")
        val IGNORED_UPDATE_VERSION = stringPreferencesKey("ignored_update_version")
        val LIBRARY_TRACK_SORT_ORDER = stringPreferencesKey("library_track_sort_order")
        val LIBRARY_ALBUM_SORT_ORDER = stringPreferencesKey("library_album_sort_order")
        val LIBRARY_ARTIST_SORT_ORDER = stringPreferencesKey("library_artist_sort_order")
    }
}
