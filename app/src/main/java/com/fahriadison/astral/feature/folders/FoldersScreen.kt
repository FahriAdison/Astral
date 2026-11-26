package com.fahriadison.astral.feature.folders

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fahriadison.astral.core.designsystem.AstralColors
import com.fahriadison.astral.core.designsystem.AstralEmptyState
import com.fahriadison.astral.core.designsystem.AstralFilterChip
import com.fahriadison.astral.core.designsystem.AstralIconButton
import com.fahriadison.astral.core.designsystem.AstralLoadingState
import com.fahriadison.astral.core.designsystem.AstralPermissionState
import com.fahriadison.astral.core.designsystem.AstralPrimaryButton
import com.fahriadison.astral.core.designsystem.AstralShapeTokens
import com.fahriadison.astral.core.designsystem.AstralSpacing
import com.fahriadison.astral.core.designsystem.AstralTypography
import com.fahriadison.astral.core.designsystem.LocalAstralBottomBarPadding
import com.fahriadison.astral.core.model.FolderNode
import com.fahriadison.astral.core.model.Track
import com.fahriadison.astral.feature.library.AstralUiState
import com.fahriadison.astral.feature.library.AstralViewModel
import com.fahriadison.astral.feature.library.TrackDetailSheet
import com.fahriadison.astral.feature.library.TrackRow
import kotlinx.coroutines.flow.flowOf

@Composable
fun FoldersScreen(
    uiState: AstralUiState,
    viewModel: AstralViewModel,
    onRequestPermission: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onOpenSettingsTab: () -> Unit,
    modifier: Modifier = Modifier,
    activeTrackId: String? = null,
) {
    var activeFolderPath by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedTrackId by rememberSaveable { mutableStateOf<String?>(null) }

    val activeNode = remember(uiState.folderRoots, activeFolderPath) {
        activeFolderPath?.let { findFolderNode(uiState.folderRoots, it) }
    }
    LaunchedEffect(uiState.folderRoots, activeFolderPath, activeNode) {
        if (activeFolderPath != null && uiState.folderRoots.isNotEmpty() && activeNode == null) {
            activeFolderPath = null
        }
    }
    val parentPath = remember(uiState.folderRoots, activeNode) {
        activeNode?.let { findParentPath(uiState.folderRoots, it.path) }
    }

    val folderTracksFlow = remember(activeNode?.path) {
        val path = activeNode?.path
        if (path != null) viewModel.observeTracksInFolder(path) else flowOf(emptyList())
    }
    val directTracks by folderTracksFlow.collectAsStateWithLifecycle(initialValue = emptyList())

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
                    text = activeNode?.name ?: "Folders",
                    style = AstralTypography.DisplayTitle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (uiState.hasAudioPermission) {
                    Text(
                        text = activeNode?.path ?: "${uiState.folderRoots.size} root folder",
                        style = AstralTypography.TechBadgeMono,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                AstralFilterChip(
                    label = "Ringkas",
                    selected = uiState.collapseSingleFolders,
                    onClick = { viewModel.toggleCollapseSingleFolders() },
                )
                if (uiState.hasAudioPermission) {
                    AstralIconButton(
                        icon = Icons.Rounded.Refresh,
                        contentDescription = "Pindai ulang folder",
                        enabled = !uiState.isScanning,
                        onClick = { viewModel.rescanLibrary() },
                    )
                }
            }
        }

        when {
            !uiState.hasAudioPermission -> {
                AstralPermissionState(
                    permanentlyDenied = uiState.isAudioPermissionPermanentlyDenied,
                    onGrantPermission = onRequestPermission,
                    onOpenSettings = onOpenAppSettings,
                )
            }
            uiState.isScanning && uiState.folderRoots.isEmpty() -> {
                AstralLoadingState(
                    title = "Memetakan struktur folder",
                    detail = "Membangun indeks direktori audio lokal.",
                )
            }
            uiState.folderRoots.isEmpty() -> {
                AstralEmptyState(
                    title = "Belum ada folder audio",
                    reason = "Tidak ada folder berisi audio yang lolos filter durasi minimal ${uiState.preferences.minDurationSeconds} detik.",
                    actionLabel = "Pindai Ulang",
                    onAction = { viewModel.rescanLibrary() },
                    secondaryActionLabel = "Atur Filter Folder",
                    onSecondaryAction = onOpenSettingsTab,
                    icon = Icons.Rounded.FolderOpen,
                )
            }
            else -> {
                val visibleFolders = activeNode?.childFolders ?: uiState.folderRoots
                val visibleTracks: List<Track> = if (activeNode != null) directTracks else emptyList()

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = AstralSpacing.Xxl + LocalAstralBottomBarPadding.current),
                    verticalArrangement = Arrangement.spacedBy(AstralSpacing.ListItemGap),
                ) {
                    if (activeNode != null) {
                        item(key = "nav_up") {
                            FolderUpRow(
                                targetLabel = if (parentPath == null) "Kembali ke Root" else "Naik satu tingkat",
                                onClick = { activeFolderPath = parentPath },
                            )
                        }
                        item(key = "play_active_folder") {
                            AstralPrimaryButton(
                                text = "Putar Folder (${activeNode.totalTrackCount} lagu)",
                                icon = Icons.Rounded.PlayArrow,
                                onClick = {
                                    viewModel.playFolderRecursive(activeNode.path, activeNode.name)
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(
                                        horizontal = AstralSpacing.ScreenHorizontal,
                                        vertical = AstralSpacing.Sm,
                                    ),
                            )
                        }
                    }

                    items(
                        items = visibleFolders,
                        key = { "folder:${it.path}" },
                        contentType = { "folder_row" },
                    ) { folder ->
                        FolderRow(
                            node = folder,
                            onClick = { activeFolderPath = folder.path },
                            onPlayFolder = {
                                viewModel.playFolderRecursive(folder.path, folder.name)
                            },
                        )
                    }

                    if (visibleTracks.isNotEmpty()) {
                        item(key = "tracks_section_header") {
                            Text(
                                text = "LAGU DI FOLDER INI (${visibleTracks.size})",
                                style = AstralTypography.TechBadgeMono,
                                modifier = Modifier.padding(
                                    horizontal = AstralSpacing.ScreenHorizontal,
                                    vertical = AstralSpacing.Md,
                                ),
                            )
                        }
                        itemsIndexed(
                            items = visibleTracks,
                            key = { _, track -> "track:${track.id}" },
                            contentType = { _, _ -> "track_row" },
                        ) { index, track ->
                            TrackRow(
                                track = track,
                                isActiveTrack = track.id == activeTrackId,
                                onClick = {
                                    viewModel.playTracks(
                                        visibleTracks,
                                        index,
                                        activeNode?.name?.uppercase() ?: "FOLDER",
                                    )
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

    val selectedTrack = remember(selectedTrackId, uiState.tracks, directTracks) {
        selectedTrackId?.let { id ->
            directTracks.find { it.id == id } ?: uiState.tracks.find { it.id == id }
        }
    }
    if (selectedTrack != null) {
        val selectedIndex = directTracks.indexOfFirst { it.id == selectedTrack.id }.coerceAtLeast(0)
        TrackDetailSheet(
            track = selectedTrack,
            playlists = uiState.playlists,
            onDismiss = { selectedTrackId = null },
            onPlayNow = {
                val queueTracks = directTracks.ifEmpty { listOf(selectedTrack) }
                viewModel.playTracks(
                    queueTracks,
                    if (directTracks.isEmpty()) 0 else selectedIndex,
                    activeNode?.name?.uppercase() ?: "FOLDER",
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
private fun FolderUpRow(
    targetLabel: String,
    onClick: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = AstralSpacing.MinTouchTarget)
                .clickable(onClick = onClick)
                .padding(
                    horizontal = AstralSpacing.ScreenHorizontal,
                    vertical = AstralSpacing.Md,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = targetLabel,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(AstralSpacing.Md))
            Text(
                text = targetLabel,
                style = AstralTypography.TrackTitleList.copy(color = MaterialTheme.colorScheme.primary),
            )
        }
        HorizontalDivider(
            thickness = AstralShapeTokens.HairlineStroke,
            color = AstralColors.BorderSubtle,
        )
    }
}

@Composable
private fun FolderRow(
    node: FolderNode,
    onClick: () -> Unit,
    onPlayFolder: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 60.dp)
                .clickable(onClick = onClick)
                .padding(
                    start = AstralSpacing.ScreenHorizontal,
                    end = AstralSpacing.Xs,
                    top = AstralSpacing.Sm,
                    bottom = AstralSpacing.Sm,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.Folder,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp),
            )
            Spacer(modifier = Modifier.width(AstralSpacing.Md))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = node.name,
                    style = AstralTypography.TrackTitleList,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = buildString {
                        append("${node.totalTrackCount} lagu")
                        if (node.childFolders.isNotEmpty()) {
                            append(" · ${node.childFolders.size} subfolder")
                        }
                    },
                    style = AstralTypography.TechBadgeMono,
                )
            }
            AstralIconButton(
                icon = Icons.Rounded.PlayArrow,
                contentDescription = "Putar folder ${node.name}",
                tint = MaterialTheme.colorScheme.primary,
                onClick = onPlayFolder,
            )
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = "Buka folder ${node.name}",
                tint = AstralColors.TextSecondary,
                modifier = Modifier
                    .padding(end = AstralSpacing.Sm)
                    .size(20.dp),
            )
        }
        HorizontalDivider(
            modifier = Modifier.padding(start = 52.dp, end = AstralSpacing.ScreenHorizontal),
            thickness = AstralShapeTokens.HairlineStroke,
            color = AstralColors.BorderSubtle,
        )
    }
}

private fun findFolderNode(nodes: List<FolderNode>, targetPath: String): FolderNode? {
    for (node in nodes) {
        if (node.path == targetPath) return node
        val nested = findFolderNode(node.childFolders, targetPath)
        if (nested != null) return nested
    }
    return null
}

private fun findParentPath(
    nodes: List<FolderNode>,
    targetPath: String,
    parentPath: String? = null,
): String? {
    for (node in nodes) {
        if (node.path == targetPath) return parentPath
        val found = findParentPath(node.childFolders, targetPath, node.path)
        if (found != null || node.childFolders.any { it.path == targetPath }) {
            return found ?: node.path
        }
    }
    return null
}
