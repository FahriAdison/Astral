package com.fahriadison.astral

import com.fahriadison.astral.core.audio.AutoEqParser
import com.fahriadison.astral.core.model.ArtistSortOrder
import com.fahriadison.astral.core.model.EqConstants
import com.fahriadison.astral.core.model.Track
import com.fahriadison.astral.core.source.ArtistSplitter
import com.fahriadison.astral.core.source.LibraryGrouping
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Sprint2FeaturesTest {

    @Test
    fun artistSplitter_splitsCollaborationsAndProtectsCompoundBands() {
        assertEquals(
            listOf("Daft Punk", "Julian Casablancas"),
            ArtistSplitter.split("Daft Punk feat. Julian Casablancas"),
        )
        assertEquals(
            listOf("Fred again..", "Skrillex", "Four Tet"),
            ArtistSplitter.split("Fred again.., Skrillex & Four Tet"),
        )
        assertEquals(
            listOf("Artist A", "Artist B", "Artist C"),
            ArtistSplitter.split("Artist A; Artist B (ft. Artist C)"),
        )
        // Protected compound artist names must stay intact
        assertEquals(listOf("AC/DC"), ArtistSplitter.split("AC/DC"))
        assertEquals(listOf("Simon & Garfunkel"), ArtistSplitter.split("Simon & Garfunkel"))
        assertEquals(listOf("Earth, Wind & Fire"), ArtistSplitter.split("Earth, Wind & Fire"))
        assertEquals(listOf("Tyler, The Creator"), ArtistSplitter.split("Tyler, The Creator"))
        assertEquals(listOf("Maliq & D'Essentials"), ArtistSplitter.split("Maliq & D'Essentials"))
        // Disabled mode keeps original tag
        assertEquals(
            listOf("Daft Punk feat. Pharrell Williams"),
            ArtistSplitter.split("Daft Punk feat. Pharrell Williams", enabled = false),
        )
    }

    @Test
    fun libraryGrouping_groupArtists_supportsMultiArtistSplitting() {
        val tracks = listOf(
            sampleTrack("1", title = "Instant Crush", artist = "Daft Punk feat. Julian Casablancas"),
            sampleTrack("2", title = "Get Lucky", artist = "Daft Punk, Pharrell Williams"),
            sampleTrack("3", title = "Back in Black", artist = "AC/DC"),
        )
        val splitGroups = LibraryGrouping.groupArtists(tracks, ArtistSortOrder.NAME_ASC, splitMultiArtists = true)
        val names = splitGroups.map { it.name }
        assertTrue("Daft Punk" in names)
        assertTrue("Julian Casablancas" in names)
        assertTrue("Pharrell Williams" in names)
        assertTrue("AC/DC" in names)
        assertEquals(2, splitGroups.first { it.name == "Daft Punk" }.tracks.size)
        assertEquals(1, splitGroups.first { it.name == "Julian Casablancas" }.tracks.size)

        val unsplitGroups = LibraryGrouping.groupArtists(tracks, ArtistSortOrder.NAME_ASC, splitMultiArtists = false)
        assertEquals(3, unsplitGroups.size)
    }

    @Test
    fun autoEqParser_parsesWaveletGraphicEqAndMapsTo10BandsWithSafePreamp() {
        val waveletTxt = "GraphicEQ: 20 4.0; 31 4.0; 62 3.0; 125 1.0; 250 0.0; 500 -1.0; 1000 0.0; 2000 1.5; 4000 2.0; 8000 -2.0; 16000 -1.0; 20000 -1.0"
        val result = AutoEqParser.parse(waveletTxt, fallbackName = "Sony_WH-1000XM4.txt").getOrThrow()

        assertEquals("Sony WH-1000XM4", result.presetName)
        assertEquals("GraphicEQ", result.sourceFormat)
        assertEquals(EqConstants.BAND_COUNT, result.config.bandGainsDb.size)
        assertEquals(4.0f, result.config.bandGainsDb[0], 0.01f) // 31 Hz
        assertEquals(3.0f, result.config.bandGainsDb[1], 0.01f) // 62 Hz
        assertEquals(-2.0f, result.config.bandGainsDb[8], 0.01f) // 8 kHz
        // Safe negative headroom preamp prevents clipping (+4 dB peak -> -4.0 dB preamp)
        assertEquals(-4.0f, result.config.preampDb, 0.01f)
    }

    @Test
    fun autoEqParser_parsesParametricEqFiltersAndPreamp() {
        val parametricTxt = """
            Preamp: -5.5 dB
            Filter 1: ON PK Fc 62 Hz Gain 4.0 dB Q 1.0
            Filter 2: ON PK Fc 4000 Hz Gain -3.0 dB Q 1.41
            Filter 3: OFF PK Fc 1000 Hz Gain 10.0 dB Q 1.0
        """.trimIndent()
        val result = AutoEqParser.parse(parametricTxt, fallbackName = "Moondrop_Aria").getOrThrow()

        assertEquals("ParametricEQ", result.sourceFormat)
        assertEquals(2, result.filterCount)
        assertEquals(-5.5f, result.config.preampDb, 0.01f)
        assertEquals(EqConstants.BAND_COUNT, result.config.bandGainsDb.size)
        // 62 Hz band boosted around +4 dB
        assertTrue(result.config.bandGainsDb[1] >= 3.0f)
        // 4 kHz band attenuated around -3 dB
        assertTrue(result.config.bandGainsDb[7] <= -2.0f)
        // OFF filter at 1 kHz must be ignored
        assertTrue(result.config.bandGainsDb[5] in -1.0f..1.0f)
    }

    @Test
    fun autoEqParser_rejectsInvalidFormat() {
        val res = AutoEqParser.parse("not a valid eq file", fallbackName = "bad")
        assertTrue(res.isFailure)
    }

    private fun sampleTrack(
        id: String,
        title: String,
        artist: String,
    ): Track = Track(
        id = id,
        sourceId = "local:mediastore",
        uri = "content://media/external/audio/media/$id",
        title = title,
        artist = artist,
        album = "Album $id",
        albumId = "alb_$id",
        durationMs = 200_000L,
        folderPath = "Music",
    )
}
