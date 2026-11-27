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
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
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
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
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
        override fun onAudioInputFormatChanged(
            eventTime: AnalyticsListener.EventTime,
            format: Format,
            decoderReuseEvaluation: DecoderReuseEvaluation?,
        ) {
            playbackManager.onPlayerAudioFormatChanged(
                trackId = exoPlayer?.currentMediaItem?.mediaId,
                format = format,
            )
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
            container.preferencesRepository.preferences
                .map { it.gaplessPlayback }
                .distinctUntilChanged()
                .catch { e ->
                    if (e is CancellationException) throw e
                }
                .collect { gapless ->
                    exoPlayer?.setPauseAtEndOfMediaItems(!gapless)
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
        val resolvingDataSourceFactory = ResolvingDataSource.Factory(
            DefaultDataSource.Factory(this, httpFactory),
            object : ResolvingDataSource.Resolver {
                override fun resolveDataSpec(dataSpec: DataSpec): DataSpec {
                    val uri = dataSpec.uri
                    if (uri.scheme.equals("astral", ignoreCase = true) &&
                        uri.host.equals("ytmusic", ignoreCase = true)
                    ) {
                        if (!ytMusicEnabledPreferred) {
                            throw IOException("YouTube Music sedang dinonaktifkan")
                        }
                        val videoId = uri.lastPathSegment?.takeIf { it.isNotBlank() }
                            ?: throw IOException("ID audio YouTube Music tidak valid")
                        val resolved = container.ytMusicRepository.peekCachedStream(videoId)
                            ?: runBlocking(Dispatchers.IO) {
                                withTimeoutOrNull(YT_RESOLVE_TIMEOUT_MS) {
                                    container.ytMusicRepository.resolvePlayableStream(videoId)
                                }
                            }
                            ?: throw IOException("Stream audio YouTube Music tidak tersedia atau waktu habis")
                        return dataSpec.buildUpon()
                            .setUri(Uri.parse(resolved.url))
                            .setHttpRequestHeaders(resolved.headers)
                            .build()
                    }
                    if (uri.scheme.equals("astral", ignoreCase = true) &&
                        uri.host.equals("remote", ignoreCase = true)
                    ) {
                        val resolved = container.onlineSourceRepository.resolveStreamSpec(uri)
                            ?: throw IOException("Stream server pribadi tidak tersedia")
                        return dataSpec.buildUpon()
                            .setUri(Uri.parse(resolved.url))
                            .setHttpRequestHeaders(resolved.headers)
                            .build()
                    }
                    return dataSpec
                }
            },
        )
        val mediaSourceFactory = DefaultMediaSourceFactory(this)
            .setDataSourceFactory(resolvingDataSourceFactory)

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
        appContainer.usbAudioDeviceMonitor.stop()
        super.onDestroy()
    }

    companion object {
        private const val NOTIFICATION_CHANNEL_ID = "astral_playback"
        private const val BACK_RESTART_THRESHOLD_MS = 10_000L
        private const val YT_RESOLVE_TIMEOUT_MS = 2_500L
    }
}
