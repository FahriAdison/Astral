package com.fahriadison.astral.core.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.fahriadison.astral.core.model.AstralVisualStyle
import com.fahriadison.astral.core.model.RepeatMode
import com.fahriadison.astral.core.source.AudioFileFilter
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.IOException

private val Context.astralDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "astral_preferences",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

class UserPreferencesRepository(context: Context) {

    private val dataStore = context.applicationContext.astralDataStore
    private val json = Json { ignoreUnknownKeys = true }

    val preferences: Flow<UserPreferences> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { prefs ->
            UserPreferences(
                visualStyle = decodeVisualStyle(prefs[Keys.VISUAL_STYLE]),
                usePureBlack = prefs[Keys.USE_PURE_BLACK] ?: false,
                dynamicArtworkAccent = prefs[Keys.DYNAMIC_ARTWORK_ACCENT] ?: true,
                hasRequestedAudioPermission = prefs[Keys.HAS_REQUESTED_AUDIO_PERMISSION] ?: false,
                minDurationSeconds = prefs[Keys.MIN_DURATION_SECONDS] ?: 15,
                includedFolders = prefs[Keys.INCLUDED_FOLDERS] ?: emptySet(),
                excludedFolders = prefs[Keys.EXCLUDED_FOLDERS] ?: emptySet(),
                pauseOnHeadsetDisconnect = prefs[Keys.PAUSE_ON_HEADSET_DISCONNECT] ?: true,
                gaplessPlayback = prefs[Keys.GAPLESS_PLAYBACK] ?: true,
                rememberLastQueue = prefs[Keys.REMEMBER_LAST_QUEUE] ?: true,
                lastQueueTrackIds = decodeQueue(prefs[Keys.LAST_QUEUE_IDS_JSON]),
                lastOriginalQueueTrackIds = decodeQueue(prefs[Keys.LAST_ORIGINAL_QUEUE_IDS_JSON]),
                lastQueueIndex = prefs[Keys.LAST_QUEUE_INDEX] ?: 0,
                lastTrackId = prefs[Keys.LAST_TRACK_ID],
                lastPositionMs = prefs[Keys.LAST_POSITION_MS] ?: 0L,
                lastShuffleEnabled = prefs[Keys.LAST_SHUFFLE_ENABLED] ?: false,
                lastRepeatMode = decodeRepeatMode(prefs[Keys.LAST_REPEAT_MODE]),
                lastSourceLabel = prefs[Keys.LAST_SOURCE_LABEL] ?: "LIBRARY",
                lastScanEpochMs = prefs[Keys.LAST_SCAN_EPOCH_MS] ?: 0L,
            )
        }

    suspend fun setVisualStyle(style: AstralVisualStyle) {
        dataStore.edit { it[Keys.VISUAL_STYLE] = style.name }
    }

    suspend fun setUsePureBlack(enabled: Boolean) {
        dataStore.edit { it[Keys.USE_PURE_BLACK] = enabled }
    }

    suspend fun setDynamicArtworkAccent(enabled: Boolean) {
        dataStore.edit { it[Keys.DYNAMIC_ARTWORK_ACCENT] = enabled }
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

    suspend fun setGaplessPlayback(enabled: Boolean) {
        dataStore.edit { it[Keys.GAPLESS_PLAYBACK] = enabled }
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

    private fun clearSessionKeys(prefs: androidx.datastore.preferences.core.MutablePreferences) {
        prefs.remove(Keys.LAST_QUEUE_IDS_JSON)
        prefs.remove(Keys.LAST_ORIGINAL_QUEUE_IDS_JSON)
        prefs.remove(Keys.LAST_QUEUE_INDEX)
        prefs.remove(Keys.LAST_TRACK_ID)
        prefs.remove(Keys.LAST_POSITION_MS)
    }

    suspend fun setLastScanEpochMs(epochMs: Long) {
        dataStore.edit { it[Keys.LAST_SCAN_EPOCH_MS] = epochMs }
    }

    private fun decodeQueue(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<String>>(raw) }.getOrDefault(emptyList())
    }

    private fun decodeRepeatMode(raw: String?): RepeatMode {
        if (raw.isNullOrBlank()) return RepeatMode.OFF
        return runCatching { RepeatMode.valueOf(raw) }.getOrDefault(RepeatMode.OFF)
    }

    private fun decodeVisualStyle(raw: String?): AstralVisualStyle {
        if (raw.isNullOrBlank()) return AstralVisualStyle.LIQUID_GLASS
        return runCatching { AstralVisualStyle.valueOf(raw) }.getOrDefault(AstralVisualStyle.LIQUID_GLASS)
    }

    private fun normalizeFolderPath(raw: String): String? {
        val normalized = AudioFileFilter.normalizePath(raw)
        return normalized.takeIf { it.isNotEmpty() }
    }

    private object Keys {
        val VISUAL_STYLE = stringPreferencesKey("visual_style")
        val USE_PURE_BLACK = booleanPreferencesKey("use_pure_black")
        val DYNAMIC_ARTWORK_ACCENT = booleanPreferencesKey("dynamic_artwork_accent")
        val HAS_REQUESTED_AUDIO_PERMISSION = booleanPreferencesKey("has_requested_audio_permission")
        val MIN_DURATION_SECONDS = intPreferencesKey("min_duration_seconds")
        val INCLUDED_FOLDERS = stringSetPreferencesKey("included_folders")
        val EXCLUDED_FOLDERS = stringSetPreferencesKey("excluded_folders")
        val PAUSE_ON_HEADSET_DISCONNECT = booleanPreferencesKey("pause_on_headset_disconnect")
        val GAPLESS_PLAYBACK = booleanPreferencesKey("gapless_playback")
        val REMEMBER_LAST_QUEUE = booleanPreferencesKey("remember_last_queue")
        val LAST_QUEUE_IDS_JSON = stringPreferencesKey("last_queue_ids_json")
        val LAST_ORIGINAL_QUEUE_IDS_JSON = stringPreferencesKey("last_original_queue_ids_json")
        val LAST_QUEUE_INDEX = intPreferencesKey("last_queue_index")
        val LAST_TRACK_ID = stringPreferencesKey("last_track_id")
        val LAST_POSITION_MS = longPreferencesKey("last_position_ms")
        val LAST_SHUFFLE_ENABLED = booleanPreferencesKey("last_shuffle_enabled")
        val LAST_REPEAT_MODE = stringPreferencesKey("last_repeat_mode")
        val LAST_SOURCE_LABEL = stringPreferencesKey("last_source_label")
        val LAST_SCAN_EPOCH_MS = longPreferencesKey("last_scan_epoch_ms")
    }
}
