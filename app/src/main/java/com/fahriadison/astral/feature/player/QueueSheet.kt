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
import androidx.compose.foundation.lazy.items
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
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import com.fahriadison.astral.core.audio.RemovedQueueEntry
import com.fahriadison.astral.core.designsystem.AstralColors
import com.fahriadison.astral.core.designsystem.AstralGlassSurface
import com.fahriadison.astral.core.designsystem.AstralGlassTier
import com.fahriadison.astral.core.designsystem.AstralGlassTokens
import com.fahriadison.astral.core.designsystem.AstralIconButton
import com.fahriadison.astral.core.designsystem.AstralShapeTokens
import kotlinx.coroutines.launch
import com.fahriadison.astral.core.designsystem.AstralSpacing
import com.fahriadison.astral.core.designsystem.AstralTypography
import com.fahriadison.astral.core.designsystem.LocalAstralVisualStyle
import com.fahriadison.astral.core.designsystem.astralSpecularRimBrush
import com.fahriadison.astral.core.designsystem.rememberLiquidGlassCapabilities
import com.fahriadison.astral.core.model.AstralVisualStyle
import com.fahriadison.astral.core.model.PlaybackState
import com.fahriadison.astral.core.model.QueueEntry
import com.fahriadison.astral.core.model.QueueTier
import com.fahriadison.astral.feature.library.TrackArtworkThumbnail
import com.fahriadison.astral.feature.library.TrackSourceBadge
import java.util.Locale

private sealed interface QueueDisplayRow {
    val key: String

    data class SectionHeader(
        override val key: String,
        val title: String,
        val countLabel: String? = null,
        val showDividerAbove: Boolean = false,
    ) : QueueDisplayRow

    data class EntryRow(
        val queueIndex: Int,
        val entry: QueueEntry,
        val isCurrent: Boolean,
    ) : QueueDisplayRow {
        override val key: String get() = entry.entryId
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueSheet(
    playbackState: PlaybackState,
    onDismiss: () -> Unit,
    onSelectIndex: (Int) -> Unit,
    onReorder: (Int, Int) -> Unit,
    onRemoveEntry: (String, (RemovedQueueEntry) -> Unit) -> Unit,
    onRestoreEntry: (RemovedQueueEntry) -> Unit,
    onClearQueue: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val listState = rememberLazyListState()
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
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
    val latestActiveEntryId by rememberUpdatedState(activeEntryId)
    val isLiquid = LocalAstralVisualStyle.current == AstralVisualStyle.LIQUID_GLASS
    val glassCaps = rememberLiquidGlassCapabilities()
    val sheetBg = if (isLiquid) AstralGlassTokens.SheetBackdropTint else AstralColors.Surface1

    val displayRows = remember(workingQueue, activeEntryId, playbackState.sourceLabel) {
        buildQueueDisplayRows(
            queue = workingQueue,
            activeEntryId = activeEntryId,
            sourceLabel = playbackState.sourceLabel,
        )
    }
    val activeDisplayRowIndex = remember(displayRows, activeEntryId) {
        if (activeEntryId == null) -1
        else displayRows.indexOfFirst { it is QueueDisplayRow.EntryRow && it.entry.entryId == activeEntryId }
    }
    val showJumpToActive by remember(activeDisplayRowIndex) {
        derivedStateOf {
            activeDisplayRowIndex >= 0 &&
                listState.layoutInfo.visibleItemsInfo.none { it.index == activeDisplayRowIndex }
        }
    }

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
                            maxLines = 1,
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
                    items(
                        items = displayRows,
                        key = { it.key },
                        contentType = { row ->
                            when (row) {
                                is QueueDisplayRow.SectionHeader -> "header"
                                is QueueDisplayRow.EntryRow -> "entry"
                            }
                        },
                    ) { row ->
                        when (row) {
                            is QueueDisplayRow.SectionHeader -> {
                                QueueSectionHeader(
                                    title = row.title,
                                    countLabel = row.countLabel,
                                    showDividerAbove = row.showDividerAbove,
                                    isLiquid = isLiquid,
                                )
                            }

                            is QueueDisplayRow.EntryRow -> {
                                val entry = row.entry
                                val isCurrent = row.isCurrent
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
                                        if (isLiquid && glassCaps.enableSpecularRim) {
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
                                            .clickable { onSelectIndex(row.queueIndex) }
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
                                                .then(
                                                    if (!isCurrent) {
                                                        Modifier.pointerInput(entry.entryId) {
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
                                                                    val activeIdx = latestActiveEntryId?.let { id ->
                                                                        workingQueue.indexOfFirst { it.entryId == id }
                                                                    } ?: -1
                                                                    val visible = listState.layoutInfo.visibleItemsInfo
                                                                    if (dragOffsetY > 0f && canSwapQueueNeighbors(workingQueue, idx, idx + 1, activeIdx)) {
                                                                        val nextEntry = workingQueue[idx + 1]
                                                                        val nextInfo = visible.firstOrNull { it.key == nextEntry.entryId }
                                                                        if (nextInfo != null && dragOffsetY > nextInfo.size * 0.5f) {
                                                                            workingQueue = workingQueue.toMutableList().apply {
                                                                                val moved = removeAt(idx)
                                                                                add(idx + 1, moved)
                                                                            }
                                                                            dragCurrentIndex = idx + 1
                                                                            dragOffsetY -= nextInfo.size
                                                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                                        }
                                                                    } else if (dragOffsetY < 0f && canSwapQueueNeighbors(workingQueue, idx, idx - 1, activeIdx)) {
                                                                        val prevEntry = workingQueue[idx - 1]
                                                                        val prevInfo = visible.firstOrNull { it.key == prevEntry.entryId }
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
                                                        }
                                                    } else {
                                                        Modifier
                                                    },
                                                ),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.DragHandle,
                                                contentDescription = if (isCurrent) {
                                                    "Lagu sedang diputar"
                                                } else {
                                                    "Geser urutan ${entry.track.title}"
                                                },
                                                tint = AstralColors.TextSecondary.copy(
                                                    alpha = if (isCurrent) 0.30f else 1f,
                                                ),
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
                                            onClick = {
                                                onRemoveEntry(entry.entryId) { removed ->
                                                    coroutineScope.launch {
                                                        snackbarHostState.currentSnackbarData?.dismiss()
                                                        val res = snackbarHostState.showSnackbar(
                                                            message = "Dihapus: ${removed.track.title}",
                                                            actionLabel = "Urungkan",
                                                            duration = SnackbarDuration.Short,
                                                        )
                                                        if (res == SnackbarResult.ActionPerformed) {
                                                            onRestoreEntry(removed)
                                                        }
                                                    }
                                                }
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (showJumpToActive) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = AstralSpacing.Xs),
                    contentAlignment = Alignment.Center,
                ) {
                    Surface(
                        onClick = {
                            if (activeDisplayRowIndex >= 0) {
                                coroutineScope.launch {
                                    listState.animateScrollToItem(activeDisplayRowIndex)
                                }
                            }
                        },
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.GraphicEq,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = "Lompat ke lagu aktif",
                                style = AstralTypography.SubtitleMeta,
                            )
                        }
                    }
                }
            }
            SnackbarHost(hostState = snackbarHostState)
        }
    }
}

@Composable
private fun QueueSectionHeader(
    title: String,
    countLabel: String?,
    showDividerAbove: Boolean,
    isLiquid: Boolean,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        if (showDividerAbove) {
            HorizontalDivider(
                modifier = Modifier.padding(
                    horizontal = AstralSpacing.ScreenHorizontal,
                    vertical = AstralSpacing.Xs,
                ),
                thickness = AstralShapeTokens.HairlineStroke,
                color = if (isLiquid) AstralGlassTokens.SpecularMid else AstralColors.BorderSubtle,
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = AstralSpacing.ScreenHorizontal,
                    vertical = AstralSpacing.Xs,
                ),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = AstralTypography.TechBadgeMono.copy(
                    color = MaterialTheme.colorScheme.primary,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (!countLabel.isNullOrBlank()) {
                Spacer(modifier = Modifier.width(AstralSpacing.Sm))
                Text(
                    text = countLabel,
                    style = AstralTypography.TechBadgeMono,
                )
            }
        }
    }
}

private fun canSwapQueueNeighbors(
    queue: List<QueueEntry>,
    idxA: Int,
    idxB: Int,
    activeIdx: Int,
): Boolean {
    val a = queue.getOrNull(idxA) ?: return false
    val b = queue.getOrNull(idxB) ?: return false
    if (idxA == activeIdx || idxB == activeIdx) return false
    if (activeIdx >= 0 && (idxA > activeIdx) != (idxB > activeIdx)) return false
    return a.tier == b.tier
}

private fun buildQueueDisplayRows(
    queue: List<QueueEntry>,
    activeEntryId: String?,
    sourceLabel: String,
): List<QueueDisplayRow> {
    if (queue.isEmpty()) return emptyList()
    val rows = ArrayList<QueueDisplayRow>(queue.size + 6)
    val activeIdx = activeEntryId?.let { id ->
        queue.indexOfFirst { it.entryId == id }
    } ?: -1

    var hasSectionAbove = false

    if (activeIdx > 0) {
        rows.add(
            QueueDisplayRow.SectionHeader(
                key = "header_history",
                title = "RIWAYAT",
                countLabel = "$activeIdx LAGU",
                showDividerAbove = false,
            ),
        )
        for (i in 0 until activeIdx) {
            rows.add(QueueDisplayRow.EntryRow(queueIndex = i, entry = queue[i], isCurrent = false))
        }
        hasSectionAbove = true
    }

    if (activeIdx in queue.indices) {
        rows.add(
            QueueDisplayRow.SectionHeader(
                key = "header_now_playing",
                title = "SEDANG DIPUTAR",
                showDividerAbove = hasSectionAbove,
            ),
        )
        rows.add(QueueDisplayRow.EntryRow(queueIndex = activeIdx, entry = queue[activeIdx], isCurrent = true))
        hasSectionAbove = true
    }

    val upcomingStart = if (activeIdx >= 0) activeIdx + 1 else 0
    if (upcomingStart < queue.size) {
        var cursor = upcomingStart
        var runOrdinal = 0
        while (cursor < queue.size) {
            val tier = queue[cursor].tier
            val runStart = cursor
            while (cursor < queue.size && queue[cursor].tier == tier) {
                cursor++
            }
            val runCount = cursor - runStart
            val title = when (tier) {
                QueueTier.USER_QUEUE -> "ANTREAN ANDA"
                QueueTier.CONTEXT -> "BERIKUTNYA · ${sourceLabel.uppercase(Locale.US)}"
                QueueTier.AUTOPLAY -> "AUTOPLAY / RADIO"
            }
            rows.add(
                QueueDisplayRow.SectionHeader(
                    key = "header_${tier.name}_$runOrdinal",
                    title = title,
                    countLabel = "$runCount LAGU",
                    showDividerAbove = hasSectionAbove,
                ),
            )
            for (i in runStart until cursor) {
                rows.add(QueueDisplayRow.EntryRow(queueIndex = i, entry = queue[i], isCurrent = false))
            }
            hasSectionAbove = true
            runOrdinal++
        }
    }

    return rows
}
