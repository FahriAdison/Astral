package com.fahriadison.astral.feature.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fahriadison.astral.core.designsystem.AstralColors
import com.fahriadison.astral.core.designsystem.AstralEmptyState
import com.fahriadison.astral.core.designsystem.AstralFilterChip
import com.fahriadison.astral.core.designsystem.AstralGlassTokens
import com.fahriadison.astral.core.designsystem.AstralIconButton
import com.fahriadison.astral.core.designsystem.AstralPermissionState
import com.fahriadison.astral.core.designsystem.AstralSecondaryButton
import com.fahriadison.astral.core.designsystem.AstralShapeTokens
import com.fahriadison.astral.core.designsystem.AstralSpacing
import com.fahriadison.astral.core.designsystem.AstralSurfaceCard
import com.fahriadison.astral.core.designsystem.AstralTypography
import com.fahriadison.astral.core.designsystem.LocalAstralBottomBarPadding
import com.fahriadison.astral.core.designsystem.LocalAstralVisualStyle
import com.fahriadison.astral.core.model.AlbumSummary
import com.fahriadison.astral.core.model.ArtistSummary
import com.fahriadison.astral.core.model.AstralVisualStyle
import com.fahriadison.astral.core.model.YtSearchFilter
import com.fahriadison.astral.core.model.YtShelfItem
import com.fahriadison.astral.feature.library.AstralUiState
import com.fahriadison.astral.feature.library.AstralViewModel
import com.fahriadison.astral.feature.library.TrackArtworkThumbnail
import com.fahriadison.astral.feature.library.TrackDetailSheet
import com.fahriadison.astral.feature.library.TrackRow
import com.fahriadison.astral.feature.library.YtShelfMediaCard
import com.fahriadison.astral.feature.library.handleYtShelfItemClick
import kotlinx.coroutines.delay

@Composable
fun SearchScreen(
    uiState: AstralUiState,
    viewModel: AstralViewModel,
    activeTrackId: String?,
    onRequestPermission: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onOpenAlbum: (String) -> Unit,
    onOpenArtist: (String) -> Unit,
    modifier: Modifier = Modifier,
    onOpenYtBrowse: (String) -> Unit = {},
) {
    var selectedTrackId by rememberSaveable { mutableStateOf<String?>(null) }
    val ytSearchState by viewModel.ytSearchState.collectAsStateWithLifecycle()
    val selectedYtFilter by viewModel.ytSearchFilter.collectAsStateWithLifecycle()
    val isStartingRadio by viewModel.isStartingRadio.collectAsStateWithLifecycle()
    val ytActionError by viewModel.ytActionError.collectAsStateWithLifecycle()
    val ytEnabled = uiState.preferences.ytMusicEnabled
    val favoriteIds = remember(uiState.favoriteTracks) { uiState.favoriteTracks.map { it.id }.toSet() }

    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = AstralSpacing.ScreenHorizontal,
                    vertical = AstralSpacing.Md,
                ),
        ) {
            Text(
                text = "Search",
                style = AstralTypography.DisplayTitle,
            )
            val subtitle = buildList {
                if (uiState.hasAudioPermission) {
                    add("${uiState.allTracks.size} LAGU")
                    add("${uiState.albums.size} ALBUM")
                }
                if (ytEnabled) {
                    add("YOUTUBE MUSIC")
                }
            }.joinToString(" · ")
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = AstralTypography.TechBadgeMono,
                )
            }
        }

        if (!uiState.hasAudioPermission && !ytEnabled) {
            AstralPermissionState(
                permanentlyDenied = uiState.isAudioPermissionPermanentlyDenied,
                onGrantPermission = onRequestPermission,
                onOpenSettings = onOpenAppSettings,
            )
            return
        }

        val isLiquid = LocalAstralVisualStyle.current == AstralVisualStyle.LIQUID_GLASS
        val searchBg = if (isLiquid) AstralGlassTokens.PanelSurface else AstralColors.Surface1
        val unfocusedBorder = if (isLiquid) AstralGlassTokens.SpecularMid else AstralColors.BorderSubtle
        val latestVmQuery by rememberUpdatedState(uiState.instantSearchQuery)
        var searchFieldValue by rememberSaveable(stateSaver = TextFieldValue.Saver) {
            mutableStateOf(
                TextFieldValue(
                    text = uiState.instantSearchQuery,
                    selection = TextRange(uiState.instantSearchQuery.length),
                ),
            )
        }
        val clearSearch = {
            searchFieldValue = TextFieldValue("")
            viewModel.updateInstantSearchQuery("")
        }

        LaunchedEffect(searchFieldValue.text) {
            val targetText = searchFieldValue.text
            if (targetText.isEmpty()) {
                if (latestVmQuery.isNotEmpty()) {
                    viewModel.updateInstantSearchQuery("")
                }
            } else if (targetText != latestVmQuery) {
                delay(120L)
                viewModel.updateInstantSearchQuery(targetText)
            }
        }

        OutlinedTextField(
            value = searchFieldValue,
            onValueChange = { next -> searchFieldValue = next },
            placeholder = {
                Text(
                    text = if (ytEnabled) {
                        "Cari lagu, album, artis lokal atau YouTube Music"
                    } else {
                        "Cari lagu, album, atau artis"
                    },
                    style = AstralTypography.SubtitleMeta,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = null,
                    tint = AstralColors.TextSecondary,
                )
            },
            trailingIcon = if (searchFieldValue.text.isNotEmpty()) {
                {
                    AstralIconButton(
                        icon = Icons.Rounded.Close,
                        contentDescription = "Bersihkan pencarian",
                        tint = AstralColors.TextSecondary,
                        onClick = clearSearch,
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
                .padding(horizontal = AstralSpacing.ScreenHorizontal),
        )

        if (ytEnabled) {
            Spacer(modifier = Modifier.height(AstralSpacing.Sm))
            LazyRow(
                contentPadding = PaddingValues(horizontal = AstralSpacing.ScreenHorizontal),
                horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Sm),
            ) {
                items(
                    items = YtSearchFilter.entries,
                    key = { "yt_filter_${it.name}" },
                ) { filter ->
                    AstralFilterChip(
                        label = filter.label,
                        selected = selectedYtFilter == filter,
                        onClick = { viewModel.selectYtSearchFilter(filter) },
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(AstralSpacing.Md))

        val query = uiState.instantSearchQuery.trim()
        val results = uiState.searchResults
        val ytPage = ytSearchState.page
        val liveYtTracks = remember(ytPage.tracks, favoriteIds) {
            ytPage.tracks.map { it.copy(isFavorite = it.id in favoriteIds) }
        }
        val liveLocalTracks = remember(results.tracks, favoriteIds) {
            results.tracks.map { it.copy(isFavorite = it.id in favoriteIds) }
        }
        val showLocalEmptyOnly = !ytEnabled && results.isEmpty
        val ytSettledEmpty = ytEnabled &&
            query.length >= 2 &&
            ytSearchState.query == query &&
            !ytSearchState.isLoading &&
            ytSearchState.errorMessage == null &&
            ytSearchState.hasSearched &&
            ytPage.isEmpty

        when {
            query.isEmpty() -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(
                            start = AstralSpacing.Xxl,
                            end = AstralSpacing.Xxl,
                            top = AstralSpacing.Lg,
                            bottom = AstralSpacing.Lg + LocalAstralBottomBarPadding.current,
                        ),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = AstralColors.TextSecondary,
                        modifier = Modifier.size(36.dp),
                    )
                    Spacer(modifier = Modifier.height(AstralSpacing.Md))
                    Text(
                        text = if (ytEnabled) "Pencarian terpadu lokal & online" else "Pencarian lokal instan",
                        style = AstralTypography.TrackTitleLarge,
                    )
                    Spacer(modifier = Modifier.height(AstralSpacing.Xs))
                    Text(
                        text = if (ytEnabled) {
                            "Temukan koleksi lokal dengan pencocokan cepat sekaligus katalog YouTube Music dalam satu kolom."
                        } else {
                            "Ketik judul lagu, nama artis, atau album dengan toleransi salah ketik ringan."
                        },
                        style = AstralTypography.SubtitleMeta,
                    )
                    if (!uiState.hasAudioPermission) {
                        Spacer(modifier = Modifier.height(AstralSpacing.Lg))
                        AstralSecondaryButton(
                            text = if (uiState.isAudioPermissionPermanentlyDenied) {
                                "Buka Pengaturan Izin Audio"
                            } else {
                                "Izinkan Akses Audio Lokal"
                            },
                            onClick = if (uiState.isAudioPermissionPermanentlyDenied) {
                                onOpenAppSettings
                            } else {
                                onRequestPermission
                            },
                        )
                    }
                }
            }
            showLocalEmptyOnly || (results.isEmpty && ytSettledEmpty) -> {
                AstralEmptyState(
                    title = "Tidak ada kecocokan",
                    reason = "Tidak ditemukan hasil yang cocok dengan \"$query\".",
                    actionLabel = "Reset Pencarian",
                    onAction = clearSearch,
                    icon = Icons.Rounded.Search,
                )
            }
            else -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = AstralSpacing.Xxl + LocalAstralBottomBarPadding.current),
                    verticalArrangement = Arrangement.spacedBy(AstralSpacing.ListItemGap),
                ) {
                    if (!ytActionError.isNullOrBlank()) {
                        item(key = "yt_search_action_error") {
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
                    }

                    if (results.artists.isNotEmpty()) {
                        item(key = "artists_header") {
                            SectionLabel(text = "ARTIS LOKAL (${results.artists.size})", isFirst = true)
                        }
                        item(key = "artists_row") {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = AstralSpacing.ScreenHorizontal),
                                horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Sm),
                            ) {
                                items(
                                    items = results.artists,
                                    key = { "search_artist:${it.name}" },
                                ) { artist ->
                                    SearchArtistChip(
                                        artist = artist,
                                        onClick = { onOpenArtist(artist.name) },
                                    )
                                }
                            }
                        }
                    }

                    if (results.albums.isNotEmpty()) {
                        item(key = "albums_header") {
                            SectionLabel(
                                text = "ALBUM LOKAL (${results.albums.size})",
                                isFirst = results.artists.isEmpty(),
                            )
                        }
                        item(key = "albums_row") {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = AstralSpacing.ScreenHorizontal),
                                horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Md),
                            ) {
                                items(
                                    items = results.albums,
                                    key = { "search_album:${it.albumId}" },
                                ) { album ->
                                    SearchAlbumTile(
                                        album = album,
                                        onClick = { onOpenAlbum(album.albumId) },
                                    )
                                }
                            }
                        }
                    }

                    if (liveLocalTracks.isNotEmpty()) {
                        item(key = "tracks_header") {
                            SectionLabel(
                                text = "LAGU LOKAL (${liveLocalTracks.size})",
                                isFirst = results.artists.isEmpty() && results.albums.isEmpty(),
                            )
                        }
                        itemsIndexed(
                            items = liveLocalTracks,
                            key = { _, track -> "search_track:${track.id}" },
                            contentType = { _, _ -> "track_row" },
                        ) { index, track ->
                            TrackRow(
                                track = track,
                                isActiveTrack = track.id == activeTrackId,
                                onClick = {
                                    viewModel.playTracks(liveLocalTracks, index, "SEARCH")
                                },
                                onToggleFavorite = { viewModel.toggleFavorite(track) },
                                onMoreClick = { selectedTrackId = track.id },
                            )
                        }
                    }

                    if (ytEnabled) {
                        item(key = "yt_search_header") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(
                                        start = AstralSpacing.ScreenHorizontal,
                                        end = AstralSpacing.ScreenHorizontal,
                                        top = if (results.isEmpty) AstralSpacing.Sm else AstralSpacing.SectionTop - AstralSpacing.ListItemGap,
                                        bottom = AstralSpacing.Xs,
                                    ),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "YOUTUBE MUSIC",
                                    style = AstralTypography.TechBadgeMono,
                                )
                                if (ytSearchState.isLoading || isStartingRadio) {
                                    CircularProgressIndicator(
                                        color = MaterialTheme.colorScheme.primary,
                                        trackColor = AstralColors.ScrubberInactive,
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(14.dp),
                                    )
                                }
                            }
                        }

                        when {
                            query.length < 2 -> {
                                item(key = "yt_search_short_query") {
                                    AstralSurfaceCard(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = AstralSpacing.ScreenHorizontal),
                                    ) {
                                        Text(
                                            text = "Ketik minimal 2 karakter untuk mencari di YouTube Music.",
                                            style = AstralTypography.SubtitleMeta,
                                        )
                                    }
                                }
                            }
                            ytSearchState.isLoading && ytPage.isEmpty -> {
                                item(key = "yt_search_loading") {
                                    AstralSurfaceCard(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = AstralSpacing.ScreenHorizontal),
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Md),
                                        ) {
                                            CircularProgressIndicator(
                                                color = MaterialTheme.colorScheme.primary,
                                                trackColor = AstralColors.ScrubberInactive,
                                                strokeWidth = 2.dp,
                                                modifier = Modifier.size(20.dp),
                                            )
                                            Text(
                                                text = "Mencari \"$query\" di YouTube Music...",
                                                style = AstralTypography.SubtitleMeta,
                                            )
                                        }
                                    }
                                }
                            }
                            ytSearchState.errorMessage != null && ytPage.isEmpty -> {
                                item(key = "yt_search_error") {
                                    AstralSurfaceCard(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = AstralSpacing.ScreenHorizontal),
                                    ) {
                                        Text(
                                            text = ytSearchState.errorMessage.orEmpty(),
                                            style = AstralTypography.SubtitleMeta.copy(color = AstralColors.Error),
                                        )
                                        Spacer(modifier = Modifier.height(AstralSpacing.Sm))
                                        AstralSecondaryButton(
                                            text = "Coba Lagi",
                                            onClick = { viewModel.retryYtSearch() },
                                        )
                                    }
                                }
                            }
                            ytSearchState.hasSearched && ytPage.isEmpty -> {
                                item(key = "yt_search_empty") {
                                    AstralSurfaceCard(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = AstralSpacing.ScreenHorizontal),
                                    ) {
                                        Text(
                                            text = "Tidak ada hasil YouTube Music untuk \"$query\" (${ytSearchState.filter.label}).",
                                            style = AstralTypography.SubtitleMeta,
                                        )
                                    }
                                }
                            }
                            else -> {
                                if (ytPage.artists.isNotEmpty()) {
                                    item(key = "yt_artists_header") {
                                        SectionLabel(text = "ARTIS YOUTUBE MUSIC (${ytPage.artists.size})", isFirst = true)
                                    }
                                    item(key = "yt_artists_row") {
                                        LazyRow(
                                            contentPadding = PaddingValues(horizontal = AstralSpacing.ScreenHorizontal),
                                            horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Sm),
                                        ) {
                                            items(
                                                items = ytPage.artists,
                                                key = { "yt_artist:${it.id}" },
                                            ) { artistItem ->
                                                SearchYtArtistChip(
                                                    item = artistItem,
                                                    onClick = {
                                                        artistItem.browseId?.let(onOpenYtBrowse)
                                                    },
                                                )
                                            }
                                        }
                                    }
                                }

                                val collectionItems = ytPage.albums + ytPage.playlists
                                if (collectionItems.isNotEmpty()) {
                                    item(key = "yt_collections_header") {
                                        SectionLabel(
                                            text = "ALBUM & PLAYLIST (${collectionItems.size})",
                                            isFirst = ytPage.artists.isEmpty(),
                                        )
                                    }
                                    item(key = "yt_collections_row") {
                                        LazyRow(
                                            contentPadding = PaddingValues(horizontal = AstralSpacing.ScreenHorizontal),
                                            horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Md),
                                        ) {
                                            itemsIndexed(
                                                items = collectionItems,
                                                key = { idx, item -> "yt_col_${idx}_${item.id}" },
                                            ) { _, item ->
                                                YtShelfMediaCard(
                                                    item = item,
                                                    isActive = false,
                                                    onClick = {
                                                        handleYtShelfItemClick(
                                                            item = item,
                                                            shelfTracks = liveYtTracks,
                                                            shelfLabel = "PENCARIAN YT",
                                                            favoriteIds = favoriteIds,
                                                            onPlayTracks = viewModel::playYtTracks,
                                                            onStartRadio = viewModel::startYtRadio,
                                                            onOpenBrowse = onOpenYtBrowse,
                                                        )
                                                    },
                                                )
                                            }
                                        }
                                    }
                                }

                                if (liveYtTracks.isNotEmpty()) {
                                    item(key = "yt_tracks_header") {
                                        SectionLabel(
                                            text = "LAGU YOUTUBE MUSIC (${liveYtTracks.size})",
                                            isFirst = ytPage.artists.isEmpty() && collectionItems.isEmpty(),
                                        )
                                    }
                                    itemsIndexed(
                                        items = liveYtTracks,
                                        key = { index, track -> "yt_search_track:${index}:${track.id}" },
                                        contentType = { _, _ -> "track_row" },
                                    ) { index, track ->
                                        TrackRow(
                                            track = track,
                                            isActiveTrack = track.id == activeTrackId,
                                            onClick = {
                                                viewModel.playYtWithRadio(liveYtTracks, index, "PENCARIAN YT")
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
        }
    }

    val selectedTrack = remember(
        selectedTrackId,
        ytSearchState.page.tracks,
        uiState.searchResults.tracks,
        uiState.allTracks,
        favoriteIds,
    ) {
        selectedTrackId?.let { id ->
            val found = ytSearchState.page.tracks.find { it.id == id }
                ?: uiState.searchResults.tracks.find { it.id == id }
                ?: uiState.allTracks.find { it.id == id }
            found?.copy(isFavorite = found.id in favoriteIds || found.isFavorite)
        }
    }
    if (selectedTrack != null) {
        val isYt = selectedTrack.isYouTubeMusic
        val list = if (isYt) {
            val ytList = ytSearchState.page.tracks.map { it.copy(isFavorite = it.id in favoriteIds) }
            if (ytList.any { it.id == selectedTrack.id }) ytList else listOf(selectedTrack)
        } else {
            uiState.searchResults.tracks.ifEmpty { uiState.allTracks }
        }
        val idx = list.indexOfFirst { it.id == selectedTrack.id }.coerceAtLeast(0)
        TrackDetailSheet(
            track = selectedTrack,
            playlists = if (selectedTrack.isOnline) emptyList() else uiState.playlists,
            onDismiss = { selectedTrackId = null },
            onPlayNow = {
                if (isYt) {
                    viewModel.playYtWithRadio(list, idx, "PENCARIAN YT")
                } else {
                    viewModel.playTracks(list, idx, "SEARCH")
                }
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
private fun SearchYtArtistChip(
    item: YtShelfItem,
    onClick: () -> Unit,
) {
    AstralSurfaceCard(
        onClick = onClick,
        contentPadding = PaddingValues(
            horizontal = AstralSpacing.Md,
            vertical = AstralSpacing.Sm,
        ),
        modifier = Modifier
            .widthIn(max = 260.dp)
            .defaultMinSize(minHeight = AstralSpacing.MinTouchTarget),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Sm),
        ) {
            TrackArtworkThumbnail(
                artworkUri = item.artworkUrl,
                contentDescription = item.title,
                modifier = Modifier.size(32.dp),
            )
            Column {
                Text(
                    text = item.title,
                    style = AstralTypography.TrackTitleList,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = item.subtitle.ifBlank { "Artis YouTube Music" },
                    style = AstralTypography.TechBadgeMono,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun SectionLabel(
    text: String,
    isFirst: Boolean = false,
) {
    Text(
        text = text,
        style = AstralTypography.TechBadgeMono,
        modifier = Modifier.padding(
            start = AstralSpacing.ScreenHorizontal,
            end = AstralSpacing.ScreenHorizontal,
            top = if (isFirst) AstralSpacing.Sm else AstralSpacing.SectionTop - AstralSpacing.ListItemGap,
            bottom = AstralSpacing.SectionContentGap - AstralSpacing.ListItemGap,
        ),
    )
}

@Composable
private fun SearchArtistChip(
    artist: ArtistSummary,
    onClick: () -> Unit,
) {
    AstralSurfaceCard(
        onClick = onClick,
        contentPadding = PaddingValues(
            horizontal = AstralSpacing.Md,
            vertical = AstralSpacing.Sm,
        ),
        modifier = Modifier
            .widthIn(max = 260.dp)
            .defaultMinSize(minHeight = AstralSpacing.MinTouchTarget),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Sm),
        ) {
            Icon(
                imageVector = Icons.Rounded.Person,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
            Column {
                Text(
                    text = artist.name,
                    style = AstralTypography.TrackTitleList,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${artist.albumCount} album · ${artist.tracks.size} lagu",
                    style = AstralTypography.TechBadgeMono,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun SearchAlbumTile(
    album: AlbumSummary,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .width(136.dp)
            .clip(RoundedCornerShape(AstralShapeTokens.ArtworkCorner))
            .clickable(onClick = onClick),
    ) {
        TrackArtworkThumbnail(
            artworkUri = album.artworkUri,
            contentDescription = "${album.name} album art",
            modifier = Modifier.size(136.dp),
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
