package com.fahriadison.astral.core.audio

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionToken
import com.fahriadison.astral.core.datastore.UserPreferencesRepository
import com.fahriadison.astral.core.model.AudioSpec
import com.fahriadison.astral.core.model.LyricsResult
import com.fahriadison.astral.core.model.PlaybackState
import com.fahriadison.astral.core.model.QueueEntry
import com.fahriadison.astral.core.model.QueueTier
import com.fahriadison.astral.core.model.RepeatMode
import com.fahriadison.astral.core.model.ReplayGainMode
import com.fahriadison.astral.core.model.SleepTimerState
import com.fahriadison.astral.core.model.SleepTimerType
import com.fahriadison.astral.core.model.Track
import com.fahriadison.astral.core.source.AudioFileFilter
import com.fahriadison.astral.core.source.LibraryRepository
import com.fahriadison.astral.core.source.OnlineSourceRepository
import com.fahriadison.astral.core.source.YtMusicRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import androidx.media3.datasource.HttpDataSource
import kotlinx.coroutines.runBlocking
import kotlin.math.roundToInt
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class PlaybackManager(
    private val context: Context,
    private val libraryRepository: LibraryRepository,
    private val onlineSourceRepository: OnlineSourceRepository,
    private val ytMusicRepository: YtMusicRepository,
    private val preferencesRepository: UserPreferencesRepository,
    private val audioSpecExtractor: AudioSpecExtractor,
    private val waveformExtractor: WaveformExtractor,
    private val artworkAccentExtractor: ArtworkAccentExtractor,
    private val localLyricsLoader: LocalLyricsLoader,
    private val equalizerController: AstralEqualizerController,
) {
    private val appContext = context.applicationContext
    private val scopeExceptionHandler = CoroutineExceptionHandler { _, throwable ->
        Log.e("PlaybackManager", "Uncaught coroutine error", throwable)
    }
    private val mainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + scopeExceptionHandler)
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + scopeExceptionHandler)

    private val queueEngine = QueueOrderEngine()
    private val playbackMutex = Mutex()
    private val sessionPersistMutex = Mutex()

    @Volatile
    private var lastSavedTrackId: String? = null

    @Volatile
    private var lastSavedIndex: Int = -1

    @Volatile
    private var lastSavedPositionMs: Long = -1L

    @Volatile
    private var lastSavedAtElapsedMs: Long = 0L

    private val _playbackState = MutableStateFlow(PlaybackState())
    val playbackState: StateFlow<PlaybackState> = _playbackState.asStateFlow()

    private val _playbackPositionMs = MutableStateFlow(0L)
    val playbackPositionMs: StateFlow<Long> = _playbackPositionMs.asStateFlow()

    private val _lyricsResult = MutableStateFlow(LyricsResult())
    val lyricsResult: StateFlow<LyricsResult> = _lyricsResult.asStateFlow()

    private val _sleepTimerState = MutableStateFlow(SleepTimerState())
    val sleepTimerState: StateFlow<SleepTimerState> = _sleepTimerState.asStateFlow()

    private var controller: MediaController? = null
    private var controllerDeferred: CompletableDeferred<MediaController>? = null

    private var positionTickerJob: Job? = null
    private var persistTickerJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var specJob: Job? = null
    private var waveformJob: Job? = null
    private var accentJob: Job? = null
    private var lyricsJob: Job? = null
    private var replayGainJob: Job? = null

    @Volatile
    private var dynamicAccentEnabled: Boolean = true

    @Volatile
    private var rememberLastQueueEnabled: Boolean = true

    @Volatile
    private var onlineLyricsEnabled: Boolean = true

    @Volatile
    private var replayGainEnabled: Boolean = false

    @Volatile
    private var replayGainMode: ReplayGainMode = ReplayGainMode.TRACK

    private var restoredStartPositionMs: Long = 0L
    private var lastRecordedTrackId: String? = null
    private var retriedYtEntryId: String? = null
    private var lastListenSampleElapsedMs: Long = 0L
    private var pendingListenMs: Long = 0L
    private var sleepFadePreVolume: Float? = null
    private val extractionGeneration = AtomicLong(0L)

    init {
        observeLibraryTrackUpdates()
        observePreferenceFlags()
        restoreSessionOnStartup()
    }

    fun isShuffled(): Boolean = queueEngine.currentSnapshot().isShuffled

    fun clearPlaybackError() {
        _playbackState.update { it.copy(playbackError = null) }
    }

    private fun cacheYouTubeTracksSerialized(tracks: List<Track>) {
        if (tracks.none { it.isYouTubeMusic }) return
        ioScope.launch {
            sessionPersistMutex.withLock {
                onlineSourceRepository.cacheYouTubeTracks(tracks)
            }
        }
    }

    fun playTracks(
        tracks: List<Track>,
        startIndex: Int,
        sourceLabel: String = "LIBRARY",
        shuffle: Boolean? = null,
        autoplayTracks: List<Track> = emptyList(),
    ) {
        if (tracks.isEmpty() && autoplayTracks.isEmpty()) return
        mainScope.launch {
            playbackMutex.withLock {
                playTracksLocked(tracks, startIndex, sourceLabel, shuffle, autoplayTracks)
            }
        }
    }

    private suspend fun playTracksLocked(
        tracks: List<Track>,
        startIndex: Int,
        sourceLabel: String,
        shuffle: Boolean?,
        autoplayTracks: List<Track> = emptyList(),
    ) {
        restoredStartPositionMs = 0L
        lastRecordedTrackId = null
        cacheYouTubeTracksSerialized(tracks + autoplayTracks)
        val snapshot = queueEngine.setQueue(
            tracks = tracks,
            startIndex = startIndex,
            sourceLabel = sourceLabel,
            shuffle = shuffle,
            autoplayTracks = autoplayTracks,
        )
        val activeTrack = snapshot.currentEntry?.track
        publishQueueSnapshot(snapshot, positionMs = 0L)

        val mc = awaitController() ?: return
        mc.repeatMode = toExoRepeatMode(snapshot.repeatMode)
        mc.setMediaItems(snapshot.activeQueue.map(::toMediaItem), snapshot.currentIndex.coerceAtLeast(0), 0L)
        mc.prepare()
        mc.play()
        recordActivePlayIfNeeded(activeTrack)
        triggerActiveTrackEnrichment(activeTrack, playerFormat = null)
        persistSessionNow(positionMs = 0L)
    }

    fun playNext(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        mainScope.launch {
            playbackMutex.withLock {
                val snapshotBefore = queueEngine.currentSnapshot()
                if (snapshotBefore.activeQueue.isEmpty()) {
                    playTracksLocked(tracks, 0, snapshotBefore.sourceLabel, shuffle = null)
                    return@withLock
                }
                cacheYouTubeTracksSerialized(tracks)
                val mutation = queueEngine.playNextWithInsertion(tracks)
                val snapshot = mutation.snapshot
                publishQueueSnapshot(snapshot)

                val mc = activeConnectedController()
                if (mc != null && mc.mediaItemCount > 0 && mutation.insertedCount > 0) {
                    applyIncrementalQueueInsertOrSync(mc, snapshot, mutation)
                }
                persistSessionNow()
            }
        }
    }

    fun addToQueue(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        mainScope.launch {
            playbackMutex.withLock {
                cacheYouTubeTracksSerialized(tracks)
                val snapshotBefore = queueEngine.currentSnapshot()
                val wasEmpty = snapshotBefore.activeQueue.isEmpty()
                val mutation = queueEngine.addToQueueWithInsertion(tracks)
                val snapshot = mutation.snapshot
                publishQueueSnapshot(snapshot, positionMs = if (wasEmpty) 0L else _playbackPositionMs.value)

                if (wasEmpty) {
                    restoredStartPositionMs = 0L
                    lastRecordedTrackId = null
                    val mc = awaitController() ?: return@withLock
                    val latest = queueEngine.currentSnapshot()
                    if (latest.activeQueue.isEmpty()) return@withLock
                    mc.repeatMode = toExoRepeatMode(latest.repeatMode)
                    mc.setMediaItems(
                        latest.activeQueue.map(::toMediaItem),
                        latest.currentIndex.coerceAtLeast(0),
                        0L,
                    )
                    mc.prepare()
                    triggerActiveTrackEnrichment(latest.currentEntry?.track, playerFormat = null)
                } else {
                    val mc = activeConnectedController()
                    if (mc != null && mc.mediaItemCount > 0 && mutation.insertedCount > 0) {
                        applyIncrementalQueueInsertOrSync(mc, snapshot, mutation)
                    }
                }
                persistSessionNow()
            }
        }
    }

    fun appendAutoplayTracks(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        mainScope.launch {
            playbackMutex.withLock {
                cacheYouTubeTracksSerialized(tracks)
                val wasEmpty = queueEngine.currentSnapshot().activeQueue.isEmpty()
                val mutation = queueEngine.appendAutoplayWithInsertion(tracks)
                if (mutation.insertedCount <= 0 && !wasEmpty) return@withLock
                val snapshot = mutation.snapshot
                publishQueueSnapshot(snapshot, positionMs = if (wasEmpty) 0L else _playbackPositionMs.value)

                if (wasEmpty) {
                    restoredStartPositionMs = 0L
                    lastRecordedTrackId = null
                    val mc = awaitController() ?: return@withLock
                    val latest = queueEngine.currentSnapshot()
                    if (latest.activeQueue.isEmpty()) return@withLock
                    mc.repeatMode = toExoRepeatMode(latest.repeatMode)
                    mc.setMediaItems(
                        latest.activeQueue.map(::toMediaItem),
                        latest.currentIndex.coerceAtLeast(0),
                        0L,
                    )
                    mc.prepare()
                    triggerActiveTrackEnrichment(latest.currentEntry?.track, playerFormat = null)
                } else {
                    val mc = activeConnectedController()
                    if (mc != null && mc.mediaItemCount > 0 && mutation.insertedCount > 0) {
                        applyIncrementalQueueInsertOrSync(mc, snapshot, mutation)
                    }
                }
                persistSessionNow()
            }
        }
    }

    fun replaceUpcomingWithRadio(
        expectedTrackId: String,
        radioTracks: List<Track>,
        sourceLabel: String,
    ) {
        if (radioTracks.isEmpty()) return
        mainScope.launch {
            playbackMutex.withLock {
                val before = queueEngine.currentSnapshot()
                if (before.currentEntry?.track?.id != expectedTrackId) return@withLock
                val snapshot = queueEngine.replaceUpcomingWithRadio(
                    expectedTrackId = expectedTrackId,
                    radioTracks = radioTracks,
                    sourceLabel = sourceLabel,
                )
                if (snapshot === before) return@withLock
                cacheYouTubeTracksSerialized(radioTracks)
                publishQueueSnapshot(snapshot)
                activeConnectedController()?.let { mc ->
                    if (mc.mediaItemCount > 0) {
                        syncAroundActiveItem(mc, snapshot)
                    }
                }
                persistSessionNow()
            }
        }
    }

    fun reorderQueue(fromIndex: Int, toIndex: Int) {
        mainScope.launch {
            playbackMutex.withLock {
                val snapshot = queueEngine.reorder(fromIndex, toIndex)
                publishQueueSnapshot(snapshot)

                val mc = activeConnectedController()
                if (mc != null && fromIndex in 0 until mc.mediaItemCount && toIndex in 0 until mc.mediaItemCount) {
                    mc.moveMediaItem(fromIndex, toIndex)
                }
                persistSessionNow()
            }
        }
    }

    fun removeFromQueue(index: Int) {
        mainScope.launch {
            playbackMutex.withLock {
                val result = queueEngine.removeAt(index)
                applyQueueRemovalLocked(index, result)
            }
        }
    }

    fun removeFromQueueByEntryId(
        entryId: String,
        onRemoved: (RemovedQueueEntry) -> Unit = {},
    ) {
        mainScope.launch {
            var removedEntry: RemovedQueueEntry? = null
            playbackMutex.withLock {
                val currentIdx = queueEngine.currentSnapshot().activeQueue.indexOfFirst { it.entryId == entryId }
                if (currentIdx < 0) return@withLock
                val result = queueEngine.removeAt(currentIdx)
                removedEntry = result.removedEntry
                applyQueueRemovalLocked(currentIdx, result)
            }
            removedEntry?.let(onRemoved)
        }
    }

    fun restoreQueueEntry(removed: RemovedQueueEntry) {
        mainScope.launch {
            playbackMutex.withLock {
                val mutation = queueEngine.restoreEntry(removed)
                if (mutation.insertedCount <= 0 || mutation.insertedAt < 0) return@withLock
                val snapshot = mutation.snapshot
                publishQueueSnapshot(snapshot, positionMs = _playbackPositionMs.value)
                val mc = activeConnectedController()
                val restoredEntry = snapshot.activeQueue.getOrNull(mutation.insertedAt)
                if (mc != null && restoredEntry != null) {
                    val insertIdx = mutation.insertedAt.coerceIn(0, mc.mediaItemCount)
                    mc.addMediaItem(insertIdx, toMediaItem(restoredEntry))
                    if (mc.playbackState == Player.STATE_IDLE && snapshot.activeQueue.isNotEmpty()) {
                        mc.prepare()
                    }
                }
                lastSavedAtElapsedMs = 0L
                persistSessionNow()
            }
        }
    }

    private fun applyQueueRemovalLocked(removedIndex: Int, result: QueueRemoveResult) {
        val snapshot = result.snapshot
        publishQueueSnapshot(
            snapshot,
            positionMs = if (result.removedActiveTrack) 0L else _playbackPositionMs.value,
        )

        val mc = activeConnectedController()
        if (mc != null) {
            if (snapshot.activeQueue.isEmpty()) {
                mc.stop()
                mc.clearMediaItems()
            } else if (removedIndex in 0 until mc.mediaItemCount) {
                mc.removeMediaItem(removedIndex)
            }
        }
        if (result.removedActiveTrack || snapshot.activeQueue.isEmpty()) {
            restoredStartPositionMs = 0L
            lastRecordedTrackId = null
            triggerActiveTrackEnrichment(snapshot.currentEntry?.track, playerFormat = null)
        }
        if (snapshot.activeQueue.isEmpty()) {
            stopTickers()
            ioScope.launch {
                sessionPersistMutex.withLock {
                    preferencesRepository.clearPlaybackSession()
                }
            }
        } else {
            persistSessionNow()
        }
    }

    fun clearQueue() {
        mainScope.launch {
            playbackMutex.withLock {
                clearQueueLocked()
            }
        }
    }

    private fun clearQueueLocked() {
        val snapshot = queueEngine.clear()
        restoredStartPositionMs = 0L
        lastRecordedTrackId = null
        stopTickers()
        specJob?.cancel()
        waveformJob?.cancel()
        accentJob?.cancel()
        lyricsJob?.cancel()
        replayGainJob?.cancel()
        equalizerController.setReplayGain(enabled = false, gainDb = 0f)
        cancelSleepTimer()
        _lyricsResult.value = LyricsResult()
        _playbackPositionMs.value = 0L
        _playbackState.value = PlaybackState(
            isShuffled = snapshot.isShuffled,
            repeatMode = snapshot.repeatMode,
            sourceLabel = snapshot.sourceLabel,
        )
        activeConnectedController()?.let { mc ->
            mc.stop()
            mc.clearMediaItems()
        }
        ioScope.launch {
            sessionPersistMutex.withLock {
                preferencesRepository.clearPlaybackSession()
            }
        }
    }

    fun playQueueItemAt(index: Int) {
        mainScope.launch {
            playbackMutex.withLock {
                val before = queueEngine.currentSnapshot()
                if (index !in before.activeQueue.indices) return@withLock
                val snapshot = queueEngine.setCurrentIndex(index)
                val entry = snapshot.currentEntry ?: return@withLock
                restoredStartPositionMs = 0L
                lastRecordedTrackId = null
                publishQueueSnapshot(snapshot, positionMs = 0L)

                val mc = awaitController() ?: return@withLock
                val latest = queueEngine.currentSnapshot()
                if (latest.activeQueue.isEmpty()) return@withLock
                val targetIndex = latest.activeQueue.indexOfFirst { it.entryId == entry.entryId }
                    .takeIf { it >= 0 }
                    ?: latest.currentIndex.coerceIn(0, latest.activeQueue.lastIndex)

                if (mc.mediaItemCount != latest.activeQueue.size) {
                    mc.repeatMode = toExoRepeatMode(latest.repeatMode)
                    mc.setMediaItems(latest.activeQueue.map(::toMediaItem), targetIndex, 0L)
                    mc.prepare()
                } else {
                    mc.seekTo(targetIndex, 0L)
                }
                mc.play()
                recordActivePlayIfNeeded(entry.track)
                triggerActiveTrackEnrichment(entry.track, playerFormat = null)
                persistSessionNow(positionMs = 0L)
            }
        }
    }

    fun togglePlayPause() {
        mainScope.launch {
            playbackMutex.withLock {
                val snapshot = queueEngine.currentSnapshot()
                if (snapshot.activeQueue.isEmpty()) return@withLock

                val mc = awaitController() ?: return@withLock
                val latest = queueEngine.currentSnapshot()
                if (latest.activeQueue.isEmpty()) return@withLock
                if (mc.mediaItemCount == 0) {
                    val startIndex = latest.currentIndex.coerceIn(0, latest.activeQueue.lastIndex)
                    val startPos = restoredStartPositionMs.coerceAtLeast(0L)
                    mc.repeatMode = toExoRepeatMode(latest.repeatMode)
                    mc.setMediaItems(latest.activeQueue.map(::toMediaItem), startIndex, startPos)
                    mc.prepare()
                    mc.play()
                    recordActivePlayIfNeeded(latest.currentEntry?.track)
                    return@withLock
                }

                if (mc.isPlaying) {
                    mc.pause()
                } else {
                    _playbackState.update { it.copy(playbackError = null) }
                    if (mc.playbackState == Player.STATE_IDLE) {
                        mc.prepare()
                    } else if (mc.playbackState == Player.STATE_ENDED) {
                        lastRecordedTrackId = null
                        mc.seekTo(latest.currentIndex.coerceIn(0, latest.activeQueue.lastIndex), 0L)
                    }
                    mc.play()
                }
            }
        }
    }

    fun skipToNext() {
        mainScope.launch {
            playbackMutex.withLock {
                val snapshot = queueEngine.currentSnapshot()
                if (snapshot.activeQueue.isEmpty()) return@withLock
                val mc = awaitController() ?: return@withLock
                val latest = queueEngine.currentSnapshot()
                if (latest.activeQueue.isEmpty()) return@withLock
                if (mc.mediaItemCount == 0) {
                    val startIndex = latest.currentIndex.coerceIn(0, latest.activeQueue.lastIndex)
                    mc.repeatMode = toExoRepeatMode(latest.repeatMode)
                    mc.setMediaItems(latest.activeQueue.map(::toMediaItem), startIndex, 0L)
                    mc.prepare()
                }
                if (mc.hasNextMediaItem()) {
                    mc.seekToNextMediaItem()
                    mc.play()
                } else if (latest.repeatMode == RepeatMode.ALL && latest.activeQueue.isNotEmpty()) {
                    lastRecordedTrackId = null
                    mc.seekTo(0, 0L)
                    mc.play()
                }
            }
        }
    }

    fun skipToPrevious() {
        mainScope.launch {
            playbackMutex.withLock {
                val snapshot = queueEngine.currentSnapshot()
                if (snapshot.activeQueue.isEmpty()) return@withLock
                val mc = awaitController() ?: return@withLock
                val latest = queueEngine.currentSnapshot()
                if (latest.activeQueue.isEmpty()) return@withLock
                if (mc.mediaItemCount == 0) {
                    val startIndex = latest.currentIndex.coerceIn(0, latest.activeQueue.lastIndex)
                    mc.repeatMode = toExoRepeatMode(latest.repeatMode)
                    mc.setMediaItems(latest.activeQueue.map(::toMediaItem), startIndex, 0L)
                    mc.prepare()
                    mc.play()
                    return@withLock
                }
                mc.seekToPrevious()
                mc.play()
            }
        }
    }

    fun seekToFraction(fraction: Float) {
        val duration = _playbackState.value.durationMs
        if (duration <= 0L) return
        val targetMs = (fraction.coerceIn(0f, 1f) * duration).toLong()
        seekToPosition(targetMs)
    }

    fun seekToPosition(positionMs: Long) {
        mainScope.launch {
            playbackMutex.withLock {
                val duration = _playbackState.value.durationMs
                val clamped = if (duration > 0L) {
                    positionMs.coerceIn(0L, duration)
                } else {
                    positionMs.coerceAtLeast(0L)
                }
                restoredStartPositionMs = clamped
                _playbackPositionMs.value = clamped
                val mc = activeConnectedController()
                if (mc != null && mc.mediaItemCount > 0) {
                    mc.seekTo(clamped)
                }
                persistSessionNow(positionMs = clamped)
            }
        }
    }

    fun toggleShuffle() {
        setShuffleEnabled(!queueEngine.currentSnapshot().isShuffled)
    }

    fun setShuffleEnabled(enabled: Boolean) {
        mainScope.launch {
            playbackMutex.withLock {
                val current = queueEngine.currentSnapshot()
                if (current.isShuffled == enabled) return@withLock
                val snapshot = queueEngine.setShuffleEnabled(enabled)
                publishQueueSnapshot(snapshot)

                val mc = activeConnectedController()
                if (mc != null && mc.mediaItemCount > 0 && snapshot.activeQueue.isNotEmpty()) {
                    syncAroundActiveItem(mc, snapshot)
                }
                persistSessionNow()
            }
        }
    }

    fun cycleRepeatMode() {
        mainScope.launch {
            playbackMutex.withLock {
                val snapshot = queueEngine.cycleRepeatMode()
                publishQueueSnapshot(snapshot)
                activeConnectedController()?.repeatMode = toExoRepeatMode(snapshot.repeatMode)
                persistSessionNow()
            }
        }
    }

    fun setRepeatModeFromExternal(exoRepeatMode: Int) {
        mainScope.launch {
            playbackMutex.withLock {
                val mapped = fromExoRepeatMode(exoRepeatMode)
                if (queueEngine.currentSnapshot().repeatMode == mapped) return@withLock
                val snapshot = queueEngine.setRepeatMode(mapped)
                publishQueueSnapshot(snapshot)
                persistSessionNow()
            }
        }
    }

    @OptIn(UnstableApi::class)
    fun onPlayerAudioFormatChanged(trackId: String?, format: Format) {
        if (trackId.isNullOrBlank()) return
        val currentTrack = queueEngine.currentSnapshot().currentEntry?.track ?: return
        if (currentTrack.id != trackId) return
        triggerAudioSpecOnly(currentTrack, format)
    }

    fun onAudioTrackConfigResolved(
        trackId: String?,
        sampleRateHz: Int?,
        channelCount: Int?,
    ) {
        if (trackId.isNullOrBlank()) return
        val validRate = sampleRateHz?.takeIf { it > 0 }
        val validChannels = channelCount?.takeIf { it > 0 }
        if (validRate == null && validChannels == null) return
        val currentTrack = queueEngine.currentSnapshot().currentEntry?.track ?: return
        if (currentTrack.id != trackId) return
        _playbackState.update { state ->
            if (state.currentTrack?.id != trackId) return@update state
            val cur = state.activeAudioSpec ?: currentTrack.audioSpec ?: AudioSpec(
                codec = AudioFileFilter.inferCodecLabel(
                    fileNameOrPath = currentTrack.uri,
                    mimeType = currentTrack.mimeType,
                ),
            )
            val nextRate = cur.sampleRateHz ?: validRate
            val nextChannels = cur.channelCount ?: validChannels
            if (nextRate == cur.sampleRateHz && nextChannels == cur.channelCount) {
                state
            } else {
                state.copy(
                    activeAudioSpec = cur.copy(
                        sampleRateHz = nextRate,
                        channelCount = nextChannels,
                    ),
                )
            }
        }
    }

    fun flushSessionPosition() {
        val pos = activeConnectedController()?.currentPosition?.takeIf { it >= 0L }
            ?: _playbackPositionMs.value
        persistSessionNow(positionMs = pos)
    }

    fun flushSessionBlocking(positionMs: Long) {
        if (_playbackState.value.isPlaying) {
            sampleListenDeltaLocked()
        }
        val flushedListen = drainPendingListenMs()
        val snapshot = queueEngine.currentSnapshot()
        val hasQueueToSave = snapshot.activeQueue.isNotEmpty() && rememberLastQueueEnabled
        if (!hasQueueToSave && flushedListen <= 0L) return

        val safePos = positionMs.coerceAtLeast(0L)
        val currentIndex = snapshot.currentIndex.coerceAtLeast(0)
        val trackId = snapshot.currentEntry?.track?.id
        val nowElapsed = SystemClock.elapsedRealtime()
        val sessionUnchangedRecently = trackId == lastSavedTrackId &&
            currentIndex == lastSavedIndex &&
            kotlin.math.abs(safePos - lastSavedPositionMs) < 1_500L &&
            (nowElapsed - lastSavedAtElapsedMs) < 2_500L
        val shouldPersistSession = hasQueueToSave && !sessionUnchangedRecently
        if (!shouldPersistSession && flushedListen <= 0L) return

        runBlocking(Dispatchers.IO) {
            withTimeoutOrNull(280L) {
                if (flushedListen > 0L) {
                    preferencesRepository.addListenedMs(flushedListen)
                }
                if (shouldPersistSession) {
                    sessionPersistMutex.withLock {
                        if (!rememberLastQueueEnabled) return@withLock
                        preferencesRepository.saveLastPlaybackSession(
                            queueTrackIds = snapshot.activeQueue.map { it.track.id },
                            originalQueueTrackIds = snapshot.originalOrder.map { it.track.id },
                            queueTiers = snapshot.activeQueue.map { it.tier },
                            originalQueueTiers = snapshot.originalOrder.map { it.tier },
                            currentIndex = currentIndex,
                            trackId = trackId,
                            positionMs = safePos,
                            isShuffled = snapshot.isShuffled,
                            repeatMode = snapshot.repeatMode,
                            sourceLabel = snapshot.sourceLabel,
                        )
                        lastSavedTrackId = trackId
                        lastSavedIndex = currentIndex
                        lastSavedPositionMs = safePos
                        lastSavedAtElapsedMs = SystemClock.elapsedRealtime()
                    }
                }
            }
        }
    }

    fun startSleepTimerMinutes(minutes: Int) {
        val safeMinutes = minutes.coerceIn(1, 360)
        sleepTimerJob?.cancel()
        val totalMs = safeMinutes * 60_000L
        val deadline = SystemClock.elapsedRealtime() + totalMs
        _sleepTimerState.value = SleepTimerState(
            type = SleepTimerType.DURATION,
            deadlineElapsedMs = deadline,
            durationMinutes = safeMinutes,
        )
        sleepTimerJob = mainScope.launch {
            val fadeWindowMs = minOf(12_000L, totalMs / 3L)
            var mcRef: MediaController? = null
            try {
                val preFadeDelay = (totalMs - fadeWindowMs).coerceAtLeast(0L)
                if (preFadeDelay > 0L) {
                    delay(preFadeDelay)
                }
                val mc = activeConnectedController()
                if (mc != null && mc.isPlaying && fadeWindowMs >= 1_000L) {
                    mcRef = mc
                    val initialVolume = (sleepFadePreVolume ?: mc.volume).coerceIn(0.05f, 1f)
                    sleepFadePreVolume = initialVolume
                    val stepMs = 150L
                    val steps = (fadeWindowMs / stepMs).toInt().coerceAtLeast(1)
                    for (step in 1..steps) {
                        val remaining = deadline - SystemClock.elapsedRealtime()
                        if (remaining <= 0L) break
                        val ratio = (1f - step.toFloat() / steps.toFloat()).coerceIn(0f, 1f)
                        mc.volume = initialVolume * ratio
                        delay(minOf(stepMs, remaining))
                    }
                } else {
                    val remaining = (deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
                    if (remaining > 0L) delay(remaining)
                }
                activeConnectedController()?.let { player ->
                    if (player.isPlaying) {
                        player.pause()
                    }
                }
                _sleepTimerState.value = SleepTimerState()
            } finally {
                val vol = sleepFadePreVolume
                if (vol != null) {
                    val targetMc = mcRef ?: activeConnectedController()
                    if (targetMc != null) {
                        runCatching { targetMc.volume = vol }
                    }
                    sleepFadePreVolume = null
                }
            }
        }
    }

    fun startSleepTimerEndOfTrack() {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        restoreFadeVolumeIfNeeded()
        _sleepTimerState.value = SleepTimerState(type = SleepTimerType.END_OF_TRACK)
    }

    fun cancelSleepTimer() {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        restoreFadeVolumeIfNeeded()
        _sleepTimerState.value = SleepTimerState()
    }

    private fun restoreFadeVolumeIfNeeded() {
        val prevVol = sleepFadePreVolume ?: return
        sleepFadePreVolume = null
        activeConnectedController()?.let { mc ->
            runCatching { mc.volume = prevVol }
        }
    }

    @OptIn(UnstableApi::class)
    suspend fun buildPlaybackResumptionItems(): MediaSession.MediaItemsWithStartPosition {
        return playbackMutex.withLock {
            var snapshot = queueEngine.currentSnapshot()
            var startPos = restoredStartPositionMs
            if (snapshot.activeQueue.isEmpty()) {
                val prefs = preferencesRepository.preferences.first()
                replayGainEnabled = prefs.replayGainEnabled
                replayGainMode = prefs.replayGainMode
                if (prefs.rememberLastQueue && prefs.lastQueueTrackIds.isNotEmpty()) {
                    val (activeTracks, activeTiers) = resolveTracksWithTiers(
                        prefs.lastQueueTrackIds,
                        prefs.lastQueueTiers,
                    )
                    val (originalTracks, originalTiers) = resolveTracksWithTiers(
                        prefs.lastOriginalQueueTrackIds,
                        prefs.lastOriginalQueueTiers,
                    )
                    if (activeTracks.isNotEmpty()) {
                        val idx = resolveRestoredIndex(activeTracks, prefs.lastQueueIndex, prefs.lastTrackId)
                        snapshot = queueEngine.restore(
                            activeTracks = activeTracks,
                            originalTracks = originalTracks,
                            currentIndex = idx,
                            isShuffled = prefs.lastShuffleEnabled,
                            repeatMode = prefs.lastRepeatMode,
                            sourceLabel = prefs.lastSourceLabel,
                            activeTiers = activeTiers,
                            originalTiers = originalTiers,
                        )
                        val trackChanged = prefs.lastTrackId != null &&
                            activeTracks.none { it.id == prefs.lastTrackId }
                        val dur = snapshot.currentEntry?.track?.durationMs?.coerceAtLeast(0L) ?: 0L
                        startPos = if (trackChanged) {
                            0L
                        } else if (dur > 0L) {
                            prefs.lastPositionMs.coerceIn(0L, dur)
                        } else {
                            prefs.lastPositionMs.coerceAtLeast(0L)
                        }
                        restoredStartPositionMs = startPos
                        publishQueueSnapshot(snapshot, positionMs = startPos)
                        applyReplayGainImmediate(snapshot.currentEntry?.track)
                    }
                }
            }
            val items = snapshot.activeQueue.map(::toMediaItem)
            if (items.isEmpty()) {
                MediaSession.MediaItemsWithStartPosition(emptyList(), C.INDEX_UNSET, C.TIME_UNSET)
            } else {
                val startIndex = snapshot.currentIndex.coerceIn(0, items.lastIndex)
                val dur = snapshot.currentEntry?.track?.durationMs?.coerceAtLeast(0L) ?: 0L
                val safePos = if (dur > 0L) startPos.coerceIn(0L, dur) else startPos.coerceAtLeast(0L)
                MediaSession.MediaItemsWithStartPosition(items, startIndex, safePos)
            }
        }
    }

    private val RETRYABLE_YT_HTTP_CODES = listOf(403, 404, 410)

    private fun observeLibraryTrackUpdates() {
        mainScope.launch {
            combine(
                libraryRepository.allTracks,
                onlineSourceRepository.youtubeCachedTracks,
                onlineSourceRepository.favoriteOnlineTracks,
            ) { localTracks, ytTracks, favOnline ->
                val all: List<Track> = ArrayList<Track>(localTracks.size + ytTracks.size + favOnline.size).apply {
                    addAll(localTracks)
                    addAll(ytTracks)
                    addAll(favOnline)
                }
                all
            }.catch { e ->
                if (e is CancellationException) throw e
                emit(emptyList<Track>())
            }.collect { combinedTracks ->
                playbackMutex.withLock {
                    if (queueEngine.currentSnapshot().activeQueue.isEmpty()) return@withLock
                    if (combinedTracks.isEmpty() && !libraryRepository.hasAudioPermission()) {
                        return@withLock
                    }

                    val byId = LinkedHashMap<String, Track>(combinedTracks.size)
                    combinedTracks.forEach { byId[it.id] = it }
                    val result = queueEngine.reconcileWithLibrary(byId)
                    val updated = result.snapshot

                    if (updated.activeQueue.isEmpty()) {
                        clearQueueLocked()
                        return@withLock
                    }

                    publishQueueSnapshot(
                        updated,
                        positionMs = if (result.removedActiveTrack) 0L else _playbackPositionMs.value,
                    )

                    val mc = activeConnectedController()
                    if (mc != null && (mc.mediaItemCount != updated.activeQueue.size || result.removedActiveTrack)) {
                        syncAroundActiveItem(mc, updated)
                    }
                    val currentTrack = updated.currentEntry?.track
                    if (result.removedActiveTrack) {
                        restoredStartPositionMs = 0L
                        lastRecordedTrackId = null
                        triggerActiveTrackEnrichment(currentTrack, playerFormat = null)
                    } else if (currentTrack != null) {
                        applyReplayGainImmediate(currentTrack)
                    }
                }
            }
        }
    }

    private fun restoreSessionOnStartup() {
        mainScope.launch {
            try {
                val prefs = preferencesRepository.preferences.first()
                replayGainEnabled = prefs.replayGainEnabled
                replayGainMode = prefs.replayGainMode
                if (!prefs.rememberLastQueue || prefs.lastQueueTrackIds.isEmpty()) return@launch
                playbackMutex.withLock {
                    if (queueEngine.currentSnapshot().activeQueue.isNotEmpty()) return@withLock

                    val (activeTracks, activeTiers) = resolveTracksWithTiers(
                        prefs.lastQueueTrackIds,
                        prefs.lastQueueTiers,
                    )
                    if (activeTracks.isEmpty() || queueEngine.currentSnapshot().activeQueue.isNotEmpty()) {
                        return@withLock
                    }
                    val (originalTracks, originalTiers) = resolveTracksWithTiers(
                        prefs.lastOriginalQueueTrackIds,
                        prefs.lastOriginalQueueTiers,
                    )
                    val restoredIndex = resolveRestoredIndex(activeTracks, prefs.lastQueueIndex, prefs.lastTrackId)

                    val snapshot = queueEngine.restore(
                        activeTracks = activeTracks,
                        originalTracks = originalTracks,
                        currentIndex = restoredIndex,
                        isShuffled = prefs.lastShuffleEnabled,
                        repeatMode = prefs.lastRepeatMode,
                        sourceLabel = prefs.lastSourceLabel,
                        activeTiers = activeTiers,
                        originalTiers = originalTiers,
                    )
                    val trackMissing = prefs.lastTrackId != null &&
                        activeTracks.none { it.id == prefs.lastTrackId }
                    val restoredTrack = snapshot.currentEntry?.track
                    // Clamp to the cached stream duration when the track duration is unknown,
                    // otherwise a stale saved position could seek past the stream end.
                    val cachedStreamDur = restoredTrack
                        ?.takeIf { it.isYouTubeMusic }
                        ?.let {
                            ytMusicRepository.peekCachedStream(it.id.removePrefix("ytm:"))?.durationMs ?: 0L
                        } ?: 0L
                    val safePosition = when {
                        trackMissing || restoredTrack == null -> 0L
                        restoredTrack.durationMs > 0L -> prefs.lastPositionMs.coerceIn(0L, restoredTrack.durationMs)
                        cachedStreamDur > 0L -> prefs.lastPositionMs.coerceIn(0L, cachedStreamDur)
                        else -> 0L
                    }

                    restoredStartPositionMs = safePosition
                    publishQueueSnapshot(snapshot, positionMs = safePosition)
                    triggerActiveTrackEnrichment(restoredTrack, playerFormat = null)
                    if (restoredTrack?.isYouTubeMusic == true) {
                        val videoId = restoredTrack.uri
                            .substringAfter("astral://ytmusic/track/", missingDelimiterValue = "")
                            .ifBlank { restoredTrack.id.removePrefix("ytm:") }
                        if (videoId.isNotBlank()) {
                            ioScope.launch {
                                val cached = ytMusicRepository.peekOrHydrateCachedStream(videoId)
                                if (cached != null && cached.durationMs > 0L) {
                                    onlineSourceRepository.updateOnlineTrackDuration(restoredTrack.id, cached.durationMs)
                                    _playbackState.update { state ->
                                        if (state.currentTrack?.id == restoredTrack.id && state.durationMs <= 0L) {
                                            state.copy(durationMs = cached.durationMs)
                                        } else {
                                            state
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Non-fatal: startup session restoration can be skipped cleanly if storage is unavailable.
            }
        }
    }

    private fun activeConnectedController(): MediaController? {
        val current = controller ?: return null
        return if (current.isConnected) {
            current
        } else {
            controller = null
            null
        }
    }

    private suspend fun awaitController(): MediaController? {
        activeConnectedController()?.let { return it }
        controllerDeferred?.let { deferred ->
            val awaited = runCatching { deferred.await() }.getOrNull()
            if (awaited != null && awaited.isConnected) {
                return awaited
            }
        }

        val deferred = CompletableDeferred<MediaController>()
        controllerDeferred = deferred

        return try {
            val sessionToken = SessionToken(
                appContext,
                ComponentName(appContext, AstralPlaybackService::class.java),
            )
            val future = MediaController.Builder(appContext, sessionToken)
                .setListener(
                    object : MediaController.Listener {
                        override fun onDisconnected(mc: MediaController) {
                            if (controller === mc) {
                                controller = null
                                stopTickers()
                                _playbackState.update {
                                    it.copy(isPlaying = false, isBuffering = false)
                                }
                            }
                        }
                    },
                )
                .buildAsync()

            val built = suspendCancellableCoroutine<MediaController> { cont ->
                future.addListener(
                    {
                        try {
                            cont.resume(future.get())
                        } catch (e: Exception) {
                            cont.resumeWithException(e)
                        }
                    },
                    ContextCompat.getMainExecutor(appContext),
                )
                cont.invokeOnCancellation { future.cancel(false) }
            }
            attachControllerListener(built)
            controller = built
            deferred.complete(built)
            built
        } catch (e: CancellationException) {
            deferred.cancel(e)
            throw e
        } catch (e: Exception) {
            deferred.completeExceptionally(e)
            null
        } finally {
            if (controllerDeferred === deferred) {
                controllerDeferred = null
            }
        }
    }

    private fun attachControllerListener(mc: MediaController) {
        mc.addListener(
            object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    val currentPos = mc.currentPosition.coerceAtLeast(0L)
                    _playbackPositionMs.value = currentPos
                    _playbackState.update { state ->
                        state.copy(
                            isPlaying = isPlaying,
                            durationMs = resolveDuration(mc, state.currentTrack),
                            playbackError = if (isPlaying) null else state.playbackError,
                        )
                    }
                    if (isPlaying) {
                        startTickers()
                        recordActivePlayIfNeeded(queueEngine.currentSnapshot().currentEntry?.track)
                    } else {
                        stopTickers()
                        persistSessionNow(positionMs = mc.currentPosition.coerceAtLeast(0L))
                    }
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_READY) {
                        retriedYtEntryId = null
                        restoredStartPositionMs = 0L
                    }
                    var backfillOnlineTrackId: String? = null
                    var backfillDurationMs = 0L
                    _playbackState.update { state ->
                        val resolvedDur = resolveDuration(mc, state.currentTrack)
                            .takeIf { it > 0L } ?: state.durationMs
                        val track = state.currentTrack
                        if (playbackState == Player.STATE_READY &&
                            track?.isOnline == true &&
                            track.durationMs <= 0L &&
                            resolvedDur > 0L
                        ) {
                            backfillOnlineTrackId = track.id
                            backfillDurationMs = resolvedDur
                        }
                        state.copy(
                            isBuffering = playbackState == Player.STATE_BUFFERING,
                            durationMs = resolvedDur,
                            playbackError = if (playbackState == Player.STATE_BUFFERING || playbackState == Player.STATE_READY) {
                                null
                            } else {
                                state.playbackError
                            },
                        )
                    }
                    backfillOnlineTrackId?.let { id ->
                        ioScope.launch {
                            onlineSourceRepository.updateOnlineTrackDuration(id, backfillDurationMs)
                        }
                    }
                    if (playbackState == Player.STATE_ENDED) {
                        lastRecordedTrackId = null
                        if (_sleepTimerState.value.type == SleepTimerType.END_OF_TRACK) {
                            mc.pause()
                            cancelSleepTimer()
                        }
                        flushListenTimeAsync(clearAnchor = true)
                        persistSessionNow(positionMs = 0L)
                    }
                }

                override fun onPlayerError(error: PlaybackException) {
                    val snapshot = queueEngine.currentSnapshot()
                    val activeEntry = snapshot.currentEntry
                    val activeTrack = activeEntry?.track
                    val httpCode = (error.cause as? HttpDataSource.InvalidResponseCodeException)?.responseCode ?: -1
                    if (activeTrack?.isYouTubeMusic == true) {
                        val videoId = activeTrack.uri
                            .substringAfter("astral://ytmusic/track/", missingDelimiterValue = "")
                            .ifBlank { activeTrack.id.removePrefix("ytm:") }
                        if (videoId.isNotBlank()) {
                            ytMusicRepository.invalidateSessionAndCache(videoId)
                        }
                        val activeEntryId = activeEntry?.entryId
                        if (httpCode in RETRYABLE_YT_HTTP_CODES && activeEntryId != null && retriedYtEntryId != activeEntryId && mc.mediaItemCount > 0) {
                            retriedYtEntryId = activeEntryId
                            val retryIndex = snapshot.currentIndex.coerceIn(0, mc.mediaItemCount - 1)
                            val resumePos = mc.currentPosition.coerceAtLeast(0L)
                            _playbackState.update { state ->
                                state.copy(
                                    isBuffering = true,
                                    playbackError = null,
                                )
                            }
                            mc.seekTo(retryIndex, resumePos)
                            mc.prepare()
                            mc.play()
                            return
                        }
                    }
                    stopTickers()
                    _playbackState.update { state ->
                        state.copy(
                            isPlaying = false,
                            isBuffering = false,
                            playbackError = formatPlaybackError(error, activeTrack),
                        )
                    }
                }

                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                    retriedYtEntryId = null
                    if (_sleepTimerState.value.type == SleepTimerType.END_OF_TRACK &&
                        (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
                            reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT)
                    ) {
                        mc.pause()
                        mc.seekTo(0L)
                        cancelSleepTimer()
                    }
                    if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) {
                        lastRecordedTrackId = null
                    }
                    flushListenTimeAsync(clearAnchor = !mc.isPlaying)
                    val idx = mc.currentMediaItemIndex
                    val snapshot = queueEngine.currentSnapshot()
                    val itemEntryId = mediaItem?.mediaMetadata?.extras?.getString("entryId")
                    val candidate = snapshot.activeQueue.getOrNull(idx)
                    val matched = candidate != null && if (itemEntryId != null) {
                        candidate.entryId == itemEntryId
                    } else {
                        candidate.track.id == mediaItem?.mediaId
                    }
                    if (matched) {
                        val updated = queueEngine.setCurrentIndex(idx)
                        val activeTrack = updated.currentEntry?.track
                        val rawPos = mc.currentPosition.coerceAtLeast(0L)
                        val effectivePos = if (
                            reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED &&
                            rawPos == 0L &&
                            restoredStartPositionMs > 0L
                        ) {
                            restoredStartPositionMs
                        } else {
                            rawPos
                        }
                        publishQueueSnapshot(
                            updated,
                            positionMs = effectivePos,
                        )
                        if (mc.playWhenReady || mc.isPlaying) {
                            recordActivePlayIfNeeded(activeTrack)
                        }
                        triggerActiveTrackEnrichment(activeTrack, playerFormat = null)
                        persistSessionNow(positionMs = effectivePos)
                    }
                }

                override fun onPositionDiscontinuity(
                    oldPosition: Player.PositionInfo,
                    newPosition: Player.PositionInfo,
                    reason: Int,
                ) {
                    if (reason == Player.DISCONTINUITY_REASON_SEEK) {
                        sampleListenDeltaLocked()
                        lastListenSampleElapsedMs = if (mc.isPlaying) SystemClock.elapsedRealtime() else 0L
                    }
                    _playbackPositionMs.value = newPosition.positionMs.coerceAtLeast(0L)
                }

                override fun onRepeatModeChanged(repeatMode: Int) {
                    setRepeatModeFromExternal(repeatMode)
                }
            },
        )
    }

    private fun startTickers() {
        lastListenSampleElapsedMs = SystemClock.elapsedRealtime()
        if (positionTickerJob?.isActive != true) {
            positionTickerJob = mainScope.launch {
                while (isActive) {
                    val mc = activeConnectedController() ?: break
                    if (mc.isPlaying) {
                        sampleListenDeltaLocked()
                        if (pendingListenMs >= 15_000L) {
                            flushListenTimeAsync(clearAnchor = false)
                        }
                    }
                    val currentPos = mc.currentPosition.coerceAtLeast(0L)
                    _playbackPositionMs.value = currentPos
                    val currentState = _playbackState.value
                    val resolvedDuration = resolveDuration(mc, currentState.currentTrack)
                    if (resolvedDuration != currentState.durationMs) {
                        _playbackState.update { state ->
                            state.copy(
                                durationMs = resolveDuration(mc, state.currentTrack),
                            )
                        }
                    }
                    val speed = mc.playbackParameters.speed.takeIf { it > 0.1f }
                        ?: _playbackState.value.playbackSpeed.coerceAtLeast(0.5f)
                    val pollDelayMs = (120f / speed).roundToInt().coerceIn(60, 150)
                    delay(pollDelayMs.toLong())
                }
            }
        }
        if (persistTickerJob?.isActive != true) {
            persistTickerJob = mainScope.launch {
                while (isActive) {
                    delay(20_000L)
                    val mc = activeConnectedController() ?: break
                    if (mc.isPlaying) {
                        persistSessionNow(positionMs = mc.currentPosition.coerceAtLeast(0L))
                    }
                }
            }
        }
    }

    private fun stopTickers() {
        sampleListenDeltaLocked()
        flushListenTimeAsync(clearAnchor = true)
        positionTickerJob?.cancel()
        positionTickerJob = null
        persistTickerJob?.cancel()
        persistTickerJob = null
    }

    private fun sampleListenDeltaLocked() {
        val now = SystemClock.elapsedRealtime()
        if (lastListenSampleElapsedMs > 0L) {
            val step = (now - lastListenSampleElapsedMs).coerceIn(0L, 2_500L)
            pendingListenMs += step
        }
        lastListenSampleElapsedMs = now
    }

    private fun drainPendingListenMs(): Long {
        val amount = pendingListenMs
        pendingListenMs = 0L
        lastListenSampleElapsedMs = 0L
        return amount
    }

    private fun flushListenTimeAsync(clearAnchor: Boolean) {
        val amount = pendingListenMs
        pendingListenMs = 0L
        if (clearAnchor) {
            lastListenSampleElapsedMs = 0L
        }
        if (amount > 0L) {
            ioScope.launch {
                preferencesRepository.addListenedMs(amount)
            }
        }
    }

    private fun syncAroundActiveItem(mc: MediaController, snapshot: QueueSnapshot) {
        val activeEntry = snapshot.currentEntry ?: return
        val oldIndex = mc.currentMediaItemIndex
        val oldItem = if (oldIndex in 0 until mc.mediaItemCount) mc.getMediaItemAt(oldIndex) else null
        val oldEntryId = oldItem?.mediaMetadata?.extras?.getString("entryId")
        val samePlayingItem = oldItem != null && if (oldEntryId != null) {
            oldEntryId == activeEntry.entryId
        } else {
            oldItem.mediaId == activeEntry.track.id
        }

        if (!samePlayingItem) {
            mc.setMediaItems(
                snapshot.activeQueue.map(::toMediaItem),
                snapshot.currentIndex.coerceAtLeast(0),
                mc.currentPosition.coerceAtLeast(0L),
            )
            mc.prepare()
            return
        }

        if (oldIndex + 1 < mc.mediaItemCount) {
            mc.removeMediaItems(oldIndex + 1, mc.mediaItemCount)
        }
        if (oldIndex > 0) {
            mc.removeMediaItems(0, oldIndex)
        }

        val targetIdx = snapshot.currentIndex
        if (targetIdx > 0) {
            mc.addMediaItems(0, snapshot.activeQueue.subList(0, targetIdx).map(::toMediaItem))
        }
        if (targetIdx + 1 < snapshot.activeQueue.size) {
            mc.addMediaItems(
                snapshot.activeQueue.subList(targetIdx + 1, snapshot.activeQueue.size).map(::toMediaItem),
            )
        }
    }

    private fun publishQueueSnapshot(
        snapshot: QueueSnapshot,
        positionMs: Long = _playbackPositionMs.value,
    ) {
        lastSavedAtElapsedMs = 0L
        _playbackPositionMs.value = positionMs
        val currentTrack = snapshot.currentEntry?.track
        val sameTrack = _playbackState.value.currentTrack?.id == currentTrack?.id
        if (!sameTrack ||
            (_lyricsResult.value.trackId != null && _lyricsResult.value.trackId != currentTrack?.id)
        ) {
            lyricsJob?.cancel()
            _lyricsResult.value = LyricsResult()
        }
        _playbackState.update { previous ->
            val trackDur = currentTrack?.durationMs ?: 0L
            val effectiveDur = if (sameTrack) maxOf(trackDur, previous.durationMs) else trackDur
            previous.copy(
                queue = snapshot.activeQueue,
                currentIndex = snapshot.currentIndex,
                positionMs = positionMs,
                durationMs = effectiveDur,
                isShuffled = snapshot.isShuffled,
                repeatMode = snapshot.repeatMode,
                sourceLabel = snapshot.sourceLabel,
                activeAudioSpec = if (sameTrack) {
                    previous.activeAudioSpec ?: currentTrack?.audioSpec
                } else {
                    currentTrack?.audioSpec
                },
                waveformAmplitudes = if (sameTrack) previous.waveformAmplitudes else FloatArray(0),
                isWaveformLoading = if (sameTrack) previous.isWaveformLoading else currentTrack != null,
                lyricsLines = if (sameTrack) previous.lyricsLines else emptyList(),
                dynamicAccentArgb = if (sameTrack) previous.dynamicAccentArgb else null,
                playbackError = if (sameTrack) previous.playbackError else null,
            )
        }
    }

    private fun triggerActiveTrackEnrichment(track: Track?, playerFormat: Format?) {
        specJob?.cancel()
        waveformJob?.cancel()
        accentJob?.cancel()
        lyricsJob?.cancel()
        replayGainJob?.cancel()
        if (track == null) {
            equalizerController.setReplayGain(enabled = false, gainDb = 0f)
            return
        }

        val gen = extractionGeneration.incrementAndGet()
        triggerAudioSpecOnly(track, playerFormat, gen)
        triggerAccentOnly(track, gen)
        triggerLyricsOnly(track, gen)
        triggerReplayGainOnly(track, gen)

        val isRemote = track.uri.startsWith("astral://", ignoreCase = true)
        if (isRemote) {
            _playbackState.update { it.copy(waveformAmplitudes = FloatArray(0), isWaveformLoading = false) }
            return
        }

        waveformJob = mainScope.launch {
            _playbackState.update { it.copy(isWaveformLoading = true) }
            try {
                val amplitudes = waveformExtractor.getOrExtract(track)
                if (extractionGeneration.get() == gen &&
                    _playbackState.value.currentTrack?.id == track.id
                ) {
                    _playbackState.update {
                        it.copy(
                            waveformAmplitudes = amplitudes,
                            isWaveformLoading = false,
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (extractionGeneration.get() == gen) {
                    _playbackState.update { it.copy(isWaveformLoading = false) }
                }
            }
        }
    }

    private fun triggerAccentOnly(track: Track, gen: Long) {
        accentJob?.cancel()
        if (!dynamicAccentEnabled) {
            _playbackState.update { it.copy(dynamicAccentArgb = null) }
            return
        }
        accentJob = mainScope.launch {
            val argb = artworkAccentExtractor.extractAccentArgb(track.artworkUri)
            if (extractionGeneration.get() == gen &&
                _playbackState.value.currentTrack?.id == track.id &&
                dynamicAccentEnabled
            ) {
                _playbackState.update { it.copy(dynamicAccentArgb = argb) }
            }
        }
    }

    private fun triggerLyricsOnly(track: Track, gen: Long) {
        lyricsJob?.cancel()
        lyricsJob = mainScope.launch {
            val result = localLyricsLoader.loadLyrics(track, allowOnlineLrcLib = onlineLyricsEnabled)
            if (extractionGeneration.get() == gen &&
                _playbackState.value.currentTrack?.id == track.id
            ) {
                val cleanedLines = if (result.isSynced) {
                    result.lines.distinctBy { it.timeMs to it.text }
                } else {
                    result.lines
                }
                val trackScoped = result.copy(lines = cleanedLines, trackId = track.id)
                _lyricsResult.value = trackScoped
                _playbackState.update { it.copy(lyricsLines = trackScoped.lines) }
            }
        }
    }

    private fun applyReplayGainImmediate(track: Track?) {
        val gainDb = ReplayGainAnalyzer.resolveEffectiveGainDb(
            track = track,
            enabled = replayGainEnabled,
            mode = replayGainMode,
        )
        equalizerController.setReplayGain(replayGainEnabled, gainDb)
    }

    private fun triggerReplayGainOnly(track: Track, gen: Long) {
        replayGainJob?.cancel()
        applyReplayGainImmediate(track)
        if (!replayGainEnabled || track.isOnline || track.replayGainTrackDb != null) return
        replayGainJob = mainScope.launch {
            val analyzed = try {
                withContext(Dispatchers.IO) {
                    libraryRepository.analyzeTrackReplayGainNow(track)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            }
            if (analyzed != null &&
                extractionGeneration.get() == gen &&
                _playbackState.value.currentTrack?.id == track.id &&
                replayGainEnabled
            ) {
                val resolvedGain = ReplayGainAnalyzer.resolveEffectiveGainDb(
                    track = analyzed,
                    enabled = true,
                    mode = replayGainMode,
                )
                equalizerController.setReplayGain(enabled = true, gainDb = resolvedGain)
            }
        }
    }

    private data class ObservedPreferenceFlags(
        val dynamicAccent: Boolean,
        val rememberLastQueue: Boolean,
        val onlineLyrics: Boolean,
        val replayGainEnabled: Boolean,
        val replayGainMode: ReplayGainMode,
        val playbackSpeed: Float,
        val preservePitch: Boolean,
        val skipSilenceEnabled: Boolean,
    )

    private fun observePreferenceFlags() {
        mainScope.launch {
            preferencesRepository.preferences
                .map {
                    ObservedPreferenceFlags(
                        dynamicAccent = it.dynamicArtworkAccent,
                        rememberLastQueue = it.rememberLastQueue,
                        onlineLyrics = it.onlineLyricsEnabled,
                        replayGainEnabled = it.replayGainEnabled,
                        replayGainMode = it.replayGainMode,
                        playbackSpeed = UserPreferencesRepository.snapPlaybackSpeed(it.playbackSpeed),
                        preservePitch = it.preservePitch,
                        skipSilenceEnabled = it.skipSilenceEnabled,
                    )
                }
                .distinctUntilChanged()
                .catch { e ->
                    if (e is CancellationException) throw e
                }
                .collect { flags ->
                    rememberLastQueueEnabled = flags.rememberLastQueue
                    _playbackState.update { cur ->
                        if (cur.playbackSpeed == flags.playbackSpeed &&
                            cur.preservePitch == flags.preservePitch &&
                            cur.skipSilenceEnabled == flags.skipSilenceEnabled
                        ) {
                            cur
                        } else {
                            cur.copy(
                                playbackSpeed = flags.playbackSpeed,
                                preservePitch = flags.preservePitch,
                                skipSilenceEnabled = flags.skipSilenceEnabled,
                            )
                        }
                    }
                    val onlineToggledOn = !onlineLyricsEnabled && flags.onlineLyrics
                    onlineLyricsEnabled = flags.onlineLyrics
                    if (onlineToggledOn) {
                        val activeTrack = queueEngine.currentSnapshot().currentEntry?.track
                        if (activeTrack != null && _lyricsResult.value.lines.isEmpty()) {
                            triggerLyricsOnly(activeTrack, extractionGeneration.get())
                        }
                    }
                    if (dynamicAccentEnabled != flags.dynamicAccent) {
                        dynamicAccentEnabled = flags.dynamicAccent
                        if (!flags.dynamicAccent) {
                            _playbackState.update { it.copy(dynamicAccentArgb = null) }
                        } else {
                            val currentTrack = queueEngine.currentSnapshot().currentEntry?.track
                            if (currentTrack != null) {
                                triggerAccentOnly(currentTrack, extractionGeneration.get())
                            }
                        }
                    } else {
                        dynamicAccentEnabled = flags.dynamicAccent
                    }

                    val rgChanged = replayGainEnabled != flags.replayGainEnabled ||
                        replayGainMode != flags.replayGainMode
                    replayGainEnabled = flags.replayGainEnabled
                    replayGainMode = flags.replayGainMode
                    if (rgChanged) {
                        val activeTrack = queueEngine.currentSnapshot().currentEntry?.track
                        if (!flags.replayGainEnabled || activeTrack == null) {
                            replayGainJob?.cancel()
                            equalizerController.setReplayGain(enabled = false, gainDb = 0f)
                        } else {
                            triggerReplayGainOnly(activeTrack, extractionGeneration.get())
                        }
                    }
                }
        }
    }

    private fun triggerAudioSpecOnly(
        track: Track,
        playerFormat: Format?,
        generationOverride: Long? = null,
    ) {
        val gen = generationOverride ?: extractionGeneration.get()
        specJob?.cancel()
        if (track.uri.startsWith("astral://", ignoreCase = true)) {
            val videoId = track.uri
                .substringAfter("astral://ytmusic/track/", missingDelimiterValue = "")
                .ifBlank { track.id.removePrefix("ytm:") }
            val cachedStream = videoId.takeIf { it.isNotBlank() }
                ?.let { ytMusicRepository.peekCachedStream(it) }
            val base = _playbackState.value.activeAudioSpec?.takeIf {
                _playbackState.value.currentTrack?.id == track.id
            } ?: track.audioSpec ?: AudioSpec(codec = cachedStream?.codec ?: "STREAM")
            val resolvedCodec = AudioFileFilter.inferCodecLabel(
                fileNameOrPath = "",
                mimeType = playerFormat?.sampleMimeType ?: cachedStream?.mimeType ?: track.mimeType,
            ).takeIf { it != "AUDIO" && it.isNotBlank() }
                ?: cachedStream?.codec?.takeIf { it.isNotBlank() }
                ?: base.codec
            val sampleRate = playerFormat?.sampleRate?.takeIf { it > 0 }
                ?: cachedStream?.sampleRateHz
                ?: base.sampleRateHz
            val channels = playerFormat?.channelCount?.takeIf { it > 0 }
                ?: cachedStream?.channelCount
                ?: base.channelCount
            val pcmBitDepth = playerFormat?.let { fmt ->
                when (fmt.pcmEncoding) {
                    C.ENCODING_PCM_8BIT -> 8
                    C.ENCODING_PCM_16BIT -> 16
                    C.ENCODING_PCM_24BIT, C.ENCODING_PCM_24BIT_BIG_ENDIAN -> 24
                    C.ENCODING_PCM_32BIT, C.ENCODING_PCM_32BIT_BIG_ENDIAN, C.ENCODING_PCM_FLOAT -> 32
                    else -> null
                }
            }
            val rawRate = playerFormat?.let { fmt ->
                if (fmt.averageBitrate > 0) fmt.averageBitrate else fmt.bitrate
            } ?: 0
            val bitrate = (rawRate / 1000).takeIf { it > 0 }
                ?: cachedStream?.bitrateKbps
                ?: base.bitrateKbps
            val merged = base.copy(
                codec = resolvedCodec,
                sampleRateHz = sampleRate,
                bitDepth = pcmBitDepth ?: base.bitDepth,
                channelCount = channels,
                bitrateKbps = bitrate,
            )
            if (_playbackState.value.currentTrack?.id == track.id) {
                val cachedDur = cachedStream?.durationMs ?: 0L
                _playbackState.update { cur ->
                    cur.copy(
                        activeAudioSpec = merged,
                        durationMs = if (cur.durationMs <= 0L && cachedDur > 0L) cachedDur else cur.durationMs,
                    )
                }
            }
            return
        }
        specJob = mainScope.launch {
            val extracted = audioSpecExtractor.extract(track, playerFormat)
            if (extractionGeneration.get() == gen &&
                _playbackState.value.currentTrack?.id == track.id
            ) {
                _playbackState.update { it.copy(activeAudioSpec = extracted) }
            }
            if (extracted != track.audioSpec) {
                ioScope.launch {
                    libraryRepository.updateAudioSpec(track.id, extracted)
                }
            }
        }
    }

    private suspend fun resolveTracksWithTiers(
        ids: List<String>,
        tiers: List<QueueTier>,
    ): Pair<List<Track>, List<QueueTier>> {
        if (ids.isEmpty()) return emptyList<Track>() to emptyList()
        val local = try {
            libraryRepository.getTracksByIds(ids)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            emptyList()
        }
        val online = try {
            onlineSourceRepository.getCachedTracksByIds(ids)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            emptyList()
        }
        val byId = LinkedHashMap<String, Track>(local.size + online.size)
        local.forEach { byId[it.id] = it }
        online.forEach { byId[it.id] = it }
        val resolvedTracks = ArrayList<Track>(ids.size)
        val resolvedTiers = ArrayList<QueueTier>(ids.size)
        ids.forEachIndexed { idx, id ->
            val track = byId[id]
            if (track != null) {
                resolvedTracks.add(track)
                resolvedTiers.add(tiers.getOrElse(idx) { QueueTier.CONTEXT })
            }
        }
        return resolvedTracks to resolvedTiers
    }

    private fun recordActivePlayIfNeeded(track: Track?) {
        if (track == null || track.id == lastRecordedTrackId) return
        lastRecordedTrackId = track.id
        val nowMs = System.currentTimeMillis()
        if (track.isYouTubeMusic) {
            cacheYouTubeTracksSerialized(listOf(track))
        }
        ioScope.launch {
            libraryRepository.recordPlay(track.id)
            runCatching { preferencesRepository.recordTrackPlay(track, nowMs) }
        }
    }

    private fun persistSessionNow(positionMs: Long = _playbackPositionMs.value) {
        if (!rememberLastQueueEnabled) return
        val snapshot = queueEngine.currentSnapshot()
        if (snapshot.activeQueue.isEmpty()) return
        val safePos = positionMs.coerceAtLeast(0L)
        val currentIndex = snapshot.currentIndex.coerceAtLeast(0)
        val activeId = snapshot.currentEntry?.track?.id
        ioScope.launch {
            sessionPersistMutex.withLock {
                if (!rememberLastQueueEnabled) return@withLock
                preferencesRepository.saveLastPlaybackSession(
                    queueTrackIds = snapshot.activeQueue.map { it.track.id },
                    originalQueueTrackIds = snapshot.originalOrder.map { it.track.id },
                    queueTiers = snapshot.activeQueue.map { it.tier },
                    originalQueueTiers = snapshot.originalOrder.map { it.tier },
                    currentIndex = currentIndex,
                    trackId = activeId,
                    positionMs = safePos,
                    isShuffled = snapshot.isShuffled,
                    repeatMode = snapshot.repeatMode,
                    sourceLabel = snapshot.sourceLabel,
                )
                lastSavedTrackId = activeId
                lastSavedIndex = currentIndex
                lastSavedPositionMs = safePos
                lastSavedAtElapsedMs = SystemClock.elapsedRealtime()
            }
        }
    }

    private fun resolveDuration(mc: MediaController, currentTrack: Track?): Long {
        val playerDur = mc.duration
        return if (playerDur != C.TIME_UNSET && playerDur > 0L) {
            playerDur
        } else {
            currentTrack?.durationMs ?: 0L
        }
    }

    private fun formatPlaybackError(error: PlaybackException, track: Track?): String {
        val causeMessage = error.cause?.message?.takeIf { it.isNotBlank() }
        if (causeMessage != null && causeMessage.contains("YouTube Music", ignoreCase = true)) {
            return causeMessage
        }
        return if (track?.isYouTubeMusic == true) {
            causeMessage ?: "Gagal memutar stream YouTube Music (${error.errorCodeName}). Ketuk Putar untuk mencoba lagi."
        } else {
            "Gagal memutar file audio (${error.errorCodeName})."
        }
    }

    private fun resolveRestoredIndex(
        activeTracks: List<Track>,
        savedIndex: Int,
        savedTrackId: String?,
    ): Int {
        if (savedTrackId != null) {
            if (activeTracks.getOrNull(savedIndex)?.id == savedTrackId) {
                return savedIndex
            }
            val found = activeTracks.indexOfFirst { it.id == savedTrackId }
            if (found >= 0) return found
        }
        return savedIndex.coerceIn(0, activeTracks.lastIndex)
    }

    private fun toMediaItem(entry: QueueEntry): MediaItem {
        val track = entry.track
        val extras = Bundle().apply {
            putString("entryId", entry.entryId)
        }
        val metadata = MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.artist)
            .setAlbumTitle(track.album)
            .setTrackNumber(track.trackNumber)
            .setArtworkUri(track.artworkUri?.let { Uri.parse(it) })
            .setExtras(extras)
            .build()

        return MediaItem.Builder()
            .setMediaId(track.id)
            .setUri(Uri.parse(track.uri))
            .setMediaMetadata(metadata)
            .build()
    }

    private fun toExoRepeatMode(mode: RepeatMode): Int {
        return when (mode) {
            RepeatMode.OFF -> Player.REPEAT_MODE_OFF
            RepeatMode.ALL -> Player.REPEAT_MODE_ALL
            RepeatMode.ONE -> Player.REPEAT_MODE_ONE
        }
    }

    private fun applyIncrementalQueueInsertOrSync(
        mc: MediaController,
        snapshot: QueueSnapshot,
        mutation: QueueMutationResult,
    ) {
        val range = computeIncrementalInsertRange(
            mcMediaItemCount = mc.mediaItemCount,
            snapshotSize = snapshot.activeQueue.size,
            insertedAt = mutation.insertedAt,
            insertedCount = mutation.insertedCount,
        )
        if (range == null) {
            // Timeline drift: partial insertion would land at a wrong tier boundary.
            syncAroundActiveItem(mc, snapshot)
        } else {
            val insertedEntries = snapshot.activeQueue.subList(range.first, range.last + 1)
            mc.addMediaItems(range.first, insertedEntries.map(::toMediaItem))
        }
    }

    private fun fromExoRepeatMode(exoMode: Int): RepeatMode {
        return when (exoMode) {
            Player.REPEAT_MODE_ALL -> RepeatMode.ALL
            Player.REPEAT_MODE_ONE -> RepeatMode.ONE
            else -> RepeatMode.OFF
        }
    }

    companion object {
        internal fun computeIncrementalInsertRange(
            mcMediaItemCount: Int,
            snapshotSize: Int,
            insertedAt: Int,
            insertedCount: Int,
        ): IntRange? {
            if (mcMediaItemCount <= 0 || insertedCount <= 0) return null
            val expectedPreInsertCount = snapshotSize - insertedCount
            if (mcMediaItemCount != expectedPreInsertCount) return null
            val safeInsertAt = insertedAt.coerceIn(0, mcMediaItemCount)
            val safeEnd = (safeInsertAt + insertedCount).coerceAtMost(snapshotSize)
            return if (safeInsertAt < safeEnd) safeInsertAt until safeEnd else null
        }
    }
}
