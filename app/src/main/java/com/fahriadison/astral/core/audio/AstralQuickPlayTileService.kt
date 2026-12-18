package com.fahriadison.astral.core.audio

import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import com.fahriadison.astral.AstralApp

/**
 * Lightweight Quick Settings Tile for toggling playback or cold-starting the last Astral session.
 */
@RequiresApi(Build.VERSION_CODES.N)
class AstralQuickPlayTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        val tile = qsTile ?: return
        val container = runCatching { (application as? AstralApp)?.container }.getOrNull()
        val state = container?.playbackManager?.playbackState?.value
        val isPlaying = AstralPlaybackService.isServiceRunning && (state?.isPlaying == true)
        val currentTitle = state?.currentTrack?.title?.takeIf { it.isNotBlank() }

        tile.state = if (isPlaying) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "Astral"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = when {
                isPlaying && currentTitle != null -> currentTitle
                currentTitle != null -> "Jeda · $currentTitle"
                else -> "Putar / Jeda"
            }
        }
        runCatching { tile.updateTile() }
    }

    override fun onClick() {
        super.onClick()
        if (AstralPlaybackService.isServiceRunning) {
            val toggleIntent = Intent(this, AstralPlaybackService::class.java).apply {
                action = AstralPlaybackService.ACTION_TOGGLE_PLAYBACK
            }
            runCatching { startService(toggleIntent) }
        } else {
            val resumeIntent = Intent(this, AstralPlaybackService::class.java).apply {
                action = AstralPlaybackService.ACTION_RESUME_LAST_SESSION
            }
            runCatching { ContextCompat.startForegroundService(this, resumeIntent) }
        }
    }
}
