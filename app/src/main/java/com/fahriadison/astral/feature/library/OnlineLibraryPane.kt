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
import com.fahriadison.astral.core.designsystem.AstralLoadingState
import com.fahriadison.astral.core.designsystem.AstralSecondaryButton
import com.fahriadison.astral.core.designsystem.AstralSpacing
import com.fahriadison.astral.core.designsystem.AstralTypography
import com.fahriadison.astral.core.designsystem.LocalAstralBottomBarPadding
import com.fahriadison.astral.core.model.OnlineServerUiItem
import com.fahriadison.astral.core.model.Track

@Composable
fun OnlineLibraryPane(
    onlineTracks: List<Track>,
    servers: List<OnlineServerUiItem>,
    isSyncing: Boolean,
    syncError: String?,
    onSyncServers: () -> Unit,
    onOpenServerSettings: () -> Unit,
    modifier: Modifier = Modifier,
    catalogContent: @Composable () -> Unit,
) {
    val enabledServers = servers.filter { it.config.enabled }

    Column(modifier = modifier.fillMaxSize()) {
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
