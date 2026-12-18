package com.fahriadison.astral.feature.settings

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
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
import com.fahriadison.astral.core.model.AstralFontScale
import com.fahriadison.astral.core.model.AstralVisualStyle
import com.fahriadison.astral.core.model.AudioOutputRouteType
import com.fahriadison.astral.core.model.AudioPipelineStatus
import com.fahriadison.astral.core.model.EqConfig
import com.fahriadison.astral.core.model.EqPresets
import com.fahriadison.astral.core.model.ReplayGainMode
import com.fahriadison.astral.core.model.StreamAudioQuality
import com.fahriadison.astral.core.model.UsbDacRuntimeStatus
import com.fahriadison.astral.core.updater.ApkInstallLaunchResult
import com.fahriadison.astral.core.updater.AppUpdateStatus
import com.fahriadison.astral.core.updater.AppUpdaterUiState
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
    onOpenEqualizer: () -> Unit = {},
) {
    val context = LocalContext.current
    var folderDialogType by rememberSaveable { mutableStateOf<FolderRuleType?>(null) }
    var installStatusNote by rememberSaveable { mutableStateOf<String?>(null) }

    val usbDacStatus by viewModel.usbDacStatus.collectAsStateWithLifecycle()
    val audioPipelineStatus by viewModel.audioPipelineStatus.collectAsStateWithLifecycle()
    val appUpdateState by viewModel.appUpdateState.collectAsStateWithLifecycle()
    val dataTransferNotice by viewModel.dataTransferNotice.collectAsStateWithLifecycle()
    val prefs = uiState.preferences

    val bluetoothPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        viewModel.refreshAudioOutputState()
    }

    val unknownSourceLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) {
        viewModel.onInstallPermissionReturned()
    }

    val playerBackdropPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { pickedUri ->
        if (pickedUri != null) {
            viewModel.setCustomPlayerBackdropUri(pickedUri)
        }
    }

    val appWallpaperPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { pickedUri ->
        if (pickedUri != null) {
            viewModel.setCustomAppWallpaperUri(pickedUri)
        }
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { targetUri ->
        if (targetUri != null) {
            viewModel.exportBackupJson(context, targetUri)
        }
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { sourceUri ->
        if (sourceUri != null) {
            viewModel.restoreBackupJson(context, sourceUri)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.refreshAudioOutputState()
    }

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
                        text = "OBSIDIAN STUDIO · AUDIO & SUMBER",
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
                Text(
                    text = "Ukuran Teks",
                    style = AstralTypography.TrackTitleList,
                )
                Text(
                    text = "Skala ukuran huruf di seluruh aplikasi (${prefs.fontScale.scale}x).",
                    style = AstralTypography.SubtitleMeta,
                )
                Spacer(modifier = Modifier.height(AstralSpacing.Xs))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Sm),
                ) {
                    AstralFontScale.entries.forEach { fontScaleOption ->
                        AstralFilterChip(
                            label = fontScaleOption.label,
                            selected = prefs.fontScale == fontScaleOption,
                            onClick = { viewModel.setFontScale(fontScaleOption) },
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
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = AstralSpacing.Sm),
                    thickness = AstralShapeTokens.HairlineStroke,
                    color = AstralColors.BorderSubtle,
                )
                SettingToggleRow(
                    title = "Latar Sampul Layar Penuh",
                    description = "Tampilkan sampul buram sebagai latar layar putar penuh, atau warna solid bila nonaktif.",
                    checked = prefs.fullScreenArtworkBackdrop,
                    onCheckedChange = viewModel::setFullScreenArtworkBackdrop,
                )
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = AstralSpacing.Sm),
                    thickness = AstralShapeTokens.HairlineStroke,
                    color = AstralColors.BorderSubtle,
                )
                CustomImageSettingRow(
                    title = "Backdrop Pemutar Kustom",
                    description = if (prefs.customPlayerBackdropUri != null) {
                        "Gambar kustom aktif pada layar putar. Reset untuk kembali ke sampul album."
                    } else {
                        "Pilih foto dari galeri sebagai latar belakang Now Playing."
                    },
                    hasCustomImage = prefs.customPlayerBackdropUri != null,
                    onPickClick = {
                        playerBackdropPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                        )
                    },
                    onResetClick = { viewModel.setCustomPlayerBackdropUri(null) },
                )
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = AstralSpacing.Sm),
                    thickness = AstralShapeTokens.HairlineStroke,
                    color = AstralColors.BorderSubtle,
                )
                CustomImageSettingRow(
                    title = "Wallpaper Aplikasi",
                    description = if (prefs.customAppWallpaperUri != null) {
                        "Wallpaper kustom aktif pada latar Home dan Library."
                    } else {
                        "Pilih foto dari galeri sebagai latar layar utama aplikasi."
                    },
                    hasCustomImage = prefs.customAppWallpaperUri != null,
                    onPickClick = {
                        appWallpaperPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                        )
                    },
                    onResetClick = { viewModel.setCustomAppWallpaperUri(null) },
                )
            }
        }

        item(key = "dsp_tools") {
            SectionTitle(title = "Audio DSP & Equalizer")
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
                SettingToggleRow(
                    title = "Normalisasi Volume (ReplayGain)",
                    description = "Seimbangkan kenyaringan antar lagu (-18 LUFS), otomatis nonaktif pada USB DAC Bit-Perfect.",
                    checked = prefs.replayGainEnabled,
                    onCheckedChange = viewModel::setReplayGainEnabled,
                )
                if (prefs.replayGainEnabled) {
                    Spacer(modifier = Modifier.height(AstralSpacing.Sm))
                    Text(
                        text = "Mode normalisasi",
                        style = AstralTypography.TrackTitleList,
                    )
                    Spacer(modifier = Modifier.height(AstralSpacing.Xs))
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Sm),
                        verticalArrangement = Arrangement.spacedBy(AstralSpacing.Xs),
                    ) {
                        ReplayGainMode.entries.forEach { mode ->
                            AstralFilterChip(
                                label = mode.label,
                                selected = prefs.replayGainMode == mode,
                                onClick = { viewModel.setReplayGainMode(mode) },
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = if (prefs.replayGainMode == ReplayGainMode.ALBUM) {
                            "Pertahankan dinamika relatif antar track di dalam satu album."
                        } else {
                            "Samakan level volume masing-masing track secara independen."
                        },
                        style = AstralTypography.SubtitleMeta,
                    )
                }
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = AstralSpacing.Sm),
                    thickness = AstralShapeTokens.HairlineStroke,
                    color = AstralColors.BorderSubtle,
                )
                val boostActive = prefs.audioBoostPercent > 100
                SettingToggleRow(
                    title = "Gain Boost (100% - 200%)",
                    description = "Tingkatkan volume output independen dari EQ via DynamicsProcessing. Otomatis dibatasi limiter anti-clipping dan bypass saat Bit-Perfect.",
                    checked = boostActive,
                    onCheckedChange = { enable ->
                        viewModel.setAudioBoostPercent(if (enable) 125 else 100)
                    },
                )
                if (boostActive) {
                    Spacer(modifier = Modifier.height(AstralSpacing.Sm))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Level Boost",
                            style = AstralTypography.TrackTitleList,
                        )
                        val boostDb = (20f * kotlin.math.log10(prefs.audioBoostPercent / 100f))
                        Text(
                            text = "${prefs.audioBoostPercent}% (+${String.format(java.util.Locale.US, "%.1f", boostDb)} dB)",
                            style = AstralTypography.TechBadgeMono.copy(
                                color = MaterialTheme.colorScheme.primary,
                            ),
                        )
                    }
                    Slider(
                        value = prefs.audioBoostPercent.toFloat(),
                        onValueChange = { raw ->
                            val stepSnapped = ((raw.coerceIn(100f, 200f) + 2.5f) / 5f).toInt() * 5
                            if (stepSnapped != prefs.audioBoostPercent) {
                                viewModel.setAudioBoostPercent(stepSnapped)
                            }
                        },
                        valueRange = 100f..200f,
                        steps = 19,
                        colors = SliderDefaults.colors(
                            thumbColor = MaterialTheme.colorScheme.primary,
                            activeTrackColor = MaterialTheme.colorScheme.primary,
                            inactiveTrackColor = AstralColors.ScrubberInactive,
                        ),
                    )
                }
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = AstralSpacing.Sm),
                    thickness = AstralShapeTokens.HairlineStroke,
                    color = AstralColors.BorderSubtle,
                )
                SettingToggleRow(
                    title = "Lewati Hening (Skip Silence)",
                    description = "Percepat segmen senyap di bawah -45 dBFS via playbackParameters, otomatis nonaktif pada Bit-Perfect.",
                    checked = prefs.skipSilenceEnabled,
                    onCheckedChange = viewModel::setSkipSilenceEnabled,
                )
            }
        }

        item(key = "audio_output") {
            SectionTitle(title = "Output Audio & Hi-Res")
            Spacer(modifier = Modifier.height(AstralSpacing.Sm))
            AstralSurfaceCard {
                ActiveOutputRouteBlock(
                    pipeline = audioPipelineStatus,
                    onRequestBluetoothPermission = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            bluetoothPermissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
                        }
                    },
                )
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = AstralSpacing.Sm),
                    thickness = AstralShapeTokens.HairlineStroke,
                    color = AstralColors.BorderSubtle,
                )
                SettingToggleRow(
                    title = "Mode Bit-Perfect USB DAC",
                    description = "Rute audio PCM langsung ke USB DAC lewat AAudio Exclusive atau USB Mixer bila kompatibel.",
                    checked = prefs.usbDacBitPerfectEnabled,
                    onCheckedChange = viewModel::setUsbDacBitPerfectEnabled,
                )
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = AstralSpacing.Sm),
                    thickness = AstralShapeTokens.HairlineStroke,
                    color = AstralColors.BorderSubtle,
                )
                UsbDacDeviceSummaryBlock(
                    status = usbDacStatus,
                    onRequestUsbPermission = { viewModel.requestUsbDacPermission() },
                )
            }
        }

        item(key = "online_sources") {
            SectionTitle(title = "Sumber Online")
            Spacer(modifier = Modifier.height(AstralSpacing.Sm))
            AstralSurfaceCard {
                SettingToggleRow(
                    title = "YouTube Music Terintegrasi",
                    description = "Jelajahi, cari, dan streaming audio dari music.youtube.com tanpa login atau API key.",
                    checked = uiState.preferences.ytMusicEnabled,
                    onCheckedChange = { viewModel.setYtMusicEnabled(it) },
                )
                if (uiState.preferences.ytMusicEnabled) {
                    val qualityControls = listOf(
                        Triple(
                            "Kualitas audio Wi-Fi",
                            uiState.preferences.ytAudioQualityWifi,
                            viewModel::setYtAudioQualityWifi,
                        ),
                        Triple(
                            "Kualitas audio Data Seluler",
                            uiState.preferences.ytAudioQualityCellular,
                            viewModel::setYtAudioQualityCellular,
                        ),
                    )
                    qualityControls.forEach { (label, selectedQuality, onSelectQuality) ->
                        Spacer(modifier = Modifier.height(AstralSpacing.Sm))
                        Text(
                            text = label,
                            style = AstralTypography.TrackTitleList,
                        )
                        Spacer(modifier = Modifier.height(AstralSpacing.Xs))
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Sm),
                            verticalArrangement = Arrangement.spacedBy(AstralSpacing.Xs),
                        ) {
                            StreamAudioQuality.entries.forEach { quality ->
                                AstralFilterChip(
                                    label = quality.label,
                                    selected = selectedQuality == quality,
                                    onClick = { onSelectQuality(quality) },
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = selectedQuality.detail,
                            style = AstralTypography.SubtitleMeta,
                        )
                    }
                }
                HorizontalDivider(
                    color = AstralColors.BorderSubtle,
                    modifier = Modifier.padding(vertical = AstralSpacing.Md),
                )
                SettingToggleRow(
                    title = "Lirik Online (LrcLib)",
                    description = "Ambil lirik tersinkronisasi dari lrclib.net bila .lrc lokal atau tag tersemat tidak ditemukan.",
                    checked = prefs.onlineLyricsEnabled,
                    onCheckedChange = viewModel::setOnlineLyricsEnabled,
                )
                HorizontalDivider(
                    color = AstralColors.BorderSubtle,
                    modifier = Modifier.padding(vertical = AstralSpacing.Md),
                )
                SettingToggleRow(
                    title = "Simpan riwayat pencarian",
                    description = "Simpan hingga 10 kata kunci pencarian terakhir secara lokal.",
                    checked = prefs.saveSearchHistory,
                    onCheckedChange = viewModel::setSaveSearchHistory,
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
                        text = "Izin notifikasi belum aktif, kontrol pemutar di lockscreen tidak muncul.",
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
                    title = "Lanjutkan saat headset terhubung",
                    description = "Otomatis putar ulang sesi terakhir saat headset kabel, Bluetooth A2DP, atau USB DAC tersambung.",
                    checked = prefs.resumeOnHeadsetConnect,
                    onCheckedChange = viewModel::setResumeOnHeadsetConnect,
                )
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = AstralSpacing.Sm),
                    thickness = AstralShapeTokens.HairlineStroke,
                    color = AstralColors.BorderSubtle,
                )
                SettingToggleRow(
                    title = "Kirim status putar ke Scrobbler",
                    description = "Kirim broadcast standar (metachanged/playstatechanged) untuk Pano Scrobbler / Last.fm.",
                    checked = prefs.broadcastPlaybackStatus,
                    onCheckedChange = viewModel::setBroadcastPlaybackStatus,
                )
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = AstralSpacing.Sm),
                    thickness = AstralShapeTokens.HairlineStroke,
                    color = AstralColors.BorderSubtle,
                )
                SettingToggleRow(
                    title = "Pisahkan multi-artis otomatis",
                    description = "Pisahkan kolaborasi (feat., ;, &, ,) di tab Artists sambil menjaga nama band seperti AC/DC atau Simon & Garfunkel.",
                    checked = prefs.splitMultiArtists,
                    onCheckedChange = viewModel::setSplitMultiArtists,
                )
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = AstralSpacing.Sm),
                    thickness = AstralShapeTokens.HairlineStroke,
                    color = AstralColors.BorderSubtle,
                )
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Crossfade antar lagu",
                            style = AstralTypography.TrackTitleList,
                        )
                        Text(
                            text = if (prefs.crossfadeSeconds == 0) "Mati" else "${prefs.crossfadeSeconds} detik",
                            style = AstralTypography.TechBadgeMono.copy(color = MaterialTheme.colorScheme.primary),
                        )
                    }
                    Text(
                        text = "Transisi fade-out & fade-in halus (0–12 dtk). Otomatis nonaktif saat USB DAC Bit-Perfect aktif.",
                        style = AstralTypography.SubtitleMeta,
                    )
                    androidx.compose.material3.Slider(
                        value = prefs.crossfadeSeconds.toFloat(),
                        onValueChange = { raw -> viewModel.setCrossfadeSeconds(kotlin.math.round(raw).toInt()) },
                        valueRange = 0f..12f,
                        steps = 11,
                    )
                }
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
            SectionTitle(title = "Tentang Aplikasi & Pembaruan")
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
                    text = "Pemutar audio lokal, USB DAC Bit-Perfect, Bluetooth Hi-Res, serta streaming YouTube Music berbasis Kotlin, Jetpack Compose, dan AndroidX Media3.",
                    style = AstralTypography.SubtitleMeta,
                )
                Spacer(modifier = Modifier.height(AstralSpacing.Md))
                DeveloperProfileCard(
                    onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse(DEVELOPER_GITHUB_URL))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }
                    },
                )
                HorizontalDivider(
                    color = AstralColors.BorderSubtle,
                    modifier = Modifier.padding(vertical = AstralSpacing.Md),
                )
                AppUpdaterSectionBlock(
                    state = appUpdateState,
                    ignoredVersion = prefs.ignoredUpdateVersion,
                    installStatusNote = installStatusNote,
                    onCheckUpdates = {
                        installStatusNote = null
                        viewModel.checkForUpdates()
                    },
                    onDownloadApk = {
                        installStatusNote = null
                        viewModel.downloadUpdateApk()
                    },
                    onInstallApk = {
                        installStatusNote = null
                        launchApkInstallFlow(
                            context = context,
                            viewModel = viewModel,
                            onNeedsPermission = { settingsIntent ->
                                unknownSourceLauncher.launch(settingsIntent)
                            },
                            onStatusMessage = { msg -> installStatusNote = msg },
                        )
                    },
                    onOpenReleasePage = { url ->
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }
                    },
                    onIgnoreVersion = viewModel::ignoreUpdateVersion,
                    onRestoreIgnoredVersion = viewModel::clearIgnoredUpdateVersion,
                )
                HorizontalDivider(
                    color = AstralColors.BorderSubtle,
                    modifier = Modifier.padding(vertical = AstralSpacing.Md),
                )
                Text(
                    text = "PEMBERITAHUAN LEGAL & PENGGUNAAN ETIS",
                    style = AstralTypography.TechBadgeMono,
                )
                Spacer(modifier = Modifier.height(AstralSpacing.Xs))
                Text(
                    text = "Astral adalah unofficial client dan bukan produk, layanan, atau afiliasi resmi Google LLC maupun YouTube. " +
                        "Seluruh konten audio, sampul album, dan metadata tetap menjadi hak milik masing-masing artis, label, atau pemegang hak cipta. " +
                        "Integrasi daring ini hanya untuk streaming langsung tanpa fitur unduh atau rip media, dan tidak membuat klaim pemblokiran iklan.",
                    style = AstralTypography.SubtitleMeta,
                )
            }
        }

        item(key = "backup_restore") {
            SectionTitle(title = "Cadangan & Ekspor Data")
            Spacer(modifier = Modifier.height(AstralSpacing.Sm))
            AstralSurfaceCard {
                Text(
                    text = "Backup & Restore (JSON)",
                    style = AstralTypography.TrackTitleList,
                )
                Text(
                    text = "Simpan dan pulihkan playlist, favorit, preferensi, serta preset equalizer kustom.",
                    style = AstralTypography.SubtitleMeta,
                )
                Spacer(modifier = Modifier.height(AstralSpacing.Sm))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Sm),
                ) {
                    AstralPrimaryButton(
                        text = "Ekspor JSON",
                        onClick = {
                            exportBackupLauncher.launch("astral-backup-${java.time.LocalDate.now()}.json")
                        },
                        modifier = Modifier.weight(1f),
                    )
                    AstralSecondaryButton(
                        text = "Pulihkan",
                        onClick = {
                            importBackupLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
                dataTransferNotice?.let { notice ->
                    Spacer(modifier = Modifier.height(AstralSpacing.Sm))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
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
                            contentDescription = "Tutup notifikasi backup",
                            onClick = viewModel::clearDataTransferNotice,
                        )
                    }
                }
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
private fun ActiveOutputRouteBlock(
    pipeline: AudioPipelineStatus,
    onRequestBluetoothPermission: () -> Unit,
) {
    val bt = pipeline.bluetoothStatus
    val icon = when (pipeline.outputRouteType) {
        AudioOutputRouteType.USB_DAC -> Icons.Rounded.Usb
        AudioOutputRouteType.BLUETOOTH_A2DP,
        AudioOutputRouteType.BLUETOOTH_LE -> Icons.Rounded.Bluetooth
        AudioOutputRouteType.WIRED_HEADSET -> Icons.Rounded.Headphones
        else -> Icons.Rounded.Speaker
    }

    Column(verticalArrangement = Arrangement.spacedBy(AstralSpacing.Sm)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Md),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (bt.isHiResCodec || pipeline.outputRouteType == AudioOutputRouteType.USB_DAC) {
                    MaterialTheme.colorScheme.primary
                } else {
                    AstralColors.TextSecondary
                },
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = pipeline.outputDeviceName,
                    style = AstralTypography.TrackTitleList,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${pipeline.outputTransportLabel} · ${pipeline.resamplerStatus}",
                    style = AstralTypography.SubtitleMeta,
                    color = AstralColors.TextSecondary,
                )
                if (bt.isConnected) {
                    val streamDetail = buildList {
                        add(if (bt.isHiResCodec) "${bt.codecName} (Hi-Res)" else bt.codecName)
                        bt.negotiatedSampleRateHz?.let { rate ->
                            add(if (rate % 1000 == 0) "${rate / 1000} kHz" else String.format(Locale.US, "%.1f kHz", rate / 1000.0))
                        }
                        bt.negotiatedBitsPerSample?.let { bits -> add("$bits-bit") }
                        bt.qualityLabel?.let(::add)
                    }.joinToString(" · ")
                    Text(
                        text = streamDetail,
                        style = AstralTypography.TechBadgeMono,
                        color = if (bt.isHiResCodec) MaterialTheme.colorScheme.primary else AstralColors.TextSecondary,
                    )
                    if (!bt.fallbackNote.isNullOrBlank()) {
                        Text(
                            text = bt.fallbackNote,
                            style = AstralTypography.SubtitleMeta,
                        )
                    }
                    if (bt.supportedCodecs.isNotEmpty()) {
                        Text(
                            text = "Didukung headset: ${bt.supportedCodecs.joinToString(" · ")}",
                            style = AstralTypography.TechBadgeMono,
                        )
                    }
                }
            }
        }

        if (bt.needsBluetoothPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            AstralSecondaryButton(
                text = "Izinkan Status Codec Bluetooth",
                icon = Icons.Rounded.Bluetooth,
                onClick = onRequestBluetoothPermission,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun AppUpdaterSectionBlock(
    state: AppUpdaterUiState,
    ignoredVersion: String?,
    installStatusNote: String?,
    onCheckUpdates: () -> Unit,
    onDownloadApk: () -> Unit,
    onInstallApk: () -> Unit,
    onOpenReleasePage: (String) -> Unit,
    onIgnoreVersion: (String) -> Unit,
    onRestoreIgnoredVersion: () -> Unit,
) {
    val release = state.release
    val isBusy = state.status == AppUpdateStatus.CHECKING || state.status == AppUpdateStatus.DOWNLOADING
    val hasPendingUpdate = state.status == AppUpdateStatus.UPDATE_AVAILABLE ||
        state.status == AppUpdateStatus.DOWNLOADING ||
        state.status == AppUpdateStatus.READY_TO_INSTALL ||
        state.status == AppUpdateStatus.NEEDS_INSTALL_PERMISSION
    val isIgnored = release != null &&
        ignoredVersion != null &&
        ignoredVersion == release.versionName &&
        (
            state.status == AppUpdateStatus.UPDATE_AVAILABLE ||
                state.status == AppUpdateStatus.READY_TO_INSTALL ||
                state.status == AppUpdateStatus.NEEDS_INSTALL_PERMISSION
            )
    val showReleaseDetails = release != null &&
        !isIgnored &&
        (hasPendingUpdate || state.status == AppUpdateStatus.UP_TO_DATE || state.status == AppUpdateStatus.IDLE)

    Column(verticalArrangement = Arrangement.spacedBy(AstralSpacing.Sm)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Pembaruan Aplikasi",
                    style = AstralTypography.TrackTitleList,
                )
                Text(
                    text = when (state.status) {
                        AppUpdateStatus.IDLE -> "Periksa rilis terbaru secara manual dari GitHub FahriAdison/Astral."
                        AppUpdateStatus.CHECKING -> "Memeriksa rilis terbaru di GitHub..."
                        AppUpdateStatus.UP_TO_DATE -> "Sudah menggunakan versi terbaru (v${BuildConfig.VERSION_NAME})."
                        AppUpdateStatus.UPDATE_AVAILABLE -> "Tersedia pembaruan v${release?.versionName ?: ""}."
                        AppUpdateStatus.DOWNLOADING -> "Mengunduh paket pembaruan..."
                        AppUpdateStatus.READY_TO_INSTALL -> "APK pembaruan siap dipasang."
                        AppUpdateStatus.NEEDS_INSTALL_PERMISSION -> "Menunggu izin pemasangan aplikasi."
                        AppUpdateStatus.ERROR -> state.errorMessage ?: "Gagal memeriksa pembaruan."
                    },
                    style = AstralTypography.SubtitleMeta,
                    color = if (state.status == AppUpdateStatus.ERROR) {
                        MaterialTheme.colorScheme.error
                    } else {
                        AstralColors.TextSecondary
                    },
                )
            }
            if (state.status == AppUpdateStatus.CHECKING) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }

        AstralSecondaryButton(
            text = if (state.status == AppUpdateStatus.CHECKING) {
                "Memeriksa..."
            } else {
                "Periksa Pembaruan"
            },
            icon = Icons.Rounded.SystemUpdate,
            enabled = !isBusy,
            onClick = onCheckUpdates,
            modifier = Modifier.fillMaxWidth(),
        )

        if (isIgnored && release != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(AstralShapeTokens.SurfaceCorner))
                    .background(AstralColors.Surface2)
                    .border(
                        width = AstralShapeTokens.HairlineStroke,
                        color = AstralColors.BorderSubtle,
                        shape = RoundedCornerShape(AstralShapeTokens.SurfaceCorner),
                    )
                    .padding(horizontal = AstralSpacing.Md, vertical = AstralSpacing.Sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Versi ${release.versionName} diabaikan.",
                    style = AstralTypography.SubtitleMeta,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = onRestoreIgnoredVersion,
                    modifier = Modifier.defaultMinSize(minHeight = AstralSpacing.MinTouchTarget),
                ) {
                    Text("Tampilkan")
                }
            }
        } else if (showReleaseDetails && release != null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(AstralShapeTokens.SurfaceCorner))
                    .background(AstralColors.Surface2)
                    .border(
                        width = AstralShapeTokens.HairlineStroke,
                        color = AstralColors.BorderSubtle,
                        shape = RoundedCornerShape(AstralShapeTokens.SurfaceCorner),
                    )
                    .padding(AstralSpacing.Md),
                verticalArrangement = Arrangement.spacedBy(AstralSpacing.Sm),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = release.title.ifBlank { "Astral ${release.versionName}" },
                        style = AstralTypography.TrackTitleList,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "v${release.versionName}",
                        style = AstralTypography.TechBadgeMono.copy(color = MaterialTheme.colorScheme.primary),
                    )
                }

                if (hasPendingUpdate && release.apkSizeBytes > 0L) {
                    val mbText = String.format(Locale.US, "%.1f MB", release.apkSizeBytes / (1024.0 * 1024.0))
                    Text(
                        text = "${release.apkName ?: "APK"} · $mbText",
                        style = AstralTypography.TechBadgeMono,
                    )
                }

                var changelogExpanded by rememberSaveable(release.versionName) { mutableStateOf(false) }
                val changelogCardShape = RoundedCornerShape(AstralShapeTokens.SurfaceCorner)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = AstralSpacing.MinTouchTarget)
                        .clip(changelogCardShape)
                        .background(AstralColors.Surface1)
                        .border(
                            width = AstralShapeTokens.HairlineStroke,
                            color = AstralColors.BorderSubtle,
                            shape = changelogCardShape,
                        )
                        .clickable(role = Role.Button) { changelogExpanded = !changelogExpanded }
                        .padding(horizontal = AstralSpacing.Sm, vertical = AstralSpacing.Xs),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "CHANGELOG v${release.versionName}",
                        style = AstralTypography.TechBadgeMono.copy(color = AstralColors.TextPrimary),
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = if (changelogExpanded) "Tutup" else "Lihat",
                            style = AstralTypography.SubtitleMeta,
                        )
                        Icon(
                            imageVector = if (changelogExpanded) {
                                Icons.Rounded.KeyboardArrowUp
                            } else {
                                Icons.Rounded.KeyboardArrowDown
                            },
                            contentDescription = if (changelogExpanded) "Tutup changelog" else "Lihat changelog",
                            tint = AstralColors.TextSecondary,
                        )
                    }
                }

                AnimatedVisibility(visible = changelogExpanded) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 220.dp)
                            .clip(changelogCardShape)
                            .background(AstralColors.Surface1)
                            .border(
                                width = AstralShapeTokens.HairlineStroke,
                                color = AstralColors.BorderSubtle,
                                shape = changelogCardShape,
                            )
                            .padding(AstralSpacing.Sm)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        Text(
                            text = remember(release.changelog) { renderMarkdownLite(release.changelog) },
                            style = AstralTypography.SubtitleMeta.copy(color = AstralColors.TextPrimary),
                        )
                    }
                }

                if (state.status == AppUpdateStatus.DOWNLOADING) {
                    val fraction = state.downloadProgress
                    if (fraction != null) {
                        LinearProgressIndicator(
                            progress = { fraction },
                            modifier = Modifier.fillMaxWidth(),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = AstralColors.Surface1,
                        )
                        val curMb = String.format(Locale.US, "%.1f", state.downloadedBytes / (1024.0 * 1024.0))
                        val totalMb = String.format(Locale.US, "%.1f", state.totalBytes / (1024.0 * 1024.0))
                        Text(
                            text = "Mengunduh APK: $curMb MB / $totalMb MB (${(fraction * 100).toInt()}%)",
                            style = AstralTypography.TechBadgeMono,
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth(),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = AstralColors.Surface1,
                        )
                    }
                } else if (
                    state.status == AppUpdateStatus.READY_TO_INSTALL ||
                    state.status == AppUpdateStatus.NEEDS_INSTALL_PERMISSION
                ) {
                    AstralPrimaryButton(
                        text = "Pasang Pembaruan",
                        icon = Icons.Rounded.SystemUpdate,
                        onClick = onInstallApk,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else if (state.status == AppUpdateStatus.UPDATE_AVAILABLE && release.apkUrl != null) {
                    AstralPrimaryButton(
                        text = "Unduh APK",
                        icon = Icons.Rounded.Download,
                        onClick = onDownloadApk,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    AstralSecondaryButton(
                        text = "Buka Halaman Rilis",
                        onClick = { onOpenReleasePage(release.htmlUrl) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                if (!installStatusNote.isNullOrBlank()) {
                    Text(
                        text = installStatusNote,
                        style = AstralTypography.SubtitleMeta,
                        color = AstralColors.TextSecondary,
                    )
                }

                if (state.status == AppUpdateStatus.UPDATE_AVAILABLE ||
                    state.status == AppUpdateStatus.READY_TO_INSTALL ||
                    state.status == AppUpdateStatus.NEEDS_INSTALL_PERMISSION
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton(
                            onClick = { onIgnoreVersion(release.versionName) },
                            modifier = Modifier.defaultMinSize(minHeight = AstralSpacing.MinTouchTarget),
                        ) {
                            Text(
                                text = "Jangan tampilkan versi ini",
                                style = AstralTypography.SubtitleMeta,
                            )
                        }
                    }
                }
            }
        }
    }
}

internal fun launchApkInstallFlow(
    context: Context,
    viewModel: AstralViewModel,
    onNeedsPermission: (Intent) -> Unit,
    onStatusMessage: (String) -> Unit,
) {
    when (val launch = viewModel.buildUpdateInstallLaunch(context)) {
        is ApkInstallLaunchResult.ReadyIntent -> {
            runCatching { context.startActivity(launch.intent) }
                .onFailure { err ->
                    onStatusMessage(err.message ?: "Gagal membuka pemasang paket.")
                }
        }
        is ApkInstallLaunchResult.NeedsUnknownSourcePermission -> {
            onStatusMessage("Izinkan instalasi dari sumber tidak dikenal pada Pengaturan, lalu ketuk Pasang Pembaruan.")
            runCatching { onNeedsPermission(launch.settingsIntent) }
                .onFailure {
                    onStatusMessage("Buka Pengaturan Keamanan untuk mengizinkan pemasangan APK.")
                }
        }
        is ApkInstallLaunchResult.Failure -> {
            onStatusMessage(launch.message)
        }
    }
}

internal const val CHANGELOG_FALLBACK_TEXT = "Lihat changelog di GitHub"
private const val DEVELOPER_GITHUB_NAME = "FahriAdison"
private const val DEVELOPER_GITHUB_HANDLE = "@FahriAdison"
private const val DEVELOPER_GITHUB_URL = "https://github.com/FahriAdison"
private const val DEVELOPER_GITHUB_AVATAR_URL = "https://github.com/FahriAdison.png"

private val BADGE_LINK_REGEX = Regex("""\[!\[[^\]]*]\([^)]*\)]\([^)]*\)""")
private val MARKDOWN_IMAGE_REGEX = Regex("""!\[[^\]]*]\([^)]*\)""")
private val HTML_IMG_REGEX = Regex("""<img\b[^>]*>""", RegexOption.IGNORE_CASE)
private val MARKDOWN_LINK_REGEX = Regex("""\[([^\]]+)]\([^)]+\)""")
private val CHECKBOX_MARKER_REGEX = Regex("""\[[xX\s]]\s*""")
private val HORIZONTAL_RULE_REGEX = Regex("""^([-*_])\1{2,}$""")

/**
 * Strips badges, markdown/HTML images, task checkboxes, and link URLs from GitHub
 * release notes while keeping readable headings, bullets, inline styling, and fallback copy.
 */
internal fun sanitizeChangelogMarkdown(raw: String): String {
    val unified = raw.replace("\r\n", "\n").trim()
    if (unified.isEmpty()) return CHANGELOG_FALLBACK_TEXT

    val cleanedLines = ArrayList<String>()
    var prevBlank = true
    for (rawLine in unified.lines()) {
        var line = rawLine
            .replace(BADGE_LINK_REGEX, "")
            .replace(MARKDOWN_IMAGE_REGEX, "")
            .replace(HTML_IMG_REGEX, "")
            .replace(MARKDOWN_LINK_REGEX, "$1")
            .replace(CHECKBOX_MARKER_REGEX, "")
            .trimEnd()

        val trimmed = line.trim()
        if (HORIZONTAL_RULE_REGEX.matches(trimmed)) {
            continue
        }
        if (trimmed.isEmpty()) {
            if (!prevBlank) {
                cleanedLines.add("")
                prevBlank = true
            }
            continue
        }
        cleanedLines.add(line)
        prevBlank = false
    }

    while (cleanedLines.isNotEmpty() && cleanedLines.last().isEmpty()) {
        cleanedLines.removeAt(cleanedLines.lastIndex)
    }
    return if (cleanedLines.isEmpty()) {
        CHANGELOG_FALLBACK_TEXT
    } else {
        cleanedLines.joinToString("\n")
    }
}

internal fun renderMarkdownLite(raw: String): AnnotatedString {
    val normalized = sanitizeChangelogMarkdown(raw)
    return buildAnnotatedString {
        val lines = normalized.lines()
        lines.forEachIndexed { idx, line ->
            val trimmed = line.trimStart()
            when {
                trimmed.startsWith("### ") || trimmed.startsWith("## ") || trimmed.startsWith("# ") -> {
                    val headingText = trimmed.dropWhile { it == '#' }.trimStart()
                    withStyle(SpanStyle(fontWeight = FontWeight.Medium, color = AstralColors.TextPrimary)) {
                        appendInlineMarkdown(headingText)
                    }
                }
                trimmed.startsWith("- ") || trimmed.startsWith("* ") || trimmed.startsWith("+ ") -> {
                    append("• ")
                    appendInlineMarkdown(trimmed.drop(2))
                }
                else -> appendInlineMarkdown(line)
            }
            if (idx < lines.lastIndex) {
                append('\n')
            }
        }
    }
}

@Composable
private fun DeveloperProfileCard(
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    val cardShape = RoundedCornerShape(AstralShapeTokens.SurfaceCorner)
    val avatarRequest = remember(context) {
        ImageRequest.Builder(context)
            .data(DEVELOPER_GITHUB_AVATAR_URL)
            .crossfade(true)
            .build()
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = AstralSpacing.MinTouchTarget)
            .clip(cardShape)
            .background(AstralColors.Surface2)
            .border(
                width = AstralShapeTokens.HairlineStroke,
                color = AstralColors.BorderSubtle,
                shape = cardShape,
            )
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = AstralSpacing.Md, vertical = AstralSpacing.Sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Md),
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(AstralColors.Surface1)
                .border(
                    width = AstralShapeTokens.HairlineStroke,
                    color = AstralColors.BorderSubtle,
                    shape = CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Person,
                contentDescription = null,
                tint = AstralColors.TextSecondary,
                modifier = Modifier.size(22.dp),
            )
            AsyncImage(
                model = avatarRequest,
                contentDescription = "Avatar $DEVELOPER_GITHUB_NAME",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = DEVELOPER_GITHUB_NAME,
                style = AstralTypography.TrackTitleList,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = DEVELOPER_GITHUB_HANDLE,
                style = AstralTypography.SubtitleMeta.copy(color = MaterialTheme.colorScheme.primary),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "Developer",
                style = AstralTypography.TechBadgeMono,
                maxLines = 1,
            )
        }
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = "Buka profil GitHub",
            tint = AstralColors.TextSecondary,
        )
    }
}

private fun AnnotatedString.Builder.appendInlineMarkdown(text: String) {
    var i = 0
    val n = text.length
    while (i < n) {
        if (i + 1 < n && text[i] == '*' && text[i + 1] == '*') {
            val end = text.indexOf("**", startIndex = i + 2)
            if (end > i + 2) {
                withStyle(SpanStyle(fontWeight = FontWeight.Medium)) {
                    append(text.substring(i + 2, end))
                }
                i = end + 2
                continue
            }
        }
        if (text[i] == '`') {
            val end = text.indexOf('`', startIndex = i + 1)
            if (end > i + 1) {
                withStyle(
                    SpanStyle(
                        fontFamily = FontFamily.Default,
                        background = AstralColors.Surface2,
                    ),
                ) {
                    append(text.substring(i + 1, end))
                }
                i = end + 1
                continue
            }
        }
        append(text[i])
        i++
    }
}

@Composable
private fun UsbDacDeviceSummaryBlock(
    status: UsbDacRuntimeStatus,
    onRequestUsbPermission: () -> Unit,
) {
    val device = status.activeDevice
    Column(verticalArrangement = Arrangement.spacedBy(AstralSpacing.Sm)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Md),
        ) {
            Icon(
                imageVector = Icons.Rounded.Usb,
                contentDescription = null,
                tint = if (status.isBitPerfectActive) {
                    MaterialTheme.colorScheme.primary
                } else {
                    AstralColors.TextSecondary
                },
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = device?.productName ?: "Tidak ada USB DAC terhubung",
                    style = AstralTypography.TrackTitleList,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = status.statusMessage,
                    style = AstralTypography.SubtitleMeta,
                    color = if (status.isBitPerfectActive) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        AstralColors.TextSecondary
                    },
                )
                if (device != null && device.supportedRates.isNotEmpty()) {
                    val ratesLabel = device.supportedRates.joinToString(" · ") { rate ->
                        if (rate % 1000 == 0) "${rate / 1000} kHz" else String.format(Locale.US, "%.1f kHz", rate / 1000.0)
                    }
                    Text(
                        text = "Rates: $ratesLabel",
                        style = AstralTypography.TechBadgeMono,
                    )
                }
            }
        }

        if (device?.needsUsbPermission == true) {
            AstralSecondaryButton(
                text = "Izinkan Akses USB DAC",
                icon = Icons.Rounded.Usb,
                onClick = onRequestUsbPermission,
                modifier = Modifier.fillMaxWidth(),
            )
        }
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
private fun CustomImageSettingRow(
    title: String,
    description: String,
    hasCustomImage: Boolean,
    onPickClick: () -> Unit,
    onResetClick: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(AstralSpacing.Sm)) {
        Column {
            Text(
                text = title,
                style = AstralTypography.TrackTitleList,
            )
            Text(
                text = description,
                style = AstralTypography.SubtitleMeta,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AstralSecondaryButton(
                text = if (hasCustomImage) "Ganti Gambar" else "Pilih Gambar",
                onClick = onPickClick,
                modifier = Modifier.weight(1f),
            )
            if (hasCustomImage) {
                TextButton(
                    onClick = onResetClick,
                    modifier = Modifier.defaultMinSize(minHeight = AstralSpacing.MinTouchTarget),
                ) {
                    Text(
                        text = "Reset",
                        style = AstralTypography.SubtitleMeta.copy(color = AstralColors.Error),
                        maxLines = 1,
                    )
                }
            }
        }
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
                modifier = Modifier.defaultMinSize(minHeight = AstralSpacing.MinTouchTarget),
            ) {
                Text("Simpan")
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

private fun formatTimestamp(epochMs: Long): String {
    val formatter = SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.US)
    return formatter.format(Date(epochMs))
}
