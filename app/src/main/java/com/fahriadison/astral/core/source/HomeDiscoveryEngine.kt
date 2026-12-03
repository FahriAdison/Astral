package com.fahriadison.astral.core.source

import androidx.compose.runtime.Immutable
import com.fahriadison.astral.core.model.Track
import com.fahriadison.astral.core.model.YtHomeShelf
import com.fahriadison.astral.core.model.YtSearchPage
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

@Immutable
data class PlayHistoryItem(
    val track: Track,
    val playedAtEpochMs: Long,
)

@Immutable
data class HistoryTimeGroup(
    val label: String,
    val items: List<PlayHistoryItem>,
)

/**
 * Pure builders for Home discovery sections, History grouping, and Search pagination merges.
 */
object HomeDiscoveryEngine {

    const val FORGOTTEN_THRESHOLD_MS: Long = 30L * 24L * 60L * 60L * 1000L
    const val DEFAULT_DISCOVERY_LIMIT: Int = 20
    const val HISTORY_MAX_ITEMS: Int = 200

    fun buildQuickPicks(
        recentLocal: List<Track>,
        cachedOnline: List<Track>,
        lastPlayedById: Map<String, Long>,
        relatedTracks: List<Track>,
        favoriteIds: Set<String>,
        maxItems: Int = DEFAULT_DISCOVERY_LIMIT,
    ): List<Track> {
        if (maxItems <= 0) return emptyList()
        val recentPool = (recentLocal + cachedOnline.filter { (lastPlayedById[it.id] ?: 0L) > 0L })
            .distinctBy { it.id }
            .sortedByDescending { lastPlayedById[it.id] ?: 0L }

        val recentCap = if (relatedTracks.isNotEmpty()) maxOf(1, maxItems / 2) else maxItems
        val ordered = LinkedHashMap<String, Track>(maxItems)
        for (track in recentPool.take(recentCap)) {
            ordered.putIfAbsent(track.id, track.withFavoriteState(favoriteIds))
        }
        for (track in relatedTracks) {
            if (ordered.size >= maxItems) break
            ordered.putIfAbsent(track.id, track.withFavoriteState(favoriteIds))
        }
        if (ordered.size < maxItems) {
            for (track in recentPool) {
                if (ordered.size >= maxItems) break
                ordered.putIfAbsent(track.id, track.withFavoriteState(favoriteIds))
            }
        }
        return ordered.values.toList()
    }

    fun buildForgottenFavorites(
        favorites: List<Track>,
        lastPlayedById: Map<String, Long>,
        nowMs: Long,
        thresholdMs: Long = FORGOTTEN_THRESHOLD_MS,
        maxItems: Int = DEFAULT_DISCOVERY_LIMIT,
    ): List<Track> {
        if (favorites.isEmpty() || maxItems <= 0) return emptyList()
        return favorites
            .distinctBy { it.id }
            .filter { track ->
                val lastPlayedMs = lastPlayedById[track.id] ?: 0L
                lastPlayedMs <= 0L || (nowMs - lastPlayedMs) >= thresholdMs
            }
            .sortedWith(
                compareBy<Track> { lastPlayedById[it.id] ?: 0L }
                    .thenBy { it.title.lowercase(Locale.ROOT) },
            )
            .take(maxItems)
    }

    fun extractTrendingTracks(
        chartsShelves: List<YtHomeShelf>,
        homeShelves: List<YtHomeShelf>,
        favoriteIds: Set<String>,
        maxItems: Int = DEFAULT_DISCOVERY_LIMIT,
    ): List<Track> {
        if (maxItems <= 0) return emptyList()
        val sourceShelves = chartsShelves.ifEmpty {
            homeShelves.filter { shelf ->
                val titleLower = shelf.title.lowercase(Locale.ROOT)
                "trend" in titleLower || "chart" in titleLower || "tangga" in titleLower || "top" in titleLower
            }.ifEmpty { homeShelves }
        }
        val out = LinkedHashMap<String, Track>(maxItems)
        for (shelf in sourceShelves) {
            for (item in shelf.items) {
                if (out.size >= maxItems) break
                val track = InnerTubeParser.shelfItemToTrack(item) ?: continue
                out.putIfAbsent(track.id, track.withFavoriteState(favoriteIds))
            }
            if (out.size >= maxItems) break
        }
        return out.values.toList()
    }

    fun buildPlayHistoryItems(
        localTracks: List<Track>,
        cachedOnline: List<Track>,
        timestamps: Map<String, Long>,
        favoriteIds: Set<String>,
        limit: Int = HISTORY_MAX_ITEMS,
    ): List<PlayHistoryItem> {
        if (timestamps.isEmpty() || limit <= 0) return emptyList()
        val byId = HashMap<String, Track>(localTracks.size + cachedOnline.size)
        cachedOnline.forEach { byId[it.id] = it }
        localTracks.forEach { byId[it.id] = it }

        return timestamps.entries
            .asSequence()
            .filter { it.value > 0L }
            .sortedByDescending { it.value }
            .mapNotNull { (trackId, playedMs) ->
                val track = byId[trackId] ?: return@mapNotNull null
                PlayHistoryItem(
                    track = track.withFavoriteState(favoriteIds),
                    playedAtEpochMs = playedMs,
                )
            }
            .take(limit)
            .toList()
    }

    fun groupPlayHistory(
        items: List<PlayHistoryItem>,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
        locale: Locale = Locale("id", "ID"),
    ): List<HistoryTimeGroup> {
        if (items.isEmpty()) return emptyList()
        val nowDate = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
        val monthFmt = DateTimeFormatter.ofPattern("MMMM yyyy", locale)
        val grouped = LinkedHashMap<String, MutableList<PlayHistoryItem>>()

        items.take(HISTORY_MAX_ITEMS).forEach { entry ->
            val entryDate = Instant.ofEpochMilli(entry.playedAtEpochMs).atZone(zoneId).toLocalDate()
            val days = ChronoUnit.DAYS.between(entryDate, nowDate)
            val label = when {
                days <= 0L -> "Hari ini"
                days == 1L -> "Kemarin"
                days in 2L..6L -> "Minggu ini"
                days in 7L..13L -> "Minggu lalu"
                entryDate.year == nowDate.year && entryDate.month == nowDate.month -> "Bulan ini"
                else -> entryDate.format(monthFmt).replaceFirstChar { it.titlecase(locale) }
            }
            grouped.getOrPut(label) { ArrayList() }.add(entry)
        }
        return grouped.map { (label, groupItems) -> HistoryTimeGroup(label = label, items = groupItems) }
    }

    fun mergeYtSearchPages(
        base: YtSearchPage,
        next: YtSearchPage,
    ): YtSearchPage {
        return YtSearchPage(
            tracks = (base.tracks + next.tracks).distinctBy { it.id },
            videos = (base.videos + next.videos).distinctBy { it.id },
            albums = (base.albums + next.albums).distinctBy { it.browseId ?: it.id },
            artists = (base.artists + next.artists).distinctBy { it.browseId ?: it.id },
            playlists = (base.playlists + next.playlists).distinctBy { it.browseId ?: it.id },
            continuationToken = next.continuationToken,
        )
    }

    private fun Track.withFavoriteState(favoriteIds: Set<String>): Track {
        val fav = isFavorite || id in favoriteIds
        return if (fav == isFavorite) this else copy(isFavorite = fav)
    }
}
