package com.fahriadison.astral.feature.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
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
import com.fahriadison.astral.core.designsystem.AstralEmptyState
import com.fahriadison.astral.core.designsystem.AstralIconButton
import com.fahriadison.astral.core.designsystem.AstralPrimaryButton
import com.fahriadison.astral.core.designsystem.AstralSecondaryButton
import com.fahriadison.astral.core.designsystem.AstralShapeTokens
import com.fahriadison.astral.core.designsystem.AstralSpacing
import com.fahriadison.astral.core.designsystem.AstralTypography
import com.fahriadison.astral.core.designsystem.LocalAstralBottomBarPadding
import com.fahriadison.astral.core.model.AlbumSummary
import com.fahriadison.astral.core.model.ArtistSummary
import com.fahriadison.astral.core.source.LibraryGrouping

@Composable
fun AlbumDetailScreen(
    album: AlbumSummary?,
    uiState: AstralUiState,
    activeTrackId: String?,
    viewModel: AstralViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var selectedTrackId by rememberSaveable { mutableStateOf<String?>(null) }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = AstralSpacing.Xs,
                    end = AstralSpacing.ScreenHorizontal,
                    top = AstralSpacing.Sm,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AstralIconButton(
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "Kembali",
                onClick = onBack,
            )
            Text(
                text = album?.name ?: "Album",
                style = AstralTypography.TrackTitleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (album == null || album.tracks.isEmpty()) {
            AstralEmptyState(
                title = "Album tidak tersedia",
                reason = "Trek di album ini mungkin sudah dipindahkan atau terfilter oleh pengaturan pustaka.",
                actionLabel = "Kembali",
                onAction = onBack,
                icon = Icons.Rounded.Album,
            )
            return
        }

        val sourceLabel = album.name.uppercase()

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = AstralSpacing.Xxl + LocalAstralBottomBarPadding.current),
            verticalArrangement = Arrangement.spacedBy(AstralSpacing.ListItemGap),
        ) {
            item(key = "album_header") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = AstralSpacing.ScreenHorizontal, vertical = AstralSpacing.Md),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    TrackArtworkThumbnail(
                        artworkUri = album.artworkUri,
                        contentDescription = "${album.name} cover art",
                        modifier = Modifier.size(168.dp),
                    )
                    Spacer(modifier = Modifier.height(AstralSpacing.Md))
                    Text(
                        text = album.name,
                        style = AstralTypography.DisplayTitle,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(modifier = Modifier.height(AstralSpacing.Xs))
                    Text(
                        text = album.artist,
                        style = AstralTypography.SubtitleMeta,
                    )
                    Spacer(modifier = Modifier.height(AstralSpacing.Xs))
                    Text(
                        text = "${album.tracks.size} LAGU · ${LibraryGrouping.formatTotalDuration(album.totalDurationMs).uppercase()}",
                        style = AstralTypography.TechBadgeMono,
                    )
                    Spacer(modifier = Modifier.height(AstralSpacing.Lg))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Sm),
                    ) {
                        AstralPrimaryButton(
                            text = "Putar",
                            icon = Icons.Rounded.PlayArrow,
                            onClick = { viewModel.playTracks(album.tracks, 0, sourceLabel) },
                            modifier = Modifier.weight(1f),
                        )
                        AstralSecondaryButton(
                            text = "Shuffle",
                            icon = Icons.Rounded.Shuffle,
                            onClick = { viewModel.shufflePlayTracks(album.tracks, sourceLabel) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            itemsIndexed(
                items = album.tracks,
                key = { _, track -> track.id },
            ) { index, track ->
                TrackRow(
                    track = track,
                    isActiveTrack = track.id == activeTrackId,
                    onClick = { viewModel.playTracks(album.tracks, index, sourceLabel) },
                    onToggleFavorite = { viewModel.toggleFavorite(track) },
                    onMoreClick = { selectedTrackId = track.id },
                )
            }
        }
    }

    val selectedTrack = remember(selectedTrackId, album) {
        selectedTrackId?.let { id -> album?.tracks?.find { it.id == id } }
    }
    if (selectedTrack != null && album != null) {
        val idx = album.tracks.indexOfFirst { it.id == selectedTrack.id }.coerceAtLeast(0)
        TrackDetailSheet(
            track = selectedTrack,
            playlists = if (selectedTrack.isOnline) emptyList() else uiState.playlists,
            onDismiss = { selectedTrackId = null },
            onPlayNow = { viewModel.playTracks(album.tracks, idx, album.name.uppercase()) },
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
fun ArtistDetailScreen(
    artist: ArtistSummary?,
    uiState: AstralUiState,
    activeTrackId: String?,
    viewModel: AstralViewModel,
    onBack: () -> Unit,
    onOpenAlbum: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var selectedTrackId by rememberSaveable { mutableStateOf<String?>(null) }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = AstralSpacing.Xs,
                    end = AstralSpacing.ScreenHorizontal,
                    top = AstralSpacing.Sm,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AstralIconButton(
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "Kembali",
                onClick = onBack,
            )
            Text(
                text = artist?.name ?: "Artist",
                style = AstralTypography.TrackTitleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (artist == null || artist.tracks.isEmpty()) {
            AstralEmptyState(
                title = "Artis tidak tersedia",
                reason = "Trek milik artis ini tidak ditemukan dalam indeks saat ini.",
                actionLabel = "Kembali",
                onAction = onBack,
                icon = Icons.Rounded.Person,
            )
            return
        }

        val sourceLabel = artist.name.uppercase()

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = AstralSpacing.Xxl + LocalAstralBottomBarPadding.current),
            verticalArrangement = Arrangement.spacedBy(AstralSpacing.ListItemGap),
        ) {
            item(key = "artist_header") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = AstralSpacing.ScreenHorizontal, vertical = AstralSpacing.Md),
                ) {
                    Text(
                        text = artist.name,
                        style = AstralTypography.DisplayTitle,
                    )
                    Spacer(modifier = Modifier.height(AstralSpacing.Xs))
                    Text(
                        text = "${artist.albumCount} ALBUM · ${artist.tracks.size} LAGU",
                        style = AstralTypography.TechBadgeMono,
                    )
                    Spacer(modifier = Modifier.height(AstralSpacing.Lg))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Sm),
                    ) {
                        AstralPrimaryButton(
                            text = "Putar Semua",
                            icon = Icons.Rounded.PlayArrow,
                            onClick = { viewModel.playTracks(artist.tracks, 0, sourceLabel) },
                            modifier = Modifier.weight(1f),
                        )
                        AstralSecondaryButton(
                            text = "Shuffle",
                            icon = Icons.Rounded.Shuffle,
                            onClick = { viewModel.shufflePlayTracks(artist.tracks, sourceLabel) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            if (artist.albums.isNotEmpty()) {
                item(key = "artist_albums_label") {
                    Text(
                        text = "ALBUMS",
                        style = AstralTypography.TechBadgeMono,
                        modifier = Modifier.padding(
                            horizontal = AstralSpacing.ScreenHorizontal,
                            vertical = AstralSpacing.Sm,
                        ),
                    )
                }
                item(key = "artist_albums_row") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = AstralSpacing.ScreenHorizontal),
                        horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Md),
                    ) {
                        items(
                            items = artist.albums,
                            key = { "artist_album:${it.albumId}" },
                        ) { album ->
                            Column(
                                modifier = Modifier
                                    .width(136.dp)
                                    .clip(RoundedCornerShape(AstralShapeTokens.ArtworkCorner))
                                    .clickable { onOpenAlbum(album.albumId) },
                            ) {
                                TrackArtworkThumbnail(
                                    artworkUri = album.artworkUri,
                                    contentDescription = "${album.name} cover art",
                                    modifier = Modifier.size(136.dp),
                                )
                                Spacer(modifier = Modifier.height(AstralSpacing.Xs))
                                Text(
                                    text = album.name,
                                    style = AstralTypography.TrackTitleList,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${album.tracks.size} lagu",
                                    style = AstralTypography.TechBadgeMono,
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(AstralSpacing.Lg))
                }
            }

            item(key = "artist_tracks_label") {
                Text(
                    text = "TRACKS",
                    style = AstralTypography.TechBadgeMono,
                    modifier = Modifier.padding(
                        horizontal = AstralSpacing.ScreenHorizontal,
                        vertical = AstralSpacing.Sm,
                    ),
                )
            }

            itemsIndexed(
                items = artist.tracks,
                key = { _, track -> "artist_track:${track.id}" },
            ) { index, track ->
                TrackRow(
                    track = track,
                    isActiveTrack = track.id == activeTrackId,
                    onClick = { viewModel.playTracks(artist.tracks, index, sourceLabel) },
                    onToggleFavorite = { viewModel.toggleFavorite(track) },
                    onMoreClick = { selectedTrackId = track.id },
                )
            }
        }
    }

    val selectedTrack = remember(selectedTrackId, artist) {
        selectedTrackId?.let { id -> artist?.tracks?.find { it.id == id } }
    }
    if (selectedTrack != null && artist != null) {
        val idx = artist.tracks.indexOfFirst { it.id == selectedTrack.id }.coerceAtLeast(0)
        TrackDetailSheet(
            track = selectedTrack,
            playlists = if (selectedTrack.isOnline) emptyList() else uiState.playlists,
            onDismiss = { selectedTrackId = null },
            onPlayNow = { viewModel.playTracks(artist.tracks, idx, artist.name.uppercase()) },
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
