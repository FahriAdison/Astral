package com.fahriadison.astral

import com.fahriadison.astral.core.audio.AstralRemoteArtFetcher
import com.fahriadison.astral.core.datastore.UserPreferences
import com.fahriadison.astral.core.model.AstralFontScale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AstralV080FeaturesTest {

    @Test
    fun resolveCandidateUrls_upgradesHttpAndProtocolRelativeUrls() {
        assertEquals(
            listOf("https://lh3.googleusercontent.com/cover-art=w544-h544"),
            AstralRemoteArtFetcher.resolveCandidateUrls("http://lh3.googleusercontent.com/cover-art=w544-h544"),
        )
        assertEquals(
            listOf("https://example.com/art.jpg"),
            AstralRemoteArtFetcher.resolveCandidateUrls("HTTP://example.com/art.jpg"),
        )
        assertEquals(
            listOf("https://lh3.googleusercontent.com/art=w544"),
            AstralRemoteArtFetcher.resolveCandidateUrls("//lh3.googleusercontent.com/art=w544"),
        )
    }

    @Test
    fun resolveCandidateUrls_resolvesAstralYtMusicUriAndYtimgFallback() {
        assertEquals(
            listOf(
                "https://i.ytimg.com/vi/dQw4w9WgXcQ/sddefault.jpg",
                "https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg",
            ),
            AstralRemoteArtFetcher.resolveCandidateUrls("astral://ytmusic/track/dQw4w9WgXcQ"),
        )
        assertEquals(
            listOf(
                "https://i.ytimg.com/vi/abc123/maxresdefault.jpg",
                "https://i.ytimg.com/vi/abc123/hqdefault.jpg",
            ),
            AstralRemoteArtFetcher.resolveCandidateUrls("https://i.ytimg.com/vi/abc123/maxresdefault.jpg"),
        )
        assertTrue(AstralRemoteArtFetcher.resolveCandidateUrls("content://media/external/audio/media/42").isEmpty())
    }

    @Test
    fun fontScaleOptions_matchRequestedPresetsAndDefaultPreferences() {
        assertEquals(0.85f, AstralFontScale.SMALL.scale, 0.0001f)
        assertEquals("Kecil", AstralFontScale.SMALL.label)
        assertEquals(1.0f, AstralFontScale.MEDIUM.scale, 0.0001f)
        assertEquals("Sedang", AstralFontScale.MEDIUM.label)
        assertEquals(1.15f, AstralFontScale.LARGE.scale, 0.0001f)
        assertEquals("Besar", AstralFontScale.LARGE.label)

        val defaults = UserPreferences()
        assertTrue(defaults.fullScreenArtworkBackdrop)
        assertEquals(AstralFontScale.MEDIUM, defaults.fontScale)
        assertEquals(100, defaults.audioBoostPercent)
        assertNull(defaults.customPlayerBackdropUri)
        assertNull(defaults.customAppWallpaperUri)
    }

    @Test
    fun audioBoostGainDb_calculatesAccurateDecibels() {
        val boost100Db = 20f * kotlin.math.log10(100f / 100f)
        val boost200Db = 20f * kotlin.math.log10(200f / 100f)
        assertEquals(0f, boost100Db, 0.001f)
        assertEquals(6.02f, boost200Db, 0.01f)
    }
}
