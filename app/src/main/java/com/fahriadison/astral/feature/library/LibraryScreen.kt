package com.fahriadison.astral.feature.library

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fahriadison.astral.core.designsystem.AstralColors
import com.fahriadison.astral.core.designsystem.AstralEmptyState
import com.fahriadison.astral.core.designsystem.AstralErrorState
import com.fahriadison.astral.core.designsystem.AstralFilterChip
import com.fahriadison.astral.core.designsystem.AstralGlassTokens
import com.fahriadison.astral.core.designsystem.AstralIconButton
import com.fahriadison.astral.core.designsystem.AstralLoadingState
import com.fahriadison.astral.core.designsystem.AstralPermissionState
import com.fahriadison.astral.core.designsystem.AstralShapeTokens
import com.fahriadison.astral.core.designsystem.AstralSpacing
import com.fahriadison.astral.core.designsystem.AstralTypography
import com.fahriadison.astral.core.designsystem.LocalAstralBottomBarPadding
import com.fahriadison.astral.core.designsystem.LocalAstralVisualStyle
import com.fahriadison.astral.core.designsystem.astralSpecularRimBrush
import com.fahriadison.astral.core.designsystem.astralTopSheenBrush
import com.fahriadison.astral.core.model.AlbumSortOrder
import com.fahriadison.astral.core.model.AlbumSummary
import com.fahriadison.astral.core.model.ArtistSortOrder
import com.fahriadison.astral.core.model.ArtistSummary
import com.fahriadison.astral.core.model.AstralVisualStyle
import com.fahriadison.astral.core.model.LibrarySourceMode
import com.fahriadison.astral.core.model.LibraryTab
import com.fahriadison.astral.core.model.OnlineBrowseSource
import com.fahriadison.astral.core.model.ScanSummary
import com.fahriadison.astral.core.model.Track
import com.fahriadison.astral.core.model.TrackSortOrder
import com.fahriadison.astral.feature.playlists.PlaylistsScreen
import kotlinx.coroutines.delay

private val OnlineLibraryTabs = listOf(
    LibraryTab.TRACKS,
    LibraryTab.ALBUMS,
    LibraryTab.ARTISTS,
)

@Composable
fun LibraryScreen(
    uiState: AstralUiState,
    viewModel: AstralViewModel,
    onRequestPermission: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onOpenSettingsTab: () -> Unit,
    onOpenAlbum: (String) -> Unit,
    onOpenArtist: (String) -> Unit,
    modifier: Modifier = Modifier,
    activeTrackId: String? = null,
    openFavoritesSignal: Int = 0,
    onFavoritesSignalConsumed: () -> Unit = {},
    onOpenYtBrowse: (String) -> Unit = {},
) {
    var selectedTrackId by rememberSaveable { mutableStateOf<String?>(null) }
    var inspectedYtTrack by remember { mutableStateOf<Track?>(null) }
    val onlineServers by viewModel.onlineServers.collectAsStateWithLifecycle()
    val isSyncingOnline by viewModel.isSyncingOnline.collectAsStateWithLifecycle()
    val onlineSyncError by viewModel.onlineSyncError.collectAsStateWithLifecycle()
    val onlineBrowseSource by viewModel.onlineBrowseSource.collectAsStateWithLifecycle()
    val ytHomeFeed by viewModel.ytHomeFeed.collectAsStateWithLifecycle()
    val isStartingYtRadio by viewModel.isStartingRadio.collectAsStateWithLifecycle()
    val ytActionError by viewModel.ytActionError.collectAsStateWithLifecycle()
    val favoriteIds = remember(uiState.favoriteTracks) { uiState.favoriteTracks.map { it.id }.toSet() }
    val isOnlineMode = uiState.librarySourceMode == LibrarySourceMode.ONLINE
    val isYtBrowse = isOnlineMode && onlineBrowseSource == OnlineBrowseSource.YOUTUBE_MUSIC
    val enabledServerCount = remember(onlineServers) { onlineServers.count { it.config.enabled } }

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
                    text = "Library",
                    style = AstralTypography.DisplayTitle,
                    maxLines = 1,
                )
                if (isYtBrowse) {
                    val subtitle = when {
                        !uiState.preferences.ytMusicEnabled -> "YOUTUBE MUSIC NONAKTIF"
                        ytHomeFeed.isLoading -> "MEMUAT BERANDA YOUTUBE MUSIC"
                        else -> "YOUTUBE MUSIC TERINTEGRASI"
                    }
                    Text(
                        text = subtitle,
                        style = AstralTypography.TechBadgeMono,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                } else if (isOnlineMode) {
                    val subtitle = if (isSyncingOnline) {
                        "MENYINKRONKAN KATALOG ONLINE"
                    } else {
                        "${uiState.allOnlineTracks.size} LAGU · ${uiState.onlineAlbums.size} ALBUM · $enabledServerCount SERVER"
                    }
                    Text(
                        text = subtitle,
                        style = AstralTypography.TechBadgeMono,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                } else if (uiState.hasAudioPermission) {
                    val subtitle = if (uiState.isScanning) {
                        "MEMINDAI PUSTAKA LOKAL"
                    } else {
                        "${uiState.allTracks.size} LAGU · ${uiState.albums.size} ALBUM · ${uiState.artists.size} ARTIS"
                    }
                    Text(
                        text = subtitle,
                        style = AstralTypography.TechBadgeMono,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (isOnlineMode) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AstralIconButton(
                        icon = Icons.Rounded.Dns,
                        contentDescription = "Kelola sumber online",
                        onClick = onOpenSettingsTab,
                    )
                    if (isYtBrowse) {
                        AstralIconButton(
                            icon = Icons.Rounded.Refresh,
                            contentDescription = "Muat ulang YouTube Music",
                            enabled = uiState.preferences.ytMusicEnabled && !ytHomeFeed.isLoading,
                            onClick = { viewModel.refreshYtMusicHome() },
                        )
                    } else {
                        AstralIconButton(
                            icon = Icons.Rounded.Refresh,
                            contentDescription = "Sinkronkan server online",
                            enabled = !isSyncingOnline && enabledServerCount > 0,
                            onClick = { viewModel.syncOnlineServers() },
                        )
                    }
                }
            } else if (uiState.hasAudioPermission) {
                AstralIconButton(
                    icon = Icons.Rounded.Refresh,
                    contentDescription = "Pindai ulang pustaka",
                    enabled = !uiState.isScanning,
                    onClick = { viewModel.rescanLibrary() },
                )
            }
        }

        LibrarySourceModeBar(
            selectedMode = uiState.librarySourceMode,
            onSelectMode = { viewModel.selectLibrarySourceMode(it) },
        )

        if (isOnlineMode) {
            OnlineLibraryPane(
                onlineTracks = uiState.allOnlineTracks,
                servers = onlineServers,
                isSyncing = isSyncingOnline,
                syncError = onlineSyncError,
                onSyncServers = { viewModel.syncOnlineServers() },
                onOpenServerSettings = onOpenSettingsTab,
                selectedBrowseSource = onlineBrowseSource,
                onSelectBrowseSource = viewModel::selectOnlineBrowseSource,
                ytMusicEnabled = uiState.preferences.ytMusicEnabled,
                ytHomeFeed = ytHomeFeed,
                activeTrackId = activeTrackId,
                favoriteTrackIds = favoriteIds,
                isStartingRadio = isStartingYtRadio,
                ytActionError = ytActionError,
                onRefreshYtHome = viewModel::refreshYtMusicHome,
                onClearYtActionError = viewModel::clearYtActionError,
                onPlayYtTracks = viewModel::playYtTracks,
                onStartYtRadio = viewModel::startYtRadio,
                onOpenYtBrowse = onOpenYtBrowse,
                onToggleFavorite = viewModel::toggleFavorite,
                onInspectTrack = { inspectedYtTrack = it },
            ) {
                val onlineTab = if (uiState.selectedLibraryTab == LibraryTab.PLAYLISTS) {
                    LibraryTab.TRACKS
                } else {
                    uiState.selectedLibraryTab
                }
                LibrarySegmentedTabs(
                    tabs = OnlineLibraryTabs,
                    selectedTab = onlineTab,
                    onSelectTab = { viewModel.selectLibraryTab(it) },
                )
                when (onlineTab) {
                    LibraryTab.TRACKS -> {
                        TracksTabContent(
                            tracks = uiState.onlineTracks,
                            searchQuery = uiState.searchQuery,
                            sortOrder = uiState.sortOrder,
                            activeTrackId = activeTrackId,
                            sourceLabel = "ONLINE",
                            emptyTitle = "Belum ada lagu online",
                            emptyReason = "Sinkronkan server online untuk mengisi katalog lagu.",
                            retryLabel = "Sinkronkan",
                            onSearchQueryChange = viewModel::updateSearchQuery,
                            onSortOrderChange = viewModel::updateSortOrder,
                            onPlayTracks = { list, idx -> viewModel.playTracks(list, idx, "ONLINE") },
                            onToggleFavorite = viewModel::toggleFavorite,
                            onRetry = viewModel::syncOnlineServers,
                            onOpenSettingsTab = onOpenSettingsTab,
                            onInspectTrack = { selectedTrackId = it },
                        )
                    }
                    LibraryTab.ALBUMS -> {
                        AlbumsTabContent(
                            albums = uiState.onlineAlbums,
                            sortOrder = uiState.albumSortOrder,
                            emptyReason = "Sinkronkan server atau ubah pengaturan sumber online.",
                            retryLabel = "Sinkronkan",
                            onSortOrderChange = viewModel::updateAlbumSortOrder,
                            onOpenAlbum = onOpenAlbum,
                            onRetry = viewModel::syncOnlineServers,
                            onOpenSettingsTab = onOpenSettingsTab,
                        )
                    }
                    LibraryTab.ARTISTS -> {
                        ArtistsTabContent(
                            artists = uiState.onlineArtists,
                            sortOrder = uiState.artistSortOrder,
                            emptyReason = "Sinkronkan server online untuk memuat daftar artis.",
                            retryLabel = "Sinkronkan",
                            onSortOrderChange = viewModel::updateArtistSortOrder,
                            onOpenArtist = onOpenArtist,
                            onRetry = viewModel::syncOnlineServers,
                            onOpenSettingsTab = onOpenSettingsTab,
                        )
                    }
                    LibraryTab.PLAYLISTS -> Unit
                }
            }
        } else {
            if (uiState.isScanning && uiState.allTracks.isNotEmpty()) {
                LinearProgressIndicator(
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = AstralColors.ScrubberInactive,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp),
                )
            }

            when {
                !uiState.hasAudioPermission -> {
                    AstralPermissionState(
                        permanentlyDenied = uiState.isAudioPermissionPermanentlyDenied,
                        onGrantPermission = onRequestPermission,
                        onOpenSettings = onOpenAppSettings,
                    )
                }
                uiState.isScanning && uiState.allTracks.isEmpty() -> {
                    AstralLoadingState(
                        title = "Memindai pustaka lokal",
                        detail = "Memfilter format audio dan durasi >= ${uiState.preferences.minDurationSeconds} detik.",
                    )
                }
                uiState.scanError != null && uiState.allTracks.isEmpty() -> {
                    AstralErrorState(
                        title = "Pemindaian gagal",
                        message = uiState.scanError,
                        retryLabel = "Coba Lagi",
                        onRetry = { viewModel.rescanLibrary() },
                    )
                }
                else -> {
                    LibrarySegmentedTabs(
                        tabs = LibraryTab.entries,
                        selectedTab = uiState.selectedLibraryTab,
                        onSelectTab = { viewModel.selectLibraryTab(it) },
                    )

                    uiState.lastScanSummary?.let { summary ->
                        ScanSummaryBanner(
                            summary = summary,
                            onDismiss = { viewModel.dismissScanBanner() },
                        )
                    }

                    when (uiState.selectedLibraryTab) {
                        LibraryTab.TRACKS -> {
                            TracksTabContent(
                                tracks = uiState.tracks,
                                searchQuery = uiState.searchQuery,
                                sortOrder = uiState.sortOrder,
                                activeTrackId = activeTrackId,
                                sourceLabel = "LIBRARY",
                                emptyTitle = "Belum ada lagu ditemukan",
                                emptyReason = "Pastikan file audio (FLAC, MP3, WAV, OPUS, M4A) berdurasi >= ${uiState.preferences.minDurationSeconds} detik.",
                                retryLabel = "Pindai Ulang",
                                onSearchQueryChange = viewModel::updateSearchQuery,
                                onSortOrderChange = viewModel::updateSortOrder,
                                onPlayTracks = { list, idx -> viewModel.playTracks(list, idx, "LIBRARY") },
                                onToggleFavorite = viewModel::toggleFavorite,
                                onRetry = viewModel::rescanLibrary,
                                onOpenSettingsTab = onOpenSettingsTab,
                                onInspectTrack = { selectedTrackId = it },
                            )
                        }
                        LibraryTab.ALBUMS -> {
                            AlbumsTabContent(
                                albums = uiState.albums,
                                sortOrder = uiState.albumSortOrder,
                                emptyReason = "Pindai ulang atau sesuaikan filter folder di Pengaturan.",
                                retryLabel = "Pindai Ulang",
                                onSortOrderChange = viewModel::updateAlbumSortOrder,
                                onOpenAlbum = onOpenAlbum,
                                onRetry = viewModel::rescanLibrary,
                                onOpenSettingsTab = onOpenSettingsTab,
                            )
                        }
                        LibraryTab.ARTISTS -> {
                            ArtistsTabContent(
                                artists = uiState.artists,
                                sortOrder = uiState.artistSortOrder,
                                emptyReason = "Pindai pustaka lokal untuk melihat daftar artis.",
                                retryLabel = "Pindai Ulang",
                                onSortOrderChange = viewModel::updateArtistSortOrder,
                                onOpenArtist = onOpenArtist,
                                onRetry = viewModel::rescanLibrary,
                                onOpenSettingsTab = onOpenSettingsTab,
                            )
                        }
                        LibraryTab.PLAYLISTS -> {
                            PlaylistsScreen(
                                uiState = uiState,
                                viewModel = viewModel,
                                onOpenTracksTab = { viewModel.selectLibraryTab(LibraryTab.TRACKS) },
                                activeTrackId = activeTrackId,
                                embeddedInLibrary = true,
                                openFavoritesSignal = openFavoritesSignal,
                                onFavoritesSignalConsumed = onFavoritesSignalConsumed,
                            )
                        }
                    }
                }
            }
        }
    }

    val selectedTrack = remember(
        selectedTrackId,
        uiState.tracks,
        uiState.allTracks,
        uiState.onlineTracks,
        uiState.allOnlineTracks,
        favoriteIds,
    ) {
        selectedTrackId?.let { id ->
            val found = uiState.tracks.find { it.id == id }
                ?: uiState.onlineTracks.find { it.id == id }
                ?: uiState.allTracks.find { it.id == id }
                ?: uiState.allOnlineTracks.find { it.id == id }
            found?.copy(isFavorite = found.id in favoriteIds || found.isFavorite)
        }
    }
    if (selectedTrack != null) {
        val isOnlineTrack = selectedTrack.uri.startsWith("astral://")
        val list = if (isOnlineTrack) {
            uiState.onlineTracks.takeIf { tracks -> tracks.any { it.id == selectedTrack.id } }
                ?: uiState.allOnlineTracks
        } else {
            uiState.tracks.takeIf { tracks -> tracks.any { it.id == selectedTrack.id } }
                ?: uiState.allTracks
        }
        val selectedIndex = list.indexOfFirst { it.id == selectedTrack.id }.coerceAtLeast(0)
        TrackDetailSheet(
            track = selectedTrack,
            playlists = uiState.playlists,
            onDismiss = { selectedTrackId = null },
            onPlayNow = {
                viewModel.playTracks(
                    list,
                    selectedIndex,
                    if (isOnlineTrack) "ONLINE" else "LIBRARY",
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

    val activeInspectedYt = remember(inspectedYtTrack, favoriteIds) {
        inspectedYtTrack?.let { t -> t.copy(isFavorite = t.id in favoriteIds) }
    }
    if (activeInspectedYt != null) {
        TrackDetailSheet(
            track = activeInspectedYt,
            playlists = emptyList(),
            onDismiss = { inspectedYtTrack = null },
            onPlayNow = {
                viewModel.playYtTracks(listOf(activeInspectedYt), 0, "YOUTUBE MUSIC")
            },
            onPlayNext = { viewModel.playNext(listOf(activeInspectedYt)) },
            onAddToQueue = { viewModel.addToQueue(listOf(activeInspectedYt)) },
            onToggleFavorite = { viewModel.toggleFavorite(activeInspectedYt) },
            onAddToPlaylist = {},
            onCreatePlaylistAndAdd = {},
        )
    }
}

@Composable
private fun LibrarySourceModeBar(
    selectedMode: LibrarySourceMode,
    onSelectMode: (LibrarySourceMode) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectableGroup()
            .padding(
                start = AstralSpacing.ScreenHorizontal,
                end = AstralSpacing.ScreenHorizontal,
                top = AstralSpacing.Xs,
            ),
        horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Sm),
    ) {
        LibrarySourceMode.entries.forEach { mode ->
            val selected = mode == selectedMode
            AstralFilterChip(
                label = mode.label,
                selected = selected,
                onClick = { onSelectMode(mode) },
            )
        }
    }
}

@Composable
private fun LibrarySegmentedTabs(
    tabs: List<LibraryTab>,
    selectedTab: LibraryTab,
    onSelectTab: (LibraryTab) -> Unit,
) {
    val isLiquid = LocalAstralVisualStyle.current == AstralVisualStyle.LIQUID_GLASS
    val primaryAccent = MaterialTheme.colorScheme.primary
    val outerShape = RoundedCornerShape(AstralGlassTokens.CapsuleCorner)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = AstralSpacing.ScreenHorizontal,
                end = AstralSpacing.ScreenHorizontal,
                top = AstralSpacing.Sm,
                bottom = AstralSpacing.Sm,
            ),
        color = if (isLiquid) AstralGlassTokens.CapsuleTint else AstralColors.Surface1,
        shape = outerShape,
        border = BorderStroke(
            AstralShapeTokens.HairlineStroke,
            if (isLiquid) AstralGlassTokens.SpecularBottom else AstralColors.BorderSubtle,
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .selectableGroup()
                .padding(AstralSpacing.Xs),
            horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Xs),
        ) {
            tabs.forEach { tab ->
                val selected = tab == selectedTab
                val tabShape = RoundedCornerShape(AstralShapeTokens.ButtonCorner)

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = AstralSpacing.MinTouchTarget)
                        .clip(tabShape)
                        .then(
                            when {
                                selected && isLiquid -> Modifier
                                    .background(AstralGlassTokens.PanelElevated)
                                    .background(primaryAccent.copy(alpha = 0.14f))
                                    .background(astralTopSheenBrush())
                                    .border(
                                        width = AstralShapeTokens.HairlineStroke,
                                        brush = astralSpecularRimBrush(emphasized = true),
                                        shape = tabShape,
                                    )
                                selected -> Modifier
                                    .background(AstralColors.Surface2)
                                    .background(primaryAccent.copy(alpha = 0.12f))
                                else -> Modifier
                            },
                        )
                        .selectable(
                            selected = selected,
                            onClick = { onSelectTab(tab) },
                            role = Role.Tab,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = tab.label,
                        style = AstralTypography.SubtitleMeta.copy(
                            color = if (selected) primaryAccent else AstralColors.TextSecondary,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun TracksTabContent(
    tracks: List<Track>,
    searchQuery: String,
    sortOrder: TrackSortOrder,
    activeTrackId: String?,
    sourceLabel: String,
    emptyTitle: String,
    emptyReason: String,
    retryLabel: String,
    onSearchQueryChange: (String) -> Unit,
    onSortOrderChange: (TrackSortOrder) -> Unit,
    onPlayTracks: (List<Track>, Int) -> Unit,
    onToggleFavorite: (Track) -> Unit,
    onRetry: () -> Unit,
    onOpenSettingsTab: () -> Unit,
    onInspectTrack: (String) -> Unit,
) {
    val isLiquid = LocalAstralVisualStyle.current == AstralVisualStyle.LIQUID_GLASS
    val searchBg = if (isLiquid) AstralGlassTokens.PanelSurface else AstralColors.Surface1
    val unfocusedBorder = if (isLiquid) AstralGlassTokens.SpecularMid else AstralColors.BorderSubtle

    Column(modifier = Modifier.fillMaxSize().imePadding()) {
        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchQueryChange,
            placeholder = {
                Text(
                    text = "Filter daftar lagu",
                    style = AstralTypography.SubtitleMeta,
                )
            },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = null,
                    tint = AstralColors.TextSecondary,
                )
            },
            trailingIcon = if (searchQuery.isNotEmpty()) {
                {
                    AstralIconButton(
                        icon = Icons.Rounded.Close,
                        contentDescription = "Bersihkan filter",
                        tint = AstralColors.TextSecondary,
                        onClick = { onSearchQueryChange("") },
                    )
                }
            } else {
                null
            },
            singleLine = true,
            shape = RoundedCornerShape(AstralShapeTokens.ButtonCorner),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = MaterialTheme.colorScheme.primary,
                unfocusedBorderColor = unfocusedBorder,
                focusedContainerColor = searchBg,
                unfocusedContainerColor = searchBg,
                focusedTextColor = AstralColors.TextPrimary,
                unfocusedTextColor = AstralColors.TextPrimary,
                cursorColor = MaterialTheme.colorScheme.primary,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = AstralSpacing.ScreenHorizontal, vertical = AstralSpacing.Xs),
        )

        Spacer(modifier = Modifier.height(AstralSpacing.Xs))

        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = AstralSpacing.ScreenHorizontal),
            horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Xs),
        ) {
            items(
                items = TrackSortOrder.entries,
                key = { it.name },
            ) { order ->
                AstralFilterChip(
                    label = order.label,
                    selected = sortOrder == order,
                    onClick = { onSortOrderChange(order) },
                )
            }
        }

        Spacer(modifier = Modifier.height(AstralSpacing.Xs))

        if (tracks.isEmpty()) {
            if (searchQuery.isNotBlank()) {
                AstralEmptyState(
                    title = "Tidak ada hasil",
                    reason = "Tidak ditemukan lagu yang cocok dengan \"$searchQuery\".",
                    actionLabel = "Reset Filter",
                    onAction = { onSearchQueryChange("") },
                    icon = Icons.Rounded.Search,
                )
            } else {
                AstralEmptyState(
                    title = emptyTitle,
                    reason = emptyReason,
                    actionLabel = retryLabel,
                    onAction = onRetry,
                    secondaryActionLabel = "Atur Filter",
                    onSecondaryAction = onOpenSettingsTab,
                    icon = Icons.Rounded.LibraryMusic,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = AstralSpacing.Xxl + LocalAstralBottomBarPadding.current),
                verticalArrangement = Arrangement.spacedBy(AstralSpacing.ListItemGap),
            ) {
                itemsIndexed(
                    items = tracks,
                    key = { _, track -> "${sourceLabel}_${track.id}" },
                    contentType = { _, _ -> "track_row" },
                ) { index, track ->
                    TrackRow(
                        track = track,
                        isActiveTrack = track.id == activeTrackId,
                        onClick = { onPlayTracks(tracks, index) },
                        onToggleFavorite = { onToggleFavorite(track) },
                        onMoreClick = { onInspectTrack(track.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun AlbumsTabContent(
    albums: List<AlbumSummary>,
    sortOrder: AlbumSortOrder,
    emptyReason: String,
    retryLabel: String,
    onSortOrderChange: (AlbumSortOrder) -> Unit,
    onOpenAlbum: (String) -> Unit,
    onRetry: () -> Unit,
    onOpenSettingsTab: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = AstralSpacing.ScreenHorizontal),
            horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Sm),
        ) {
            items(
                items = AlbumSortOrder.entries,
                key = { it.name },
            ) { order ->
                AstralFilterChip(
                    label = order.label,
                    selected = sortOrder == order,
                    onClick = { onSortOrderChange(order) },
                )
            }
        }

        if (albums.isEmpty()) {
            AstralEmptyState(
                title = "Belum ada album",
                reason = emptyReason,
                actionLabel = retryLabel,
                onAction = onRetry,
                secondaryActionLabel = "Pengaturan",
                onSecondaryAction = onOpenSettingsTab,
                icon = Icons.Rounded.Album,
            )
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 156.dp),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = AstralSpacing.ScreenHorizontal,
                    end = AstralSpacing.ScreenHorizontal,
                    top = AstralSpacing.Sm,
                    bottom = AstralSpacing.Xxl + LocalAstralBottomBarPadding.current,
                ),
                horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Md),
                verticalArrangement = Arrangement.spacedBy(AstralSpacing.Lg),
            ) {
                gridItems(
                    items = albums,
                    key = { it.albumId },
                ) { album ->
                    AlbumGridCard(
                        album = album,
                        onClick = { onOpenAlbum(album.albumId) },
                    )
                }
            }
        }
    }
}

@Composable
private fun AlbumGridCard(
    album: AlbumSummary,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(AstralShapeTokens.ArtworkCorner))
            .clickable(onClick = onClick),
    ) {
        TrackArtworkThumbnail(
            artworkUri = album.artworkUri,
            contentDescription = "${album.name} cover art",
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f),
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
        Text(
            text = "${album.tracks.size} lagu",
            style = AstralTypography.TechBadgeMono,
        )
    }
}

@Composable
private fun ArtistsTabContent(
    artists: List<ArtistSummary>,
    sortOrder: ArtistSortOrder,
    emptyReason: String,
    retryLabel: String,
    onSortOrderChange: (ArtistSortOrder) -> Unit,
    onOpenArtist: (String) -> Unit,
    onRetry: () -> Unit,
    onOpenSettingsTab: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = AstralSpacing.ScreenHorizontal),
            horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Sm),
        ) {
            items(
                items = ArtistSortOrder.entries,
                key = { it.name },
            ) { order ->
                AstralFilterChip(
                    label = order.label,
                    selected = sortOrder == order,
                    onClick = { onSortOrderChange(order) },
                )
            }
        }

        if (artists.isEmpty()) {
            AstralEmptyState(
                title = "Belum ada artis",
                reason = emptyReason,
                actionLabel = retryLabel,
                onAction = onRetry,
                secondaryActionLabel = "Pengaturan",
                onSecondaryAction = onOpenSettingsTab,
                icon = Icons.Rounded.Person,
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = AstralSpacing.Xxl + LocalAstralBottomBarPadding.current),
                verticalArrangement = Arrangement.spacedBy(AstralSpacing.ListItemGap),
            ) {
                items(
                    items = artists,
                    key = { it.name },
                ) { artist ->
                    ArtistRow(
                        artist = artist,
                        onClick = { onOpenArtist(artist.name) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ArtistRow(
    artist: ArtistSummary,
    onClick: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 64.dp)
                .clickable(onClick = onClick)
                .padding(
                    horizontal = AstralSpacing.ScreenHorizontal,
                    vertical = AstralSpacing.Sm,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TrackArtworkThumbnail(
                artworkUri = artist.artworkUri,
                contentDescription = "${artist.name} artwork",
                modifier = Modifier.size(48.dp),
            )
            Spacer(modifier = Modifier.width(AstralSpacing.Md))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = artist.name,
                    style = AstralTypography.TrackTitleList,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${artist.albumCount} album · ${artist.tracks.size} lagu",
                    style = AstralTypography.TechBadgeMono,
                )
            }
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = "Buka artis ${artist.name}",
                tint = AstralColors.TextSecondary,
                modifier = Modifier.size(20.dp),
            )
        }
        HorizontalDivider(
            modifier = Modifier.padding(start = 76.dp, end = AstralSpacing.ScreenHorizontal),
            thickness = AstralShapeTokens.HairlineStroke,
            color = AstralColors.BorderSubtle,
        )
    }
}

@Composable
private fun ScanSummaryBanner(
    summary: ScanSummary,
    onDismiss: () -> Unit,
) {
    LaunchedEffect(summary) {
        delay(4_000L)
        onDismiss()
    }

    val summaryText = if (summary.addedCount > 0) {
        "Dipindai: ${summary.addedCount} lagu baru (${summary.totalTracks} total)"
    } else {
        "Pustaka diperbarui (${summary.totalTracks} lagu)"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = AstralSpacing.MinTouchTarget)
            .clickable(onClick = onDismiss)
            .padding(horizontal = AstralSpacing.ScreenHorizontal, vertical = AstralSpacing.Xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = summaryText,
            style = AstralTypography.SubtitleMeta,
            color = AstralColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
