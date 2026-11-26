package com.fahriadison.astral.feature.player

import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import com.fahriadison.astral.core.designsystem.AstralColors
import com.fahriadison.astral.core.designsystem.AstralFilterChip
import com.fahriadison.astral.core.designsystem.AstralGlassSurface
import com.fahriadison.astral.core.designsystem.AstralGlassTier
import com.fahriadison.astral.core.designsystem.AstralGlassTokens
import com.fahriadison.astral.core.designsystem.AstralPrimaryButton
import com.fahriadison.astral.core.designsystem.AstralSecondaryButton
import com.fahriadison.astral.core.designsystem.AstralShapeTokens
import com.fahriadison.astral.core.designsystem.AstralSpacing
import com.fahriadison.astral.core.designsystem.AstralSurfaceCard
import com.fahriadison.astral.core.designsystem.AstralTypography
import com.fahriadison.astral.core.designsystem.LocalAstralVisualStyle
import com.fahriadison.astral.core.model.AstralVisualStyle
import com.fahriadison.astral.core.model.SleepTimerState
import com.fahriadison.astral.core.model.SleepTimerType
import kotlinx.coroutines.delay
import java.util.Locale

private val SLEEP_PRESET_MINUTES = listOf(5, 10, 15, 30, 45, 60)

@Composable
fun rememberSleepRemainingMs(sleepTimerState: SleepTimerState): State<Long> {
    return produceState(initialValue = 0L, sleepTimerState) {
        if (sleepTimerState.type != SleepTimerType.DURATION || sleepTimerState.deadlineElapsedMs == null) {
            value = 0L
            return@produceState
        }
        while (true) {
            val remaining = (sleepTimerState.deadlineElapsedMs - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
            value = remaining
            if (remaining <= 0L) break
            delay(500L)
        }
    }
}

fun formatSleepRemainingShort(remainingMs: Long): String {
    val totalSec = ((remainingMs + 999L) / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return String.format(Locale.US, "%d:%02d", mins, secs)
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SleepTimerSheet(
    sleepTimerState: SleepTimerState,
    onDismiss: () -> Unit,
    onSelectMinutes: (Int) -> Unit,
    onSelectEndOfTrack: () -> Unit,
    onCancelTimer: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val isLiquid = LocalAstralVisualStyle.current == AstralVisualStyle.LIQUID_GLASS
    val sheetBg = if (isLiquid) AstralGlassTokens.SheetBackdropTint else AstralColors.Surface1
    val accent = MaterialTheme.colorScheme.primary
    val remainingMs by rememberSleepRemainingMs(sleepTimerState)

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
                .navigationBarsPadding()
                .padding(horizontal = AstralSpacing.ScreenHorizontal)
                .padding(bottom = AstralSpacing.Xl),
            verticalArrangement = Arrangement.spacedBy(AstralSpacing.Md),
        ) {
            val headerContent: @Composable () -> Unit = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Sleep Timer",
                            style = AstralTypography.TrackTitleLarge,
                        )
                        Text(
                            text = when (sleepTimerState.type) {
                                SleepTimerType.OFF -> "NONAKTIF · PEMUTARAN BERJALAN NORMAL"
                                SleepTimerType.DURATION -> "AKTIF · FADE HALUS SEBELUM PAUSE"
                                SleepTimerType.END_OF_TRACK -> "AKTIF · JEDA DI AKHIR LAGU"
                            },
                            style = AstralTypography.TechBadgeMono,
                        )
                    }
                    if (sleepTimerState.isActive) {
                        val badgeText = when (sleepTimerState.type) {
                            SleepTimerType.DURATION -> formatSleepRemainingShort(remainingMs)
                            SleepTimerType.END_OF_TRACK -> "END"
                            SleepTimerType.OFF -> ""
                        }
                        Text(
                            text = badgeText,
                            style = AstralTypography.TrackTitleLarge.copy(
                                color = accent,
                                fontWeight = FontWeight.SemiBold,
                            ),
                        )
                    }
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

            AstralSurfaceCard {
                Text(
                    text = "Durasi Preset",
                    style = AstralTypography.TrackTitleList,
                )
                Spacer(modifier = Modifier.height(AstralSpacing.Xs))
                Text(
                    text = "Volume akan mengecil perlahan sebelum lagu dijeda otomatis.",
                    style = AstralTypography.SubtitleMeta,
                )
                Spacer(modifier = Modifier.height(AstralSpacing.Md))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Sm),
                    verticalArrangement = Arrangement.spacedBy(AstralSpacing.Xs),
                ) {
                    SLEEP_PRESET_MINUTES.forEach { minutes ->
                        AstralFilterChip(
                            label = "$minutes Menit",
                            selected = sleepTimerState.type == SleepTimerType.DURATION &&
                                sleepTimerState.durationMinutes == minutes,
                            onClick = {
                                onSelectMinutes(minutes)
                                onDismiss()
                            },
                        )
                    }
                }
            }

            val endOfTrackActive = sleepTimerState.type == SleepTimerType.END_OF_TRACK
            if (endOfTrackActive) {
                AstralPrimaryButton(
                    text = "Berhenti Setelah Lagu Ini (Aktif)",
                    icon = Icons.Rounded.MusicNote,
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                AstralSecondaryButton(
                    text = "Berhenti Setelah Lagu Ini",
                    icon = Icons.Rounded.Bedtime,
                    onClick = {
                        onSelectEndOfTrack()
                        onDismiss()
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            if (sleepTimerState.isActive) {
                AstralSecondaryButton(
                    text = "Matikan Sleep Timer",
                    icon = Icons.Rounded.Close,
                    onClick = {
                        onCancelTimer()
                        onDismiss()
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
