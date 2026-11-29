package com.fahriadison.astral

import com.fahriadison.astral.core.updater.AppUpdateStatus
import com.fahriadison.astral.core.updater.GitHubAppUpdater
import com.fahriadison.astral.navigation.isDialogEligibleUpdateStatus
import com.fahriadison.astral.navigation.shouldShowAutoUpdatePopup
import com.fahriadison.astral.navigation.shouldShowPersistentUpdateBadge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AstralV085FeaturesTest {

    @Test
    fun updaterAutoPopupRetryIntervalAndPrereleaseSemVerWorkAsExpected() {
        assertEquals(5L * 60L * 1000L, GitHubAppUpdater.nextAutoCheckDelayMs(AppUpdateStatus.ERROR))
        assertEquals(4L * 60L * 60L * 1000L, GitHubAppUpdater.nextAutoCheckDelayMs(AppUpdateStatus.UP_TO_DATE))
        assertEquals(4L * 60L * 60L * 1000L, GitHubAppUpdater.nextAutoCheckDelayMs(AppUpdateStatus.UPDATE_AVAILABLE))

        assertTrue(isDialogEligibleUpdateStatus(AppUpdateStatus.UPDATE_AVAILABLE))
        assertTrue(isDialogEligibleUpdateStatus(AppUpdateStatus.DOWNLOADING))
        assertTrue(isDialogEligibleUpdateStatus(AppUpdateStatus.READY_TO_INSTALL))
        assertTrue(isDialogEligibleUpdateStatus(AppUpdateStatus.NEEDS_INSTALL_PERMISSION))
        assertFalse(isDialogEligibleUpdateStatus(AppUpdateStatus.UP_TO_DATE))
        assertFalse(isDialogEligibleUpdateStatus(AppUpdateStatus.ERROR))

        // Session dismiss ("Nanti") hides for current session only, keeps persistent badge visible.
        assertTrue(
            shouldShowAutoUpdatePopup(
                status = AppUpdateStatus.READY_TO_INSTALL,
                releaseVersion = "0.8.5",
                ignoredVersion = null,
                dismissedInSessionVersion = null,
                reopenRequested = false,
            ),
        )
        assertFalse(
            shouldShowAutoUpdatePopup(
                status = AppUpdateStatus.UPDATE_AVAILABLE,
                releaseVersion = "0.8.5",
                ignoredVersion = null,
                dismissedInSessionVersion = "0.8.5",
                reopenRequested = false,
            ),
        )
        assertTrue(
            shouldShowPersistentUpdateBadge(
                status = AppUpdateStatus.UPDATE_AVAILABLE,
                releaseVersion = "0.8.5",
                ignoredVersion = null,
                dialogVisible = false,
            ),
        )
        // Tapping persistent badge reopens dialog even after "Nanti".
        assertTrue(
            shouldShowAutoUpdatePopup(
                status = AppUpdateStatus.UPDATE_AVAILABLE,
                releaseVersion = "0.8.5",
                ignoredVersion = null,
                dismissedInSessionVersion = "0.8.5",
                reopenRequested = true,
            ),
        )
        // Ignoring explicitly in Settings hides both auto-popup and badge.
        assertFalse(
            shouldShowPersistentUpdateBadge(
                status = AppUpdateStatus.UPDATE_AVAILABLE,
                releaseVersion = "0.8.5",
                ignoredVersion = "0.8.5",
                dialogVisible = false,
            ),
        )

        assertTrue(GitHubAppUpdater.isRemoteVersionNewer("0.8.5-rc.1", "0.8.4"))
        assertTrue(GitHubAppUpdater.isRemoteVersionNewer("0.8.5", "0.8.5-beta.2"))
    }
}
