package com.fahriadison.astral.core.audio

import android.content.Context
import android.net.Uri
import com.fahriadison.astral.core.model.LyricLine
import com.fahriadison.astral.core.model.LyricsResult
import com.fahriadison.astral.core.model.LyricsSource
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.charset.Charset
import kotlin.text.Charsets

internal object EmbeddedLyricsExtractor {

    private const val MAX_TAG_BYTES = 8 * 1024 * 1024
    private const val MAX_OGG_SCAN_BYTES = 2 * 1024 * 1024L
    private const val MAX_MP4_BOX_WALK = 256
    private const val MAX_SYLT_TIMESTAMP_MS = 3_600_000L

    private val LYRIC_VORBIS_KEYS = setOf("LYRICS", "SYNCEDLYRICS", "UNSYNCEDLYRICS")

    fun extract(context: Context, uri: Uri): LyricsResult {
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val head = readAtMost(stream, 12)
                if (head.size < 4) return LyricsResult()
                when {
                    head[0] == 'I'.code.toByte() &&
                        head[1] == 'D'.code.toByte() &&
                        head[2] == '3'.code.toByte() &&
                        head.size >= 10 -> parseId3(stream, head)
                    head[0] == 'f'.code.toByte() &&
                        head[1] == 'L'.code.toByte() &&
                        head[2] == 'a'.code.toByte() &&
                        head[3] == 'C'.code.toByte() -> parseFlac(stream, head)
                    head[0] == 'O'.code.toByte() &&
                        head[1] == 'g'.code.toByte() &&
                        head[2] == 'g'.code.toByte() &&
                        head[3] == 'S'.code.toByte() -> parseOgg(stream, head)
                    head.size >= 8 &&
                        head[4] == 'f'.code.toByte() &&
                        head[5] == 't'.code.toByte() &&
                        head[6] == 'y'.code.toByte() &&
                        head[7] == 'p'.code.toByte() -> parseMp4(stream, head)
                    else -> LyricsResult()
                }
            } ?: LyricsResult()
        }.getOrDefault(LyricsResult())
    }

    private fun parseId3(stream: InputStream, head: ByteArray): LyricsResult {
        val major = head[3].toInt() and 0xFF
        if (major !in 2..4) return LyricsResult()
        val flags = head[5].toInt() and 0xFF
        val tagSize = readSyncsafeInt(head, 6)
        if (tagSize <= 0 || tagSize > MAX_TAG_BYTES) return LyricsResult()

        // Remaining tag payload after the 2 trailing bytes already consumed in the 12-byte sniff buffer.
        val body = ByteArray(tagSize)
        val alreadyRead = (head.size - 10).coerceIn(0, 2)
        if (alreadyRead > 0) {
            System.arraycopy(head, 10, body, 0, minOf(alreadyRead, tagSize))
        }
        if (tagSize > alreadyRead && !readFully(stream, body, alreadyRead, tagSize - alreadyRead)) {
            return LyricsResult()
        }

        val tagGlobalUnsync = (flags and 0x80) != 0
        val hasExtHeader = major >= 3 && (flags and 0x40) != 0
        var offset = if (hasExtHeader) skipId3ExtHeader(body, major) else 0

        var bestPlain: List<LyricLine> = emptyList()
        while (offset < tagSize) {
            if (body[offset].toInt() == 0) break
            val frameHeaderSize = if (major == 2) 6 else 10
            if (offset + frameHeaderSize > tagSize) break

            val frameId: String
            val frameSize: Int
            val frameFlags2: Int
            if (major == 2) {
                frameId = String(body, offset, 3, Charsets.ISO_8859_1)
                frameSize = readU24BE(body, offset + 3)
                frameFlags2 = 0
            } else {
                frameId = String(body, offset, 4, Charsets.ISO_8859_1)
                frameSize = if (major == 4) readSyncsafeInt(body, offset + 4) else readU32BE(body, offset + 4)
                frameFlags2 = body[offset + 9].toInt() and 0xFF
            }
            offset += frameHeaderSize
            if (frameSize <= 0 || offset + frameSize > tagSize) break

            var payloadStart = offset
            var payloadEnd = offset + frameSize
            offset = payloadEnd

            if (major == 4) {
                // Skip encrypted or compressed frames cleanly.
                if ((frameFlags2 and 0x0C) != 0) continue
                if ((frameFlags2 and 0x01) != 0) {
                    payloadStart += 4
                    if (payloadStart >= payloadEnd) continue
                }
            }

            val rawSlice = body.copyOfRange(payloadStart, payloadEnd)
            val needsUnsync = when (major) {
                4 -> tagGlobalUnsync || (frameFlags2 and 0x02) != 0
                else -> tagGlobalUnsync
            }
            val data = if (needsUnsync) deUnsync(rawSlice) else rawSlice

            when (frameId) {
                "SYLT", "SLT" -> {
                    val syltLines = parseSylt(data)
                    if (syltLines.isNotEmpty()) {
                        return LyricsResult(
                            lines = syltLines,
                            source = LyricsSource.EMBEDDED_SYNCED,
                            isSynced = true,
                        )
                    }
                }
                "USLT", "ULT" -> {
                    val text = parseUslt(data)
                    if (!text.isNullOrBlank()) {
                        val candidate = classifyTextLyrics(text)
                        if (candidate.isSynced) return candidate
                        if (bestPlain.isEmpty() && candidate.lines.isNotEmpty()) {
                            bestPlain = candidate.lines
                        }
                    }
                }
                "TXXX" -> {
                    val text = parseTxxxLyrics(data)
                    if (!text.isNullOrBlank()) {
                        val candidate = classifyTextLyrics(text)
                        if (candidate.isSynced) return candidate
                        if (bestPlain.isEmpty() && candidate.lines.isNotEmpty()) {
                            bestPlain = candidate.lines
                        }
                    }
                }
            }
        }

        return if (bestPlain.isNotEmpty()) {
            LyricsResult(
                lines = bestPlain,
                source = LyricsSource.EMBEDDED_PLAIN,
                isSynced = false,
            )
        } else {
            LyricsResult()
        }
    }

    private fun skipId3ExtHeader(body: ByteArray, major: Int): Int {
        if (body.size < 6) return 0
        val extSize = if (major == 4) readSyncsafeInt(body, 0) else readU32BE(body, 0)
        if (extSize <= 0) return 0
        val candidates = if (major == 4) {
            listOf(extSize)
        } else {
            // ID3v2.3 writers vary on whether the 4-byte size field includes itself.
            listOf(extSize, extSize + 4)
        }
        for (pos in candidates) {
            if (pos in 4 until body.size - 4 && looksLikeFrameId(body, pos)) {
                return pos
            }
        }
        return candidates.last().coerceIn(0, body.size)
    }

    private fun looksLikeFrameId(bytes: ByteArray, pos: Int): Boolean {
        for (i in 0 until 4) {
            val ch = bytes[pos + i].toInt() and 0xFF
            val ok = (ch in 'A'.code..'Z'.code) || (ch in '0'.code..'9'.code)
            if (!ok) return false
        }
        return true
    }

    private fun parseUslt(data: ByteArray): String? {
        if (data.size < 5) return null
        val encoding = data[0].toInt() and 0xFF
        val descStart = 4 // enc(1) + lang(3)
        val terminatorEnd = findNullTerminatorEnd(data, descStart, encoding)
        if (terminatorEnd >= data.size) return null
        return decodeId3Text(data, terminatorEnd, data.size, encoding)
    }

    private fun parseTxxxLyrics(data: ByteArray): String? {
        if (data.size < 2) return null
        val encoding = data[0].toInt() and 0xFF
        val termEnd = findNullTerminatorEnd(data, 1, encoding)
        val descEnd = if (encoding == 1 || encoding == 2) (termEnd - 2) else (termEnd - 1)
        if (descEnd < 1 || termEnd >= data.size) return null
        val description = decodeId3Text(data, 1, descEnd, encoding)?.trim().orEmpty()
        val key = description.uppercase()
        if (key != "LYRICS" && key != "UNSYNCEDLYRICS" && key != "USLT" && !key.startsWith("LYRICS:")) {
            return null
        }
        return decodeId3Text(data, termEnd, data.size, encoding)
    }

    private fun parseSylt(data: ByteArray): List<LyricLine> {
        if (data.size < 7) return emptyList()
        val encoding = data[0].toInt() and 0xFF
        val tsFormat = data[4].toInt() and 0xFF
        if (tsFormat != 2) return emptyList() // Require millisecond timestamps.
        var cursor = findNullTerminatorEnd(data, 6, encoding)
        val result = ArrayList<LyricLine>()
        while (cursor < data.size) {
            val lineEndWithNull = findNullTerminatorEnd(data, cursor, encoding)
            val nullWidth = if (encoding == 1 || encoding == 2) 2 else 1
            val textEnd = (lineEndWithNull - nullWidth).coerceAtLeast(cursor)
            val text = decodeId3Text(data, cursor, textEnd, encoding)?.trim().orEmpty()
            cursor = lineEndWithNull
            if (cursor + 4 > data.size) break
            val tsMs = readU32BE(data, cursor).toLong() and 0xFFFF_FFFFL
            cursor += 4
            if (text.isNotEmpty() && tsMs <= MAX_SYLT_TIMESTAMP_MS) {
                result.add(LyricLine(timeMs = tsMs, text = text))
            }
        }
        return result.sortedBy { it.timeMs }
    }

    private fun findNullTerminatorEnd(data: ByteArray, start: Int, encoding: Int): Int {
        val utf16 = encoding == 1 || encoding == 2
        var idx = start
        if (utf16) {
            while (idx + 1 < data.size) {
                if (data[idx].toInt() == 0 && data[idx + 1].toInt() == 0) {
                    return idx + 2
                }
                idx += 2
            }
            return data.size
        }
        while (idx < data.size) {
            if (data[idx].toInt() == 0) return idx + 1
            idx++
        }
        return data.size
    }

    private fun decodeId3Text(data: ByteArray, start: Int, end: Int, encoding: Int): String? {
        if (start >= end || start < 0 || end > data.size) return null
        val charset: Charset = when (encoding) {
            0 -> Charsets.ISO_8859_1
            1 -> Charsets.UTF_16
            2 -> Charsets.UTF_16BE
            3 -> Charsets.UTF_8
            else -> Charsets.UTF_8
        }
        return runCatching {
            String(data, start, end - start, charset)
                .trimEnd('\u0000')
                .trim()
        }.getOrNull()
    }

    private fun deUnsync(bytes: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(bytes.size)
        var i = 0
        while (i < bytes.size) {
            val b = bytes[i]
            out.write(b.toInt() and 0xFF)
            if (b == 0xFF.toByte() && i + 1 < bytes.size && bytes[i + 1] == 0x00.toByte()) {
                i += 2
            } else {
                i++
            }
        }
        return out.toByteArray()
    }

    private fun parseFlac(stream: InputStream, head: ByteArray): LyricsResult {
        // Sniff buffer read 12 bytes total (4B fLaC + 8B into first block). Rebuild a small stream prefix helper.
        val blockPrefix = if (head.size > 4) head.copyOfRange(4, head.size) else ByteArray(0)
        val prefStream = PrefixedInputStream(blockPrefix, stream)
        val header = ByteArray(4)

        for (step in 0 until 64) {
            if (!readFully(prefStream, header, 0, 4)) break
            val isLast = (header[0].toInt() and 0x80) != 0
            val blockType = header[0].toInt() and 0x7F
            val length = readU24BE(header, 1)
            if (length < 0 || length > MAX_TAG_BYTES) break

            if (blockType == 4) {
                val payload = ByteArray(length)
                if (!readFully(prefStream, payload, 0, length)) break
                val parsed = parseVorbisCommentPayload(payload)
                if (parsed.lines.isNotEmpty()) return parsed
            } else {
                if (!skipExact(prefStream, length.toLong())) break
            }
            if (isLast) break
        }
        return LyricsResult()
    }

    private fun parseOgg(stream: InputStream, head: ByteArray): LyricsResult {
        val prefStream = PrefixedInputStream(head, stream)
        var totalScanned = 0L
        val pageHeader = ByteArray(27)
        val packetBuffer = ByteArrayOutputStream()

        while (totalScanned < MAX_OGG_SCAN_BYTES) {
            if (!readFully(prefStream, pageHeader, 0, 27)) break
            totalScanned += 27L
            if (pageHeader[0] != 'O'.code.toByte() ||
                pageHeader[1] != 'g'.code.toByte() ||
                pageHeader[2] != 'g'.code.toByte() ||
                pageHeader[3] != 'S'.code.toByte()
            ) {
                break
            }
            val headerFlags = pageHeader[5].toInt() and 0xFF
            val isContinued = (headerFlags and 0x01) != 0
            val segCount = pageHeader[26].toInt() and 0xFF
            val lacing = ByteArray(segCount)
            if (!readFully(prefStream, lacing, 0, segCount)) break
            totalScanned += segCount

            val pageDataLen = lacing.sumOf { it.toInt() and 0xFF }
            if (pageDataLen <= 0 || pageDataLen > MAX_TAG_BYTES) break
            val pageData = ByteArray(pageDataLen)
            if (!readFully(prefStream, pageData, 0, pageDataLen)) break
            totalScanned += pageDataLen

            if (!isContinued) {
                packetBuffer.reset()
            }
            var dataCursor = 0
            for (seg in lacing) {
                val segLen = seg.toInt() and 0xFF
                if (segLen > 0) {
                    if (packetBuffer.size() + segLen <= MAX_TAG_BYTES) {
                        packetBuffer.write(pageData, dataCursor, segLen)
                    }
                    dataCursor += segLen
                }
                if (segLen < 255) {
                    val packet = packetBuffer.toByteArray()
                    packetBuffer.reset()
                    val result = inspectOggPacketForLyrics(packet)
                    if (result != null) return result
                }
            }
        }
        return LyricsResult()
    }

    private fun inspectOggPacketForLyrics(packet: ByteArray): LyricsResult? {
        val commentOffset = when {
            packet.size > 7 &&
                packet[0] == 0x03.toByte() &&
                String(packet, 1, 6, Charsets.ISO_8859_1) == "vorbis" -> 7
            packet.size > 8 &&
                String(packet, 0, 8, Charsets.ISO_8859_1) == "OpusTags" -> 8
            else -> return null
        }
        val sliced = packet.copyOfRange(commentOffset, packet.size)
        val parsed = parseVorbisCommentPayload(sliced)
        return parsed.takeIf { it.lines.isNotEmpty() }
    }

    private fun parseVorbisCommentPayload(payload: ByteArray): LyricsResult {
        if (payload.size < 8) return LyricsResult()
        var pos = 0
        val vendorLen = readU32LE(payload, pos)
        pos += 4
        if (vendorLen < 0 || pos.toLong() + vendorLen + 4 > payload.size) return LyricsResult()
        pos += vendorLen

        val count = readU32LE(payload, pos)
        pos += 4
        if (count < 0 || count > 2048) return LyricsResult()

        var bestPlain: List<LyricLine> = emptyList()
        for (i in 0 until count) {
            if (pos + 4 > payload.size) break
            val entryLen = readU32LE(payload, pos)
            pos += 4
            if (entryLen < 0 || pos.toLong() + entryLen > payload.size) break
            val entry = String(payload, pos, entryLen, Charsets.UTF_8)
            pos += entryLen

            val eqIdx = entry.indexOf('=')
            if (eqIdx <= 0) continue
            val key = entry.substring(0, eqIdx).trim().uppercase()
            if (key !in LYRIC_VORBIS_KEYS) continue
            val value = entry.substring(eqIdx + 1)
            val candidate = classifyTextLyrics(value)
            if (candidate.isSynced) return candidate
            if (bestPlain.isEmpty() && candidate.lines.isNotEmpty()) {
                bestPlain = candidate.lines
            }
        }

        return if (bestPlain.isNotEmpty()) {
            LyricsResult(lines = bestPlain, source = LyricsSource.EMBEDDED_PLAIN, isSynced = false)
        } else {
            LyricsResult()
        }
    }

    private fun parseMp4(stream: InputStream, head: ByteArray): LyricsResult {
        val prefStream = PrefixedInputStream(head, stream)
        val boxHeader = ByteArray(8)
        val extHeader = ByteArray(8)

        for (step in 0 until MAX_MP4_BOX_WALK) {
            if (!readFully(prefStream, boxHeader, 0, 8)) break
            val rawSize = readU32BE(boxHeader, 0).toLong() and 0xFFFF_FFFFL
            val type = String(boxHeader, 4, 4, Charsets.ISO_8859_1)

            val headerBytes: Long
            val boxSize: Long
            when (rawSize) {
                1L -> {
                    if (!readFully(prefStream, extHeader, 0, 8)) return LyricsResult()
                    headerBytes = 16L
                    boxSize = readI64BE(extHeader, 0)
                }
                0L -> return LyricsResult()
                else -> {
                    headerBytes = 8L
                    boxSize = rawSize
                }
            }
            val bodyLen = boxSize - headerBytes
            if (bodyLen < 0L) break

            if (type == "moov") {
                if (bodyLen > MAX_TAG_BYTES) return LyricsResult()
                val moov = ByteArray(bodyLen.toInt())
                if (!readFully(prefStream, moov, 0, moov.size)) return LyricsResult()
                return parseMp4MoovForLyrics(moov)
            } else {
                if (!skipExact(prefStream, bodyLen)) break
            }
        }
        return LyricsResult()
    }

    private fun parseMp4MoovForLyrics(moov: ByteArray): LyricsResult {
        val udta = findMp4ChildBox(moov, 0, moov.size, "udta") ?: return LyricsResult()
        val meta = findMp4ChildBox(moov, udta.start, udta.end, "meta") ?: return LyricsResult()
        // `meta` is a FullBox with 4 bytes version/flags preceding child atoms.
        val metaContentStart = (meta.start + 4).coerceAtMost(meta.end)
        val ilst = findMp4ChildBox(moov, metaContentStart, meta.end, "ilst") ?: return LyricsResult()
        val lyrAtomName = String(byteArrayOf(0xA9.toByte(), 'l'.code.toByte(), 'y'.code.toByte(), 'r'.code.toByte()), Charsets.ISO_8859_1)
        val lyrBox = findMp4ChildBox(moov, ilst.start, ilst.end, lyrAtomName) ?: return LyricsResult()
        val dataBox = findMp4ChildBox(moov, lyrBox.start, lyrBox.end, "data") ?: return LyricsResult()
        if (dataBox.end - dataBox.start <= 8) return LyricsResult()
        val typeIndicator = readU32BE(moov, dataBox.start)
        if (typeIndicator != 1) return LyricsResult() // UTF-8 text atom only.
        val text = String(moov, dataBox.start + 8, dataBox.end - dataBox.start - 8, Charsets.UTF_8)
        return classifyTextLyrics(text)
    }

    private data class BoxRange(val start: Int, val end: Int)

    private fun findMp4ChildBox(buffer: ByteArray, start: Int, end: Int, targetType: String): BoxRange? {
        var cursor = start
        while (cursor + 8 <= end) {
            val rawSize = readU32BE(buffer, cursor).toLong() and 0xFFFF_FFFFL
            val type = String(buffer, cursor + 4, 4, Charsets.ISO_8859_1)
            val headerSize = if (rawSize == 1L && cursor + 16 <= end) 16 else 8
            val boxLen = when {
                rawSize == 0L -> (end - cursor).toLong()
                rawSize == 1L && cursor + 16 <= end -> readI64BE(buffer, cursor + 8)
                else -> rawSize
            }
            if (boxLen < headerSize || cursor + boxLen > end) break
            val contentStart = cursor + headerSize
            val contentEnd = (cursor + boxLen).toInt()
            if (type == targetType) return BoxRange(contentStart, contentEnd)
            cursor = contentEnd
        }
        return null
    }

    private fun classifyTextLyrics(raw: String): LyricsResult {
        val synced = LrcParser.parse(raw)
        if (LrcParser.isSynced(synced)) {
            return LyricsResult(
                lines = synced,
                source = LyricsSource.EMBEDDED_SYNCED,
                isSynced = true,
            )
        }
        val plain = LrcParser.parseUnsynced(raw)
        return if (plain.isNotEmpty()) {
            LyricsResult(
                lines = plain,
                source = LyricsSource.EMBEDDED_PLAIN,
                isSynced = false,
            )
        } else {
            LyricsResult()
        }
    }

    private fun readSyncsafeInt(bytes: ByteArray, offset: Int): Int {
        return ((bytes[offset].toInt() and 0x7F) shl 21) or
            ((bytes[offset + 1].toInt() and 0x7F) shl 14) or
            ((bytes[offset + 2].toInt() and 0x7F) shl 7) or
            (bytes[offset + 3].toInt() and 0x7F)
    }

    private fun readU24BE(bytes: ByteArray, offset: Int): Int {
        return ((bytes[offset].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            (bytes[offset + 2].toInt() and 0xFF)
    }

    private fun readU32BE(bytes: ByteArray, offset: Int): Int {
        return ((bytes[offset].toInt() and 0xFF) shl 24) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
            (bytes[offset + 3].toInt() and 0xFF)
    }

    private fun readI64BE(bytes: ByteArray, offset: Int): Long {
        var result = 0L
        for (i in 0 until 8) {
            result = (result shl 8) or (bytes[offset + i].toLong() and 0xFFL)
        }
        return result
    }

    private fun readU32LE(bytes: ByteArray, offset: Int): Int {
        return (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 3].toInt() and 0xFF) shl 24)
    }

    private fun readAtMost(stream: InputStream, count: Int): ByteArray {
        val out = ByteArray(count)
        var total = 0
        while (total < count) {
            val r = stream.read(out, total, count - total)
            if (r <= 0) break
            total += r
        }
        return if (total == count) out else out.copyOf(total)
    }

    private fun readFully(stream: InputStream, dst: ByteArray, offset: Int, length: Int): Boolean {
        var remaining = length
        var pos = offset
        while (remaining > 0) {
            val read = stream.read(dst, pos, remaining)
            if (read <= 0) return false
            pos += read
            remaining -= read
        }
        return true
    }

    private fun skipExact(stream: InputStream, count: Long): Boolean {
        var remaining = count
        val scratch = ByteArray(8192)
        while (remaining > 0L) {
            val skipped = stream.skip(remaining)
            if (skipped > 0L) {
                remaining -= skipped
            } else {
                val read = stream.read(scratch, 0, minOf(scratch.size.toLong(), remaining).toInt())
                if (read < 0) return false
                remaining -= read
            }
        }
        return true
    }

    private class PrefixedInputStream(
        private val prefix: ByteArray,
        private val delegate: InputStream,
    ) : InputStream() {
        private var pos = 0

        override fun read(): Int {
            return if (pos < prefix.size) {
                prefix[pos++].toInt() and 0xFF
            } else {
                delegate.read()
            }
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (pos < prefix.size) {
                val avail = minOf(len, prefix.size - pos)
                System.arraycopy(prefix, pos, b, off, avail)
                pos += avail
                return avail
            }
            return delegate.read(b, off, len)
        }

        override fun skip(n: Long): Long {
            if (n <= 0L) return 0L
            if (pos < prefix.size) {
                val avail = (prefix.size - pos).toLong()
                val take = minOf(n, avail).toInt()
                pos += take
                val rem = n - take
                return if (rem > 0L) take + delegate.skip(rem).coerceAtLeast(0L) else take.toLong()
            }
            return delegate.skip(n)
        }
    }
}
