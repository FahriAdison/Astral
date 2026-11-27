package com.fahriadison.astral.feature.player

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.fahriadison.astral.core.designsystem.AstralColors
import com.fahriadison.astral.core.designsystem.AstralGlassSurface
import com.fahriadison.astral.core.designsystem.AstralGlassTier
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
import com.fahriadison.astral.feature.library.TrackSourceBadge

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueSheet(
    playbackState: PlaybackState,
    onDismiss: () -> Unit,
    onSelectIndex: (Int) -> Unit,
    onReorder: (Int, Int) -> Unit,
    onRemoveEntry: (String) -> Unit,
    onClearQueue: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val listState = rememberLazyListState()
    val haptic = LocalHapticFeedback.current
    val currentOnReorder by rememberUpdatedState(onReorder)

    var draggedEntryId by remember { mutableStateOf<String?>(null) }
    var workingQueue by remember { mutableStateOf(playbackState.queue) }
    var dragStartIndex by remember { mutableIntStateOf(-1) }
    var dragCurrentIndex by remember { mutableIntStateOf(-1) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(playbackState.queue, draggedEntryId) {
        if (draggedEntryId == null) {
            workingQueue = playbackState.queue
        }
    }

    val activeEntryId = playbackState.queue.getOrNull(playbackState.currentIndex)?.entryId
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
                .heightIn(max = 560.dp),
        ) {
            val headerRow: @Composable () -> Unit = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = AstralSpacing.Sm),
                    ) {
                        Text(
                            text = "Antrean Putar",
                            style = AstralTypography.TrackTitleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${workingQueue.size} LAGU · ${playbackState.sourceLabel}",
                            style = AstralTypography.TechBadgeMono,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    TextButton(
                        onClick = {
                            onClearQueue()
                            onDismiss()
                        },
                        enabled = workingQueue.isNotEmpty(),
                        modifier = Modifier.defaultMinSize(minHeight = AstralSpacing.MinTouchTarget),
                    ) {
                        Text(
                            text = "Bersihkan",
                            style = AstralTypography.SubtitleMeta.copy(
                                color = if (workingQueue.isNotEmpty()) {
                                    AstralColors.Error
                                } else {
                                    AstralColors.TextSecondary
                                },
                            ),
                        )
                    }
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
                        vertical = AstralSpacing.Xs,
                    ),
                ) {
                    headerRow()
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = AstralSpacing.ScreenHorizontal),
                ) {
                    headerRow()
                }
            }

            HorizontalDivider(
                thickness = AstralShapeTokens.HairlineStroke,
                color = if (isLiquid) AstralGlassTokens.SpecularMid else AstralColors.BorderSubtle,
            )

            if (workingQueue.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(AstralSpacing.Xxl),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = "Antrean kosong",
                        style = AstralTypography.TrackTitleList,
                    )
                    Text(
                        text = "Pilih lagu dari Pustaka atau Folder untuk mulai memutar.",
                        style = AstralTypography.SubtitleMeta,
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(vertical = AstralSpacing.Sm),
                ) {
                    itemsIndexed(
                        items = workingQueue,
                        key = { _, entry -> entry.entryId },
                    ) { index, entry ->
                        val isCurrent = activeEntryId != null && entry.entryId == activeEntryId
                        val isDragging = draggedEntryId == entry.entryId
                        val rowShape = RoundedCornerShape(AstralShapeTokens.ButtonCorner)

                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(
                                    horizontal = AstralSpacing.Sm,
                                    vertical = 2.dp,
                                )
                                .zIndex(if (isDragging) 1f else 0f)
                                .graphicsLayer {
                                    translationY = if (isDragging) dragOffsetY else 0f
                                    if (isDragging) {
                                        scaleX = 1.015f
                                        scaleY = 1.015f
                                    }
                                },
                            color = when {
                                isDragging && isLiquid -> AstralGlassTokens.PanelElevated
                                isCurrent && isLiquid -> AstralGlassTokens.PanelSurface
                                isDragging -> AstralColors.Surface2
                                isCurrent -> AstralColors.Surface2
                                else -> Color.Transparent
                            },
                            shape = rowShape,
                            border = if (isCurrent || isDragging) {
                                if (isLiquid) {
                                    BorderStroke(
                                        AstralShapeTokens.HairlineStroke,
                                        astralSpecularRimBrush(emphasized = true),
                                    )
                                } else {
                                    BorderStroke(
                                        AstralShapeTokens.HairlineStroke,
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                                    )
                                }
                            } else {
                                null
                            },
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 60.dp)
                                    .clickable { onSelectIndex(index) }
                                    .padding(
                                        start = AstralSpacing.Xs,
                                        end = AstralSpacing.Xs,
                                        top = AstralSpacing.Xs,
                                        bottom = AstralSpacing.Xs,
                                    ),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(AstralSpacing.MinTouchTarget)
                                        .pointerInput(entry.entryId) {
                                            detectVerticalDragGestures(
                                                onDragStart = {
                                                    val startIdx = workingQueue.indexOfFirst { it.entryId == entry.entryId }
                                                    if (startIdx >= 0) {
                                                        draggedEntryId = entry.entryId
                                                        dragStartIndex = startIdx
                                                        dragCurrentIndex = startIdx
                                                        dragOffsetY = 0f
                                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    }
                                                },
                                                onVerticalDrag = { change, dragAmount ->
                                                    change.consume()
                                                    dragOffsetY += dragAmount
                                                    val idx = dragCurrentIndex
                                                    if (idx !in workingQueue.indices) return@detectVerticalDragGestures
                                                    val visible = listState.layoutInfo.visibleItemsInfo
                                                    if (dragOffsetY > 0f && idx + 1 < workingQueue.size) {
                                                        val nextInfo = visible.firstOrNull { it.index == idx + 1 }
                                                        if (nextInfo != null && dragOffsetY > nextInfo.size * 0.5f) {
                                                            workingQueue = workingQueue.toMutableList().apply {
                                                                val moved = removeAt(idx)
                                                                add(idx + 1, moved)
                                                            }
                                                            dragCurrentIndex = idx + 1
                                                            dragOffsetY -= nextInfo.size
                                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                        }
                                                    } else if (dragOffsetY < 0f && idx - 1 >= 0) {
                                                        val prevInfo = visible.firstOrNull { it.index == idx - 1 }
                                                        if (prevInfo != null && dragOffsetY < -(prevInfo.size * 0.5f)) {
                                                            workingQueue = workingQueue.toMutableList().apply {
                                                                val moved = removeAt(idx)
                                                                add(idx - 1, moved)
                                                            }
                                                            dragCurrentIndex = idx - 1
                                                            dragOffsetY += prevInfo.size
                                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                        }
                                                    }
                                                },
                                                onDragEnd = {
                                                    val from = dragStartIndex
                                                    val to = dragCurrentIndex
                                                    draggedEntryId = null
                                                    dragStartIndex = -1
                                                    dragCurrentIndex = -1
                                                    dragOffsetY = 0f
                                                    if (from >= 0 && to >= 0 && from != to) {
                                                        currentOnReorder(from, to)
                                                    }
                                                },
                                                onDragCancel = {
                                                    draggedEntryId = null
                                                    dragStartIndex = -1
                                                    dragCurrentIndex = -1
                                                    dragOffsetY = 0f
                                                    workingQueue = playbackState.queue
                                                },
                                            )
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DragHandle,
                                        contentDescription = "Geser urutan ${entry.track.title}",
                                        tint = AstralColors.TextSecondary,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }

                                TrackArtworkThumbnail(
                                    artworkUri = entry.track.artworkUri,
                                    contentDescription = "${entry.track.album} cover art",
                                    modifier = Modifier.size(40.dp),
                                )
                                Spacer(modifier = Modifier.width(AstralSpacing.Md))

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = entry.track.title,
                                        style = AstralTypography.TrackTitleList.copy(
                                            color = if (isCurrent) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                AstralColors.TextPrimary
                                            },
                                        ),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Xs),
                                    ) {
                                        TrackSourceBadge(track = entry.track)
                                        Text(
                                            text = "${entry.track.artist} · ${entry.track.formattedDuration()}",
                                            style = AstralTypography.SubtitleMeta,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }

                                if (isCurrent) {
                                    Icon(
                                        imageVector = Icons.Rounded.GraphicEq,
                                        contentDescription = "Sedang diputar",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier
                                            .padding(end = AstralSpacing.Xs)
                                            .size(18.dp),
                                    )
                                }

                                AstralIconButton(
                                    icon = Icons.Rounded.Close,
                                    contentDescription = "Hapus ${entry.track.title} dari antrean",
                                    tint = AstralColors.TextSecondary,
                                    onClick = { onRemoveEntry(entry.entryId) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
