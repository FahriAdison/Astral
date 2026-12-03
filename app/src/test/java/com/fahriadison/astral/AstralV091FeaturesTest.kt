package com.fahriadison.astral

import com.fahriadison.astral.core.audio.QueueOrderEngine
import com.fahriadison.astral.core.model.QueueTier
import com.fahriadison.astral.core.model.Track
import com.fahriadison.astral.core.model.TrackSource
import com.fahriadison.astral.core.model.YtBrowseKind
import com.fahriadison.astral.core.model.YtHomeShelf
import com.fahriadison.astral.core.model.YtShelfItem
import com.fahriadison.astral.core.source.HomeDiscoveryEngine
import com.fahriadison.astral.core.source.InnerTubeParser
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class AstralV091FeaturesTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun queueOrderEngine_replaceUpcomingWithRadioReplacesSearchRemainderPreservingUserQueueAndHistory() {
        var seq = 0L
        val engine = QueueOrderEngine(
            random = Random(7),
            idGenerator = { "e_${++seq}" },
        )
        val search1 = fakeTrack("ytm:s1", "Search One", online = true)
        val search2 = fakeTrack("ytm:s2", "Search Two", online = true)
        val search3 = fakeTrack("ytm:s3", "Search Three", online = true)
        val localQueued = fakeTrack("local:1", "Local Queued", online = false)
        val radio1 = fakeTrack("ytm:r1", "Radio Track 1", online = true)
        val radio2 = fakeTrack("ytm:r2", "Radio Track 2", online = true)

        engine.setQueue(listOf(search1, search2, search3), startIndex = 0, sourceLabel = "PENCARIAN YT", shuffle = false)
        engine.playNextWithInsertion(listOf(localQueued))

        val stale = engine.replaceUpcomingWithRadio("ytm:other", listOf(radio1), "Radio: Other")
        assertEquals("PENCARIAN YT", stale.sourceLabel)

        val updated = engine.replaceUpcomingWithRadio(
            expectedTrackId = "ytm:s1",
            radioTracks = listOf(radio1, radio2, search1, localQueued),
            sourceLabel = "Radio: Search One",
        )

        assertEquals("Radio: Search One", updated.sourceLabel)
        assertEquals(0, updated.currentIndex)
        assertEquals(
            listOf("ytm:s1", "local:1", "ytm:r1", "ytm:r2"),
            updated.activeQueue.map { it.track.id },
        )
        assertEquals(
            listOf(QueueTier.CONTEXT, QueueTier.USER_QUEUE, QueueTier.AUTOPLAY, QueueTier.AUTOPLAY),
            updated.activeQueue.map { it.tier },
        )

        engine.setShuffleEnabled(true)
        val shuffledRadio = engine.replaceUpcomingWithRadio(
            expectedTrackId = "ytm:s1",
            radioTracks = listOf(radio1, radio2),
            sourceLabel = "Radio: Search One",
        )
        assertEquals("local:1", shuffledRadio.activeQueue[1].track.id)
        assertEquals(QueueTier.USER_QUEUE, shuffledRadio.activeQueue[1].tier)
        assertEquals(4, shuffledRadio.activeQueue.size)
    }

    @Test
    fun homeDiscoveryEngine_buildsQuickPicksForgottenFavoritesAndTrending() {
        val nowMs = 1_765_000_000_000L
        val fortyDaysAgo = nowMs - 40L * 24 * 60 * 60 * 1000L
        val twoDaysAgo = nowMs - 2L * 24 * 60 * 60 * 1000L

        val localRecent = fakeTrack("local:10", "Local Recent", online = false)
        val onlineRecent = fakeTrack("ytm:on1", "Online Recent", online = true)
        val related = (1..25).map { idx -> fakeTrack("ytm:rel$idx", "Related $idx", online = true) }

        val quickPicks = HomeDiscoveryEngine.buildQuickPicks(
            recentLocal = listOf(localRecent),
            cachedOnline = listOf(onlineRecent),
            lastPlayedById = mapOf("ytm:on1" to nowMs - 1_000L, "local:10" to nowMs - 5_000L),
            relatedTracks = related,
            favoriteIds = setOf("ytm:rel1"),
        )
        assertEquals(20, quickPicks.size)
        assertEquals("ytm:on1", quickPicks[0].id)
        assertEquals("local:10", quickPicks[1].id)
        assertTrue(quickPicks.first { it.id == "ytm:rel1" }.isFavorite)

        val favNeverPlayed = fakeTrack("local:fav_never", "Never Played", online = false, favorite = true)
        val favForgotten = fakeTrack("ytm:fav_old", "Old Fav", online = true, favorite = true)
        val favRecent = fakeTrack("local:fav_recent", "Recent Fav", online = false, favorite = true)

        val forgotten = HomeDiscoveryEngine.buildForgottenFavorites(
            favorites = listOf(favRecent, favForgotten, favNeverPlayed),
            lastPlayedById = mapOf(
                favForgotten.id to fortyDaysAgo,
                favRecent.id to twoDaysAgo,
            ),
            nowMs = nowMs,
        )
        assertEquals(listOf("local:fav_never", "ytm:fav_old"), forgotten.map { it.id })

        val chartsShelves = listOf(
            YtHomeShelf(
                title = "Top Charts",
                items = listOf(
                    YtShelfItem(
                        id = "s:1",
                        title = "Chart Song",
                        subtitle = "Artist • 3:21",
                        artworkUrl = null,
                        browseId = null,
                        videoId = "chart1",
                        kind = YtBrowseKind.TRACK,
                        durationMs = 201_000L,
                        isVideo = true,
                    ),
                ),
            ),
        )
        val trending = HomeDiscoveryEngine.extractTrendingTracks(
            chartsShelves = chartsShelves,
            homeShelves = emptyList(),
            favoriteIds = setOf("ytm:chart1"),
        )
        assertEquals(1, trending.size)
        assertTrue(trending[0].isFavorite)
        assertTrue(trending[0].isVideo)
    }

    @Test
    fun innerTubeParser_keepsPlayableSearchVideosAndFlagsIsVideo() {
        val raw = """
            {
              "contents": {
                "tabbedSearchResultsRenderer": {
                  "tabs": [
                    {
                      "tabRenderer": {
                        "content": {
                          "sectionListRenderer": {
                            "contents": [
                              {
                                "musicCardShelfRenderer": {
                                  "title": { "runs": [ { "text": "Top Video Hit" } ] },
                                  "subtitle": { "runs": [ { "text": "Video • Band A • 4:05" } ] },
                                  "onTap": { "watchEndpoint": { "videoId": "topVid1" } },
                                  "thumbnail": {
                                    "musicThumbnailRenderer": {
                                      "thumbnail": {
                                        "thumbnails": [ { "url": "https://img/top.jpg", "width": 1280, "height": 720 } ]
                                      }
                                    }
                                  }
                                }
                              },
                              {
                                "musicShelfRenderer": {
                                  "contents": [
                                    {
                                      "musicResponsiveListItemRenderer": {
                                        "playlistItemData": { "videoId": "rowVid2" },
                                        "flexColumns": [
                                          { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [ { "text": "Live Video Track" } ] } } },
                                          { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [ { "text": "Video" }, { "text": " • " }, { "text": "Artist B" }, { "text": " • " }, { "text": "3:15" } ] } } }
                                        ],
                                        "thumbnail": {
                                          "musicThumbnailRenderer": {
                                            "thumbnail": {
                                              "thumbnails": [ { "url": "https://img/vid.jpg", "width": 1280, "height": 720 } ]
                                            }
                                          }
                                        }
                                      }
                                    },
                                    {
                                      "musicResponsiveListItemRenderer": {
                                        "playlistItemData": { "videoId": "rowSong3" },
                                        "flexColumns": [
                                          { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [ { "text": "Audio Song" } ] } } },
                                          { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [ { "text": "Song" }, { "text": " • " }, { "text": "Artist C" }, { "text": " • " }, { "text": "2:50" } ] } } }
                                        ],
                                        "thumbnail": {
                                          "musicThumbnailRenderer": {
                                            "thumbnail": {
                                              "thumbnails": [ { "url": "https://img/song.jpg", "width": 544, "height": 544 } ]
                                            }
                                          }
                                        }
                                      }
                                    }
                                  ]
                                }
                              }
                            ]
                          }
                        }
                      }
                    }
                  ]
                }
              }
            }
        """.trimIndent()

        val page = InnerTubeParser.parseSearchPage(json.parseToJsonElement(raw).jsonObject)

        // v0.9.2: videos live in their own bucket, songs stay in tracks.
        assertEquals(1, page.tracks.size)
        assertEquals(2, page.videos.size)
        val top = page.videos.first { it.id == "ytm:topVid1" }
        assertTrue(top.isVideo)
        assertEquals(245_000L, top.durationMs)

        val rowVideo = page.videos.first { it.id == "ytm:rowVid2" }
        assertTrue(rowVideo.isVideo)
        assertEquals("Artist B", rowVideo.artist)
        assertEquals(195_000L, rowVideo.durationMs)

        val rowSong = page.tracks.first { it.id == "ytm:rowSong3" }
        assertFalse(rowSong.isVideo)
        assertEquals(170_000L, rowSong.durationMs)
    }

    private fun fakeTrack(
        id: String,
        title: String,
        online: Boolean,
        favorite: Boolean = false,
    ): Track {
        val rawVid = id.removePrefix("ytm:")
        return Track(
            id = id,
            sourceId = if (online) "online:ytmusic" else "local",
            uri = if (online) "astral://ytmusic/track/$rawVid" else "content://media/$id",
            title = title,
            artist = "Artist",
            album = "Album",
            albumId = "alb:$id",
            durationMs = 180_000L,
            folderPath = if (online) "YouTube Music" else "/Music",
            isFavorite = favorite,
            source = if (online) TrackSource.ONLINE else TrackSource.LOCAL,
        )
    }
}
