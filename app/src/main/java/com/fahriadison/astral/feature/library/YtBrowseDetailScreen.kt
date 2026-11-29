package com.fahriadison.astral.feature.library

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fahriadison.astral.core.designsystem.AstralColors
import com.fahriadison.astral.core.designsystem.AstralEmptyState
import com.fahriadison.astral.core.designsystem.AstralErrorState
import com.fahriadison.astral.core.designsystem.AstralIconButton
import com.fahriadison.astral.core.designsystem.AstralLoadingState
import com.fahriadison.astral.core.designsystem.AstralPrimaryButton
import com.fahriadison.astral.core.designsystem.AstralSecondaryButton
import com.fahriadison.astral.core.designsystem.AstralShapeTokens
import com.fahriadison.astral.core.designsystem.AstralSpacing
import com.fahriadison.astral.core.designsystem.AstralSurfaceCard
import com.fahriadison.astral.core.designsystem.AstralTypography
import com.fahriadison.astral.core.designsystem.LocalAstralBottomBarPadding
import com.fahriadison.astral.core.model.PlaybackState
import com.fahriadison.astral.core.model.Track
import com.fahriadison.astral.core.model.YtBrowseKind
import com.fahriadison.astral.core.model.YtHomeShelf
import com.fahriadison.astral.core.model.YtShelfItem
import com.fahriadison.astral.core.source.InnerTubeParser

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun YtBrowseDetailScreen(
    browseId: String,
    uiState: AstralUiState,
    playbackState: PlaybackState,
    viewModel: AstralViewModel,
    onBack: () -> Unit,
    onOpenBrowse: (String) -> Unit,
) {
    LaunchedEffect(browseId, uiState.preferences.ytMusicEnabled) {
        if (uiState.preferences.ytMusicEnabled) {
            viewModel.ensureYtBrowseLoaded(browseId)
        }
    }

    val browseMap by viewModel.ytBrowseDetails.collectAsStateWithLifecycle()
    val isStartingRadio by viewModel.isStartingRadio.collectAsStateWithLifecycle()
    val ytActionError by viewModel.ytActionError.collectAsStateWithLifecycle()
    val pageState = browseMap[browseId]
    val detail = pageState?.detail
    val favoriteIds = remember(uiState.favoriteTracks) { uiState.favoriteTracks.map { it.id }.toSet() }
    var selectedTrackId by rememberSaveable { mutableStateOf<String?>(null) }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = AstralSpacing.Sm, vertical = AstralSpacing.Sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Xs),
        ) {
            AstralIconButton(
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "Kembali",
                onClick = onBack,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = detail?.title ?: "YouTube Music",
                    style = AstralTypography.TrackTitleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = browseKindLabel(detail?.kind ?: YtBrowseKind.OTHER),
                    style = AstralTypography.TechBadgeMono,
                    maxLines = 1,
                )
            }
            if (uiState.preferences.ytMusicEnabled) {
                AstralIconButton(
                    icon = Icons.Rounded.Refresh,
                    contentDescription = "Muat ulang halaman",
                    enabled = pageState?.isLoading != true,
                    onClick = { viewModel.ensureYtBrowseLoaded(browseId, forceRefresh = true) },
                )
            }
        }

        if (pageState?.isLoading == true && detail != null || isStartingRadio) {
            LinearProgressIndicator(
                color = MaterialTheme.colorScheme.primary,
                trackColor = AstralColors.ScrubberInactive,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp),
            )
        }

        if (!ytActionError.isNullOrBlank()) {
            AstralSurfaceCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = AstralSpacing.ScreenHorizontal, vertical = AstralSpacing.Xs),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = ytActionError.orEmpty(),
                        style = AstralTypography.SubtitleMeta.copy(color = AstralColors.Error),
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = { viewModel.clearYtActionError() },
                        modifier = Modifier.defaultMinSize(minHeight = AstralSpacing.MinTouchTarget),
                    ) {
                        Text("Tutup")
                    }
                }
            }
        }

        when {
            !uiState.preferences.ytMusicEnabled -> {
                AstralEmptyState(
                    title = "YouTube Music nonaktif",
                    reason = "Aktifkan YouTube Music Terintegrasi di Pengaturan > Sumber Online.",
                    actionLabel = "Kembali",
                    onAction = onBack,
                )
            }
            pageState == null || (pageState.isLoading && detail == null) -> {
                AstralLoadingState(
                    title = "Memuat halaman YouTube Music",
                    detail = "Mengambil daftar lagu, rilisan terkait, dan metadata dari music.youtube.com.",
                )
            }
            pageState.errorMessage != null && detail == null -> {
                AstralErrorState(
                    title = "Gagal memuat halaman",
                    message = pageState.errorMessage,
                    retryLabel = "Coba Lagi",
                    onRetry = { viewModel.ensureYtBrowseLoaded(browseId, forceRefresh = true) },
                )
            }
            detail == null -> {
                AstralEmptyState(
                    title = "Halaman tidak tersedia",
                    reason = "Konten tidak ditemukan atau tidak tersedia untuk wilayah ini.",
                    actionLabel = "Coba Lagi",
                    onAction = { viewModel.ensureYtBrowseLoaded(browseId, forceRefresh = true) },
                )
            }
            else -> {
                val liveTracks = remember(detail.tracks, favoriteIds) {
                    detail.tracks.map { it.copy(isFavorite = it.id in favoriteIds) }
                }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = AstralSpacing.Xxl + LocalAstralBottomBarPadding.current),
                    verticalArrangement = Arrangement.spacedBy(AstralSpacing.Xs),
                ) {
                    item(key = "yt_detail_hero") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = AstralSpacing.ScreenHorizontal, vertical = AstralSpacing.Sm),
                            verticalArrangement = Arrangement.spacedBy(AstralSpacing.Md),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Md),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                TrackArtworkThumbnail(
                                    artworkUri = detail.artworkUrl,
                                    contentDescription = "${detail.title} artwork",
                                    modifier = Modifier.size(104.dp),
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(AstralSpacing.Xs),
                                ) {
                                    Text(
                                        text = detail.title,
                                        style = AstralTypography.TrackTitleLarge,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    val metaLine = listOfNotNull(
                                        detail.subtitle.takeIf { it.isNotBlank() },
                                        detail.subscriberCountText?.takeIf { it.isNotBlank() },
                                    ).joinToString(" · ")
                                    if (metaLine.isNotBlank()) {
                                        Text(
                                            text = metaLine,
                                            style = AstralTypography.SubtitleMeta,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    if (liveTracks.isNotEmpty()) {
                                        Text(
                                            text = "${liveTracks.size} LAGU · YOUTUBE MUSIC",
                                            style = AstralTypography.TechBadgeMono,
                                        )
                                    }
                                }
                            }

                            if (!detail.description.isNullOrBlank()) {
                                Text(
                                    text = detail.description,
                                    style = AstralTypography.SubtitleMeta,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Sm),
                                verticalArrangement = Arrangement.spacedBy(AstralSpacing.Sm),
                            ) {
                                if (liveTracks.isNotEmpty()) {
                                    AstralPrimaryButton(
                                        text = "Putar",
                                        icon = Icons.Rounded.PlayArrow,
                                        onClick = {
                                            viewModel.playYtTracks(
                                                tracks = liveTracks,
                                                startIndex = 0,
                                                sourceLabel = detail.title.uppercase(),
                                            )
                                        },
                                    )
                                    AstralSecondaryButton(
                                        text = "Acak",
                                        icon = Icons.Rounded.Shuffle,
                                        onClick = {
                                            viewModel.shufflePlayTracks(
                                                tracks = liveTracks,
                                                sourceLabel = detail.title.uppercase(),
                                            )
                                        },
                                    )
                                }
                                val hasRadioSeed = !detail.radioVideoId.isNullOrBlank() ||
                                    !detail.radioPlaylistId.isNullOrBlank() ||
                                    liveTracks.isNotEmpty()
                                if (hasRadioSeed) {
                                    AstralSecondaryButton(
                                        text = if (isStartingRadio) "Memuat Radio" else "Putar Radio",
                                        icon = Icons.Rounded.Radio,
                                        enabled = !isStartingRadio,
                                        onClick = {
                                            val firstTrack = liveTracks.firstOrNull()
                                            val seedVideoId = detail.radioVideoId
                                                ?: firstTrack?.uri?.substringAfter(
                                                    "astral://ytmusic/track/",
                                                    missingDelimiterValue = "",
                                                )?.takeIf { it.isNotBlank() }
                                            viewModel.startYtRadio(
                                                videoId = seedVideoId,
                                                playlistId = detail.radioPlaylistId,
                                                sourceLabel = "RADIO ${detail.title.uppercase()}",
                                                fallbackTrack = firstTrack,
                                            )
                                        },
                                    )
                                }
                            }
                        }
                    }

                    if (!pageState.errorMessage.isNullOrBlank()) {
                        item(key = "yt_detail_inline_error") {
                            Text(
                                text = pageState.errorMessage,
                                style = AstralTypography.SubtitleMeta.copy(color = AstralColors.Error),
                                modifier = Modifier.padding(horizontal = AstralSpacing.ScreenHorizontal),
                            )
                        }
                    }

                    if (liveTracks.isNotEmpty()) {
                        item(key = "yt_detail_tracks_header") {
                            Text(
                                text = "DAFTAR LAGU",
                                style = AstralTypography.TechBadgeMono,
                                modifier = Modifier.padding(
                                    start = AstralSpacing.ScreenHorizontal,
                                    end = AstralSpacing.ScreenHorizontal,
                                    top = AstralSpacing.Sm,
                                    bottom = AstralSpacing.Xs,
                                ),
                            )
                        }
                        itemsIndexed(
                            items = liveTracks,
                            key = { index, track -> "yt_detail_track:${detail.browseId}:$index:${track.id}" },
                            contentType = { _, _ -> "track_row" },
                        ) { index, track ->
                            TrackRow(
                                track = track,
                                isActiveTrack = track.id == playbackState.currentTrack?.id,
                                onClick = {
                                    viewModel.playYtTracks(
                                        tracks = liveTracks,
                                        startIndex = index,
                                        sourceLabel = detail.title.uppercase(),
                                    )
                                },
                                onToggleFavorite = { viewModel.toggleFavorite(track) },
                                onMoreClick = { selectedTrackId = track.id },
                            )
                        }
                    }

                    if (!detail.continuationToken.isNullOrBlank()) {
                        item(key = "yt_detail_load_more") {
                            AstralSecondaryButton(
                                text = if (pageState.isLoadingMore) "Memuat Lagu..." else "Muat Lebih Banyak",
                                enabled = !pageState.isLoadingMore,
                                onClick = { viewModel.loadMoreYtBrowseTracks(browseId) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(
                                        horizontal = AstralSpacing.ScreenHorizontal,
                                        vertical = AstralSpacing.Sm,
                                    ),
                            )
                        }
                    }

                    detail.shelves.forEachIndexed { shelfIdx, shelf ->
                        if (shelf.items.isNotEmpty()) {
                            item(key = "yt_detail_shelf_${detail.browseId}_$shelfIdx") {
                                YtShelfSection(
                                    shelf = shelf,
                                    activeTrackId = playbackState.currentTrack?.id,
                                    onItemClick = { item ->
                                        handleYtShelfItemClick(
                                            item = item,
                                            shelfTracks = shelf.items.mapNotNull { InnerTubeParser.shelfItemToTrack(it) },
                                            shelfLabel = shelf.title.uppercase(),
                                            favoriteIds = favoriteIds,
                                            onPlayTracks = viewModel::playYtTracks,
                                            onStartRadio = viewModel::startYtRadio,
                                            onOpenBrowse = onOpenBrowse,
                                        )
                                    },
                                )
                            }
                        }
                    }

                    if (liveTracks.isEmpty() && detail.shelves.isEmpty()) {
                        item(key = "yt_detail_empty_body") {
                            AstralSurfaceCard(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = AstralSpacing.ScreenHorizontal),
                            ) {
                                Text(
                                    text = "Belum ada daftar lagu yang dapat ditampilkan pada halaman ini.",
                                    style = AstralTypography.SubtitleMeta,
                                )
                            }
                        }
                    }
                }

                val selectedTrack = remember(selectedTrackId, liveTracks) {
                    selectedTrackId?.let { id -> liveTracks.firstOrNull { it.id == id } }
                }
                if (selectedTrack != null) {
                    TrackDetailSheet(
                        track = selectedTrack,
                        playlists = emptyList(),
                        onDismiss = { selectedTrackId = null },
                        onPlayNow = {
                            val idx = liveTracks.indexOfFirst { it.id == selectedTrack.id }.coerceAtLeast(0)
                            viewModel.playYtTracks(liveTracks, idx, detail.title.uppercase())
                        },
                        onPlayNext = { viewModel.playNext(listOf(selectedTrack)) },
                        onAddToQueue = { viewModel.addToQueue(listOf(selectedTrack)) },
                        onToggleFavorite = { viewModel.toggleFavorite(selectedTrack) },
                        onAddToPlaylist = {},
                        onCreatePlaylistAndAdd = {},
                    )
                }
            }
        }
    }
}

@Composable
internal fun YtShelfSection(
    shelf: YtHomeShelf,
    activeTrackId: String?,
    onItemClick: (YtShelfItem) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = AstralSpacing.Md),
        verticalArrangement = Arrangement.spacedBy(AstralSpacing.Sm),
    ) {
        Column(modifier = Modifier.padding(horizontal = AstralSpacing.ScreenHorizontal)) {
            Text(
                text = shelf.title.uppercase(),
                style = AstralTypography.TechBadgeMono,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (shelf.subtitle.isNotBlank()) {
                Text(
                    text = shelf.subtitle,
                    style = AstralTypography.SubtitleMeta,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = AstralSpacing.ScreenHorizontal),
            horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Md),
        ) {
            itemsIndexed(
                items = shelf.items,
                key = { idx, item -> "yt_shelf:${shelf.title}:$idx:${item.id}" },
            ) { _, item ->
                YtShelfMediaCard(
                    item = item,
                    isActive = !item.videoId.isNullOrBlank() && "ytm:${item.videoId}" == activeTrackId,
                    onClick = { onItemClick(item) },
                )
            }
        }
    }
}

@Composable
internal fun YtShelfMediaCard(
    item: YtShelfItem,
    isActive: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(AstralShapeTokens.SurfaceCorner)
    val borderColor = if (isActive) MaterialTheme.colorScheme.primary else AstralColors.BorderSubtle
    Surface(
        modifier = modifier
            .width(136.dp)
            .clip(shape)
            .clickable(onClick = onClick),
        color = AstralColors.Surface1,
        shape = shape,
        border = BorderStroke(AstralShapeTokens.HairlineStroke, borderColor),
    ) {
        Column(
            modifier = Modifier.padding(AstralSpacing.Sm),
            verticalArrangement = Arrangement.spacedBy(AstralSpacing.Xs),
        ) {
            TrackArtworkThumbnail(
                artworkUri = item.artworkUrl,
                contentDescription = item.title,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(120.dp),
            )
            Text(
                text = item.title,
                style = AstralTypography.TrackTitleList.copy(
                    color = if (isActive) MaterialTheme.colorScheme.primary else AstralColors.TextPrimary,
                ),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val meta = item.subtitle.ifBlank { browseKindLabel(item.kind) }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Xs),
            ) {
                if (item.kind == YtBrowseKind.ARTIST || item.kind == YtBrowseKind.ALBUM) {
                    Icon(
                        imageVector = if (item.kind == YtBrowseKind.ARTIST) {
                            Icons.Rounded.Person
                        } else {
                            Icons.Rounded.Album
                        },
                        contentDescription = null,
                        tint = AstralColors.TextSecondary,
                        modifier = Modifier.size(12.dp),
                    )
                }
                Text(
                    text = meta,
                    style = AstralTypography.SubtitleMeta,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

internal fun handleYtShelfItemClick(
    item: YtShelfItem,
    shelfTracks: List<Track>,
    shelfLabel: String,
    favoriteIds: Set<String>,
    onPlayTracks: (List<Track>, Int, String) -> Unit,
    onStartRadio: (String?, String?, String, Track?) -> Unit,
    onOpenBrowse: (String) -> Unit,
) {
    when {
        item.kind in setOf(YtBrowseKind.ALBUM, YtBrowseKind.ARTIST, YtBrowseKind.PLAYLIST) &&
            !item.browseId.isNullOrBlank() -> {
            onOpenBrowse(item.browseId)
        }
        item.kind == YtBrowseKind.RADIO || (!item.playlistId.isNullOrBlank() && item.videoId.isNullOrBlank()) -> {
            val fallback = InnerTubeParser.shelfItemToTrack(item)
                ?.let { it.copy(isFavorite = it.id in favoriteIds) }
            onStartRadio(
                item.videoId,
                item.playlistId,
                item.title.uppercase(),
                fallback,
            )
        }
        !item.videoId.isNullOrBlank() -> {
            val targetId = "ytm:${item.videoId}"
            val enriched = shelfTracks.map { it.copy(isFavorite = it.id in favoriteIds) }
            val startIdx = enriched.indexOfFirst { it.id == targetId }
            if (startIdx >= 0) {
                onPlayTracks(enriched, startIdx, shelfLabel)
            } else {
                val single = InnerTubeParser.shelfItemToTrack(item)
                    ?.let { it.copy(isFavorite = it.id in favoriteIds) }
                if (single != null) {
                    onPlayTracks(listOf(single), 0, shelfLabel)
                }
            }
        }
        !item.browseId.isNullOrBlank() -> {
            onOpenBrowse(item.browseId)
        }
    }
}

private fun browseKindLabel(kind: YtBrowseKind): String = when (kind) {
    YtBrowseKind.ALBUM -> "ALBUM YOUTUBE MUSIC"
    YtBrowseKind.ARTIST -> "ARTIS YOUTUBE MUSIC"
    YtBrowseKind.PLAYLIST -> "PLAYLIST YOUTUBE MUSIC"
    YtBrowseKind.RADIO -> "RADIO YOUTUBE MUSIC"
    YtBrowseKind.TRACK -> "LAGU YOUTUBE MUSIC"
    YtBrowseKind.OTHER -> "YOUTUBE MUSIC"
}
