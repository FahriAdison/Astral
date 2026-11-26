package com.fahriadison.astral.feature.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fahriadison.astral.core.designsystem.AstralColors
import com.fahriadison.astral.core.designsystem.AstralGlassTokens
import com.fahriadison.astral.core.designsystem.AstralIconButton
import com.fahriadison.astral.core.designsystem.AstralShapeTokens
import com.fahriadison.astral.core.designsystem.AstralSpacing
import com.fahriadison.astral.core.designsystem.AstralTypography
import com.fahriadison.astral.core.designsystem.LocalAstralVisualStyle
import com.fahriadison.astral.core.designsystem.astralSpecularRimBrush
import com.fahriadison.astral.core.model.AstralVisualStyle
import com.fahriadison.astral.core.model.PlaybackState
import com.fahriadison.astral.feature.library.TrackArtworkThumbnail

@Composable
fun MiniPlayerBar(
    playbackState: PlaybackState,
    onOpenNowPlaying: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color? = null,
    showTopDivider: Boolean = true,
    showBottomDivider: Boolean = false,
) {
    val track = playbackState.currentTrack ?: return
    val isLiquid = LocalAstralVisualStyle.current == AstralVisualStyle.LIQUID_GLASS
    val progress = if (playbackState.durationMs > 0L) {
        (playbackState.positionMs.toFloat() / playbackState.durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    val currentOnNext by rememberUpdatedState(onSkipNext)
    val currentOnPrev by rememberUpdatedState(onSkipPrevious)
    var accumulatedDrag by remember { mutableFloatStateOf(0f) }

    val resolvedColor = containerColor ?: if (isLiquid) {
        AstralGlassTokens.DockFallbackTint
    } else {
        AstralColors.Surface1
    }
    val dividerColor = if (isLiquid) AstralGlassTokens.SpecularMid else AstralColors.BorderSubtle

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .pointerInput(track.id) {
                detectHorizontalDragGestures(
                    onDragStart = { accumulatedDrag = 0f },
                    onHorizontalDrag = { _, dragAmount ->
                        accumulatedDrag += dragAmount
                    },
                    onDragEnd = {
                        if (accumulatedDrag <= -72f) {
                            currentOnNext()
                        } else if (accumulatedDrag >= 72f) {
                            currentOnPrev()
                        }
                        accumulatedDrag = 0f
                    },
                    onDragCancel = { accumulatedDrag = 0f },
                )
            }
            .clickable(onClick = onOpenNowPlaying),
        color = resolvedColor,
        shadowElevation = 0.dp,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            if (showTopDivider) {
                HorizontalDivider(
                    thickness = AstralShapeTokens.HairlineStroke,
                    color = dividerColor,
                )
            }
            if (!isLiquid) {
                MiniPlayerProgressBar(
                    progress = progress,
                    insetHorizontal = false,
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = AstralSpacing.ScreenHorizontal,
                        end = AstralSpacing.Xs,
                        top = AstralSpacing.Sm,
                        bottom = AstralSpacing.Sm,
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val artShape = RoundedCornerShape(AstralShapeTokens.ArtworkCorner)
                TrackArtworkThumbnail(
                    artworkUri = track.artworkUri,
                    contentDescription = "${track.album} cover art",
                    modifier = Modifier
                        .size(44.dp)
                        .then(
                            if (isLiquid) {
                                Modifier.border(
                                    width = AstralShapeTokens.HairlineStroke,
                                    brush = astralSpecularRimBrush(emphasized = true),
                                    shape = artShape,
                                )
                            } else {
                                Modifier
                            },
                        ),
                )
                Spacer(modifier = Modifier.width(AstralSpacing.Md))
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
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
                AstralIconButton(
                    icon = if (playbackState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (playbackState.isPlaying) "Pause" else "Play",
                    tint = MaterialTheme.colorScheme.primary,
                    onClick = onTogglePlayPause,
                )
                AstralIconButton(
                    icon = Icons.Rounded.SkipNext,
                    contentDescription = "Lagu berikutnya",
                    tint = AstralColors.TextPrimary,
                    onClick = onSkipNext,
                )
            }
            if (isLiquid) {
                MiniPlayerProgressBar(
                    progress = progress,
                    insetHorizontal = true,
                )
            }
            if (showBottomDivider) {
                HorizontalDivider(
                    thickness = AstralShapeTokens.HairlineStroke,
                    color = dividerColor,
                )
            }
        }
    }
}

@Composable
private fun MiniPlayerProgressBar(
    progress: Float,
    insetHorizontal: Boolean,
) {
    val barModifier = if (insetHorizontal) {
        Modifier
            .fillMaxWidth()
            .padding(horizontal = AstralSpacing.ScreenHorizontal)
            .padding(bottom = 2.dp)
            .height(2.dp)
            .clip(RoundedCornerShape(1.dp))
    } else {
        Modifier
            .fillMaxWidth()
            .height(2.dp)
    }

    Box(
        modifier = barModifier.background(AstralColors.ScrubberInactive),
    ) {
        if (progress > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(progress)
                    .height(2.dp)
                    .background(MaterialTheme.colorScheme.primary),
            )
        }
    }
}
