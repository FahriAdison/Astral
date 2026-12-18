package com.fahriadison.astral.feature.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.ui.graphics.toArgb
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.size.Precision
import com.fahriadison.astral.core.audio.LrcParser
import com.fahriadison.astral.core.designsystem.ArtworkMeshBackdrop
import com.fahriadison.astral.core.designsystem.AstralColors
import com.fahriadison.astral.core.designsystem.AstralFilterChip
import com.fahriadison.astral.core.designsystem.AstralGlassSurface
import com.fahriadison.astral.core.designsystem.AstralGlassTier
import com.fahriadison.astral.core.designsystem.AstralGlassTokens
import com.fahriadison.astral.core.designsystem.AstralIconButton
import com.fahriadison.astral.core.designsystem.AstralLiquidGlassCapabilities
import com.fahriadison.astral.core.designsystem.AstralShapeTokens
import com.fahriadison.astral.core.designsystem.AstralSpacing
import com.fahriadison.astral.core.designsystem.AstralSurfaceCard
import com.fahriadison.astral.core.designsystem.AstralTypography
import com.fahriadison.astral.core.designsystem.AudioTelemetryPill
import com.fahriadison.astral.core.designsystem.BackdropScrimProfile
import com.fahriadison.astral.core.designsystem.HairlineWaveform
import com.fahriadison.astral.core.designsystem.LocalAstralVisualStyle
import com.fahriadison.astral.core.designsystem.astralSpecularRimBrush
import com.fahriadison.astral.core.designsystem.rememberLiquidGlassCapabilities
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import com.fahriadison.astral.core.model.AstralVisualStyle
import com.fahriadison.astral.core.model.LyricsResult
import com.fahriadison.astral.core.model.LyricsSource
import com.fahriadison.astral.core.model.selectLyricsForTrack
import com.fahriadison.astral.core.model.PlaybackState
import com.fahriadison.astral.core.model.RepeatMode
import com.fahriadison.astral.core.model.SleepTimerState
import com.fahriadison.astral.core.model.SleepTimerType
import com.fahriadison.astral.core.model.AudioPipelineStatus
import com.fahriadison.astral.core.model.AudioSpec
import com.fahriadison.astral.core.model.Track
import com.fahriadison.astral.core.model.UsbDacRuntimeStatus
import com.fahriadison.astral.feature.library.TrackArtworkThumbnail
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.util.Locale

private val SheetSpringSpec = spring<Float>(
    dampingRatio = Spring.DampingRatioNoBouncy,
    stiffness = 195f,
)

private val LowRamSheetSpec = tween<Float>(
    durationMillis = 120,
    easing = FastOutSlowInEasing,
)

private val LyricLeftOrigin = TransformOrigin(0f, 0.5f)
private val LyricScrollSpringSpec = spring<Float>(
    dampingRatio = 0.88f,
    stiffness = 180f,
)
private val LyricLowRamScrollSpringSpec = spring<Float>(
    dampingRatio = 0.92f,
    stiffness = 260f,
)
private val LyricRowShape = RoundedCornerShape(12.dp)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NowPlayingSheet(
    visible: Boolean,
    playbackState: PlaybackState,
    lyricsResult: LyricsResult,
    eqEnabled: Boolean,
    sleepTimerState: SleepTimerState,
    usePureBlack: Boolean,
    fullScreenArtworkBackdrop: Boolean = true,
    customPlayerBackdropUri: String? = null,
    playbackPositionMsFlow: StateFlow<Long>? = null,
    onDismiss: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSeekToFraction: (Float) -> Unit,
    onSeekToPosition: (Long) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleFavorite: (Track) -> Unit,
    onOpenQueue: () -> Unit,
    onOpenEqualizer: () -> Unit,
    onOpenSleepTimer: () -> Unit,
    onEditTags: (Track) -> Unit,
    onOpenArtist: (Track) -> Unit = {},
    onSetPlaybackSpeed: (Float) -> Unit = {},
    onSetPreservePitch: (Boolean) -> Unit = {},
    usbDacStatus: UsbDacRuntimeStatus = UsbDacRuntimeStatus(),
    audioPipelineStatus: AudioPipelineStatus = AudioPipelineStatus(),
) {
    val track = playbackState.currentTrack ?: return
    val density = LocalDensity.current
    val coroutineScope = rememberCoroutineScope()
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    val glassCaps = rememberLiquidGlassCapabilities()
    val isLowRam = glassCaps.isLowRam
    val sheetAnimSpec = if (isLowRam) LowRamSheetSpec else SheetSpringSpec

    var showAudioInfo by rememberSaveable { mutableStateOf(false) }
    var showStatsForNerds by rememberSaveable { mutableStateOf(false) }
    var showFullLyrics by rememberSaveable { mutableStateOf(false) }
    var showShareSongCardDialog by remember { mutableStateOf(false) }
    val sheetContext = LocalContext.current
    var showSpeedSheet by rememberSaveable { mutableStateOf(false) }
    val effectiveLyrics = remember(lyricsResult, track.id) {
        selectLyricsForTrack(lyricsResult, track.id)
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val fullHeightPx = with(density) { maxHeight.toPx().coerceAtLeast(1f) }
        val offsetY = remember { Animatable(fullHeightPx) }
        var isClosing by remember { mutableStateOf(false) }

        LaunchedEffect(visible, fullHeightPx) {
            if (visible) {
                isClosing = false
                offsetY.animateTo(0f, animationSpec = sheetAnimSpec)
            } else {
                isClosing = true
                offsetY.animateTo(fullHeightPx, animationSpec = sheetAnimSpec)
            }
        }

        val shouldRenderContent = visible || offsetY.value < fullHeightPx - 1f
        if (!shouldRenderContent) return@BoxWithConstraints

        fun animateClose() {
            if (isClosing) return
            isClosing = true
            coroutineScope.launch {
                offsetY.animateTo(fullHeightPx, animationSpec = sheetAnimSpec)
                currentOnDismiss()
            }
        }

        BackHandler(enabled = visible && !isClosing) {
            if (showFullLyrics) {
                showFullLyrics = false
            } else {
                animateClose()
            }
        }

        val isLiquid = LocalAstralVisualStyle.current == AstralVisualStyle.LIQUID_GLASS
        val canvasColor = if (usePureBlack) AstralColors.PureBlack else AstralColors.Void
        val expandFraction = (1f - (offsetY.value / fullHeightPx)).coerceIn(0f, 1f)
        val sheetCorner = ((1f - expandFraction) * 24f).dp

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.65f * expandFraction)),
        )

        val scrollState = rememberScrollState()
        val dismissVelocityThresholdPx = with(density) { 800.dp.toPx() }
        val nestedScrollConnection = remember(fullHeightPx, dismissVelocityThresholdPx, isLowRam) {
            object : NestedScrollConnection {
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    val delta = available.y
                    return if (delta < 0f && offsetY.value > 0f && source == NestedScrollSource.UserInput) {
                        val next = (offsetY.value + delta).coerceIn(0f, fullHeightPx)
                        val consumed = next - offsetY.value
                        coroutineScope.launch { offsetY.snapTo(next) }
                        Offset(0f, consumed)
                    } else {
                        Offset.Zero
                    }
                }

                override fun onPostScroll(
                    consumed: Offset,
                    available: Offset,
                    source: NestedScrollSource,
                ): Offset {
                    val delta = available.y
                    return if (delta > 0f && source == NestedScrollSource.UserInput) {
                        val next = (offsetY.value + delta).coerceIn(0f, fullHeightPx)
                        val consumedY = next - offsetY.value
                        coroutineScope.launch { offsetY.snapTo(next) }
                        Offset(0f, consumedY)
                    } else {
                        Offset.Zero
                    }
                }

                override suspend fun onPreFling(available: Velocity): Velocity {
                    if (offsetY.value > 0f) {
                        if (offsetY.value > fullHeightPx * 0.28f || available.y > dismissVelocityThresholdPx) {
                            isClosing = true
                            offsetY.animateTo(fullHeightPx, initialVelocity = available.y, animationSpec = sheetAnimSpec)
                            currentOnDismiss()
                        } else {
                            offsetY.animateTo(0f, animationSpec = sheetAnimSpec)
                        }
                        return available
                    }
                    return Velocity.Zero
                }

                override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                    if (offsetY.value > 0f && !isClosing) {
                        if (offsetY.value > fullHeightPx * 0.28f || available.y > dismissVelocityThresholdPx) {
                            isClosing = true
                            offsetY.animateTo(fullHeightPx, initialVelocity = available.y, animationSpec = sheetAnimSpec)
                            currentOnDismiss()
                        } else {
                            offsetY.animateTo(0f, animationSpec = sheetAnimSpec)
                        }
                    }
                    return Velocity.Zero
                }
            }
        }

        Surface(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationY = offsetY.value
                    alpha = (0.25f + expandFraction * 0.75f).coerceIn(0f, 1f)
                },
            color = canvasColor,
            contentColor = AstralColors.TextPrimary,
            shape = RoundedCornerShape(topStart = sheetCorner, topEnd = sheetCorner),
        ) {
            val sheetHazeState = if (isLiquid && glassCaps.blurSupported) remember { HazeState() } else null
            Box(modifier = Modifier.fillMaxSize()) {
                val customBackdrop = customPlayerBackdropUri?.takeIf { it.isNotBlank() }
                val backdropPrimary = customBackdrop ?: track.artworkUri
                val backdropFallback = if (customBackdrop != null) {
                    // Only local media URIs; remote audio URLs would be fetched as fake artwork.
                    (track.artworkUri ?: track.uri).takeIf {
                        it.startsWith("content://") || it.startsWith("file://")
                    }
                } else {
                    // Only local media URIs; streaming audio URLs would be downloaded as fake artwork.
                    track.uri.takeIf { it.startsWith("content://") || it.startsWith("file://") }
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(canvasColor)
                        .then(if (sheetHazeState != null) Modifier.hazeSource(state = sheetHazeState) else Modifier),
                ) {
                    if (fullScreenArtworkBackdrop &&
                        (!backdropPrimary.isNullOrBlank() || !backdropFallback.isNullOrBlank())
                    ) {
                        ArtworkMeshBackdrop(
                            artworkUri = backdropPrimary,
                            fallbackMediaUri = backdropFallback,
                            canvasColor = canvasColor,
                            fullScreenArtworkBackdrop = true,
                            strongScrim = showFullLyrics,
                            scrimProfile = BackdropScrimProfile.PLAYER,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }

                val lyricsOutMs = glassCaps.scaleDurationMs(90, minMs = 40)
                val lyricsInMs = glassCaps.scaleDurationMs(140, minMs = 50)
                // Exit before enter so InlineLyricPreviewBanner and FullScreenLyricsPane never stack visually.
                if (showShareSongCardDialog) {
                    val cardAccent = MaterialTheme.colorScheme.primary
                    SongCardShareDialog(
                        track = track,
                        accentColor = cardAccent,
                        onDismiss = { showShareSongCardDialog = false },
                        onSaveToGallery = { theme, format ->
                            showShareSongCardDialog = false
                            coroutineScope.launch {
                                val res = LyricsCardRenderer.renderAndSaveSongCardToGallery(
                                    context = sheetContext,
                                    track = track,
                                    accentColorArgb = cardAccent.toArgb(),
                                    theme = theme,
                                    format = format,
                                )
                                val msg = res.fold(
                                    onSuccess = { "Kartu lagu disimpan ke Galeri (Pictures/Astral)" },
                                    onFailure = { "Gagal menyimpan kartu lagu" },
                                )
                                android.widget.Toast.makeText(sheetContext, msg, android.widget.Toast.LENGTH_SHORT).show()
                            }
                        },
                        onShare = { theme, format ->
                            showShareSongCardDialog = false
                            coroutineScope.launch {
                                LyricsCardRenderer.renderAndShareSongCard(
                                    context = sheetContext,
                                    track = track,
                                    accentColorArgb = cardAccent.toArgb(),
                                    theme = theme,
                                    format = format,
                                )
                            }
                        },
                    )
                }
                AnimatedContent(
                    targetState = showFullLyrics,
                    transitionSpec = {
                        (fadeIn(
                            animationSpec = tween(
                                durationMillis = lyricsInMs,
                                delayMillis = lyricsOutMs,
                                easing = FastOutSlowInEasing,
                            ),
                        ) togetherWith fadeOut(
                            animationSpec = tween(
                                durationMillis = lyricsOutMs,
                                easing = FastOutSlowInEasing,
                            ),
                        )).using(SizeTransform(clip = false))
                    },
                    label = "player_lyrics_mode_switch",
                ) { inLyricsMode ->
                    if (inLyricsMode) {
                        FullScreenLyricsPane(
                            track = track,
                            playbackState = playbackState,
                            playbackPositionMsFlow = playbackPositionMsFlow,
                            lyricsResult = effectiveLyrics,
                            isLiquid = isLiquid,
                            glassCaps = glassCaps,
                            hazeState = sheetHazeState,
                            onCloseLyrics = { showFullLyrics = false },
                            onDismissSheet = { animateClose() },
                            onSeekToPosition = onSeekToPosition,
                            onTogglePlayPause = onTogglePlayPause,
                            onSkipPrevious = onSkipPrevious,
                            onSkipNext = onSkipNext,
                            onToggleFavorite = { onToggleFavorite(track) },
                        )
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .statusBarsPadding()
                                .navigationBarsPadding()
                                .nestedScroll(nestedScrollConnection)
                                .verticalScroll(scrollState)
                                .padding(horizontal = AstralSpacing.ScreenHorizontal)
                                .padding(top = AstralSpacing.Sm, bottom = AstralSpacing.Xl),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box(
                                modifier = Modifier
                                    .padding(bottom = AstralSpacing.Sm)
                                    .widthIn(min = 38.dp)
                                    .height(4.dp)
                                    .clip(CircleShape)
                                    .background(Color(0x42FFFFFF)),
                            )

                            val headerContent: @Composable () -> Unit = {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    AstralIconButton(
                                        icon = Icons.Rounded.KeyboardArrowDown,
                                        contentDescription = "Tutup layar pemutar",
                                        onClick = { animateClose() },
                                    )
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                    ) {
                                        Text(
                                            text = "PLAYING FROM ${playbackState.sourceLabel}",
                                            style = AstralTypography.TechBadgeMono.copy(
                                                color = AstralColors.TextPrimary.copy(alpha = 0.90f),
                                            ),
                                            textAlign = TextAlign.Center,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        AstralIconButton(
                                            icon = Icons.Rounded.Share,
                                            contentDescription = "Bagikan kartu lagu",
                                            onClick = { showShareSongCardDialog = true },
                                        )
                                        AstralIconButton(
                                            icon = Icons.AutoMirrored.Rounded.QueueMusic,
                                            contentDescription = "Buka antrean putar",
                                            onClick = onOpenQueue,
                                        )
                                    }
                                }
                            }

                            if (isLiquid) {
                                AstralGlassSurface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(AstralGlassTokens.CapsuleCorner),
                                    tier = AstralGlassTier.TranslucentFrost,
                                    hazeState = sheetHazeState,
                                    contentPadding = PaddingValues(horizontal = AstralSpacing.Xs, vertical = 2.dp),
                                ) {
                                    headerContent()
                                }
                            } else {
                                headerContent()
                            }

                            Spacer(modifier = Modifier.height(AstralSpacing.Md))

                            NowPlayingHeroArtworkCard(
                                trackId = track.id,
                                artworkUri = track.artworkUri,
                                album = track.album,
                                isPlaying = playbackState.isPlaying,
                                glassCaps = glassCaps,
                                onSkipNext = onSkipNext,
                                onSkipPrevious = onSkipPrevious,
                            )

                            Spacer(modifier = Modifier.height(AstralSpacing.Lg))

                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Sm),
                                verticalArrangement = Arrangement.spacedBy(AstralSpacing.Xs),
                            ) {
                                AudioTelemetryPill(
                                    audioSpec = playbackState.activeAudioSpec ?: track.audioSpec,
                                    fallbackLabel = when {
                                        track.mimeType.isNotBlank() -> track.mimeType.uppercase(Locale.US)
                                        track.uri.startsWith("astral://") -> "YT STREAM"
                                        else -> "LOCAL AUDIO"
                                    },
                                    isBitPerfect = usbDacStatus.isBitPerfectActive,
                                    onClick = { showAudioInfo = true },
                                )
                                val speedChanged = kotlin.math.abs(playbackState.playbackSpeed - 1.0f) > 0.01f
                                val speedPillShape = RoundedCornerShape(AstralShapeTokens.ChipPillCorner)
                                Surface(
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = AstralSpacing.MinTouchTarget)
                                        .clip(speedPillShape)
                                        .clickable(role = Role.Button) { showSpeedSheet = true },
                                    color = if (speedChanged) {
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.20f)
                                    } else {
                                        Color(0x52121622)
                                    },
                                    shape = speedPillShape,
                                    border = BorderStroke(
                                        AstralShapeTokens.HairlineStroke,
                                        if (speedChanged) {
                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
                                        } else {
                                            AstralColors.BorderSubtle
                                        },
                                    ),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Speed,
                                            contentDescription = "Kecepatan putar",
                                            tint = if (speedChanged) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                AstralColors.TextPrimary.copy(alpha = 0.88f)
                                            },
                                            modifier = Modifier.size(14.dp),
                                        )
                                        Text(
                                            text = formatPlaybackSpeedLabel(playbackState.playbackSpeed),
                                            style = AstralTypography.TechBadgeMono.copy(
                                                color = if (speedChanged) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    AstralColors.TextPrimary.copy(alpha = 0.90f)
                                                },
                                            ),
                                        )
                                    }
                                }
                                Surface(
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = AstralSpacing.MinTouchTarget)
                                        .clip(speedPillShape)
                                        .clickable(role = Role.Button) { showStatsForNerds = !showStatsForNerds },
                                    color = if (showStatsForNerds) {
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.20f)
                                    } else {
                                        Color(0x52121622)
                                    },
                                    shape = speedPillShape,
                                    border = BorderStroke(
                                        AstralShapeTokens.HairlineStroke,
                                        if (showStatsForNerds) {
                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
                                        } else {
                                            AstralColors.BorderSubtle
                                        },
                                    ),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Info,
                                            contentDescription = "Stats for nerds",
                                            tint = if (showStatsForNerds) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                AstralColors.TextPrimary.copy(alpha = 0.88f)
                                            },
                                            modifier = Modifier.size(14.dp),
                                        )
                                        Text(
                                            text = "Stats",
                                            style = AstralTypography.TechBadgeMono.copy(
                                                color = if (showStatsForNerds) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    AstralColors.TextPrimary.copy(alpha = 0.90f)
                                                },
                                            ),
                                        )
                                    }
                                }
                            }

                            AnimatedVisibility(
                                visible = showStatsForNerds,
                                enter = fadeIn() + expandVertically(),
                                exit = fadeOut() + shrinkVertically(),
                            ) {
                                StatsForNerdsPanel(
                                    rows = buildStatsForNerdsLines(
                                        track = track,
                                        activeAudioSpec = playbackState.activeAudioSpec,
                                        pipeline = audioPipelineStatus,
                                    ),
                                    modifier = Modifier.padding(top = AstralSpacing.Sm),
                                )
                            }

                            Spacer(modifier = Modifier.height(AstralSpacing.Md))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                val metaEnterMs = glassCaps.scaleDurationMs(240, minMs = 80)
                                val metaExitMs = glassCaps.scaleDurationMs(140, minMs = 60)
                                AnimatedContent(
                                    targetState = track,
                                    transitionSpec = {
                                        fadeIn(tween(metaEnterMs, easing = FastOutSlowInEasing)) togetherWith
                                            fadeOut(tween(metaExitMs, easing = FastOutSlowInEasing))
                                    },
                                    modifier = Modifier.weight(1f),
                                    label = "now_playing_metadata",
                                ) { displayed ->
                                    val artistTarget = resolveArtistNavTarget(displayed)
                                    Column(modifier = Modifier.fillMaxWidth()) {
                                        Text(
                                            text = displayed.title,
                                            style = AstralTypography.TrackTitleLarge,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = if (isLowRam) {
                                                Modifier
                                            } else {
                                                Modifier.basicMarquee(initialDelayMillis = 3_000)
                                            },
                                        )
                                        Spacer(modifier = Modifier.height(3.dp))
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                text = displayed.artist,
                                                style = AstralTypography.SubtitleMeta.copy(
                                                    color = AstralColors.TextPrimary.copy(
                                                        alpha = if (artistTarget != null) 0.92f else 0.82f,
                                                    ),
                                                ),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier
                                                    .weight(1f, fill = false)
                                                    .clip(RoundedCornerShape(4.dp))
                                                    .clickable(
                                                        enabled = artistTarget != null,
                                                        role = Role.Button,
                                                    ) {
                                                        onOpenArtist(displayed)
                                                    }
                                                    .padding(vertical = 2.dp),
                                            )
                                            if (displayed.album.isNotBlank()) {
                                                Text(
                                                    text = " · ${displayed.album}",
                                                    style = AstralTypography.SubtitleMeta.copy(
                                                        color = AstralColors.TextPrimary.copy(alpha = 0.72f),
                                                    ),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f, fill = false),
                                                )
                                            }
                                        }
                                    }
                                }
                                AstralIconButton(
                                    icon = if (track.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                    contentDescription = if (track.isFavorite) "Hapus dari favorit" else "Tambah ke favorit",
                                    tint = if (track.isFavorite) MaterialTheme.colorScheme.primary else AstralColors.TextSecondary,
                                    onClick = { onToggleFavorite(track) },
                                )
                            }

                            InlineLyricPreviewBanner(
                                lyricsResult = effectiveLyrics,
                                playbackPositionMsFlow = playbackPositionMsFlow,
                                fallbackPositionMs = playbackState.positionMs,
                                isLiquid = isLiquid,
                                glassCaps = glassCaps,
                                hazeState = sheetHazeState,
                                onClick = { showFullLyrics = true },
                            )

                            if (!playbackState.playbackError.isNullOrBlank()) {
                                Spacer(modifier = Modifier.height(AstralSpacing.Sm))
                                Text(
                                    text = playbackState.playbackError,
                                    style = AstralTypography.SubtitleMeta.copy(color = AstralColors.Error),
                                    textAlign = TextAlign.Center,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }

                            Spacer(modifier = Modifier.height(AstralSpacing.Md))

                            NowPlayingProgressSection(
                                trackId = track.id,
                                playbackPositionMsFlow = playbackPositionMsFlow,
                                fallbackPositionMs = playbackState.positionMs,
                                durationMs = playbackState.durationMs,
                                waveformAmplitudes = playbackState.waveformAmplitudes,
                                onSeekToFraction = onSeekToFraction,
                            )

                            Spacer(modifier = Modifier.height(AstralSpacing.Lg))

                            val squircle = RoundedCornerShape(AstralShapeTokens.PrimaryControlCorner)
                            val playInteraction = remember { MutableInteractionSource() }
                            val playScale = if (isLowRam) {
                                1f
                            } else {
                                val playPressed by playInteraction.collectIsPressedAsState()
                                val animatedPlayScale by animateFloatAsState(
                                    targetValue = if (playPressed) 0.90f else 1f,
                                    animationSpec = spring(dampingRatio = 0.72f, stiffness = 400f),
                                    label = "play_squircle_press",
                                )
                                animatedPlayScale
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceEvenly,
                            ) {
                                AstralIconButton(
                                    icon = Icons.Rounded.SkipPrevious,
                                    contentDescription = "Lagu sebelumnya",
                                    onClick = onSkipPrevious,
                                )

                                Surface(
                                    modifier = Modifier
                                        .size(60.dp)
                                        .let { base ->
                                            if (isLowRam) {
                                                base
                                            } else {
                                                base.graphicsLayer {
                                                    scaleX = playScale
                                                    scaleY = playScale
                                                }
                                            }
                                        }
                                        .clip(squircle)
                                        .clickable(
                                            interactionSource = playInteraction,
                                            indication = null,
                                            role = Role.Button,
                                            onClick = onTogglePlayPause,
                                        ),
                                    color = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary,
                                    shape = squircle,
                                    border = if (isLiquid && glassCaps.enableSpecularRim) {
                                        BorderStroke(
                                            AstralShapeTokens.HairlineStroke,
                                            astralSpecularRimBrush(emphasized = true),
                                        )
                                    } else {
                                        null
                                    },
                                ) {
                                    Box(
                                        modifier = Modifier.fillMaxSize(),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        val glyphInMs = glassCaps.scaleDurationMs(150, minMs = 50)
                                        val glyphOutMs = glassCaps.scaleDurationMs(100, minMs = 40)
                                        AnimatedContent(
                                            targetState = playbackState.isPlaying,
                                            transitionSpec = {
                                                fadeIn(tween(glyphInMs)) togetherWith fadeOut(tween(glyphOutMs))
                                            },
                                            label = "play_pause_glyph",
                                        ) { playing ->
                                            Icon(
                                                imageVector = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                                contentDescription = if (playing) "Pause" else "Play",
                                                modifier = Modifier.size(30.dp),
                                            )
                                        }
                                    }
                                }

                                AstralIconButton(
                                    icon = Icons.Rounded.SkipNext,
                                    contentDescription = "Lagu berikutnya",
                                    onClick = onSkipNext,
                                )
                            }

                            Spacer(modifier = Modifier.height(AstralSpacing.Xl))

                            val utilityContent: @Composable () -> Unit = {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    UtilityToggleButton(
                                        icon = Icons.Rounded.Shuffle,
                                        contentDescription = if (playbackState.isShuffled) "Matikan shuffle" else "Aktifkan shuffle",
                                        active = playbackState.isShuffled,
                                        onClick = onToggleShuffle,
                                        modifier = Modifier.weight(1f),
                                    )
                                    UtilityToggleButton(
                                        icon = if (playbackState.repeatMode == RepeatMode.ONE) {
                                            Icons.Rounded.RepeatOne
                                        } else {
                                            Icons.Rounded.Repeat
                                        },
                                        contentDescription = playbackState.repeatMode.label,
                                        active = playbackState.repeatMode != RepeatMode.OFF,
                                        onClick = onCycleRepeat,
                                        modifier = Modifier.weight(1f),
                                    )
                                    UtilityToggleButton(
                                        icon = Icons.Rounded.Lyrics,
                                        contentDescription = "Buka lirik layar penuh",
                                        active = effectiveLyrics.lines.isNotEmpty(),
                                        onClick = { showFullLyrics = true },
                                        modifier = Modifier.weight(1f),
                                    )
                                    UtilityToggleButton(
                                        icon = Icons.Rounded.GraphicEq,
                                        contentDescription = "Equalizer 10-band",
                                        active = eqEnabled,
                                        onClick = onOpenEqualizer,
                                        modifier = Modifier.weight(1f),
                                    )
                                    UtilityToggleButton(
                                        icon = Icons.Rounded.Bedtime,
                                        contentDescription = "Sleep Timer",
                                        active = sleepTimerState.isActive,
                                        onClick = onOpenSleepTimer,
                                        modifier = Modifier.weight(1f),
                                    )
                                    UtilityToggleButton(
                                        icon = Icons.Rounded.Info,
                                        contentDescription = "Detail teknis audio dan Edit Tags",
                                        active = false,
                                        onClick = { showAudioInfo = true },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }

                            if (isLiquid) {
                                AstralGlassSurface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(AstralGlassTokens.CapsuleCorner),
                                    tier = AstralGlassTier.TranslucentFrost,
                                    hazeState = sheetHazeState,
                                    contentPadding = PaddingValues(horizontal = 0.dp, vertical = AstralSpacing.Xs),
                                ) {
                                    utilityContent()
                                }
                            } else {
                                utilityContent()
                            }

                            NowPlayingSleepTimerBadge(
                                sleepTimerState = sleepTimerState,
                                onOpenSleepTimer = onOpenSleepTimer,
                            )
                        }
                    }
                }
            }
        }
    }

    if (showAudioInfo) {
        AudioInfoSheet(
            track = track,
            activeAudioSpec = playbackState.activeAudioSpec,
            onDismiss = { showAudioInfo = false },
            onEditTags = { onEditTags(track) },
            usbDacStatus = usbDacStatus,
            audioPipelineStatus = audioPipelineStatus,
        )
    }

    if (showSpeedSheet) {
        SpeedControlSheet(
            playbackSpeed = playbackState.playbackSpeed,
            preservePitch = playbackState.preservePitch,
            isBitPerfectActive = usbDacStatus.isBitPerfectActive,
            onDismiss = { showSpeedSheet = false },
            onSelectSpeed = onSetPlaybackSpeed,
            onTogglePreservePitch = onSetPreservePitch,
        )
    }
}

@Composable
private fun FullScreenLyricsPane(
    track: Track,
    playbackState: PlaybackState,
    playbackPositionMsFlow: StateFlow<Long>? = null,
    lyricsResult: LyricsResult,
    isLiquid: Boolean,
    glassCaps: AstralLiquidGlassCapabilities,
    hazeState: HazeState?,
    onCloseLyrics: () -> Unit,
    onDismissSheet: () -> Unit,
    onSeekToPosition: (Long) -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onToggleFavorite: () -> Unit,
) {
    val listState = rememberLazyListState()
    var isUserScrolling by remember(track.id) { mutableStateOf(false) }
    val displayPositionMs = if (playbackPositionMsFlow != null) {
        playbackPositionMsFlow.collectAsStateWithLifecycle().value
    } else {
        playbackState.positionMs
    }
    val displayFraction = if (playbackState.durationMs > 0L) {
        (displayPositionMs.toFloat() / playbackState.durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val activeLyricIndex = remember(lyricsResult.lines, displayPositionMs, lyricsResult.isSynced) {
        if (lyricsResult.isSynced) {
            LrcParser.findActiveLineIndex(lyricsResult.lines, displayPositionMs)
        } else {
            -1
        }
    }

    LaunchedEffect(listState) {
        listState.interactionSource.interactions.collect { interaction ->
            if (interaction is DragInteraction.Start) {
                isUserScrolling = true
            }
        }
    }

    LaunchedEffect(isUserScrolling, activeLyricIndex) {
        if (isUserScrolling) {
            delay(3_200L)
            while (listState.isScrollInProgress) {
                delay(250L)
            }
            isUserScrolling = false
        }
    }

    LaunchedEffect(activeLyricIndex, isUserScrolling, lyricsResult.isSynced) {
        if (lyricsResult.isSynced && !isUserScrolling && activeLyricIndex in lyricsResult.lines.indices) {
            val layoutInfo = listState.layoutInfo
            val visibleItem = layoutInfo.visibleItemsInfo.firstOrNull { it.index == activeLyricIndex }
            if (visibleItem != null) {
                val delta = computeLyricCenterScrollDelta(
                    viewportStartOffset = layoutInfo.viewportStartOffset,
                    viewportEndOffset = layoutInfo.viewportEndOffset,
                    itemOffset = visibleItem.offset,
                    itemSize = visibleItem.size,
                )
                if (kotlin.math.abs(delta) > 2f) {
                    listState.animateScrollBy(
                        value = delta,
                        animationSpec = if (glassCaps.isLowRam) LyricLowRamScrollSpringSpec else LyricScrollSpringSpec,
                    )
                }
            } else {
                val viewportHeight = layoutInfo.viewportSize.height
                val centerOffset = if (viewportHeight > 0) -(viewportHeight * 0.42f).toInt() else -180
                listState.animateScrollToItem(index = activeLyricIndex, scrollOffset = centerOffset)
            }
        }
    }

    val accent = MaterialTheme.colorScheme.primary
    val lyricsContext = LocalContext.current
    val lyricsScope = rememberCoroutineScope()
    var showShareLyricsDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = AstralSpacing.ScreenHorizontal)
            .padding(top = AstralSpacing.Sm, bottom = AstralSpacing.Lg),
    ) {
        // Compact header bar with artwork thumbnail + back-to-artwork action
        val headerBar: @Composable () -> Unit = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Sm),
            ) {
                AstralIconButton(
                    icon = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = "Tutup layar pemutar",
                    onClick = onDismissSheet,
                )
                TrackArtworkThumbnail(
                    artworkUri = track.artworkUri,
                    contentDescription = "${track.album} art",
                    modifier = Modifier.size(40.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = AstralTypography.TrackTitleList,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = if (glassCaps.isLowRam) {
                            Modifier
                        } else {
                            Modifier.basicMarquee(initialDelayMillis = 2_500)
                        },
                    )
                    Text(
                        text = track.artist,
                        style = AstralTypography.SubtitleMeta,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (lyricsResult.lines.isNotEmpty()) {
                    AstralIconButton(
                        icon = Icons.Rounded.Share,
                        contentDescription = "Bagikan kartu lirik",
                        tint = AstralColors.TextSecondary,
                        onClick = { showShareLyricsDialog = true },
                    )
                }
                AstralIconButton(
                    icon = if (track.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    contentDescription = if (track.isFavorite) "Hapus favorit" else "Tambah favorit",
                    tint = if (track.isFavorite) accent else AstralColors.TextSecondary,
                    onClick = onToggleFavorite,
                )
                AstralIconButton(
                    icon = Icons.Rounded.Album,
                    contentDescription = "Kembali ke sampul album",
                    tint = accent,
                    onClick = onCloseLyrics,
                )
            }
        }

        if (isLiquid) {
            AstralGlassSurface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(AstralGlassTokens.CapsuleCorner),
                tier = AstralGlassTier.TranslucentFrost,
                hazeState = hazeState,
                contentPadding = PaddingValues(horizontal = AstralSpacing.Xs, vertical = 4.dp),
            ) {
                headerBar()
            }
        } else {
            headerBar()
        }

        Spacer(modifier = Modifier.height(AstralSpacing.Sm))

        AstralGlassSurface(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            shape = RoundedCornerShape(AstralGlassTokens.DockCorner),
            tier = AstralGlassTier.TranslucentFrost,
            hazeState = if (isLiquid) hazeState else null,
            solidColor = Color(0x4D090B12),
            solidBorderColor = Color(0x28FFFFFF),
            contentPadding = PaddingValues(horizontal = AstralSpacing.Xs),
        ) {
            if (lyricsResult.lines.isEmpty()) {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(AstralSpacing.Lg),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(AstralSpacing.Sm),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lyrics,
                        contentDescription = null,
                        tint = AstralColors.TextSecondary,
                        modifier = Modifier.size(36.dp),
                    )
                    Text(
                        text = "Lirik belum tersedia",
                        style = AstralTypography.TrackTitleLarge,
                    )
                    Text(
                        text = if (track.isOnline) {
                            "Lirik untuk lagu streaming ini belum ditemukan di database daring."
                        } else {
                            "Letakkan file .lrc dengan nama sama di folder ${track.folderPath} atau sisipkan lirik pada tag file audio."
                        },
                        style = AstralTypography.SubtitleMeta,
                        textAlign = TextAlign.Center,
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .let { base ->
                            if (glassCaps.isLowRam) {
                                base
                            } else {
                                base
                                    .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                                    .drawWithContent {
                                        drawContent()
                                        drawRect(
                                            brush = Brush.verticalGradient(
                                                0f to Color.Transparent,
                                                0.07f to Color.Black,
                                                0.90f to Color.Black,
                                                1f to Color.Transparent,
                                            ),
                                            blendMode = BlendMode.DstIn,
                                        )
                                    }
                            }
                        },
                    contentPadding = PaddingValues(vertical = 44.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(
                        items = lyricsResult.lines,
                        key = { idx, line -> "${idx}_${line.timeMs}" },
                    ) { index, line ->
                        val isActive = lyricsResult.isSynced && index == activeLyricIndex
                        val isPast = lyricsResult.isSynced && activeLyricIndex >= 0 && index < activeLyricIndex
                        val targetAlpha = when {
                            !lyricsResult.isSynced -> 0.90f
                            isActive -> 1.0f
                            isPast -> 0.48f
                            else -> 0.58f
                        }
                        val animDurationMs = if (glassCaps.isLowRam) 180 else 300
                        val rowFocus by animateFloatAsState(
                            targetValue = if (isActive) 1f else 0f,
                            animationSpec = tween(durationMillis = animDurationMs, easing = FastOutSlowInEasing),
                            label = "lyric_row_focus",
                        )
                        val lineAlpha by animateFloatAsState(
                            targetValue = targetAlpha,
                            animationSpec = tween(durationMillis = animDurationMs, easing = FastOutSlowInEasing),
                            label = "lyric_line_alpha",
                        )
                        val lineScale = if (!lyricsResult.isSynced) 1.0f else 0.93f + (0.07f * rowFocus)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = AstralSpacing.MinTouchTarget)
                                .clip(LyricRowShape)
                                .background(accent.copy(alpha = 0.20f * rowFocus))
                                .clickable(
                                    enabled = lyricsResult.isSynced && line.timeMs >= 0L,
                                    role = Role.Button,
                                ) {
                                    isUserScrolling = false
                                    onSeekToPosition(line.timeMs)
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val lyricTextStyle = MaterialTheme.typography.titleLarge.copy(
                                fontSize = 21.sp,
                                lineHeight = 29.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = AstralColors.TextPrimary,
                            )
                            val lyricTextModifier = Modifier
                                .fillMaxWidth()
                                .graphicsLayer {
                                    alpha = lineAlpha
                                    scaleX = lineScale
                                    scaleY = lineScale
                                    transformOrigin = LyricLeftOrigin
                                }
                            if (isActive && line.words.isNotEmpty()) {
                                val annotated = buildAnnotatedString {
                                    for (word in line.words) {
                                        val wordColor = when {
                                            displayPositionMs >= word.endTimeMs -> AstralColors.TextPrimary
                                            displayPositionMs >= word.startTimeMs -> accent
                                            else -> AstralColors.TextPrimary.copy(alpha = 0.45f)
                                        }
                                        withStyle(SpanStyle(color = wordColor)) {
                                            append(word.text)
                                        }
                                    }
                                }
                                Text(
                                    text = annotated,
                                    style = lyricTextStyle,
                                    modifier = lyricTextModifier,
                                )
                            } else {
                                Text(
                                    text = line.text,
                                    style = lyricTextStyle,
                                    modifier = lyricTextModifier,
                                )
                            }
                        }
                    }
                }

                if (isUserScrolling && lyricsResult.isSynced && activeLyricIndex >= 0) {
                    Surface(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = AstralSpacing.Sm)
                            .defaultMinSize(minHeight = AstralSpacing.MinTouchTarget)
                            .clip(RoundedCornerShape(AstralShapeTokens.ChipPillCorner))
                            .clickable(role = Role.Button) { isUserScrolling = false },
                        color = Color(0x660E121D),
                        shape = RoundedCornerShape(AstralShapeTokens.ChipPillCorner),
                        border = BorderStroke(AstralShapeTokens.HairlineStroke, accent.copy(alpha = 0.55f)),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Sync,
                                contentDescription = null,
                                tint = accent,
                                modifier = Modifier.size(15.dp),
                            )
                            Text(
                                text = "Sinkronkan ke lirik aktif",
                                style = AstralTypography.TechBadgeMono.copy(color = accent),
                            )
                        }
                    }
                }
            }
        }

        if (lyricsResult.source != LyricsSource.NONE) {
            Text(
                text = lyricsResult.source.attribution.uppercase(Locale.US),
                style = AstralTypography.TechBadgeMono,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
            )
        }

        Spacer(modifier = Modifier.height(AstralSpacing.Xs))

        LinearProgressIndicator(
            progress = { displayFraction },
            color = accent,
            trackColor = AstralColors.ScrubberInactive,
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp)
                .clip(CircleShape),
        )
        Spacer(modifier = Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(text = formatMillis(displayPositionMs), style = AstralTypography.TechBadgeMono)
            Text(text = formatMillis(playbackState.durationMs), style = AstralTypography.TechBadgeMono)
        }

        Spacer(modifier = Modifier.height(AstralSpacing.Sm))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            AstralIconButton(
                icon = Icons.Rounded.SkipPrevious,
                contentDescription = "Lagu sebelumnya",
                onClick = onSkipPrevious,
            )
            val squircle = RoundedCornerShape(16.dp)
            Surface(
                modifier = Modifier
                    .size(52.dp)
                    .clip(squircle)
                    .clickable(role = Role.Button, onClick = onTogglePlayPause),
                color = accent,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                shape = squircle,
            ) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (playbackState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (playbackState.isPlaying) "Pause" else "Play",
                        modifier = Modifier.size(28.dp),
                    )
                }
            }
            AstralIconButton(
                icon = Icons.Rounded.SkipNext,
                contentDescription = "Lagu berikutnya",
                onClick = onSkipNext,
            )
        }
    }

    if (showShareLyricsDialog && lyricsResult.lines.isNotEmpty()) {
        LyricsCardShareDialog(
            track = track,
            lines = lyricsResult.lines,
            initialActiveIndex = activeLyricIndex,
            accentColor = accent,
            onDismiss = { showShareLyricsDialog = false },
            onSaveToGallery = { chosenLines, theme ->
                showShareLyricsDialog = false
                lyricsScope.launch {
                    val res = LyricsCardRenderer.renderAndSaveToGallery(
                        context = lyricsContext,
                        track = track,
                        selectedLines = chosenLines,
                        accentColorArgb = accent.toArgb(),
                        theme = theme,
                    )
                    val msg = res.fold(
                        onSuccess = { "Kartu lirik disimpan ke Galeri (Pictures/Astral)" },
                        onFailure = { "Gagal menyimpan kartu lirik" },
                    )
                    android.widget.Toast.makeText(lyricsContext, msg, android.widget.Toast.LENGTH_SHORT).show()
                }
            },
            onShare = { chosenLines, theme ->
                showShareLyricsDialog = false
                lyricsScope.launch {
                    LyricsCardRenderer.renderAndShareLyricsCard(
                        context = lyricsContext,
                        track = track,
                        selectedLines = chosenLines,
                        accentColorArgb = accent.toArgb(),
                        theme = theme,
                    )
                }
            },
        )
    }
}

@Composable
private fun NowPlayingHeroArtworkCard(
    trackId: String,
    artworkUri: String?,
    album: String,
    isPlaying: Boolean,
    glassCaps: AstralLiquidGlassCapabilities,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val isLowRam = glassCaps.isLowRam
    val artScale by animateFloatAsState(
        targetValue = if (isPlaying) 1.0f else 0.93f,
        animationSpec = if (isLowRam) {
            tween(durationMillis = glassCaps.scaleDurationMs(180, minMs = 70), easing = FastOutSlowInEasing)
        } else {
            spring(dampingRatio = 0.78f, stiffness = 240f)
        },
        label = "artwork_pause_pose",
    )
    var artDragX by remember(trackId) { mutableFloatStateOf(0f) }
    val animatedArtDragX by animateFloatAsState(
        targetValue = artDragX,
        animationSpec = if (isLowRam) {
            tween(durationMillis = 80, easing = FastOutSlowInEasing)
        } else {
            spring(dampingRatio = 0.72f, stiffness = 320f)
        },
        label = "artwork_swipe_offset",
    )
    val artSwipeThresholdPx = with(density) { 72.dp.toPx() }
    val currentOnNext by rememberUpdatedState(onSkipNext)
    val currentOnPrev by rememberUpdatedState(onSkipPrevious)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .pointerInput(trackId) {
                detectHorizontalDragGestures(
                    onDragStart = { artDragX = 0f },
                    onHorizontalDrag = { _, dragAmount ->
                        artDragX += dragAmount
                    },
                    onDragEnd = {
                        when {
                            artDragX <= -artSwipeThresholdPx -> currentOnNext()
                            artDragX >= artSwipeThresholdPx -> currentOnPrev()
                        }
                        artDragX = 0f
                    },
                    onDragCancel = { artDragX = 0f },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        val artworkShape = RoundedCornerShape(22.dp)
        Surface(
            modifier = Modifier
                .widthIn(max = 396.dp)
                .fillMaxWidth(0.92f)
                .aspectRatio(1f)
                .graphicsLayer {
                    scaleX = artScale
                    scaleY = artScale
                    translationX = (animatedArtDragX * 0.30f).coerceIn(-88f, 88f)
                }
                .clip(artworkShape),
            color = if (artworkUri.isNullOrBlank()) {
                Color(0x38121622)
            } else {
                Color.Transparent
            },
            shape = artworkShape,
            shadowElevation = if (isLowRam) 0.dp else 28.dp,
            border = null,
        ) {
            val crossfadeMs = glassCaps.scaleDurationMs(260, minMs = 90)
            Crossfade(
                targetState = artworkUri,
                animationSpec = tween(durationMillis = crossfadeMs, easing = FastOutSlowInEasing),
                label = "now_playing_art_crossfade",
            ) { artUri ->
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    if (artUri.isNullOrBlank()) {
                        Icon(
                            imageVector = Icons.Rounded.MusicNote,
                            contentDescription = null,
                            tint = AstralColors.TextSecondary,
                            modifier = Modifier.size(64.dp),
                        )
                    } else {
                        val decodeCapPx = if (isLowRam) 512 else 900
                        val artRequest = remember(context, artUri, decodeCapPx, isLowRam) {
                            ImageRequest.Builder(context)
                                .data(artUri)
                                .size(decodeCapPx)
                                .precision(Precision.INEXACT)
                                .crossfade(!isLowRam)
                                .build()
                        }
                        AsyncImage(
                            model = artRequest,
                            contentDescription = "$album album artwork",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun InlineLyricPreviewBanner(
    lyricsResult: LyricsResult,
    playbackPositionMsFlow: StateFlow<Long>?,
    fallbackPositionMs: Long,
    isLiquid: Boolean,
    glassCaps: AstralLiquidGlassCapabilities,
    hazeState: HazeState?,
    onClick: () -> Unit,
) {
    if (lyricsResult.lines.isEmpty()) return
    val positionMs = if (playbackPositionMsFlow != null) {
        playbackPositionMsFlow.collectAsStateWithLifecycle().value
    } else {
        fallbackPositionMs
    }
    val activeLyricIndex = remember(lyricsResult.lines, positionMs, lyricsResult.isSynced) {
        if (lyricsResult.isSynced) {
            LrcParser.findActiveLineIndex(lyricsResult.lines, positionMs)
        } else {
            -1
        }
    }
    val activeLyricText = if (lyricsResult.isSynced) {
        lyricsResult.lines.getOrNull(activeLyricIndex)?.text
    } else {
        lyricsResult.lines.firstOrNull()?.text
    }

    Spacer(modifier = Modifier.height(AstralSpacing.Sm))
    val lyricShape = RoundedCornerShape(AstralShapeTokens.ButtonCorner)
    AstralGlassSurface(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = AstralSpacing.MinTouchTarget)
            .clip(lyricShape)
            .clickable(role = Role.Button, onClick = onClick),
        shape = lyricShape,
        tier = AstralGlassTier.TranslucentFrost,
        hazeState = if (isLiquid) hazeState else null,
        solidColor = Color(0x4D090B12),
        contentPadding = PaddingValues(
            horizontal = AstralSpacing.Md,
            vertical = AstralSpacing.Sm,
        ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Sm),
        ) {
            Box(modifier = Modifier.weight(1f)) {
                val enterMs = glassCaps.scaleDurationMs(280, minMs = 90)
                val exitMs = glassCaps.scaleDurationMs(200, minMs = 60)
                AnimatedContent(
                    targetState = activeLyricText ?: "...",
                    transitionSpec = {
                        if (glassCaps.isLowRam) {
                            fadeIn(animationSpec = tween(enterMs, easing = FastOutSlowInEasing)) togetherWith
                                fadeOut(animationSpec = tween(exitMs, easing = FastOutSlowInEasing))
                        } else {
                            (
                                fadeIn(animationSpec = tween(enterMs, easing = FastOutSlowInEasing)) +
                                    slideInVertically(animationSpec = tween(enterMs, easing = FastOutSlowInEasing)) { it / 3 }
                                ) togetherWith (
                                fadeOut(animationSpec = tween(exitMs, easing = FastOutSlowInEasing)) +
                                    slideOutVertically(animationSpec = tween(exitMs, easing = FastOutSlowInEasing)) { -it / 3 }
                                )
                        }
                    },
                    label = "inline_lyric_preview",
                ) { lineText ->
                    Text(
                        text = lineText,
                        style = AstralTypography.SubtitleMeta.copy(
                            color = if (activeLyricText != null) {
                                AstralColors.TextPrimary
                            } else {
                                AstralColors.TextSecondary
                            },
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            val sourceTag = when (lyricsResult.source) {
                LyricsSource.LOCAL_LRC -> ".LRC"
                LyricsSource.EMBEDDED_SYNCED, LyricsSource.EMBEDDED_PLAIN -> "EMBED"
                LyricsSource.LRCLIB_SYNCED, LyricsSource.LRCLIB_PLAIN -> "LRCLIB"
                LyricsSource.NONE -> ""
            }
            if (sourceTag.isNotEmpty()) {
                Text(
                    text = sourceTag,
                    style = AstralTypography.TechBadgeMono.copy(
                        color = MaterialTheme.colorScheme.primary,
                    ),
                )
            }
        }
    }
}

@Composable
private fun NowPlayingProgressSection(
    trackId: String,
    playbackPositionMsFlow: StateFlow<Long>?,
    fallbackPositionMs: Long,
    durationMs: Long,
    waveformAmplitudes: FloatArray,
    onSeekToFraction: (Float) -> Unit,
) {
    val positionMs = if (playbackPositionMsFlow != null) {
        playbackPositionMsFlow.collectAsStateWithLifecycle().value
    } else {
        fallbackPositionMs
    }
    var scrubFraction by remember(trackId) { mutableStateOf<Float?>(null) }
    val baseFraction = if (durationMs > 0L) {
        (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val displayFraction = scrubFraction ?: baseFraction
    val displayPositionMs = if (scrubFraction != null) {
        (displayFraction * durationMs).toLong()
    } else {
        positionMs
    }

    HairlineWaveform(
        amplitudes = waveformAmplitudes,
        progress = displayFraction,
        onSeek = { fraction -> scrubFraction = fraction },
        onSeekFinished = {
            val target = scrubFraction
            scrubFraction = null
            if (target != null) {
                onSeekToFraction(target)
            }
        },
        onSeekCanceled = { scrubFraction = null },
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = formatMillis(displayPositionMs),
            style = AstralTypography.TechBadgeMono.copy(
                color = AstralColors.TextPrimary.copy(alpha = 0.80f),
            ),
        )
        Text(
            text = formatMillis(durationMs),
            style = AstralTypography.TechBadgeMono.copy(
                color = AstralColors.TextPrimary.copy(alpha = 0.80f),
            ),
        )
    }
}

@Composable
private fun NowPlayingSleepTimerBadge(
    sleepTimerState: SleepTimerState,
    onOpenSleepTimer: () -> Unit,
) {
    if (!sleepTimerState.isActive) return
    val remainingSleepMs by rememberSleepRemainingMs(sleepTimerState)
    Spacer(modifier = Modifier.height(AstralSpacing.Sm))
    val badgeLabel = when (sleepTimerState.type) {
        SleepTimerType.DURATION -> "SLEEP TIMER · ${formatSleepRemainingShort(remainingSleepMs)}"
        SleepTimerType.END_OF_TRACK -> "SLEEP TIMER · AKHIR LAGU"
        SleepTimerType.OFF -> ""
    }
    Surface(
        modifier = Modifier
            .defaultMinSize(minHeight = AstralSpacing.MinTouchTarget)
            .clip(RoundedCornerShape(AstralShapeTokens.ChipPillCorner))
            .clickable(role = Role.Button, onClick = onOpenSleepTimer),
        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
        shape = RoundedCornerShape(AstralShapeTokens.ChipPillCorner),
        border = BorderStroke(
            AstralShapeTokens.HairlineStroke,
            MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
        ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Bedtime,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = badgeLabel,
                style = AstralTypography.TechBadgeMono.copy(
                    color = MaterialTheme.colorScheme.primary,
                ),
            )
        }
    }
}

@Composable
private fun UtilityToggleButton(
    icon: ImageVector,
    contentDescription: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isLiquid = LocalAstralVisualStyle.current == AstralVisualStyle.LIQUID_GLASS
    val glassCaps = rememberLiquidGlassCapabilities()
    val shape = RoundedCornerShape(AstralShapeTokens.ButtonCorner)
    val interactionSource = remember { MutableInteractionSource() }
    val scale = if (glassCaps.isLowRam) {
        1f
    } else {
        val pressed by interactionSource.collectIsPressedAsState()
        val animatedScale by animateFloatAsState(
            targetValue = if (pressed) 0.90f else 1f,
            animationSpec = spring(dampingRatio = 0.72f, stiffness = 400f),
            label = "utility_press_scale",
        )
        animatedScale
    }

    val bgColor = when {
        active && isLiquid -> MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
        active -> AstralColors.Surface2
        else -> Color.Transparent
    }
    val border = when {
        active && isLiquid && glassCaps.enableSpecularRim -> BorderStroke(
            AstralShapeTokens.HairlineStroke,
            astralSpecularRimBrush(emphasized = true),
        )
        active -> BorderStroke(AstralShapeTokens.HairlineStroke, AstralColors.BorderSubtle)
        else -> null
    }
    Surface(
        modifier = modifier
            .defaultMinSize(
                minWidth = 44.dp,
                minHeight = AstralSpacing.MinTouchTarget,
            )
            .let { base ->
                if (glassCaps.isLowRam) {
                    base
                } else {
                    base.graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                    }
                }
            }
            .clip(shape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            ),
        color = bgColor,
        shape = shape,
        border = border,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (active) MaterialTheme.colorScheme.primary else AstralColors.TextSecondary,
                modifier = Modifier.size(21.dp),
            )
        }
    }
}

private fun formatMillis(ms: Long): String {
    val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}

private fun formatPlaybackSpeedLabel(speed: Float): String {
    val clean = ((speed.coerceIn(0.5f, 2.0f) * 4f).let { kotlin.math.round(it) } / 4f)
    return if (clean % 1f == 0f) {
        "${clean.toInt()}.0x"
    } else if ((clean * 10f) % 1f == 0f) {
        String.format(Locale.US, "%.1fx", clean)
    } else {
        String.format(Locale.US, "%.2fx", clean)
    }
}

private val SPEED_STEPS = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun SpeedControlSheet(
    playbackSpeed: Float,
    preservePitch: Boolean,
    isBitPerfectActive: Boolean,
    onDismiss: () -> Unit,
    onSelectSpeed: (Float) -> Unit,
    onTogglePreservePitch: (Boolean) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = AstralColors.Surface1,
        contentColor = AstralColors.TextPrimary,
        dragHandle = null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = AstralSpacing.ScreenHorizontal, vertical = AstralSpacing.Lg),
            verticalArrangement = Arrangement.spacedBy(AstralSpacing.Md),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Kecepatan Pemutaran",
                        style = AstralTypography.TrackTitleLarge,
                    )
                    Text(
                        text = if (isBitPerfectActive) {
                            "USB DAC Bit-Perfect aktif (playback tetap 1.0x)"
                        } else {
                            "Langkah 0.25x dari 0.5x hingga 2.0x"
                        },
                        style = AstralTypography.SubtitleMeta,
                    )
                }
                Text(
                    text = formatPlaybackSpeedLabel(playbackSpeed),
                    style = AstralTypography.TrackTitleLarge.copy(
                        color = MaterialTheme.colorScheme.primary,
                    ),
                )
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Sm),
                verticalArrangement = Arrangement.spacedBy(AstralSpacing.Xs),
            ) {
                SPEED_STEPS.forEach { step ->
                    AstralFilterChip(
                        label = formatPlaybackSpeedLabel(step),
                        selected = kotlin.math.abs(playbackSpeed - step) < 0.05f,
                        onClick = { onSelectSpeed(step) },
                    )
                }
            }

            AstralSurfaceCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = AstralSpacing.Md),
                    ) {
                        Text(
                            text = "Pertahankan Nada (Pitch)",
                            style = AstralTypography.TrackTitleList,
                        )
                        Text(
                            text = "Jaga tinggi nada vokal tetap natural saat kecepatan berubah.",
                            style = AstralTypography.SubtitleMeta,
                        )
                    }
                    Switch(
                        checked = preservePitch,
                        onCheckedChange = onTogglePreservePitch,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                            checkedTrackColor = MaterialTheme.colorScheme.primary,
                            uncheckedThumbColor = AstralColors.TextSecondary,
                            uncheckedTrackColor = AstralColors.Surface2,
                            uncheckedBorderColor = AstralColors.BorderSubtle,
                        ),
                    )
                }
            }
        }
    }
}

internal sealed interface ArtistNavTarget {
    data class YtBrowse(val browseId: String) : ArtistNavTarget
    data class LocalArtist(val artistName: String) : ArtistNavTarget
}

internal fun resolveArtistNavTarget(track: Track): ArtistNavTarget? {
    val browseId = track.artistBrowseId?.trim()?.takeIf { it.isNotEmpty() }
    if (track.isYouTubeMusic && browseId != null) {
        return ArtistNavTarget.YtBrowse(browseId)
    }
    val artist = track.artist.trim()
    if (artist.isEmpty() || artist.equals("Unknown Artist", ignoreCase = true)) {
        return null
    }
    return ArtistNavTarget.LocalArtist(artist)
}

internal fun buildStatsForNerdsLines(
    track: Track,
    activeAudioSpec: AudioSpec?,
    pipeline: AudioPipelineStatus,
): List<Pair<String, String>> {
    val spec = activeAudioSpec ?: track.audioSpec
    return buildList {
        val formatParts = buildList {
            val codec = spec?.codec?.takeIf { it.isNotBlank() }?.uppercase(Locale.US)
                ?: track.mimeType.takeIf { it.isNotBlank() }?.uppercase(Locale.US)
                ?: if (track.isYouTubeMusic) "YT STREAM" else null
            codec?.let(::add)
            spec?.bitDepth?.takeIf { it > 0 }?.let { add("${it}-bit") }
            pipeline.audioTrackEncoding?.takeIf { it.isNotBlank() }?.let(::add)
            val ch = spec?.channelCount ?: pipeline.audioTrackChannels
            if (ch != null && ch > 0) add("${ch}ch")
        }
        if (formatParts.isNotEmpty()) {
            add("Format" to formatParts.joinToString(" · "))
        }

        val rateParts = buildList {
            val sr = (spec?.sampleRateHz ?: pipeline.audioTrackSampleRateHz)?.takeIf { it > 0 }
            if (sr != null) {
                val khz = if (sr % 1000 == 0) "${sr / 1000} kHz" else String.format(Locale.US, "%.1f kHz", sr / 1000.0)
                add(khz)
            }
            spec?.bitrateKbps?.takeIf { it > 0 }?.let { add("$it kbps") }
        }
        if (rateParts.isNotEmpty()) {
            add("Rate / Bitrate" to rateParts.joinToString(" · "))
        }

        val bufferParts = buildList {
            pipeline.bufferDurationMs?.takeIf { it >= 0 }?.let { add("$it ms") }
            pipeline.bufferSizeBytes?.takeIf { it > 0 }?.let { bytes ->
                add(if (bytes >= 1024) "${bytes / 1024} KB" else "$bytes B")
            }
        }
        if (bufferParts.isNotEmpty()) {
            add("Buffer / Latency" to bufferParts.joinToString(" · "))
        }

        pipeline.decoderName?.takeIf { it.isNotBlank() }?.let { add("Decoder" to it) }
        pipeline.outputTransportLabel.takeIf { it.isNotBlank() }?.let { add("Output" to it) }
    }
}

@Composable
private fun StatsForNerdsPanel(
    rows: List<Pair<String, String>>,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = Color(0x7010141E),
        shape = RoundedCornerShape(AstralShapeTokens.SurfaceCorner),
        border = BorderStroke(AstralShapeTokens.HairlineStroke, AstralColors.BorderSubtle),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = AstralSpacing.Md, vertical = AstralSpacing.Sm),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            rows.forEach { (label, value) ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = label,
                        style = AstralTypography.SubtitleMeta.copy(
                            color = AstralColors.TextSecondary,
                        ),
                    )
                    Text(
                        text = value,
                        style = AstralTypography.TechBadgeMono.copy(
                            color = AstralColors.TextPrimary.copy(alpha = 0.92f),
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = AstralSpacing.Md),
                    )
                }
            }
        }
    }
}

/**
 * Computes signed scroll delta in pixels to align an active lyric item vertically
 * to the center of its LazyColumn viewport.
 */
@Composable
private fun SongCardShareDialog(
    track: Track,
    accentColor: Color,
    onDismiss: () -> Unit,
    onSaveToGallery: (theme: LyricsCardTheme, format: ShareCardFormat) -> Unit,
    onShare: (theme: LyricsCardTheme, format: ShareCardFormat) -> Unit,
) {
    var selectedTheme by remember { mutableStateOf(LyricsCardTheme.COVER_COLOR) }
    var selectedFormat by remember { mutableStateOf(ShareCardFormat.STORY_9_16) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AstralColors.Surface1,
        titleContentColor = AstralColors.TextPrimary,
        textContentColor = AstralColors.TextSecondary,
        title = {
            Text(
                text = "Kartu Lagu",
                style = AstralTypography.TrackTitleLarge,
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(AstralSpacing.Sm),
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = AstralColors.Surface2,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        TrackArtworkThumbnail(
                            artworkUri = track.artworkUri,
                            contentDescription = "${track.album} cover",
                            modifier = Modifier.size(48.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = track.title,
                                style = AstralTypography.TrackTitleList,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = track.artist,
                                style = AstralTypography.SubtitleMeta,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                Text(
                    text = "Gaya kartu:",
                    style = AstralTypography.SubtitleMeta,
                )
                androidx.compose.foundation.lazy.LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Xs),
                ) {
                    items(LyricsCardTheme.entries.size) { i ->
                        val theme = LyricsCardTheme.entries[i]
                        val active = selectedTheme == theme
                        Surface(
                            onClick = { selectedTheme = theme },
                            shape = RoundedCornerShape(999.dp),
                            color = if (active) accentColor.copy(alpha = 0.28f) else AstralColors.Surface2,
                        ) {
                            Text(
                                text = theme.label,
                                style = AstralTypography.TechBadgeMono.copy(
                                    color = if (active) AstralColors.TextPrimary else AstralColors.TextSecondary,
                                ),
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
                Text(
                    text = "Ukuran:",
                    style = AstralTypography.SubtitleMeta,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Xs),
                ) {
                    ShareCardFormat.entries.forEach { format ->
                        val active = selectedFormat == format
                        Surface(
                            onClick = { selectedFormat = format },
                            shape = RoundedCornerShape(999.dp),
                            color = if (active) accentColor.copy(alpha = 0.28f) else AstralColors.Surface2,
                        ) {
                            Text(
                                text = format.label,
                                style = AstralTypography.TechBadgeMono.copy(
                                    color = if (active) AstralColors.TextPrimary else AstralColors.TextSecondary,
                                ),
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { onSaveToGallery(selectedTheme, selectedFormat) }) {
                    Text("Simpan")
                }
                TextButton(onClick = { onShare(selectedTheme, selectedFormat) }) {
                    Text("Bagikan")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal")
            }
        },
    )
}

@Composable
private fun LyricsCardShareDialog(
    track: Track,
    lines: List<com.fahriadison.astral.core.model.LyricLine>,
    initialActiveIndex: Int,
    accentColor: Color,
    onDismiss: () -> Unit,
    onSaveToGallery: (selectedLines: List<String>, theme: LyricsCardTheme) -> Unit,
    onShare: (selectedLines: List<String>, theme: LyricsCardTheme) -> Unit,
) {
    val startIdx = initialActiveIndex.coerceIn(0, lines.lastIndex.coerceAtLeast(0))
    var selectedIndices by remember(track.id, lines.size) {
        val defaults = listOfNotNull(
            startIdx.takeIf { it in lines.indices },
            (startIdx + 1).takeIf { it in lines.indices },
        ).toSet()
        mutableStateOf(defaults)
    }
    var selectedTheme by remember { mutableStateOf(LyricsCardTheme.COVER_COLOR) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AstralColors.Surface1,
        titleContentColor = AstralColors.TextPrimary,
        textContentColor = AstralColors.TextSecondary,
        title = {
            Text(
                text = "Kartu Lirik",
                style = AstralTypography.TrackTitleLarge,
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(AstralSpacing.Sm),
            ) {
                Text(
                    text = "Pilih 1–4 baris lirik (${selectedIndices.size}/4 dipilih):",
                    style = AstralTypography.SubtitleMeta,
                )
                androidx.compose.foundation.lazy.LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Xs),
                ) {
                    items(LyricsCardTheme.entries.size) { i ->
                        val theme = LyricsCardTheme.entries[i]
                        val active = selectedTheme == theme
                        Surface(
                            onClick = { selectedTheme = theme },
                            shape = RoundedCornerShape(999.dp),
                            color = if (active) accentColor.copy(alpha = 0.28f) else AstralColors.Surface2,
                        ) {
                            Text(
                                text = theme.label,
                                style = AstralTypography.TechBadgeMono.copy(
                                    color = if (active) AstralColors.TextPrimary else AstralColors.TextSecondary,
                                ),
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(250.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    itemsIndexed(lines) { index, line ->
                        val isSelected = index in selectedIndices
                        Surface(
                            onClick = {
                                selectedIndices = when {
                                    isSelected -> selectedIndices - index
                                    selectedIndices.size < 4 -> selectedIndices + index
                                    else -> selectedIndices
                                }
                            },
                            shape = RoundedCornerShape(10.dp),
                            color = if (isSelected) accentColor.copy(alpha = 0.22f) else AstralColors.Surface2,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = line.text,
                                style = AstralTypography.SubtitleMeta.copy(
                                    color = if (isSelected) AstralColors.TextPrimary else AstralColors.TextSecondary,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                ),
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(
                    enabled = selectedIndices.isNotEmpty(),
                    onClick = {
                        val ordered = selectedIndices.sorted().mapNotNull { idx -> lines.getOrNull(idx)?.text }
                        onSaveToGallery(ordered, selectedTheme)
                    },
                ) {
                    Text("Simpan")
                }
                TextButton(
                    enabled = selectedIndices.isNotEmpty(),
                    onClick = {
                        val ordered = selectedIndices.sorted().mapNotNull { idx -> lines.getOrNull(idx)?.text }
                        onShare(ordered, selectedTheme)
                    },
                ) {
                    Text("Bagikan")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal")
            }
        },
    )
}

internal fun computeLyricCenterScrollDelta(
    viewportStartOffset: Int,
    viewportEndOffset: Int,
    itemOffset: Int,
    itemSize: Int,
): Float {
    val viewportCenter = (viewportStartOffset + viewportEndOffset) * 0.5f
    val itemCenter = itemOffset + itemSize * 0.5f
    return itemCenter - viewportCenter
}
