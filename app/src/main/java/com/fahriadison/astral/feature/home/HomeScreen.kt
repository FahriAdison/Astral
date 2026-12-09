package com.fahriadison.astral.feature.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fahriadison.astral.core.designsystem.AstralColors
import com.fahriadison.astral.core.designsystem.AstralEmptyState
import com.fahriadison.astral.core.designsystem.AstralErrorState
import com.fahriadison.astral.core.designsystem.AstralIconButton
import com.fahriadison.astral.core.designsystem.AstralLoadingState
import com.fahriadison.astral.core.designsystem.AstralPermissionState
import com.fahriadison.astral.core.designsystem.AstralShapeTokens
import com.fahriadison.astral.core.designsystem.AstralGlassTokens
import com.fahriadison.astral.core.designsystem.AstralSpacing
import com.fahriadison.astral.core.designsystem.AstralSurfaceCard
import com.fahriadison.astral.core.designsystem.AstralTypography
import com.fahriadison.astral.core.designsystem.LocalAstralBottomBarPadding
import com.fahriadison.astral.core.designsystem.LocalAstralVisualStyle
import com.fahriadison.astral.core.model.AlbumSummary
import com.fahriadison.astral.core.model.AstralVisualStyle
import com.fahriadison.astral.core.model.PlaybackState
import com.fahriadison.astral.core.model.Track
import com.fahriadison.astral.core.source.InnerTubeParser
import com.fahriadison.astral.feature.library.AstralUiState
import com.fahriadison.astral.feature.library.AstralViewModel
import com.fahriadison.astral.feature.library.TrackArtworkThumbnail
import com.fahriadison.astral.feature.library.TrackDetailSheet
import com.fahriadison.astral.feature.library.TrackRow
import com.fahriadison.astral.feature.library.YtShelfSection
import com.fahriadison.astral.feature.library.handleYtShelfItemClick

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    uiState: AstralUiState,
    playbackState: PlaybackState,
    viewModel: AstralViewModel,
    onRequestPermission: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onOpenSettingsScreen: () -> Unit,
    onOpenNowPlaying: () -> Unit,
    onOpenFavorites: () -> Unit,
    onOpenAlbum: (String) -> Unit,
    modifier: Modifier = Modifier,
    totalListenedMinutes: Long = 0L,
    onOpenYouTubeMusic: (() -> Unit)? = null,
    onOpenYtBrowse: (String) -> Unit = {},
    onOpenHistory: () -> Unit = {},
) {
    var selectedTrackId by rememberSaveable { mutableStateOf<String?>(null) }
    val ytHomeFeed by viewModel.ytHomeFeed.collectAsStateWithLifecycle()
    val favoriteIds = remember(uiState.favoriteTracks) { uiState.favoriteTracks.map { it.id }.toSet() }
    val localFavoriteCount = remember(uiState.favoriteTracks) {
        uiState.favoriteTracks.count { !it.isOnline }
    }
    val onlineHomeShelves = remember(ytHomeFeed.shelves, ytHomeFeed.newReleaseShelves) {
        ytHomeFeed.shelves + ytHomeFeed.newReleaseShelves
    }
    val hasHomeContent = uiState.allTracks.isNotEmpty() ||
        uiState.quickPicks.isNotEmpty() ||
        uiState.forgottenFavorites.isNotEmpty() ||
        (uiState.preferences.ytMusicEnabled && (uiState.trendingTracks.isNotEmpty() || onlineHomeShelves.isNotEmpty()))

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = AstralSpacing.ScreenHorizontal,
                    end = AstralSpacing.Xs,
                    top = AstralSpacing.Md,
                    bottom = AstralSpacing.Xs,
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Astral",
                    style = AstralTypography.DisplayTitle,
                )
                if (uiState.hasAudioPermission) {
                    Text(
                        text = "${uiState.allTracks.size} LAGU · ${uiState.albums.size} ALBUM",
                        style = AstralTypography.TechBadgeMono,
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                AstralIconButton(
                    icon = Icons.Rounded.History,
                    contentDescription = "Riwayat putar",
                    onClick = onOpenHistory,
                )
                if (uiState.hasAudioPermission || uiState.preferences.ytMusicEnabled) {
                    AstralIconButton(
                        icon = Icons.Rounded.Refresh,
                        contentDescription = "Muat ulang beranda",
                        enabled = !uiState.isScanning && !uiState.isHomeRefreshing,
                        onClick = { viewModel.refreshHomeDiscovery(forceRefresh = true) },
                    )
                }
                AstralIconButton(
                    icon = Icons.Rounded.Settings,
                    contentDescription = "Buka Pengaturan",
                    onClick = onOpenSettingsScreen,
                )
            }
        }

        if (uiState.isScanning && uiState.allTracks.isNotEmpty()) {
            LinearProgressIndicator(
                color = MaterialTheme.colorScheme.primary,
                trackColor = AstralColors.ScrubberInactive,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp),
            )
        }

        PullToRefreshBox(
            isRefreshing = uiState.isHomeRefreshing,
            onRefresh = { viewModel.refreshHomeDiscovery(forceRefresh = true) },
            modifier = Modifier.fillMaxSize(),
        ) {
            when {
                !uiState.hasAudioPermission && !hasHomeContent -> {
                    AstralPermissionState(
                        permanentlyDenied = uiState.isAudioPermissionPermanentlyDenied,
                        onGrantPermission = onRequestPermission,
                        onOpenSettings = onOpenAppSettings,
                        secondaryActionLabel = if (uiState.preferences.ytMusicEnabled && onOpenYouTubeMusic != null) {
                            "Jelajahi YouTube Music"
                        } else {
                            null
                        },
                        onSecondaryAction = onOpenYouTubeMusic,
                    )
                }
                uiState.isScanning && !hasHomeContent -> {
                    AstralLoadingState(
                        title = "Memindai pustaka lokal",
                        detail = "Membangun indeks lagu, album, artis, dan folder.",
                    )
                }
                uiState.scanError != null && !hasHomeContent -> {
                    AstralErrorState(
                        title = "Pemindaian gagal",
                        message = uiState.scanError,
                        retryLabel = "Coba Lagi",
                        onRetry = { viewModel.refreshHomeDiscovery(forceRefresh = true) },
                    )
                }
                !hasHomeContent -> {
                    AstralEmptyState(
                        title = "Pustaka lokal masih kosong",
                        reason = "Belum ditemukan file audio berdurasi >= ${uiState.preferences.minDurationSeconds} detik.",
                        actionLabel = if (uiState.preferences.ytMusicEnabled && onOpenYouTubeMusic != null) {
                            "Jelajahi YouTube Music"
                        } else {
                            "Pindai Ulang"
                        },
                        onAction = {
                            if (uiState.preferences.ytMusicEnabled && onOpenYouTubeMusic != null) {
                                onOpenYouTubeMusic()
                            } else {
                                viewModel.rescanLibrary()
                            }
                        },
                        secondaryActionLabel = if (uiState.preferences.ytMusicEnabled && onOpenYouTubeMusic != null) {
                            "Pindai Ulang Lokal"
                        } else {
                            "Buka Pengaturan"
                        },
                        onSecondaryAction = {
                            if (uiState.preferences.ytMusicEnabled && onOpenYouTubeMusic != null) {
                                viewModel.rescanLibrary()
                            } else {
                                onOpenSettingsScreen()
                            }
                        },
                        icon = Icons.Rounded.LibraryMusic,
                    )
                }
                else -> {
                    val activeTrackId = playbackState.currentTrack?.id

                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            top = AstralSpacing.Sm,
                            bottom = AstralSpacing.Xxl + LocalAstralBottomBarPadding.current,
                        ),
                    ) {
                        playbackState.currentTrack?.let { currentTrack ->
                            item(key = "continue_listening") {
                                ContinueListeningCard(
                                    track = currentTrack,
                                    playbackState = playbackState,
                                    onCardClick = onOpenNowPlaying,
                                    onTogglePlayPause = { viewModel.togglePlayPause() },
                                )
                                Spacer(modifier = Modifier.height(AstralSpacing.Lg))
                            }
                        }

                        item(key = "quick_access") {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = AstralSpacing.ScreenHorizontal),
                                horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Sm),
                            ) {
                                item(key = "shuffle_all") {
                                    QuickAccessChip(
                                        label = "Shuffle All",
                                        icon = Icons.Rounded.Shuffle,
                                        onClick = { viewModel.shufflePlayAll() },
                                    )
                                }
                                item(key = "favorites") {
                                    QuickAccessChip(
                                        label = "Favorites ($localFavoriteCount)",
                                        icon = Icons.Rounded.Favorite,
                                        onClick = onOpenFavorites,
                                    )
                                }
                                if (uiState.mostPlayed.isNotEmpty()) {
                                    item(key = "most_played") {
                                        QuickAccessChip(
                                            label = "Most Played (${uiState.mostPlayed.size})",
                                            icon = Icons.AutoMirrored.Rounded.TrendingUp,
                                            onClick = {
                                                viewModel.playTracks(uiState.mostPlayed, 0, "MOST PLAYED")
                                            },
                                        )
                                    }
                                }
                            }
                        }

                        item(key = "listening_stat_strip") {
                            Spacer(modifier = Modifier.height(AstralSpacing.Md))
                            ListeningMinutesStatCard(
                                minutesListened = totalListenedMinutes,
                                trackCount = uiState.allTracks.size,
                                favoriteCount = localFavoriteCount,
                                modifier = Modifier.padding(horizontal = AstralSpacing.ScreenHorizontal),
                            )
                        }

                        if (uiState.preferences.ytMusicEnabled && onlineHomeShelves.isNotEmpty()) {
                            onlineHomeShelves.forEachIndexed { shelfIdx, shelf ->
                                val shelfTracks = shelf.items.mapNotNull { item ->
                                    InnerTubeParser.shelfItemToTrack(item)
                                        ?.let { track -> track.copy(isFavorite = track.id in favoriteIds) }
                                }
                                if (shelf.isListLayout && shelfTracks.isNotEmpty()) {
                                    item(key = "home_yt_list_hdr_$shelfIdx") {
                                        HomeSectionHeader(title = shelf.title)
                                    }
                                    val visibleTracks = shelfTracks.take(6)
                                    itemsIndexed(
                                        items = visibleTracks,
                                        key = { rowIdx, track -> "home_yt_row_${shelfIdx}_${rowIdx}_${track.id}" },
                                    ) { rowIdx, track ->
                                        TrackRow(
                                            track = track,
                                            isActiveTrack = track.id == activeTrackId,
                                            onClick = {
                                                viewModel.playYtWithRadio(shelfTracks, rowIdx, shelf.title.uppercase())
                                            },
                                            onToggleFavorite = { viewModel.toggleFavorite(track) },
                                            onMoreClick = { selectedTrackId = track.id },
                                        )
                                    }
                                } else if (shelf.items.isNotEmpty()) {
                                    item(key = "home_yt_shelf_$shelfIdx") {
                                        YtShelfSection(
                                            shelf = shelf,
                                            activeTrackId = activeTrackId,
                                            onItemClick = { item ->
                                                handleYtShelfItemClick(
                                                    item = item,
                                                    shelfTracks = shelfTracks,
                                                    shelfLabel = shelf.title.uppercase(),
                                                    favoriteIds = favoriteIds,
                                                    onPlayTracks = viewModel::playYtWithRadio,
                                                    onStartRadio = viewModel::startYtRadio,
                                                    onOpenBrowse = onOpenYtBrowse,
                                                )
                                            },
                                        )
                                    }
                                }
                            }
                        }

                        if (uiState.quickPicks.isNotEmpty()) {
                            item(key = "quick_picks_header") {
                                HomeSectionHeader(title = "Quick Picks")
                            }
                            item(key = "quick_picks_grid") {
                                val rowCount = when {
                                    uiState.quickPicks.size >= 12 -> 4
                                    uiState.quickPicks.size >= 6 -> 3
                                    uiState.quickPicks.size >= 2 -> 2
                                    else -> 1
                                }
                                val gridHeight = (rowCount * 62 + (rowCount - 1) * 8).dp
                                LazyHorizontalGrid(
                                    rows = GridCells.Fixed(rowCount),
                                    contentPadding = PaddingValues(horizontal = AstralSpacing.ScreenHorizontal),
                                    horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Md),
                                    verticalArrangement = Arrangement.spacedBy(AstralSpacing.Sm),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(gridHeight),
                                ) {
                                    gridItemsIndexed(
                                        items = uiState.quickPicks,
                                        key = { index, track -> "quick_pick:${index}:${track.id}" },
                                    ) { index, track ->
                                        QuickPickGridCard(
                                            track = track,
                                            isActive = track.id == activeTrackId,
                                            onClick = {
                                                viewModel.playHomeDiscoveryTrack(
                                                    uiState.quickPicks,
                                                    index,
                                                    "QUICK PICKS",
                                                )
                                            },
                                            onLongClick = { selectedTrackId = track.id },
                                        )
                                    }
                                }
                            }
                        }

                        if (uiState.forgottenFavorites.isNotEmpty()) {
                            item(key = "forgotten_favorites_header") {
                                HomeSectionHeader(title = "Favorit yang Terlupakan")
                            }
                            item(key = "forgotten_favorites_row") {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = AstralSpacing.ScreenHorizontal),
                                    horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Md),
                                ) {
                                    itemsIndexed(
                                        items = uiState.forgottenFavorites,
                                        key = { _, track -> "forgotten_fav:${track.id}" },
                                    ) { index, track ->
                                        SquareTrackTile(
                                            track = track,
                                            onClick = {
                                                viewModel.playHomeDiscoveryTrack(
                                                    uiState.forgottenFavorites,
                                                    index,
                                                    "FAVORIT TERLUPAKAN",
                                                )
                                            },
                                            onLongClick = { selectedTrackId = track.id },
                                        )
                                    }
                                }
                            }
                        }

                        if (uiState.preferences.ytMusicEnabled && uiState.trendingTracks.isNotEmpty()) {
                            item(key = "trending_header") {
                                HomeSectionHeader(title = "Trending untuk kamu")
                            }
                            item(key = "trending_row") {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = AstralSpacing.ScreenHorizontal),
                                    horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Md),
                                ) {
                                    itemsIndexed(
                                        items = uiState.trendingTracks,
                                        key = { index, track -> "trending:${index}:${track.id}" },
                                    ) { index, track ->
                                        SquareTrackTile(
                                            track = track,
                                            onClick = {
                                                viewModel.playHomeDiscoveryTrack(
                                                    uiState.trendingTracks,
                                                    index,
                                                    "TRENDING YOUTUBE MUSIC",
                                                )
                                            },
                                            onLongClick = { selectedTrackId = track.id },
                                        )
                                    }
                                }
                            }
                        }

                        if (uiState.recentlyPlayed.isNotEmpty()) {
                            item(key = "recently_played_header") {
                                HomeSectionHeader(title = "Recently Played")
                            }
                            item(key = "recently_played_row") {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = AstralSpacing.ScreenHorizontal),
                                    horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Md),
                                ) {
                                    itemsIndexed(
                                        items = uiState.recentlyPlayed,
                                        key = { _, track -> "recent:${track.id}" },
                                    ) { index, track ->
                                        SquareTrackTile(
                                            track = track,
                                            onClick = {
                                                viewModel.playTracks(
                                                    uiState.recentlyPlayed,
                                                    index,
                                                    "RECENTLY PLAYED",
                                                )
                                            },
                                            onLongClick = { selectedTrackId = track.id },
                                        )
                                    }
                                }
                            }
                        }

                        if (uiState.recentlyAddedAlbums.isNotEmpty()) {
                            item(key = "recently_added_header") {
                                HomeSectionHeader(title = "Recently Added")
                            }
                            item(key = "recently_added_albums") {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = AstralSpacing.ScreenHorizontal),
                                    horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Md),
                                ) {
                                    items(
                                        items = uiState.recentlyAddedAlbums,
                                        key = { "recent_album:${it.albumId}" },
                                    ) { album ->
                                        SquareAlbumTile(
                                            album = album,
                                            onClick = { onOpenAlbum(album.albumId) },
                                        )
                                    }
                                }
                            }
                        }

                        val highlightTracks = if (uiState.mostPlayed.isNotEmpty()) {
                            uiState.mostPlayed.take(6)
                        } else {
                            uiState.newestTracks
                        }
                        val highlightLabel = if (uiState.mostPlayed.isNotEmpty()) {
                            "Most Played"
                        } else {
                            "Newest Tracks"
                        }
                        val highlightSource = if (uiState.mostPlayed.isNotEmpty()) {
                            "MOST PLAYED"
                        } else {
                            "RECENTLY ADDED"
                        }

                        if (highlightTracks.isNotEmpty()) {
                            item(key = "highlight_header") {
                                HomeSectionHeader(title = highlightLabel)
                            }
                            itemsIndexed(
                                items = highlightTracks,
                                key = { _, track -> "home_track:${track.id}" },
                            ) { index, track ->
                                if (index > 0) {
                                    Spacer(modifier = Modifier.height(AstralSpacing.ListItemGap))
                                }
                                TrackRow(
                                    track = track,
                                    isActiveTrack = track.id == activeTrackId,
                                    showTelemetryPill = index == 0 && uiState.mostPlayed.isNotEmpty(),
                                    onClick = {
                                        viewModel.playTracks(highlightTracks, index, highlightSource)
                                    },
                                    onToggleFavorite = { viewModel.toggleFavorite(track) },
                                    onMoreClick = { selectedTrackId = track.id },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    val selectedTrack = remember(
        selectedTrackId,
        uiState.allTracks,
        uiState.favoriteTracks,
        uiState.recentlyPlayed,
        uiState.quickPicks,
        uiState.forgottenFavorites,
        uiState.trendingTracks,
        onlineHomeShelves,
        favoriteIds,
    ) {
        selectedTrackId?.let { id ->
            val found = uiState.quickPicks.find { it.id == id }
                ?: uiState.trendingTracks.find { it.id == id }
                ?: uiState.forgottenFavorites.find { it.id == id }
                ?: onlineHomeShelves.asSequence()
                    .flatMap { it.items.asSequence() }
                    .mapNotNull { InnerTubeParser.shelfItemToTrack(it) }
                    .firstOrNull { it.id == id }
                ?: uiState.allTracks.find { it.id == id }
                ?: uiState.favoriteTracks.find { it.id == id }
                ?: uiState.recentlyPlayed.find { it.id == id }
            found?.copy(isFavorite = found.id in favoriteIds || found.isFavorite)
        }
    }
    if (selectedTrack != null) {
        val list = if (selectedTrack.isYouTubeMusic || selectedTrack.isOnline) {
            when {
                uiState.quickPicks.any { it.id == selectedTrack.id } -> uiState.quickPicks
                uiState.trendingTracks.any { it.id == selectedTrack.id } -> uiState.trendingTracks
                uiState.forgottenFavorites.any { it.id == selectedTrack.id } -> uiState.forgottenFavorites
                else -> uiState.favoriteTracks.filter { it.isOnline }.ifEmpty { listOf(selectedTrack) }
            }
        } else {
            uiState.allTracks.ifEmpty { listOf(selectedTrack) }
        }
        val selectedIndex = list.indexOfFirst { it.id == selectedTrack.id }.coerceAtLeast(0)
        TrackDetailSheet(
            track = selectedTrack,
            playlists = if (selectedTrack.isOnline) emptyList() else uiState.playlists,
            onDismiss = { selectedTrackId = null },
            onPlayNow = {
                viewModel.playHomeDiscoveryTrack(
                    list,
                    selectedIndex,
                    if (selectedTrack.isOnline) "DISCOVERY" else "LIBRARY",
                )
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
private fun ContinueListeningCard(
    track: Track,
    playbackState: PlaybackState,
    onCardClick: () -> Unit,
    onTogglePlayPause: () -> Unit,
) {
    AstralSurfaceCard(
        emphasized = true,
        onClick = onCardClick,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = AstralSpacing.ScreenHorizontal),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TrackArtworkThumbnail(
                artworkUri = track.artworkUri,
                contentDescription = "${track.album} cover art",
                modifier = Modifier.size(56.dp),
            )
            Spacer(modifier = Modifier.width(AstralSpacing.Md))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = if (playbackState.isPlaying) "NOW PLAYING" else "CONTINUE LISTENING",
                    style = AstralTypography.TechBadgeMono.copy(color = MaterialTheme.colorScheme.primary),
                )
                Text(
                    text = track.title,
                    style = AstralTypography.TrackTitleList,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${track.artist} · ${track.formattedDuration()}",
                    style = AstralTypography.SubtitleMeta,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            AstralIconButton(
                icon = if (playbackState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = if (playbackState.isPlaying) "Pause" else "Lanjutkan putar",
                tint = MaterialTheme.colorScheme.primary,
                onClick = onTogglePlayPause,
            )
        }
    }
}

@Composable
private fun ListeningMinutesStatCard(
    minutesListened: Long,
    trackCount: Int,
    favoriteCount: Int,
    modifier: Modifier = Modifier,
) {
    AstralSurfaceCard(
        modifier = modifier.fillMaxWidth(),
        emphasized = false,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Sm),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Schedule,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Column {
                    Text(
                        text = "$minutesListened Menit Didengarkan",
                        style = AstralTypography.TrackTitleList,
                    )
                    Text(
                        text = "$trackCount LAGU · $favoriteCount FAVORIT",
                        style = AstralTypography.TechBadgeMono,
                    )
                }
            }
        }
    }
}

@Composable
private fun QuickAccessChip(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
) {
    val isLiquid = LocalAstralVisualStyle.current == AstralVisualStyle.LIQUID_GLASS
    val shape = RoundedCornerShape(AstralShapeTokens.ChipPillCorner)
    Surface(
        modifier = Modifier
            .defaultMinSize(minHeight = AstralSpacing.MinTouchTarget)
            .clip(shape)
            .clickable(role = Role.Button, onClick = onClick),
        color = if (isLiquid) AstralGlassTokens.CapsuleTint else AstralColors.Surface1,
        shape = shape,
        border = BorderStroke(
            AstralShapeTokens.HairlineStroke,
            if (isLiquid) AstralGlassTokens.SpecularMid else AstralColors.BorderSubtle,
        ),
    ) {
        Row(
            modifier = Modifier.padding(
                horizontal = AstralSpacing.Lg,
                vertical = AstralSpacing.Sm,
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Sm),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = label,
                style = AstralTypography.TrackTitleList,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun HomeSectionHeader(title: String) {
    Text(
        text = title,
        style = AstralTypography.TrackTitleLarge,
        modifier = Modifier.padding(
            start = AstralSpacing.ScreenHorizontal,
            end = AstralSpacing.ScreenHorizontal,
            top = AstralSpacing.SectionTop,
            bottom = AstralSpacing.SectionContentGap,
        ),
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun QuickPickGridCard(
    track: Track,
    isActive: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    Row(
        modifier = Modifier
            .width(248.dp)
            .height(62.dp)
            .clip(RoundedCornerShape(AstralShapeTokens.ArtworkCorner))
            .combinedClickable(
                onClick = onClick,
                onLongClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onLongClick()
                },
            )
            .padding(end = AstralSpacing.Xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TrackArtworkThumbnail(
            artworkUri = track.artworkUri,
            contentDescription = "${track.album} cover art",
            modifier = Modifier.size(50.dp),
        )
        Spacer(modifier = Modifier.width(AstralSpacing.Sm))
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
            Text(
                text = if (track.isVideo) "${track.artist} · Video" else track.artist,
                style = AstralTypography.SubtitleMeta,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SquareTrackTile(
    track: Track,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
) {
    val haptic = LocalHapticFeedback.current
    Column(
        modifier = Modifier
            .width(136.dp)
            .clip(RoundedCornerShape(AstralShapeTokens.ArtworkCorner))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick?.let { callback ->
                    {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        callback()
                    }
                },
            ),
    ) {
        TrackArtworkThumbnail(
            artworkUri = track.artworkUri,
            contentDescription = "${track.album} cover art",
            modifier = Modifier.size(136.dp),
        )
        Spacer(modifier = Modifier.height(AstralSpacing.Sm))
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

@Composable
private fun SquareAlbumTile(
    album: AlbumSummary,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .width(148.dp)
            .clip(RoundedCornerShape(AstralShapeTokens.ArtworkCorner))
            .clickable(onClick = onClick),
    ) {
        TrackArtworkThumbnail(
            artworkUri = album.artworkUri,
            contentDescription = "${album.name} album art",
            modifier = Modifier.size(148.dp),
        )
        Spacer(modifier = Modifier.height(AstralSpacing.Sm))
        Text(
            text = album.name,
            style = AstralTypography.TrackTitleList,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = album.artist,
            style = AstralTypography.SubtitleMeta,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
