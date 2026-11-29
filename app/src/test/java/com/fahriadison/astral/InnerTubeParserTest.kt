package com.fahriadison.astral

import com.fahriadison.astral.core.model.YtBrowseKind
import com.fahriadison.astral.core.source.InnerTubeParser
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InnerTubeParserTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun parseSearchPage_extractsTracksArtistsAlbumsAndPlaylistsWithUpscaledArt() {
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
                                  "contents": [
                                    {
                                      "musicResponsiveListItemRenderer": {
                                        "playlistItemData": { "videoId": "vid001" },
                                        "flexColumns": [
                                          {
                                            "musicResponsiveListItemFlexColumnRenderer": {
                                              "text": { "runs": [{ "text": "Starlight Echo" }] }
                                            }
                                          },
                                          {
                                            "musicResponsiveListItemFlexColumnRenderer": {
                                              "text": {
                                                "runs": [
                                                  {
                                                    "text": "Solaris",
                                                    "navigationEndpoint": {
                                                      "browseEndpoint": {
                                                        "browseId": "UCsolaris",
                                                        "browseEndpointContextSupportedConfigs": {
                                                          "browseEndpointContextMusicConfig": { "pageType": "MUSIC_PAGE_TYPE_ARTIST" }
                                                        }
                                                      }
                                                    }
                                                  },
                                                  { "text": " • " },
                                                  {
                                                    "text": "Nebula LP",
                                                    "navigationEndpoint": {
                                                      "browseEndpoint": {
                                                        "browseId": "MPREb_nebula",
                                                        "browseEndpointContextSupportedConfigs": {
                                                          "browseEndpointContextMusicConfig": { "pageType": "MUSIC_PAGE_TYPE_ALBUM" }
                                                        }
                                                      }
                                                    }
                                                  },
                                                  { "text": " • 3:45" }
                                                ]
                                              }
                                            }
                                          }
                                        ],
                                        "thumbnail": {
                                          "musicThumbnailRenderer": {
                                            "thumbnail": {
                                              "thumbnails": [{ "url": "https://lh3.googleusercontent.com/cover=w120-h120" }]
                                            }
                                          }
                                        }
                                      }
                                    },
                                    {
                                      "musicResponsiveListItemRenderer": {
                                        "navigationEndpoint": {
                                          "browseEndpoint": {
                                            "browseId": "MPREb_nebula",
                                            "browseEndpointContextSupportedConfigs": {
                                              "browseEndpointContextMusicConfig": { "pageType": "MUSIC_PAGE_TYPE_ALBUM" }
                                            }
                                          }
                                        },
                                        "flexColumns": [
                                          { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "Nebula LP" }] } } },
                                          { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "Album • Solaris • 2025" }] } } }
                                        ]
                                      }
                                    },
                                    {
                                      "musicResponsiveListItemRenderer": {
                                        "navigationEndpoint": {
                                          "browseEndpoint": {
                                            "browseId": "VLPL_mix",
                                            "browseEndpointContextSupportedConfigs": {
                                              "browseEndpointContextMusicConfig": { "pageType": "MUSIC_PAGE_TYPE_PLAYLIST" }
                                            }
                                          }
                                        },
                                        "flexColumns": [
                                          { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "Late Night Mix" }] } } },
                                          { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "Playlist • Astral" }] } } }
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
        assertEquals(1, page.tracks.size)
        val track = page.tracks.single()
        assertEquals("ytm:vid001", track.id)
        assertEquals("astral://ytmusic/track/vid001", track.uri)
        assertEquals("Starlight Echo", track.title)
        assertEquals("Solaris", track.artist)
        assertEquals("Nebula LP", track.album)
        assertEquals("UCsolaris", track.artistBrowseId)
        assertEquals("MPREb_nebula", track.albumBrowseId)
        assertEquals(225_000L, track.durationMs)
        assertEquals("https://lh3.googleusercontent.com/cover=w544-h544", track.artworkUri)

        assertEquals(1, page.albums.size)
        assertEquals("MPREb_nebula", page.albums.single().browseId)
        assertEquals(1, page.playlists.size)
        assertEquals("VLPL_mix", page.playlists.single().browseId)
    }

    @Test
    fun parseWatchQueue_prefersAtvAudioCounterpartOverMusicVideo() {
        val raw = """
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
                                        "playlistPanelVideoWrapperRenderer": {
                                          "primaryRenderer": {
                                            "playlistPanelVideoRenderer": {
                                              "videoId": "omvVid1",
                                              "title": { "runs": [{ "text": "Track MV" }] },
                                              "lengthText": { "runs": [{ "text": "4:00" }] },
                                              "longBylineText": { "runs": [{ "text": "Artist A" }] },
                                              "navigationEndpoint": {
                                                "watchEndpoint": {
                                                  "videoId": "omvVid1",
                                                  "watchEndpointMusicSupportedConfigs": {
                                                    "watchEndpointMusicConfig": { "musicVideoType": "MUSIC_VIDEO_TYPE_OMV" }
                                                  }
                                                }
                                              }
                                            }
                                          },
                                          "counterpart": [
                                            {
                                              "counterpartRenderer": {
                                                "playlistPanelVideoRenderer": {
                                                  "videoId": "atvVid1",
                                                  "title": { "runs": [{ "text": "Track Audio" }] },
                                                  "lengthText": { "runs": [{ "text": "3:50" }] },
                                                  "longBylineText": { "runs": [{ "text": "Artist A" }] },
                                                  "navigationEndpoint": {
                                                    "watchEndpoint": {
                                                      "videoId": "atvVid1",
                                                      "watchEndpointMusicSupportedConfigs": {
                                                        "watchEndpointMusicConfig": { "musicVideoType": "MUSIC_VIDEO_TYPE_ATV" }
                                                      }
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
                          }
                        }
                      ]
                    }
                  }
                }
              }
            }
        """.trimIndent()

        val queue = InnerTubeParser.parseWatchQueue(json.parseToJsonElement(raw).jsonObject)
        assertEquals(1, queue.size)
        assertEquals("ytm:atvVid1", queue.single().id)
        assertEquals("Track Audio", queue.single().title)
        assertEquals(230_000L, queue.single().durationMs)
    }

    @Test
    fun parseBrowseDetailAndContinuation_extractsAlbumBackingIdAndTokens() {
        val albumRaw = """
            {
              "header": {
                "musicResponsiveHeaderRenderer": {
                  "title": { "runs": [{ "text": "Orbital Album" }] },
                  "subtitle": { "runs": [{ "text": "Album • 2024" }] },
                  "straplineTextOne": { "runs": [{ "text": "Orbital Artist" }] },
                  "buttons": [
                    {
                      "musicPlayButtonRenderer": {
                        "playNavigationEndpoint": {
                          "watchPlaylistEndpoint": { "playlistId": "OLAK5uy_backing99" }
                        }
                      }
                    }
                  ]
                }
              },
              "contents": {
                "twoColumnBrowseResultsRenderer": {
                  "secondaryContents": {
                    "sectionListRenderer": {
                      "contents": [
                        {
                          "musicPlaylistShelfRenderer": {
                            "contents": [
                              {
                                "musicResponsiveListItemRenderer": {
                                  "playlistItemData": { "videoId": "t1" },
                                  "flexColumns": [
                                    { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "Opening Track" }] } } }
                                  ],
                                  "fixedColumns": [
                                    { "musicResponsiveListItemFixedColumnRenderer": { "text": { "runs": [{ "text": "2:30" }] } } }
                                  ]
                                }
                              },
                              {
                                "continuationItemRenderer": {
                                  "continuationEndpoint": {
                                    "continuationCommand": { "token": "CONT_TOKEN_2" }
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
            }
        """.trimIndent()

        val albumJson = json.parseToJsonElement(albumRaw).jsonObject
        assertEquals("OLAK5uy_backing99", InnerTubeParser.parseAlbumBackingPlaylistId(albumJson))

        val detail = InnerTubeParser.parseBrowseDetail("MPREb_orbital", albumJson)
        assertEquals(YtBrowseKind.ALBUM, detail.kind)
        assertEquals("Orbital Album", detail.title)
        assertEquals("CONT_TOKEN_2", detail.continuationToken)
        assertEquals(1, detail.tracks.size)
        assertEquals("Orbital Artist", detail.tracks.single().artist)
        assertEquals("Orbital Album", detail.tracks.single().album)
        assertEquals(150_000L, detail.tracks.single().durationMs)

        val contRaw = """
            {
              "onResponseReceivedActions": [
                {
                  "appendContinuationItemsAction": {
                    "continuationItems": [
                      {
                        "musicResponsiveListItemRenderer": {
                          "playlistItemData": { "videoId": "t2" },
                          "flexColumns": [
                            { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "Second Track" }] } } },
                            { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "Orbital Artist • 3:10" }] } } }
                          ]
                        }
                      }
                    ]
                  }
                }
              ]
            }
        """.trimIndent()
        val (contTracks, nextToken) = InnerTubeParser.parseContinuationTracks(
            json.parseToJsonElement(contRaw).jsonObject,
            fallbackAlbum = "Orbital Album",
            fallbackAlbumBrowseId = "MPREb_orbital",
        )
        assertNull(nextToken)
        assertEquals(1, contTracks.size)
        assertEquals("ytm:t2", contTracks.single().id)
        assertEquals("Orbital Album", contTracks.single().album)
        assertEquals("MPREb_orbital", contTracks.single().albumBrowseId)
    }

    @Test
    fun parseIndonesianLocaleDotDurations_acrossSearchBrowseFixedOverlayAndA11y() {
        assertEquals(268_000L, InnerTubeParser.parseDurationTextToMs("4.28"))
        assertEquals(181_000L, InnerTubeParser.parseDurationTextToMs("3.01"))
        assertEquals(3_725_000L, InnerTubeParser.parseDurationTextToMs("1.02.05"))
        assertEquals(268_000L, InnerTubeParser.parseDurationMsFromSubtitle("Lagu • Artis • 4.28"))
        assertEquals(0L, InnerTubeParser.parseDurationMsFromSubtitle("Lagu • LIVE • 4.28"))

        val searchIdJson = """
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
                                  "contents": [
                                    {
                                      "musicResponsiveListItemRenderer": {
                                        "playlistItemData": { "videoId": "id_vid_1" },
                                        "flexColumns": [
                                          { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "Senja" }] } } },
                                          {
                                            "musicResponsiveListItemFlexColumnRenderer": {
                                              "text": {
                                                "runs": [
                                                  { "text": "Lagu" },
                                                  { "text": " • " },
                                                  { "text": "Nadhif" },
                                                  { "text": " • " },
                                                  { "text": "4.28" }
                                                ]
                                              }
                                            }
                                          }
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
        val searchPage = InnerTubeParser.parseSearchPage(json.parseToJsonElement(searchIdJson).jsonObject)
        assertEquals(1, searchPage.tracks.size)
        assertEquals(268_000L, searchPage.tracks.single().durationMs)
        assertEquals("Nadhif", searchPage.tracks.single().artist)

        val playlistIdJson = """
            {
              "header": {
                "musicResponsiveHeaderRenderer": {
                  "title": { "runs": [{ "text": "Musik Santai ID" }] }
                }
              },
              "contents": {
                "twoColumnBrowseResultsRenderer": {
                  "secondaryContents": {
                    "sectionListRenderer": {
                      "contents": [
                        {
                          "musicPlaylistShelfRenderer": {
                            "contents": [
                              {
                                "musicResponsiveListItemRenderer": {
                                  "playlistItemData": { "videoId": "pl_fixed_dot" },
                                  "flexColumns": [
                                    { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "Pagi" }] } } },
                                    { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "1,1 rb x diputar" }] } } }
                                  ],
                                  "fixedColumns": [
                                    { "musicResponsiveListItemFixedColumnRenderer": { "text": { "runs": [{ "text": "3.01" }] } } }
                                  ]
                                }
                              },
                              {
                                "musicResponsiveListItemRenderer": {
                                  "playlistItemData": { "videoId": "pl_overlay_dot" },
                                  "flexColumns": [
                                    { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "Hujan" }] } } },
                                    { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "Raisa" }] } } }
                                  ],
                                  "overlay": {
                                    "musicItemThumbnailOverlayRenderer": {
                                      "thumbnailOverlayTimeStatusRenderer": {
                                        "text": { "simpleText": "4.28" }
                                      }
                                    }
                                  }
                                }
                              },
                              {
                                "musicResponsiveListItemRenderer": {
                                  "playlistItemData": { "videoId": "pl_a11y_dot" },
                                  "flexColumns": [
                                    { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "Malam" }] } } },
                                    { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "Tulus" }] } } }
                                  ],
                                  "fixedColumns": [
                                    {
                                      "musicResponsiveListItemFixedColumnRenderer": {
                                        "text": {
                                          "runs": [{ "text": "-" }],
                                          "accessibility": { "accessibilityData": { "label": "Durasi 3.01" } }
                                        }
                                      }
                                    }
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
            }
        """.trimIndent()
        val detail = InnerTubeParser.parseBrowseDetail(
            "VLPL_id_dot",
            json.parseToJsonElement(playlistIdJson).jsonObject,
        )
        assertEquals(3, detail.tracks.size)
        assertEquals(181_000L, detail.tracks[0].durationMs)
        assertEquals(268_000L, detail.tracks[1].durationMs)
        assertEquals(181_000L, detail.tracks[2].durationMs)
    }

    @Test
    fun upscaleArtworkUrl_upgradesGoogleSizesAndPreservesNonGoogleUrls() {
        assertEquals(
            "https://lh3.googleusercontent.com/abc=w720-h720-l90-rj",
            InnerTubeParser.upscaleArtworkUrl("https://lh3.googleusercontent.com/abc=w120-h120-l90-rj", 720),
        )
        assertEquals(
            "https://yt3.ggpht.com/avatar=s480",
            InnerTubeParser.upscaleArtworkUrl("https://yt3.ggpht.com/avatar=s60", 480),
        )
        assertEquals(
            "https://i.ytimg.com/vi/abc/hqdefault.jpg",
            InnerTubeParser.upscaleArtworkUrl("https://i.ytimg.com/vi/abc/hqdefault.jpg", 720),
        )
    }
}
