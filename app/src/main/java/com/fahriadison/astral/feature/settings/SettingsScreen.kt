package com.fahriadison.astral.feature.settings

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextOverflow
import com.fahriadison.astral.BuildConfig
import com.fahriadison.astral.core.designsystem.AstralColors
import com.fahriadison.astral.core.designsystem.AstralFilterChip
import com.fahriadison.astral.core.designsystem.AstralIconButton
import com.fahriadison.astral.core.designsystem.AstralPrimaryButton
import com.fahriadison.astral.core.designsystem.AstralSecondaryButton
import com.fahriadison.astral.core.designsystem.AstralShapeTokens
import com.fahriadison.astral.core.designsystem.AstralSpacing
import com.fahriadison.astral.core.designsystem.AstralSurfaceCard
import com.fahriadison.astral.core.designsystem.AstralTypography
import com.fahriadison.astral.core.model.AstralVisualStyle
import com.fahriadison.astral.core.model.EqConfig
import com.fahriadison.astral.core.model.EqPresets
import com.fahriadison.astral.core.model.SleepTimerState
import com.fahriadison.astral.core.model.SleepTimerType
import com.fahriadison.astral.feature.library.AstralUiState
import com.fahriadison.astral.feature.library.AstralViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class FolderRuleType {
    WHITELIST,
    BLACKLIST,
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    uiState: AstralUiState,
    viewModel: AstralViewModel,
    onRequestPermission: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    eqConfig: EqConfig = EqConfig(),
    sleepTimerState: SleepTimerState = SleepTimerState(),
    onOpenEqualizer: () -> Unit = {},
    onOpenSleepTimer: () -> Unit = {},
) {
    var folderDialogType by rememberSaveable { mutableStateOf<FolderRuleType?>(null) }
    val prefs = uiState.preferences

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            horizontal = AstralSpacing.ScreenHorizontal,
            vertical = AstralSpacing.Md,
        ),
        verticalArrangement = Arrangement.spacedBy(AstralSpacing.Lg),
    ) {
        item(key = "header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onBack != null) {
                    AstralIconButton(
                        icon = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Kembali",
                        onClick = onBack,
                    )
                }
                Column {
                    Text(
                        text = "Settings",
                        style = AstralTypography.DisplayTitle,
                    )
                    Text(
                        text = "OBSIDIAN STUDIO · PREFERENSI LOKAL",
                        style = AstralTypography.TechBadgeMono,
                    )
                }
            }
        }

        item(key = "appearance") {
            SectionTitle(title = "Tampilan")
            Spacer(modifier = Modifier.height(AstralSpacing.Sm))
            AstralSurfaceCard {
                Text(
                    text = "Gaya Permukaan",
                    style = AstralTypography.TrackTitleList,
                )
                Text(
                    text = "Pilih efek kaca Liquid Glass ringan atau latar Solid Obsidian klasik.",
                    style = AstralTypography.SubtitleMeta,
                )
                Spacer(modifier = Modifier.height(AstralSpacing.Xs))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Sm),
                ) {
                    AstralVisualStyle.entries.forEach { style ->
                        AstralFilterChip(
                            label = style.label,
                            selected = prefs.visualStyle == style,
                            onClick = { viewModel.setVisualStyle(style) },
                        )
                    }
                }
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = AstralSpacing.Sm),
                    thickness = AstralShapeTokens.HairlineStroke,
                    color = AstralColors.BorderSubtle,
                )
                SettingToggleRow(
                    title = "Pure OLED Black",
                    description = "Gunakan latar #000000 murni sebagai pengganti #070709.",
                    checked = prefs.usePureBlack,
                    onCheckedChange = viewModel::setUsePureBlack,
                )
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = AstralSpacing.Sm),
                    thickness = AstralShapeTokens.HairlineStroke,
                    color = AstralColors.BorderSubtle,
                )
                SettingToggleRow(
                    title = "Aksen Warna Dinamis",
                    description = "Ambil aksen terjaga kontrasnya dari sampul album aktif.",
                    checked = prefs.dynamicArtworkAccent,
                    onCheckedChange = viewModel::setDynamicArtworkAccent,
                )
            }
        }

        item(key = "dsp_tools") {
            SectionTitle(title = "Audio DSP & Kontrol Waktu")
            Spacer(modifier = Modifier.height(AstralSpacing.Sm))
            val activePresetName = EqPresets.BUILT_INS
                .firstOrNull { it.id == eqConfig.presetId }?.name
                ?: if (eqConfig.presetId == "custom") "Custom" else "Flat"
            AstralSurfaceCard {
                SettingActionRow(
                    title = "Equalizer 10-Band",
                    description = if (eqConfig.enabled) {
                        "Aktif · Preset $activePresetName"
                    } else {
                        "Nonaktif · Kurva respons dan preamp gain"
                    },
                    icon = Icons.Rounded.GraphicEq,
                    onClick = onOpenEqualizer,
                )
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = AstralSpacing.Sm),
                    thickness = AstralShapeTokens.HairlineStroke,
                    color = AstralColors.BorderSubtle,
                )
                SettingActionRow(
                    title = "Sleep Timer",
                    description = when (sleepTimerState.type) {
                        SleepTimerType.OFF -> "Nonaktif · Hentikan pemutaran otomatis"
                        SleepTimerType.DURATION -> "Aktif · Target ${sleepTimerState.durationMinutes} menit"
                        SleepTimerType.END_OF_TRACK -> "Aktif · Berhenti setelah lagu ini"
                    },
                    icon = Icons.Rounded.Bedtime,
                    onClick = onOpenSleepTimer,
                )
            }
        }

        item(key = "scanner") {
            SectionTitle(title = "Pemindai & Filter Pustaka")
            Spacer(modifier = Modifier.height(AstralSpacing.Sm))
            AstralSurfaceCard {
                Text(
                    text = "Filter durasi minimum",
                    style = AstralTypography.TrackTitleList,
                )
                Text(
                    text = "Abaikan rekaman suara atau klip singkat di bawah batas ini.",
                    style = AstralTypography.SubtitleMeta,
                )
                Spacer(modifier = Modifier.height(AstralSpacing.Sm))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Sm),
                ) {
                    listOf(0, 15, 30, 60).forEach { seconds ->
                        AstralFilterChip(
                            label = if (seconds == 0) "Semua" else "${seconds}d",
                            selected = prefs.minDurationSeconds == seconds,
                            onClick = { viewModel.setMinDurationSeconds(seconds) },
                        )
                    }
                }

                Spacer(modifier = Modifier.height(AstralSpacing.Md))
                HorizontalDivider(
                    thickness = AstralShapeTokens.HairlineStroke,
                    color = AstralColors.BorderSubtle,
                )
                Spacer(modifier = Modifier.height(AstralSpacing.Md))

                FolderRuleList(
                    title = "Folder Whitelist",
                    emptyHint = "Kosong (memindai seluruh folder audio yang diizinkan).",
                    paths = prefs.includedFolders,
                    onAddClick = { folderDialogType = FolderRuleType.WHITELIST },
                    onRemovePath = viewModel::removeIncludedFolder,
                )

                Spacer(modifier = Modifier.height(AstralSpacing.Md))
                HorizontalDivider(
                    thickness = AstralShapeTokens.HairlineStroke,
                    color = AstralColors.BorderSubtle,
                )
                Spacer(modifier = Modifier.height(AstralSpacing.Md))

                FolderRuleList(
                    title = "Folder Blacklist",
                    emptyHint = "Tidak ada folder yang dikecualikan.",
                    paths = prefs.excludedFolders,
                    onAddClick = { folderDialogType = FolderRuleType.BLACKLIST },
                    onRemovePath = viewModel::removeExcludedFolder,
                )

                Spacer(modifier = Modifier.height(AstralSpacing.Lg))
                if (uiState.hasAudioPermission) {
                    AstralPrimaryButton(
                        text = if (uiState.isScanning) "Memindai pustaka..." else "Pindai Ulang Pustaka",
                        icon = Icons.Rounded.Refresh,
                        enabled = !uiState.isScanning,
                        onClick = { viewModel.rescanLibrary() },
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    AstralPrimaryButton(
                        text = if (uiState.isAudioPermissionPermanentlyDenied) {
                            "Buka Pengaturan"
                        } else {
                            "Izinkan Akses Audio"
                        },
                        onClick = if (uiState.isAudioPermissionPermanentlyDenied) {
                            onOpenAppSettings
                        } else {
                            onRequestPermission
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                if (!uiState.hasNotificationPermission) {
                    Spacer(modifier = Modifier.height(AstralSpacing.Md))
                    Text(
                        text = "Izin notifikasi belum aktif — kontrol pemutar di lockscreen tidak muncul.",
                        style = AstralTypography.SubtitleMeta,
                    )
                    Spacer(modifier = Modifier.height(AstralSpacing.Xs))
                    AstralSecondaryButton(
                        text = "Aktifkan Notifikasi",
                        onClick = onRequestNotificationPermission,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                if (prefs.lastScanEpochMs > 0L) {
                    Spacer(modifier = Modifier.height(AstralSpacing.Sm))
                    Text(
                        text = "Scan terakhir: ${formatTimestamp(prefs.lastScanEpochMs)}",
                        style = AstralTypography.TechBadgeMono,
                    )
                }
            }
        }

        item(key = "playback_prefs") {
            SectionTitle(title = "Preferensi Pemutaran")
            Spacer(modifier = Modifier.height(AstralSpacing.Sm))
            AstralSurfaceCard {
                SettingToggleRow(
                    title = "Jeda saat headset dilepas",
                    description = "Otomatis pause ketika perangkat audio eksternal terputus.",
                    checked = prefs.pauseOnHeadsetDisconnect,
                    onCheckedChange = viewModel::setPauseOnHeadsetDisconnect,
                )
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = AstralSpacing.Sm),
                    thickness = AstralShapeTokens.HairlineStroke,
                    color = AstralColors.BorderSubtle,
                )
                SettingToggleRow(
                    title = "Gapless playback",
                    description = "Transisi antar trek tanpa jeda hening tambahan.",
                    checked = prefs.gaplessPlayback,
                    onCheckedChange = viewModel::setGaplessPlayback,
                )
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = AstralSpacing.Sm),
                    thickness = AstralShapeTokens.HairlineStroke,
                    color = AstralColors.BorderSubtle,
                )
                SettingToggleRow(
                    title = "Ingat antrean terakhir",
                    description = "Simpan posisi lagu terakhir untuk Continue Listening.",
                    checked = prefs.rememberLastQueue,
                    onCheckedChange = viewModel::setRememberLastQueue,
                )
            }
        }

        item(key = "about") {
            SectionTitle(title = "Tentang Aplikasi")
            Spacer(modifier = Modifier.height(AstralSpacing.Sm))
            AstralSurfaceCard {
                Text(
                    text = "Astral",
                    style = AstralTypography.TrackTitleList,
                )
                Spacer(modifier = Modifier.height(AstralSpacing.Xs))
                Text(
                    text = "Versi ${BuildConfig.VERSION_NAME} · Obsidian Studio",
                    style = AstralTypography.TechBadgeMono,
                )
                Spacer(modifier = Modifier.height(AstralSpacing.Xs))
                Text(
                    text = "Pemutar audio lokal Android Native berbasis Kotlin, Jetpack Compose, dan AndroidX Media3.",
                    style = AstralTypography.SubtitleMeta,
                )
            }
            Spacer(modifier = Modifier.height(AstralSpacing.Lg))
        }
    }

    folderDialogType?.let { ruleType ->
        FolderPathDialog(
            title = if (ruleType == FolderRuleType.WHITELIST) {
                "Tambah Folder Whitelist"
            } else {
                "Tambah Folder Blacklist"
            },
            onDismiss = { folderDialogType = null },
            onConfirm = { path ->
                if (ruleType == FolderRuleType.WHITELIST) {
                    viewModel.addIncludedFolder(path)
                } else {
                    viewModel.addExcludedFolder(path)
                }
                folderDialogType = null
            },
        )
    }
}

@Composable
private fun SectionTitle(title: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = title.uppercase(Locale.US),
            style = AstralTypography.TechBadgeMono.copy(color = MaterialTheme.colorScheme.primary),
        )
        HorizontalDivider(
            thickness = AstralShapeTokens.HairlineStroke,
            color = AstralColors.BorderSubtle,
        )
    }
}

@Composable
private fun SettingActionRow(
    title: String,
    description: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = AstralSpacing.MinTouchTarget)
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Md),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = AstralTypography.TrackTitleList,
            )
            Text(
                text = description,
                style = AstralTypography.SubtitleMeta,
            )
        }
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = AstralColors.TextSecondary,
        )
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = AstralSpacing.MinTouchTarget)
            .clickable { onCheckedChange(!checked) },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = AstralSpacing.Md),
        ) {
            Text(
                text = title,
                style = AstralTypography.TrackTitleList,
            )
            Text(
                text = description,
                style = AstralTypography.SubtitleMeta,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                checkedTrackColor = MaterialTheme.colorScheme.primary,
                uncheckedThumbColor = AstralColors.TextSecondary,
                uncheckedTrackColor = AstralColors.Surface2,
                uncheckedBorderColor = AstralColors.BorderSubtle,
            ),
        )
    }
}

@Composable
private fun FolderRuleList(
    title: String,
    emptyHint: String,
    paths: Set<String>,
    onAddClick: () -> Unit,
    onRemovePath: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(AstralSpacing.Xs)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = title,
                style = AstralTypography.TrackTitleList,
            )
            AstralSecondaryButton(
                text = "Tambah",
                icon = Icons.Rounded.Add,
                onClick = onAddClick,
            )
        }
        if (paths.isEmpty()) {
            Text(
                text = emptyHint,
                style = AstralTypography.SubtitleMeta,
            )
        } else {
            paths.sorted().forEach { path ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = AstralSpacing.MinTouchTarget),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = path,
                        style = AstralTypography.TechBadgeMono.copy(color = AstralColors.TextPrimary),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    AstralIconButton(
                        icon = Icons.Rounded.Close,
                        contentDescription = "Hapus $path",
                        tint = AstralColors.TextSecondary,
                        onClick = { onRemovePath(path) },
                    )
                }
            }
        }
    }
}

@Composable
private fun FolderPathDialog(
    title: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var path by rememberSaveable { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AstralColors.Surface1,
        titleContentColor = AstralColors.TextPrimary,
        textContentColor = AstralColors.TextPrimary,
        title = { Text(text = title, style = AstralTypography.TrackTitleLarge) },
        text = {
            OutlinedTextField(
                value = path,
                onValueChange = { path = it },
                label = { Text("Path direktori") },
                placeholder = { Text("/storage/emulated/0/Music") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(path) },
                enabled = path.isNotBlank(),
            ) {
                Text("Simpan")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal")
            }
        },
    )
}

private fun formatTimestamp(epochMs: Long): String {
    val formatter = SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.US)
    return formatter.format(Date(epochMs))
}
