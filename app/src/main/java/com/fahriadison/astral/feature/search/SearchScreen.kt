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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import com.fahriadison.astral.core.designsystem.AstralColors
import com.fahriadison.astral.core.designsystem.AstralEmptyState
import com.fahriadison.astral.core.designsystem.AstralGlassTokens
import com.fahriadison.astral.core.designsystem.AstralIconButton
import com.fahriadison.astral.core.designsystem.AstralPermissionState
import com.fahriadison.astral.core.designsystem.AstralShapeTokens
import com.fahriadison.astral.core.designsystem.AstralSpacing
import com.fahriadison.astral.core.designsystem.AstralSurfaceCard
import com.fahriadison.astral.core.designsystem.AstralTypography
import com.fahriadison.astral.core.designsystem.LocalAstralBottomBarPadding
import com.fahriadison.astral.core.designsystem.LocalAstralVisualStyle
import com.fahriadison.astral.core.model.AlbumSummary
import com.fahriadison.astral.core.model.ArtistSummary
import com.fahriadison.astral.core.model.AstralVisualStyle
import com.fahriadison.astral.feature.library.AstralUiState
import com.fahriadison.astral.feature.library.AstralViewModel
import com.fahriadison.astral.feature.library.TrackArtworkThumbnail
import com.fahriadison.astral.feature.library.TrackDetailSheet
import com.fahriadison.astral.feature.library.TrackRow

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
) {
    var selectedTrackId by rememberSaveable { mutableStateOf<String?>(null) }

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
            if (uiState.hasAudioPermission) {
                Text(
                    text = "${uiState.allTracks.size} LAGU · ${uiState.albums.size} ALBUM · ${uiState.artists.size} ARTIS",
                    style = AstralTypography.TechBadgeMono,
                )
            }
        }

        if (!uiState.hasAudioPermission && uiState.allOnlineTracks.isEmpty()) {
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

        OutlinedTextField(
            value = uiState.instantSearchQuery,
            onValueChange = { viewModel.updateInstantSearchQuery(it) },
            placeholder = {
                Text(
                    text = "Cari lagu, album, atau artis",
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
            trailingIcon = if (uiState.instantSearchQuery.isNotEmpty()) {
                {
                    AstralIconButton(
                        icon = Icons.Rounded.Close,
                        contentDescription = "Bersihkan pencarian",
                        tint = AstralColors.TextSecondary,
                        onClick = { viewModel.updateInstantSearchQuery("") },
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

        Spacer(modifier = Modifier.height(AstralSpacing.Md))

        val query = uiState.instantSearchQuery.trim()
        val results = uiState.searchResults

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
                        text = "Pencarian lokal instan",
                        style = AstralTypography.TrackTitleLarge,
                    )
                    Spacer(modifier = Modifier.height(AstralSpacing.Xs))
                    Text(
                        text = "Ketik judul lagu, nama artis, atau album dengan toleransi salah ketik ringan.",
                        style = AstralTypography.SubtitleMeta,
                    )
                }
            }
            results.isEmpty -> {
                AstralEmptyState(
                    title = "Tidak ada kecocokan",
                    reason = "Tidak ditemukan lagu, album, atau artis yang cocok dengan \"$query\".",
                    actionLabel = "Reset Pencarian",
                    onAction = { viewModel.updateInstantSearchQuery("") },
                    icon = Icons.Rounded.Search,
                )
            }
            else -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = AstralSpacing.Xxl + LocalAstralBottomBarPadding.current),
                    verticalArrangement = Arrangement.spacedBy(AstralSpacing.ListItemGap),
                ) {
                    if (results.artists.isNotEmpty()) {
                        item(key = "artists_header") {
                            SectionLabel(text = "ARTISTS (${results.artists.size})", isFirst = true)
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
                                text = "ALBUMS (${results.albums.size})",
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

                    if (results.tracks.isNotEmpty()) {
                        item(key = "tracks_header") {
                            SectionLabel(
                                text = "TRACKS (${results.tracks.size})",
                                isFirst = results.artists.isEmpty() && results.albums.isEmpty(),
                            )
                        }
                        itemsIndexed(
                            items = results.tracks,
                            key = { _, track -> "search_track:${track.id}" },
                        ) { index, track ->
                            TrackRow(
                                track = track,
                                isActiveTrack = track.id == activeTrackId,
                                onClick = {
                                    viewModel.playTracks(results.tracks, index, "SEARCH")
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

    val selectedTrack = remember(
        selectedTrackId,
        uiState.searchResults.tracks,
        uiState.allTracks,
        uiState.allOnlineTracks,
    ) {
        selectedTrackId?.let { id ->
            uiState.searchResults.tracks.find { it.id == id }
                ?: uiState.allTracks.find { it.id == id }
                ?: uiState.allOnlineTracks.find { it.id == id }
        }
    }
    if (selectedTrack != null) {
        val list = uiState.searchResults.tracks.ifEmpty { uiState.allTracks + uiState.allOnlineTracks }
        val idx = list.indexOfFirst { it.id == selectedTrack.id }.coerceAtLeast(0)
        TrackDetailSheet(
            track = selectedTrack,
            playlists = uiState.playlists,
            onDismiss = { selectedTrackId = null },
            onPlayNow = { viewModel.playTracks(list, idx, "SEARCH") },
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
        modifier = Modifier.defaultMinSize(minHeight = AstralSpacing.MinTouchTarget),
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
                )
                Text(
                    text = "${artist.albumCount} album · ${artist.tracks.size} lagu",
                    style = AstralTypography.TechBadgeMono,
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
