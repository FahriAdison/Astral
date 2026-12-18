package com.fahriadison.astral.core.audio

import com.fahriadison.astral.core.model.EqConfig
import com.fahriadison.astral.core.model.EqConstants
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

data class AutoEqImportResult(
    val presetName: String,
    val config: EqConfig,
    val sourceFormat: String,
    val filterCount: Int,
)

/**
 * Clean-room AutoEQ / Wavelet / EqualizerAPO `.txt` preset parser.
 *
 * Supports:
 * 1. Wavelet / AutoEQ GraphicEQ format:
 *    `GraphicEQ: 20 -1.2; 25 -1.1; ...; 20000 0.5`
 * 2. EqualizerAPO / AutoEQ ParametricEQ format:
 *    `Preamp: -6.2 dB`
 *    `Filter 1: ON PK Fc 105 Hz Gain 3.4 dB Q 0.70`
 *    (supports PK, LSC/LS, HSC/HS filter types)
 *
 * Maps the resulting frequency response onto Astral's 10-band ISO centers
 * (`EqConstants.CENTER_FREQUENCIES_HZ`) with safe headroom preamp calculation.
 */
object AutoEqParser {

    private const val MAX_INPUT_CHARS = 512 * 1024
    private const val SAMPLE_RATE_HZ = 48_000.0

    private val PREAMP_REGEX = Regex(
        pattern = """(?i)^\s*Preamp\s*:\s*([+-]?\d+(?:\.\d+)?)\s*dB""",
    )
    private val PARAMETRIC_FILTER_REGEX = Regex(
        pattern = """(?i)^\s*Filter(?:\s+\d+)?\s*:\s*(ON|OFF)\s+(PK|LSC|LS|HSC|HS)\s+Fc\s+(\d+(?:\.\d+)?)\s*Hz\s+Gain\s+([+-]?\d+(?:\.\d+)?)\s*dB(?:\s+Q\s+(\d+(?:\.\d+)?))?""",
    )
    private val GRAPHIC_EQ_PREFIX_REGEX = Regex(
        pattern = """(?i)GraphicEQ\s*:\s*(.+)""",
    )

    private data class ParametricFilter(
        val type: String,
        val fcHz: Double,
        val gainDb: Double,
        val q: Double,
    )

    fun parse(
        rawContent: String,
        fallbackName: String = "AutoEQ Preset",
    ): Result<AutoEqImportResult> = runCatching {
        val bounded = if (rawContent.length > MAX_INPUT_CHARS) {
            rawContent.substring(0, MAX_INPUT_CHARS)
        } else {
            rawContent
        }.removePrefix("\uFEFF")

        require(bounded.isNotBlank()) { "Berkas AutoEQ kosong" }

        val cleanName = fallbackName
            .removeSuffix(".txt")
            .removeSuffix(".TXT")
            .replace('_', ' ')
            .trim()
            .ifBlank { "AutoEQ Preset" }
            .take(40)

        // 1. Try GraphicEQ format (Wavelet / AutoEQ GraphicEQ.txt)
        val graphicMatch = GRAPHIC_EQ_PREFIX_REGEX.find(bounded)
        if (graphicMatch != null) {
            val points = parseGraphicEqPoints(graphicMatch.groupValues[1])
            require(points.size >= 2) { "Format GraphicEQ tidak memiliki cukup titik frekuensi" }
            val mappedBands = EqConstants.CENTER_FREQUENCIES_HZ.map { centerHz ->
                val raw = interpolateLogFrequency(points, centerHz.toDouble())
                snapHalfDb(raw.toFloat().coerceIn(EqConstants.MIN_BAND_GAIN_DB, EqConstants.MAX_BAND_GAIN_DB))
            }
            val maxPeak = mappedBands.maxOrNull()?.coerceAtLeast(0f) ?: 0f
            val safePreamp = snapHalfDb((-maxPeak).coerceIn(EqConstants.MIN_PREAMP_DB, 0f))
            return@runCatching AutoEqImportResult(
                presetName = cleanName,
                config = EqConfig(
                    enabled = true,
                    presetId = "custom",
                    bandGainsDb = mappedBands,
                    preampDb = safePreamp,
                ),
                sourceFormat = "GraphicEQ",
                filterCount = points.size,
            )
        }

        // 2. Try ParametricEQ format (EqualizerAPO / AutoEQ ParametricEQ.txt)
        var parsedPreampDb: Double? = null
        val filters = ArrayList<ParametricFilter>()
        for (line in bounded.lineSequence()) {
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue

            val preampMatch = PREAMP_REGEX.find(trimmed)
            if (preampMatch != null) {
                parsedPreampDb = preampMatch.groupValues[1].toDoubleOrNull()
                continue
            }

            val filterMatch = PARAMETRIC_FILTER_REGEX.find(trimmed)
            if (filterMatch != null) {
                val state = filterMatch.groupValues[1].uppercase()
                if (state != "ON") continue
                val type = filterMatch.groupValues[2].uppercase()
                val fc = filterMatch.groupValues[3].toDoubleOrNull() ?: continue
                val gain = filterMatch.groupValues[4].toDoubleOrNull() ?: continue
                val q = filterMatch.groupValues[5].toDoubleOrNull()?.takeIf { it > 0.0 } ?: 0.7071
                if (fc in 10.0..24_000.0 && gain.isFinite()) {
                    filters.add(ParametricFilter(type = type, fcHz = fc, gainDb = gain, q = q))
                }
            }
        }

        require(filters.isNotEmpty()) {
            "Format tidak dikenali. Gunakan file AutoEQ GraphicEQ (.txt) atau ParametricEQ (.txt)."
        }

        val mappedBands = EqConstants.CENTER_FREQUENCIES_HZ.map { centerHz ->
            val totalDb = filters.sumOf { f -> evaluateFilterGainDb(f, centerHz.toDouble()) }
            snapHalfDb(totalDb.toFloat().coerceIn(EqConstants.MIN_BAND_GAIN_DB, EqConstants.MAX_BAND_GAIN_DB))
        }
        val maxPeak = mappedBands.maxOrNull()?.coerceAtLeast(0f) ?: 0f
        val preamp = (parsedPreampDb?.toFloat() ?: -maxPeak)
            .coerceIn(EqConstants.MIN_PREAMP_DB, EqConstants.MAX_PREAMP_DB)

        AutoEqImportResult(
            presetName = cleanName,
            config = EqConfig(
                enabled = true,
                presetId = "custom",
                bandGainsDb = mappedBands,
                preampDb = snapHalfDb(preamp),
            ),
            sourceFormat = "ParametricEQ",
            filterCount = filters.size,
        )
    }

    private fun parseGraphicEqPoints(payload: String): List<Pair<Double, Double>> {
        val points = ArrayList<Pair<Double, Double>>()
        for (token in payload.split(';')) {
            val parts = token.trim().split(Regex("""\s+"""))
            if (parts.size < 2) continue
            val freq = parts[0].toDoubleOrNull() ?: continue
            val gain = parts[1].toDoubleOrNull() ?: continue
            if (freq > 0.0 && gain.isFinite()) {
                points.add(freq to gain)
            }
        }
        return points.sortedBy { it.first }
    }

    private fun interpolateLogFrequency(
        sortedPoints: List<Pair<Double, Double>>,
        targetHz: Double,
    ): Double {
        if (targetHz <= sortedPoints.first().first) return sortedPoints.first().second
        if (targetHz >= sortedPoints.last().first) return sortedPoints.last().second

        val targetLog = ln(targetHz)
        for (i in 0 until sortedPoints.lastIndex) {
            val (f0, g0) = sortedPoints[i]
            val (f1, g1) = sortedPoints[i + 1]
            if (targetHz in f0..f1) {
                val log0 = ln(f0)
                val log1 = ln(f1)
                if (log1 <= log0) return g0
                val t = ((targetLog - log0) / (log1 - log0)).coerceIn(0.0, 1.0)
                return g0 + (g1 - g0) * t
            }
        }
        return sortedPoints.last().second
    }

    /**
     * Evaluates RBJ Audio EQ Cookbook digital biquad magnitude response (in dB)
     * at [freqHz] for PK / LSC / HSC filters.
     */
    private fun evaluateFilterGainDb(filter: ParametricFilter, freqHz: Double): Double {
        if (filter.gainDb == 0.0) return 0.0
        val a = 10.0.pow(filter.gainDb / 40.0)
        val w0 = 2.0 * PI * filter.fcHz / SAMPLE_RATE_HZ
        val cosW0 = cos(w0)
        val sinW0 = sin(w0)
        val alpha = sinW0 / (2.0 * filter.q)

        val b0: Double
        val b1: Double
        val b2: Double
        val a0: Double
        val a1: Double
        val a2: Double

        when (filter.type) {
            "PK" -> {
                b0 = 1.0 + alpha * a
                b1 = -2.0 * cosW0
                b2 = 1.0 - alpha * a
                a0 = 1.0 + alpha / a
                a1 = -2.0 * cosW0
                a2 = 1.0 - alpha / a
            }
            "LSC", "LS" -> {
                val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha
                b0 = a * ((a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha)
                b1 = 2.0 * a * ((a - 1.0) - (a + 1.0) * cosW0)
                b2 = a * ((a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha)
                a0 = (a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha
                a1 = -2.0 * ((a - 1.0) + (a + 1.0) * cosW0)
                a2 = (a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha
            }
            "HSC", "HS" -> {
                val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha
                b0 = a * ((a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha)
                b1 = -2.0 * a * ((a - 1.0) + (a + 1.0) * cosW0)
                b2 = a * ((a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha)
                a0 = (a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha
                a1 = 2.0 * ((a - 1.0) - (a + 1.0) * cosW0)
                a2 = (a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha
            }
            else -> return 0.0
        }

        val w = 2.0 * PI * freqHz / SAMPLE_RATE_HZ
        val cosW = cos(w)
        val sinW = sin(w)
        val cos2W = cos(2.0 * w)
        val sin2W = sin(2.0 * w)

        val numRe = b0 + b1 * cosW + b2 * cos2W
        val numIm = -(b1 * sinW + b2 * sin2W)
        val denRe = a0 + a1 * cosW + a2 * cos2W
        val denIm = -(a1 * sinW + a2 * sin2W)

        val numMagSq = numRe * numRe + numIm * numIm
        val denMagSq = denRe * denRe + denIm * denIm
        if (numMagSq <= 0.0 || denMagSq <= 0.0) return 0.0
        return 10.0 * log10(numMagSq / denMagSq)
    }

    private fun snapHalfDb(value: Float): Float = (value * 2f).roundToInt() / 2f
}
