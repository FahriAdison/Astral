package com.fahriadison.astral.feature.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fahriadison.astral.core.designsystem.AstralColors
import com.fahriadison.astral.core.designsystem.AstralGlassSurface
import com.fahriadison.astral.core.designsystem.AstralGlassTier
import com.fahriadison.astral.core.designsystem.AstralGlassTokens
import com.fahriadison.astral.core.designsystem.AstralSecondaryButton
import com.fahriadison.astral.core.designsystem.AstralShapeTokens
import com.fahriadison.astral.core.designsystem.AstralSpacing
import com.fahriadison.astral.core.designsystem.AstralSurfaceCard
import com.fahriadison.astral.core.designsystem.AstralTypography
import com.fahriadison.astral.core.designsystem.AudioTelemetryPill
import com.fahriadison.astral.core.designsystem.LocalAstralVisualStyle
import com.fahriadison.astral.core.model.AstralVisualStyle
import com.fahriadison.astral.core.model.AudioOutputRouteType
import com.fahriadison.astral.core.model.AudioPipelineStatus
import com.fahriadison.astral.core.model.AudioSpec
import com.fahriadison.astral.core.model.BluetoothCodecRuntimeStatus
import com.fahriadison.astral.core.model.Track
import com.fahriadison.astral.core.model.UsbDacRuntimeStatus
import com.fahriadison.astral.core.model.UsbDacTransportMode
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioInfoSheet(
    track: Track,
    activeAudioSpec: AudioSpec?,
    onDismiss: () -> Unit,
    onEditTags: (() -> Unit)? = null,
    usbDacStatus: UsbDacRuntimeStatus? = null,
    audioPipelineStatus: AudioPipelineStatus = AudioPipelineStatus(),
) {
    val spec = activeAudioSpec ?: track.audioSpec
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val isLiquid = LocalAstralVisualStyle.current == AstralVisualStyle.LIQUID_GLASS
    val sheetBg = if (isLiquid) AstralGlassTokens.SheetBackdropTint else AstralColors.Surface1
    val bt = audioPipelineStatus.bluetoothStatus
    val btConnected = bt.isConnected ||
        audioPipelineStatus.outputRouteType == AudioOutputRouteType.BLUETOOTH_A2DP ||
        audioPipelineStatus.outputRouteType == AudioOutputRouteType.BLUETOOTH_LE

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = sheetBg,
        contentColor = AstralColors.TextPrimary,
        shape = RoundedCornerShape(
            topStart = AstralShapeTokens.SheetCorner,
            topEnd = AstralShapeTokens.SheetCorner,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = AstralSpacing.ScreenHorizontal)
                .padding(bottom = AstralSpacing.Xl),
            verticalArrangement = Arrangement.spacedBy(AstralSpacing.Md),
        ) {
            val headerContent: @Composable () -> Unit = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "Audio Pipeline",
                        style = AstralTypography.TrackTitleLarge,
                    )
                    Text(
                        text = "${track.title} · ${track.artist}",
                        style = AstralTypography.SubtitleMeta,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (isLiquid) {
                AstralGlassSurface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(AstralGlassTokens.CapsuleCorner),
                    tier = AstralGlassTier.SheetHeader,
                    contentPadding = PaddingValues(
                        horizontal = AstralSpacing.Md,
                        vertical = AstralSpacing.Sm,
                    ),
                ) {
                    headerContent()
                }
            } else {
                headerContent()
            }

            AudioTelemetryPill(
                audioSpec = spec,
                isBitPerfect = usbDacStatus?.isBitPerfectActive == true,
            )

            PipelineSectionLabel("Output & Signal Path")
            AstralSurfaceCard(emphasized = true) {
                val activeDeviceName = when {
                    usbDacStatus?.activeDevice != null &&
                        audioPipelineStatus.outputRouteType == AudioOutputRouteType.USB_DAC ->
                        usbDacStatus.activeDevice.productName
                    else -> audioPipelineStatus.outputDeviceName
                }
                SpecRow("Output Device", activeDeviceName)
                SpecDivider()
                SpecRow("Output Route", resolveOutputRouteLabel(usbDacStatus, audioPipelineStatus))
                SpecDivider()
                SpecRow("Resampler / Mixer", audioPipelineStatus.resamplerStatus.ifBlank { "Android Audio Mixer" })
                SpecDivider()
                SpecRow("Decoder", audioPipelineStatus.decoderName ?: "Menunggu pemutaran")
                SpecDivider()
                SpecRow("AudioTrack Out", formatAudioTrackOutput(audioPipelineStatus))
                SpecDivider()
                SpecRow("Audio Buffer", formatBufferInfo(audioPipelineStatus))
                SpecDivider()
                SpecRow("DSP / EQ", audioPipelineStatus.dspStatus.ifBlank { "Off" })
                if (audioPipelineStatus.supportedDeviceRates.isNotEmpty()) {
                    SpecDivider()
                    SpecRow(
                        "Device Rates",
                        audioPipelineStatus.supportedDeviceRates.joinToString(" · ", transform = ::formatSampleRateShort),
                    )
                }
                if (audioPipelineStatus.supportedDeviceEncodings.isNotEmpty()) {
                    SpecDivider()
                    SpecRow(
                        "Device Encodings",
                        audioPipelineStatus.supportedDeviceEncodings.joinToString(" · "),
                    )
                }
            }

            if (btConnected) {
                PipelineSectionLabel("Bluetooth Hi-Res & Codec")
                AstralSurfaceCard {
                    SpecRow("Headset", bt.deviceName ?: audioPipelineStatus.outputDeviceName)
                    SpecDivider()
                    SpecRow(
                        "Active Codec",
                        buildString {
                            append(bt.codecName)
                            if (bt.isHiResCodec) append(" (Hi-Res)")
                        },
                    )
                    SpecDivider()
                    SpecRow("Negotiated Stream", formatBtNegotiatedStream(bt))
                    if (!bt.qualityLabel.isNullOrBlank()) {
                        SpecDivider()
                        SpecRow("Codec Quality", bt.qualityLabel)
                    }
                    SpecDivider()
                    SpecRow(
                        "Supported Codecs",
                        when {
                            bt.supportedCodecs.isNotEmpty() -> bt.supportedCodecs.joinToString(" · ")
                            bt.needsBluetoothPermission -> "Izin Bluetooth diperlukan"
                            else -> "Tidak dilaporkan"
                        },
                    )
                    if (!bt.fallbackNote.isNullOrBlank()) {
                        SpecDivider()
                        SpecRow("Codec Status", bt.fallbackNote)
                    }
                }
            }

            PipelineSectionLabel("Track Format & Source")
            AstralSurfaceCard {
                val resolvedCodec = spec?.codec
                    ?.takeIf { it.isNotBlank() }
                    ?: track.mimeType.takeIf { it.isNotBlank() }?.uppercase(Locale.US)
                    ?: "Menunggu format"
                val resolvedRate = spec?.sampleRateHz ?: audioPipelineStatus.audioTrackSampleRateHz
                val resolvedChannels = spec?.channelCount ?: audioPipelineStatus.audioTrackChannels
                val resolvedBitDepth = spec?.bitDepth?.let { "$it-bit" }
                    ?: audioPipelineStatus.audioTrackEncoding?.let { "Decoded ($it)" }
                    ?: if (track.isOnline) "Stream (32-bit Float)" else "Lossy / Floating"
                val resolvedBitrate = spec?.bitrateKbps?.let { "$it kbps" }
                    ?: if (!track.isOnline && track.sizeBytes > 0L && track.durationMs > 0L) {
                        val derived = ((track.sizeBytes * 8L) / track.durationMs).toInt()
                        if (derived > 0) "$derived kbps" else "Tidak tersedia"
                    } else if (track.isOnline) {
                        "Streaming (VBR)"
                    } else {
                        "Tidak tersedia"
                    }
                SpecRow("Source Codec", resolvedCodec)
                SpecDivider()
                SpecRow("Source Rate", resolvedRate?.let(::formatSampleRate) ?: "Menunggu format")
                SpecDivider()
                SpecRow("Bit Depth", resolvedBitDepth)
                SpecDivider()
                SpecRow("Bitrate", resolvedBitrate)
                SpecDivider()
                SpecRow("Channels", formatChannels(resolvedChannels))
                SpecDivider()
                SpecRow("Duration", track.formattedDuration())
                SpecDivider()
                SpecRow(
                    "File Size",
                    if (track.isOnline && track.sizeBytes <= 0L) "Streaming" else formatBytes(track.sizeBytes),
                )
                if (track.replayGainTrackDb != null || track.replayGainAlbumDb != null) {
                    SpecDivider()
                    SpecRow("ReplayGain", formatReplayGainSummary(track))
                }
                if (track.mimeType.isNotBlank()) {
                    SpecDivider()
                    SpecRow("MIME Type", track.mimeType)
                }
                SpecDivider()
                SpecRow(
                    if (track.uri.startsWith("astral://")) "Sumber Online" else "Folder",
                    track.folderPath,
                )
                SpecDivider()
                SpecRow("Source URI", track.uri)
            }
            if (onEditTags != null && !track.uri.startsWith("astral://")) {
                AstralSecondaryButton(
                    text = "Edit Audio Tags",
                    icon = Icons.Rounded.Edit,
                    onClick = {
                        onDismiss()
                        onEditTags()
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(modifier = Modifier.height(AstralSpacing.Xs))
        }
    }
}

@Composable
private fun PipelineSectionLabel(title: String) {
    Text(
        text = title.uppercase(Locale.US),
        style = AstralTypography.TechBadgeMono.copy(color = MaterialTheme.colorScheme.primary),
    )
}

@Composable
private fun SpecRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = label.uppercase(Locale.US),
            style = AstralTypography.TechBadgeMono,
            modifier = Modifier.width(116.dp),
        )
        Text(
            text = value,
            style = AstralTypography.SubtitleMeta.copy(color = AstralColors.TextPrimary),
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun SpecDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(vertical = AstralSpacing.Sm),
        thickness = AstralShapeTokens.HairlineStroke,
        color = AstralColors.BorderSubtle,
    )
}

private fun resolveOutputRouteLabel(
    usbDacStatus: UsbDacRuntimeStatus?,
    pipeline: AudioPipelineStatus,
): String {
    return when {
        usbDacStatus?.isBitPerfectActive == true &&
            usbDacStatus.mode == UsbDacTransportMode.AAUDIO_EXCLUSIVE ->
            "USB DAC · AAudio Exclusive (Bit-Perfect)"
        usbDacStatus?.isBitPerfectActive == true ->
            "USB DAC · Android Bit-Perfect Mixer"
        usbDacStatus?.mode == UsbDacTransportMode.USB_LEGACY_FALLBACK ->
            "USB DAC · Direct Fallback"
        pipeline.outputTransportLabel.isNotBlank() ->
            pipeline.outputTransportLabel
        else -> "Perangkat Audio Sistem"
    }
}

private fun formatAudioTrackOutput(pipeline: AudioPipelineStatus): String {
    val parts = buildList {
        pipeline.audioTrackEncoding?.takeIf { it.isNotBlank() }?.let(::add)
        pipeline.audioTrackSampleRateHz?.takeIf { it > 0 }?.let { add(formatSampleRate(it)) }
        pipeline.audioTrackChannels?.takeIf { it > 0 }?.let { add("$it ch") }
        if (pipeline.isOffload) add("Offload")
        if (pipeline.isTunneling) add("Tunneling")
    }
    return if (parts.isEmpty()) "Menunggu pemutaran" else parts.joinToString(" · ")
}

private fun formatBufferInfo(pipeline: AudioPipelineStatus): String {
    val bytes = pipeline.bufferSizeBytes?.takeIf { it > 0 } ?: return "Menunggu pemutaran"
    val formattedBytes = String.format(Locale.US, "%,d bytes", bytes)
    val ms = pipeline.bufferDurationMs?.takeIf { it >= 0 }
    return if (ms != null) "$formattedBytes (~$ms ms)" else formattedBytes
}

private fun formatBtNegotiatedStream(bt: BluetoothCodecRuntimeStatus): String {
    val parts = buildList {
        bt.negotiatedSampleRateHz?.takeIf { it > 0 }?.let { add(formatSampleRate(it)) }
        bt.negotiatedBitsPerSample?.takeIf { it > 0 }?.let { add("$it-bit") }
        bt.channelMode?.takeIf { it.isNotBlank() }?.let(::add)
    }
    return if (parts.isEmpty()) {
        if (bt.needsBluetoothPermission) "Izin Bluetooth diperlukan" else "Tidak dilaporkan"
    } else {
        parts.joinToString(" · ")
    }
}

private fun formatSampleRate(hz: Int): String = "$hz Hz"

private fun formatSampleRateShort(hz: Int): String {
    return if (hz % 1000 == 0) "${hz / 1000} kHz" else String.format(Locale.US, "%.1f kHz", hz / 1000.0)
}

private fun formatReplayGainSummary(track: Track): String {
    val parts = buildList {
        track.replayGainTrackDb?.let { g ->
            val sign = if (g >= 0f) "+" else ""
            add("Track $sign${String.format(Locale.US, "%.1f", g)} dB")
        }
        track.replayGainAlbumDb?.let { g ->
            val sign = if (g >= 0f) "+" else ""
            add("Album $sign${String.format(Locale.US, "%.1f", g)} dB")
        }
        track.replayGainTrackPeak?.takeIf { it > 0f }?.let { peak ->
            add("Peak ${String.format(Locale.US, "%.2f", peak)}")
        }
    }
    return if (parts.isEmpty()) "Belum dianalisis" else parts.joinToString(" · ")
}

private fun formatChannels(count: Int?): String {
    return when (count) {
        1 -> "1 (Mono)"
        2 -> "2 (Stereo)"
        null -> "Menunggu format"
        else -> "$count ch"
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "Tidak tersedia"
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1.0) {
        String.format(Locale.US, "%.2f MB", mb)
    } else {
        "${(bytes / 1024L).coerceAtLeast(1L)} KB"
    }
}
