package com.fahriadison.astral.core.audio

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.FlagSet
import androidx.media3.common.Format
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.fahriadison.astral.AstralApp
import com.fahriadison.astral.MainActivity
import com.fahriadison.astral.R
import com.fahriadison.astral.core.di.AppContainer
import com.fahriadison.astral.core.model.AudioOutputRouteType
import com.fahriadison.astral.core.model.EqConfig
import com.fahriadison.astral.core.model.EqualizerRuntimeStatus
import com.fahriadison.astral.core.source.YtResolvedStream
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Foreground Media3 session service managing gapless ExoPlayer lifecycle,
 * audio focus, becoming-noisy handling, and hardware/lockscreen media controls.
 */
@OptIn(UnstableApi::class)
class AstralPlaybackService : MediaSessionService() {

    private val serviceScope = CoroutineScope(
        SupervisorJob() + Dispatchers.Main.immediate + CoroutineExceptionHandler { _, _ -> },
    )

    private var exoPlayer: ExoPlayer? = null
    private var mediaSession: MediaSession? = null
    private lateinit var playbackManager: PlaybackManager
    private lateinit var equalizerController: AstralEqualizerController
    private val sessionListeners = CopyOnWriteArraySet<Player.Listener>()

    private var prewarmedVideoId: String? = null

    private val audioSessionListener = object : Player.Listener {
        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            if (audioSessionId != C.AUDIO_SESSION_ID_UNSET && audioSessionId > 0) {
                equalizerController.attachToAudioSession(audioSessionId)
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            prewarmNextYtTrack()
        }

        override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
            prewarmNextYtTrack()
        }
    }

    private fun prewarmNextYtTrack() {
        val player = exoPlayer ?: return
        val nextIdx = player.nextMediaItemIndex
        if (nextIdx == C.INDEX_UNSET || nextIdx == player.currentMediaItemIndex) return
        val nextUri = player.getMediaItemAt(nextIdx).localConfiguration?.uri ?: return
        if (!nextUri.scheme.equals("astral", ignoreCase = true) ||
            !nextUri.host.equals("ytmusic", ignoreCase = true)
        ) {
            return
        }
        val nextVideoId = nextUri.lastPathSegment?.takeIf { it.isNotBlank() } ?: return
        if (nextVideoId == prewarmedVideoId) return
        val repo = (application as? AstralApp)?.container?.ytMusicRepository ?: return
        if (repo.peekCachedStream(nextVideoId) != null) {
            prewarmedVideoId = nextVideoId
            return
        }
        prewarmedVideoId = nextVideoId
        serviceScope.launch(Dispatchers.IO) {
            try {
                repo.resolvePlayableStream(nextVideoId)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
            }
        }
    }

    private val analyticsListener = object : AnalyticsListener {
        override fun onAudioDecoderInitialized(
            eventTime: AnalyticsListener.EventTime,
            decoderName: String,
            initializedTimestampMs: Long,
            initializationDurationMs: Long,
        ) {
            val container = (application as? AstralApp)?.container ?: return
            container.audioPipelineStatus.update { cur ->
                cur.copy(decoderName = decoderName.ifBlank { null })
            }
        }

        override fun onAudioTrackInitialized(
            eventTime: AnalyticsListener.EventTime,
            audioTrackConfig: AudioSink.AudioTrackConfig,
        ) {
            val container = (application as? AstralApp)?.container ?: return
            val bytesPerSample = encodingBytesPerSample(audioTrackConfig.encoding)
            val channels = Integer.bitCount(audioTrackConfig.channelConfig)
                .takeIf { it in 1..16 }
                ?: exoPlayer?.audioFormat?.channelCount?.takeIf { it > 0 }
            val sampleRate = audioTrackConfig.sampleRate.takeIf { it > 0 }
            val bufferBytes = audioTrackConfig.bufferSize.takeIf { it > 0 }
            val bufferDurationMs = if (
                bytesPerSample > 0 &&
                sampleRate != null &&
                channels != null &&
                channels > 0 &&
                bufferBytes != null
            ) {
                ((bufferBytes.toLong() * 1000L) / (sampleRate.toLong() * channels * bytesPerSample))
                    .toInt()
                    .takeIf { it >= 0 }
            } else {
                null
            }
            container.audioPipelineStatus.update { cur ->
                cur.copy(
                    audioTrackSampleRateHz = sampleRate ?: cur.audioTrackSampleRateHz,
                    audioTrackEncoding = formatCEncoding(audioTrackConfig.encoding),
                    audioTrackChannels = channels ?: cur.audioTrackChannels,
                    bufferSizeBytes = bufferBytes ?: cur.bufferSizeBytes,
                    bufferDurationMs = bufferDurationMs ?: cur.bufferDurationMs,
                    isOffload = audioTrackConfig.offload,
                    isTunneling = audioTrackConfig.tunneling,
                )
            }
        }

        override fun onAudioInputFormatChanged(
            eventTime: AnalyticsListener.EventTime,
            format: Format,
            decoderReuseEvaluation: DecoderReuseEvaluation?,
        ) {
            playbackManager.onPlayerAudioFormatChanged(
                trackId = exoPlayer?.currentMediaItem?.mediaId,
                format = format,
            )
            if (format.sampleMimeType == MimeTypes.AUDIO_RAW) {
                (application as? AstralApp)?.container?.audioPipelineStatus?.update { cur ->
                    if (cur.decoderName == null) cur.copy(decoderName = "PCM Pass-Through") else cur
                }
            }
        }
    }

    private var bitPerfectSink: BitPerfectRoutingSink? = null
    @Volatile
    private var usbBitPerfectPreferred: Boolean = false
    @Volatile
    private var ytMusicEnabledPreferred: Boolean = true

    override fun onCreate() {
        super.onCreate()
        val container = (application as AstralApp).container
        playbackManager = container.playbackManager
        equalizerController = container.equalizerController
        runCatching { container.usbAudioDeviceMonitor.start() }
        container.bluetoothAudioMonitor.onRouteChanged = { snap ->
            syncRouteToPipeline(container, snap)
        }
        runCatching { container.bluetoothAudioMonitor.start() }
        syncRouteToPipeline(container, container.bluetoothAudioMonitor.routeSnapshot.value)

        serviceScope.launch {
            container.preferencesRepository.preferences
                .map { it.usbDacBitPerfectEnabled }
                .distinctUntilChanged()
                .catch { e ->
                    if (e is CancellationException) throw e
                }
                .collect { enabled ->
                    usbBitPerfectPreferred = enabled
                    bitPerfectSink?.usbBitPerfectEnabled = enabled
                }
        }

        serviceScope.launch {
            combine(
                equalizerController.eqConfig,
                equalizerController.status,
                container.usbDacStatus,
            ) { eqCfg, eqStat, usbStatus ->
                formatDspStatus(eqCfg, eqStat, usbStatus.isBitPerfectActive)
            }
                .distinctUntilChanged()
                .catch { e ->
                    if (e is CancellationException) throw e
                }
                .collect { dspLabel ->
                    container.audioPipelineStatus.update { it.copy(dspStatus = dspLabel) }
                }
        }

        var firstQualityEmission = true
        serviceScope.launch {
            container.preferencesRepository.preferences
                .map { Triple(it.ytMusicEnabled, it.ytAudioQualityWifi, it.ytAudioQualityCellular) }
                .distinctUntilChanged()
                .catch { e ->
                    if (e is CancellationException) throw e
                }
                .collect { (ytEnabled, wifi, cellular) ->
                    ytMusicEnabledPreferred = ytEnabled
                    container.ytMusicRepository.updateEnabled(ytEnabled)
                    container.ytMusicRepository.updateQualitySettings(wifi, cellular)
                    if (firstQualityEmission) {
                        firstQualityEmission = false
                    } else {
                        container.ytMusicRepository.clearStreamCache()
                    }
                }
        }

        val notificationProvider = DefaultMediaNotificationProvider.Builder(this)
            .setChannelId(NOTIFICATION_CHANNEL_ID)
            .setChannelName(R.string.playback_notification_channel_name)
            .build()
        notificationProvider.setSmallIcon(R.drawable.ic_stat_astral)
        setMediaNotificationProvider(notificationProvider)

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        val httpFactory = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
        val baseDataSourceFactory = DefaultDataSource.Factory(this, httpFactory)
        val astralDataSourceFactory = DataSource.Factory {
            AstralStreamDataSource(
                baseDataSource = baseDataSourceFactory.createDataSource(),
                container = container,
                isYtMusicEnabled = { ytMusicEnabledPreferred },
            )
        }
        val mediaSourceFactory = DefaultMediaSourceFactory(this)
            .setDataSourceFactory(astralDataSourceFactory)

        val renderersFactory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): AudioSink? {
                val baseSink = super.buildAudioSink(
                    context,
                    enableFloatOutput,
                    enableAudioTrackPlaybackParams,
                )
                val normalSink = baseSink as? DefaultAudioSink ?: return baseSink
                return BitPerfectRoutingSink(
                    context = context,
                    normalSink = normalSink,
                    deviceMonitor = container.usbAudioDeviceMonitor,
                    onStatusChanged = { status -> container.usbDacStatus.value = status },
                    onBitPerfectBypassChanged = { bypass ->
                        equalizerController.setBitPerfectBypass(bypass)
                    },
                    bluetoothMonitor = container.bluetoothAudioMonitor,
                    onSinkConfigChanged = { bufBytes, sr, bits, resamplerLabel ->
                        container.audioPipelineStatus.update { cur ->
                            val channels = cur.audioTrackChannels ?: 2
                            val bytesPerSample = if (bits != null && bits > 0) (bits + 7) / 8 else 2
                            val durationMs = if (
                                resamplerLabel.startsWith("AAudio") &&
                                sr != null && sr > 0 && bufBytes > 0
                            ) {
                                ((bufBytes.toLong() * 1000L) / (sr.toLong() * channels * bytesPerSample))
                                    .toInt()
                                    .takeIf { it >= 0 }
                            } else {
                                cur.bufferDurationMs
                            }
                            cur.copy(
                                resamplerStatus = resamplerLabel,
                                audioTrackSampleRateHz = sr ?: cur.audioTrackSampleRateHz,
                                audioTrackEncoding = if (resamplerLabel.startsWith("AAudio") && bits != null) {
                                    "AAudio PCM $bits-bit"
                                } else {
                                    cur.audioTrackEncoding
                                },
                                bufferSizeBytes = bufBytes.takeIf { it > 0 } ?: cur.bufferSizeBytes,
                                bufferDurationMs = durationMs ?: cur.bufferDurationMs,
                            )
                        }
                    },
                ).also { sink ->
                    sink.usbBitPerfectEnabled = usbBitPerfectPreferred
                    bitPerfectSink = sink
                }
            }
        }.setEnableAudioFloatOutput(true)

        val player = ExoPlayer.Builder(this, renderersFactory)
            .setMediaSourceFactory(mediaSourceFactory)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .setMaxSeekToPreviousPositionMs(BACK_RESTART_THRESHOLD_MS)
            .setPauseAtEndOfMediaItems(false)
            .build()

        player.addAnalyticsListener(analyticsListener)
        player.addListener(audioSessionListener)
        exoPlayer = player
        if (player.audioSessionId != C.AUDIO_SESSION_ID_UNSET && player.audioSessionId > 0) {
            equalizerController.attachToAudioSession(player.audioSessionId)
        }

        serviceScope.launch {
            container.preferencesRepository.preferences
                .map { it.pauseOnHeadsetDisconnect }
                .distinctUntilChanged()
                .collect { pauseOnNoisy ->
                    player.setHandleAudioBecomingNoisy(pauseOnNoisy)
                }
        }

        val sessionPlayer = object : ForwardingPlayer(player) {
            override fun addListener(listener: Player.Listener) {
                sessionListeners.add(listener)
                super.addListener(listener)
            }

            override fun removeListener(listener: Player.Listener) {
                sessionListeners.remove(listener)
                super.removeListener(listener)
            }

            override fun seekToPreviousMediaItem() {
                wrappedPlayer.seekToPrevious()
            }

            override fun getShuffleModeEnabled(): Boolean {
                return playbackManager.isShuffled()
            }

            override fun setShuffleModeEnabled(shuffleModeEnabled: Boolean) {
                playbackManager.setShuffleEnabled(shuffleModeEnabled)
            }
        }

        serviceScope.launch {
            playbackManager.playbackState
                .map { it.isShuffled }
                .distinctUntilChanged()
                .collect { shuffled ->
                    val events = Player.Events(
                        FlagSet.Builder().add(Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED).build(),
                    )
                    sessionListeners.forEach { listener ->
                        listener.onShuffleModeEnabledChanged(shuffled)
                        listener.onEvents(sessionPlayer, events)
                    }
                }
        }

        val launchIntent = Intent(this, MainActivity::class.java)
        val sessionActivity = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val callback = object : MediaSession.Callback {
            override fun onPlaybackResumption(
                mediaSession: MediaSession,
                controller: MediaSession.ControllerInfo,
            ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
                val future = SettableFuture.create<MediaSession.MediaItemsWithStartPosition>()
                serviceScope.launch {
                    try {
                        future.set(playbackManager.buildPlaybackResumptionItems())
                    } catch (e: Throwable) {
                        future.setException(e)
                    }
                }
                return future
            }
        }

        mediaSession = MediaSession.Builder(this, sessionPlayer)
            .setSessionActivity(sessionActivity)
            .setCallback(callback)
            .setBitmapLoader(
                AstralMediaSessionBitmapLoader(
                    context = applicationContext,
                    onlineSourceRepository = container.onlineSourceRepository,
                ),
            )
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        playbackManager.flushSessionBlocking(exoPlayer?.currentPosition ?: 0L)
        if (!isPlaybackOngoing()) {
            pauseAllPlayersAndStopSelf()
        }
    }

    override fun onDestroy() {
        val appContainer = (application as AstralApp).container
        bitPerfectSink?.usbBitPerfectEnabled = false
        bitPerfectSink = null
        equalizerController.setBitPerfectBypass(false)
        playbackManager.flushSessionBlocking(exoPlayer?.currentPosition ?: 0L)
        serviceScope.cancel()
        sessionListeners.clear()
        mediaSession?.run {
            release()
            mediaSession = null
        }
        exoPlayer?.run {
            equalizerController.detachSession(audioSessionId)
            removeListener(audioSessionListener)
            removeAnalyticsListener(analyticsListener)
            release()
            exoPlayer = null
        }
        appContainer.bluetoothAudioMonitor.onRouteChanged = null
        appContainer.bluetoothAudioMonitor.stop()
        appContainer.usbAudioDeviceMonitor.stop()
        super.onDestroy()
    }

    private fun syncRouteToPipeline(
        container: AppContainer,
        snap: ActiveAudioRouteSnapshot,
    ) {
        bitPerfectSink?.onAudioRouteChanged(snap)
        container.audioPipelineStatus.update { cur ->
            val updatedResampler = when {
                snap.routeType != AudioOutputRouteType.BLUETOOTH_A2DP &&
                    (cur.resamplerStatus.startsWith("Bluetooth") || cur.resamplerStatus.startsWith("BT ")) ->
                    "Android Audio Mixer"
                snap.routeType == AudioOutputRouteType.BLUETOOTH_A2DP &&
                    snap.bluetoothStatus.isHiResCodec &&
                    cur.resamplerStatus == "Android Audio Mixer" ->
                    "Bluetooth Hi-Res Ready (${snap.bluetoothStatus.codecName})"
                else -> cur.resamplerStatus
            }
            cur.copy(
                outputDeviceName = snap.deviceName,
                outputRouteType = snap.routeType,
                outputTransportLabel = snap.transportLabel,
                supportedDeviceRates = snap.supportedRates,
                supportedDeviceEncodings = snap.supportedEncodings,
                bluetoothStatus = snap.bluetoothStatus,
                resamplerStatus = updatedResampler,
            )
        }
    }

    private fun formatDspStatus(
        eqConfig: EqConfig,
        eqStatus: EqualizerRuntimeStatus,
        bitPerfectBypassed: Boolean,
    ): String {
        if (bitPerfectBypassed) return "Bypassed (Bit-Perfect)"
        if (!eqConfig.enabled) return "Off (Unity Gain)"
        val engine = when {
            eqStatus.usingDynamicsProcessing -> "DynamicsProcessing"
            eqStatus.usingLegacyEqualizer -> "Equalizer API"
            else -> "EQ"
        }
        val presetName = com.fahriadison.astral.core.model.EqPresets.BUILT_INS
            .firstOrNull { it.id == eqConfig.presetId }?.name
            ?: eqConfig.presetId.replaceFirstChar { it.uppercase() }
        return "10-Band $engine · $presetName"
    }

    private fun encodingBytesPerSample(encoding: Int): Int {
        return when (encoding) {
            C.ENCODING_PCM_8BIT -> 1
            C.ENCODING_PCM_16BIT -> 2
            C.ENCODING_PCM_24BIT, C.ENCODING_PCM_24BIT_BIG_ENDIAN -> 3
            C.ENCODING_PCM_32BIT, C.ENCODING_PCM_32BIT_BIG_ENDIAN, C.ENCODING_PCM_FLOAT -> 4
            else -> 0
        }
    }

    private fun formatCEncoding(encoding: Int): String {
        return when (encoding) {
            C.ENCODING_PCM_16BIT -> "PCM 16-bit"
            C.ENCODING_PCM_24BIT, C.ENCODING_PCM_24BIT_BIG_ENDIAN -> "PCM 24-bit"
            C.ENCODING_PCM_32BIT, C.ENCODING_PCM_32BIT_BIG_ENDIAN -> "PCM 32-bit"
            C.ENCODING_PCM_FLOAT -> "PCM Float 32-bit"
            C.ENCODING_PCM_8BIT -> "PCM 8-bit"
            C.ENCODING_AC3 -> "AC-3"
            C.ENCODING_E_AC3 -> "E-AC-3"
            C.ENCODING_AAC_LC, C.ENCODING_AAC_HE_V1, C.ENCODING_AAC_HE_V2 -> "AAC Offload"
            C.ENCODING_OPUS -> "Opus Offload"
            else -> "Unknown ($encoding)"
        }
    }

    private class AstralStreamDataSource(
        private val baseDataSource: DataSource,
        private val container: AppContainer,
        private val isYtMusicEnabled: () -> Boolean,
    ) : DataSource {

        override fun addTransferListener(transferListener: TransferListener) {
            baseDataSource.addTransferListener(transferListener)
        }

        override fun open(dataSpec: DataSpec): Long {
            val uri = dataSpec.uri
            if (uri.scheme.equals("astral", ignoreCase = true) &&
                uri.host.equals("ytmusic", ignoreCase = true)
            ) {
                return openYouTubeMusicWithFallback(dataSpec, uri)
            }
            if (uri.scheme.equals("astral", ignoreCase = true) &&
                uri.host.equals("remote", ignoreCase = true)
            ) {
                val resolved = container.onlineSourceRepository.resolveStreamSpec(uri)
                    ?: throw IOException("Stream server pribadi tidak tersedia")
                val targetSpec = dataSpec.buildUpon()
                    .setUri(Uri.parse(resolved.url))
                    .setHttpRequestHeaders(resolved.headers)
                    .build()
                return baseDataSource.open(targetSpec)
            }
            return baseDataSource.open(dataSpec)
        }

        private fun openYouTubeMusicWithFallback(dataSpec: DataSpec, uri: Uri): Long {
            if (!isYtMusicEnabled()) {
                throw IOException("YouTube Music sedang dinonaktifkan")
            }
            val videoId = uri.lastPathSegment?.takeIf { it.isNotBlank() }
                ?: throw IOException("ID audio YouTube Music tidak valid")

            val failedProfiles = linkedSetOf<String>()
            var lastError: Throwable? = null
            for (attempt in 0..MAX_YT_OPEN_FALLBACKS) {
                val resolved: YtResolvedStream? = if (attempt == 0) {
                    container.ytMusicRepository.peekCachedStream(videoId)
                        ?: runBlocking(Dispatchers.IO) {
                            withTimeoutOrNull(YT_RESOLVE_TIMEOUT_MS) {
                                container.ytMusicRepository.resolvePlayableStream(videoId)
                            }
                        }
                } else {
                    runBlocking(Dispatchers.IO) {
                        withTimeoutOrNull(YT_RESOLVE_TIMEOUT_MS) {
                            container.ytMusicRepository.resolvePlayableStream(
                                videoId = videoId,
                                excludedProfiles = failedProfiles.toSet(),
                                forceRefresh = true,
                            )
                        }
                    }
                }

                if (resolved == null) {
                    break
                }
                if (attempt > 0 && resolved.clientProfile in failedProfiles) {
                    break
                }

                val targetSpec = dataSpec.buildUpon()
                    .setUri(Uri.parse(resolved.url))
                    .setHttpRequestHeaders(resolved.headers)
                    .build()

                try {
                    return baseDataSource.open(targetSpec)
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    runCatching { baseDataSource.close() }
                    val code = extractHttpResponseCode(t)
                    if ((code == 403 || code == 404 || code == 410) && attempt < MAX_YT_OPEN_FALLBACKS) {
                        failedProfiles.add(resolved.clientProfile)
                        container.ytMusicRepository.invalidateSessionAndCache(videoId)
                        lastError = t
                        continue
                    }
                    throw t
                }
            }

            if (lastError != null) {
                throw lastError
            }
            throw IOException("Stream audio YouTube Music tidak tersedia atau diblokir (403)")
        }

        private fun extractHttpResponseCode(throwable: Throwable): Int? {
            var cursor: Throwable? = throwable
            var depth = 0
            while (cursor != null && depth < 6) {
                if (cursor is HttpDataSource.InvalidResponseCodeException) {
                    return cursor.responseCode
                }
                cursor = cursor.cause
                depth++
            }
            return null
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            return baseDataSource.read(buffer, offset, length)
        }

        override fun getUri(): Uri? = baseDataSource.uri

        override fun getResponseHeaders(): Map<String, List<String>> = baseDataSource.responseHeaders

        override fun close() {
            baseDataSource.close()
        }
    }

    companion object {
        private const val NOTIFICATION_CHANNEL_ID = "astral_playback"
        private const val BACK_RESTART_THRESHOLD_MS = 10_000L
        private const val YT_RESOLVE_TIMEOUT_MS = 2_800L
        private const val MAX_YT_OPEN_FALLBACKS = 2
    }
}
