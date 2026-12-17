package com.fahriadison.astral.feature.library

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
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
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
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
import com.fahriadison.astral.core.model.ScanSummary
import com.fahriadison.astral.core.model.Track
import com.fahriadison.astral.core.model.TrackSortOrder
import com.fahriadison.astral.core.source.GroupedListEntry
import com.fahriadison.astral.core.source.LibraryGrouping
import com.fahriadison.astral.feature.playlists.PlaylistsScreen
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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
    scrollToTopSignal: Int = 0,
) {
    var selectedTrackId by rememberSaveable { mutableStateOf<String?>(null) }
    var inspectedYtTrack by remember { mutableStateOf<Track?>(null) }
    val ytHomeFeed by viewModel.ytHomeFeed.collectAsStateWithLifecycle()
    val isStartingYtRadio by viewModel.isStartingRadio.collectAsStateWithLifecycle()
    val ytActionError by viewModel.ytActionError.collectAsStateWithLifecycle()
    val favoriteIds = remember(uiState.favoriteTracks) { uiState.favoriteTracks.map { it.id }.toSet() }
    val localFavoriteTracks = remember(uiState.favoriteTracks) {
        uiState.favoriteTracks.filter { !it.isOnline }
    }
    val isOnlineMode = uiState.librarySourceMode == LibrarySourceMode.ONLINE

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
                if (isOnlineMode) {
                    val subtitle = when {
                        !uiState.preferences.ytMusicEnabled -> "YOUTUBE MUSIC — NONAKTIF"
                        ytHomeFeed.isLoading -> "YOUTUBE MUSIC — ONLINE · MEMUAT"
                        else -> "YOUTUBE MUSIC — ONLINE · ${uiState.onlineTracks.size} LAGU"
                    }
                    Text(
                        text = subtitle,
                        style = AstralTypography.TechBadgeMono,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                } else if (uiState.hasAudioPermission || uiState.tracks.isNotEmpty()) {
                    val localCount = uiState.albums.sumOf { it.tracks.size }.coerceAtLeast(uiState.tracks.size)
                    val subtitle = if (uiState.isScanning) {
                        "MEMINDAI PUSTAKA LOKAL"
                    } else {
                        "$localCount LAGU · ${uiState.albums.size} ALBUM · ${uiState.artists.size} ARTIS"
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
                        icon = Icons.Rounded.Settings,
                        contentDescription = "Pengaturan YouTube Music",
                        onClick = onOpenSettingsTab,
                    )
                    AstralIconButton(
                        icon = Icons.Rounded.Refresh,
                        contentDescription = "Muat ulang YouTube Music",
                        enabled = uiState.preferences.ytMusicEnabled && !ytHomeFeed.isLoading,
                        onClick = { viewModel.refreshYtMusicHome() },
                    )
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
                onOpenSettings = onOpenSettingsTab,
                ytMusicEnabled = uiState.preferences.ytMusicEnabled,
                ytHomeFeed = ytHomeFeed,
                onlineTracks = uiState.onlineTracks,
                onlineAlbums = uiState.onlineAlbums,
                onlineArtists = uiState.onlineArtists,
                onlineFavoriteTracks = uiState.onlineFavoriteTracks,
                trackSortOrder = uiState.sortOrder,
                albumSortOrder = uiState.albumSortOrder,
                artistSortOrder = uiState.artistSortOrder,
                activeTrackId = activeTrackId,
                favoriteTrackIds = favoriteIds,
                isStartingRadio = isStartingYtRadio,
                ytActionError = ytActionError,
                onTrackSortOrderChange = viewModel::updateSortOrder,
                onAlbumSortOrderChange = viewModel::updateAlbumSortOrder,
                onArtistSortOrderChange = viewModel::updateArtistSortOrder,
                onOpenAlbum = onOpenAlbum,
                onOpenArtist = onOpenArtist,
                onRefreshYtHome = viewModel::refreshYtMusicHome,
                onClearYtActionError = viewModel::clearYtActionError,
                onPlayYtTracks = viewModel::playYtTracks,
                onStartYtRadio = viewModel::startYtRadio,
                onOpenYtBrowse = onOpenYtBrowse,
                onToggleFavorite = viewModel::toggleFavorite,
                onInspectTrack = { inspectedYtTrack = it },
            )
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

            val hasLocalLibraryItems = uiState.tracks.isNotEmpty() ||
                localFavoriteTracks.isNotEmpty() ||
                uiState.playlists.isNotEmpty()

            when {
                !uiState.hasAudioPermission && !hasLocalLibraryItems -> {
                    AstralPermissionState(
                        permanentlyDenied = uiState.isAudioPermissionPermanentlyDenied,
                        onGrantPermission = onRequestPermission,
                        onOpenSettings = onOpenAppSettings,
                    )
                }
                uiState.isScanning && uiState.allTracks.isEmpty() && !hasLocalLibraryItems -> {
                    AstralLoadingState(
                        title = "Memindai pustaka lokal",
                        detail = "Memfilter format audio dan durasi >= ${uiState.preferences.minDurationSeconds} detik.",
                    )
                }
                uiState.scanError != null && uiState.allTracks.isEmpty() && !hasLocalLibraryItems -> {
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
                                scrollToTopSignal = scrollToTopSignal,
                                onSwipePlayNext = { track -> viewModel.playNext(listOf(track)) },
                                onSwipeAddToQueue = { track -> viewModel.addToQueue(listOf(track)) },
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
        localFavoriteTracks,
        favoriteIds,
    ) {
        selectedTrackId?.let { id ->
            val found = uiState.tracks.find { it.id == id }
                ?: uiState.allTracks.find { it.id == id }
                ?: localFavoriteTracks.find { it.id == id }
            found?.copy(isFavorite = found.id in favoriteIds || found.isFavorite)
        }
    }
    if (selectedTrack != null) {
        val list = uiState.tracks.takeIf { tracks -> tracks.any { it.id == selectedTrack.id } }
            ?: uiState.allTracks.takeIf { tracks -> tracks.any { it.id == selectedTrack.id } }
            ?: listOf(selectedTrack)
        val selectedIndex = list.indexOfFirst { it.id == selectedTrack.id }.coerceAtLeast(0)
        TrackDetailSheet(
            track = selectedTrack,
            playlists = if (selectedTrack.isOnline) emptyList() else uiState.playlists,
            onDismiss = { selectedTrackId = null },
            onPlayNow = {
                viewModel.playHomeDiscoveryTrack(
                    list,
                    selectedIndex,
                    "LIBRARY",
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
                            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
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
internal fun TracksTabContent(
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
    secondaryActionLabel: String? = "Atur Filter",
    onSecondaryAction: (() -> Unit)? = onOpenSettingsTab,
    scrollToTopSignal: Int = 0,
    onSwipePlayNext: ((Track) -> Unit)? = null,
    onSwipeAddToQueue: ((Track) -> Unit)? = null,
) {
    val isLiquid = LocalAstralVisualStyle.current == AstralVisualStyle.LIQUID_GLASS
    val searchBg = if (isLiquid) AstralGlassTokens.PanelSurface else AstralColors.Surface1
    val unfocusedBorder = if (isLiquid) AstralGlassTokens.SpecularMid else AstralColors.BorderSubtle
    val latestVmQuery by rememberUpdatedState(searchQuery)
    var filterFieldValue by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(
            TextFieldValue(
                text = searchQuery,
                selection = TextRange(searchQuery.length),
            ),
        )
    }
    val clearFilter = {
        filterFieldValue = TextFieldValue("")
        onSearchQueryChange("")
    }

    LaunchedEffect(filterFieldValue.text) {
        val targetText = filterFieldValue.text
        if (targetText.isEmpty()) {
            if (latestVmQuery.isNotEmpty()) {
                onSearchQueryChange("")
            }
        } else if (targetText != latestVmQuery) {
            delay(120L)
            onSearchQueryChange(targetText)
        }
    }

    Column(modifier = Modifier.fillMaxSize().imePadding()) {
        OutlinedTextField(
            value = filterFieldValue,
            onValueChange = { next -> filterFieldValue = next },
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
            trailingIcon = if (filterFieldValue.text.isNotEmpty()) {
                {
                    AstralIconButton(
                        icon = Icons.Rounded.Close,
                        contentDescription = "Bersihkan filter",
                        tint = AstralColors.TextSecondary,
                        onClick = clearFilter,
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
                    onAction = clearFilter,
                    icon = Icons.Rounded.Search,
                )
            } else {
                AstralEmptyState(
                    title = emptyTitle,
                    reason = emptyReason,
                    actionLabel = retryLabel,
                    onAction = onRetry,
                    secondaryActionLabel = secondaryActionLabel,
                    onSecondaryAction = onSecondaryAction,
                    icon = Icons.Rounded.LibraryMusic,
                )
            }
        } else {
            val isAlphabetMode = sortOrder == TrackSortOrder.TITLE_ASC
            val grouped = remember(tracks, isAlphabetMode) {
                if (isAlphabetMode) LibraryGrouping.buildAlphabetGroups(tracks) { it.title } else null
            }
            val listState = rememberLazyListState()
            val coroutineScope = rememberCoroutineScope()
            LaunchedEffect(sortOrder) {
                listState.scrollToItem(0)
            }
            LaunchedEffect(scrollToTopSignal) {
                if (scrollToTopSignal > 0) {
                    if (listState.firstVisibleItemIndex > 40) {
                        listState.scrollToItem(0)
                    } else {
                        listState.animateScrollToItem(0)
                    }
                }
            }

            val activeLazyIndex = remember(grouped, tracks, activeTrackId) {
                if (activeTrackId == null) -1
                else if (grouped != null) {
                    grouped.flatEntries.indexOfFirst { it is GroupedListEntry.Item && it.value.id == activeTrackId }
                } else {
                    tracks.indexOfFirst { it.id == activeTrackId }
                }
            }
            val showJumpToActive by remember(activeLazyIndex) {
                derivedStateOf {
                    activeLazyIndex >= 0 &&
                        listState.layoutInfo.visibleItemsInfo.none { it.index == activeLazyIndex }
                }
            }

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        end = if (grouped != null) 24.dp else 0.dp,
                        bottom = AstralSpacing.Xxl + LocalAstralBottomBarPadding.current,
                    ),
                    verticalArrangement = Arrangement.spacedBy(AstralSpacing.ListItemGap),
                ) {
                    if (grouped != null) {
                        items(
                            items = grouped.flatEntries,
                            key = { entry ->
                                when (entry) {
                                    is GroupedListEntry.Header -> "hdr_${sourceLabel}_${entry.letter}"
                                    is GroupedListEntry.Item -> "${sourceLabel}_${entry.value.id}"
                                }
                            },
                            contentType = { entry ->
                                when (entry) {
                                    is GroupedListEntry.Header -> "alpha_header"
                                    is GroupedListEntry.Item -> "track_row"
                                }
                            },
                        ) { entry ->
                            when (entry) {
                                is GroupedListEntry.Header -> AlphabetSectionHeader(
                                    letter = entry.letter,
                                    count = entry.count,
                                )
                                is GroupedListEntry.Item -> {
                                    val track = entry.value
                                    TrackRow(
                                        track = track,
                                        isActiveTrack = track.id == activeTrackId,
                                        onClick = { onPlayTracks(grouped.orderedItems, entry.orderedIndex) },
                                        onToggleFavorite = { onToggleFavorite(track) },
                                        onMoreClick = { onInspectTrack(track.id) },
                                        onSwipePlayNext = onSwipePlayNext?.let { cb -> { cb(track) } },
                                        onSwipeAddToQueue = onSwipeAddToQueue?.let { cb -> { cb(track) } },
                                    )
                                }
                            }
                        }
                    } else {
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
                                onSwipePlayNext = onSwipePlayNext?.let { cb -> { cb(track) } },
                                onSwipeAddToQueue = onSwipeAddToQueue?.let { cb -> { cb(track) } },
                            )
                        }
                    }
                }
                if (showJumpToActive) {
                    Surface(
                        onClick = {
                            if (activeLazyIndex >= 0) {
                                coroutineScope.launch {
                                    if (kotlin.math.abs(listState.firstVisibleItemIndex - activeLazyIndex) > 40) {
                                        listState.scrollToItem(activeLazyIndex)
                                    } else {
                                        listState.animateScrollToItem(activeLazyIndex)
                                    }
                                }
                            }
                        },
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = LocalAstralBottomBarPadding.current + AstralSpacing.Sm),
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
                if (grouped != null && grouped.sections.size > 1) {
                    AlphabetFastScrollRail(
                        letterToFirstIndex = grouped.letterToFirstIndex,
                        onJumpToIndex = { targetIndex ->
                            coroutineScope.launch { listState.scrollToItem(targetIndex) }
                        },
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(
                                end = 2.dp,
                                top = AstralSpacing.Xs,
                                bottom = AstralSpacing.Xxl + LocalAstralBottomBarPadding.current,
                            ),
                    )
                }
            }
        }
    }
}

@Composable
internal fun AlbumsTabContent(
    albums: List<AlbumSummary>,
    sortOrder: AlbumSortOrder,
    emptyReason: String,
    retryLabel: String,
    onSortOrderChange: (AlbumSortOrder) -> Unit,
    onOpenAlbum: (String) -> Unit,
    onRetry: () -> Unit,
    onOpenSettingsTab: () -> Unit,
    isOnlineBadge: Boolean = false,
    secondaryActionLabel: String? = "Pengaturan",
    onSecondaryAction: (() -> Unit)? = onOpenSettingsTab,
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
                secondaryActionLabel = secondaryActionLabel,
                onSecondaryAction = onSecondaryAction,
                icon = Icons.Rounded.Album,
            )
        } else {
            val isAlphabetMode = sortOrder == AlbumSortOrder.TITLE_ASC
            val grouped = remember(albums, isAlphabetMode) {
                if (isAlphabetMode) LibraryGrouping.buildAlphabetGroups(albums) { it.name } else null
            }
            val gridState = rememberLazyGridState()
            val coroutineScope = rememberCoroutineScope()
            LaunchedEffect(sortOrder) {
                gridState.scrollToItem(0)
            }

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Adaptive(minSize = 156.dp),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = AstralSpacing.ScreenHorizontal,
                        end = AstralSpacing.ScreenHorizontal + if (grouped != null) 20.dp else 0.dp,
                        top = AstralSpacing.Sm,
                        bottom = AstralSpacing.Xxl + LocalAstralBottomBarPadding.current,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Md),
                    verticalArrangement = Arrangement.spacedBy(AstralSpacing.Lg),
                ) {
                    if (grouped != null) {
                        gridItems(
                            items = grouped.flatEntries,
                            key = { entry ->
                                when (entry) {
                                    is GroupedListEntry.Header -> "hdr_album_${entry.letter}"
                                    is GroupedListEntry.Item -> "album_${entry.value.albumId}"
                                }
                            },
                            span = { entry ->
                                if (entry is GroupedListEntry.Header) GridItemSpan(maxLineSpan) else GridItemSpan(1)
                            },
                            contentType = { entry ->
                                if (entry is GroupedListEntry.Header) "alpha_header" else "album_card"
                            },
                        ) { entry ->
                            when (entry) {
                                is GroupedListEntry.Header -> AlphabetSectionHeader(
                                    letter = entry.letter,
                                    count = entry.count,
                                    useScreenHorizontalPadding = false,
                                )
                                is GroupedListEntry.Item -> AlbumGridCard(
                                    album = entry.value,
                                    isOnlineBadge = isOnlineBadge,
                                    onClick = { onOpenAlbum(entry.value.albumId) },
                                )
                            }
                        }
                    } else {
                        gridItems(
                            items = albums,
                            key = { it.albumId },
                        ) { album ->
                            AlbumGridCard(
                                album = album,
                                isOnlineBadge = isOnlineBadge,
                                onClick = { onOpenAlbum(album.albumId) },
                            )
                        }
                    }
                }
                if (grouped != null && grouped.sections.size > 1) {
                    AlphabetFastScrollRail(
                        letterToFirstIndex = grouped.letterToFirstIndex,
                        onJumpToIndex = { targetIndex ->
                            coroutineScope.launch { gridState.scrollToItem(targetIndex) }
                        },
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(
                                end = 2.dp,
                                top = AstralSpacing.Xs,
                                bottom = AstralSpacing.Xxl + LocalAstralBottomBarPadding.current,
                            ),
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
    isOnlineBadge: Boolean = false,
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
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Xs),
        ) {
            if (isOnlineBadge) {
                OnlineStreamingBadge()
            }
            Text(
                text = "${album.tracks.size} lagu",
                style = AstralTypography.TechBadgeMono,
            )
        }
    }
}

@Composable
internal fun ArtistsTabContent(
    artists: List<ArtistSummary>,
    sortOrder: ArtistSortOrder,
    emptyReason: String,
    retryLabel: String,
    onSortOrderChange: (ArtistSortOrder) -> Unit,
    onOpenArtist: (String) -> Unit,
    onRetry: () -> Unit,
    onOpenSettingsTab: () -> Unit,
    isOnlineBadge: Boolean = false,
    secondaryActionLabel: String? = "Pengaturan",
    onSecondaryAction: (() -> Unit)? = onOpenSettingsTab,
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
                secondaryActionLabel = secondaryActionLabel,
                onSecondaryAction = onSecondaryAction,
                icon = Icons.Rounded.Person,
            )
        } else {
            val isAlphabetMode = sortOrder == ArtistSortOrder.NAME_ASC
            val grouped = remember(artists, isAlphabetMode) {
                if (isAlphabetMode) LibraryGrouping.buildAlphabetGroups(artists) { it.name } else null
            }
            val listState = rememberLazyListState()
            val coroutineScope = rememberCoroutineScope()
            LaunchedEffect(sortOrder) {
                listState.scrollToItem(0)
            }

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        end = if (grouped != null) 24.dp else 0.dp,
                        bottom = AstralSpacing.Xxl + LocalAstralBottomBarPadding.current,
                    ),
                    verticalArrangement = Arrangement.spacedBy(AstralSpacing.ListItemGap),
                ) {
                    if (grouped != null) {
                        items(
                            items = grouped.flatEntries,
                            key = { entry ->
                                when (entry) {
                                    is GroupedListEntry.Header -> "hdr_artist_${entry.letter}"
                                    is GroupedListEntry.Item -> "artist_${entry.value.name.lowercase()}"
                                }
                            },
                            contentType = { entry ->
                                if (entry is GroupedListEntry.Header) "alpha_header" else "artist_row"
                            },
                        ) { entry ->
                            when (entry) {
                                is GroupedListEntry.Header -> AlphabetSectionHeader(
                                    letter = entry.letter,
                                    count = entry.count,
                                )
                                is GroupedListEntry.Item -> ArtistRow(
                                    artist = entry.value,
                                    isOnlineBadge = isOnlineBadge,
                                    onClick = { onOpenArtist(entry.value.name) },
                                )
                            }
                        }
                    } else {
                        items(
                            items = artists,
                            key = { it.name },
                        ) { artist ->
                            ArtistRow(
                                artist = artist,
                                isOnlineBadge = isOnlineBadge,
                                onClick = { onOpenArtist(artist.name) },
                            )
                        }
                    }
                }
                if (grouped != null && grouped.sections.size > 1) {
                    AlphabetFastScrollRail(
                        letterToFirstIndex = grouped.letterToFirstIndex,
                        onJumpToIndex = { targetIndex ->
                            coroutineScope.launch { listState.scrollToItem(targetIndex) }
                        },
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(
                                end = 2.dp,
                                top = AstralSpacing.Xs,
                                bottom = AstralSpacing.Xxl + LocalAstralBottomBarPadding.current,
                            ),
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
    isOnlineBadge: Boolean = false,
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Xs),
                ) {
                    if (isOnlineBadge) {
                        OnlineStreamingBadge()
                    }
                    Text(
                        text = "${artist.albumCount} album · ${artist.tracks.size} lagu",
                        style = AstralTypography.TechBadgeMono,
                    )
                }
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

@Composable
private fun AlphabetSectionHeader(
    letter: String,
    count: Int,
    useScreenHorizontalPadding: Boolean = true,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                horizontal = if (useScreenHorizontalPadding) AstralSpacing.ScreenHorizontal else 0.dp,
                vertical = AstralSpacing.Xs,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Sm),
    ) {
        Text(
            text = letter,
            style = AstralTypography.TrackTitleList.copy(
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
            ),
        )
        Text(
            text = "$count",
            style = AstralTypography.TechBadgeMono,
        )
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            thickness = AstralShapeTokens.HairlineStroke,
            color = AstralColors.BorderSubtle,
        )
    }
}

@Composable
private fun AlphabetFastScrollRail(
    letterToFirstIndex: Map<String, Int>,
    onJumpToIndex: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val railLabels = LibraryGrouping.ALPHABET_RAIL_LABELS
    val latestMap by rememberUpdatedState(letterToFirstIndex)
    val latestJump by rememberUpdatedState(onJumpToIndex)
    val haptic = LocalHapticFeedback.current
    val isLiquid = LocalAstralVisualStyle.current == AstralVisualStyle.LIQUID_GLASS
    var activeLetter by remember { mutableStateOf<String?>(null) }

    Row(
        modifier = modifier.fillMaxHeight(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Sm),
    ) {
        activeLetter?.let { current ->
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(AstralShapeTokens.ButtonCorner))
                    .background(if (isLiquid) AstralGlassTokens.PanelSurface else AstralColors.Surface1)
                    .border(
                        width = AstralShapeTokens.HairlineStroke,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                        shape = RoundedCornerShape(AstralShapeTokens.ButtonCorner),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = current,
                    style = AstralTypography.TrackTitleLarge.copy(color = MaterialTheme.colorScheme.primary),
                )
            }
        }

        Column(
            modifier = Modifier
                .width(22.dp)
                .fillMaxHeight()
                .clip(RoundedCornerShape(12.dp))
                .background(
                    (if (isLiquid) AstralGlassTokens.PanelSurface else AstralColors.Surface1)
                        .copy(alpha = if (activeLetter != null) 0.9f else 0.55f),
                )
                .padding(vertical = 4.dp)
                .pointerInput(railLabels) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val totalHeight = size.height.toFloat().coerceAtLeast(1f)
                        var lastJumpedLetter: String? = null

                        fun handleY(y: Float) {
                            val idx = ((y / totalHeight) * railLabels.size)
                                .toInt()
                                .coerceIn(0, railLabels.lastIndex)
                            val letter = railLabels[idx]
                            activeLetter = letter
                            val targetIndex = latestMap[letter]
                            if (targetIndex != null && letter != lastJumpedLetter) {
                                lastJumpedLetter = letter
                                latestJump(targetIndex)
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        }

                        handleY(down.position.y)
                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) break
                                change.consume()
                                handleY(change.position.y)
                            }
                        } finally {
                            activeLetter = null
                        }
                    }
                },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            railLabels.forEach { letter ->
                val isPresent = letter in letterToFirstIndex
                val isSelected = letter == activeLetter
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = letter,
                        style = AstralTypography.TechBadgeMono.copy(
                            color = when {
                                isSelected -> MaterialTheme.colorScheme.primary
                                isPresent -> AstralColors.TextPrimary
                                else -> AstralColors.TextSecondary.copy(alpha = 0.35f)
                            },
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        ),
                    )
                }
            }
        }
    }
}
