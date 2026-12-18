package com.fahriadison.astral.core.audio

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.FlagSet
import androidx.media3.common.Format
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Tracks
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
import androidx.media3.exoplayer.audio.DefaultAudioTrackBufferSizeProvider
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.fahriadison.astral.AstralApp
import com.fahriadison.astral.MainActivity
import com.fahriadison.astral.R
import com.fahriadison.astral.core.datastore.UserPreferencesRepository
import com.fahriadison.astral.core.di.AppContainer
import com.fahriadison.astral.core.model.AudioOutputRouteType
import com.fahriadison.astral.core.model.EqConfig
import com.fahriadison.astral.core.model.EqualizerRuntimeStatus
import com.fahriadison.astral.core.model.YtResolvedStream
import com.fahriadison.astral.widget.AstralWidgetSyncManager
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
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
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Foreground Media3 session service managing gapless ExoPlayer lifecycle,
 * audio focus, becoming-noisy handling, and hardware/lockscreen media controls.
 */
@OptIn(UnstableApi::class)
class AstralPlaybackService : MediaSessionService() {

    private val serviceScope = CoroutineScope(
        SupervisorJob() + Dispatchers.Main.immediate + CoroutineExceptionHandler { _, throwable ->
            Log.e("AstralPlaybackService", "Uncaught coroutine error", throwable)
        },
    )

    private var exoPlayer: ExoPlayer? = null
    private var mediaSession: MediaSession? = null
    private lateinit var playbackManager: PlaybackManager
    private lateinit var equalizerController: AstralEqualizerController
    private val sessionListeners = CopyOnWriteArraySet<Player.Listener>()

    private var prewarmedVideoId: String? = null
    private val scrobbleEmitter = ScrobbleBroadcastEmitter()
    @Volatile
    private var resumeOnHeadsetConnectEnabled: Boolean = false
    @Volatile
    private var broadcastPlaybackStatusEnabled: Boolean = false
    private var audioDeviceCallback: AudioDeviceCallback? = null
    private var headsetCallbackRegisteredAtMs: Long = 0L
    @Volatile
    private var crossfadeSeconds: Int = 0
    @Volatile
    private var usbBitPerfectActive: Boolean = false
    private var crossfadeFadeInJob: kotlinx.coroutines.Job? = null
    private var isCrossfadeFadingIn: Boolean = false

    private val audioSessionListener = object : Player.Listener {
        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            if (audioSessionId != C.AUDIO_SESSION_ID_UNSET && audioSessionId > 0) {
                equalizerController.attachToAudioSession(audioSessionId)
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_READY) {
                syncAudioPipelineFromPlayer(exoPlayer)
            }
        }

        override fun onTracksChanged(tracks: Tracks) {
            syncAudioPipelineFromPlayer(exoPlayer)
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            prewarmNextYtTrack()
            syncAudioPipelineFromPlayer(exoPlayer)
            val player = exoPlayer
            if (player != null && crossfadeSeconds > 0 && !usbBitPerfectActive && mediaItem != null) {
                startCrossfadeFadeIn(player, crossfadeSeconds)
            } else if (player != null && player.volume < 0.999f) {
                player.volume = 1f
            }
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
            syncAudioPipelineFromPlayer(
                player = exoPlayer,
                decoderNameHint = decoderName.ifBlank { null },
            )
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
            val encodingLabel = formatCEncoding(audioTrackConfig.encoding)
            container.audioPipelineStatus.update { cur ->
                cur.copy(
                    audioTrackSampleRateHz = sampleRate ?: cur.audioTrackSampleRateHz,
                    audioTrackEncoding = encodingLabel ?: cur.audioTrackEncoding,
                    audioTrackChannels = channels ?: cur.audioTrackChannels,
                    bufferSizeBytes = bufferBytes ?: cur.bufferSizeBytes,
                    bufferDurationMs = bufferDurationMs ?: cur.bufferDurationMs,
                    isOffload = audioTrackConfig.offload,
                    isTunneling = audioTrackConfig.tunneling,
                )
            }
            playbackManager.onAudioTrackConfigResolved(
                trackId = exoPlayer?.currentMediaItem?.mediaId,
                sampleRateHz = sampleRate,
                channelCount = channels,
            )
            syncAudioPipelineFromPlayer(exoPlayer)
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
            val decoderHint = when {
                !decoderReuseEvaluation?.decoderName.isNullOrBlank() -> decoderReuseEvaluation?.decoderName
                format.sampleMimeType == MimeTypes.AUDIO_RAW -> "PCM Pass-Through"
                else -> null
            }
            syncAudioPipelineFromPlayer(exoPlayer, decoderNameHint = decoderHint)
        }
    }

    private fun syncAudioPipelineFromPlayer(
        player: ExoPlayer?,
        decoderNameHint: String? = null,
    ) {
        val container = (application as? AstralApp)?.container ?: return
        val audioFormat = player?.audioFormat
        val formatRate = audioFormat?.sampleRate?.takeIf { it > 0 }
        val formatChannels = audioFormat?.channelCount?.takeIf { it > 0 }
        val formatEncoding = audioFormat?.pcmEncoding
            ?.takeIf { it != Format.NO_VALUE && it != C.ENCODING_INVALID }
            ?.let(::formatCEncoding)
        val rawPassThrough = audioFormat?.sampleMimeType == MimeTypes.AUDIO_RAW
        val fallbackDecoder = when {
            rawPassThrough -> "PCM Pass-Through"
            !audioFormat?.codecs.isNullOrBlank() -> audioFormat?.codecs
            !audioFormat?.sampleMimeType.isNullOrBlank() -> audioFormat?.sampleMimeType
            else -> null
        }
        container.audioPipelineStatus.update { cur ->
            val resolvedDecoder = decoderNameHint?.takeIf { it.isNotBlank() }
                ?: if (rawPassThrough) "PCM Pass-Through" else (cur.decoderName ?: fallbackDecoder)
            cur.copy(
                decoderName = resolvedDecoder,
                audioTrackSampleRateHz = cur.audioTrackSampleRateHz ?: formatRate,
                audioTrackChannels = cur.audioTrackChannels ?: formatChannels,
                audioTrackEncoding = cur.audioTrackEncoding ?: formatEncoding,
            )
        }
    }

    private var bitPerfectSink: BitPerfectRoutingSink? = null
    private var sessionBitmapLoader: AstralMediaSessionBitmapLoader? = null
    private val silenceActiveFlow = MutableStateFlow(false)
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
                equalizerController.replayGainStatus,
            ) { eqCfg, eqStat, usbStatus, rgGainDb ->
                formatDspStatus(eqCfg, eqStat, usbStatus.isBitPerfectActive, rgGainDb)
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
        notificationProvider.setSmallIcon(R.drawable.ic_notif_blackhole)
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
                // Conservative PCM AudioTrack headroom (350ms min / 4x multiplier) prevents
                // wired earphone underrun crackle during UI/decoder scheduling jitter.
                val bufferSizeProvider = DefaultAudioTrackBufferSizeProvider.Builder()
                    .setMinPcmBufferDurationUs(350_000)
                    .setMaxPcmBufferDurationUs(1_000_000)
                    .setPcmBufferMultiplicationFactor(4)
                    .build()
                val normalSink = DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .setAudioTrackBufferSizeProvider(bufferSizeProvider)
                    .build()
                return BitPerfectRoutingSink(
                    context = context,
                    normalSink = normalSink,
                    deviceMonitor = container.usbAudioDeviceMonitor,
                    onStatusChanged = { status -> container.usbDacStatus.value = status },
                    onBitPerfectBypassChanged = { bypass ->
                        equalizerController.setBitPerfectBypass(bypass)
                    },
                    bluetoothMonitor = container.bluetoothAudioMonitor,
                    onSinkConfigChanged = { bufBytes, sr, bits, channels, resamplerLabel ->
                        container.audioPipelineStatus.update { cur ->
                            val effectiveChannels = channels ?: cur.audioTrackChannels ?: 2
                            val bytesPerSample = if (bits != null && bits > 0) (bits + 7) / 8 else 2
                            val durationMs = if (
                                resamplerLabel.startsWith("AAudio") &&
                                sr != null && sr > 0 && bufBytes > 0
                            ) {
                                ((bufBytes.toLong() * 1000L) / (sr.toLong() * effectiveChannels * bytesPerSample))
                                    .toInt()
                                    .takeIf { it >= 0 }
                            } else {
                                cur.bufferDurationMs
                            }
                            cur.copy(
                                resamplerStatus = resamplerLabel,
                                audioTrackSampleRateHz = sr ?: cur.audioTrackSampleRateHz,
                                audioTrackChannels = channels ?: cur.audioTrackChannels,
                                audioTrackEncoding = if (resamplerLabel.startsWith("AAudio") && bits != null) {
                                    "AAudio PCM $bits-bit"
                                } else {
                                    cur.audioTrackEncoding ?: bits?.let { "PCM $it-bit" }
                                },
                                bufferSizeBytes = bufBytes.takeIf { it > 0 } ?: cur.bufferSizeBytes,
                                bufferDurationMs = durationMs ?: cur.bufferDurationMs,
                            )
                        }
                    },
                    onSilenceStateChanged = { silent ->
                        silenceActiveFlow.value = silent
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

        serviceScope.launch {
            container.preferencesRepository.preferences
                .map { it.resumeOnHeadsetConnect to it.broadcastPlaybackStatus }
                .distinctUntilChanged()
                .collect { (resumeOnConnect, broadcastStatus) ->
                    resumeOnHeadsetConnectEnabled = resumeOnConnect
                    broadcastPlaybackStatusEnabled = broadcastStatus
                    if (!broadcastStatus) {
                        scrobbleEmitter.reset()
                    }
                }
        }

        serviceScope.launch {
            combine(
                playbackManager.playbackState
                    .map { it.currentTrack to it.isPlaying }
                    .distinctUntilChanged(),
                container.preferencesRepository.preferences
                    .map { it.broadcastPlaybackStatus }
                    .distinctUntilChanged(),
            ) { (track, isPlaying), enabled ->
                Triple(track, isPlaying, enabled)
            }.collect { (track, isPlaying, enabled) ->
                val pos = exoPlayer?.currentPosition?.coerceAtLeast(0L) ?: 0L
                scrobbleEmitter.onPlaybackChanged(
                    context = applicationContext,
                    enabled = enabled,
                    track = track,
                    isPlaying = isPlaying,
                    positionMs = pos,
                )
            }
        }

        registerHeadsetAutoResumeCallback(player)

        serviceScope.launch {
            combine(
                container.preferencesRepository.preferences
                    .map { it.crossfadeSeconds.coerceIn(0, 12) }
                    .distinctUntilChanged(),
                container.usbDacStatus
                    .map { it.isBitPerfectActive }
                    .distinctUntilChanged(),
            ) { cfSec, bitPerfect -> cfSec to bitPerfect }
                .collect { (cfSec, bitPerfect) ->
                    crossfadeSeconds = cfSec
                    usbBitPerfectActive = bitPerfect
                    if (cfSec <= 0 || bitPerfect) {
                        crossfadeFadeInJob?.cancel()
                        isCrossfadeFadingIn = false
                        if (player.volume < 0.999f) {
                            player.volume = 1f
                        }
                    }
                }
        }

        serviceScope.launch {
            while (true) {
                val cfSec = crossfadeSeconds
                if (cfSec > 0 && !usbBitPerfectActive && player.isPlaying && !isCrossfadeFadingIn) {
                    val durationMs = player.duration
                    val posMs = player.currentPosition
                    val fadeMs = cfSec * 1_000L
                    if (durationMs > fadeMs * 2L + 2_000L && posMs >= 0L) {
                        val remainingMs = durationMs - posMs
                        if (remainingMs in 0L..fadeMs) {
                            val progress = ((fadeMs - remainingMs).toFloat() / fadeMs.toFloat()).coerceIn(0f, 1f)
                            val curved = (0.5f * (1f + kotlin.math.cos(kotlin.math.PI * progress).toFloat()))
                                .coerceIn(0.05f, 1f)
                            player.volume = curved
                        } else if (player.volume < 0.999f) {
                            player.volume = 1f
                        }
                    } else if (player.volume < 0.999f) {
                        player.volume = 1f
                    }
                    kotlinx.coroutines.delay(80L)
                } else {
                    if (!isCrossfadeFadingIn && player.volume < 0.999f) {
                        player.volume = 1f
                    }
                    kotlinx.coroutines.delay(350L)
                }
            }
        }

        serviceScope.launch {
            combine(
                container.preferencesRepository.preferences
                    .map { Triple(UserPreferencesRepository.snapPlaybackSpeed(it.playbackSpeed), it.preservePitch, it.skipSilenceEnabled) }
                    .distinctUntilChanged(),
                silenceActiveFlow,
                container.usbDacStatus.map { it.isBitPerfectActive }.distinctUntilChanged(),
            ) { (userSpeed, preservePitch, skipSilence), isSilent, isBitPerfect ->
                bitPerfectSink?.skipSilenceMonitorEnabled = skipSilence && !isBitPerfect
                if (isBitPerfect) {
                    PlaybackParameters.DEFAULT
                } else {
                    val effectiveSpeed = if (skipSilence && isSilent) maxOf(userSpeed, 2.0f) else userSpeed
                    val effectivePitch = if (preservePitch) 1.0f else effectiveSpeed
                    PlaybackParameters(effectiveSpeed, effectivePitch)
                }
            }
                .distinctUntilChanged()
                .catch { e ->
                    if (e is CancellationException) throw e
                }
                .collect { params ->
                    player.playbackParameters = params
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

        val bitmapLoader = AstralMediaSessionBitmapLoader(context = applicationContext)
        sessionBitmapLoader = bitmapLoader
        mediaSession = MediaSession.Builder(this, sessionPlayer)
            .setSessionActivity(sessionActivity)
            .setCallback(callback)
            .setBitmapLoader(bitmapLoader)
            .build()
        isServiceRunning = true
        AstralWidgetSyncManager.attach(this, serviceScope)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TOGGLE_PLAYBACK -> {
                ensureForegroundForColdStart()
                serviceScope.launch {
                    val player = exoPlayer
                    if (player != null && player.isPlaying) {
                        player.pause()
                    } else if (player != null && player.mediaItemCount > 0) {
                        player.play()
                    } else {
                        val resumed = resumeLastSessionOnPlayer()
                        if (!resumed) {
                            stopForegroundAndSelfSafely()
                        }
                    }
                }
            }
            ACTION_RESUME_LAST_SESSION -> {
                ensureForegroundForColdStart()
                serviceScope.launch {
                    val resumed = resumeLastSessionOnPlayer()
                    if (!resumed) {
                        stopForegroundAndSelfSafely()
                    }
                }
            }
        }
        return super.onStartCommand(intent, flags, startId)
    }

    private fun ensureForegroundForColdStart() {
        runCatching {
            val nm = getSystemService(NotificationManager::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && nm != null) {
                if (nm.getNotificationChannel(NOTIFICATION_CHANNEL_ID) == null) {
                    val channel = NotificationChannel(
                        NOTIFICATION_CHANNEL_ID,
                        "Astral Playback",
                        NotificationManager.IMPORTANCE_LOW,
                    )
                    nm.createNotificationChannel(channel)
                }
            }
            val notification = NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("Astral")
                .setContentText("Memuat sesi terakhir...")
                .setOngoing(true)
                .setSilent(true)
                .build()
            val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            } else {
                0
            }
            ServiceCompat.startForeground(this, COLD_START_NOTIFICATION_ID, notification, fgsType)
        }
    }

    private suspend fun resumeLastSessionOnPlayer(): Boolean {
        val player = exoPlayer ?: return false
        return runCatching {
            val itemsWithPos = playbackManager.buildPlaybackResumptionItems()
            if (itemsWithPos.mediaItems.isEmpty()) {
                false
            } else {
                val startIdx = itemsWithPos.startIndex.coerceIn(0, itemsWithPos.mediaItems.lastIndex)
                val startPos = itemsWithPos.startPositionMs.coerceAtLeast(0L)
                player.setMediaItems(itemsWithPos.mediaItems, startIdx, startPos)
                player.prepare()
                player.play()
                true
            }
        }.getOrDefault(false)
    }

    private fun startCrossfadeFadeIn(player: ExoPlayer, cfSec: Int) {
        crossfadeFadeInJob?.cancel()
        val fadeInMs = (cfSec * 1_000L).coerceIn(500L, 3_000L)
        crossfadeFadeInJob = serviceScope.launch {
            isCrossfadeFadingIn = true
            try {
                val startMs = SystemClock.elapsedRealtime()
                player.volume = 0.08f
                while (true) {
                    if (crossfadeSeconds <= 0 || usbBitPerfectActive || !player.isPlaying) {
                        player.volume = 1f
                        break
                    }
                    val elapsed = SystemClock.elapsedRealtime() - startMs
                    val progress = (elapsed.toFloat() / fadeInMs.toFloat()).coerceIn(0f, 1f)
                    val curved = (0.08f + 0.92f * (0.5f * (1f - kotlin.math.cos(kotlin.math.PI * progress).toFloat())))
                        .coerceIn(0.08f, 1f)
                    player.volume = curved
                    if (progress >= 1f) {
                        player.volume = 1f
                        break
                    }
                    kotlinx.coroutines.delay(50L)
                }
            } finally {
                isCrossfadeFadingIn = false
            }
        }
    }

    private fun stopForegroundAndSelfSafely() {
        runCatching {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        }
        runCatching { stopSelf() }
    }

    private fun registerHeadsetAutoResumeCallback(player: ExoPlayer) {
        val audioManager = getSystemService(AudioManager::class.java) ?: return
        headsetCallbackRegisteredAtMs = SystemClock.elapsedRealtime()
        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
                if (!resumeOnHeadsetConnectEnabled) return
                if ((SystemClock.elapsedRealtime() - headsetCallbackRegisteredAtMs) < 1_500L) return
                val hasRelevantOutput = addedDevices.any { info ->
                    info.isSink && isRelevantHeadsetOrExternalOutput(info.type)
                }
                if (!hasRelevantOutput) return
                if (!player.isPlaying && player.mediaItemCount > 0) {
                    player.play()
                }
            }
        }
        audioDeviceCallback = callback
        audioManager.registerAudioDeviceCallback(callback, Handler(Looper.getMainLooper()))
    }

    private fun isRelevantHeadsetOrExternalOutput(type: Int): Boolean {
        return type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
            type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
            type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
            type == AudioDeviceInfo.TYPE_USB_HEADSET ||
            type == AudioDeviceInfo.TYPE_USB_DEVICE ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && type == AudioDeviceInfo.TYPE_BLE_HEADSET)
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
        isServiceRunning = false
        AstralWidgetSyncManager.detach(this)
        audioDeviceCallback?.let { cb ->
            runCatching { getSystemService(AudioManager::class.java)?.unregisterAudioDeviceCallback(cb) }
        }
        audioDeviceCallback = null
        scrobbleEmitter.reset()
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
        sessionBitmapLoader?.release()
        sessionBitmapLoader = null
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
                snap.routeType != AudioOutputRouteType.USB_DAC &&
                    (cur.resamplerStatus.startsWith("AAudio") ||
                        cur.resamplerStatus.startsWith("USB ") ||
                        cur.resamplerStatus.startsWith("Bypassed")) ->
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
        replayGainDb: Float? = null,
    ): String {
        if (bitPerfectBypassed) return "Bypassed (Bit-Perfect)"
        val parts = buildList {
            if (eqConfig.enabled) {
                val engine = when {
                    eqStatus.usingDynamicsProcessing -> "DynamicsProcessing"
                    eqStatus.usingLegacyEqualizer -> "Equalizer API"
                    else -> "EQ"
                }
                val presetName = com.fahriadison.astral.core.model.EqPresets.BUILT_INS
                    .firstOrNull { it.id == eqConfig.presetId }?.name
                    ?: eqConfig.presetId.replaceFirstChar { it.uppercase() }
                add("10-Band $engine · $presetName")
            }
            replayGainDb?.let { g ->
                val sign = if (g >= 0f) "+" else ""
                add("RG $sign${String.format(java.util.Locale.US, "%.1f", g)} dB")
            }
        }
        return if (parts.isEmpty()) "Off (Unity Gain)" else parts.joinToString(" · ")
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

    private fun formatCEncoding(encoding: Int): String? {
        if (encoding == Format.NO_VALUE || encoding == C.ENCODING_INVALID || encoding <= 0) {
            return null
        }
        return when (encoding) {
            C.ENCODING_PCM_16BIT -> "PCM 16-bit"
            C.ENCODING_PCM_24BIT, C.ENCODING_PCM_24BIT_BIG_ENDIAN -> "PCM 24-bit"
            C.ENCODING_PCM_32BIT, C.ENCODING_PCM_32BIT_BIG_ENDIAN -> "PCM 32-bit"
            C.ENCODING_PCM_FLOAT -> "PCM Float 32-bit"
            C.ENCODING_PCM_8BIT -> "PCM 8-bit"
            C.ENCODING_MP3 -> "MP3 Offload"
            C.ENCODING_AC3 -> "AC-3 Offload"
            C.ENCODING_E_AC3 -> "E-AC-3 Offload"
            C.ENCODING_E_AC3_JOC -> "E-AC-3 JOC"
            C.ENCODING_DTS -> "DTS Offload"
            C.ENCODING_DTS_HD -> "DTS-HD Offload"
            C.ENCODING_DOLBY_TRUEHD -> "TrueHD Offload"
            C.ENCODING_AAC_LC, C.ENCODING_AAC_HE_V1, C.ENCODING_AAC_HE_V2 -> "AAC Offload"
            C.ENCODING_OPUS -> "Opus Offload"
            else -> "Audio Encoding #$encoding"
        }
    }

    internal class AstralStreamDataSource(
        private val baseDataSource: DataSource,
        private val isYtMusicEnabled: () -> Boolean,
        private val peekCachedStream: (String) -> YtResolvedStream?,
        private val resolveStream: suspend (videoId: String, excludedProfiles: Set<String>, forceRefresh: Boolean) -> YtResolvedStream?,
        private val invalidateSessionAndCache: (String) -> Unit,
    ) : DataSource {

        constructor(
            baseDataSource: DataSource,
            container: AppContainer,
            isYtMusicEnabled: () -> Boolean,
        ) : this(
            baseDataSource = baseDataSource,
            isYtMusicEnabled = isYtMusicEnabled,
            peekCachedStream = { videoId -> container.ytMusicRepository.peekCachedStream(videoId) },
            resolveStream = { videoId, excludedProfiles, forceRefresh ->
                container.ytMusicRepository.resolvePlayableStream(
                    videoId = videoId,
                    excludedProfiles = excludedProfiles,
                    forceRefresh = forceRefresh,
                )
            },
            invalidateSessionAndCache = { videoId ->
                container.ytMusicRepository.invalidateSessionAndCache(videoId)
            },
        )

        private val closed = AtomicBoolean(false)
        private val activeResolveJob = AtomicReference<Job?>(null)

        override fun addTransferListener(transferListener: TransferListener) {
            baseDataSource.addTransferListener(transferListener)
        }

        override fun open(dataSpec: DataSpec): Long {
            closed.set(false)
            val uri = dataSpec.uri
            if (uri.scheme.equals("astral", ignoreCase = true) &&
                uri.host.equals("ytmusic", ignoreCase = true)
            ) {
                val videoId = uri.lastPathSegment?.takeIf { it.isNotBlank() }
                    ?: throw IOException("ID audio YouTube Music tidak valid")
                return openYouTubeMusicWithFallback(videoId) { resolved ->
                    val targetSpec = dataSpec.buildUpon()
                        .setUri(Uri.parse(resolved.url))
                        .setHttpRequestHeaders(resolved.headers)
                        .build()
                    baseDataSource.open(targetSpec)
                }
            }
            return baseDataSource.open(dataSpec)
        }

        internal fun openYouTubeMusicForTest(
            videoId: String,
            openTarget: (YtResolvedStream) -> Long = { 0L },
        ): Long {
            closed.set(false)
            return openYouTubeMusicWithFallback(videoId, openTarget)
        }

        private fun openYouTubeMusicWithFallback(
            videoId: String,
            openTarget: (YtResolvedStream) -> Long,
        ): Long {
            if (!isYtMusicEnabled()) {
                throw IOException("YouTube Music sedang dinonaktifkan")
            }

            val failedProfiles = linkedSetOf<String>()
            var lastError: Throwable? = null
            for (attempt in 0..MAX_YT_OPEN_FALLBACKS) {
                if (closed.get()) {
                    throw IOException("Stream audio YouTube Music dibatalkan")
                }
                val resolved: YtResolvedStream? = if (attempt == 0) {
                    peekCachedStream(videoId) ?: resolveWithCancellation(
                        videoId = videoId,
                        excludedProfiles = emptySet(),
                        forceRefresh = false,
                    )
                } else {
                    resolveWithCancellation(
                        videoId = videoId,
                        excludedProfiles = failedProfiles.toSet(),
                        forceRefresh = true,
                    )
                }

                if (closed.get()) {
                    throw IOException("Stream audio YouTube Music dibatalkan")
                }
                if (resolved == null) {
                    break
                }
                if (attempt > 0 && resolved.clientProfile in failedProfiles) {
                    break
                }

                try {
                    return openTarget(resolved)
                } catch (e: CancellationException) {
                    throw if (closed.get()) IOException("Stream audio YouTube Music dibatalkan", e) else e
                } catch (t: Throwable) {
                    runCatching { baseDataSource.close() }
                    if (closed.get()) {
                        throw IOException("Stream audio YouTube Music dibatalkan", t)
                    }
                    val code = extractHttpResponseCode(t)
                    if ((code == 403 || code == 404 || code == 410) && attempt < MAX_YT_OPEN_FALLBACKS) {
                        failedProfiles.add(resolved.clientProfile)
                        invalidateSessionAndCache(videoId)
                        lastError = t
                        continue
                    }
                    throw t
                }
            }

            if (closed.get()) {
                throw IOException("Stream audio YouTube Music dibatalkan")
            }
            if (lastError != null) {
                throw lastError
            }
            throw IOException("Stream audio YouTube Music tidak tersedia atau diblokir (403)")
        }

        private fun resolveWithCancellation(
            videoId: String,
            excludedProfiles: Set<String>,
            forceRefresh: Boolean,
        ): YtResolvedStream? {
            return try {
                runBlocking(Dispatchers.IO) {
                    val job = coroutineContext[Job]
                    activeResolveJob.set(job)
                    if (closed.get()) {
                        job?.cancel()
                        return@runBlocking null
                    }
                    try {
                        withTimeoutOrNull(YT_RESOLVE_TIMEOUT_MS) {
                            resolveStream(videoId, excludedProfiles, forceRefresh)
                        }
                    } finally {
                        activeResolveJob.compareAndSet(job, null)
                    }
                }
            } catch (e: CancellationException) {
                if (closed.get()) null else throw e
            }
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
            closed.set(true)
            activeResolveJob.getAndSet(null)?.cancel()
            baseDataSource.close()
        }
    }

    companion object {
        const val ACTION_TOGGLE_PLAYBACK = "com.fahriadison.astral.action.TOGGLE_PLAYBACK"
        const val ACTION_RESUME_LAST_SESSION = "com.fahriadison.astral.action.RESUME_LAST_SESSION"

        @Volatile
        var isServiceRunning: Boolean = false
            private set

        private const val NOTIFICATION_CHANNEL_ID = "astral_playback"
        private const val COLD_START_NOTIFICATION_ID = 1001
        private const val BACK_RESTART_THRESHOLD_MS = 10_000L
        private const val YT_RESOLVE_TIMEOUT_MS = 12_000L
        private const val MAX_YT_OPEN_FALLBACKS = 2
    }
}
