package com.fahriadison.astral

import com.fahriadison.astral.core.designsystem.AstralLiquidGlassCapabilities
import com.fahriadison.astral.core.designsystem.shouldUseLowRamProfile
import com.fahriadison.astral.core.source.InnerTubeParser
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AstralV084FeaturesTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun parseBrowseDetail_extractsPlaylistAndArtistDurationsAndRejectsLiveAndPremiere() {
        val playlistJson = """
            {
              "header": {
                "musicResponsiveHeaderRenderer": {
                  "title": { "runs": [ { "text": "Late Night Coding" } ] }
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
                                  "playlistItemData": { "videoId": "vid_fixed" },
                                  "flexColumns": [
                                    {
                                      "musicResponsiveListItemFlexColumnRenderer": {
                                        "text": { "runs": [ { "text": "Live Forever" } ] }
                                      }
                                    },
                                    {
                                      "musicResponsiveListItemFlexColumnRenderer": {
                                        "text": { "runs": [ { "text": "Oasis" } ] }
                                      }
                                    }
                                  ],
                                  "fixedColumns": [
                                    {
                                      "musicResponsiveListItemFixedColumnRenderer": {
                                        "text": { "runs": [ { "text": "\u200E4:36\u200F" } ] }
                                      }
                                    }
                                  ]
                                }
                              },
                              {
                                "musicResponsiveListItemRenderer": {
                                  "playlistItemData": { "videoId": "vid_overlay" },
                                  "flexColumns": [
                                    {
                                      "musicResponsiveListItemFlexColumnRenderer": {
                                        "text": { "runs": [ { "text": "Night Drive" } ] }
                                      }
                                    },
                                    {
                                      "musicResponsiveListItemFlexColumnRenderer": {
                                        "text": { "runs": [ { "text": "Kavinsky" } ] }
                                      }
                                    }
                                  ],
                                  "overlay": {
                                    "musicItemThumbnailOverlayRenderer": {
                                      "thumbnailOverlayTimeStatusRenderer": {
                                        "text": { "simpleText": "3:45" }
                                      }
                                    }
                                  }
                                }
                              },
                              {
                                "musicResponsiveListItemRenderer": {
                                  "playlistItemData": { "videoId": "vid_live" },
                                  "badges": [
                                    {
                                      "liveBadgeRenderer": {
                                        "label": { "runs": [ { "text": "LIVE" } ] }
                                      }
                                    }
                                  ],
                                  "flexColumns": [
                                    {
                                      "musicResponsiveListItemFlexColumnRenderer": {
                                        "text": { "runs": [ { "text": "24/7 Lofi Radio" } ] }
                                      }
                                    },
                                    {
                                      "musicResponsiveListItemFlexColumnRenderer": {
                                        "text": { "runs": [ { "text": "Lofi Girl • LIVE • 10:00" } ] }
                                      }
                                    }
                                  ]
                                }
                              },
                              {
                                "musicResponsiveListItemRenderer": {
                                  "playlistItemData": { "videoId": "vid_premiere" },
                                  "flexColumns": [
                                    {
                                      "musicResponsiveListItemFlexColumnRenderer": {
                                        "text": { "runs": [ { "text": "New Single" } ] }
                                      }
                                    },
                                    {
                                      "musicResponsiveListItemFlexColumnRenderer": {
                                        "text": { "runs": [ { "text": "Artist • Premiere" } ] }
                                      }
                                    }
                                  ],
                                  "overlay": {
                                    "thumbnailOverlayTimeStatusRenderer": {
                                      "style": "UPCOMING",
                                      "text": { "simpleText": "PREMIERE" }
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
        """.trimIndent()

        val detail = InnerTubeParser.parseBrowseDetail(
            browseId = "VLPLtest123",
            root = json.parseToJsonElement(playlistJson) as JsonObject,
        )
        assertEquals(4, detail.tracks.size)
        assertEquals(276_000L, detail.tracks[0].durationMs)
        assertEquals(225_000L, detail.tracks[1].durationMs)
        assertEquals(0L, detail.tracks[2].durationMs)
        assertEquals(0L, detail.tracks[3].durationMs)
    }

    @Test
    fun parseContinuationTracks_handlesTrailingFlexColumnAndSeparateRuns() {
        val continuationJson = """
            {
              "continuationContents": {
                "musicPlaylistShelfContinuation": {
                  "contents": [
                    {
                      "musicResponsiveListItemRenderer": {
                        "playlistItemData": { "videoId": "cont_a" },
                        "flexColumns": [
                          {
                            "musicResponsiveListItemFlexColumnRenderer": {
                              "text": { "runs": [ { "text": "Starlight" } ] }
                            }
                          },
                          {
                            "musicResponsiveListItemFlexColumnRenderer": {
                              "text": { "runs": [ { "text": "Muse" } ] }
                            }
                          },
                          {
                            "musicResponsiveListItemFlexColumnRenderer": {
                              "text": { "runs": [ { "text": "12M plays" }, { "text": "4:00" } ] }
                            }
                          }
                        ]
                      }
                    },
                    {
                      "musicResponsiveListItemRenderer": {
                        "playlistItemData": { "videoId": "cont_b" },
                        "flexColumns": [
                          {
                            "musicResponsiveListItemFlexColumnRenderer": {
                              "text": { "runs": [ { "text": "Marathon" } ] }
                            }
                          },
                          {
                            "musicResponsiveListItemFlexColumnRenderer": {
                              "text": { "runs": [ { "text": "Artist • 1:05:12" } ] }
                            }
                          }
                        ]
                      }
                    }
                  ]
                }
              }
            }
        """.trimIndent()

        val (tracks, _) = InnerTubeParser.parseContinuationTracks(
            root = json.parseToJsonElement(continuationJson) as JsonObject,
            fallbackAlbum = "Test Album",
            fallbackAlbumBrowseId = "MPREb_test",
        )
        assertEquals(2, tracks.size)
        assertEquals(240_000L, tracks[0].durationMs)
        assertEquals(3_912_000L, tracks[1].durationMs)
    }

    @Test
    fun lowRamProfile_scalesCapabilitiesAndCoilBudgetsSafely() {
        assertTrue(shouldUseLowRamProfile(isLowRamDeviceFlag = true, memoryClassMb = 256, totalMemBytes = 4L * 1024L * 1024L * 1024L))
        assertTrue(shouldUseLowRamProfile(isLowRamDeviceFlag = false, memoryClassMb = 128, totalMemBytes = 4L * 1024L * 1024L * 1024L))
        assertTrue(shouldUseLowRamProfile(isLowRamDeviceFlag = false, memoryClassMb = 256, totalMemBytes = 2_800_000_000L))
        assertFalse(shouldUseLowRamProfile(isLowRamDeviceFlag = false, memoryClassMb = 256, totalMemBytes = 6L * 1024L * 1024L * 1024L))

        val normalCaps = AstralLiquidGlassCapabilities(blurSupported = true, isLowRam = false)
        val lowRamCaps = AstralLiquidGlassCapabilities(blurSupported = false, isLowRam = true)
        assertEquals(480, normalCaps.scaleDurationMs(480, minMs = 120))
        assertEquals(168, lowRamCaps.scaleDurationMs(480, minMs = 120))
        assertEquals(120, lowRamCaps.scaleDurationMs(220, minMs = 120))

        assertEquals(0.08, AstralApp.resolveCoilMemoryPercent(isLowRam = true), 0.0001)
        assertEquals(0.15, AstralApp.resolveCoilMemoryPercent(isLowRam = false), 0.0001)
        assertEquals(32L * 1024L * 1024L, AstralApp.resolveCoilDiskCacheBytes(isLowRam = true))
        assertEquals(64L * 1024L * 1024L, AstralApp.resolveCoilDiskCacheBytes(isLowRam = false))
    }
}
