package com.fahriadison.astral.feature.search

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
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
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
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
import com.fahriadison.astral.core.model.Track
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
    val searchSuggestions by viewModel.searchSuggestions.collectAsStateWithLifecycle()
    val isStartingRadio by viewModel.isStartingRadio.collectAsStateWithLifecycle()
    val ytActionError by viewModel.ytActionError.collectAsStateWithLifecycle()
    val ytEnabled = uiState.preferences.ytMusicEnabled
    val favoriteIds = remember(uiState.favoriteTracks) { uiState.favoriteTracks.map { it.id }.toSet() }
    val focusManager = LocalFocusManager.current
    var isSearchFocused by remember { mutableStateOf(false) }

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
        val applySearchTerm: (String) -> Unit = { term ->
            val trimmed = term.trim()
            searchFieldValue = TextFieldValue(
                text = trimmed,
                selection = TextRange(trimmed.length),
            )
            viewModel.updateInstantSearchQuery(trimmed)
            viewModel.recordSearchQuery(trimmed)
            focusManager.clearFocus()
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
                        "Cari lagu, video, album, atau YouTube Music"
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
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(
                onSearch = {
                    val trimmed = searchFieldValue.text.trim()
                    viewModel.updateInstantSearchQuery(trimmed)
                    viewModel.recordSearchQuery(trimmed)
                    focusManager.clearFocus()
                },
            ),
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
                .onFocusChanged { isSearchFocused = it.isFocused }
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
        val liveYtVideos = remember(ytPage.videos, favoriteIds) {
            ytPage.videos.map { it.copy(isFavorite = it.id in favoriteIds) }
        }
        val liveLocalTracks = remember(results.tracks, favoriteIds) {
            results.tracks.map { it.copy(isFavorite = it.id in favoriteIds) }
        }
        val showLocalEmptyOnly = !ytEnabled && results.isEmpty
        val showSuggestionsBlock = isSearchFocused && ytEnabled && query.length >= 2 && searchSuggestions.isNotEmpty()
        val ytSettledEmpty = ytEnabled &&
            query.length >= 2 &&
            ytSearchState.query == query &&
            !ytSearchState.isLoading &&
            ytSearchState.errorMessage == null &&
            ytSearchState.hasSearched &&
            ytPage.isEmpty
        val searchHistory = uiState.preferences.searchHistory

        when {
            query.isEmpty() -> {
                if (searchHistory.isNotEmpty()) {
                    SearchHistoryList(
                        history = searchHistory,
                        hasAudioPermission = uiState.hasAudioPermission,
                        isAudioPermissionPermanentlyDenied = uiState.isAudioPermissionPermanentlyDenied,
                        onSelectQuery = applySearchTerm,
                        onRemoveQuery = viewModel::removeSearchHistoryItem,
                        onClearAll = viewModel::clearSearchHistory,
                        onRequestPermission = onRequestPermission,
                        onOpenAppSettings = onOpenAppSettings,
                    )
                } else {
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
                                "Temukan koleksi lokal sekaligus lagu, video, album, artis, dan playlist YouTube Music."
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
            }
            showLocalEmptyOnly || (results.isEmpty && ytSettledEmpty && !showSuggestionsBlock) -> {
                AstralEmptyState(
                    title = "Tidak ada kecocokan",
                    reason = "Tidak ditemukan hasil yang cocok dengan \"$query\".",
                    actionLabel = "Reset Pencarian",
                    onAction = clearSearch,
                    icon = Icons.Rounded.Search,
                )
            }
            else -> {
                val listState = rememberLazyListState()
                val settledToken = ytPage.continuationToken?.takeIf {
                    selectedYtFilter != YtSearchFilter.ALL &&
                        query == searchFieldValue.text.trim() &&
                        ytSearchState.query == query &&
                        ytSearchState.filter == selectedYtFilter &&
                        !ytSearchState.isLoading
                }
                LaunchedEffect(
                    listState,
                    selectedYtFilter,
                    ytSearchState.generation,
                    settledToken,
                    ytSearchState.isLoadingMore,
                    query,
                ) {
                    if (settledToken == null || ytSearchState.isLoadingMore) {
                        return@LaunchedEffect
                    }
                    snapshotFlow {
                        val info = listState.layoutInfo
                        (info.visibleItemsInfo.lastOrNull()?.index ?: -1) to info.totalItemsCount
                    }.collect { (lastIdx, totalCount) ->
                        if (totalCount > 0 && lastIdx >= totalCount - 3) {
                            viewModel.loadMoreYtSearchResults()
                        }
                    }
                }
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = AstralSpacing.Xxl + LocalAstralBottomBarPadding.current),
                    verticalArrangement = Arrangement.spacedBy(AstralSpacing.ListItemGap),
                ) {
                    if (showSuggestionsBlock) {
                        item(key = "yt_suggestions_header") {
                            SectionLabel(text = "SARAN PENCARIAN", isFirst = true)
                        }
                        items(
                            items = searchSuggestions,
                            key = { suggestion -> "yt_suggest:$suggestion" },
                        ) { suggestion ->
                            SearchSuggestionRow(
                                text = suggestion,
                                onClick = { applySearchTerm(suggestion) },
                            )
                        }
                    }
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
                            selectedYtFilter == YtSearchFilter.ALL -> {
                                var needFirstHeader = true
                                if (liveYtTracks.isNotEmpty()) {
                                    val isFirstSection = needFirstHeader
                                    needFirstHeader = false
                                    item(key = "yt_tracks_header") {
                                        SectionLabel(
                                            text = "LAGU YOUTUBE MUSIC (${liveYtTracks.size})",
                                            isFirst = isFirstSection,
                                        )
                                    }
                                    item(key = "yt_tracks_row") {
                                        LazyRow(
                                            contentPadding = PaddingValues(horizontal = AstralSpacing.ScreenHorizontal),
                                            horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Md),
                                        ) {
                                            itemsIndexed(
                                                items = liveYtTracks,
                                                key = { index, track -> "yt_all_song:${index}:${track.id}" },
                                            ) { index, track ->
                                                SearchTrackMediaCard(
                                                    track = track,
                                                    isActive = track.id == activeTrackId,
                                                    onClick = {
                                                        viewModel.recordSearchQuery(query)
                                                        focusManager.clearFocus()
                                                        viewModel.playYtWithRadio(liveYtTracks, index, "PENCARIAN YT")
                                                    },
                                                    onMoreClick = { selectedTrackId = track.id },
                                                )
                                            }
                                        }
                                    }
                                }

                                if (liveYtVideos.isNotEmpty()) {
                                    val isFirstSection = needFirstHeader
                                    needFirstHeader = false
                                    item(key = "yt_videos_header") {
                                        SectionLabel(
                                            text = "VIDEO YOUTUBE MUSIC (${liveYtVideos.size})",
                                            isFirst = isFirstSection,
                                        )
                                    }
                                    item(key = "yt_videos_row") {
                                        LazyRow(
                                            contentPadding = PaddingValues(horizontal = AstralSpacing.ScreenHorizontal),
                                            horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Md),
                                        ) {
                                            itemsIndexed(
                                                items = liveYtVideos,
                                                key = { index, track -> "yt_all_video:${index}:${track.id}" },
                                            ) { index, track ->
                                                SearchTrackMediaCard(
                                                    track = track,
                                                    isActive = track.id == activeTrackId,
                                                    onClick = {
                                                        viewModel.recordSearchQuery(query)
                                                        focusManager.clearFocus()
                                                        viewModel.playYtWithRadio(liveYtVideos, index, "PENCARIAN YT")
                                                    },
                                                    onMoreClick = { selectedTrackId = track.id },
                                                )
                                            }
                                        }
                                    }
                                }

                                if (ytPage.artists.isNotEmpty()) {
                                    val isFirstSection = needFirstHeader
                                    needFirstHeader = false
                                    item(key = "yt_artists_header") {
                                        SectionLabel(
                                            text = "ARTIS YOUTUBE MUSIC (${ytPage.artists.size})",
                                            isFirst = isFirstSection,
                                        )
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
                                                        viewModel.recordSearchQuery(query)
                                                        artistItem.browseId?.let(onOpenYtBrowse)
                                                    },
                                                )
                                            }
                                        }
                                    }
                                }

                                if (ytPage.albums.isNotEmpty()) {
                                    val isFirstSection = needFirstHeader
                                    needFirstHeader = false
                                    item(key = "yt_albums_header") {
                                        SectionLabel(
                                            text = "ALBUM YOUTUBE MUSIC (${ytPage.albums.size})",
                                            isFirst = isFirstSection,
                                        )
                                    }
                                    item(key = "yt_albums_row") {
                                        LazyRow(
                                            contentPadding = PaddingValues(horizontal = AstralSpacing.ScreenHorizontal),
                                            horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Md),
                                        ) {
                                            itemsIndexed(
                                                items = ytPage.albums,
                                                key = { idx, item -> "yt_alb_${idx}_${item.id}" },
                                            ) { _, item ->
                                                YtShelfMediaCard(
                                                    item = item,
                                                    isActive = false,
                                                    onClick = {
                                                        viewModel.recordSearchQuery(query)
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

                                if (ytPage.playlists.isNotEmpty()) {
                                    val isFirstSection = needFirstHeader
                                    item(key = "yt_playlists_header") {
                                        SectionLabel(
                                            text = "PLAYLIST YOUTUBE MUSIC (${ytPage.playlists.size})",
                                            isFirst = isFirstSection,
                                        )
                                    }
                                    item(key = "yt_playlists_row") {
                                        LazyRow(
                                            contentPadding = PaddingValues(horizontal = AstralSpacing.ScreenHorizontal),
                                            horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Md),
                                        ) {
                                            itemsIndexed(
                                                items = ytPage.playlists,
                                                key = { idx, item -> "yt_pl_${idx}_${item.id}" },
                                            ) { _, item ->
                                                YtShelfMediaCard(
                                                    item = item,
                                                    isActive = false,
                                                    onClick = {
                                                        viewModel.recordSearchQuery(query)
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
                            }
                            selectedYtFilter == YtSearchFilter.SONGS || selectedYtFilter == YtSearchFilter.VIDEOS -> {
                                val verticalList = if (selectedYtFilter == YtSearchFilter.VIDEOS) {
                                    liveYtVideos.ifEmpty { liveYtTracks }
                                } else {
                                    liveYtTracks.ifEmpty { liveYtVideos }
                                }
                                if (verticalList.isNotEmpty()) {
                                    item(key = "yt_filtered_tracks_header") {
                                        SectionLabel(
                                            text = "${selectedYtFilter.label.uppercase()} YOUTUBE MUSIC (${verticalList.size})",
                                            isFirst = true,
                                        )
                                    }
                                    itemsIndexed(
                                        items = verticalList,
                                        key = { index, track -> "yt_vert_${selectedYtFilter.name}:${index}:${track.id}" },
                                        contentType = { _, _ -> "track_row" },
                                    ) { index, track ->
                                        TrackRow(
                                            track = track,
                                            isActiveTrack = track.id == activeTrackId,
                                            onClick = {
                                                viewModel.recordSearchQuery(query)
                                                focusManager.clearFocus()
                                                viewModel.playYtWithRadio(verticalList, index, "PENCARIAN YT")
                                            },
                                            onToggleFavorite = { viewModel.toggleFavorite(track) },
                                            onMoreClick = { selectedTrackId = track.id },
                                        )
                                    }
                                }
                            }
                            else -> {
                                val browseItems = when (selectedYtFilter) {
                                    YtSearchFilter.ALBUMS -> ytPage.albums
                                    YtSearchFilter.ARTISTS -> ytPage.artists
                                    YtSearchFilter.PLAYLISTS -> ytPage.playlists
                                    else -> emptyList()
                                }
                                if (browseItems.isNotEmpty()) {
                                    item(key = "yt_filtered_browse_header") {
                                        SectionLabel(
                                            text = "${selectedYtFilter.label.uppercase()} YOUTUBE MUSIC (${browseItems.size})",
                                            isFirst = true,
                                        )
                                    }
                                    itemsIndexed(
                                        items = browseItems,
                                        key = { idx, item -> "yt_vert_browse_${selectedYtFilter.name}_${idx}_${item.id}" },
                                    ) { _, item ->
                                        SearchYtBrowseRow(
                                            item = item,
                                            fallbackLabel = selectedYtFilter.label,
                                            onClick = {
                                                viewModel.recordSearchQuery(query)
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

                        if (ytSearchState.isLoadingMore) {
                            item(key = "yt_search_loading_more") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = AstralSpacing.Md),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    CircularProgressIndicator(
                                        color = MaterialTheme.colorScheme.primary,
                                        trackColor = AstralColors.ScrubberInactive,
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(20.dp),
                                    )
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
        ytSearchState.page.videos,
        uiState.searchResults.tracks,
        uiState.allTracks,
        favoriteIds,
    ) {
        selectedTrackId?.let { id ->
            val found = ytSearchState.page.tracks.find { it.id == id }
                ?: ytSearchState.page.videos.find { it.id == id }
                ?: uiState.searchResults.tracks.find { it.id == id }
                ?: uiState.allTracks.find { it.id == id }
            found?.copy(isFavorite = found.id in favoriteIds || found.isFavorite)
        }
    }
    if (selectedTrack != null) {
        val isYt = selectedTrack.isYouTubeMusic
        val list = if (isYt) {
            val ytCombined = (ytSearchState.page.tracks + ytSearchState.page.videos)
                .map { it.copy(isFavorite = it.id in favoriteIds) }
            if (ytCombined.any { it.id == selectedTrack.id }) ytCombined else listOf(selectedTrack)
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

@Composable
private fun SearchHistoryList(
    history: List<String>,
    hasAudioPermission: Boolean,
    isAudioPermissionPermanentlyDenied: Boolean,
    onSelectQuery: (String) -> Unit,
    onRemoveQuery: (String) -> Unit,
    onClearAll: () -> Unit,
    onRequestPermission: () -> Unit,
    onOpenAppSettings: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = AstralSpacing.Xxl + LocalAstralBottomBarPadding.current),
    ) {
        item(key = "history_header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = AstralSpacing.ScreenHorizontal),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "RIWAYAT PENCARIAN",
                    style = AstralTypography.TechBadgeMono,
                )
                TextButton(
                    onClick = onClearAll,
                    modifier = Modifier.defaultMinSize(minHeight = AstralSpacing.MinTouchTarget),
                ) {
                    Text("Bersihkan semua", style = AstralTypography.TechBadgeMono)
                }
            }
        }
        items(
            items = history,
            key = { item -> "search_hist:$item" },
        ) { item ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 50.dp)
                    .clickable { onSelectQuery(item) }
                    .padding(
                        start = AstralSpacing.ScreenHorizontal,
                        end = AstralSpacing.Xs,
                        top = 4.dp,
                        bottom = 4.dp,
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Rounded.History,
                    contentDescription = null,
                    tint = AstralColors.TextSecondary,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(AstralSpacing.Md))
                Text(
                    text = item,
                    style = AstralTypography.TrackTitleList,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                AstralIconButton(
                    icon = Icons.Rounded.Close,
                    contentDescription = "Hapus riwayat $item",
                    tint = AstralColors.TextSecondary,
                    onClick = { onRemoveQuery(item) },
                )
            }
        }
        if (!hasAudioPermission) {
            item(key = "history_permission_cta") {
                Spacer(modifier = Modifier.height(AstralSpacing.Lg))
                Box(modifier = Modifier.padding(horizontal = AstralSpacing.ScreenHorizontal)) {
                    AstralSecondaryButton(
                        text = if (isAudioPermissionPermanentlyDenied) {
                            "Buka Pengaturan Izin Audio"
                        } else {
                            "Izinkan Akses Audio Lokal"
                        },
                        onClick = if (isAudioPermissionPermanentlyDenied) onOpenAppSettings else onRequestPermission,
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchSuggestionRow(
    text: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 46.dp)
            .clickable(onClick = onClick)
            .padding(
                horizontal = AstralSpacing.ScreenHorizontal,
                vertical = 6.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.Search,
            contentDescription = null,
            tint = AstralColors.TextSecondary,
            modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.width(AstralSpacing.Md))
        Text(
            text = text,
            style = AstralTypography.SubtitleMeta.copy(color = AstralColors.TextPrimary),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun SearchTrackMediaCard(
    track: Track,
    isActive: Boolean,
    onClick: () -> Unit,
    onMoreClick: () -> Unit,
) {
    val shape = RoundedCornerShape(AstralShapeTokens.SurfaceCorner)
    val borderColor = if (isActive) MaterialTheme.colorScheme.primary else AstralColors.BorderSubtle
    Surface(
        modifier = Modifier
            .width(154.dp)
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
                artworkUri = track.artworkUri,
                contentDescription = track.title,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(130.dp),
            )
            Text(
                text = track.title,
                style = AstralTypography.TrackTitleList.copy(
                    color = if (isActive) MaterialTheme.colorScheme.primary else AstralColors.TextPrimary,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = track.artist,
                style = AstralTypography.SubtitleMeta,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Xs),
                ) {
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
                        text = track.formattedDuration(),
                        style = AstralTypography.TechBadgeMono,
                        maxLines = 1,
                    )
                }
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = "Opsi ${track.title}",
                    tint = AstralColors.TextSecondary,
                    modifier = Modifier
                        .size(20.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .clickable(onClick = onMoreClick),
                )
            }
        }
    }
}

@Composable
private fun SearchYtBrowseRow(
    item: YtShelfItem,
    fallbackLabel: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 62.dp)
            .clickable(onClick = onClick)
            .padding(
                horizontal = AstralSpacing.ScreenHorizontal,
                vertical = 6.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TrackArtworkThumbnail(
            artworkUri = item.artworkUrl,
            contentDescription = item.title,
            modifier = Modifier.size(48.dp),
        )
        Spacer(modifier = Modifier.width(AstralSpacing.Md))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = item.title,
                style = AstralTypography.TrackTitleList,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = item.subtitle.ifBlank { fallbackLabel },
                style = AstralTypography.SubtitleMeta,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
