package com.fahriadison.astral

import android.media.AudioFormat
import android.media.AudioMixerAttributes
import androidx.media3.common.C
import com.fahriadison.astral.core.audio.AudioTagEditor
import com.fahriadison.astral.core.audio.BitPerfectRoutingSink
import com.fahriadison.astral.core.audio.NativeAAudioBridge
import com.fahriadison.astral.core.audio.PlaybackManager
import com.fahriadison.astral.core.model.AudioContainerFormat
import com.fahriadison.astral.core.model.EditableAudioTags
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class AstralV098FeaturesTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun oggRewrite_rejectsTwoPacketCommentPageContainingSetupHeaderWithoutCorruptingSource() {
        val idHeader = "\u0001vorbis".toByteArray(Charsets.ISO_8859_1) + ByteArray(23)
        val commentPacket = buildVorbisCommentPacket(vendor = "AstralTest", entry = "TITLE=Original")
        val setupPacket = "\u0005vorbis".toByteArray(Charsets.ISO_8859_1) + ByteArray(48) { 0x42 }
        val audioPacket = ByteArray(64) { 0x11 }

        val oggBytes = ByteArrayOutputStream().apply {
            write(AudioTagEditor.buildOggPageBytesForTest(listOf(idHeader), serial = 77, seqNo = 0, headerType = 0x02))
            // Two packets (\x03vorbis comment + \x05vorbis setup codebook) sharing the same Ogg page:
            write(AudioTagEditor.buildOggPageBytesForTest(listOf(commentPacket, setupPacket), serial = 77, seqNo = 1))
            write(AudioTagEditor.buildOggPageBytesForTest(listOf(audioPacket), serial = 77, seqNo = 2, granulePos = 1024L))
        }.toByteArray()

        val srcFile = File(tempFolder.root, "two_packet.ogg").apply { writeBytes(oggBytes) }
        val destFile = File(tempFolder.root, "two_packet_out.ogg")

        val rewritten = AudioTagEditor.rewriteOggStream(
            input = srcFile.inputStream(),
            dest = destFile,
            tags = sampleOggTags("Updated Title"),
            isOpus = false,
        )

        assertFalse(rewritten)
        assertArrayEquals(oggBytes, srcFile.readBytes())

        // Separate single-packet comment page + dedicated setup page succeeds and keeps setup packet intact.
        val validSplitBytes = ByteArrayOutputStream().apply {
            write(AudioTagEditor.buildOggPageBytesForTest(listOf(idHeader), serial = 88, seqNo = 0, headerType = 0x02))
            write(AudioTagEditor.buildOggPageBytesForTest(listOf(commentPacket), serial = 88, seqNo = 1))
            write(AudioTagEditor.buildOggPageBytesForTest(listOf(setupPacket), serial = 88, seqNo = 2))
            write(AudioTagEditor.buildOggPageBytesForTest(listOf(audioPacket), serial = 88, seqNo = 3, granulePos = 1024L))
        }.toByteArray()
        val validSrc = File(tempFolder.root, "split.ogg").apply { writeBytes(validSplitBytes) }
        val validDest = File(tempFolder.root, "split_out.ogg")

        assertTrue(
            AudioTagEditor.rewriteOggStream(
                input = validSrc.inputStream(),
                dest = validDest,
                tags = sampleOggTags("Updated Title"),
                isOpus = false,
            ),
        )
        val outText = String(validDest.readBytes(), Charsets.ISO_8859_1)
        assertTrue(outText.contains("\u0005vorbis"))
        assertTrue(outText.contains("TITLE=Updated Title"))
    }

    @Test
    fun oggLacingAndMp4Limit_preventsSegmentOverflowAndCapsHeapAt48Mb() {
        assertEquals(48L * 1024L * 1024L, AudioTagEditor.MAX_IN_MEMORY_MP4_BYTES)
        assertEquals(254 * 255, AudioTagEditor.MAX_OGG_PAGE_PAYLOAD)

        val maxChunkLacing = AudioTagEditor.encodeOggPageLacing(
            chunkLen = AudioTagEditor.MAX_OGG_PAGE_PAYLOAD,
            isLastChunk = true,
        )
        assertEquals(255, maxChunkLacing.size)
        assertEquals(0, maxChunkLacing.last().toInt() and 0xFF)
    }

    @Test
    fun pcmFloatConversion_handlesNanAndInfinityWithoutCrashing() {
        val src = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN).apply {
            putFloat(Float.NaN)
            putFloat(Float.POSITIVE_INFINITY)
            putFloat(Float.NEGATIVE_INFINITY)
            putFloat(0.5f)
            flip()
        }
        val dest = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)

        BitPerfectRoutingSink.convertPcmSamplesToNativeTarget(
            source = src,
            inputPcmEncoding = C.ENCODING_PCM_FLOAT,
            targetFormatCode = NativeAAudioBridge.FORMAT_PCM_I16,
            dest = dest,
        )
        dest.flip()
        // All non-finite samples (NaN, ±Inf) map to 0 by the isFinite guard.
        assertEquals(0, dest.short.toInt())
        assertEquals(0, dest.short.toInt())
        assertEquals(0, dest.short.toInt())
        assertEquals(16384, dest.short.toInt())
    }

    @Test
    fun api34MixerAttributes_validateEncodingAsWellAsSampleRate() {
        assertFalse(
            BitPerfectRoutingSink.matchesApi34BitPerfectMixerAttributes(
                mixerBehavior = AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT,
                attrSampleRate = 96_000,
                attrEncoding = AudioFormat.ENCODING_PCM_24BIT_PACKED,
                targetSampleRate = 96_000,
                targetPlatformEncoding = AudioFormat.ENCODING_PCM_FLOAT,
            ),
        )
        assertTrue(
            BitPerfectRoutingSink.matchesApi34BitPerfectMixerAttributes(
                mixerBehavior = AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT,
                attrSampleRate = 96_000,
                attrEncoding = AudioFormat.ENCODING_PCM_FLOAT,
                targetSampleRate = 96_000,
                targetPlatformEncoding = AudioFormat.ENCODING_PCM_FLOAT,
            ),
        )
    }

    @Test
    fun incrementalQueueInsert_comparesPreInsertCountAndClampsToSnapshotSize() {
        // Play next insertion at index 1 (mc had 3 items, snapshot now has 5).
        assertEquals(
            1..2,
            PlaybackManager.computeIncrementalInsertRange(
                mcMediaItemCount = 3,
                snapshotSize = 5,
                insertedAt = 1,
                insertedCount = 2,
            ),
        )
        // Append at tail (addToQueue / autoplay): insertAt == preInsert count (3), post-insert end = 5.
        assertEquals(
            3..4,
            PlaybackManager.computeIncrementalInsertRange(
                mcMediaItemCount = 3,
                snapshotSize = 5,
                insertedAt = 3,
                insertedCount = 2,
            ),
        )
        // Actual timeline drift: mc has 2 items while pre-insert expects 3 -> returns null (triggers syncAroundActiveItem).
        assertNull(
            PlaybackManager.computeIncrementalInsertRange(
                mcMediaItemCount = 2,
                snapshotSize = 5,
                insertedAt = 1,
                insertedCount = 2,
            ),
        )
    }

    private fun buildVorbisCommentPacket(vendor: String, entry: String): ByteArray {
        fun u32le(v: Int): ByteArray = byteArrayOf(
            (v and 0xFF).toByte(),
            ((v ushr 8) and 0xFF).toByte(),
            ((v ushr 16) and 0xFF).toByte(),
            ((v ushr 24) and 0xFF).toByte(),
        )
        val vendorBytes = vendor.toByteArray(Charsets.UTF_8)
        val entryBytes = entry.toByteArray(Charsets.UTF_8)
        return ByteArrayOutputStream().apply {
            write("\u0003vorbis".toByteArray(Charsets.ISO_8859_1))
            write(u32le(vendorBytes.size))
            write(vendorBytes)
            write(u32le(1))
            write(u32le(entryBytes.size))
            write(entryBytes)
            write(0x01)
        }.toByteArray()
    }

    private fun sampleOggTags(title: String): EditableAudioTags = EditableAudioTags(
        trackId = "t1",
        uri = "content://media/external/audio/media/1",
        title = title,
        artist = "Artist",
        album = "Album",
        genre = "Rock",
        year = "2026",
        codecLabel = "Vorbis",
        containerFormat = AudioContainerFormat.OGG_VORBIS,
        isWritableFormat = true,
    )
}
