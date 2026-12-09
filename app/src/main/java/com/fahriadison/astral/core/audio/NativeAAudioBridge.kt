package com.fahriadison.astral.core.audio

import java.nio.ByteBuffer

internal object NativeAAudioBridge {

    const val FORMAT_PCM_I16 = 1
    const val FORMAT_PCM_FLOAT = 2
    const val FORMAT_PCM_I24_PACKED = 3
    const val FORMAT_PCM_I32 = 4

    const val OPEN_EXCLUSIVE = 1
    const val OPEN_SHARED = 2
    const val ERROR_DISCONNECTED = -899

    val isAvailable: Boolean = try {
        System.loadLibrary("astral_aaudio")
        true
    } catch (_: UnsatisfiedLinkError) {
        false
    } catch (_: SecurityException) {
        false
    }

    private var stagingDirectBuffer: ByteBuffer? = null

    fun open(
        deviceId: Int,
        sampleRate: Int,
        channelCount: Int,
        formatCode: Int,
        requireExclusive: Boolean,
    ): Int {
        if (!isAvailable) return -1
        return nativeOpen(deviceId, sampleRate, channelCount, formatCode, requireExclusive)
    }

    fun start(): Int {
        if (!isAvailable) return -1
        return nativeStart()
    }

    fun writeBuffer(buffer: ByteBuffer, timeoutNanos: Long = 16_000_000L): Int {
        if (!isAvailable) return -1
        val remaining = buffer.remaining()
        if (remaining <= 0) return 0

        val direct: ByteBuffer
        val offset: Int
        if (buffer.isDirect) {
            direct = buffer
            offset = buffer.position()
        } else {
            var scratch = stagingDirectBuffer
            if (scratch == null || scratch.capacity() < remaining) {
                scratch = ByteBuffer.allocateDirect(maxOf(remaining, 16384))
                stagingDirectBuffer = scratch
            }
            scratch.clear()
            val savedPos = buffer.position()
            scratch.put(buffer)
            buffer.position(savedPos)
            scratch.flip()
            direct = scratch
            offset = 0
        }

        val written = nativeWriteDirect(direct, offset, remaining, timeoutNanos)
        if (written > 0) {
            buffer.position(buffer.position() + written.coerceAtMost(remaining))
        }
        return written
    }

    fun pause(): Int = if (isAvailable) nativePause() else 0

    fun flush(): Int = if (isAvailable) nativeFlush() else 0

    fun isDrained(): Boolean = if (isAvailable) nativeIsDrained() else true

    fun getPlaybackPositionUs(): Long = if (isAvailable) nativeGetPlaybackPositionUs() else -1L

    fun getBufferSizeBytes(): Int = if (isAvailable) nativeGetBufferSizeBytes() else 0

    fun markDetached() {
        if (isAvailable) nativeMarkDetached()
    }

    fun close() {
        if (isAvailable) nativeClose()
    }

    private external fun nativeOpen(
        deviceId: Int,
        sampleRate: Int,
        channelCount: Int,
        formatCode: Int,
        requireExclusive: Boolean,
    ): Int

    private external fun nativeStart(): Int

    private external fun nativeWriteDirect(
        directBuffer: ByteBuffer,
        offsetBytes: Int,
        sizeBytes: Int,
        timeoutNanos: Long,
    ): Int

    private external fun nativePause(): Int

    private external fun nativeFlush(): Int

    private external fun nativeIsDrained(): Boolean

    private external fun nativeGetPlaybackPositionUs(): Long

    private external fun nativeGetBufferSizeBytes(): Int

    private external fun nativeMarkDetached()

    private external fun nativeClose()
}
