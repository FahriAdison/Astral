package com.fahriadison.astral.feature.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fahriadison.astral.core.designsystem.AstralColors
import com.fahriadison.astral.core.designsystem.AstralEmptyState
import com.fahriadison.astral.core.designsystem.AstralErrorState
import com.fahriadison.astral.core.designsystem.AstralFilterChip
import com.fahriadison.astral.core.designsystem.AstralLoadingState
import com.fahriadison.astral.core.designsystem.AstralSecondaryButton
import com.fahriadison.astral.core.designsystem.AstralSpacing
import com.fahriadison.astral.core.designsystem.AstralSurfaceCard
import com.fahriadison.astral.core.designsystem.AstralTypography
import com.fahriadison.astral.core.designsystem.LocalAstralBottomBarPadding
import com.fahriadison.astral.core.model.OnlineBrowseSource
import com.fahriadison.astral.core.model.OnlineServerUiItem
import com.fahriadison.astral.core.model.Track
import com.fahriadison.astral.core.source.InnerTubeParser
import com.fahriadison.astral.core.source.YtHomeFeedState

@Composable
fun OnlineLibraryPane(
    onlineTracks: List<Track>,
    servers: List<OnlineServerUiItem>,
    isSyncing: Boolean,
    syncError: String?,
    onSyncServers: () -> Unit,
    onOpenServerSettings: () -> Unit,
    modifier: Modifier = Modifier,
    selectedBrowseSource: OnlineBrowseSource = OnlineBrowseSource.YOUTUBE_MUSIC,
    onSelectBrowseSource: (OnlineBrowseSource) -> Unit = {},
    ytMusicEnabled: Boolean = true,
    ytHomeFeed: YtHomeFeedState = YtHomeFeedState(),
    activeTrackId: String? = null,
    favoriteTrackIds: Set<String> = emptySet(),
    isStartingRadio: Boolean = false,
    ytActionError: String? = null,
    onRefreshYtHome: () -> Unit = {},
    onClearYtActionError: () -> Unit = {},
    onPlayYtTracks: (List<Track>, Int, String) -> Unit = { _, _, _ -> },
    onStartYtRadio: (String?, String?, String, Track?) -> Unit = { _, _, _, _ -> },
    onOpenYtBrowse: (String) -> Unit = {},
    onToggleFavorite: (Track) -> Unit = {},
    onInspectTrack: (Track) -> Unit = {},
    catalogContent: @Composable () -> Unit,
) {
    val enabledServers = servers.filter { it.config.enabled }

    Column(modifier = modifier.fillMaxSize()) {
        OnlineBrowseSourceBar(
            selectedSource = selectedBrowseSource,
            onSelectSource = onSelectBrowseSource,
        )

        if (selectedBrowseSource == OnlineBrowseSource.YOUTUBE_MUSIC) {
            YtMusicBrowseContent(
                ytMusicEnabled = ytMusicEnabled,
                ytHomeFeed = ytHomeFeed,
                activeTrackId = activeTrackId,
                favoriteTrackIds = favoriteTrackIds,
                isStartingRadio = isStartingRadio,
                ytActionError = ytActionError,
                onRefreshYtHome = onRefreshYtHome,
                onOpenServerSettings = onOpenServerSettings,
                onClearYtActionError = onClearYtActionError,
                onPlayYtTracks = onPlayYtTracks,
                onStartYtRadio = onStartYtRadio,
                onOpenYtBrowse = onOpenYtBrowse,
                onToggleFavorite = onToggleFavorite,
                onInspectTrack = onInspectTrack,
            )
        } else {
        if (isSyncing && onlineTracks.isNotEmpty()) {
            LinearProgressIndicator(
                color = MaterialTheme.colorScheme.primary,
                trackColor = AstralColors.ScrubberInactive,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp),
            )
        }

        when {
            enabledServers.isEmpty() && onlineTracks.isEmpty() -> {
                AstralEmptyState(
                    title = if (servers.isEmpty()) "Belum ada server online" else "Semua server nonaktif",
                    reason = "Tambahkan atau aktifkan server Navidrome, Subsonic, atau Jellyfin di Pengaturan untuk streaming musik.",
                    actionLabel = "Kelola Sumber Online",
                    onAction = onOpenServerSettings,
                    icon = Icons.Rounded.CloudOff,
                )
            }

            isSyncing && onlineTracks.isEmpty() -> {
                AstralLoadingState(
                    title = "Menyinkronkan katalog server",
                    detail = "Mengunduh daftar album dan trek untuk cache offline.",
                )
            }

            syncError != null && onlineTracks.isEmpty() -> {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    AstralErrorState(
                        title = "Sinkronisasi server gagal",
                        message = syncError,
                        retryLabel = "Coba Lagi",
                        onRetry = onSyncServers,
                        modifier = Modifier.weight(1f),
                    )
                    AstralSecondaryButton(
                        text = "Kelola Sumber Online",
                        icon = Icons.Rounded.Dns,
                        onClick = onOpenServerSettings,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                start = AstralSpacing.Xxl,
                                end = AstralSpacing.Xxl,
                                top = AstralSpacing.Sm,
                                bottom = AstralSpacing.Xl + LocalAstralBottomBarPadding.current,
                            ),
                    )
                }
            }

            onlineTracks.isEmpty() -> {
                AstralEmptyState(
                    title = "Katalog online masih kosong",
                    reason = "Tarik metadata album dan lagu dari ${enabledServers.size} server aktif ke cache lokal.",
                    actionLabel = "Sinkronkan Sekarang",
                    onAction = onSyncServers,
                    secondaryActionLabel = "Kelola Server",
                    onSecondaryAction = onOpenServerSettings,
                    icon = Icons.Rounded.CloudSync,
                )
            }

            else -> {
                if (syncError != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onSyncServers)
                            .padding(
                                start = AstralSpacing.ScreenHorizontal,
                                end = AstralSpacing.Sm,
                                top = AstralSpacing.Xs,
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Sm),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CloudOff,
                            contentDescription = null,
                            tint = AstralColors.TextSecondary,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "Cache offline: $syncError",
                            style = AstralTypography.SubtitleMeta,
                            color = AstralColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = onSyncServers,
                            contentPadding = PaddingValues(horizontal = AstralSpacing.Sm),
                            modifier = Modifier.defaultMinSize(minHeight = AstralSpacing.MinTouchTarget),
                        ) {
                            Text("Ulangi", style = AstralTypography.TechBadgeMono)
                        }
                    }
                    Spacer(modifier = Modifier.height(AstralSpacing.Xs))
                }
                catalogContent()
            }
        }
    }
}
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OnlineBrowseSourceBar(
    selectedSource: OnlineBrowseSource,
    onSelectSource: (OnlineBrowseSource) -> Unit,
) {
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                horizontal = AstralSpacing.ScreenHorizontal,
                vertical = AstralSpacing.Xs,
            ),
        horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Sm),
        verticalArrangement = Arrangement.spacedBy(AstralSpacing.Xs),
    ) {
        OnlineBrowseSource.entries.forEach { source ->
            AstralFilterChip(
                label = source.label,
                selected = selectedSource == source,
                onClick = { onSelectSource(source) },
            )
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
