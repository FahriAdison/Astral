package com.fahriadison.astral.core.source

import com.fahriadison.astral.core.model.Track
import com.fahriadison.astral.core.model.YtHomeShelf
import java.util.Locale

/**
 * Pure builders for Home discovery sections: Quick Picks, Forgotten Favorites, and Trending.
 */
object HomeDiscoveryEngine {

    const val FORGOTTEN_THRESHOLD_MS: Long = 30L * 24L * 60L * 60L * 1000L
    const val DEFAULT_DISCOVERY_LIMIT: Int = 20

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

    private fun Track.withFavoriteState(favoriteIds: Set<String>): Track {
        val fav = isFavorite || id in favoriteIds
        return if (fav == isFavorite) this else copy(isFavorite = fav)
    }
}
