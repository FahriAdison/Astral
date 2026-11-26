package com.fahriadison.astral.core.source

import com.fahriadison.astral.core.model.AlbumSummary
import com.fahriadison.astral.core.model.ArtistSummary
import com.fahriadison.astral.core.model.SearchResults
import com.fahriadison.astral.core.model.Track
import java.util.Locale
import kotlin.math.abs

object FuzzyMatcher {

    private val tokenSplitRegex = Regex("[\\s\\-_.,/()\\[\\]]+")

    fun search(
        query: String,
        tracks: List<Track>,
        albums: List<AlbumSummary>,
        artists: List<ArtistSummary>,
    ): SearchResults {
        val normalizedQuery = query.trim().lowercase(Locale.US)
        if (normalizedQuery.isEmpty()) return SearchResults()

        val queryTokens = normalizedQuery.split(tokenSplitRegex).filter { it.isNotEmpty() }

        val matchedArtists = artists
            .mapNotNull { artist ->
                val score = scoreText(normalizedQuery, queryTokens, artist.name)
                if (score > 0) artist to score else null
            }
            .sortedByDescending { it.second }
            .map { it.first }

        val matchedAlbums = albums
            .mapNotNull { album ->
                val nameScore = scoreText(normalizedQuery, queryTokens, album.name)
                val artistScore = scoreText(normalizedQuery, queryTokens, album.artist) - 6
                val best = maxOf(nameScore, artistScore)
                if (best > 0) album to best else null
            }
            .sortedByDescending { it.second }
            .map { it.first }

        val matchedTracks = tracks
            .mapNotNull { track ->
                val titleScore = scoreText(normalizedQuery, queryTokens, track.title)
                val artistScore = scoreText(normalizedQuery, queryTokens, track.artist) - 5
                val albumScore = scoreText(normalizedQuery, queryTokens, track.album) - 8
                val best = maxOf(titleScore, artistScore, albumScore)
                if (best > 0) track to best else null
            }
            .sortedByDescending { it.second }
            .map { it.first }

        return SearchResults(
            tracks = matchedTracks,
            albums = matchedAlbums,
            artists = matchedArtists,
        )
    }

    internal fun scoreText(
        normalizedQuery: String,
        queryTokens: List<String>,
        candidateRaw: String,
    ): Int {
        val candidate = candidateRaw.trim().lowercase(Locale.US)
        if (candidate.isEmpty()) return 0

        if (candidate == normalizedQuery) return 110
        if (candidate.startsWith(normalizedQuery)) return 100
        if (candidate.contains(normalizedQuery)) return 85

        val candidateWords = candidate.split(tokenSplitRegex).filter { it.isNotEmpty() }
        if (candidateWords.any { it.startsWith(normalizedQuery) }) return 75

        if (queryTokens.isEmpty()) return 0

        // Require all query tokens to match cleanly (exact substring or small edit distance).
        var totalScore = 0
        for (token in queryTokens) {
            val tokenScore = scoreSingleToken(token, candidate, candidateWords)
            if (tokenScore <= 0) return 0
            totalScore += tokenScore
        }
        return (totalScore / queryTokens.size).coerceAtLeast(1)
    }

    private fun scoreSingleToken(
        token: String,
        candidate: String,
        candidateWords: List<String>,
    ): Int {
        if (candidate.contains(token)) return 70
        if (token.length < 3) return 0

        val maxDistance = if (token.length <= 5) 1 else 2
        var bestDistance = Int.MAX_VALUE
        for (word in candidateWords) {
            if (abs(word.length - token.length) > maxDistance) continue
            val dist = levenshteinDistance(token, word, maxDistance)
            if (dist <= maxDistance && dist < bestDistance) {
                bestDistance = dist
            }
        }
        return when (bestDistance) {
            1 -> 52
            2 -> 38
            else -> 0
        }
    }

    private fun levenshteinDistance(a: String, b: String, maxAllowed: Int): Int {
        val n = a.length
        val m = b.length
        if (abs(n - m) > maxAllowed) return maxAllowed + 1

        var prev = IntArray(m + 1) { it }
        var curr = IntArray(m + 1)

        for (i in 1..n) {
            curr[0] = i
            var rowMin = curr[0]
            val ca = a[i - 1]
            for (j in 1..m) {
                val cost = if (ca == b[j - 1]) 0 else 1
                val best = minOf(
                    prev[j] + 1,
                    curr[j - 1] + 1,
                    prev[j - 1] + cost,
                )
                curr[j] = best
                if (best < rowMin) rowMin = best
            }
            if (rowMin > maxAllowed) return maxAllowed + 1
            val tmp = prev
            prev = curr
            curr = tmp
        }
        return prev[m]
    }
}
