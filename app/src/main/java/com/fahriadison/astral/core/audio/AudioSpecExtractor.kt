package com.fahriadison.astral.core.audio

import android.content.Context
import android.media.AudioFormat
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import com.fahriadison.astral.core.model.AudioSpec
import com.fahriadison.astral.core.model.Track
import com.fahriadison.astral.core.source.AudioFileFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class ParsedAudioHeader(
    val sampleRateHz: Int? = null,
    val channelCount: Int? = null,
    val bitDepth: Int? = null,
)

class AudioSpecExtractor(
    private val context: Context,
) {

    @OptIn(UnstableApi::class)
    suspend fun extract(
        track: Track,
        playerFormat: Format? = null,
    ): AudioSpec = withContext(Dispatchers.IO) {
        val uri = runCatching { Uri.parse(track.uri) }.getOrNull()
        val headerInfo = uri?.let { readHeaderMetadata(it) }
        val extractorInfo = uri?.let { readViaMediaExtractor(it) }
        val retrieverInfo = if (
            extractorInfo?.sampleRateHz == null ||
            extractorInfo.bitrateKbps == null
        ) {
            uri?.let { readViaMetadataRetriever(it) }
        } else {
            null
        }

        val streamFlacInfo = playerFormat?.initializationData
            ?.firstOrNull()
            ?.let { parseFlacStreamInfo(it) }

        val mime = extractorInfo?.mimeType
            ?: playerFormat?.sampleMimeType
            ?: track.mimeType

        val codec = AudioFileFilter.inferCodecLabel(
            fileNameOrPath = track.uri.ifBlank { track.title },
            mimeType = mime,
        ).let { inferred ->
            if (inferred == "AUDIO" && !track.audioSpec?.codec.isNullOrBlank()) {
                track.audioSpec?.codec ?: inferred
            } else if (track.audioSpec?.codec?.isNotBlank() == true && inferred == "AUDIO") {
                track.audioSpec.codec
            } else {
                // Keep specific container/extension codec (e.g. FLAC, OPUS, ALAC) when URI is content://.
                track.audioSpec?.codec?.takeIf { it.isNotBlank() && it != "AUDIO" } ?: inferred
            }
        }

        val sampleRateHz = headerInfo?.sampleRateHz
            ?: streamFlacInfo?.sampleRateHz
            ?: extractorInfo?.sampleRateHz
            ?: playerFormat?.sampleRate?.takeIf { it > 0 }
            ?: retrieverInfo?.sampleRateHz
            ?: track.audioSpec?.sampleRateHz

        val channelCount = headerInfo?.channelCount
            ?: streamFlacInfo?.channelCount
            ?: extractorInfo?.channelCount
            ?: playerFormat?.channelCount?.takeIf { it > 0 }
            ?: track.audioSpec?.channelCount

        // Ignore ENCODING_PCM_FLOAT when resolving source bit depth so 16-bit files decoded to float are not reported as 32-bit.
        val playerBitDepth = playerFormat?.let { pcmEncodingToBitDepth(it.pcmEncoding) }
        val bitDepth = headerInfo?.bitDepth
            ?: streamFlacInfo?.bitDepth
            ?: extractorInfo?.bitDepth
            ?: retrieverInfo?.bitDepth
            ?: playerBitDepth
            ?: track.audioSpec?.bitDepth

        val derivedLosslessBitrate = if (
            codec in LOSSLESS_CODECS &&
            track.sizeBytes > 0L &&
            track.durationMs > 0L
        ) {
            ((track.sizeBytes * 8L) / track.durationMs).toInt().takeIf { it > 0 }
        } else {
            null
        }

        val playerBitrate = playerFormat?.let { fmt ->
            val raw = if (fmt.averageBitrate > 0) fmt.averageBitrate else fmt.bitrate
            (raw / 1000).takeIf { it > 0 }
        }

        val bitrateKbps = extractorInfo?.bitrateKbps
            ?: retrieverInfo?.bitrateKbps
            ?: playerBitrate
            ?: track.audioSpec?.bitrateKbps
            ?: derivedLosslessBitrate

        AudioSpec(
            codec = codec,
            bitDepth = bitDepth,
            sampleRateHz = sampleRateHz,
            bitrateKbps = bitrateKbps,
            channelCount = channelCount,
        )
    }

    private fun readHeaderMetadata(uri: Uri): ParsedAudioHeader? {
        val bytes = runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val buffer = ByteArray(256)
                val read = stream.read(buffer)
                if (read > 0) buffer.copyOf(read) else null
            }
        }.getOrNull() ?: return null

        return runCatching {
            parseFlacStreamInfo(bytes) ?: parseWavFormatHeader(bytes)
        }.getOrNull()
    }

    private data class ExtractorTelemetry(
        val mimeType: String? = null,
        val sampleRateHz: Int? = null,
        val channelCount: Int? = null,
        val bitrateKbps: Int? = null,
        val bitDepth: Int? = null,
    )

    private fun readViaMediaExtractor(uri: Uri): ExtractorTelemetry? {
        val extractor = MediaExtractor()
        val afd = runCatching { context.contentResolver.openAssetFileDescriptor(uri, "r") }.getOrNull()
            ?: return null
        return try {
            extractor.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME)
                if (mime?.startsWith("audio/") == true) {
                    val sampleRate = format.getIntOrNull(MediaFormat.KEY_SAMPLE_RATE)?.takeIf { it > 0 }
                    val channels = format.getIntOrNull(MediaFormat.KEY_CHANNEL_COUNT)?.takeIf { it > 0 }
                    val bitrateKbps = format.getIntOrNull(MediaFormat.KEY_BIT_RATE)
                        ?.let { it / 1000 }
                        ?.takeIf { it > 0 }
                    val bitDepth = format.getIntOrNull(MediaFormat.KEY_PCM_ENCODING)
                        ?.let(::audioFormatEncodingToBitDepth)
                    return ExtractorTelemetry(
                        mimeType = mime,
                        sampleRateHz = sampleRate,
                        channelCount = channels,
                        bitrateKbps = bitrateKbps,
                        bitDepth = bitDepth,
                    )
                }
            }
            null
        } catch (_: Exception) {
            null
        } finally {
            runCatching { extractor.release() }
            runCatching { afd.close() }
        }
    }

    private data class RetrieverTelemetry(
        val sampleRateHz: Int? = null,
        val bitrateKbps: Int? = null,
        val bitDepth: Int? = null,
    )

    private fun readViaMetadataRetriever(uri: Uri): RetrieverTelemetry? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val bitrateKbps = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
                ?.toIntOrNull()
                ?.let { it / 1000 }
                ?.takeIf { it > 0 }
            val sampleRateHz = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_SAMPLERATE)
                    ?.toIntOrNull()
                    ?.takeIf { it > 0 }
            } else {
                null
            }
            val bitDepth = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITS_PER_SAMPLE)
                    ?.toIntOrNull()
                    ?.takeIf { it > 0 }
            } else {
                null
            }
            RetrieverTelemetry(
                sampleRateHz = sampleRateHz,
                bitrateKbps = bitrateKbps,
                bitDepth = bitDepth,
            )
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun MediaFormat.getIntOrNull(key: String): Int? {
        return if (containsKey(key)) runCatching { getInteger(key) }.getOrNull() else null
    }

    private fun audioFormatEncodingToBitDepth(encoding: Int): Int? {
        return when {
            encoding == AudioFormat.ENCODING_PCM_8BIT -> 8
            encoding == AudioFormat.ENCODING_PCM_16BIT -> 16
            encoding == AudioFormat.ENCODING_PCM_32BIT -> 32
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                encoding == AudioFormat.ENCODING_PCM_24BIT_PACKED -> 24
            else -> null
        }
    }

    @OptIn(UnstableApi::class)
    private fun pcmEncodingToBitDepth(encoding: Int): Int? {
        return when (encoding) {
            C.ENCODING_PCM_8BIT -> 8
            C.ENCODING_PCM_16BIT, C.ENCODING_PCM_16BIT_BIG_ENDIAN -> 16
            C.ENCODING_PCM_24BIT, C.ENCODING_PCM_24BIT_BIG_ENDIAN -> 24
            C.ENCODING_PCM_32BIT, C.ENCODING_PCM_32BIT_BIG_ENDIAN -> 32
            else -> null
        }
    }

    companion object {
        private val LOSSLESS_CODECS = setOf("FLAC", "WAV", "ALAC", "AIFF", "WV")

        fun parseFlacStreamInfo(bytes: ByteArray): ParsedAudioHeader? {
            val streamInfoOffset = when {
                bytes.size >= 42 &&
                    bytes[0] == 0x66.toByte() &&
                    bytes[1] == 0x4C.toByte() &&
                    bytes[2] == 0x61.toByte() &&
                    bytes[3] == 0x43.toByte() &&
                    (bytes[4].toInt() and 0x7F) == 0 -> 8
                bytes.size == 34 -> 0
                else -> return null
            }

            val p = streamInfoOffset + 10
            if (p + 4 > bytes.size) return null

            val b0 = bytes[p].toInt() and 0xFF
            val b1 = bytes[p + 1].toInt() and 0xFF
            val b2 = bytes[p + 2].toInt() and 0xFF
            val b3 = bytes[p + 3].toInt() and 0xFF

            val sampleRate = (b0 shl 12) or (b1 shl 4) or (b2 ushr 4)
            val channels = ((b2 ushr 1) and 0x07) + 1
            val bitDepth = (((b2 and 0x01) shl 4) or (b3 ushr 4)) + 1

            if (sampleRate <= 0 || channels <= 0 || bitDepth <= 0) return null
            return ParsedAudioHeader(
                sampleRateHz = sampleRate,
                channelCount = channels,
                bitDepth = bitDepth,
            )
        }

        fun parseWavFormatHeader(bytes: ByteArray): ParsedAudioHeader? {
            if (bytes.size < 36) return null
            if (
                bytes[0] != 'R'.code.toByte() ||
                bytes[1] != 'I'.code.toByte() ||
                bytes[2] != 'F'.code.toByte() ||
                bytes[3] != 'F'.code.toByte() ||
                bytes[8] != 'W'.code.toByte() ||
                bytes[9] != 'A'.code.toByte() ||
                bytes[10] != 'V'.code.toByte() ||
                bytes[11] != 'E'.code.toByte()
            ) {
                return null
            }

            var offset = 12
            while (offset in 12..(bytes.size - 8)) {
                val rawChunkSize = readLeInt32(bytes, offset + 4).toLong() and 0xFFFF_FFFFL
                val isFmt = bytes[offset] == 'f'.code.toByte() &&
                    bytes[offset + 1] == 'm'.code.toByte() &&
                    bytes[offset + 2] == 't'.code.toByte() &&
                    bytes[offset + 3] == ' '.code.toByte()

                if (isFmt && offset <= bytes.size - 24) {
                    val channels = readLeUint16(bytes, offset + 10)
                    val sampleRate = readLeInt32(bytes, offset + 12)
                    val bitDepth = readLeUint16(bytes, offset + 22)
                    return ParsedAudioHeader(
                        sampleRateHz = sampleRate.takeIf { it > 0 },
                        channelCount = channels.takeIf { it > 0 },
                        bitDepth = bitDepth.takeIf { it > 0 },
                    )
                }

                val paddedSize = rawChunkSize + (rawChunkSize and 1L)
                val nextOffset = offset.toLong() + 8L + paddedSize
                if (nextOffset <= offset.toLong() || nextOffset > bytes.size.toLong()) {
                    break
                }
                offset = nextOffset.toInt()
            }
            return null
        }

        private fun readLeUint16(bytes: ByteArray, offset: Int): Int {
            return (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)
        }

        private fun readLeInt32(bytes: ByteArray, offset: Int): Int {
            return (bytes[offset].toInt() and 0xFF) or
                ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
                ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
                ((bytes[offset + 3].toInt() and 0xFF) shl 24)
        }
    }
}
