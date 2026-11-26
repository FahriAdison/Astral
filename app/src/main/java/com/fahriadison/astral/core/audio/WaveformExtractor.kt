package com.fahriadison.astral.core.audio

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.util.LruCache
import com.fahriadison.astral.core.model.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.pow

/**
 * Extracts normalized audio amplitude waveforms using Android MediaExtractor/MediaCodec
 * and caches them as raw little-endian Float32 binary files on disk.
 */
class WaveformExtractor(
    private val context: Context,
) {
    private val cacheDir = File(context.cacheDir, "waveforms")
    private val memoryCache = LruCache<String, FloatArray>(32)
    private val keyLocks = ConcurrentHashMap<String, Mutex>()
    private val decoderGate = Semaphore(permits = 1)

    suspend fun getOrExtract(track: Track): FloatArray = withContext(Dispatchers.IO) {
        val key = cacheKeyFor(track)
        memoryCache.get(key)?.let { return@withContext it }

        val keyMutex = keyLocks.getOrPut(key) { Mutex() }
        keyMutex.withLock {
            memoryCache.get(key)?.let { return@withContext it }

            readFromDiskCache(key)?.let { cached ->
                memoryCache.put(key, cached)
                return@withContext cached
            }

            val extracted = decoderGate.withPermit {
                coroutineContext.ensureActive()
                decodeWaveform(track)
            }

            if (extracted.isNotEmpty()) {
                memoryCache.put(key, extracted)
                writeToDiskCache(key, extracted)
            }
            extracted
        }
    }

    private fun readFromDiskCache(key: String): FloatArray? {
        val file = File(cacheDir, "$key.wavef")
        if (!file.isFile || file.length() !in 4L..MAX_CACHE_FILE_BYTES || file.length() % 4L != 0L) {
            return null
        }
        return runCatching {
            val bytes = file.readBytes()
            decodeFloat32Le(bytes).takeIf { it.isNotEmpty() }
        }.getOrNull()
    }

    private fun writeToDiskCache(key: String, amplitudes: FloatArray) {
        runCatching {
            if (!cacheDir.exists()) {
                cacheDir.mkdirs()
            }
            val tempFile = File(cacheDir, "$key.wavef.tmp")
            val targetFile = File(cacheDir, "$key.wavef")
            tempFile.writeBytes(encodeFloat32Le(amplitudes))
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }
        }
    }

    private suspend fun decodeWaveform(track: Track): FloatArray {
        val uri = runCatching { Uri.parse(track.uri) }.getOrNull() ?: return FloatArray(0)
        val afd = runCatching { context.contentResolver.openAssetFileDescriptor(uri, "r") }.getOrNull()
            ?: return FloatArray(0)

        val extractor = MediaExtractor()
        var codec: MediaCodec? = null

        return try {
            extractor.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
            var audioTrackIndex = -1
            var inputFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME)
                if (mime?.startsWith("audio/") == true) {
                    audioTrackIndex = i
                    inputFormat = fmt
                    break
                }
            }
            if (audioTrackIndex < 0 || inputFormat == null) {
                return FloatArray(0)
            }

            val mime = inputFormat.getString(MediaFormat.KEY_MIME) ?: return FloatArray(0)
            val formatDurationUs = if (inputFormat.containsKey(MediaFormat.KEY_DURATION)) {
                runCatching { inputFormat.getLong(MediaFormat.KEY_DURATION) }.getOrDefault(0L)
            } else {
                0L
            }
            val durationUs = formatDurationUs.takeIf { it > 0L } ?: (track.durationMs * 1000L)
            if (durationUs <= 0L) {
                return FloatArray(0)
            }

            extractor.selectTrack(audioTrackIndex)
            if (mime == MediaFormat.MIMETYPE_AUDIO_RAW) {
                val pcmEncoding = if (inputFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                    inputFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
                } else {
                    AudioFormat.ENCODING_PCM_16BIT
                }
                val rawPeaks = decodeRawPcmBuckets(extractor, durationUs, pcmEncoding)
                return normalizeAmplitudes(rawPeaks)
            }

            codec = MediaCodec.createDecoderByType(mime).apply {
                configure(inputFormat, null, null, 0)
                start()
            }

            val rawPeaks = if (durationUs > SPARSE_THRESHOLD_US) {
                decodeSparseBuckets(extractor, codec, durationUs)
            } else {
                decodeLinearBuckets(extractor, codec, durationUs)
            }

            normalizeAmplitudes(rawPeaks)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            FloatArray(0)
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
            runCatching { afd.close() }
        }
    }

    private suspend fun decodeRawPcmBuckets(
        extractor: MediaExtractor,
        durationUs: Long,
        pcmEncoding: Int,
    ): FloatArray {
        val peaks = FloatArray(TARGET_SAMPLES)
        val buffer = ByteBuffer.allocateDirect(64 * 1024)
        if (durationUs > SPARSE_THRESHOLD_US) {
            for (bucket in 0 until TARGET_SAMPLES) {
                coroutineContext.ensureActive()
                val seekUs = ((bucket.toDouble() / TARGET_SAMPLES) * durationUs).toLong()
                extractor.seekTo(seekUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                buffer.clear()
                val read = extractor.readSampleData(buffer, 0)
                if (read > 0) {
                    peaks[bucket] = measureBufferPeak(buffer, 0, read, pcmEncoding)
                }
            }
            return peaks
        }

        while (true) {
            coroutineContext.ensureActive()
            buffer.clear()
            val read = extractor.readSampleData(buffer, 0)
            if (read <= 0) break
            val sampleTimeUs = extractor.sampleTime.coerceAtLeast(0L)
            val bucket = ((sampleTimeUs.toDouble() / durationUs) * TARGET_SAMPLES)
                .toInt()
                .coerceIn(0, TARGET_SAMPLES - 1)
            val peak = measureBufferPeak(buffer, 0, read, pcmEncoding)
            if (peak > peaks[bucket]) {
                peaks[bucket] = peak
            }
            if (!extractor.advance()) break
        }
        return peaks
    }

    private suspend fun decodeLinearBuckets(
        extractor: MediaExtractor,
        codec: MediaCodec,
        durationUs: Long,
    ): FloatArray {
        val peaks = FloatArray(TARGET_SAMPLES)
        val bufferInfo = MediaCodec.BufferInfo()
        var pcmEncoding = AudioFormat.ENCODING_PCM_16BIT
        var inputDone = false
        var outputDone = false
        var iterations = 0

        while (!outputDone && iterations < MAX_LINEAR_ITERATIONS) {
            coroutineContext.ensureActive()
            iterations++

            if (!inputDone) {
                val inputIndex = codec.dequeueInputBuffer(CODEC_TIMEOUT_US)
                if (inputIndex >= 0) {
                    val inputBuffer = codec.getInputBuffer(inputIndex)
                    if (inputBuffer != null) {
                        val sampleSize = extractor.readSampleData(inputBuffer, 0)
                        if (sampleSize < 0) {
                            codec.queueInputBuffer(
                                inputIndex,
                                0,
                                0,
                                0L,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                            )
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(
                                inputIndex,
                                0,
                                sampleSize,
                                extractor.sampleTime.coerceAtLeast(0L),
                                0,
                            )
                            extractor.advance()
                        }
                    }
                }
            }

            val outputIndex = codec.dequeueOutputBuffer(bufferInfo, CODEC_TIMEOUT_US)
            when {
                outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    val outFmt = codec.outputFormat
                    if (outFmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                        pcmEncoding = outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
                    }
                }
                outputIndex >= 0 -> {
                    val outBuffer = codec.getOutputBuffer(outputIndex)
                    if (outBuffer != null && bufferInfo.size > 0) {
                        val bucket = ((bufferInfo.presentationTimeUs.toDouble() / durationUs) * TARGET_SAMPLES)
                            .toInt()
                            .coerceIn(0, TARGET_SAMPLES - 1)
                        val chunkPeak = measureBufferPeak(outBuffer, bufferInfo.offset, bufferInfo.size, pcmEncoding)
                        if (chunkPeak > peaks[bucket]) {
                            peaks[bucket] = chunkPeak
                        }
                    }
                    codec.releaseOutputBuffer(outputIndex, false)
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        outputDone = true
                    }
                }
            }
        }
        return peaks
    }

    private suspend fun decodeSparseBuckets(
        extractor: MediaExtractor,
        codec: MediaCodec,
        durationUs: Long,
    ): FloatArray {
        val peaks = FloatArray(TARGET_SAMPLES)
        val bufferInfo = MediaCodec.BufferInfo()
        var pcmEncoding = AudioFormat.ENCODING_PCM_16BIT

        for (bucket in 0 until TARGET_SAMPLES) {
            coroutineContext.ensureActive()
            val seekTimeUs = ((bucket.toDouble() / TARGET_SAMPLES) * durationUs).toLong()
            extractor.seekTo(seekTimeUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            codec.flush()

            var framesDecoded = 0
            var attempts = 0
            var inputEos = false

            while (framesDecoded < 2 && attempts < 48) {
                attempts++
                if (!inputEos) {
                    val inIdx = codec.dequeueInputBuffer(CODEC_TIMEOUT_US)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            val size = extractor.readSampleData(inBuf, 0)
                            if (size < 0) {
                                codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputEos = true
                            } else {
                                codec.queueInputBuffer(inIdx, 0, size, extractor.sampleTime.coerceAtLeast(0L), 0)
                                extractor.advance()
                            }
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(bufferInfo, CODEC_TIMEOUT_US)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFmt = codec.outputFormat
                        if (outFmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                            pcmEncoding = outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        }
                    }
                    outIdx >= 0 -> {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && bufferInfo.size > 0) {
                            val peak = measureBufferPeak(outBuf, bufferInfo.offset, bufferInfo.size, pcmEncoding)
                            if (peak > peaks[bucket]) {
                                peaks[bucket] = peak
                            }
                            framesDecoded++
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            break
                        }
                    }
                }
            }
        }
        return peaks
    }

    private fun measureBufferPeak(
        buffer: ByteBuffer,
        offset: Int,
        size: Int,
        pcmEncoding: Int,
    ): Float {
        val dup = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        dup.clear()
        val safeOffset = offset.coerceIn(0, dup.capacity())
        val limit = (safeOffset + size.coerceAtLeast(0)).coerceAtMost(dup.capacity())
        dup.limit(limit)
        dup.position(safeOffset)

        var maxAmp = 0f
        when (pcmEncoding) {
            AudioFormat.ENCODING_PCM_FLOAT -> {
                while (dup.remaining() >= 4) {
                    val amp = abs(dup.float)
                    if (amp.isFinite() && amp > maxAmp) maxAmp = amp
                }
            }
            AudioFormat.ENCODING_PCM_8BIT -> {
                while (dup.remaining() >= 1) {
                    val sample = (dup.get().toInt() and 0xFF) - 128
                    val amp = abs(sample) / 128f
                    if (amp > maxAmp) maxAmp = amp
                }
            }
            PCM_24BIT_PACKED -> {
                while (dup.remaining() >= 3) {
                    val b0 = dup.get().toInt() and 0xFF
                    val b1 = dup.get().toInt() and 0xFF
                    val b2 = dup.get().toInt()
                    val sample = (b2 shl 16) or (b1 shl 8) or b0
                    val amp = abs(sample) / 8388608f
                    if (amp > maxAmp) maxAmp = amp
                }
            }
            PCM_32BIT -> {
                while (dup.remaining() >= 4) {
                    val amp = abs(dup.int.toFloat()) / 2147483648f
                    if (amp > maxAmp) maxAmp = amp
                }
            }
            else -> {
                while (dup.remaining() >= 2) {
                    val sample = dup.short.toInt()
                    val amp = abs(sample) / 32768f
                    if (amp > maxAmp) maxAmp = amp
                }
            }
        }
        return if (maxAmp.isFinite()) maxAmp.coerceIn(0f, 1f) else 0f
    }

    companion object {
        const val TARGET_SAMPLES = 256
        private const val MAX_CACHE_FILE_BYTES = TARGET_SAMPLES * 4L * 4L
        private const val PCM_24BIT_PACKED = 21
        private const val PCM_32BIT = 22
        private const val SPARSE_THRESHOLD_US = 90_000_000L
        private const val CODEC_TIMEOUT_US = 5_000L
        private const val MAX_LINEAR_ITERATIONS = 40_000

        fun cacheKeyFor(track: Track): String {
            val raw = "${track.id}_${track.dateModifiedSec}_${track.sizeBytes}"
            val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray())
            return digest.take(12).joinToString("") { byte ->
                "%02x".format(byte)
            }
        }

        fun encodeFloat32Le(amplitudes: FloatArray): ByteArray {
            val buffer = ByteBuffer.allocate(amplitudes.size * 4).order(ByteOrder.LITTLE_ENDIAN)
            for (value in amplitudes) {
                buffer.putFloat(if (value.isFinite()) value.coerceIn(0f, 1f) else 0f)
            }
            return buffer.array()
        }

        fun decodeFloat32Le(bytes: ByteArray): FloatArray {
            if (bytes.isEmpty() || bytes.size % 4 != 0) return FloatArray(0)
            val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val count = bytes.size / 4
            return FloatArray(count) {
                val v = buffer.float
                if (v.isFinite()) v.coerceIn(0f, 1f) else 0f
            }
        }

        fun normalizeAmplitudes(peaks: FloatArray): FloatArray {
            if (peaks.isEmpty()) return FloatArray(0)
            var maxPeak = 0f
            for (p in peaks) {
                if (p.isFinite() && p > maxPeak) maxPeak = p
            }
            if (maxPeak <= 0.0001f) {
                return FloatArray(peaks.size) { 0.08f }
            }
            return FloatArray(peaks.size) { i ->
                val scaled = (peaks[i] / maxPeak).coerceIn(0f, 1f)
                scaled.pow(0.75f).coerceIn(0.05f, 1f)
            }
        }
    }
}
