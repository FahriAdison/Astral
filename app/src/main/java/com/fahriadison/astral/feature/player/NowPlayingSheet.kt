package com.fahriadison.astral.feature.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.fahriadison.astral.core.audio.LrcParser
import com.fahriadison.astral.core.designsystem.ArtworkMeshBackdrop
import com.fahriadison.astral.core.designsystem.AstralColors
import com.fahriadison.astral.core.designsystem.AstralGlassSurface
import com.fahriadison.astral.core.designsystem.AstralGlassTier
import com.fahriadison.astral.core.designsystem.AstralGlassTokens
import com.fahriadison.astral.core.designsystem.AstralIconButton
import com.fahriadison.astral.core.designsystem.AstralShapeTokens
import com.fahriadison.astral.core.designsystem.AstralSpacing
import com.fahriadison.astral.core.designsystem.AstralTypography
import com.fahriadison.astral.core.designsystem.AudioTelemetryPill
import com.fahriadison.astral.core.designsystem.HairlineWaveform
import com.fahriadison.astral.core.designsystem.LocalAstralVisualStyle
import com.fahriadison.astral.core.designsystem.astralSpecularRimBrush
import com.fahriadison.astral.core.model.AstralVisualStyle
import com.fahriadison.astral.core.model.LyricLine
import com.fahriadison.astral.core.model.PlaybackState
import com.fahriadison.astral.core.model.RepeatMode
import com.fahriadison.astral.core.model.Track
import kotlinx.coroutines.launch
import java.util.Locale

private val SheetSpringSpec = spring<Float>(
    dampingRatio = Spring.DampingRatioNoBouncy,
    stiffness = 195f,
)

@Composable
fun NowPlayingSheet(
    visible: Boolean,
    playbackState: PlaybackState,
    usePureBlack: Boolean,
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
) {
    val track = playbackState.currentTrack ?: return
    val density = LocalDensity.current
    val coroutineScope = rememberCoroutineScope()
    val currentOnDismiss by rememberUpdatedState(onDismiss)

    var showAudioInfo by rememberSaveable { mutableStateOf(false) }
    var showLyricsSheet by rememberSaveable { mutableStateOf(false) }
    var scrubFraction by remember(track.id) { mutableStateOf<Float?>(null) }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val fullHeightPx = with(density) { maxHeight.toPx().coerceAtLeast(1f) }
        val offsetY = remember { Animatable(if (visible) fullHeightPx else fullHeightPx) }
        var isClosing by remember { mutableStateOf(false) }

        LaunchedEffect(visible, fullHeightPx) {
            if (visible) {
                isClosing = false
                offsetY.animateTo(0f, animationSpec = SheetSpringSpec)
            } else {
                isClosing = true
                offsetY.animateTo(fullHeightPx, animationSpec = SheetSpringSpec)
            }
        }

        val shouldRenderContent = visible || offsetY.value < fullHeightPx - 1f
        if (!shouldRenderContent) return@BoxWithConstraints

        fun animateClose() {
            if (isClosing) return
            isClosing = true
            coroutineScope.launch {
                offsetY.animateTo(fullHeightPx, animationSpec = SheetSpringSpec)
                currentOnDismiss()
            }
        }

        BackHandler(enabled = visible && !isClosing) {
            animateClose()
        }

        val isLiquid = LocalAstralVisualStyle.current == AstralVisualStyle.LIQUID_GLASS
        val canvasColor = when {
            usePureBlack -> AstralColors.PureBlack
            isLiquid -> AstralColors.Void
            else -> AstralColors.Void
        }
        val expandFraction = (1f - (offsetY.value / fullHeightPx)).coerceIn(0f, 1f)
        val sheetCorner = ((1f - expandFraction) * 24f).dp

        val baseFraction = if (playbackState.durationMs > 0L) {
            (playbackState.positionMs.toFloat() / playbackState.durationMs.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }
        val displayFraction = scrubFraction ?: baseFraction
        val displayPositionMs = if (scrubFraction != null) {
            (displayFraction * playbackState.durationMs).toLong()
        } else {
            playbackState.positionMs
        }

        val activeLyricIndex = remember(playbackState.lyricsLines, displayPositionMs) {
            LrcParser.findActiveLineIndex(playbackState.lyricsLines, displayPositionMs)
        }
        val activeLyricText = playbackState.lyricsLines.getOrNull(activeLyricIndex)?.text

        // Scrim underneath sheet so Activity window layers blend naturally during drag.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.65f * expandFraction)),
        )

        val scrollState = rememberScrollState()
        val dismissVelocityThresholdPx = with(density) { 800.dp.toPx() }
        val nestedScrollConnection = remember(fullHeightPx, dismissVelocityThresholdPx) {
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
                            offsetY.animateTo(fullHeightPx, initialVelocity = available.y, animationSpec = SheetSpringSpec)
                            currentOnDismiss()
                        } else {
                            offsetY.animateTo(0f, animationSpec = SheetSpringSpec)
                        }
                        return available
                    }
                    return Velocity.Zero
                }

                override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                    if (offsetY.value > 0f && !isClosing) {
                        if (offsetY.value > fullHeightPx * 0.28f || available.y > dismissVelocityThresholdPx) {
                            isClosing = true
                            offsetY.animateTo(fullHeightPx, initialVelocity = available.y, animationSpec = SheetSpringSpec)
                            currentOnDismiss()
                        } else {
                            offsetY.animateTo(0f, animationSpec = SheetSpringSpec)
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
            Box(modifier = Modifier.fillMaxSize()) {
                if (!usePureBlack) {
                    ArtworkMeshBackdrop(
                        artworkUri = track.artworkUri,
                        canvasColor = canvasColor,
                        modifier = Modifier.fillMaxSize(),
                    )
                }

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
                                    style = AstralTypography.TechBadgeMono,
                                    textAlign = TextAlign.Center,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            AstralIconButton(
                                icon = Icons.AutoMirrored.Rounded.QueueMusic,
                                contentDescription = "Buka antrean putar",
                                onClick = onOpenQueue,
                            )
                        }
                    }

                    if (isLiquid) {
                        AstralGlassSurface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(AstralGlassTokens.CapsuleCorner),
                            tier = AstralGlassTier.SheetHeader,
                            contentPadding = PaddingValues(horizontal = AstralSpacing.Xs, vertical = 2.dp),
                        ) {
                            headerContent()
                        }
                    } else {
                        headerContent()
                    }

                    Spacer(modifier = Modifier.height(AstralSpacing.Lg))

                    // Tactile Play/Pause artwork pose + horizontal swipe-to-skip with spring snapback.
                    val artScale by animateFloatAsState(
                        targetValue = if (playbackState.isPlaying) 1.0f else 0.90f,
                        animationSpec = spring(dampingRatio = 0.78f, stiffness = 240f),
                        label = "artwork_pause_pose",
                    )
                    var artDragX by remember(track.id) { mutableFloatStateOf(0f) }
                    val animatedArtDragX by animateFloatAsState(
                        targetValue = artDragX,
                        animationSpec = spring(dampingRatio = 0.72f, stiffness = 320f),
                        label = "artwork_swipe_offset",
                    )
                    val artSwipeThresholdPx = with(density) { 72.dp.toPx() }
                    val currentOnNext by rememberUpdatedState(onSkipNext)
                    val currentOnPrev by rememberUpdatedState(onSkipPrevious)

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .pointerInput(track.id) {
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
                        val artworkShape = RoundedCornerShape(16.dp)
                        Surface(
                            modifier = Modifier
                                .widthIn(max = 336.dp)
                                .fillMaxWidth(0.86f)
                                .aspectRatio(1f)
                                .graphicsLayer {
                                    scaleX = artScale
                                    scaleY = artScale
                                    translationX = (animatedArtDragX * 0.30f).coerceIn(-88f, 88f)
                                }
                                .clip(artworkShape),
                            color = AstralColors.Surface1,
                            shape = artworkShape,
                            border = BorderStroke(
                                AstralShapeTokens.HairlineStroke,
                                if (isLiquid) astralSpecularRimBrush(emphasized = true) else SolidColor(Color(0x26FFFFFF)),
                            ),
                        ) {
                            Crossfade(
                                targetState = track.artworkUri,
                                animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing),
                                label = "now_playing_art_crossfade",
                            ) { artUri ->
                                Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.MusicNote,
                                        contentDescription = null,
                                        tint = AstralColors.TextSecondary,
                                        modifier = Modifier.size(56.dp),
                                    )
                                    if (!artUri.isNullOrBlank()) {
                                        AsyncImage(
                                            model = artUri,
                                            contentDescription = "${track.album} album artwork",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(AstralSpacing.Lg))

                    AudioTelemetryPill(
                        audioSpec = playbackState.activeAudioSpec ?: track.audioSpec,
                        fallbackLabel = if (track.mimeType.isNotBlank()) track.mimeType.uppercase(Locale.US) else "LOCAL AUDIO",
                        onClick = { showAudioInfo = true },
                    )

                    Spacer(modifier = Modifier.height(AstralSpacing.Md))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AnimatedContent(
                            targetState = track,
                            transitionSpec = {
                                fadeIn(tween(240, easing = FastOutSlowInEasing)) togetherWith
                                    fadeOut(tween(140, easing = FastOutSlowInEasing))
                            },
                            modifier = Modifier.weight(1f),
                            label = "now_playing_metadata",
                        ) { displayed ->
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    text = displayed.title,
                                    style = AstralTypography.TrackTitleLarge,
                                    maxLines = 1,
                                    modifier = Modifier.basicMarquee(initialDelayMillis = 3_000),
                                )
                                Spacer(modifier = Modifier.height(3.dp))
                                Text(
                                    text = "${displayed.artist} · ${displayed.album}",
                                    style = AstralTypography.SubtitleMeta.copy(
                                        color = AstralColors.TextPrimary.copy(alpha = 0.72f),
                                    ),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        AstralIconButton(
                            icon = if (track.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            contentDescription = if (track.isFavorite) "Hapus dari favorit" else "Tambah ke favorit",
                            tint = if (track.isFavorite) MaterialTheme.colorScheme.primary else AstralColors.TextSecondary,
                            onClick = { onToggleFavorite(track) },
                        )
                    }

                    if (playbackState.lyricsLines.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(AstralSpacing.Sm))
                        val lyricShape = RoundedCornerShape(AstralShapeTokens.ButtonCorner)
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = AstralSpacing.MinTouchTarget)
                                .clip(lyricShape)
                                .clickable(role = Role.Button) { showLyricsSheet = true },
                            color = if (isLiquid) AstralGlassTokens.PanelSurface else AstralColors.Surface1,
                            shape = lyricShape,
                            border = BorderStroke(
                                AstralShapeTokens.HairlineStroke,
                                if (isLiquid) astralSpecularRimBrush() else SolidColor(AstralColors.BorderSubtle),
                            ),
                        ) {
                            Box(
                                modifier = Modifier.padding(
                                    horizontal = AstralSpacing.Md,
                                    vertical = AstralSpacing.Sm,
                                ),
                                contentAlignment = Alignment.CenterStart,
                            ) {
                                AnimatedContent(
                                    targetState = activeLyricText ?: "...",
                                    transitionSpec = {
                                        fadeIn(animationSpec = tween(180)) togetherWith fadeOut(animationSpec = tween(120))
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
                        }
                    }

                    Spacer(modifier = Modifier.height(AstralSpacing.Md))

                    HairlineWaveform(
                        amplitudes = playbackState.waveformAmplitudes,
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
                            style = AstralTypography.TechBadgeMono,
                        )
                        Text(
                            text = formatMillis(playbackState.durationMs),
                            style = AstralTypography.TechBadgeMono,
                        )
                    }

                    Spacer(modifier = Modifier.height(AstralSpacing.Lg))

                    val squircle = RoundedCornerShape(AstralShapeTokens.PrimaryControlCorner)
                    val playInteraction = remember { MutableInteractionSource() }
                    val playPressed by playInteraction.collectIsPressedAsState()
                    val playScale by animateFloatAsState(
                        targetValue = if (playPressed) 0.90f else 1f,
                        animationSpec = spring(dampingRatio = 0.72f, stiffness = 400f),
                        label = "play_squircle_press",
                    )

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
                                .graphicsLayer {
                                    scaleX = playScale
                                    scaleY = playScale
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
                            border = if (isLiquid) {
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
                                AnimatedContent(
                                    targetState = playbackState.isPlaying,
                                    transitionSpec = {
                                        fadeIn(tween(150)) togetherWith fadeOut(tween(100))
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
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            UtilityToggleButton(
                                icon = Icons.Rounded.Shuffle,
                                contentDescription = if (playbackState.isShuffled) "Matikan shuffle" else "Aktifkan shuffle",
                                active = playbackState.isShuffled,
                                onClick = onToggleShuffle,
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
                            )
                            UtilityToggleButton(
                                icon = Icons.Rounded.Lyrics,
                                contentDescription = "Lirik lokal .lrc",
                                active = playbackState.lyricsLines.isNotEmpty(),
                                onClick = { showLyricsSheet = true },
                            )
                            UtilityToggleButton(
                                icon = Icons.Rounded.Info,
                                contentDescription = "Detail teknis audio",
                                active = false,
                                onClick = { showAudioInfo = true },
                            )
                            UtilityToggleButton(
                                icon = Icons.AutoMirrored.Rounded.QueueMusic,
                                contentDescription = "Antrean putar",
                                active = false,
                                onClick = onOpenQueue,
                            )
                        }
                    }

                    if (isLiquid) {
                        AstralGlassSurface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(AstralGlassTokens.CapsuleCorner),
                            tier = AstralGlassTier.SheetHeader,
                            contentPadding = PaddingValues(horizontal = AstralSpacing.Xs, vertical = AstralSpacing.Xs),
                        ) {
                            utilityContent()
                        }
                    } else {
                        utilityContent()
                    }
                }
            }
        }
    }

    val outerActiveLyricIndex = remember(playbackState.lyricsLines, playbackState.positionMs) {
        LrcParser.findActiveLineIndex(playbackState.lyricsLines, playbackState.positionMs)
    }

    if (showAudioInfo) {
        AudioInfoSheet(
            track = track,
            activeAudioSpec = playbackState.activeAudioSpec,
            onDismiss = { showAudioInfo = false },
        )
    }

    if (showLyricsSheet) {
        LyricsPreviewSheet(
            track = track,
            lines = playbackState.lyricsLines,
            activeIndex = outerActiveLyricIndex,
            onDismiss = { showLyricsSheet = false },
            onSeekToLine = { timeMs ->
                onSeekToPosition(timeMs)
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LyricsPreviewSheet(
    track: Track,
    lines: List<LyricLine>,
    activeIndex: Int,
    onDismiss: () -> Unit,
    onSeekToLine: (Long) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val listState = rememberLazyListState()

    LaunchedEffect(activeIndex) {
        if (activeIndex >= 0 && activeIndex < lines.size) {
            listState.animateScrollToItem((activeIndex - 2).coerceAtLeast(0))
        }
    }

    val isLiquid = LocalAstralVisualStyle.current == AstralVisualStyle.LIQUID_GLASS
    val sheetBg = if (isLiquid) AstralGlassTokens.SheetBackdropTint else AstralColors.Surface1

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = sheetBg,
        contentColor = AstralColors.TextPrimary,
        shape = RoundedCornerShape(
            topStart = AstralShapeTokens.SheetCorner,
            topEnd = AstralShapeTokens.SheetCorner,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .heightIn(max = 520.dp),
        ) {
            val headerColumn: @Composable () -> Unit = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "Synced Lyrics (.lrc)",
                        style = AstralTypography.TrackTitleLarge,
                    )
                    Text(
                        text = "${track.title} · ${track.artist}",
                        style = AstralTypography.SubtitleMeta,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (isLiquid) {
                AstralGlassSurface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = AstralSpacing.ScreenHorizontal, vertical = AstralSpacing.Xs),
                    shape = RoundedCornerShape(AstralGlassTokens.CapsuleCorner),
                    tier = AstralGlassTier.SheetHeader,
                    contentPadding = PaddingValues(
                        horizontal = AstralSpacing.Md,
                        vertical = AstralSpacing.Sm,
                    ),
                ) {
                    headerColumn()
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = AstralSpacing.ScreenHorizontal, vertical = AstralSpacing.Sm),
                ) {
                    headerColumn()
                }
            }
            HorizontalDivider(
                thickness = AstralShapeTokens.HairlineStroke,
                color = if (isLiquid) AstralGlassTokens.SpecularMid else AstralColors.BorderSubtle,
            )
            if (lines.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(AstralSpacing.Xxl),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = "Lirik lokal belum tersedia",
                        style = AstralTypography.TrackTitleList,
                    )
                    Spacer(modifier = Modifier.height(AstralSpacing.Xs))
                    Text(
                        text = "Letakkan file .lrc dengan nama sama di folder ${track.folderPath} untuk menampilkan sinkronisasi lirik.",
                        style = AstralTypography.SubtitleMeta,
                        textAlign = TextAlign.Center,
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(
                        horizontal = AstralSpacing.ScreenHorizontal,
                        vertical = AstralSpacing.Md,
                    ),
                ) {
                    itemsIndexed(
                        items = lines,
                        key = { idx, line -> "${idx}_${line.timeMs}" },
                    ) { index, line ->
                        val isActive = index == activeIndex
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = AstralSpacing.MinTouchTarget)
                                .clip(RoundedCornerShape(AstralShapeTokens.ButtonCorner))
                                .clickable { onSeekToLine(line.timeMs) }
                                .padding(
                                    horizontal = AstralSpacing.Sm,
                                    vertical = AstralSpacing.Sm,
                                ),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Md),
                        ) {
                            Text(
                                text = formatMillis(line.timeMs),
                                style = AstralTypography.TechBadgeMono,
                            )
                            Text(
                                text = line.text,
                                style = AstralTypography.TrackTitleList.copy(
                                    color = if (isActive) MaterialTheme.colorScheme.primary else AstralColors.TextSecondary,
                                    fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                                ),
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UtilityToggleButton(
    icon: ImageVector,
    contentDescription: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    val isLiquid = LocalAstralVisualStyle.current == AstralVisualStyle.LIQUID_GLASS
    val shape = RoundedCornerShape(AstralShapeTokens.ButtonCorner)
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.90f else 1f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 400f),
        label = "utility_press_scale",
    )

    val bgColor = when {
        active && isLiquid -> MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
        active -> AstralColors.Surface2
        else -> Color.Transparent
    }
    val border = when {
        active && isLiquid -> BorderStroke(AstralShapeTokens.HairlineStroke, astralSpecularRimBrush(emphasized = true))
        active -> BorderStroke(AstralShapeTokens.HairlineStroke, AstralColors.BorderSubtle)
        else -> null
    }
    Surface(
        modifier = Modifier
            .defaultMinSize(
                minWidth = AstralSpacing.MinTouchTarget,
                minHeight = AstralSpacing.MinTouchTarget,
            )
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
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
                modifier = Modifier.size(22.dp),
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
