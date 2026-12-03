package com.fahriadison.astral

import com.fahriadison.astral.core.datastore.UserPreferencesRepository
import com.fahriadison.astral.core.model.Track
import com.fahriadison.astral.core.model.TrackSource
import com.fahriadison.astral.core.model.YtSearchFilter
import com.fahriadison.astral.core.source.HomeDiscoveryEngine
import com.fahriadison.astral.core.source.InnerTubeParser
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset
import java.time.ZonedDateTime

class AstralV092FeaturesTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun innerTubeParser_parsesAllSearchShelvesSeparatingSongsAndVideosWithContinuation() {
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
                                "musicShelfRenderer": {
                                  "title": { "runs": [ { "text": "Songs" } ] },
                                  "contents": [
                                    {
                                      "musicResponsiveListItemRenderer": {
                                        "playlistItemData": { "videoId": "song1" },
                                        "flexColumns": [
                                          { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [ { "text": "Song One" } ] } } },
                                          { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [ { "text": "Song" }, { "text": " • " }, { "text": "Artist A" }, { "text": " • " }, { "text": "3:10" } ] } } }
                                        ],
                                        "overlay": {
                                          "musicItemThumbnailOverlayRenderer": {
                                            "content": {
                                              "musicPlayButtonRenderer": {
                                                "playNavigationEndpoint": {
                                                  "watchEndpoint": {
                                                    "videoId": "song1",
                                                    "watchEndpointMusicSupportedConfigs": {
                                                      "watchEndpointMusicConfig": { "musicVideoType": "MUSIC_VIDEO_TYPE_ATV" }
                                                    }
                                                  }
                                                }
                                              }
                                            }
                                          }
                                        }
                                      }
                                    },
                                    {
                                      "musicResponsiveListItemRenderer": {
                                        "playlistItemData": { "videoId": "song1" },
                                        "flexColumns": [
                                          { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [ { "text": "Song One Duplicate" } ] } } }
                                        ]
                                      }
                                    }
                                  ]
                                }
                              },
                              {
                                "musicShelfRenderer": {
                                  "title": { "runs": [ { "text": "Videos" } ] },
                                  "contents": [
                                    {
                                      "musicResponsiveListItemRenderer": {
                                        "playlistItemData": { "videoId": "vid1" },
                                        "flexColumns": [
                                          { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [ { "text": "Concert Clip" } ] } } },
                                          { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [ { "text": "Band B" }, { "text": " • " }, { "text": "4:20" } ] } } }
                                        ]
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
        assertEquals(listOf("ytm:song1"), page.tracks.map { it.id })
        assertFalse(page.tracks.first().isVideo)
        assertEquals(listOf("ytm:vid1"), page.videos.map { it.id })
        assertTrue(page.videos.first().isVideo)

        val contRaw = """
            {
              "continuationContents": {
                "musicShelfContinuation": {
                  "contents": [
                    {
                      "musicResponsiveListItemRenderer": {
                        "playlistItemData": { "videoId": "vid2" },
                        "flexColumns": [
                          { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [ { "text": "Live Acoustic" } ] } } },
                          { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [ { "text": "Band B" }, { "text": " • " }, { "text": "5:00" } ] } } }
                        ]
                      }
                    }
                  ],
                  "continuations": [
                    { "nextContinuationData": { "continuation": "NEXT_TOKEN_2" } }
                  ]
                }
              }
            }
        """.trimIndent()

        val contPage = InnerTubeParser.parseSearchContinuation(
            json.parseToJsonElement(contRaw).jsonObject,
            YtSearchFilter.VIDEOS,
        )
        assertEquals("NEXT_TOKEN_2", contPage.continuationToken)
        assertEquals(listOf("ytm:vid2"), contPage.videos.map { it.id })

        val merged = HomeDiscoveryEngine.mergeYtSearchPages(page, contPage)
        assertEquals(listOf("ytm:vid1", "ytm:vid2"), merged.videos.map { it.id })
        assertEquals("NEXT_TOKEN_2", merged.continuationToken)
    }

    @Test
    fun innerTubeParser_parsesSuggestionsHomeCardsAndMixedVideoWatchQueue() {
        val suggestionsRaw = """
            {
              "contents": [
                {
                  "searchSuggestionsSectionRenderer": {
                    "contents": [
                      { "searchSuggestionRenderer": { "suggestion": { "runs": [ { "text": "hindu" }, { "text": "stan" } ] } } },
                      { "searchSuggestionRenderer": { "suggestion": { "runs": [ { "text": "HINDUSTAN" } ] } } },
                      { "searchSuggestionRenderer": { "suggestion": { "runs": [ { "text": "hindia" } ] } } }
                    ]
                  }
                }
              ]
            }
        """.trimIndent()

        val suggestions = InnerTubeParser.parseSearchSuggestions(json.parseToJsonElement(suggestionsRaw).jsonObject)
        assertEquals(listOf("hindustan", "hindia"), suggestions)

        val watchRaw = """
            {
              "contents": {
                "singleColumnMusicWatchNextResultsRenderer": {
                  "tabbedRenderer": {
                    "watchNextTabbedResultsRenderer": {
                      "tabs": [
                        {
                          "tabRenderer": {
                            "content": {
                              "musicQueueRenderer": {
                                "content": {
                                  "playlistPanelRenderer": {
                                    "contents": [
                                      {
                                        "playlistPanelVideoRenderer": {
                                          "videoId": "songA",
                                          "title": { "runs": [ { "text": "Audio Track" } ] },
                                          "longBylineText": { "runs": [ { "text": "Artist" } ] },
                                          "navigationEndpoint": {
                                            "watchEndpoint": {
                                              "videoId": "songA",
                                              "watchEndpointMusicSupportedConfigs": {
                                                "watchEndpointMusicConfig": { "musicVideoType": "MUSIC_VIDEO_TYPE_ATV" }
                                              }
                                            }
                                          }
                                        }
                                      },
                                      {
                                        "playlistPanelVideoRenderer": {
                                          "videoId": "vidB",
                                          "title": { "runs": [ { "text": "Official MV" } ] },
                                          "longBylineText": { "runs": [ { "text": "Artist" } ] },
                                          "navigationEndpoint": {
                                            "watchEndpoint": {
                                              "videoId": "vidB",
                                              "watchEndpointMusicSupportedConfigs": {
                                                "watchEndpointMusicConfig": { "musicVideoType": "MUSIC_VIDEO_TYPE_OMV" }
                                              }
                                            }
                                          }
                                        }
                                      }
                                    ]
                                  }
                                }
                              }
                            }
                          }
                        }
                      ]
                    }
                  }
                }
              }
            }
        """.trimIndent()

        val radioQueue = InnerTubeParser.parseWatchQueue(json.parseToJsonElement(watchRaw).jsonObject)
        assertEquals(listOf("ytm:songA", "ytm:vidB"), radioQueue.map { it.id })
        assertFalse(radioQueue[0].isVideo)
        assertTrue(radioQueue[1].isVideo)
    }

    @Test
    fun searchHistoryLruAndPlayHistoryGrouping_behaveDeterministically() {
        var history = emptyList<String>()
        for (i in 1..12) {
            history = UserPreferencesRepository.updateSearchHistoryLru(history, "query $i")
        }
        assertEquals(10, history.size)
        assertEquals("query 12", history.first())

        history = UserPreferencesRepository.updateSearchHistoryLru(history, "QUERY 5")
        assertEquals(10, history.size)
        assertEquals("QUERY 5", history.first())
        assertEquals(1, history.count { it.equals("query 5", ignoreCase = true) })

        val zone = ZoneOffset.UTC
        val now = ZonedDateTime.of(2026, 12, 18, 15, 0, 0, 0, zone)
        val todayMs = now.minusHours(2).toInstant().toEpochMilli()
        val yesterdayMs = now.minusDays(1).toInstant().toEpochMilli()
        val thisWeekMs = now.minusDays(4).toInstant().toEpochMilli()
        val lastWeekMs = now.minusDays(9).toInstant().toEpochMilli()
        val olderMs = now.minusMonths(2).toInstant().toEpochMilli()

        val t1 = fakeTrack("local:1", "One", false)
        val t2 = fakeTrack("ytm:2", "Two", true)
        val t3 = fakeTrack("local:3", "Three", false)
        val t4 = fakeTrack("ytm:4", "Four", true)
        val t5 = fakeTrack("local:5", "Five", false)

        val items = HomeDiscoveryEngine.buildPlayHistoryItems(
            localTracks = listOf(t1, t3, t5),
            cachedOnline = listOf(t2, t4),
            timestamps = mapOf(
                t1.id to todayMs,
                t2.id to yesterdayMs,
                t3.id to thisWeekMs,
                t4.id to lastWeekMs,
                t5.id to olderMs,
            ),
            favoriteIds = setOf(t2.id),
        )
        assertEquals(5, items.size)
        assertTrue(items.first { it.track.id == t2.id }.track.isFavorite)

        val groups = HomeDiscoveryEngine.groupPlayHistory(
            items = items,
            nowMs = now.toInstant().toEpochMilli(),
            zoneId = zone,
        )
        assertEquals(listOf("Hari ini", "Kemarin", "Minggu ini", "Minggu lalu"), groups.take(4).map { it.label })
        assertEquals(5, groups.size)
    }

    private fun fakeTrack(id: String, title: String, online: Boolean): Track {
        return Track(
            id = id,
            sourceId = if (online) "online:ytmusic" else "local",
            uri = if (online) "astral://ytmusic/track/${id.removePrefix("ytm:")}" else "content://media/$id",
            title = title,
            artist = "Artist",
            album = "Album",
            albumId = "alb:$id",
            durationMs = 180_000L,
            folderPath = if (online) "YouTube Music" else "/Music",
            source = if (online) TrackSource.ONLINE else TrackSource.LOCAL,
        )
    }
}
