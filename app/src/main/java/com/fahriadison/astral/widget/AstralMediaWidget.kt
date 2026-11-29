package com.fahriadison.astral.widget

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.fahriadison.astral.AstralApp
import com.fahriadison.astral.MainActivity
import com.fahriadison.astral.R
import com.fahriadison.astral.core.audio.AstralPlaybackService
import com.fahriadison.astral.core.audio.AstralRemoteArtFetcher
import com.fahriadison.astral.core.designsystem.AstralDeviceCapabilities
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.Executor
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class AstralWidgetSnapshot(
    val title: String = "",
    val artist: String = "",
    val artworkUri: String? = null,
    val mediaUri: String? = null,
    val isPlaying: Boolean = false,
)

enum class WidgetMediaCommand {
    PREV,
    PLAY_PAUSE,
    NEXT,
}

internal fun widgetArtworkTargetPx(isLowRamDevice: Boolean): Int =
    if (isLowRamDevice) 96 else 160

internal fun resolveEffectivePlayingState(
    persistedPlaying: Boolean,
    serviceRunning: Boolean,
): Boolean = persistedPlaying && serviceRunning

internal object AstralWidgetStateStore {
    private const val PREFS_NAME = "astral_media_widget"
    private const val KEY_TITLE = "title"
    private const val KEY_ARTIST = "artist"
    private const val KEY_ARTWORK_URI = "artwork_uri"
    private const val KEY_MEDIA_URI = "media_uri"
    private const val KEY_IS_PLAYING = "is_playing"

    private val bitmapLock = Any()
    private var cachedArtKey: String? = null
    private var cachedBitmap: Bitmap? = null

    fun read(context: Context): AstralWidgetSnapshot {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val rawPlaying = prefs.getBoolean(KEY_IS_PLAYING, false)
        return AstralWidgetSnapshot(
            title = prefs.getString(KEY_TITLE, "").orEmpty(),
            artist = prefs.getString(KEY_ARTIST, "").orEmpty(),
            artworkUri = prefs.getString(KEY_ARTWORK_URI, null)?.takeIf { it.isNotBlank() },
            mediaUri = prefs.getString(KEY_MEDIA_URI, null)?.takeIf { it.isNotBlank() },
            isPlaying = resolveEffectivePlayingState(
                persistedPlaying = rawPlaying,
                serviceRunning = AstralPlaybackService.isServiceRunning,
            ),
        )
    }

    fun write(context: Context, snapshot: AstralWidgetSnapshot) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putString(KEY_TITLE, snapshot.title)
            .putString(KEY_ARTIST, snapshot.artist)
            .putString(KEY_ARTWORK_URI, snapshot.artworkUri)
            .putString(KEY_MEDIA_URI, snapshot.mediaUri)
            .putBoolean(KEY_IS_PLAYING, snapshot.isPlaying)
            .apply()
    }

    fun markPaused(context: Context): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val wasPlaying = prefs.getBoolean(KEY_IS_PLAYING, false)
        if (wasPlaying) {
            prefs.edit().putBoolean(KEY_IS_PLAYING, false).apply()
        }
        return wasPlaying
    }

    fun loadArtworkBitmap(context: Context, snapshot: AstralWidgetSnapshot): Bitmap? {
        val primary = snapshot.artworkUri?.takeIf { it.isNotBlank() }
        val fallback = snapshot.mediaUri?.takeIf { it.isNotBlank() }
        if (primary == null && fallback == null) return null

        val targetPx = widgetArtworkTargetPx(AstralDeviceCapabilities.isLowRamDevice(context))
        val cacheKey = "${primary.orEmpty()}|${fallback.orEmpty()}|$targetPx"
        synchronized(bitmapLock) {
            val existing = cachedBitmap
            if (cachedArtKey == cacheKey && existing != null && !existing.isRecycled) {
                return existing
            }
        }

        val decoded = runCatching {
            AstralRemoteArtFetcher.decodeSampledBitmap(
                context = context.applicationContext,
                artworkUri = primary,
                targetPx = targetPx,
                fallbackMediaUri = fallback,
            )
        }.getOrNull()

        if (decoded != null) {
            synchronized(bitmapLock) {
                cachedArtKey = cacheKey
                cachedBitmap = decoded
            }
        }
        return decoded
    }
}

class AstralMediaWidget : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val (snapshot, artworkBitmap) = withContext(Dispatchers.IO) {
            val snap = AstralWidgetStateStore.read(context)
            val bmp = AstralWidgetStateStore.loadArtworkBitmap(context, snap)
            snap to bmp
        }
        provideContent {
            AstralMediaWidgetContent(
                snapshot = snapshot,
                artworkBitmap = artworkBitmap,
            )
        }
    }
}

@Composable
private fun AstralMediaWidgetContent(
    snapshot: AstralWidgetSnapshot,
    artworkBitmap: Bitmap?,
) {
    val surfaceColor = Color(0xFF141414)
    val placeholderBg = Color(0xFF242424)
    val primaryText = Color.White
    val secondaryText = Color(0xFFB8B8B8)
    val darkIcon = Color(0xFF111111)

    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(surfaceColor)
            .cornerRadius(20.dp)
            .clickable(actionStartActivity<MainActivity>())
            .padding(horizontal = 12.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = GlanceModifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (artworkBitmap != null) {
                Image(
                    provider = ImageProvider(artworkBitmap),
                    contentDescription = "Artwork",
                    contentScale = ContentScale.Crop,
                    modifier = GlanceModifier
                        .size(48.dp)
                        .cornerRadius(12.dp),
                )
            } else {
                Box(
                    modifier = GlanceModifier
                        .size(48.dp)
                        .background(placeholderBg)
                        .cornerRadius(12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        provider = ImageProvider(R.drawable.ic_widget_music_note),
                        contentDescription = "Astral",
                        colorFilter = ColorFilter.tint(ColorProvider(secondaryText)),
                        modifier = GlanceModifier.size(22.dp),
                    )
                }
            }

            Spacer(modifier = GlanceModifier.width(12.dp))

            Column(
                modifier = GlanceModifier.defaultWeight(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = snapshot.title.ifBlank { "Astral" },
                    maxLines = 1,
                    style = TextStyle(
                        color = ColorProvider(primaryText),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                )
                Text(
                    text = snapshot.artist.ifBlank { "Ketuk untuk putar" },
                    maxLines = 1,
                    style = TextStyle(
                        color = ColorProvider(secondaryText),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Normal,
                    ),
                )
            }

            Spacer(modifier = GlanceModifier.width(8.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = GlanceModifier
                        .size(36.dp)
                        .cornerRadius(18.dp)
                        .clickable(actionRunCallback<WidgetPrevAction>()),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        provider = ImageProvider(R.drawable.ic_widget_prev),
                        contentDescription = "Sebelumnya",
                        colorFilter = ColorFilter.tint(ColorProvider(primaryText)),
                        modifier = GlanceModifier.size(20.dp),
                    )
                }

                Spacer(modifier = GlanceModifier.width(4.dp))

                Box(
                    modifier = GlanceModifier
                        .size(38.dp)
                        .background(primaryText)
                        .cornerRadius(19.dp)
                        .clickable(actionRunCallback<WidgetPlayPauseAction>()),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        provider = ImageProvider(
                            if (snapshot.isPlaying) {
                                R.drawable.ic_widget_pause
                            } else {
                                R.drawable.ic_widget_play
                            },
                        ),
                        contentDescription = if (snapshot.isPlaying) "Jeda" else "Putar",
                        colorFilter = ColorFilter.tint(ColorProvider(darkIcon)),
                        modifier = GlanceModifier.size(20.dp),
                    )
                }

                Spacer(modifier = GlanceModifier.width(4.dp))

                Box(
                    modifier = GlanceModifier
                        .size(36.dp)
                        .cornerRadius(18.dp)
                        .clickable(actionRunCallback<WidgetNextAction>()),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        provider = ImageProvider(R.drawable.ic_widget_next),
                        contentDescription = "Berikutnya",
                        colorFilter = ColorFilter.tint(ColorProvider(primaryText)),
                        modifier = GlanceModifier.size(20.dp),
                    )
                }
            }
        }
    }
}

class AstralMediaWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = AstralMediaWidget()
}

class WidgetPrevAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        executeWidgetMediaCommand(context, WidgetMediaCommand.PREV)
    }
}

class WidgetPlayPauseAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        executeWidgetMediaCommand(context, WidgetMediaCommand.PLAY_PAUSE)
    }
}

class WidgetNextAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        executeWidgetMediaCommand(context, WidgetMediaCommand.NEXT)
    }
}

@OptIn(UnstableApi::class)
private suspend fun executeWidgetMediaCommand(
    context: Context,
    command: WidgetMediaCommand,
) {
    val appContext = context.applicationContext
    val sessionToken = SessionToken(
        appContext,
        ComponentName(appContext, AstralPlaybackService::class.java),
    )
    var future: ListenableFuture<MediaController>? = null
    try {
        future = withContext(Dispatchers.Main.immediate) {
            MediaController.Builder(appContext, sessionToken).buildAsync()
        }
        val mainExecutor = ContextCompat.getMainExecutor(appContext)
        val controller = withTimeoutOrNull(5_000L) {
            future.awaitOnExecutor(mainExecutor)
        } ?: return

        val needsColdRestore = withContext(Dispatchers.Main.immediate) {
            controller.mediaItemCount == 0
        }
        if (needsColdRestore) {
            val resumptionItems = runCatching {
                (appContext as? AstralApp)?.container?.playbackManager?.buildPlaybackResumptionItems()
            }.getOrNull()
            if (resumptionItems != null && resumptionItems.mediaItems.isNotEmpty()) {
                withContext(Dispatchers.Main.immediate) {
                    if (controller.mediaItemCount == 0) {
                        controller.setMediaItems(
                            resumptionItems.mediaItems,
                            resumptionItems.startIndex,
                            resumptionItems.startPositionMs,
                        )
                        controller.prepare()
                    }
                }
            }
        }

        val snapshot = withContext(Dispatchers.Main.immediate) {
            when (command) {
                WidgetMediaCommand.PREV -> controller.seekToPrevious()
                WidgetMediaCommand.NEXT -> controller.seekToNext()
                WidgetMediaCommand.PLAY_PAUSE -> {
                    val activeOrBuffering = controller.isPlaying ||
                        (controller.playWhenReady && controller.playbackState == Player.STATE_BUFFERING)
                    if (activeOrBuffering) {
                        controller.pause()
                    } else {
                        if (controller.playbackState == Player.STATE_IDLE && controller.mediaItemCount > 0) {
                            controller.prepare()
                        }
                        controller.play()
                    }
                }
            }
            extractWidgetSnapshot(
                player = controller,
                isPlayingOverride = if (command == WidgetMediaCommand.PLAY_PAUSE) {
                    controller.playWhenReady
                } else {
                    null
                },
            )
        }

        withContext(Dispatchers.IO) {
            AstralWidgetStateStore.write(appContext, snapshot)
            AstralMediaWidget().updateAll(appContext)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Throwable) {
    } finally {
        future?.let { f ->
            withContext(NonCancellable + Dispatchers.Main.immediate) {
                runCatching { MediaController.releaseFuture(f) }
            }
        }
    }
}

@OptIn(UnstableApi::class)
internal object AstralWidgetSyncManager {
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private var playerListener: Player.Listener? = null
    private var updateJob: Job? = null

    fun attach(context: Context, serviceScope: CoroutineScope) {
        val appContext = context.applicationContext
        detachSync(appContext, markPaused = false)

        serviceScope.launch(Dispatchers.Main.immediate) {
            val token = SessionToken(
                appContext,
                ComponentName(appContext, AstralPlaybackService::class.java),
            )
            val future = MediaController.Builder(appContext, token).buildAsync()
            controllerFuture = future
            val mainExecutor = ContextCompat.getMainExecutor(appContext)
            val mc = try {
                future.awaitOnExecutor(mainExecutor)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                return@launch
            }
            if (controllerFuture !== future) {
                runCatching { MediaController.releaseFuture(future) }
                return@launch
            }
            controller = mc

            val listener = object : Player.Listener {
                override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
                    pushFromController(appContext, serviceScope, mc)
                }

                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    pushFromController(appContext, serviceScope, mc)
                }

                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                    pushFromController(appContext, serviceScope, mc)
                }
            }
            playerListener = listener
            mc.addListener(listener)
            pushFromController(appContext, serviceScope, mc)
        }
    }

    fun detach(context: Context) {
        detachSync(context.applicationContext, markPaused = true)
    }

    private fun pushFromController(
        appContext: Context,
        serviceScope: CoroutineScope,
        mc: MediaController,
    ) {
        val snapshot = extractWidgetSnapshot(mc)
        updateJob?.cancel()
        updateJob = serviceScope.launch(Dispatchers.IO) {
            AstralWidgetStateStore.write(appContext, snapshot)
            runCatching { AstralMediaWidget().updateAll(appContext) }
        }
    }

    private fun detachSync(appContext: Context, markPaused: Boolean) {
        updateJob?.cancel()
        updateJob = null
        val existingListener = playerListener
        val existingController = controller
        if (existingListener != null && existingController != null) {
            runCatching { existingController.removeListener(existingListener) }
        }
        playerListener = null
        controller = null
        controllerFuture?.let { future ->
            runCatching { MediaController.releaseFuture(future) }
        }
        controllerFuture = null

        if (markPaused && AstralWidgetStateStore.markPaused(appContext)) {
            CoroutineScope(Dispatchers.IO).launch {
                runCatching { AstralMediaWidget().updateAll(appContext) }
            }
        }
    }
}

private fun extractWidgetSnapshot(
    player: Player,
    isPlayingOverride: Boolean? = null,
): AstralWidgetSnapshot {
    val metadata = player.mediaMetadata
    val activePlaying = isPlayingOverride ?: (player.isPlaying || player.playWhenReady)
    return AstralWidgetSnapshot(
        title = metadata.title?.toString().orEmpty(),
        artist = metadata.artist?.toString().orEmpty(),
        artworkUri = metadata.artworkUri?.toString(),
        mediaUri = player.currentMediaItem?.localConfiguration?.uri?.toString(),
        isPlaying = activePlaying,
    )
}

private suspend fun <T> ListenableFuture<T>.awaitOnExecutor(executor: Executor): T =
    suspendCancellableCoroutine { cont ->
        addListener(
            {
                try {
                    cont.resume(get())
                } catch (t: Throwable) {
                    cont.resumeWithException(t.cause ?: t)
                }
            },
            executor,
        )
        cont.invokeOnCancellation {
            cancel(false)
        }
    }
