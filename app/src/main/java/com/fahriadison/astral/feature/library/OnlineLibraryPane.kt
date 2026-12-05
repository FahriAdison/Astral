package com.fahriadison.astral.feature.library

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.fahriadison.astral.core.designsystem.AstralColors
import com.fahriadison.astral.core.designsystem.AstralEmptyState
import com.fahriadison.astral.core.designsystem.AstralErrorState
import com.fahriadison.astral.core.designsystem.AstralFilterChip
import com.fahriadison.astral.core.designsystem.AstralLoadingState
import com.fahriadison.astral.core.designsystem.AstralSpacing
import com.fahriadison.astral.core.designsystem.AstralSurfaceCard
import com.fahriadison.astral.core.designsystem.AstralTypography
import com.fahriadison.astral.core.designsystem.LocalAstralBottomBarPadding
import com.fahriadison.astral.core.model.AlbumSortOrder
import com.fahriadison.astral.core.model.AlbumSummary
import com.fahriadison.astral.core.model.ArtistSortOrder
import com.fahriadison.astral.core.model.ArtistSummary
import com.fahriadison.astral.core.model.Track
import com.fahriadison.astral.core.model.TrackSortOrder
import com.fahriadison.astral.core.source.InnerTubeParser
import com.fahriadison.astral.core.source.LibraryGrouping
import com.fahriadison.astral.core.source.YtHomeFeedState

private enum class OnlineLibraryTab(val label: String) {
    TRACKS("Lagu"),
    ALBUMS("Album"),
    ARTISTS("Artis"),
    FAVORITES("Favorit"),
    DISCOVER("Beranda YTM"),
}

private const val ONLINE_EMPTY_TITLE = "Belum ada konten online"
private const val ONLINE_EMPTY_HINT =
    "Konten online muncul di sini setelah kamu mencari/memutar di tab Beranda atau Pencarian"

@Composable
fun OnlineLibraryPane(
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    ytMusicEnabled: Boolean = true,
    ytHomeFeed: YtHomeFeedState = YtHomeFeedState(),
    onlineTracks: List<Track> = emptyList(),
    onlineAlbums: List<AlbumSummary> = emptyList(),
    onlineArtists: List<ArtistSummary> = emptyList(),
    onlineFavoriteTracks: List<Track> = emptyList(),
    trackSortOrder: TrackSortOrder = TrackSortOrder.DATE_ADDED_DESC,
    albumSortOrder: AlbumSortOrder = AlbumSortOrder.TITLE_ASC,
    artistSortOrder: ArtistSortOrder = ArtistSortOrder.NAME_ASC,
    activeTrackId: String? = null,
    favoriteTrackIds: Set<String> = emptySet(),
    isStartingRadio: Boolean = false,
    ytActionError: String? = null,
    onTrackSortOrderChange: (TrackSortOrder) -> Unit = {},
    onAlbumSortOrderChange: (AlbumSortOrder) -> Unit = {},
    onArtistSortOrderChange: (ArtistSortOrder) -> Unit = {},
    onOpenAlbum: (String) -> Unit = {},
    onOpenArtist: (String) -> Unit = {},
    onRefreshYtHome: () -> Unit = {},
    onClearYtActionError: () -> Unit = {},
    onPlayYtTracks: (List<Track>, Int, String) -> Unit = { _, _, _ -> },
    onStartYtRadio: (String?, String?, String, Track?) -> Unit = { _, _, _, _ -> },
    onOpenYtBrowse: (String) -> Unit = {},
    onToggleFavorite: (Track) -> Unit = {},
    onInspectTrack: (Track) -> Unit = {},
) {
    var selectedTab by rememberSaveable { mutableStateOf(OnlineLibraryTab.TRACKS) }
    var onlineSearchQuery by rememberSaveable { mutableStateOf("") }

    val resolvedOnlineTracks = remember(onlineTracks, favoriteTrackIds, onlineSearchQuery, trackSortOrder) {
        val withFavorites = onlineTracks.map { t -> t.copy(isFavorite = t.id in favoriteTrackIds || t.isFavorite) }
        LibraryGrouping.filterAndSortTracks(
            tracks = withFavorites,
            query = onlineSearchQuery,
            sortOrder = trackSortOrder,
        )
    }
    val resolvedFavorites = remember(onlineFavoriteTracks, favoriteTrackIds) {
        onlineFavoriteTracks.map { t -> t.copy(isFavorite = true) }
    }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = AstralSpacing.ScreenHorizontal, vertical = AstralSpacing.Xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Sm),
        ) {
            OnlineStreamingBadge(label = "STREAMING")
            Text(
                text = "YouTube Music — online",
                style = AstralTypography.SubtitleMeta,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = AstralSpacing.ScreenHorizontal, vertical = AstralSpacing.Xs),
            horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Xs),
        ) {
            items(
                items = OnlineLibraryTab.entries,
                key = { it.name },
            ) { tab ->
                AstralFilterChip(
                    label = tab.label,
                    selected = selectedTab == tab,
                    onClick = { selectedTab = tab },
                )
            }
        }

        if (!ytMusicEnabled) {
            AstralEmptyState(
                title = "YouTube Music nonaktif",
                reason = "Aktifkan YouTube Music Terintegrasi di Pengaturan > Sumber Online.",
                actionLabel = "Buka Pengaturan",
                onAction = onOpenSettings,
                icon = Icons.Rounded.CloudOff,
            )
        } else {
            when (selectedTab) {
                OnlineLibraryTab.TRACKS -> {
                    TracksTabContent(
                        tracks = resolvedOnlineTracks,
                        searchQuery = onlineSearchQuery,
                        sortOrder = trackSortOrder,
                        activeTrackId = activeTrackId,
                        sourceLabel = "YOUTUBE_MUSIC_ONLINE",
                        emptyTitle = ONLINE_EMPTY_TITLE,
                        emptyReason = ONLINE_EMPTY_HINT,
                        retryLabel = "Buka Beranda YTM",
                        onSearchQueryChange = { onlineSearchQuery = it },
                        onSortOrderChange = onTrackSortOrderChange,
                        onPlayTracks = { list, idx ->
                            onPlayYtTracks(list, idx, "YOUTUBE MUSIC — ONLINE")
                        },
                        onToggleFavorite = onToggleFavorite,
                        onRetry = { selectedTab = OnlineLibraryTab.DISCOVER },
                        onOpenSettingsTab = onOpenSettings,
                        onInspectTrack = { trackId ->
                            resolvedOnlineTracks.find { it.id == trackId }?.let(onInspectTrack)
                        },
                        secondaryActionLabel = null,
                        onSecondaryAction = null,
                    )
                }
                OnlineLibraryTab.ALBUMS -> {
                    AlbumsTabContent(
                        albums = onlineAlbums,
                        sortOrder = albumSortOrder,
                        emptyReason = ONLINE_EMPTY_HINT,
                        retryLabel = "Buka Beranda YTM",
                        onSortOrderChange = onAlbumSortOrderChange,
                        onOpenAlbum = onOpenAlbum,
                        onRetry = { selectedTab = OnlineLibraryTab.DISCOVER },
                        onOpenSettingsTab = onOpenSettings,
                        isOnlineBadge = true,
                        secondaryActionLabel = null,
                        onSecondaryAction = null,
                    )
                }
                OnlineLibraryTab.ARTISTS -> {
                    ArtistsTabContent(
                        artists = onlineArtists,
                        sortOrder = artistSortOrder,
                        emptyReason = ONLINE_EMPTY_HINT,
                        retryLabel = "Buka Beranda YTM",
                        onSortOrderChange = onArtistSortOrderChange,
                        onOpenArtist = onOpenArtist,
                        onRetry = { selectedTab = OnlineLibraryTab.DISCOVER },
                        onOpenSettingsTab = onOpenSettings,
                        isOnlineBadge = true,
                        secondaryActionLabel = null,
                        onSecondaryAction = null,
                    )
                }
                OnlineLibraryTab.FAVORITES -> {
                    if (resolvedFavorites.isEmpty()) {
                        AstralEmptyState(
                            title = ONLINE_EMPTY_TITLE,
                            reason = ONLINE_EMPTY_HINT,
                            actionLabel = "Buka Beranda YTM",
                            onAction = { selectedTab = OnlineLibraryTab.DISCOVER },
                            icon = Icons.Rounded.CloudQueue,
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(bottom = AstralSpacing.Xxl + LocalAstralBottomBarPadding.current),
                            verticalArrangement = Arrangement.spacedBy(AstralSpacing.ListItemGap),
                        ) {
                            itemsIndexed(
                                items = resolvedFavorites,
                                key = { _, track -> "online_fav_${track.id}" },
                                contentType = { _, _ -> "track_row" },
                            ) { index, track ->
                                TrackRow(
                                    track = track,
                                    isActiveTrack = track.id == activeTrackId,
                                    onClick = {
                                        onPlayYtTracks(resolvedFavorites, index, "FAVORIT YOUTUBE MUSIC")
                                    },
                                    onToggleFavorite = { onToggleFavorite(track) },
                                    onMoreClick = { onInspectTrack(track) },
                                )
                            }
                        }
                    }
                }
                OnlineLibraryTab.DISCOVER -> {
                    YtMusicBrowseContent(
                        ytMusicEnabled = ytMusicEnabled,
                        ytHomeFeed = ytHomeFeed,
                        activeTrackId = activeTrackId,
                        favoriteTrackIds = favoriteTrackIds,
                        isStartingRadio = isStartingRadio,
                        ytActionError = ytActionError,
                        onRefreshYtHome = onRefreshYtHome,
                        onOpenServerSettings = onOpenSettings,
                        onClearYtActionError = onClearYtActionError,
                        onPlayYtTracks = onPlayYtTracks,
                        onStartYtRadio = onStartYtRadio,
                        onOpenYtBrowse = onOpenYtBrowse,
                        onToggleFavorite = onToggleFavorite,
                        onInspectTrack = onInspectTrack,
                    )
                }
            }
        }
    }
}

@Composable
private fun YtMusicBrowseContent(
    ytMusicEnabled: Boolean,
    ytHomeFeed: YtHomeFeedState,
    activeTrackId: String?,
    favoriteTrackIds: Set<String>,
    isStartingRadio: Boolean,
    ytActionError: String?,
    onRefreshYtHome: () -> Unit,
    onOpenServerSettings: () -> Unit,
    onClearYtActionError: () -> Unit,
    onPlayYtTracks: (List<Track>, Int, String) -> Unit,
    onStartYtRadio: (String?, String?, String, Track?) -> Unit,
    onOpenYtBrowse: (String) -> Unit,
    onToggleFavorite: (Track) -> Unit,
    onInspectTrack: (Track) -> Unit,
) {
    val hasAnyContent = ytHomeFeed.shelves.isNotEmpty() ||
        ytHomeFeed.chartsShelves.isNotEmpty() ||
        ytHomeFeed.newReleaseShelves.isNotEmpty()

    Column(modifier = Modifier.fillMaxSize()) {
        if ((ytHomeFeed.isLoading && hasAnyContent) || isStartingRadio) {
            LinearProgressIndicator(
                color = MaterialTheme.colorScheme.primary,
                trackColor = AstralColors.ScrubberInactive,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp),
            )
        }

        when {
            !ytMusicEnabled -> {
                AstralEmptyState(
                    title = "YouTube Music nonaktif",
                    reason = "Aktifkan YouTube Music Terintegrasi di Pengaturan > Sumber Online.",
                    actionLabel = "Buka Pengaturan",
                    onAction = onOpenServerSettings,
                    icon = Icons.Rounded.CloudOff,
                )
            }
            ytHomeFeed.isLoading && !hasAnyContent -> {
                AstralLoadingState(
                    title = "Memuat YouTube Music",
                    detail = "Mengambil beranda, tangga lagu, dan rilisan baru tanpa perlu login.",
                )
            }
            ytHomeFeed.errorMessage != null && !hasAnyContent -> {
                AstralErrorState(
                    title = "Gagal memuat YouTube Music",
                    message = ytHomeFeed.errorMessage,
                    retryLabel = "Coba Lagi",
                    onRetry = onRefreshYtHome,
                )
            }
            !hasAnyContent -> {
                AstralEmptyState(
                    title = "Feed YouTube Music kosong",
                    reason = "Muat ulang untuk mengambil pilihan cepat, tangga lagu, dan rilisan baru.",
                    actionLabel = "Muat Ulang",
                    onAction = onRefreshYtHome,
                    icon = Icons.Rounded.CloudSync,
                )
            }
            else -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = AstralSpacing.Xxl + LocalAstralBottomBarPadding.current),
                    verticalArrangement = Arrangement.spacedBy(AstralSpacing.Sm),
                ) {
                    val bannerError = ytActionError ?: ytHomeFeed.errorMessage
                    if (!bannerError.isNullOrBlank()) {
                        item(key = "yt_home_error_banner") {
                            AstralSurfaceCard(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = AstralSpacing.ScreenHorizontal),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = bannerError,
                                        style = AstralTypography.SubtitleMeta.copy(color = AstralColors.Error),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    TextButton(
                                        onClick = {
                                            if (ytActionError != null) {
                                                onClearYtActionError()
                                            } else {
                                                onRefreshYtHome()
                                            }
                                        },
                                        modifier = Modifier.defaultMinSize(minHeight = AstralSpacing.MinTouchTarget),
                                    ) {
                                        Text(
                                            text = if (ytActionError != null) "Tutup" else "Ulangi",
                                            style = AstralTypography.TechBadgeMono,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    val groups = listOf(
                        "BERANDA" to ytHomeFeed.shelves,
                        "TANGGA LAGU" to ytHomeFeed.chartsShelves,
                        "RILISAN BARU" to ytHomeFeed.newReleaseShelves,
                    )
                    groups.forEach { (groupLabel, shelves) ->
                        if (shelves.isNotEmpty()) {
                            item(key = "yt_group_$groupLabel") {
                                Text(
                                    text = groupLabel,
                                    style = AstralTypography.TechBadgeMono,
                                    modifier = Modifier.padding(
                                        start = AstralSpacing.ScreenHorizontal,
                                        end = AstralSpacing.ScreenHorizontal,
                                        top = AstralSpacing.Md,
                                    ),
                                )
                            }
                            shelves.forEachIndexed { shelfIdx, shelf ->
                                val shelfTracks = shelf.items.mapNotNull { item ->
                                    InnerTubeParser.shelfItemToTrack(item)
                                        ?.let { track -> track.copy(isFavorite = track.id in favoriteTrackIds) }
                                }
                                if (shelf.isListLayout && shelfTracks.isNotEmpty()) {
                                    item(key = "yt_list_hdr_${groupLabel}_$shelfIdx") {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(
                                                    start = AstralSpacing.ScreenHorizontal,
                                                    end = AstralSpacing.Sm,
                                                    top = AstralSpacing.Sm,
                                                ),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                        ) {
                                            Text(
                                                text = shelf.title.uppercase(),
                                                style = AstralTypography.TechBadgeMono,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f),
                                            )
                                            TextButton(
                                                onClick = {
                                                    onPlayYtTracks(shelfTracks, 0, shelf.title.uppercase())
                                                },
                                                modifier = Modifier.defaultMinSize(minHeight = AstralSpacing.MinTouchTarget),
                                            ) {
                                                Text("Putar Semua", style = AstralTypography.TechBadgeMono)
                                            }
                                        }
                                    }
                                    val visibleTracks = shelfTracks.take(8)
                                    itemsIndexed(
                                        items = visibleTracks,
                                        key = { rowIdx, track ->
                                            "yt_list_row_${groupLabel}_${shelfIdx}_${rowIdx}_${track.id}"
                                        },
                                        contentType = { _, _ -> "track_row" },
                                    ) { rowIdx, track ->
                                        TrackRow(
                                            track = track,
                                            isActiveTrack = track.id == activeTrackId,
                                            onClick = {
                                                onPlayYtTracks(shelfTracks, rowIdx, shelf.title.uppercase())
                                            },
                                            onToggleFavorite = { onToggleFavorite(track) },
                                            onMoreClick = { onInspectTrack(track) },
                                        )
                                    }
                                } else if (shelf.items.isNotEmpty()) {
                                    item(key = "yt_shelf_${groupLabel}_$shelfIdx") {
                                        YtShelfSection(
                                            shelf = shelf,
                                            activeTrackId = activeTrackId,
                                            onItemClick = { item ->
                                                handleYtShelfItemClick(
                                                    item = item,
                                                    shelfTracks = shelfTracks,
                                                    shelfLabel = shelf.title.uppercase(),
                                                    favoriteIds = favoriteTrackIds,
                                                    onPlayTracks = onPlayYtTracks,
                                                    onStartRadio = onStartYtRadio,
                                                    onOpenBrowse = onOpenYtBrowse,
                                                )
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
