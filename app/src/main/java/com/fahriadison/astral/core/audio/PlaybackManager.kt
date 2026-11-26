package com.fahriadison.astral.core.audio

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionToken
import com.fahriadison.astral.core.datastore.UserPreferencesRepository
import com.fahriadison.astral.core.model.AudioSpec
import com.fahriadison.astral.core.model.PlaybackState
import com.fahriadison.astral.core.model.QueueEntry
import com.fahriadison.astral.core.model.RepeatMode
import com.fahriadison.astral.core.model.Track
import com.fahriadison.astral.core.source.LibraryRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class PlaybackManager(
    private val context: Context,
    private val libraryRepository: LibraryRepository,
    private val preferencesRepository: UserPreferencesRepository,
    private val audioSpecExtractor: AudioSpecExtractor,
    private val waveformExtractor: WaveformExtractor,
    private val artworkAccentExtractor: ArtworkAccentExtractor,
    private val localLyricsLoader: LocalLyricsLoader,
) {
    private val appContext = context.applicationContext
    private val mainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val queueEngine = QueueOrderEngine()
    private val _playbackState = MutableStateFlow(PlaybackState())
    val playbackState: StateFlow<PlaybackState> = _playbackState.asStateFlow()

    private var controller: MediaController? = null
    private var controllerDeferred: CompletableDeferred<MediaController>? = null

    private var positionTickerJob: Job? = null
    private var persistTickerJob: Job? = null
    private var specJob: Job? = null
    private var waveformJob: Job? = null
    private var accentJob: Job? = null
    private var lyricsJob: Job? = null
    private var dynamicAccentEnabled: Boolean = true
    private var restoredStartPositionMs: Long = 0L
    private var lastRecordedTrackId: String? = null
    private val extractionGeneration = AtomicLong(0L)

    init {
        observeLibraryTrackUpdates()
        observeDynamicAccentPreference()
        restoreSessionOnStartup()
    }

    fun isShuffled(): Boolean = queueEngine.currentSnapshot().isShuffled

    fun playTracks(
        tracks: List<Track>,
        startIndex: Int,
        sourceLabel: String = "LIBRARY",
    ) {
        if (tracks.isEmpty()) return
        mainScope.launch {
            restoredStartPositionMs = 0L
            val snapshot = queueEngine.setQueue(tracks, startIndex, sourceLabel)
            publishQueueSnapshot(snapshot, positionMs = 0L)

            val mc = awaitController() ?: return@launch
            mc.repeatMode = toExoRepeatMode(snapshot.repeatMode)
            mc.setMediaItems(snapshot.activeQueue.map(::toMediaItem), snapshot.currentIndex, 0L)
            mc.prepare()
            mc.play()
            recordActivePlayIfNeeded(snapshot.currentEntry?.track)
            triggerActiveTrackEnrichment(snapshot.currentEntry?.track, playerFormat = null)
            persistSessionNow(positionMs = 0L)
        }
    }

    fun playNext(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        mainScope.launch {
            val wasEmpty = queueEngine.currentSnapshot().activeQueue.isEmpty()
            val snapshot = queueEngine.playNext(tracks)
            if (wasEmpty) {
                playTracks(tracks, 0, snapshot.sourceLabel)
                return@launch
            }
            publishQueueSnapshot(snapshot)

            val mc = controller
            if (mc != null && mc.mediaItemCount > 0) {
                val insertAt = (snapshot.currentIndex + 1).coerceIn(0, mc.mediaItemCount)
                val insertedEnd = (insertAt + tracks.size).coerceAtMost(snapshot.activeQueue.size)
                val insertedEntries = if (insertAt < insertedEnd) {
                    snapshot.activeQueue.subList(insertAt, insertedEnd)
                } else {
                    emptyList()
                }
                if (insertedEntries.isNotEmpty()) {
                    mc.addMediaItems(insertAt, insertedEntries.map(::toMediaItem))
                }
            }
            persistSessionNow()
        }
    }

    fun addToQueue(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        mainScope.launch {
            val wasEmpty = queueEngine.currentSnapshot().activeQueue.isEmpty()
            val snapshot = queueEngine.addToQueue(tracks)
            publishQueueSnapshot(snapshot, positionMs = if (wasEmpty) 0L else _playbackState.value.positionMs)

            if (wasEmpty) {
                restoredStartPositionMs = 0L
                val mc = awaitController() ?: return@launch
                mc.repeatMode = toExoRepeatMode(snapshot.repeatMode)
                mc.setMediaItems(snapshot.activeQueue.map(::toMediaItem), snapshot.currentIndex, 0L)
                mc.prepare()
                triggerActiveTrackEnrichment(snapshot.currentEntry?.track, playerFormat = null)
            } else {
                val mc = controller
                if (mc != null && mc.mediaItemCount > 0) {
                    val appendedEntries = snapshot.activeQueue.takeLast(tracks.size)
                    if (appendedEntries.isNotEmpty()) {
                        mc.addMediaItems(appendedEntries.map(::toMediaItem))
                    }
                }
            }
            persistSessionNow()
        }
    }

    fun reorderQueue(fromIndex: Int, toIndex: Int) {
        mainScope.launch {
            val snapshot = queueEngine.reorder(fromIndex, toIndex)
            publishQueueSnapshot(snapshot)

            val mc = controller
            if (mc != null && fromIndex in 0 until mc.mediaItemCount && toIndex in 0 until mc.mediaItemCount) {
                mc.moveMediaItem(fromIndex, toIndex)
            }
            persistSessionNow()
        }
    }

    fun removeFromQueue(index: Int) {
        mainScope.launch {
            val result = queueEngine.removeAt(index)
            val snapshot = result.snapshot
            publishQueueSnapshot(snapshot, positionMs = if (result.removedActiveTrack) 0L else _playbackState.value.positionMs)

            val mc = controller
            if (mc != null) {
                if (snapshot.activeQueue.isEmpty()) {
                    mc.stop()
                    mc.clearMediaItems()
                } else if (index in 0 until mc.mediaItemCount) {
                    mc.removeMediaItem(index)
                }
            }
            if (result.removedActiveTrack) {
                restoredStartPositionMs = 0L
                triggerActiveTrackEnrichment(snapshot.currentEntry?.track, playerFormat = null)
            }
            persistSessionNow()
        }
    }

    fun clearQueue() {
        mainScope.launch {
            val snapshot = queueEngine.clear()
            restoredStartPositionMs = 0L
            lastRecordedTrackId = null
            specJob?.cancel()
            waveformJob?.cancel()
            accentJob?.cancel()
            lyricsJob?.cancel()
            _playbackState.value = PlaybackState(
                isShuffled = snapshot.isShuffled,
                repeatMode = snapshot.repeatMode,
                sourceLabel = snapshot.sourceLabel,
            )
            controller?.let { mc ->
                mc.stop()
                mc.clearMediaItems()
            }
            ioScope.launch {
                preferencesRepository.clearPlaybackSession()
            }
        }
    }

    fun playQueueItemAt(index: Int) {
        mainScope.launch {
            val snapshot = queueEngine.setCurrentIndex(index)
            val entry = snapshot.currentEntry ?: return@launch
            restoredStartPositionMs = 0L
            publishQueueSnapshot(snapshot, positionMs = 0L)

            val mc = awaitController() ?: return@launch
            if (mc.mediaItemCount != snapshot.activeQueue.size) {
                mc.repeatMode = toExoRepeatMode(snapshot.repeatMode)
                mc.setMediaItems(snapshot.activeQueue.map(::toMediaItem), index, 0L)
                mc.prepare()
            } else {
                mc.seekTo(index, 0L)
            }
            mc.play()
            recordActivePlayIfNeeded(entry.track)
            triggerActiveTrackEnrichment(entry.track, playerFormat = null)
            persistSessionNow(positionMs = 0L)
        }
    }

    fun togglePlayPause() {
        mainScope.launch {
            val snapshot = queueEngine.currentSnapshot()
            if (snapshot.activeQueue.isEmpty()) return@launch

            val mc = awaitController() ?: return@launch
            if (mc.mediaItemCount == 0) {
                val startIndex = snapshot.currentIndex.coerceIn(0, snapshot.activeQueue.lastIndex)
                val startPos = restoredStartPositionMs.coerceAtLeast(0L)
                mc.repeatMode = toExoRepeatMode(snapshot.repeatMode)
                mc.setMediaItems(snapshot.activeQueue.map(::toMediaItem), startIndex, startPos)
                mc.prepare()
                mc.play()
                restoredStartPositionMs = 0L
                recordActivePlayIfNeeded(snapshot.currentEntry?.track)
                return@launch
            }

            if (mc.isPlaying) {
                mc.pause()
            } else {
                if (mc.playbackState == Player.STATE_ENDED) {
                    mc.seekTo(snapshot.currentIndex.coerceAtLeast(0), 0L)
                }
                mc.play()
            }
        }
    }

    fun skipToNext() {
        mainScope.launch {
            val snapshot = queueEngine.currentSnapshot()
            if (snapshot.activeQueue.isEmpty()) return@launch
            val mc = awaitController() ?: return@launch
            if (mc.mediaItemCount == 0) {
                val startIndex = snapshot.currentIndex.coerceIn(0, snapshot.activeQueue.lastIndex)
                mc.repeatMode = toExoRepeatMode(snapshot.repeatMode)
                mc.setMediaItems(snapshot.activeQueue.map(::toMediaItem), startIndex, 0L)
                mc.prepare()
            }
            if (mc.hasNextMediaItem()) {
                mc.seekToNextMediaItem()
                mc.play()
            } else if (snapshot.repeatMode == RepeatMode.ALL && snapshot.activeQueue.isNotEmpty()) {
                mc.seekTo(0, 0L)
                mc.play()
            }
        }
    }

    fun skipToPrevious() {
        mainScope.launch {
            val snapshot = queueEngine.currentSnapshot()
            if (snapshot.activeQueue.isEmpty()) return@launch
            val mc = awaitController() ?: return@launch
            if (mc.mediaItemCount == 0) {
                val startIndex = snapshot.currentIndex.coerceIn(0, snapshot.activeQueue.lastIndex)
                mc.repeatMode = toExoRepeatMode(snapshot.repeatMode)
                mc.setMediaItems(snapshot.activeQueue.map(::toMediaItem), startIndex, 0L)
                mc.prepare()
                mc.play()
                return@launch
            }
            mc.seekToPrevious()
            mc.play()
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
            val clamped = positionMs.coerceAtLeast(0L)
            restoredStartPositionMs = clamped
            _playbackState.update { it.copy(positionMs = clamped) }
            val mc = controller
            if (mc != null && mc.mediaItemCount > 0) {
                mc.seekTo(clamped)
            }
            persistSessionNow(positionMs = clamped)
        }
    }

    fun toggleShuffle() {
        setShuffleEnabled(!queueEngine.currentSnapshot().isShuffled)
    }

    fun setShuffleEnabled(enabled: Boolean) {
        mainScope.launch {
            val current = queueEngine.currentSnapshot()
            if (current.isShuffled == enabled) return@launch
            val snapshot = queueEngine.setShuffleEnabled(enabled)
            publishQueueSnapshot(snapshot)

            val mc = controller
            if (mc != null && mc.mediaItemCount > 0 && snapshot.activeQueue.isNotEmpty()) {
                syncAroundActiveItem(mc, snapshot)
            }
            persistSessionNow()
        }
    }

    fun cycleRepeatMode() {
        mainScope.launch {
            val snapshot = queueEngine.cycleRepeatMode()
            publishQueueSnapshot(snapshot)
            controller?.repeatMode = toExoRepeatMode(snapshot.repeatMode)
            persistSessionNow()
        }
    }

    fun setRepeatModeFromExternal(exoRepeatMode: Int) {
        mainScope.launch {
            val mapped = fromExoRepeatMode(exoRepeatMode)
            if (queueEngine.currentSnapshot().repeatMode == mapped) return@launch
            val snapshot = queueEngine.setRepeatMode(mapped)
            publishQueueSnapshot(snapshot)
            persistSessionNow()
        }
    }

    @OptIn(UnstableApi::class)
    fun onPlayerAudioFormatChanged(trackId: String?, format: Format) {
        if (trackId.isNullOrBlank()) return
        val currentTrack = queueEngine.currentSnapshot().currentEntry?.track ?: return
        if (currentTrack.id != trackId) return
        triggerAudioSpecOnly(currentTrack, format)
    }

    fun flushSessionFromService(positionMs: Long) {
        val snapshot = queueEngine.currentSnapshot()
        if (snapshot.activeQueue.isEmpty()) return
        val safePos = positionMs.coerceAtLeast(0L)
        val trackId = snapshot.currentEntry?.track?.id
        ioScope.launch {
            val prefs = preferencesRepository.preferences.first()
            if (!prefs.rememberLastQueue) return@launch
            preferencesRepository.saveLastPlaybackSession(
                queueTrackIds = snapshot.activeQueue.map { it.track.id },
                originalQueueTrackIds = snapshot.originalOrder.map { it.track.id },
                currentIndex = snapshot.currentIndex.coerceAtLeast(0),
                trackId = trackId,
                positionMs = safePos,
                isShuffled = snapshot.isShuffled,
                repeatMode = snapshot.repeatMode,
                sourceLabel = snapshot.sourceLabel,
            )
        }
    }

    @OptIn(UnstableApi::class)
    suspend fun buildPlaybackResumptionItems(): MediaSession.MediaItemsWithStartPosition {
        var snapshot = queueEngine.currentSnapshot()
        var startPos = restoredStartPositionMs
        if (snapshot.activeQueue.isEmpty()) {
            val prefs = preferencesRepository.preferences.first()
            if (prefs.rememberLastQueue && prefs.lastQueueTrackIds.isNotEmpty()) {
                val activeTracks = libraryRepository.getTracksByIds(prefs.lastQueueTrackIds)
                val originalTracks = libraryRepository.getTracksByIds(prefs.lastOriginalQueueTrackIds)
                if (activeTracks.isNotEmpty()) {
                    val idx = resolveRestoredIndex(activeTracks, prefs.lastQueueIndex, prefs.lastTrackId)
                    snapshot = queueEngine.restore(
                        activeTracks = activeTracks,
                        originalTracks = originalTracks,
                        currentIndex = idx,
                        isShuffled = prefs.lastShuffleEnabled,
                        repeatMode = prefs.lastRepeatMode,
                        sourceLabel = prefs.lastSourceLabel,
                    )
                    startPos = prefs.lastPositionMs.coerceAtLeast(0L)
                    restoredStartPositionMs = startPos
                    publishQueueSnapshot(snapshot, positionMs = startPos)
                }
            }
        }
        val items = snapshot.activeQueue.map(::toMediaItem)
        val startIndex = snapshot.currentIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0))
        return MediaSession.MediaItemsWithStartPosition(items, startIndex, startPos)
    }

    private fun observeLibraryTrackUpdates() {
        mainScope.launch {
            libraryRepository.allTracks.collect { allTracks ->
                if (allTracks.isEmpty()) return@collect
                val byId = allTracks.associateBy { it.id }
                val updated = queueEngine.updateTracksMetadata(byId)
                if (updated.activeQueue.isNotEmpty()) {
                    publishQueueSnapshot(updated)
                }
            }
        }
    }

    private fun restoreSessionOnStartup() {
        mainScope.launch {
            val prefs = preferencesRepository.preferences.first()
            if (!prefs.rememberLastQueue || prefs.lastQueueTrackIds.isEmpty()) return@launch
            if (queueEngine.currentSnapshot().activeQueue.isNotEmpty()) return@launch

            val activeTracks = libraryRepository.getTracksByIds(prefs.lastQueueTrackIds)
            if (activeTracks.isEmpty() || queueEngine.currentSnapshot().activeQueue.isNotEmpty()) {
                return@launch
            }
            val originalTracks = libraryRepository.getTracksByIds(prefs.lastOriginalQueueTrackIds)
            if (queueEngine.currentSnapshot().activeQueue.isNotEmpty()) return@launch
            val restoredIndex = resolveRestoredIndex(activeTracks, prefs.lastQueueIndex, prefs.lastTrackId)

            val snapshot = queueEngine.restore(
                activeTracks = activeTracks,
                originalTracks = originalTracks,
                currentIndex = restoredIndex,
                isShuffled = prefs.lastShuffleEnabled,
                repeatMode = prefs.lastRepeatMode,
                sourceLabel = prefs.lastSourceLabel,
            )
            val restoredTrack = snapshot.currentEntry?.track
            val safePosition = restoredTrack?.let {
                prefs.lastPositionMs.coerceIn(0L, it.durationMs.coerceAtLeast(0L))
            } ?: 0L

            restoredStartPositionMs = safePosition
            publishQueueSnapshot(snapshot, positionMs = safePosition)
            triggerActiveTrackEnrichment(restoredTrack, playerFormat = null)
        }
    }

    private suspend fun awaitController(): MediaController? {
        controller?.let { if (it.isConnected) return it }
        controllerDeferred?.let { deferred ->
            return runCatching { deferred.await() }.getOrNull()
        }

        val deferred = CompletableDeferred<MediaController>()
        controllerDeferred = deferred

        return try {
            val sessionToken = SessionToken(
                appContext,
                ComponentName(appContext, AstralPlaybackService::class.java),
            )
            val future = MediaController.Builder(appContext, sessionToken).buildAsync()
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
            controllerDeferred = null
            null
        }
    }

    private fun attachControllerListener(mc: MediaController) {
        mc.addListener(
            object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    _playbackState.update { state ->
                        state.copy(
                            isPlaying = isPlaying,
                            positionMs = mc.currentPosition.coerceAtLeast(0L),
                            durationMs = resolveDuration(mc, state.currentTrack),
                        )
                    }
                    if (isPlaying) {
                        startTickers()
                    } else {
                        stopTickers()
                        persistSessionNow(positionMs = mc.currentPosition.coerceAtLeast(0L))
                    }
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    _playbackState.update { state ->
                        state.copy(
                            isBuffering = playbackState == Player.STATE_BUFFERING,
                            durationMs = resolveDuration(mc, state.currentTrack),
                        )
                    }
                    if (playbackState == Player.STATE_ENDED) {
                        persistSessionNow(positionMs = 0L)
                    }
                }

                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                    val idx = mc.currentMediaItemIndex
                    val snapshot = queueEngine.currentSnapshot()
                    if (idx in snapshot.activeQueue.indices &&
                        snapshot.activeQueue[idx].track.id == mediaItem?.mediaId
                    ) {
                        val updated = queueEngine.setCurrentIndex(idx)
                        val activeTrack = updated.currentEntry?.track
                        publishQueueSnapshot(
                            updated,
                            positionMs = mc.currentPosition.coerceAtLeast(0L),
                        )
                        if (mc.playWhenReady) {
                            recordActivePlayIfNeeded(activeTrack)
                        }
                        triggerActiveTrackEnrichment(activeTrack, playerFormat = null)
                        persistSessionNow(positionMs = mc.currentPosition.coerceAtLeast(0L))
                    }
                }

                override fun onPositionDiscontinuity(
                    oldPosition: Player.PositionInfo,
                    newPosition: Player.PositionInfo,
                    reason: Int,
                ) {
                    _playbackState.update { it.copy(positionMs = newPosition.positionMs.coerceAtLeast(0L)) }
                }

                override fun onRepeatModeChanged(repeatMode: Int) {
                    setRepeatModeFromExternal(repeatMode)
                }
            },
        )
    }

    private fun startTickers() {
        if (positionTickerJob?.isActive != true) {
            positionTickerJob = mainScope.launch {
                while (isActive) {
                    val mc = controller ?: break
                    _playbackState.update { state ->
                        state.copy(
                            positionMs = mc.currentPosition.coerceAtLeast(0L),
                            durationMs = resolveDuration(mc, state.currentTrack),
                        )
                    }
                    delay(500L)
                }
            }
        }
        if (persistTickerJob?.isActive != true) {
            persistTickerJob = mainScope.launch {
                while (isActive) {
                    delay(5_000L)
                    val mc = controller ?: break
                    if (mc.isPlaying) {
                        persistSessionNow(positionMs = mc.currentPosition.coerceAtLeast(0L))
                    }
                }
            }
        }
    }

    private fun stopTickers() {
        positionTickerJob?.cancel()
        positionTickerJob = null
        persistTickerJob?.cancel()
        persistTickerJob = null
    }

    private fun syncAroundActiveItem(mc: MediaController, snapshot: QueueSnapshot) {
        val activeEntry = snapshot.currentEntry ?: return
        val oldIndex = mc.currentMediaItemIndex
        val samePlayingItem = oldIndex in 0 until mc.mediaItemCount &&
            mc.getMediaItemAt(oldIndex).mediaId == activeEntry.track.id

        if (!samePlayingItem) {
            mc.setMediaItems(
                snapshot.activeQueue.map(::toMediaItem),
                snapshot.currentIndex,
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
        positionMs: Long = _playbackState.value.positionMs,
    ) {
        val currentTrack = snapshot.currentEntry?.track
        val sameTrack = _playbackState.value.currentTrack?.id == currentTrack?.id
        _playbackState.update { previous ->
            previous.copy(
                queue = snapshot.activeQueue,
                currentIndex = snapshot.currentIndex,
                positionMs = positionMs,
                durationMs = currentTrack?.durationMs ?: 0L,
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
            )
        }
    }

    private fun triggerActiveTrackEnrichment(track: Track?, playerFormat: Format?) {
        specJob?.cancel()
        waveformJob?.cancel()
        accentJob?.cancel()
        lyricsJob?.cancel()
        if (track == null) return

        val gen = extractionGeneration.incrementAndGet()
        triggerAudioSpecOnly(track, playerFormat, gen)
        triggerAccentOnly(track, gen)
        triggerLyricsOnly(track, gen)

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
            val lines = localLyricsLoader.loadSidecarLrc(track)
            if (extractionGeneration.get() == gen &&
                _playbackState.value.currentTrack?.id == track.id
            ) {
                _playbackState.update { it.copy(lyricsLines = lines) }
            }
        }
    }

    private fun observeDynamicAccentPreference() {
        mainScope.launch {
            preferencesRepository.preferences
                .map { it.dynamicArtworkAccent }
                .distinctUntilChanged()
                .collect { enabled ->
                    dynamicAccentEnabled = enabled
                    if (!enabled) {
                        _playbackState.update { it.copy(dynamicAccentArgb = null) }
                    } else {
                        val currentTrack = queueEngine.currentSnapshot().currentEntry?.track
                        if (currentTrack != null) {
                            triggerAccentOnly(currentTrack, extractionGeneration.get())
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

    private fun recordActivePlayIfNeeded(track: Track?) {
        if (track == null || track.id == lastRecordedTrackId) return
        lastRecordedTrackId = track.id
        ioScope.launch {
            libraryRepository.recordPlay(track.id)
        }
    }

    private fun persistSessionNow(positionMs: Long = _playbackState.value.positionMs) {
        val snapshot = queueEngine.currentSnapshot()
        if (snapshot.activeQueue.isEmpty()) return
        val safePos = positionMs.coerceAtLeast(0L)
        val activeId = snapshot.currentEntry?.track?.id
        ioScope.launch {
            val prefs = preferencesRepository.preferences.first()
            if (!prefs.rememberLastQueue) return@launch
            preferencesRepository.saveLastPlaybackSession(
                queueTrackIds = snapshot.activeQueue.map { it.track.id },
                originalQueueTrackIds = snapshot.originalOrder.map { it.track.id },
                currentIndex = snapshot.currentIndex.coerceAtLeast(0),
                trackId = activeId,
                positionMs = safePos,
                isShuffled = snapshot.isShuffled,
                repeatMode = snapshot.repeatMode,
                sourceLabel = snapshot.sourceLabel,
            )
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

    private fun fromExoRepeatMode(exoMode: Int): RepeatMode {
        return when (exoMode) {
            Player.REPEAT_MODE_ALL -> RepeatMode.ALL
            Player.REPEAT_MODE_ONE -> RepeatMode.ONE
            else -> RepeatMode.OFF
        }
    }
}
