package com.fahriadison.astral.feature.playlists

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fahriadison.astral.core.designsystem.AstralColors
import com.fahriadison.astral.core.designsystem.AstralEmptyState
import com.fahriadison.astral.core.designsystem.AstralIconButton
import com.fahriadison.astral.core.designsystem.AstralPrimaryButton
import com.fahriadison.astral.core.designsystem.AstralSecondaryButton
import com.fahriadison.astral.core.designsystem.AstralShapeTokens
import com.fahriadison.astral.core.designsystem.AstralSpacing
import com.fahriadison.astral.core.designsystem.AstralSurfaceCard
import com.fahriadison.astral.core.designsystem.AstralTypography
import com.fahriadison.astral.core.designsystem.LocalAstralBottomBarPadding
import com.fahriadison.astral.core.model.Playlist
import com.fahriadison.astral.core.model.Track
import com.fahriadison.astral.core.source.PlaylistM3u8Serializer
import com.fahriadison.astral.feature.library.AstralUiState
import com.fahriadison.astral.feature.library.AstralViewModel
import com.fahriadison.astral.feature.library.TrackDetailSheet
import com.fahriadison.astral.feature.library.TrackRow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

private const val FAVORITES_SELECTION = -1L

@Composable
fun PlaylistsScreen(
    uiState: AstralUiState,
    viewModel: AstralViewModel,
    onOpenTracksTab: () -> Unit,
    modifier: Modifier = Modifier,
    activeTrackId: String? = null,
    embeddedInLibrary: Boolean = false,
    openFavoritesSignal: Int = 0,
    onFavoritesSignalConsumed: () -> Unit = {},
) {
    var selectedPlaylistId by rememberSaveable { mutableStateOf<Long?>(null) }
    var showCreateDialog by rememberSaveable { mutableStateOf(false) }
    var renameTargetId by rememberSaveable { mutableStateOf<Long?>(null) }
    var selectedTrackId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingExportName by remember { mutableStateOf<String?>(null) }
    var pendingExportTracks by remember { mutableStateOf<List<Track>>(emptyList()) }

    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val dataTransferNotice by viewModel.dataTransferNotice.collectAsStateWithLifecycle()

    val exportM3u8Launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("audio/x-mpegurl"),
    ) { targetUri ->
        val name = pendingExportName
        val tracksToExport = pendingExportTracks
        pendingExportName = null
        pendingExportTracks = emptyList()
        if (targetUri != null && name != null && tracksToExport.isNotEmpty()) {
            viewModel.exportPlaylistM3u8(
                context = context,
                playlistName = name,
                tracks = tracksToExport,
                targetUri = targetUri,
            )
        }
    }

    fun launchM3u8Export(playlistName: String, tracks: List<Track>) {
        if (tracks.isEmpty()) return
        pendingExportName = playlistName
        pendingExportTracks = tracks
        exportM3u8Launcher.launch(PlaylistM3u8Serializer.sanitizePlaylistFileName(playlistName))
    }

    val importM3u8Launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { sourceUri ->
        if (sourceUri != null) {
            val fallbackName = sourceUri.lastPathSegment
                ?.substringAfterLast('/')
                ?.substringBeforeLast('.')
                ?.takeIf { it.isNotBlank() }
                ?: "Imported Playlist"
            viewModel.importPlaylistM3u8(
                context = context,
                sourceUri = sourceUri,
                fallbackName = fallbackName,
            )
        }
    }

    fun launchM3u8Import() {
        importM3u8Launcher.launch(
            arrayOf(
                "audio/x-mpegurl",
                "application/vnd.apple.mpegurl",
                "application/x-mpegurl",
                "*/*",
            )
        )
    }

    LaunchedEffect(openFavoritesSignal) {
        if (openFavoritesSignal > 0) {
            selectedPlaylistId = FAVORITES_SELECTION
            onFavoritesSignalConsumed()
        }
    }

    val selectedUserPlaylist = remember(uiState.playlists, selectedPlaylistId) {
        selectedPlaylistId?.takeIf { it > 0L }?.let { id ->
            uiState.playlists.find { it.id == id }
        }
    }

    val detailTracksFlow = remember(selectedPlaylistId) {
        val id = selectedPlaylistId
        if (id != null && id > 0L) viewModel.observeTracksInPlaylist(id) else flowOf(emptyList())
    }
    val userPlaylistTracks by detailTracksFlow.collectAsStateWithLifecycle(initialValue = emptyList())

    val localFavoriteTracks = remember(uiState.favoriteTracks) {
        uiState.favoriteTracks.filter { !it.isOnline }
    }
    val activeDetailTracks: List<Track> = when (selectedPlaylistId) {
        FAVORITES_SELECTION -> localFavoriteTracks
        null -> emptyList()
        else -> userPlaylistTracks.filter { !it.isOnline }
    }
    var playlistSearchQuery by rememberSaveable(selectedPlaylistId) { mutableStateOf("") }
    val visibleDetailTracks = remember(activeDetailTracks, playlistSearchQuery) {
        filterPlaylistTracks(activeDetailTracks, playlistSearchQuery)
    }

    Column(modifier = modifier.fillMaxSize()) {
        if (!embeddedInLibrary || selectedPlaylistId != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = if (selectedPlaylistId != null) AstralSpacing.Xs else AstralSpacing.ScreenHorizontal,
                        end = AstralSpacing.Xs,
                        top = if (embeddedInLibrary) AstralSpacing.Xs else AstralSpacing.Md,
                        bottom = AstralSpacing.Sm,
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                ) {
                    if (selectedPlaylistId != null) {
                        AstralIconButton(
                            icon = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Kembali ke daftar playlist",
                            onClick = { selectedPlaylistId = null },
                        )
                    }
                    Column {
                        Text(
                            text = when (selectedPlaylistId) {
                                FAVORITES_SELECTION -> "Favorites"
                                null -> "Playlists"
                                else -> selectedUserPlaylist?.name ?: "Playlist"
                            },
                            style = if (embeddedInLibrary) AstralTypography.TrackTitleLarge else AstralTypography.DisplayTitle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (selectedPlaylistId == null) {
                            Text(
                                text = "${uiState.playlists.size} PLAYLIST KUSTOM",
                                style = AstralTypography.TechBadgeMono,
                            )
                        } else {
                            Text(
                                text = "${activeDetailTracks.size} LAGU",
                                style = AstralTypography.TechBadgeMono,
                            )
                        }
                    }
                }
                if (selectedPlaylistId == null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AstralIconButton(
                            icon = Icons.Rounded.Upload,
                            contentDescription = "Import .m3u / .m3u8",
                            onClick = ::launchM3u8Import,
                        )
                        AstralIconButton(
                            icon = Icons.Rounded.Add,
                            contentDescription = "Buat playlist baru",
                            onClick = { showCreateDialog = true },
                        )
                    }
                } else if (activeDetailTracks.isNotEmpty()) {
                    val exportName = when (selectedPlaylistId) {
                        FAVORITES_SELECTION -> "Favorites"
                        else -> selectedUserPlaylist?.name ?: "Playlist"
                    }
                    AstralIconButton(
                        icon = Icons.Rounded.Download,
                        contentDescription = "Ekspor playlist ke .m3u8",
                        onClick = { launchM3u8Export(exportName, activeDetailTracks) },
                    )
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = AstralSpacing.ScreenHorizontal,
                        end = AstralSpacing.Xs,
                        top = AstralSpacing.Xs,
                        bottom = AstralSpacing.Xs,
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "${uiState.playlists.size} PLAYLIST KUSTOM",
                    style = AstralTypography.TechBadgeMono,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AstralIconButton(
                        icon = Icons.Rounded.Upload,
                        contentDescription = "Import .m3u / .m3u8",
                        onClick = ::launchM3u8Import,
                    )
                    AstralIconButton(
                        icon = Icons.Rounded.Add,
                        contentDescription = "Buat playlist baru",
                        onClick = { showCreateDialog = true },
                    )
                }
            }
        }

        dataTransferNotice?.let { notice ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = AstralSpacing.ScreenHorizontal, vertical = AstralSpacing.Xs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = notice,
                    style = AstralTypography.SubtitleMeta.copy(color = MaterialTheme.colorScheme.primary),
                    modifier = Modifier.weight(1f),
                )
                AstralIconButton(
                    icon = Icons.Rounded.Close,
                    contentDescription = "Tutup pesan",
                    onClick = viewModel::clearDataTransferNotice,
                )
            }
        }

        if (selectedPlaylistId == null) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = AstralSpacing.ScreenHorizontal,
                    top = AstralSpacing.Sm,
                    end = AstralSpacing.ScreenHorizontal,
                    bottom = AstralSpacing.Xxl + LocalAstralBottomBarPadding.current,
                ),
                verticalArrangement = Arrangement.spacedBy(AstralSpacing.Sm),
            ) {
                item(key = "favorites_card") {
                    AstralSurfaceCard(
                        emphasized = true,
                        onClick = { selectedPlaylistId = FAVORITES_SELECTION },
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Md),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Favorite,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(22.dp),
                                )
                                Column {
                                    Text(
                                        text = "Favorites",
                                        style = AstralTypography.TrackTitleList,
                                    )
                                    Text(
                                        text = "${localFavoriteTracks.size} lagu ditandai",
                                        style = AstralTypography.TechBadgeMono,
                                    )
                                }
                            }
                            Icon(
                                imageVector = Icons.Rounded.ChevronRight,
                                contentDescription = "Buka Favorites",
                                tint = AstralColors.TextSecondary,
                            )
                        }
                    }
                }

                items(
                    items = uiState.playlists,
                    key = { it.id },
                ) { playlist ->
                    PlaylistRow(
                        playlist = playlist,
                        onOpen = { selectedPlaylistId = playlist.id },
                        onRename = { renameTargetId = playlist.id },
                        onExport = {
                            coroutineScope.launch {
                                val tracks = viewModel.observeTracksInPlaylist(playlist.id).first()
                                launchM3u8Export(playlist.name, tracks)
                            }
                        },
                        onDelete = { viewModel.deletePlaylist(playlist.id) },
                    )
                }

                if (uiState.playlists.isEmpty()) {
                    item(key = "playlist_hint") {
                        Spacer(modifier = Modifier.height(AstralSpacing.Md))
                        Text(
                            text = "Gunakan tombol + di kanan atas untuk membuat playlist baru, atau tambahkan lagu dari detail lagu.",
                            style = AstralTypography.SubtitleMeta,
                        )
                    }
                }
            }
        } else if (activeDetailTracks.isEmpty()) {
            AstralEmptyState(
                title = "Playlist masih kosong",
                reason = if (selectedPlaylistId == FAVORITES_SELECTION) {
                    "Ketuk ikon hati pada lagu mana pun di daftar Pustaka untuk menyimpannya di sini."
                } else {
                    "Ketuk lagu di Pustaka lalu pilih playlist ini untuk menambahkannya."
                },
                actionLabel = "Lihat Pustaka",
                onAction = onOpenTracksTab,
                icon = Icons.AutoMirrored.Rounded.PlaylistPlay,
            )
        } else {
            val detailSourceName = when (selectedPlaylistId) {
                FAVORITES_SELECTION -> "FAVORITES"
                else -> selectedUserPlaylist?.name?.uppercase() ?: "PLAYLIST"
            }
            OutlinedTextField(
                value = playlistSearchQuery,
                onValueChange = { playlistSearchQuery = it },
                placeholder = {
                    Text(
                        text = "Cari judul atau artis di playlist",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                    )
                },
                trailingIcon = if (playlistSearchQuery.isNotEmpty()) {
                    {
                        AstralIconButton(
                            icon = Icons.Rounded.Close,
                            contentDescription = "Hapus pencarian playlist",
                            onClick = { playlistSearchQuery = "" },
                        )
                    }
                } else {
                    null
                },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = AstralSpacing.ScreenHorizontal, vertical = AstralSpacing.Xs),
            )
            if (visibleDetailTracks.isEmpty()) {
                AstralEmptyState(
                    title = "Tidak ada lagu yang cocok",
                    reason = "Coba kata kunci judul atau artis lain.",
                    actionLabel = "Hapus Filter",
                    onAction = { playlistSearchQuery = "" },
                    icon = Icons.Rounded.Search,
                )
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = AstralSpacing.ScreenHorizontal, vertical = AstralSpacing.Xs),
                    horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Sm),
                ) {
                    AstralPrimaryButton(
                        text = "Putar",
                        icon = Icons.Rounded.PlayArrow,
                        onClick = { viewModel.playTracks(visibleDetailTracks, 0, detailSourceName) },
                        modifier = Modifier.weight(1f),
                    )
                    AstralSecondaryButton(
                        text = "Shuffle",
                        icon = Icons.Rounded.Shuffle,
                        onClick = { viewModel.shufflePlayTracks(visibleDetailTracks, detailSourceName) },
                        modifier = Modifier.weight(1f),
                    )
                }
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = AstralSpacing.Xxl + LocalAstralBottomBarPadding.current),
                    verticalArrangement = Arrangement.spacedBy(AstralSpacing.ListItemGap),
                ) {
                    itemsIndexed(
                        items = visibleDetailTracks,
                        key = { _, track -> track.id },
                    ) { index, track ->
                        val currentPlaylistId = selectedPlaylistId
                        TrackRow(
                            track = track,
                            isActiveTrack = track.id == activeTrackId,
                            onClick = { viewModel.playTracks(visibleDetailTracks, index, detailSourceName) },
                            onToggleFavorite = { viewModel.toggleFavorite(track) },
                            onMoreClick = { selectedTrackId = track.id },
                            onRemoveFromPlaylist = if (currentPlaylistId != null && currentPlaylistId > 0L) {
                                { viewModel.removeTrackFromPlaylist(currentPlaylistId, track.id) }
                            } else {
                                null
                            },
                        )
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        PlaylistNameDialog(
            title = "Playlist baru",
            initialName = "",
            confirmLabel = "Buat",
            onDismiss = { showCreateDialog = false },
            onConfirm = { name ->
                viewModel.createPlaylist(name)
                showCreateDialog = false
            },
        )
    }

    val renameTarget = remember(renameTargetId, uiState.playlists) {
        renameTargetId?.let { id -> uiState.playlists.find { it.id == id } }
    }
    renameTarget?.let { target ->
        PlaylistNameDialog(
            title = "Ganti nama playlist",
            initialName = target.name,
            confirmLabel = "Simpan",
            onDismiss = { renameTargetId = null },
            onConfirm = { newName ->
                viewModel.renamePlaylist(target.id, newName)
                renameTargetId = null
            },
        )
    }

    val selectedTrack = remember(selectedTrackId, activeDetailTracks, uiState.tracks) {
        selectedTrackId?.let { id ->
            activeDetailTracks.find { it.id == id } ?: uiState.tracks.find { it.id == id }
        }
    }
    if (selectedTrack != null) {
        val selectedIndex = activeDetailTracks.indexOfFirst { it.id == selectedTrack.id }.coerceAtLeast(0)
        val sourceName = if (selectedPlaylistId == FAVORITES_SELECTION) {
            "FAVORITES"
        } else {
            selectedUserPlaylist?.name?.uppercase() ?: "PLAYLIST"
        }
        TrackDetailSheet(
            track = selectedTrack,
            playlists = uiState.playlists,
            onDismiss = { selectedTrackId = null },
            onPlayNow = {
                val queue = activeDetailTracks.ifEmpty { listOf(selectedTrack) }
                viewModel.playTracks(
                    queue,
                    if (activeDetailTracks.isEmpty()) 0 else selectedIndex,
                    sourceName,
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
private fun PlaylistRow(
    playlist: Playlist,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 60.dp)
                .clickable(onClick = onOpen)
                .padding(vertical = AstralSpacing.Sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.PlaylistPlay,
                contentDescription = null,
                tint = AstralColors.TextSecondary,
                modifier = Modifier.size(22.dp),
            )
            Spacer(modifier = Modifier.width(AstralSpacing.Md))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = playlist.name,
                    style = AstralTypography.TrackTitleList,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${playlist.trackCount} lagu",
                    style = AstralTypography.TechBadgeMono,
                )
            }
            Box {
                AstralIconButton(
                    icon = Icons.Rounded.MoreVert,
                    contentDescription = "Opsi playlist ${playlist.name}",
                    tint = AstralColors.TextSecondary,
                    onClick = { menuExpanded = true },
                )
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                ) {
                    if (playlist.trackCount > 0) {
                        DropdownMenuItem(
                            text = { Text("Ekspor .m3u8") },
                            onClick = {
                                menuExpanded = false
                                onExport()
                            },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("Ganti nama") },
                        onClick = {
                            menuExpanded = false
                            onRename()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Hapus") },
                        onClick = {
                            menuExpanded = false
                            onDelete()
                        },
                    )
                }
            }
        }
        HorizontalDivider(
            thickness = AstralShapeTokens.HairlineStroke,
            color = AstralColors.BorderSubtle,
        )
    }
}

@Composable
private fun PlaylistNameDialog(
    title: String,
    initialName: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(initialName) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AstralColors.Surface1,
        titleContentColor = AstralColors.TextPrimary,
        textContentColor = AstralColors.TextPrimary,
        title = { Text(text = title, style = AstralTypography.TrackTitleLarge) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Nama playlist") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(name) },
                enabled = name.isNotBlank(),
                modifier = Modifier.defaultMinSize(minHeight = AstralSpacing.MinTouchTarget),
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minHeight = AstralSpacing.MinTouchTarget),
            ) {
                Text("Batal")
            }
        },
    )
}

/**
 * Filters playlist tracks locally by case-insensitive title or artist substring without network IO.
 */
internal fun filterPlaylistTracks(tracks: List<Track>, query: String): List<Track> {
    val trimmed = query.trim()
    if (trimmed.isEmpty() || tracks.isEmpty()) return tracks
    return tracks.filter { track ->
        track.title.contains(trimmed, ignoreCase = true) ||
            track.artist.contains(trimmed, ignoreCase = true)
    }
}
