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
import com.fahriadison.astral.core.model.LibraryTab
import com.fahriadison.astral.core.model.ScanSummary
import com.fahriadison.astral.core.model.TrackSortOrder
import com.fahriadison.astral.feature.playlists.PlaylistsScreen
import kotlinx.coroutines.delay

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
) {
    var selectedTrackId by rememberSaveable { mutableStateOf<String?>(null) }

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
                if (uiState.hasAudioPermission) {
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
            if (uiState.hasAudioPermission) {
                AstralIconButton(
                    icon = Icons.Rounded.Refresh,
                    contentDescription = "Pindai ulang pustaka",
                    enabled = !uiState.isScanning,
                    onClick = { viewModel.rescanLibrary() },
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
                            uiState = uiState,
                            activeTrackId = activeTrackId,
                            viewModel = viewModel,
                            onOpenSettingsTab = onOpenSettingsTab,
                            onInspectTrack = { selectedTrackId = it },
                        )
                    }
                    LibraryTab.ALBUMS -> {
                        AlbumsTabContent(
                            uiState = uiState,
                            viewModel = viewModel,
                            onOpenAlbum = onOpenAlbum,
                            onOpenSettingsTab = onOpenSettingsTab,
                        )
                    }
                    LibraryTab.ARTISTS -> {
                        ArtistsTabContent(
                            uiState = uiState,
                            viewModel = viewModel,
                            onOpenArtist = onOpenArtist,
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

    val selectedTrack = remember(selectedTrackId, uiState.tracks, uiState.allTracks) {
        selectedTrackId?.let { id ->
            uiState.tracks.find { it.id == id } ?: uiState.allTracks.find { it.id == id }
        }
    }
    if (selectedTrack != null) {
        val list = uiState.tracks.ifEmpty { uiState.allTracks }
        val selectedIndex = list.indexOfFirst { it.id == selectedTrack.id }.coerceAtLeast(0)
        TrackDetailSheet(
            track = selectedTrack,
            playlists = uiState.playlists,
            onDismiss = { selectedTrackId = null },
            onPlayNow = { viewModel.playTracks(list, selectedIndex, "LIBRARY") },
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
private fun LibrarySegmentedTabs(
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
            LibraryTab.entries.forEach { tab ->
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
    uiState: AstralUiState,
    activeTrackId: String?,
    viewModel: AstralViewModel,
    onOpenSettingsTab: () -> Unit,
    onInspectTrack: (String) -> Unit,
) {
    val isLiquid = LocalAstralVisualStyle.current == AstralVisualStyle.LIQUID_GLASS
    val searchBg = if (isLiquid) AstralGlassTokens.PanelSurface else AstralColors.Surface1
    val unfocusedBorder = if (isLiquid) AstralGlassTokens.SpecularMid else AstralColors.BorderSubtle

    Column(modifier = Modifier.fillMaxSize().imePadding()) {
        OutlinedTextField(
            value = uiState.searchQuery,
            onValueChange = { viewModel.updateSearchQuery(it) },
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
            trailingIcon = if (uiState.searchQuery.isNotEmpty()) {
                {
                    AstralIconButton(
                        icon = Icons.Rounded.Close,
                        contentDescription = "Bersihkan filter",
                        tint = AstralColors.TextSecondary,
                        onClick = { viewModel.updateSearchQuery("") },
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
                    selected = uiState.sortOrder == order,
                    onClick = { viewModel.updateSortOrder(order) },
                )
            }
        }

        Spacer(modifier = Modifier.height(AstralSpacing.Xs))

        if (uiState.tracks.isEmpty()) {
            if (uiState.searchQuery.isNotBlank()) {
                AstralEmptyState(
                    title = "Tidak ada hasil",
                    reason = "Tidak ditemukan lagu yang cocok dengan \"${uiState.searchQuery}\".",
                    actionLabel = "Reset Filter",
                    onAction = { viewModel.updateSearchQuery("") },
                    icon = Icons.Rounded.Search,
                )
            } else {
                AstralEmptyState(
                    title = "Belum ada lagu ditemukan",
                    reason = "Pastikan file audio (FLAC, MP3, WAV, OPUS, M4A) berdurasi >= ${uiState.preferences.minDurationSeconds} detik.",
                    actionLabel = "Pindai Ulang",
                    onAction = { viewModel.rescanLibrary() },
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
                    items = uiState.tracks,
                    key = { _, track -> track.id },
                    contentType = { _, _ -> "track_row" },
                ) { index, track ->
                    TrackRow(
                        track = track,
                        isActiveTrack = track.id == activeTrackId,
                        onClick = { viewModel.playTracks(uiState.tracks, index, "LIBRARY") },
                        onToggleFavorite = { viewModel.toggleFavorite(track) },
                        onMoreClick = { onInspectTrack(track.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun AlbumsTabContent(
    uiState: AstralUiState,
    viewModel: AstralViewModel,
    onOpenAlbum: (String) -> Unit,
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
                    selected = uiState.albumSortOrder == order,
                    onClick = { viewModel.updateAlbumSortOrder(order) },
                )
            }
        }

        if (uiState.albums.isEmpty()) {
            AstralEmptyState(
                title = "Belum ada album",
                reason = "Pindai ulang atau sesuaikan filter folder di Pengaturan.",
                actionLabel = "Pindai Ulang",
                onAction = { viewModel.rescanLibrary() },
                secondaryActionLabel = "Atur Filter",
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
                    items = uiState.albums,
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
    uiState: AstralUiState,
    viewModel: AstralViewModel,
    onOpenArtist: (String) -> Unit,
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
                    selected = uiState.artistSortOrder == order,
                    onClick = { viewModel.updateArtistSortOrder(order) },
                )
            }
        }

        if (uiState.artists.isEmpty()) {
            AstralEmptyState(
                title = "Belum ada artis",
                reason = "Pindai pustaka lokal untuk melihat daftar artis.",
                actionLabel = "Pindai Ulang",
                onAction = { viewModel.rescanLibrary() },
                secondaryActionLabel = "Atur Filter",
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
                    items = uiState.artists,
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
