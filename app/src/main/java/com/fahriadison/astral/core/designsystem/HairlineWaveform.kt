package com.fahriadison.astral.core.designsystem

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/**
 * Precision 2dp hairline waveform scrubber with a smooth line fallback when
 * background amplitude extraction has not completed yet.
 */
@Composable
fun HairlineWaveform(
    amplitudes: FloatArray,
    progress: Float,
    onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier,
    onSeekFinished: (() -> Unit)? = null,
    onSeekCanceled: (() -> Unit)? = null,
    activeColor: Color = MaterialTheme.colorScheme.primary,
    inactiveColor: Color = AstralColors.ScrubberInactive,
    enabled: Boolean = true,
) {
    val clampedProgress = progress.coerceIn(0f, 1f)
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val currentOnSeek by rememberUpdatedState(onSeek)
    val currentOnSeekFinished by rememberUpdatedState(onSeekFinished)
    val currentOnSeekCanceled by rememberUpdatedState(onSeekCanceled)

    var widthPx by remember { mutableIntStateOf(0) }
    val barWidthPx = remember(density) { with(density) { 2.dp.toPx().roundToInt().coerceAtLeast(1) }.toFloat() }
    val gapWidthPx = remember(density) { with(density) { 2.dp.toPx().roundToInt().coerceAtLeast(1) }.toFloat() }
    val stepPx = barWidthPx + gapWidthPx
    val barCount = remember(widthPx, stepPx) {
        if (widthPx <= 0) 0 else ((widthPx + gapWidthPx) / stepPx).toInt().coerceAtLeast(1)
    }

    val sampledBars = remember(amplitudes, barCount) {
        resampleAmplitudes(amplitudes, barCount)
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = AstralSpacing.MinTouchTarget)
            .onSizeChanged { widthPx = it.width }
            .semantics {
                contentDescription = "Playback progress scrubber"
            }
            .pointerInput(enabled, barCount) {
                if (!enabled) return@pointerInput
                var lastTickBucket = -1
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val totalWidth = size.width.toFloat().coerceAtLeast(1f)
                    val startFraction = (down.position.x / totalWidth).coerceIn(0f, 1f)
                    currentOnSeek(startFraction)
                    lastTickBucket = fractionToBucket(startFraction, barCount)

                    val completed = horizontalDrag(down.id) { change ->
                        change.consume()
                        val dragFraction = (change.position.x / totalWidth).coerceIn(0f, 1f)
                        currentOnSeek(dragFraction)
                        val bucket = fractionToBucket(dragFraction, barCount)
                        if (bucket != lastTickBucket) {
                            lastTickBucket = bucket
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                    }
                    if (completed) {
                        currentOnSeekFinished?.invoke()
                    } else {
                        currentOnSeekCanceled?.invoke()
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(32.dp),
        ) {
            val centerY = size.height / 2f
            val activeRight = size.width * clampedProgress

            if (sampledBars.isEmpty()) {
                val trackStroke = with(density) { 2.dp.toPx() }
                drawLine(
                    color = inactiveColor,
                    start = Offset(0f, centerY),
                    end = Offset(size.width, centerY),
                    strokeWidth = trackStroke,
                    cap = StrokeCap.Round,
                )
                if (activeRight > 0f) {
                    drawLine(
                        color = activeColor,
                        start = Offset(0f, centerY),
                        end = Offset(activeRight, centerY),
                        strokeWidth = trackStroke,
                        cap = StrokeCap.Round,
                    )
                }
                return@Canvas
            }

            val corner = CornerRadius(barWidthPx / 2f, barWidthPx / 2f)
            val minBarHeight = with(density) { 4.dp.toPx() }
            val maxBarHeight = size.height

            fun drawBars(color: Color, maxX: Float) {
                for (i in sampledBars.indices) {
                    val left = i * stepPx
                    if (left > maxX) break
                    val height = (minBarHeight + sampledBars[i] * (maxBarHeight - minBarHeight))
                        .coerceIn(minBarHeight, maxBarHeight)
                    val top = centerY - height / 2f
                    drawRoundRect(
                        color = color,
                        topLeft = Offset(left, top),
                        size = Size(barWidthPx, height),
                        cornerRadius = corner,
                    )
                }
            }

            drawBars(inactiveColor, size.width)
            if (activeRight > 0f) {
                clipRect(left = 0f, top = 0f, right = activeRight, bottom = size.height) {
                    drawBars(activeColor, activeRight)
                }
            }
        }
    }
}

private fun fractionToBucket(fraction: Float, barCount: Int): Int {
    if (barCount <= 0) return -1
    return (fraction * barCount).toInt().coerceIn(0, barCount - 1)
}

internal fun resampleAmplitudes(source: FloatArray, targetCount: Int): FloatArray {
    if (source.isEmpty() || targetCount <= 0) return FloatArray(0)
    if (source.size == targetCount) {
        return FloatArray(targetCount) { i -> source[i].coerceIn(0f, 1f) }
    }
    return FloatArray(targetCount) { i ->
        val start = (i * source.size) / targetCount
        val end = (((i + 1) * source.size) / targetCount).coerceAtLeast(start + 1).coerceAtMost(source.size)
        var peak = 0f
        for (j in start until end) {
            val v = source[j].coerceIn(0f, 1f)
            if (v > peak) peak = v
        }
        peak
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF070709)
@Composable
private fun HairlineWaveformPreview() {
    AstralTheme {
        val sample = remember { FloatArray(64) { i -> ((i * 37) % 100) / 100f } }
        HairlineWaveform(
            amplitudes = sample,
            progress = 0.42f,
            onSeek = {},
            modifier = Modifier.padding(AstralSpacing.Lg),
        )
    }
}
