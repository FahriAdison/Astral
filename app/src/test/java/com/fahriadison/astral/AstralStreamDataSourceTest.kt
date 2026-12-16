package com.fahriadison.astral

import android.net.Uri
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import com.fahriadison.astral.core.audio.AstralPlaybackService
import com.fahriadison.astral.core.model.YtResolvedStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class AstralStreamDataSourceTest {

    @Test
    fun closeCancelsInFlightStreamResolutionAndAbortsOpenImmediately() {
        val resolveStarted = CountDownLatch(1)
        val resolveCancelled = AtomicBoolean(false)
        val baseClosed = AtomicBoolean(false)
        val fakeBase = FakeDataSource(onClose = { baseClosed.set(true) })

        val dataSource = AstralPlaybackService.AstralStreamDataSource(
            baseDataSource = fakeBase,
            isYtMusicEnabled = { true },
            peekCachedStream = { null },
            resolveStream = { _, _, _ ->
                resolveStarted.countDown()
                try {
                    delay(10_000L)
                    null
                } catch (e: CancellationException) {
                    resolveCancelled.set(true)
                    throw e
                }
            },
            invalidateSessionAndCache = {},
        )

        val failureRef = AtomicReference<Throwable?>(null)
        val finished = CountDownLatch(1)
        val startedAtMs = System.currentTimeMillis()
        val worker = Thread {
            try {
                dataSource.openYouTubeMusicForTest("test-video-id")
            } catch (t: Throwable) {
                failureRef.set(t)
            } finally {
                finished.countDown()
            }
        }.apply { start() }

        assertTrue("Resolution should start", resolveStarted.await(2, TimeUnit.SECONDS))
        dataSource.close()
        assertTrue("open() should abort promptly after close()", finished.await(2, TimeUnit.SECONDS))
        worker.join(1_000L)

        val elapsedMs = System.currentTimeMillis() - startedAtMs
        assertTrue("Expected fast cancellation (< 2000ms), took ${elapsedMs}ms", elapsedMs < 2_000L)
        assertTrue(failureRef.get() is IOException)
        assertTrue(resolveCancelled.get())
        assertTrue(baseClosed.get())
    }

    @Test
    fun closeStopsFallbackLoopImmediatelyWithoutRetrying() {
        val resolveAttempts = AtomicInteger(0)
        val fakeBase = FakeDataSource()
        val cachedStream = YtResolvedStream(
            url = "https://example.com/audio.webm",
            headers = emptyMap(),
            codec = "opus",
            bitrateKbps = 128,
            sampleRateHz = 48_000,
            channelCount = 2,
            mimeType = "audio/webm",
            clientProfile = "WEB_REMIX",
        )

        val dataSource = AstralPlaybackService.AstralStreamDataSource(
            baseDataSource = fakeBase,
            isYtMusicEnabled = { true },
            peekCachedStream = { cachedStream },
            resolveStream = { _, _, _ ->
                resolveAttempts.incrementAndGet()
                null
            },
            invalidateSessionAndCache = {},
        )

        var thrown: Throwable? = null
        try {
            dataSource.openYouTubeMusicForTest("test-video-id") {
                dataSource.close()
                throw IOException("Simulated abort during open")
            }
        } catch (t: Throwable) {
            thrown = t
        }

        assertTrue(thrown is IOException)
        assertEquals(0, resolveAttempts.get())
    }

    private class FakeDataSource(
        private val onClose: () -> Unit = {},
    ) : DataSource {
        override fun addTransferListener(transferListener: TransferListener) = Unit
        override fun open(dataSpec: DataSpec): Long = 0L
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int = -1
        override fun getUri(): Uri? = null
        override fun getResponseHeaders(): Map<String, List<String>> = emptyMap()
        override fun close() {
            onClose()
        }
    }
}
