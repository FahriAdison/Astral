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
import com.fahriadison.astral.core.model.AudioSpec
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
) {
    val spec = activeAudioSpec ?: track.audioSpec
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val isLiquid = LocalAstralVisualStyle.current == AstralVisualStyle.LIQUID_GLASS
    val sheetBg = if (isLiquid) AstralGlassTokens.SheetBackdropTint else AstralColors.Surface1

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
                        text = "Audio Info",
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

            AstralSurfaceCard(emphasized = true) {
                val outputPath = when {
                    usbDacStatus?.isBitPerfectActive == true &&
                        usbDacStatus.mode == UsbDacTransportMode.AAUDIO_EXCLUSIVE ->
                        "Bit-Perfect · AAudio Exclusive (${usbDacStatus.activeDevice?.productName ?: "USB DAC"})"
                    usbDacStatus?.isBitPerfectActive == true ->
                        "Bit-Perfect · Android USB Mixer (${usbDacStatus.activeDevice?.productName ?: "USB DAC"})"
                    usbDacStatus?.mode == UsbDacTransportMode.USB_LEGACY_FALLBACK ->
                        "USB Direct Fallback (${usbDacStatus.activeDevice?.productName ?: "USB DAC"})"
                    usbDacStatus?.activeDevice != null ->
                        "USB Audio (${usbDacStatus.activeDevice.productName})"
                    else -> "Android Audio Mixer"
                }
                SpecRow("Output Path", outputPath)
                SpecDivider()
                SpecRow("Codec", spec?.codec ?: "Unavailable")
                SpecDivider()
                SpecRow("Sample Rate", spec?.sampleRateHz?.let { "$it Hz" } ?: "Unavailable")
                SpecDivider()
                SpecRow("Bit Depth", spec?.bitDepth?.let { "$it-bit" } ?: "Unavailable")
                SpecDivider()
                SpecRow("Bitrate", spec?.bitrateKbps?.let { "$it kbps" } ?: "Unavailable")
                SpecDivider()
                SpecRow("Channels", formatChannels(spec?.channelCount))
                SpecDivider()
                SpecRow("Duration", track.formattedDuration())
                SpecDivider()
                SpecRow("File Size", formatBytes(track.sizeBytes))
                if (track.mimeType.isNotBlank()) {
                    SpecDivider()
                    SpecRow("MIME Type", track.mimeType)
                }
                SpecDivider()
                SpecRow(
                    if (track.uri.startsWith("astral://")) "Remote Source" else "Folder",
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
private fun SpecRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = label.uppercase(Locale.US),
            style = AstralTypography.TechBadgeMono,
            modifier = Modifier.width(104.dp),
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

private fun formatChannels(count: Int?): String {
    return when (count) {
        1 -> "1 (Mono)"
        2 -> "2 (Stereo)"
        null -> "Unavailable"
        else -> "$count ch"
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "Unavailable"
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1.0) {
        String.format(Locale.US, "%.2f MB", mb)
    } else {
        "${(bytes / 1024L).coerceAtLeast(1L)} KB"
    }
}
