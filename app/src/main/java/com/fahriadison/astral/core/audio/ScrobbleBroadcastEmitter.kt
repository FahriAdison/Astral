package com.fahriadison.astral.core.audio

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import com.fahriadison.astral.core.model.Track

data class ScrobblePayload(
    val action: String,
    val id: String,
    val artist: String,
    val album: String,
    val track: String,
    val durationMs: Long,
    val positionMs: Long,
    val playing: Boolean,
    val packageName: String,
)

/**
 * Emits standard Android / Last.fm / Pano Scrobbler broadcasts (`com.android.music.metachanged`
 * and `com.android.music.playstatechanged`) only when enabled by the user.
 */
class ScrobbleBroadcastEmitter(
    private val elapsedRealtimeProvider: () -> Long = { SystemClock.elapsedRealtime() },
    private val minIntervalMs: Long = 150L,
) {
    private var lastTrackId: String? = null
    private var lastIsPlaying: Boolean? = null
    private var lastEmitElapsedMs: Long = 0L

    fun onPlaybackChanged(
        context: Context,
        enabled: Boolean,
        track: Track?,
        isPlaying: Boolean,
        positionMs: Long,
    ) {
        if (!enabled || track == null) {
            if (!enabled) reset()
            return
        }
        val trackChanged = track.id != lastTrackId
        val playStateChanged = isPlaying != lastIsPlaying
        if (!trackChanged && !playStateChanged) return

        val now = elapsedRealtimeProvider()
        if (trackChanged && lastTrackId != null && (now - lastEmitElapsedMs) < minIntervalMs) {
            // Still update state so next settle emits accurately, or emit playstate only when settled.
            lastTrackId = track.id
            lastIsPlaying = isPlaying
            lastEmitElapsedMs = now
            val metaPayload = buildPayload(
                action = ACTION_META_CHANGED,
                track = track,
                isPlaying = isPlaying,
                positionMs = positionMs,
                packageName = context.packageName,
            )
            sendSafely(context, metaPayload)
            return
        }

        lastTrackId = track.id
        lastIsPlaying = isPlaying
        lastEmitElapsedMs = now

        if (trackChanged) {
            sendSafely(
                context,
                buildPayload(
                    action = ACTION_META_CHANGED,
                    track = track,
                    isPlaying = isPlaying,
                    positionMs = positionMs,
                    packageName = context.packageName,
                ),
            )
        }
        if (playStateChanged || trackChanged) {
            sendSafely(
                context,
                buildPayload(
                    action = ACTION_PLAYSTATE_CHANGED,
                    track = track,
                    isPlaying = isPlaying,
                    positionMs = positionMs,
                    packageName = context.packageName,
                ),
            )
        }
    }

    fun reset() {
        lastTrackId = null
        lastIsPlaying = null
        lastEmitElapsedMs = 0L
    }

    private fun sendSafely(context: Context, payload: ScrobblePayload) {
        runCatching {
            val intent = Intent(payload.action).apply {
                putExtra("id", payload.id)
                putExtra("artist", payload.artist)
                putExtra("album", payload.album)
                putExtra("track", payload.track)
                putExtra("duration", payload.durationMs)
                putExtra("position", payload.positionMs)
                putExtra("playing", payload.playing)
                putExtra("package", payload.packageName)
            }
            context.sendBroadcast(intent)
        }
    }

    companion object {
        const val ACTION_META_CHANGED = "com.android.music.metachanged"
        const val ACTION_PLAYSTATE_CHANGED = "com.android.music.playstatechanged"

        fun buildPayload(
            action: String,
            track: Track,
            isPlaying: Boolean,
            positionMs: Long,
            packageName: String,
        ): ScrobblePayload {
            return ScrobblePayload(
                action = action,
                id = track.id,
                artist = track.artist.ifBlank { "Unknown Artist" },
                album = track.album.ifBlank { "Unknown Album" },
                track = track.title.ifBlank { "Unknown Track" },
                durationMs = track.durationMs.coerceAtLeast(0L),
                positionMs = positionMs.coerceAtLeast(0L),
                playing = isPlaying,
                packageName = packageName,
            )
        }
    }
}
