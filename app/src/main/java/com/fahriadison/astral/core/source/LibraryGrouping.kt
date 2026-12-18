package com.fahriadison.astral.core.source

import com.fahriadison.astral.core.model.AlbumSortOrder
import com.fahriadison.astral.core.model.AlbumSummary
import com.fahriadison.astral.core.model.ArtistSortOrder
import com.fahriadison.astral.core.model.ArtistSummary
import com.fahriadison.astral.core.model.Track
import com.fahriadison.astral.core.model.TrackSortOrder
import java.text.Normalizer
import java.util.Locale

data class AlphabetSection<T>(
    val letter: String,
    val items: List<T>,
)

sealed interface GroupedListEntry<out T> {
    data class Header(
        val letter: String,
        val count: Int,
    ) : GroupedListEntry<Nothing>

    data class Item<T>(
        val value: T,
        val orderedIndex: Int,
    ) : GroupedListEntry<T>
}

data class AlphabetGroupedList<T>(
    val sections: List<AlphabetSection<T>>,
    val orderedItems: List<T>,
    val flatEntries: List<GroupedListEntry<T>>,
    val letterToFirstIndex: Map<String, Int>,
)

object LibraryGrouping {

    fun groupAlbums(
        tracks: List<Track>,
        sortOrder: AlbumSortOrder = AlbumSortOrder.TITLE_ASC,
    ): List<AlbumSummary> {
        if (tracks.isEmpty()) return emptyList()

        val grouped = tracks.groupBy { track ->
            val id = track.albumId.trim()
            if (id.isNotEmpty() && id != "0") {
                "id:$id"
            } else {
                "name:${track.album.trim().lowercase(Locale.US)}::${track.artist.trim().lowercase(Locale.US)}"
            }
        }

        val albums = grouped.map { (key, albumTracks) ->
            val sortedTracks = albumTracks.sortedWith(
                compareBy<Track> { if (it.trackNumber > 0) it.trackNumber else Int.MAX_VALUE }
                    .thenBy { it.title.lowercase(Locale.US) },
            )
            val primary = sortedTracks.first()
            val artwork = sortedTracks.firstNotNullOfOrNull { it.artworkUri?.takeIf(String::isNotBlank) }
            val distinctArtists = sortedTracks.map { it.artist.trim() }.distinct()
            val artistLabel = if (distinctArtists.size <= 1) {
                primary.artist
            } else {
                "Various Artists"
            }
            AlbumSummary(
                albumId = key,
                name = primary.album,
                artist = artistLabel,
                artworkUri = artwork,
                tracks = sortedTracks,
                totalDurationMs = sortedTracks.sumOf { it.durationMs },
            )
        }

        return when (sortOrder) {
            AlbumSortOrder.TITLE_ASC -> sortByAlphabetBucket(albums) { it.name }
            AlbumSortOrder.ARTIST_ASC -> albums.sortedWith(
                compareBy<AlbumSummary> { it.artist.lowercase(Locale.US) }
                    .thenBy { it.name.lowercase(Locale.US) },
            )
            AlbumSortOrder.TRACK_COUNT_DESC -> albums.sortedWith(
                compareByDescending<AlbumSummary> { it.tracks.size }
                    .thenBy { it.name.lowercase(Locale.US) },
            )
        }
    }

    fun groupArtists(
        tracks: List<Track>,
        sortOrder: ArtistSortOrder = ArtistSortOrder.NAME_ASC,
        splitMultiArtists: Boolean = true,
    ): List<ArtistSummary> {
        if (tracks.isEmpty()) return emptyList()

        val displayNameByKey = LinkedHashMap<String, String>()
        val tracksByKey = LinkedHashMap<String, ArrayList<Track>>()
        for (track in tracks) {
            val names = ArtistSplitter.split(track.artist, enabled = splitMultiArtists)
            for (name in names) {
                val key = name.trim().lowercase(Locale.US)
                if (key.isEmpty()) continue
                displayNameByKey.putIfAbsent(key, name)
                tracksByKey.getOrPut(key) { ArrayList() }.add(track)
            }
        }

        val artists = tracksByKey.entries.map { (key, artistTracks) ->
            val distinctTracks = artistTracks.distinctBy { it.id }
            val sortedTracks = distinctTracks.sortedWith(
                compareBy<Track> { it.album.lowercase(Locale.US) }
                    .thenBy { if (it.trackNumber > 0) it.trackNumber else Int.MAX_VALUE }
                    .thenBy { it.title.lowercase(Locale.US) },
            )
            val albums = groupAlbums(sortedTracks, AlbumSortOrder.TITLE_ASC)
            val artwork = sortedTracks.firstNotNullOfOrNull { it.artworkUri?.takeIf(String::isNotBlank) }
            ArtistSummary(
                name = displayNameByKey[key] ?: sortedTracks.first().artist,
                albumCount = albums.size,
                artworkUri = artwork,
                tracks = sortedTracks,
                albums = albums,
            )
        }

        return when (sortOrder) {
            ArtistSortOrder.NAME_ASC -> sortByAlphabetBucket(artists) { it.name }
            ArtistSortOrder.TRACK_COUNT_DESC -> artists.sortedWith(
                compareByDescending<ArtistSummary> { it.tracks.size }
                    .thenBy { it.name.lowercase(Locale.US) },
            )
        }
    }

    fun collectTracksUnderFolder(allTracks: List<Track>, folderPath: String): List<Track> {
        val target = AudioFileFilter.normalizePath(folderPath)
        if (target.isEmpty()) return emptyList()
        return allTracks
            .filter { track ->
                val path = AudioFileFilter.normalizePath(track.folderPath)
                path == target || path.startsWith("$target/")
            }
            .sortedWith(
                compareBy<Track> { it.folderPath.lowercase(Locale.US) }
                    .thenBy { if (it.trackNumber > 0) it.trackNumber else Int.MAX_VALUE }
                    .thenBy { it.title.lowercase(Locale.US) },
            )
    }

    fun filterAndSortTracks(
        tracks: List<Track>,
        query: String = "",
        sortOrder: TrackSortOrder = TrackSortOrder.DATE_ADDED_DESC,
    ): List<Track> {
        val trimmed = query.trim()
        val filtered = if (trimmed.isEmpty()) {
            tracks
        } else {
            tracks.filter { track ->
                track.title.contains(trimmed, ignoreCase = true) ||
                    track.artist.contains(trimmed, ignoreCase = true) ||
                    track.album.contains(trimmed, ignoreCase = true)
            }
        }
        return when (sortOrder) {
            TrackSortOrder.DATE_ADDED_DESC -> filtered.sortedWith(
                compareByDescending<Track> {
                    if (it.dateAddedEpochSec > 0L) it.dateAddedEpochSec else it.dateModifiedSec
                }
                    .thenByDescending { it.dateModifiedSec }
                    .thenBy { it.title.lowercase(Locale.US) },
            )
            TrackSortOrder.TITLE_ASC -> sortByAlphabetBucket(filtered) { it.title }
            TrackSortOrder.ARTIST_ASC -> filtered.sortedWith(
                compareBy<Track> { it.artist.lowercase(Locale.US) }
                    .thenBy { it.title.lowercase(Locale.US) },
            )
            TrackSortOrder.DURATION_DESC -> filtered.sortedByDescending { it.durationMs }
        }
    }

    val ALPHABET_RAIL_LABELS: List<String> = ('A'..'Z').map { it.toString() } + "#"

    fun filterLocalOnlyTracks(tracks: List<Track>): List<Track> = tracks.filter { !it.isOnline }

    fun filterOnlineOnlyTracks(
        onlineFavorites: List<Track>,
        cachedOnlineTracks: List<Track>,
        ytMusicEnabled: Boolean = true,
    ): List<Track> {
        if (!ytMusicEnabled) return emptyList()
        return (onlineFavorites.filter { it.isOnline } + cachedOnlineTracks.filter { it.isOnline })
            .distinctBy { it.id }
    }

    fun alphabetBucket(rawLabel: String): String {
        val trimmed = rawLabel.trim()
        if (trimmed.isEmpty()) return "#"
        val normalized = Normalizer.normalize(trimmed.substring(0, 1), Normalizer.Form.NFD)
        val baseChar = normalized.firstOrNull {
            Character.getType(it) != Character.NON_SPACING_MARK.toInt()
        } ?: trimmed[0]
        return if (baseChar in 'a'..'z' || baseChar in 'A'..'Z') {
            baseChar.uppercaseChar().toString()
        } else {
            "#"
        }
    }

    private fun <T> sortByAlphabetBucket(
        items: List<T>,
        labelSelector: (T) -> String,
    ): List<T> {
        return items.sortedWith(
            compareBy<T> { if (alphabetBucket(labelSelector(it)) == "#") 1 else 0 }
                .thenBy { alphabetBucket(labelSelector(it)) }
                .thenBy { labelSelector(it).trim().lowercase(Locale.US) },
        )
    }

    fun <T> buildAlphabetGroups(
        items: List<T>,
        labelSelector: (T) -> String,
    ): AlphabetGroupedList<T> {
        if (items.isEmpty()) {
            return AlphabetGroupedList(
                sections = emptyList(),
                orderedItems = emptyList(),
                flatEntries = emptyList(),
                letterToFirstIndex = emptyMap(),
            )
        }

        val grouped = items.groupBy { alphabetBucket(labelSelector(it)) }
        val orderedBuckets = grouped.keys.sortedWith(
            compareBy<String> { if (it == "#") 1 else 0 }.thenBy { it },
        )

        val sections = ArrayList<AlphabetSection<T>>(orderedBuckets.size)
        val flatEntries = ArrayList<GroupedListEntry<T>>(items.size + orderedBuckets.size)
        val orderedItems = ArrayList<T>(items.size)
        val letterToFirstIndex = LinkedHashMap<String, Int>(orderedBuckets.size)

        for (letter in orderedBuckets) {
            val bucketItems = grouped[letter].orEmpty()
                .sortedBy { labelSelector(it).trim().lowercase(Locale.US) }
            sections.add(AlphabetSection(letter = letter, items = bucketItems))
            letterToFirstIndex[letter] = flatEntries.size
            flatEntries.add(GroupedListEntry.Header(letter = letter, count = bucketItems.size))
            for (item in bucketItems) {
                val orderedIdx = orderedItems.size
                orderedItems.add(item)
                flatEntries.add(GroupedListEntry.Item(value = item, orderedIndex = orderedIdx))
            }
        }

        return AlphabetGroupedList(
            sections = sections,
            orderedItems = orderedItems,
            flatEntries = flatEntries,
            letterToFirstIndex = letterToFirstIndex,
        )
    }

    fun formatTotalDuration(totalMs: Long): String {
        val totalMinutes = (totalMs / 60_000L).coerceAtLeast(0L)
        val hours = totalMinutes / 60L
        val minutes = totalMinutes % 60L
        return if (hours > 0L) {
            "${hours}j ${minutes}m"
        } else {
            "${minutes.coerceAtLeast(1L)} mnt"
        }
    }
}
