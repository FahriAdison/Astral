package com.fahriadison.astral.feature.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.fahriadison.astral.core.designsystem.AstralColors
import com.fahriadison.astral.core.designsystem.AstralFilterChip
import com.fahriadison.astral.core.designsystem.AstralGlassSurface
import com.fahriadison.astral.core.designsystem.AstralGlassTier
import com.fahriadison.astral.core.designsystem.AstralGlassTokens
import com.fahriadison.astral.core.designsystem.AstralIconButton
import com.fahriadison.astral.core.designsystem.AstralShapeTokens
import com.fahriadison.astral.core.designsystem.AstralSpacing
import com.fahriadison.astral.core.designsystem.AstralSurfaceCard
import com.fahriadison.astral.core.designsystem.AstralTypography
import com.fahriadison.astral.core.designsystem.LocalAstralVisualStyle
import com.fahriadison.astral.core.model.AstralVisualStyle
import com.fahriadison.astral.core.model.EqConfig
import com.fahriadison.astral.core.model.EqConstants
import com.fahriadison.astral.core.model.EqPreset
import com.fahriadison.astral.core.model.EqPresets
import com.fahriadison.astral.core.model.EqualizerRuntimeStatus
import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EqualizerSheet(
    eqConfig: EqConfig,
    status: EqualizerRuntimeStatus,
    customPresets: List<EqPreset> = emptyList(),
    onDismiss: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onSelectPreset: (EqPreset) -> Unit,
    onSaveCustomPreset: (String, EqConfig) -> Unit = { _, _ -> },
    onImportAutoEq: (Uri, String, (Result<String>) -> Unit) -> Unit = { _, _, _ -> },
    onPreviewBand: (Int, Float) -> Unit,
    onCommitBand: (Int, Float) -> Unit,
    onPreviewPreamp: (Float) -> Unit,
    onCommitPreamp: (Float) -> Unit,
    onReset: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showSavePresetDialog by rememberSaveable { mutableStateOf(false) }
    var numericTarget by remember { mutableStateOf<EqNumericTarget?>(null) }
    var autoEqStatusMsg by remember { mutableStateOf<String?>(null) }
    var autoEqIsError by remember { mutableStateOf(false) }
    val autoEqPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            val fallbackName = uri.lastPathSegment
                ?.substringAfterLast('/')
                ?.substringBeforeLast('.')
                ?.takeIf { it.isNotBlank() }
                ?: "AutoEQ Preset"
            onImportAutoEq(uri, fallbackName) { result ->
                result.onSuccess { msg ->
                    autoEqIsError = false
                    autoEqStatusMsg = msg
                }.onFailure { err ->
                    autoEqIsError = true
                    autoEqStatusMsg = err.message ?: "Gagal membaca file AutoEQ"
                }
            }
        }
    }
    val isLiquid = LocalAstralVisualStyle.current == AstralVisualStyle.LIQUID_GLASS
    val sheetBg = if (isLiquid) AstralGlassTokens.SheetBackdropTint else AstralColors.Surface1
    val accent = MaterialTheme.colorScheme.primary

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
            val headerRow: @Composable () -> Unit = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Equalizer",
                            style = AstralTypography.TrackTitleLarge,
                        )
                        val engineTag = when {
                            !status.isSupported -> "DSP TIDAK DIDUKUNG"
                            status.usingDynamicsProcessing && status.isAttached -> "10 BAND · DYNAMICS PROCESSING"
                            status.usingLegacyEqualizer && status.isAttached -> "FALLBACK · SYSTEM EQ"
                            else -> "10 BAND · SIAP AKTIF SAAT DIPUTAR"
                        }
                        Text(
                            text = engineTag,
                            style = AstralTypography.TechBadgeMono,
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AstralIconButton(
                            icon = Icons.Rounded.RestartAlt,
                            contentDescription = "Reset equalizer ke Flat",
                            tint = AstralColors.TextSecondary,
                            onClick = onReset,
                        )
                        Spacer(modifier = Modifier.width(AstralSpacing.Xs))
                        Switch(
                            checked = eqConfig.enabled,
                            onCheckedChange = onToggleEnabled,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                checkedTrackColor = accent,
                                uncheckedThumbColor = AstralColors.TextSecondary,
                                uncheckedTrackColor = AstralColors.Surface2,
                                uncheckedBorderColor = AstralColors.BorderSubtle,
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
                    headerRow()
                }
            } else {
                headerRow()
            }

            status.errorMessage?.let { errorMsg ->
                AstralSurfaceCard(emphasized = false) {
                    Text(
                        text = errorMsg,
                        style = AstralTypography.SubtitleMeta.copy(color = AstralColors.Error),
                    )
                }
            }

            // Response curve plot
            AstralSurfaceCard(emphasized = true) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "KURVA RESPONS",
                        style = AstralTypography.TechBadgeMono,
                    )
                    Text(
                        text = presetLabel(eqConfig, customPresets),
                        style = AstralTypography.TechBadgeMono.copy(color = accent),
                    )
                }
                Spacer(modifier = Modifier.height(AstralSpacing.Sm))
                EqResponseCurveCanvas(
                    gainsDb = eqConfig.bandGainsDb,
                    enabled = eqConfig.enabled,
                    accentColor = accent,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(132.dp),
                )
            }

            // Preset chips
            Column(verticalArrangement = Arrangement.spacedBy(AstralSpacing.Xs)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Preset",
                        style = AstralTypography.SubtitleMeta,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AstralIconButton(
                            icon = Icons.Rounded.Upload,
                            contentDescription = "Import AutoEQ (.txt)",
                            tint = accent,
                            onClick = { autoEqPicker.launch(arrayOf("text/plain", "*/*")) },
                        )
                        AstralIconButton(
                            icon = Icons.Rounded.BookmarkAdd,
                            contentDescription = "Simpan preset equalizer kustom",
                            tint = accent,
                            onClick = { showSavePresetDialog = true },
                        )
                    }
                }
                autoEqStatusMsg?.let { msg ->
                    Text(
                        text = msg,
                        style = AstralTypography.SubtitleMeta.copy(
                            color = if (autoEqIsError) AstralColors.Error else accent,
                        ),
                    )
                }
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Sm),
                ) {
                    items(
                        items = customPresets + EqPresets.BUILT_INS,
                        key = { it.id },
                    ) { preset ->
                        AstralFilterChip(
                            label = preset.name,
                            selected = eqConfig.presetId == preset.id,
                            onClick = { onSelectPreset(preset) },
                        )
                    }
                }
            }

            // Preamp gain
            AstralSurfaceCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Preamp Gain",
                            style = AstralTypography.TrackTitleList,
                        )
                        Text(
                            text = "Imbangi headroom sebelum batas limiter (-12 s/d +12 dB).",
                            style = AstralTypography.SubtitleMeta,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 36.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(enabled = eqConfig.enabled) {
                                numericTarget = EqNumericTarget.Preamp(eqConfig.preampDb)
                            }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        contentAlignment = Alignment.CenterEnd,
                    ) {
                        Text(
                            text = formatSignedDb(eqConfig.preampDb),
                            style = AstralTypography.TechBadgeMono.copy(
                                color = if (eqConfig.enabled) accent else AstralColors.TextSecondary,
                                fontWeight = FontWeight.Medium,
                            ),
                        )
                    }
                }
                var pendingPreampDb by remember(eqConfig.preampDb) {
                    mutableFloatStateOf(eqConfig.preampDb)
                }
                Slider(
                    value = pendingPreampDb,
                    onValueChange = { raw ->
                        val snapped = snapDb(raw, step = 0.5f)
                        pendingPreampDb = snapped
                        onPreviewPreamp(snapped)
                    },
                    onValueChangeFinished = {
                        onCommitPreamp(pendingPreampDb)
                    },
                    valueRange = EqConstants.MIN_PREAMP_DB..EqConstants.MAX_PREAMP_DB,
                    enabled = eqConfig.enabled,
                    colors = SliderDefaults.colors(
                        thumbColor = accent,
                        activeTrackColor = accent,
                        inactiveTrackColor = AstralColors.ScrubberInactive,
                    ),
                )
            }

            // 10-band vertical faders
            AstralSurfaceCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Band 10-Channel (31 Hz – 16 kHz)",
                        style = AstralTypography.TrackTitleList,
                    )
                    Text(
                        text = "±15 dB",
                        style = AstralTypography.TechBadgeMono,
                    )
                }
                Spacer(modifier = Modifier.height(AstralSpacing.Sm))
                HorizontalDivider(
                    thickness = AstralShapeTokens.HairlineStroke,
                    color = AstralColors.BorderSubtle,
                )
                Spacer(modifier = Modifier.height(AstralSpacing.Sm))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    for (idx in 0 until EqConstants.BAND_COUNT) {
                        val gain = eqConfig.bandGainsDb.getOrElse(idx) { 0f }
                        val bandLabel = EqConstants.BAND_LABELS[idx]
                        EqBandFader(
                            label = bandLabel,
                            gainDb = gain,
                            enabled = eqConfig.enabled,
                            accentColor = accent,
                            onPreviewGain = { next -> onPreviewBand(idx, next) },
                            onCommitGain = { next -> onCommitBand(idx, next) },
                            onTapValueLabel = {
                                numericTarget = EqNumericTarget.Band(
                                    bandIndex = idx,
                                    bandLabel = bandLabel,
                                    initialDb = gain,
                                )
                            },
                        )
                    }
                }
            }
        }
    }

    if (showSavePresetDialog) {
        var presetName by rememberSaveable { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showSavePresetDialog = false },
            containerColor = AstralColors.Surface1,
            titleContentColor = AstralColors.TextPrimary,
            textContentColor = AstralColors.TextPrimary,
            title = { Text("Simpan Preset Equalizer", style = AstralTypography.TrackTitleLarge) },
            text = {
                OutlinedTextField(
                    value = presetName,
                    onValueChange = { presetName = it },
                    label = { Text("Nama preset kustom") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onSaveCustomPreset(presetName, eqConfig)
                        showSavePresetDialog = false
                    },
                    enabled = presetName.isNotBlank(),
                    modifier = Modifier.defaultMinSize(minHeight = AstralSpacing.MinTouchTarget),
                ) {
                    Text("Simpan")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showSavePresetDialog = false },
                    modifier = Modifier.defaultMinSize(minHeight = AstralSpacing.MinTouchTarget),
                ) {
                    Text("Batal")
                }
            },
        )
    }

    numericTarget?.let { target ->
        EqNumericInputDialog(
            target = target,
            onDismiss = { numericTarget = null },
            onConfirm = { gainDb ->
                when (target) {
                    is EqNumericTarget.Preamp -> {
                        onPreviewPreamp(gainDb)
                        onCommitPreamp(gainDb)
                    }
                    is EqNumericTarget.Band -> {
                        onPreviewBand(target.bandIndex, gainDb)
                        onCommitBand(target.bandIndex, gainDb)
                    }
                }
                numericTarget = null
            },
        )
    }
}

@Composable
private fun EqResponseCurveCanvas(
    gainsDb: List<Float>,
    enabled: Boolean,
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    val activeLine = if (enabled) accentColor else AstralColors.TextSecondary.copy(alpha = 0.55f)
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val padTop = 10.dp.toPx()
        val padBottom = 10.dp.toPx()
        val usableH = (h - padTop - padBottom).coerceAtLeast(1f)
        val centerY = padTop + usableH * 0.5f

        fun dbToY(db: Float): Float {
            val norm = (db / EqConstants.MAX_BAND_GAIN_DB).coerceIn(-1f, 1f)
            return centerY - norm * (usableH * 0.5f)
        }

        // Reference dB lines (+7.5, 0, -7.5)
        listOf(-7.5f, 0f, 7.5f).forEach { refDb ->
            val y = dbToY(refDb)
            drawLine(
                color = if (refDb == 0f) Color(0x42FFFFFF) else Color(0x1CFFFFFF),
                start = Offset(0f, y),
                end = Offset(w, y),
                strokeWidth = if (refDb == 0f) 1.2.dp.toPx() else 0.75.dp.toPx(),
            )
        }

        val sampleCount = 72
        val curvePath = Path()
        val fillPath = Path()
        val logMin = ln(20.0)
        val logMax = ln(20000.0)
        val logSpan = logMax - logMin

        for (i in 0 until sampleCount) {
            val frac = i.toFloat() / (sampleCount - 1).toFloat()
            val freq = 20.0 * (1000.0).pow(frac.toDouble())
            val logF = ln(freq)
            var summedDb = 0.0
            EqConstants.CENTER_FREQUENCIES_HZ.forEachIndexed { bIdx, centerHz ->
                val bandGain = gainsDb.getOrElse(bIdx) { 0f }.toDouble()
                if (bandGain != 0.0) {
                    val octDist = (logF - ln(centerHz.toDouble())) / ln(2.0)
                    val bell = exp(-0.92 * octDist * octDist)
                    summedDb += bandGain * bell
                }
            }
            val x = ((logF - logMin) / logSpan).toFloat().coerceIn(0f, 1f) * w
            val y = dbToY(summedDb.toFloat())
            if (i == 0) {
                curvePath.moveTo(x, y)
                fillPath.moveTo(x, centerY)
                fillPath.lineTo(x, y)
            } else {
                curvePath.lineTo(x, y)
                fillPath.lineTo(x, y)
            }
            if (i == sampleCount - 1) {
                fillPath.lineTo(x, centerY)
                fillPath.close()
            }
        }

        drawPath(
            path = fillPath,
            brush = Brush.verticalGradient(
                colors = listOf(activeLine.copy(alpha = 0.24f), activeLine.copy(alpha = 0.03f)),
                startY = padTop,
                endY = h - padBottom,
            ),
        )
        drawPath(
            path = curvePath,
            color = activeLine,
            style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round),
        )

        // Band marker dots aligned on log frequency scale
        EqConstants.CENTER_FREQUENCIES_HZ.forEachIndexed { idx, centerHz ->
            val x = ((ln(centerHz.toDouble()) - logMin) / logSpan).toFloat().coerceIn(0f, 1f) * w
            val y = dbToY(gainsDb.getOrElse(idx) { 0f })
            drawCircle(
                color = AstralColors.Surface1,
                radius = 4.2.dp.toPx(),
                center = Offset(x, y),
            )
            drawCircle(
                color = activeLine,
                radius = 2.6.dp.toPx(),
                center = Offset(x, y),
            )
        }
    }
}

@Composable
private fun EqBandFader(
    label: String,
    gainDb: Float,
    enabled: Boolean,
    accentColor: Color,
    onPreviewGain: (Float) -> Unit,
    onCommitGain: (Float) -> Unit,
    onTapValueLabel: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val currentEnabled by rememberUpdatedState(enabled)
    val currentGain by rememberUpdatedState(gainDb)
    val currentOnPreview by rememberUpdatedState(onPreviewGain)
    val currentOnCommit by rememberUpdatedState(onCommitGain)
    var lastSnappedStep by remember { mutableFloatStateOf(gainDb) }

    val activeColor = if (enabled) accentColor else AstralColors.TextSecondary.copy(alpha = 0.45f)

    Column(
        modifier = Modifier
            .width(46.dp)
            .padding(vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 32.dp)
                .clip(RoundedCornerShape(6.dp))
                .clickable(enabled = enabled, onClick = onTapValueLabel),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = formatCompactDb(gainDb),
                style = AstralTypography.TechBadgeMono.copy(
                    color = if (enabled && gainDb != 0f) accentColor else AstralColors.TextSecondary,
                ),
                textAlign = TextAlign.Center,
                maxLines = 1,
            )
        }

        Box(
            modifier = Modifier
                .defaultMinSize(minWidth = AstralSpacing.MinTouchTarget)
                .height(168.dp)
                .pointerInput(label) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        if (!currentEnabled) return@awaitEachGesture
                        val heightPx = size.height.toFloat().coerceAtLeast(1f)
                        val padPx = 10.dp.toPx()
                        val usable = (heightPx - padPx * 2f).coerceAtLeast(1f)

                        fun yToDb(yPx: Float): Float {
                            val clamped = ((yPx - padPx) / usable).coerceIn(0f, 1f)
                            val rawDb = EqConstants.MAX_BAND_GAIN_DB -
                                clamped * (EqConstants.MAX_BAND_GAIN_DB - EqConstants.MIN_BAND_GAIN_DB)
                            return snapDb(rawDb, step = 0.5f)
                        }

                        var trackedDb = yToDb(down.position.y)
                        lastSnappedStep = trackedDb
                        currentOnPreview(trackedDb)

                        verticalDrag(down.id) { change ->
                            change.consume()
                            val nextDb = yToDb(change.position.y)
                            if (nextDb != trackedDb) {
                                if ((trackedDb != 0f && nextDb == 0f) || abs(nextDb - lastSnappedStep) >= 1.5f) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    lastSnappedStep = nextDb
                                }
                                trackedDb = nextDb
                                currentOnPreview(nextDb)
                            }
                        }
                        currentOnCommit(trackedDb)
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val trackW = 4.dp.toPx()
                val padPx = 10.dp.toPx()
                val centerX = size.width * 0.5f
                val centerY = size.height * 0.5f
                val usableH = (size.height - padPx * 2f).coerceAtLeast(1f)

                drawRoundRect(
                    color = AstralColors.ScrubberInactive,
                    topLeft = Offset(centerX - trackW * 0.5f, padPx),
                    size = Size(trackW, usableH),
                    cornerRadius = CornerRadius(trackW * 0.5f, trackW * 0.5f),
                )

                // Zero center tick
                drawLine(
                    color = Color(0x4DFFFFFF),
                    start = Offset(centerX - 8.dp.toPx(), centerY),
                    end = Offset(centerX + 8.dp.toPx(), centerY),
                    strokeWidth = 1.dp.toPx(),
                )

                val norm = (currentGain / EqConstants.MAX_BAND_GAIN_DB).coerceIn(-1f, 1f)
                val knobY = centerY - norm * (usableH * 0.5f)

                val barTop = minOf(centerY, knobY)
                val barHeight = abs(centerY - knobY).coerceAtLeast(1f)
                drawRoundRect(
                    color = activeColor,
                    topLeft = Offset(centerX - trackW * 0.5f, barTop),
                    size = Size(trackW, barHeight),
                    cornerRadius = CornerRadius(trackW * 0.5f, trackW * 0.5f),
                )

                drawCircle(
                    color = AstralColors.Surface1,
                    radius = 8.dp.toPx(),
                    center = Offset(centerX, knobY),
                )
                drawCircle(
                    color = activeColor,
                    radius = 5.5.dp.toPx(),
                    center = Offset(centerX, knobY),
                )
            }
        }

        Text(
            text = label,
            style = AstralTypography.TechBadgeMono,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
    }
}

private fun snapDb(raw: Float, step: Float): Float {
    if (abs(raw) < 0.45f) return 0f
    return ((raw / step).roundToInt() * step).coerceIn(
        EqConstants.MIN_BAND_GAIN_DB,
        EqConstants.MAX_BAND_GAIN_DB,
    )
}

private fun presetLabel(config: EqConfig, customPresets: List<EqPreset>): String {
    if (!config.enabled) return "BYPASS"
    val presetName = (customPresets + EqPresets.BUILT_INS)
        .firstOrNull { it.id == config.presetId }
        ?.name ?: "Custom"
    return presetName.uppercase(Locale.US)
}

private fun formatSignedDb(db: Float): String {
    return if (db > 0.05f) {
        String.format(Locale.US, "+%.1f dB", db)
    } else if (db < -0.05f) {
        String.format(Locale.US, "%.1f dB", db)
    } else {
        "0.0 dB"
    }
}

private fun formatEditableDb(db: Float): String {
    val clamped = ((db * 10f).roundToInt() / 10f)
    return if (abs(clamped) < 0.05f) {
        "0"
    } else {
        String.format(Locale.US, "%.1f", clamped).trimEnd('0').trimEnd('.')
    }
}

private fun formatCompactDb(db: Float): String {
    if (abs(db) < 0.05f) return "0"
    val roundedOne = (db * 10f).roundToInt() / 10f
    val hasDecimal = abs(roundedOne - roundedOne.roundToInt()) >= 0.05f
    return if (hasDecimal) {
        String.format(Locale.US, "%+.1f", roundedOne)
    } else {
        String.format(Locale.US, "%+.0f", roundedOne)
    }
}

internal fun sanitizeEqNumericInput(raw: String): String {
    val trimmed = raw.trim().replace(',', '.')
    val out = StringBuilder()
    var seenDot = false
    for ((idx, ch) in trimmed.withIndex()) {
        when {
            ch in '0'..'9' -> out.append(ch)
            (ch == '-' || ch == '+') && idx == 0 -> out.append(ch)
            ch == '.' && !seenDot -> {
                seenDot = true
                out.append(ch)
            }
        }
    }
    return out.toString()
}

internal fun parseClampedEqGain(
    raw: String,
    minDb: Float,
    maxDb: Float,
): Float? {
    val normalized = sanitizeEqNumericInput(raw)
    val parsed = normalized.toFloatOrNull() ?: return null
    if (!parsed.isFinite()) return null
    val rounded = (parsed * 10f).roundToInt() / 10f
    return rounded.coerceIn(minDb, maxDb)
}

private sealed interface EqNumericTarget {
    val title: String
    val minDb: Float
    val maxDb: Float
    val initialDb: Float

    data class Preamp(override val initialDb: Float) : EqNumericTarget {
        override val title: String = "Preamp Gain"
        override val minDb: Float = EqConstants.MIN_PREAMP_DB
        override val maxDb: Float = EqConstants.MAX_PREAMP_DB
    }

    data class Band(
        val bandIndex: Int,
        val bandLabel: String,
        override val initialDb: Float,
    ) : EqNumericTarget {
        override val title: String = "Band $bandLabel Hz"
        override val minDb: Float = EqConstants.MIN_BAND_GAIN_DB
        override val maxDb: Float = EqConstants.MAX_BAND_GAIN_DB
    }
}

@Composable
private fun EqNumericInputDialog(
    target: EqNumericTarget,
    onDismiss: () -> Unit,
    onConfirm: (Float) -> Unit,
) {
    var inputText by remember(target) { mutableStateOf(formatEditableDb(target.initialDb)) }
    val parsedGain = parseClampedEqGain(inputText, target.minDb, target.maxDb)

    fun stepBy(deltaDb: Float) {
        val base = parsedGain ?: target.initialDb.coerceIn(target.minDb, target.maxDb)
        val stepped = (((base + deltaDb) * 10f).roundToInt() / 10f).coerceIn(target.minDb, target.maxDb)
        inputText = formatEditableDb(stepped)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AstralColors.Surface1,
        titleContentColor = AstralColors.TextPrimary,
        textContentColor = AstralColors.TextPrimary,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(text = target.title, style = AstralTypography.TrackTitleLarge)
                Text(
                    text = "Rentang ${target.minDb.toInt()} s/d +${target.maxDb.toInt()} dB",
                    style = AstralTypography.SubtitleMeta,
                )
            }
        },
        text = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Sm),
            ) {
                FilledTonalButton(
                    onClick = { stepBy(-1f) },
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(0.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = AstralColors.Surface2,
                        contentColor = AstralColors.TextPrimary,
                    ),
                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                ) {
                    Text("-1", style = AstralTypography.TechBadgeMono)
                }
                OutlinedTextField(
                    value = inputText,
                    onValueChange = { raw -> inputText = sanitizeEqNumericInput(raw) },
                    singleLine = true,
                    suffix = { Text("dB", style = AstralTypography.TechBadgeMono) },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            if (parsedGain != null) onConfirm(parsedGain)
                        },
                    ),
                    modifier = Modifier.weight(1f),
                )
                FilledTonalButton(
                    onClick = { stepBy(+1f) },
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(0.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = AstralColors.Surface2,
                        contentColor = AstralColors.TextPrimary,
                    ),
                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                ) {
                    Text("+1", style = AstralTypography.TechBadgeMono)
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (parsedGain != null) onConfirm(parsedGain)
                },
                enabled = parsedGain != null,
                modifier = Modifier.defaultMinSize(minHeight = AstralSpacing.MinTouchTarget),
            ) {
                Text("OK")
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
