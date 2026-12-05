package com.fahriadison.astral

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import com.fahriadison.astral.core.datastore.UserPreferences
import com.fahriadison.astral.core.datastore.UserPreferencesRepository
import com.fahriadison.astral.core.model.AlbumSortOrder
import com.fahriadison.astral.core.model.ArtistSortOrder
import com.fahriadison.astral.core.model.Track
import com.fahriadison.astral.core.model.TrackSortOrder
import com.fahriadison.astral.core.source.GroupedListEntry
import com.fahriadison.astral.core.source.LibraryGrouping
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class AstralV095FeaturesTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun alphabetGrouping_bucketsLettersDiacriticsDigitsAndSymbolsIntoHashGroupAtEnd() {
        assertEquals("A", LibraryGrouping.alphabetBucket("aurora"))
        assertEquals("E", LibraryGrouping.alphabetBucket("Élan"))
        assertEquals("#", LibraryGrouping.alphabetBucket("99 Red Balloons"))
        assertEquals("#", LibraryGrouping.alphabetBucket("[Intro] Night"))
        assertEquals("#", LibraryGrouping.alphabetBucket("   "))
        assertEquals(27, LibraryGrouping.ALPHABET_RAIL_LABELS.size)
        assertEquals("A", LibraryGrouping.ALPHABET_RAIL_LABELS.first())
        assertEquals("#", LibraryGrouping.ALPHABET_RAIL_LABELS.last())

        val tracks = listOf(
            sampleTrack("num", "100 Miles"),
            sampleTrack("sym", "(Hidden Track)"),
            sampleTrack("b1", "Blue Train"),
            sampleTrack("a2", "aurora"),
            sampleTrack("a1", "Alpha"),
        )

        val sorted = LibraryGrouping.filterAndSortTracks(tracks, sortOrder = TrackSortOrder.TITLE_ASC)
        assertEquals(listOf("a1", "a2", "b1", "sym", "num"), sorted.map { it.id })

        val grouped = LibraryGrouping.buildAlphabetGroups(sorted) { it.title }
        assertEquals(listOf("A", "B", "#"), grouped.sections.map { it.letter })
        assertEquals(0, grouped.letterToFirstIndex["A"])
        assertEquals(3, grouped.letterToFirstIndex["B"])
        assertEquals(5, grouped.letterToFirstIndex["#"])
        assertTrue(grouped.flatEntries[0] is GroupedListEntry.Header)
        assertEquals("A", (grouped.flatEntries[0] as GroupedListEntry.Header).letter)
        assertEquals(5, grouped.orderedItems.size)
    }

    @Test
    fun sortOrderPersistence_survivesDataStoreReopenAndHandlesInvalidValues() = runBlocking {
        assertEquals("Terbaru di-download", TrackSortOrder.DATE_ADDED_DESC.label)
        assertEquals("Abjad (A-Z)", TrackSortOrder.TITLE_ASC.label)
        assertEquals(TrackSortOrder.DATE_ADDED_DESC, UserPreferences().libraryTrackSortOrder)

        val prefsFile = File(tempFolder.root, "astral_sort_test.preferences_pb")
        val scope1 = CoroutineScope(Dispatchers.IO + SupervisorJob())
        try {
            val store1 = PreferenceDataStoreFactory.create(
                scope = scope1,
                produceFile = { prefsFile },
            )
            assertEquals(TrackSortOrder.DATE_ADDED_DESC, UserPreferencesRepository.readTrackSortOrder(store1.data.first()))

            UserPreferencesRepository.saveTrackSortOrder(store1, TrackSortOrder.TITLE_ASC)
            UserPreferencesRepository.saveAlbumSortOrder(store1, AlbumSortOrder.ARTIST_ASC)
            UserPreferencesRepository.saveArtistSortOrder(store1, ArtistSortOrder.TRACK_COUNT_DESC)
        } finally {
            scope1.cancel()
            scope1.coroutineContext[Job]?.join()
        }

        val scope2 = CoroutineScope(Dispatchers.IO + SupervisorJob())
        try {
            val reopenedStore = PreferenceDataStoreFactory.create(
                scope = scope2,
                produceFile = { prefsFile },
            )
            val prefs = reopenedStore.data.first()
            assertEquals(TrackSortOrder.TITLE_ASC, UserPreferencesRepository.readTrackSortOrder(prefs))
            assertEquals(AlbumSortOrder.ARTIST_ASC, UserPreferencesRepository.readAlbumSortOrder(prefs))
            assertEquals(ArtistSortOrder.TRACK_COUNT_DESC, UserPreferencesRepository.readArtistSortOrder(prefs))
        } finally {
            scope2.cancel()
            scope2.coroutineContext[Job]?.join()
        }

        val corrupted = preferencesOf(stringPreferencesKey("library_track_sort_order") to "UNKNOWN_VALUE")
        assertEquals(TrackSortOrder.DATE_ADDED_DESC, UserPreferencesRepository.readTrackSortOrder(corrupted))
        assertEquals(TrackSortOrder.DATE_ADDED_DESC, UserPreferencesRepository.readTrackSortOrder(emptyPreferences()))
    }

    private fun sampleTrack(id: String, title: String): Track = Track(
        id = id,
        sourceId = "local:mediastore",
        uri = "content://media/external/audio/media/$id",
        title = title,
        artist = "Artist",
        album = "Album",
        albumId = "1",
        durationMs = 180_000L,
        folderPath = "/Music",
    )
}
