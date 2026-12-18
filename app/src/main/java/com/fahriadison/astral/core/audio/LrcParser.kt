package com.fahriadison.astral.core.audio

import com.fahriadison.astral.core.model.LyricLine
import kotlin.math.abs
import kotlin.math.roundToLong

object LrcParser {

    private const val TIGHT_DURATION_TOLERANCE_MS = 3_000L
    private const val MIN_DURATION_SCALE_RATIO = 0.9
    private const val MAX_DURATION_SCALE_RATIO = 1.1

    private val timeTagRegex = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")
    private val offsetRegex = Regex("""\[offset:\s*([+-]?\d+)\s*]""", RegexOption.IGNORE_CASE)
    private val metadataTagRegex = Regex("""^\[(?:ti|ar|al|au|by|re|ve|length|offset):.*]$""", RegexOption.IGNORE_CASE)
    private val inlineWordTagRegex = Regex("""<\d{1,3}:\d{2}(?:[.:]\d{1,3})?>""")

    fun isSynced(lines: List<LyricLine>): Boolean = lines.any { it.timeMs >= 0L }

    /**
     * Returns proportional timestamp scale factor (`trackDuration / lyricDuration`) when
     * duration drifts past tight tolerance (> 3s) and the ratio stays within 0.9..1.1.
     */
    fun resolveDurationScaleFactor(trackDurationMs: Long, lyricDurationSec: Int?): Double {
        if (trackDurationMs <= 0L || lyricDurationSec == null || lyricDurationSec <= 0) {
            return 1.0
        }
        val lyricDurationMs = lyricDurationSec * 1_000L
        if (abs(trackDurationMs - lyricDurationMs) <= TIGHT_DURATION_TOLERANCE_MS) {
            return 1.0
        }
        val ratio = trackDurationMs.toDouble() / lyricDurationMs.toDouble()
        return if (ratio in MIN_DURATION_SCALE_RATIO..MAX_DURATION_SCALE_RATIO) ratio else 1.0
    }

    fun parseScaled(
        rawContent: String,
        trackDurationMs: Long,
        lyricDurationSec: Int?,
    ): List<LyricLine> {
        val scale = resolveDurationScaleFactor(trackDurationMs, lyricDurationSec)
        return parseWithTimeScale(rawContent, scale)
    }

    fun parse(rawContent: String): List<LyricLine> = parseWithTimeScale(rawContent, timeScale = 1.0)

    private val inlineWordTagCaptureRegex = Regex("""<(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?>""")

    private fun parseTagMillis(
        minutesStr: String,
        secondsStr: String,
        fractionStr: String,
        timeScale: Double,
        offsetMs: Long,
    ): Long? {
        val minutes = minutesStr.toLongOrNull() ?: return null
        val seconds = secondsStr.toLongOrNull() ?: return null
        val millis = when (fractionStr.length) {
            0 -> 0L
            1 -> (fractionStr.toLongOrNull() ?: 0L) * 100L
            2 -> (fractionStr.toLongOrNull() ?: 0L) * 10L
            else -> fractionStr.take(3).toLongOrNull() ?: 0L
        }
        val rawTagMs = minutes * 60_000L + seconds * 1_000L + millis
        val scaledTagMs = if (timeScale == 1.0) rawTagMs else (rawTagMs * timeScale).roundToLong()
        return (scaledTagMs - offsetMs).coerceAtLeast(0L)
    }

    private fun parseInlineWordSpans(
        rawSegment: String,
        lineStartMs: Long,
        timeScale: Double,
        offsetMs: Long,
    ): Pair<String, List<com.fahriadison.astral.core.model.LyricWordSpan>> {
        val wordMatches = inlineWordTagCaptureRegex.findAll(rawSegment).toList()
        if (wordMatches.isEmpty()) {
            return rawSegment.trim() to emptyList()
        }

        val rawSpans = ArrayList<Pair<Long, String>>(wordMatches.size + 1)
        val cleanTextBuilder = StringBuilder(rawSegment.length)

        // Any leading text before the first <mm:ss.xx> tag starts at the line timestamp.
        val firstStart = wordMatches.first().range.first
        if (firstStart > 0) {
            val prefix = rawSegment.substring(0, firstStart)
            if (prefix.isNotEmpty()) {
                rawSpans.add(lineStartMs to prefix)
                cleanTextBuilder.append(prefix)
            }
        }

        for (i in wordMatches.indices) {
            val m = wordMatches[i]
            val wordStartMs = parseTagMillis(
                minutesStr = m.groupValues[1],
                secondsStr = m.groupValues[2],
                fractionStr = m.groupValues[3],
                timeScale = timeScale,
                offsetMs = offsetMs,
            ) ?: lineStartMs
            val textStart = m.range.last + 1
            val textEnd = if (i + 1 < wordMatches.size) wordMatches[i + 1].range.first else rawSegment.length
            val chunk = if (textStart < textEnd) rawSegment.substring(textStart, textEnd) else ""
            if (chunk.isNotEmpty()) {
                rawSpans.add(wordStartMs to chunk)
                cleanTextBuilder.append(chunk)
            }
        }

        val cleanText = cleanTextBuilder.toString().trim()
        if (cleanText.isEmpty()) {
            return "" to emptyList()
        }

        // Trim leading whitespace from first span and trailing whitespace from last span to match cleanText.
        if (rawSpans.isNotEmpty()) {
            rawSpans[0] = rawSpans[0].first to rawSpans[0].second.trimStart()
            val lastIdx = rawSpans.lastIndex
            rawSpans[lastIdx] = rawSpans[lastIdx].first to rawSpans[lastIdx].second.trimEnd()
        }

        val spans = ArrayList<com.fahriadison.astral.core.model.LyricWordSpan>(rawSpans.size)
        for (i in rawSpans.indices) {
            val (startMs, text) = rawSpans[i]
            if (text.isEmpty()) continue
            val endMs = if (i + 1 < rawSpans.size) {
                rawSpans[i + 1].first.coerceAtLeast(startMs)
            } else {
                Long.MAX_VALUE
            }
            spans.add(
                com.fahriadison.astral.core.model.LyricWordSpan(
                    startTimeMs = startMs,
                    endTimeMs = endMs,
                    text = text,
                )
            )
        }
        return cleanText to spans
    }

    fun parseWithTimeScale(rawContent: String, timeScale: Double): List<LyricLine> {
        val cleaned = rawContent.removePrefix("\uFEFF")
        if (cleaned.isBlank()) return emptyList()

        var offsetMs = 0L
        val entries = ArrayList<LyricLine>()

        for (rawLine in cleaned.lineSequence()) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) continue

            val offsetMatch = offsetRegex.matchEntire(trimmed)
            if (offsetMatch != null) {
                offsetMs = offsetMatch.groupValues[1].toLongOrNull() ?: 0L
                continue
            }

            val matches = timeTagRegex.findAll(trimmed).toList()
            if (matches.isEmpty()) continue

            val lastTagEnd = matches.last().range.last + 1
            val rawSegment = trimmed.substring(lastTagEnd)
            val plainCheck = rawSegment.replace(inlineWordTagRegex, "").trim()
            if (plainCheck.isEmpty()) continue

            for (match in matches) {
                val timestampMs = parseTagMillis(
                    minutesStr = match.groupValues[1],
                    secondsStr = match.groupValues[2],
                    fractionStr = match.groupValues[3],
                    timeScale = timeScale,
                    offsetMs = offsetMs,
                ) ?: continue
                val (cleanText, wordSpans) = parseInlineWordSpans(
                    rawSegment = rawSegment,
                    lineStartMs = timestampMs,
                    timeScale = timeScale,
                    offsetMs = offsetMs,
                )
                if (cleanText.isNotEmpty()) {
                    entries.add(LyricLine(timeMs = timestampMs, text = cleanText, words = wordSpans))
                }
            }
        }

        return entries
            .sortedBy { it.timeMs }
            .distinctBy { it.timeMs to it.text }
    }

    fun parseUnsynced(rawContent: String): List<LyricLine> {
        val cleaned = rawContent.removePrefix("\uFEFF")
        if (cleaned.isBlank()) return emptyList()
        return cleaned.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !metadataTagRegex.matches(it) }
            .map { LyricLine(timeMs = -1L, text = it) }
            .toList()
    }

    fun findActiveLineIndex(lines: List<LyricLine>, positionMs: Long): Int {
        if (lines.isEmpty() || !isSynced(lines)) return -1
        var low = 0
        var high = lines.lastIndex
        var result = -1

        while (low <= high) {
            val mid = (low + high) ushr 1
            val timeMs = lines[mid].timeMs
            if (timeMs in 0L..positionMs) {
                result = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return result
    }
}
