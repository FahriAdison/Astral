package com.fahriadison.astral

import com.fahriadison.astral.core.updater.AppUpdateStatus
import com.fahriadison.astral.core.updater.AppUpdaterUiState
import com.fahriadison.astral.core.updater.GitHubReleaseInfo
import com.fahriadison.astral.feature.player.computeLyricCenterScrollDelta
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class AstralV089FeaturesTest {

    @Test
    fun computeLyricCenterScrollDelta_centersActiveItemInsideViewport() {
        // Viewport with 88px top/bottom content padding and 600px total height -> center 212
        assertEquals(
            0f,
            computeLyricCenterScrollDelta(
                viewportStartOffset = -88,
                viewportEndOffset = 512,
                itemOffset = 182,
                itemSize = 60,
            ),
            0.01f,
        )

        // Item below viewport center -> positive delta to scroll downward
        assertEquals(
            118f,
            computeLyricCenterScrollDelta(
                viewportStartOffset = -88,
                viewportEndOffset = 512,
                itemOffset = 300,
                itemSize = 60,
            ),
            0.01f,
        )

        // Item above viewport center -> negative delta to scroll upward
        assertEquals(
            -120f,
            computeLyricCenterScrollDelta(
                viewportStartOffset = -88,
                viewportEndOffset = 512,
                itemOffset = 62,
                itemSize = 60,
            ),
            0.01f,
        )
    }

    @Test
    fun updaterUiState_retainsLatestReleaseMetadataWhenUpToDate() {
        val latest = GitHubReleaseInfo(
            versionName = "0.8.9",
            tagName = "v0.8.9",
            title = "Astral 0.8.9",
            changelog = "## Pembaruan\n- Transisi lirik halus",
            publishedAt = "2026-11-30T00:00:00Z",
            htmlUrl = "https://github.com/FahriAdison/Astral/releases/tag/v0.8.9",
            apkUrl = null,
            apkName = null,
            apkSizeBytes = 0L,
        )
        val upToDateState = AppUpdaterUiState(
            status = AppUpdateStatus.UP_TO_DATE,
            release = latest,
        )
        assertNotNull(upToDateState.release)
        assertEquals("0.8.9", upToDateState.release?.versionName)
    }
}
