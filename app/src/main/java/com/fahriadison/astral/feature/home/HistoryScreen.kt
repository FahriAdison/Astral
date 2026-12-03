package com.fahriadison.astral.feature.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fahriadison.astral.core.designsystem.AstralColors
import com.fahriadison.astral.core.designsystem.AstralEmptyState
import com.fahriadison.astral.core.designsystem.AstralIconButton
import com.fahriadison.astral.core.designsystem.AstralShapeTokens
import com.fahriadison.astral.core.designsystem.AstralSpacing
import com.fahriadison.astral.core.designsystem.AstralTypography
import com.fahriadison.astral.core.designsystem.LocalAstralBottomBarPadding
import com.fahriadison.astral.core.source.PlayHistoryItem
import com.fahriadison.astral.feature.library.AstralUiState
import com.fahriadison.astral.feature.library.AstralViewModel
import com.fahriadison.astral.feature.library.TrackArtworkThumbnail
import com.fahriadison.astral.feature.library.TrackDetailSheet
import com.fahriadison.astral.feature.library.TrackSourceBadge
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun HistoryScreen(
    uiState: AstralUiState,
    viewModel: AstralViewModel,
    activeTrackId: String?,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val groups by viewModel.playHistoryGroups.collectAsStateWithLifecycle()
    val allHistoryTracks = remember(groups) { groups.flatMap { group -> group.items.map { it.track } } }
    var selectedTrackId by rememberSaveable { mutableStateOf<String?>(null) }
    val timeFormatter = remember { DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault()) }
    val zoneId = remember { ZoneId.systemDefault() }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = AstralSpacing.Xs,
                    end = AstralSpacing.ScreenHorizontal,
                    top = AstralSpacing.Md,
                    bottom = AstralSpacing.Xs,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AstralIconButton(
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "Kembali",
                onClick = onBack,
            )
            Spacer(modifier = Modifier.width(AstralSpacing.Xs))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Riwayat",
                    style = AstralTypography.DisplayTitle,
                )
                Text(
                    text = "${allHistoryTracks.size} PUTARAN TERAKHIR",
                    style = AstralTypography.TechBadgeMono,
                )
            }
        }

        if (groups.isEmpty()) {
            AstralEmptyState(
                title = "Riwayat putar kosong",
                reason = "Lagu lokal dan YouTube Music yang kamu putar akan muncul di sini.",
                actionLabel = "Kembali",
                onAction = onBack,
                icon = Icons.Rounded.History,
            )
        } else {
            var runningOffset = 0
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    top = AstralSpacing.Sm,
                    bottom = AstralSpacing.Xxl + LocalAstralBottomBarPadding.current,
                ),
            ) {
                groups.forEachIndexed { groupIdx, group ->
                    val groupStartOffset = runningOffset
                    runningOffset += group.items.size
                    item(key = "hist_hdr_${groupIdx}_${group.label}") {
                        Text(
                            text = group.label.uppercase(Locale.ROOT),
                            style = AstralTypography.TechBadgeMono,
                            modifier = Modifier.padding(
                                start = AstralSpacing.ScreenHorizontal,
                                end = AstralSpacing.ScreenHorizontal,
                                top = if (groupIdx == 0) AstralSpacing.Xs else AstralSpacing.Md,
                                bottom = AstralSpacing.Xs,
                            ),
                        )
                    }
                    itemsIndexed(
                        items = group.items,
                        key = { itemIdx, item -> "hist_item_${groupIdx}_${itemIdx}_${item.track.id}" },
                    ) { itemIdx, item ->
                        val globalIndex = (groupStartOffset + itemIdx).coerceIn(0, allHistoryTracks.lastIndex)
                        val timeText = remember(item.playedAtEpochMs) {
                            Instant.ofEpochMilli(item.playedAtEpochMs)
                                .atZone(zoneId)
                                .format(timeFormatter)
                        }
                        HistoryEntryRow(
                            item = item,
                            timeLabel = timeText,
                            isActive = item.track.id == activeTrackId,
                            onClick = {
                                viewModel.playHomeDiscoveryTrack(allHistoryTracks, globalIndex, "RIWAYAT")
                            },
                            onMoreClick = { selectedTrackId = item.track.id },
                        )
                    }
                }
            }
        }
    }

    val favoriteIds = remember(uiState.favoriteTracks) { uiState.favoriteTracks.map { it.id }.toSet() }
    val selectedTrack = remember(selectedTrackId, allHistoryTracks, favoriteIds) {
        selectedTrackId?.let { id ->
            allHistoryTracks.find { it.id == id }
                ?.let { t -> t.copy(isFavorite = t.id in favoriteIds || t.isFavorite) }
        }
    }
    if (selectedTrack != null) {
        val selectedIndex = allHistoryTracks.indexOfFirst { it.id == selectedTrack.id }.coerceAtLeast(0)
        TrackDetailSheet(
            track = selectedTrack,
            playlists = if (selectedTrack.isOnline) emptyList() else uiState.playlists,
            onDismiss = { selectedTrackId = null },
            onPlayNow = {
                viewModel.playHomeDiscoveryTrack(allHistoryTracks, selectedIndex, "RIWAYAT")
            },
            onPlayNext = { viewModel.playNext(listOf(selectedTrack)) },
            onAddToQueue = { viewModel.addToQueue(listOf(selectedTrack)) },
            onToggleFavorite = { viewModel.toggleFavorite(selectedTrack) },
            onAddToPlaylist = { playlistId ->
                viewModel.addTrackToPlaylist(playlistId, selectedTrack.id)
            },
            onCreatePlaylistAndAdd = { name ->
                viewModel.createPlaylistAndAddTrack(name, selectedTrack.id)
            },
        )
    }
}

@Composable
private fun HistoryEntryRow(
    item: PlayHistoryItem,
    timeLabel: String,
    isActive: Boolean,
    onClick: () -> Unit,
    onMoreClick: () -> Unit,
) {
    val track = item.track
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 62.dp)
            .clickable(onClick = onClick)
            .padding(
                start = AstralSpacing.ScreenHorizontal,
                end = AstralSpacing.Xs,
                top = 6.dp,
                bottom = 6.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TrackArtworkThumbnail(
            artworkUri = track.artworkUri,
            contentDescription = track.title,
            modifier = Modifier.size(48.dp),
        )
        Spacer(modifier = Modifier.width(AstralSpacing.Md))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = track.title,
                style = AstralTypography.TrackTitleList.copy(
                    color = if (isActive) MaterialTheme.colorScheme.primary else AstralColors.TextPrimary,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Xs),
            ) {
                TrackSourceBadge(track = track)
                if (track.isVideo) {
                    Surface(
                        color = AstralColors.Surface2.copy(alpha = 0.85f),
                        shape = RoundedCornerShape(AstralShapeTokens.BadgeCorner),
                        border = BorderStroke(AstralShapeTokens.HairlineStroke, AstralColors.BorderSubtle),
                    ) {
                        Text(
                            text = "Video",
                            style = AstralTypography.TechBadgeMono,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                        )
                    }
                }
                Text(
                    text = track.artist,
                    style = AstralTypography.SubtitleMeta,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Spacer(modifier = Modifier.width(AstralSpacing.Sm))
        Text(
            text = timeLabel,
            style = AstralTypography.TechBadgeMono,
            maxLines = 1,
        )
        AstralIconButton(
            icon = Icons.Rounded.MoreVert,
            contentDescription = "Opsi ${track.title}",
            tint = AstralColors.TextSecondary,
            onClick = onMoreClick,
        )
    }
}
