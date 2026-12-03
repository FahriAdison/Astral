package com.fahriadison.astral.core.source

import com.fahriadison.astral.core.database.OnlineTrackEntity
import com.fahriadison.astral.core.model.AudioSpec
import com.fahriadison.astral.core.model.Track
import com.fahriadison.astral.core.model.TrackSource
import com.fahriadison.astral.core.model.YtBrowseDetail
import com.fahriadison.astral.core.model.YtBrowseKind
import com.fahriadison.astral.core.model.YtHomeShelf
import com.fahriadison.astral.core.model.YtSearchFilter
import com.fahriadison.astral.core.model.YtSearchPage
import com.fahriadison.astral.core.model.YtShelfItem
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.net.URLDecoder
import java.util.IdentityHashMap
import java.util.Locale

object InnerTubeParser {

    fun shelfItemToTrack(item: YtShelfItem): Track? {
        val vid = item.videoId ?: return null
        val parsedArtist = cleanArtistFromSubtitle(item.subtitle).ifBlank { "YouTube Music" }
        return buildYtTrack(
            videoId = vid,
            title = item.title,
            artist = parsedArtist,
            album = "YouTube Music",
            artworkUrl = item.artworkUrl,
            durationMs = item.durationMs,
            artistBrowseId = item.artistBrowseId,
            albumBrowseId = item.albumBrowseId,
            isVideo = item.isVideo,
        )
    }

    fun parseHomeShelves(root: JsonObject): Pair<List<YtHomeShelf>, String?> {
        val sections = root.obj("contents")
            .obj("singleColumnBrowseResultsRenderer")
            .arr("tabs")
            ?.firstOrNull()
            .obj("tabRenderer")
            .obj("content")
            .obj("sectionListRenderer")
            .arr("contents")
            ?: root.obj("continuationContents")
                .obj("sectionListContinuation")
                .arr("contents")
                .orEmpty()

        val shelves = sections.mapNotNull { section ->
            section.obj("musicCarouselShelfRenderer")?.let(::parseCarouselShelf)
                ?: section.obj("musicShelfRenderer")?.let(::parsePlainShelf)
                ?: section.obj("musicCardShelfRenderer")?.let(::parseCardHomeShelf)
        }
        return shelves to extractContinuationToken(root)
    }

    private fun parseCardHomeShelf(card: JsonObject): YtHomeShelf? {
        val primary = parseCardShelf(card)
        val subItems = card.arr("contents").orEmpty().mapNotNull { row ->
            parseResponsiveShelfItem(row.obj("musicResponsiveListItemRenderer"))
        }
        val combined = (listOfNotNull(primary) + subItems).distinctBy { it.id }
        if (combined.isEmpty()) return null
        val title = card.obj("header")
            .obj("musicCardShelfHeaderBasicRenderer")
            .obj("title")
            .runsText()
            .ifBlank { primary?.title ?: "Rekomendasi" }
        return YtHomeShelf(
            title = title,
            items = combined,
            isListLayout = false,
        )
    }

    fun parseSearchPage(root: JsonObject): YtSearchPage {
        val tracks = LinkedHashMap<String, Track>()
        val videos = LinkedHashMap<String, Track>()
        val albums = LinkedHashMap<String, YtShelfItem>()
        val artists = LinkedHashMap<String, YtShelfItem>()
        val playlists = LinkedHashMap<String, YtShelfItem>()

        // Preserve top artist attribution for compact track rows inside an artist card shelf.
        val cardArtistHints = IdentityHashMap<JsonObject, Pair<String, String?>>()
        collectRenderers(root, "musicCardShelfRenderer").forEach { card ->
            val endpoint = card.obj("onTap").obj("browseEndpoint")
            val pageType = pageTypeOf(endpoint)
            if (endpoint != null && "ARTIST" in pageType) {
                val artistName = card.obj("title").runsText().takeIf { it.isNotBlank() }
                val artistId = endpoint.str("browseId")
                if (artistName != null) {
                    collectRenderers(card, "musicResponsiveListItemRenderer").forEach { row ->
                        cardArtistHints[row] = artistName to artistId
                    }
                }
            }
        }

        val sectionContents = root.obj("contents")
            .obj("tabbedSearchResultsRenderer")
            .arr("tabs")
            ?.firstOrNull()
            .obj("tabRenderer")
            .obj("content")
            .obj("sectionListRenderer")
            .arr("contents")

        if (!sectionContents.isNullOrEmpty()) {
            sectionContents.forEach { section ->
                section.obj("musicCardShelfRenderer")?.let { card ->
                    parseCardShelf(card)?.let { item ->
                        routeSearchShelfItem(item, tracks, videos, albums, artists, playlists)
                    }
                    collectRenderers(card, "musicResponsiveListItemRenderer").forEach { row ->
                        parseSearchRowIntoBuckets(
                            row = row,
                            shelfTitleLower = "",
                            filter = YtSearchFilter.ALL,
                            artistHint = cardArtistHints[row],
                            tracks = tracks,
                            videos = videos,
                            albums = albums,
                            artists = artists,
                            playlists = playlists,
                        )
                    }
                }
                section.obj("musicShelfRenderer")?.let { shelf ->
                    val shelfTitleLower = shelf.obj("title").runsText().lowercase(Locale.ROOT)
                    shelf.arr("contents").orEmpty().forEach { rowWrap ->
                        val row = rowWrap.obj("musicResponsiveListItemRenderer") ?: return@forEach
                        parseSearchRowIntoBuckets(
                            row = row,
                            shelfTitleLower = shelfTitleLower,
                            filter = YtSearchFilter.ALL,
                            artistHint = cardArtistHints[row],
                            tracks = tracks,
                            videos = videos,
                            albums = albums,
                            artists = artists,
                            playlists = playlists,
                        )
                    }
                }
            }
        } else {
            collectRenderers(root, "musicCardShelfRenderer").forEach { card ->
                parseCardShelf(card)?.let { item ->
                    routeSearchShelfItem(item, tracks, videos, albums, artists, playlists)
                }
            }
            collectRenderers(root, "musicResponsiveListItemRenderer").forEach { row ->
                parseSearchRowIntoBuckets(
                    row = row,
                    shelfTitleLower = "",
                    filter = YtSearchFilter.ALL,
                    artistHint = cardArtistHints[row],
                    tracks = tracks,
                    videos = videos,
                    albums = albums,
                    artists = artists,
                    playlists = playlists,
                )
            }
        }

        return YtSearchPage(
            tracks = tracks.values.toList(),
            videos = videos.values.toList(),
            albums = albums.values.toList(),
            artists = artists.values.toList(),
            playlists = playlists.values.toList(),
            continuationToken = extractContinuationToken(root),
        )
    }

    fun parseSearchContinuation(
        root: JsonObject,
        filter: YtSearchFilter = YtSearchFilter.ALL,
    ): YtSearchPage {
        val tracks = LinkedHashMap<String, Track>()
        val videos = LinkedHashMap<String, Track>()
        val albums = LinkedHashMap<String, YtShelfItem>()
        val artists = LinkedHashMap<String, YtShelfItem>()
        val playlists = LinkedHashMap<String, YtShelfItem>()

        val shelfCont = root.obj("continuationContents").obj("musicShelfContinuation")
        val shelfTitleLower = shelfCont.obj("title").runsText().lowercase(Locale.ROOT)
        val rows = shelfCont?.arr("contents")
            ?.mapNotNull { it.obj("musicResponsiveListItemRenderer") }
            ?: collectRenderers(root, "musicResponsiveListItemRenderer")

        rows.forEach { row ->
            parseSearchRowIntoBuckets(
                row = row,
                shelfTitleLower = shelfTitleLower,
                filter = filter,
                artistHint = null,
                tracks = tracks,
                videos = videos,
                albums = albums,
                artists = artists,
                playlists = playlists,
            )
        }

        return YtSearchPage(
            tracks = tracks.values.toList(),
            videos = videos.values.toList(),
            albums = albums.values.toList(),
            artists = artists.values.toList(),
            playlists = playlists.values.toList(),
            continuationToken = extractContinuationToken(root),
        )
    }

    fun parseSearchSuggestions(root: JsonObject): List<String> {
        val suggestionNodes = root.arr("contents")
            .orEmpty()
            .flatMap { section ->
                section.obj("searchSuggestionsSectionRenderer")
                    .arr("contents")
                    .orEmpty()
                    .mapNotNull { it.obj("searchSuggestionRenderer") }
            }
            .ifEmpty { collectRenderers(root, "searchSuggestionRenderer") }

        val out = LinkedHashMap<String, String>()
        suggestionNodes.forEach { node ->
            val text = node.obj("suggestion").runsText().trim()
            if (text.isNotEmpty()) {
                out.putIfAbsent(text.lowercase(Locale.ROOT), text)
            }
        }
        return out.values.take(10)
    }

    private fun routeSearchShelfItem(
        item: YtShelfItem,
        tracks: LinkedHashMap<String, Track>,
        videos: LinkedHashMap<String, Track>,
        albums: LinkedHashMap<String, YtShelfItem>,
        artists: LinkedHashMap<String, YtShelfItem>,
        playlists: LinkedHashMap<String, YtShelfItem>,
    ) {
        when {
            item.kind == YtBrowseKind.ALBUM && item.browseId != null ->
                albums.putIfAbsent(item.browseId, item)
            item.kind == YtBrowseKind.ARTIST && item.browseId != null ->
                artists.putIfAbsent(item.browseId, item)
            item.kind == YtBrowseKind.PLAYLIST && item.browseId != null ->
                playlists.putIfAbsent(item.browseId, item)
            item.videoId != null ->
                shelfItemToTrack(item)?.let { t ->
                    if (t.isVideo) videos.putIfAbsent(t.id, t) else tracks.putIfAbsent(t.id, t)
                }
        }
    }

    private fun parseSearchRowIntoBuckets(
        row: JsonObject,
        shelfTitleLower: String,
        filter: YtSearchFilter,
        artistHint: Pair<String, String?>?,
        tracks: LinkedHashMap<String, Track>,
        videos: LinkedHashMap<String, Track>,
        albums: LinkedHashMap<String, YtShelfItem>,
        artists: LinkedHashMap<String, YtShelfItem>,
        playlists: LinkedHashMap<String, YtShelfItem>,
    ) {
        val browseItem = parseResponsiveBrowseItem(row)
        if (browseItem != null) {
            when (browseItem.kind) {
                YtBrowseKind.ALBUM -> browseItem.browseId?.let { albums.putIfAbsent(it, browseItem) }
                YtBrowseKind.ARTIST -> browseItem.browseId?.let { artists.putIfAbsent(it, browseItem) }
                YtBrowseKind.PLAYLIST -> browseItem.browseId?.let { playlists.putIfAbsent(it, browseItem) }
                else -> Unit
            }
            return
        }
        val forceVideoFromShelf = filter == YtSearchFilter.VIDEOS ||
            "video" in shelfTitleLower
        val parsedTrack = parseResponsiveTrack(
            renderer = row,
            fallbackArtist = artistHint?.first,
            fallbackArtistBrowseId = artistHint?.second,
            forceVideoFromShelf = forceVideoFromShelf,
        ) ?: return
        if (parsedTrack.isVideo) {
            videos.putIfAbsent(parsedTrack.id, parsedTrack)
        } else {
            tracks.putIfAbsent(parsedTrack.id, parsedTrack)
        }
    }

    fun parseWatchQueue(root: JsonObject): List<Track> {
        val replacements = HashMap<String, JsonObject>()
        val skippedIds = HashSet<String>()

        for (wrapper in collectRenderers(root, "playlistPanelVideoWrapperRenderer")) {
            val primary = wrapper.obj("primaryRenderer").obj("playlistPanelVideoRenderer") ?: continue
            val counterparts = wrapper.arr("counterpart")
                .orEmpty()
                .mapNotNull { it.obj("counterpartRenderer").obj("playlistPanelVideoRenderer") }
            val candidates = listOf(primary) + counterparts
            val preferredAudio = candidates.firstOrNull { row ->
                musicVideoTypeOf(row) == "MUSIC_VIDEO_TYPE_ATV"
            } ?: continue
            val primaryId = primary.str("videoId") ?: continue
            replacements[primaryId] = preferredAudio
            candidates.filter { it !== primary }.mapNotNullTo(skippedIds) { it.str("videoId") }
        }

        val out = LinkedHashMap<String, Track>()
        collectRenderers(root, "playlistPanelVideoRenderer").forEach { row ->
            val vid = row.str("videoId") ?: return@forEach
            if (vid in skippedIds) return@forEach
            val target = replacements[vid] ?: row
            parsePanelVideoRenderer(target)?.let { out.putIfAbsent(it.id, it) }
        }
        return out.values.toList()
    }

    fun parseAlbumBackingPlaylistId(root: JsonObject): String? {
        val header = HEADER_RENDERERS.firstNotNullOfOrNull { collectRenderers(root, it).firstOrNull() }
        if (header != null) {
            collectRenderers(header, "musicPlayButtonRenderer").firstNotNullOfOrNull { btn ->
                extractPlaylistIdFromEndpoint(btn.obj("playNavigationEndpoint"))
            }?.let { return it }
            collectRenderers(header, "buttonRenderer").firstNotNullOfOrNull { btn ->
                extractPlaylistIdFromEndpoint(btn.obj("navigationEndpoint"))
            }?.let { return it }
        }
        val canonical = root.obj("microformat").obj("microformatDataRenderer").str("urlCanonical")
            ?: return null
        return canonical.substringAfter("list=", missingDelimiterValue = "")
            .substringBefore('&')
            .takeIf { it.isNotBlank() }
    }

    fun parseBrowseDetail(browseId: String, root: JsonObject): YtBrowseDetail {
        val header = HEADER_RENDERERS.firstNotNullOfOrNull { collectRenderers(root, it).firstOrNull() }
            ?: root["header"]?.let { h ->
                h.obj("musicImmersiveHeaderRenderer") ?: h.obj("musicVisualHeaderRenderer")
            }

        val kind = when {
            browseId.startsWith("UC") -> YtBrowseKind.ARTIST
            browseId.startsWith("MPRE") -> YtBrowseKind.ALBUM
            browseId.startsWith("VL") || browseId.startsWith("PL") || browseId.startsWith("OLAK") -> YtBrowseKind.PLAYLIST
            else -> YtBrowseKind.OTHER
        }

        val title = header.obj("title").runsText().ifBlank {
            if (kind == YtBrowseKind.ARTIST) "Artis" else "Koleksi"
        }

        val subtitle = when (kind) {
            YtBrowseKind.ARTIST -> extractSubscriberCount(header) ?: "Artis YouTube Music"
            else -> listOf("straplineTextOne", "subtitle")
                .map { header.obj(it).runsText() }
                .filter { it.isNotBlank() }
                .distinct()
                .joinToString(" · ")
        }

        val artworkUrl = upscaleArtworkUrl(extractHeaderArtwork(header), 720)
        val description = extractDescription(root)

        val fallbackArtist = if (kind == YtBrowseKind.ARTIST || kind == YtBrowseKind.ALBUM) {
            extractPageArtist(header, title, kind)
        } else {
            null to null
        }
        val fallbackAlbum = if (kind == YtBrowseKind.ALBUM) title else null
        val fallbackAlbumId = if (kind == YtBrowseKind.ALBUM) browseId else null

        val tracks = LinkedHashMap<String, Track>()
        val shelves = ArrayList<YtHomeShelf>()

        if (kind == YtBrowseKind.ARTIST) {
            val sections = root.obj("contents")
                .obj("singleColumnBrowseResultsRenderer")
                .arr("tabs")
                ?.firstOrNull()
                .obj("tabRenderer")
                .obj("content")
                .obj("sectionListRenderer")
                .arr("contents")
                .orEmpty()

            sections.forEach { section ->
                val musicShelves = section.obj("musicShelfRenderer")?.let(::listOf)
                    ?: collectRenderers(section, "musicShelfRenderer")
                musicShelves.forEach { shelf ->
                    shelf.arr("contents").orEmpty().forEach { row ->
                        parseResponsiveTrack(
                            renderer = row.obj("musicResponsiveListItemRenderer"),
                            fallbackArtist = fallbackArtist.first ?: title,
                            fallbackArtistBrowseId = fallbackArtist.second ?: browseId,
                        )?.let { tracks.putIfAbsent(it.id, it) }
                    }
                }
                val carousels = section.obj("musicCarouselShelfRenderer")?.let(::listOf)
                    ?: collectRenderers(section, "musicCarouselShelfRenderer")
                carousels.forEach { carousel ->
                    parseCarouselShelf(carousel)?.let { parsed ->
                        if (parsed.items.isNotEmpty()) shelves.add(parsed)
                    }
                }
            }
            if (tracks.isEmpty()) {
                collectRenderers(root, "musicShelfRenderer").forEach { shelf ->
                    shelf.arr("contents").orEmpty().forEach { row ->
                        parseResponsiveTrack(
                            renderer = row.obj("musicResponsiveListItemRenderer"),
                            fallbackArtist = fallbackArtist.first ?: title,
                            fallbackArtistBrowseId = fallbackArtist.second ?: browseId,
                        )?.let { tracks.putIfAbsent(it.id, it) }
                    }
                }
            }
        } else {
            val playlistShelf = collectRenderers(root, "musicPlaylistShelfRenderer").firstOrNull()
                ?: root.obj("continuationContents").obj("musicPlaylistShelfContinuation")
                ?: collectRenderers(root, "musicShelfRenderer").firstOrNull()
            val container: JsonElement = playlistShelf ?: root

            collectRenderers(container, "musicResponsiveListItemRenderer").forEach { row ->
                parseResponsiveTrack(
                    renderer = row,
                    fallbackArtist = fallbackArtist.first,
                    fallbackArtistBrowseId = fallbackArtist.second,
                    fallbackAlbum = fallbackAlbum,
                    fallbackAlbumBrowseId = fallbackAlbumId,
                    fallbackArtwork = artworkUrl,
                )?.let { tracks.putIfAbsent(it.id, it) }
            }
            if (tracks.isEmpty()) {
                collectRenderers(container, "playlistPanelVideoRenderer").forEach { row ->
                    parsePanelVideoRenderer(row)?.let { tracks.putIfAbsent(it.id, it) }
                }
            }
        }

        val radioTarget = extractHeaderWatchTarget(header, "startRadioButton")
            ?: extractHeaderPlaylistTarget(header)

        return YtBrowseDetail(
            browseId = browseId,
            title = title,
            subtitle = subtitle,
            artworkUrl = artworkUrl,
            kind = kind,
            description = description,
            subscriberCountText = extractSubscriberCount(header),
            radioPlaylistId = radioTarget?.first,
            radioVideoId = radioTarget?.second,
            tracks = tracks.values.toList(),
            shelves = shelves,
            continuationToken = extractContinuationToken(root),
        )
    }

    fun parseContinuationTracks(
        root: JsonObject,
        fallbackAlbum: String? = null,
        fallbackAlbumBrowseId: String? = null,
    ): Pair<List<Track>, String?> {
        val out = LinkedHashMap<String, Track>()
        collectRenderers(root, "musicResponsiveListItemRenderer").forEach { row ->
            parseResponsiveTrack(
                renderer = row,
                fallbackAlbum = fallbackAlbum,
                fallbackAlbumBrowseId = fallbackAlbumBrowseId,
            )?.let { out.putIfAbsent(it.id, it) }
        }
        if (out.isEmpty()) {
            collectRenderers(root, "playlistPanelVideoRenderer").forEach { row ->
                parsePanelVideoRenderer(row)?.let { out.putIfAbsent(it.id, it) }
            }
        }
        return out.values.toList() to extractContinuationToken(root)
    }

    private fun parseCarouselShelf(carousel: JsonObject): YtHomeShelf? {
        val header = carousel.obj("header").obj("musicCarouselShelfBasicHeaderRenderer")
        val title = header.obj("title").runsText()
        val strapline = header.obj("strapline").runsText()
        val contents = carousel.arr("contents").orEmpty()
        val parsed = contents.mapNotNull { item ->
            parseTwoRowItem(item.obj("musicTwoRowItemRenderer"))
                ?: parseResponsiveShelfItem(item.obj("musicResponsiveListItemRenderer"))
        }
        if (parsed.isEmpty()) return null
        val isList = contents.firstOrNull().obj("musicResponsiveListItemRenderer") != null ||
            title.equals("Listen again", ignoreCase = true) ||
            title.contains("quick pick", ignoreCase = true)
        return YtHomeShelf(
            title = title.ifBlank { "YouTube Music" },
            subtitle = strapline,
            items = parsed,
            isListLayout = isList && parsed.firstOrNull()?.videoId != null,
        )
    }

    private fun parsePlainShelf(shelf: JsonObject): YtHomeShelf? {
        val title = shelf.obj("title").runsText()
        val items = shelf.arr("contents").orEmpty().mapNotNull { row ->
            parseResponsiveShelfItem(row.obj("musicResponsiveListItemRenderer"))
        }
        if (items.isEmpty()) return null
        return YtHomeShelf(
            title = title.ifBlank { "YouTube Music" },
            items = items,
            isListLayout = true,
        )
    }

    private fun parseTwoRowItem(renderer: JsonObject?): YtShelfItem? {
        if (renderer == null) return null
        val title = renderer.obj("title").runsText()
        if (title.isBlank()) return null

        val endpoint = renderer.obj("navigationEndpoint")
        val browseEp = endpoint.obj("browseEndpoint")
        val rawBrowseId = browseEp.str("browseId")
        val watchEp = endpoint.obj("watchEndpoint")
        val watchPlaylistEp = endpoint.obj("watchPlaylistEndpoint")

        val videoId = watchEp.str("videoId")
            ?: rawBrowseId?.takeIf { it.startsWith("MPED") }?.removePrefix("MPED")
        val browseId = rawBrowseId?.takeUnless { it.startsWith("MPED") }
        val playlistId = watchEp.str("playlistId") ?: watchPlaylistEp.str("playlistId")

        if (videoId == null && browseId == null && playlistId == null) return null

        val pageType = pageTypeOf(browseEp)
        val kind = when {
            "ALBUM" in pageType || browseId?.startsWith("MPRE") == true -> YtBrowseKind.ALBUM
            "ARTIST" in pageType || browseId?.startsWith("UC") == true -> YtBrowseKind.ARTIST
            "PLAYLIST" in pageType || browseId?.startsWith("VL") == true || browseId?.startsWith("PL") == true -> YtBrowseKind.PLAYLIST
            playlistId != null && videoId == null -> YtBrowseKind.RADIO
            videoId != null -> YtBrowseKind.TRACK
            else -> YtBrowseKind.OTHER
        }

        val thumbnails = renderer.obj("thumbnailRenderer")
            .obj("musicThumbnailRenderer")
            .obj("thumbnail")
            .arr("thumbnails")
        val subtitle = renderer.obj("subtitle").runsText()
        val durationMs = parseDurationMsFromSubtitle(subtitle)
            .takeIf { it > 0L }
            ?: parseDurationMsFromOverlay(renderer)
        val isVideo = kind == YtBrowseKind.TRACK && (thumbnails.isWidescreen() || renderer.str("aspectRatio")?.contains("16_9") == true)

        return YtShelfItem(
            id = "shelf:${videoId ?: browseId ?: playlistId ?: title}",
            title = title,
            subtitle = subtitle,
            artworkUrl = upscaleArtworkUrl(thumbnails.bestUrl(), 480),
            videoId = videoId,
            browseId = browseId,
            playlistId = playlistId,
            kind = kind,
            durationMs = durationMs,
            isVideo = isVideo,
        )
    }

    private fun parseCardShelf(card: JsonObject): YtShelfItem? {
        val title = card.obj("title").runsText()
        if (title.isBlank()) return null
        val onTap = card.obj("onTap")
        val watchEp = onTap.obj("watchEndpoint")
        val browseEp = onTap.obj("browseEndpoint")
            ?: card.obj("title").arr("runs")?.firstOrNull().obj("navigationEndpoint").obj("browseEndpoint")
        val videoId = watchEp.str("videoId")
        val browseId = browseEp.str("browseId")
        if (videoId == null && browseId == null) return null

        val pageType = pageTypeOf(browseEp)
        if ("NON_MUSIC_AUDIO_TRACK" in pageType) return null

        val subtitleRuns = card.obj("subtitle").arr("runs").orEmpty()
        val subtitle = subtitleRuns.joinToString("") { it.str("text").orEmpty() }
            .ifBlank { card.obj("subtitle").runsText() }
        val durationMs = parseDurationMsFromSubtitle(subtitle)
            .takeIf { it > 0L }
            ?: parseDurationMsFromOverlay(card)
        val thumbnails = card.obj("thumbnail").obj("musicThumbnailRenderer").obj("thumbnail").arr("thumbnails")

        val kind = when {
            videoId != null && browseId == null -> YtBrowseKind.TRACK
            "ALBUM" in pageType -> YtBrowseKind.ALBUM
            "ARTIST" in pageType -> YtBrowseKind.ARTIST
            "PLAYLIST" in pageType -> YtBrowseKind.PLAYLIST
            else -> YtBrowseKind.OTHER
        }

        val (artistId, albumId) = extractCreditBrowseIds(subtitleRuns)
        return YtShelfItem(
            id = "card:${videoId ?: browseId ?: title}",
            title = title,
            subtitle = subtitle,
            artworkUrl = upscaleArtworkUrl(thumbnails.bestUrl(), 480),
            videoId = videoId,
            browseId = browseId,
            playlistId = watchEp.str("playlistId"),
            kind = kind,
            durationMs = durationMs,
            artistBrowseId = artistId,
            albumBrowseId = albumId,
            isVideo = kind == YtBrowseKind.TRACK && thumbnails.isWidescreen(),
        )
    }

    private fun parseResponsiveBrowseItem(row: JsonObject): YtShelfItem? {
        val browseEp = row.obj("navigationEndpoint").obj("browseEndpoint") ?: return null
        val browseId = browseEp.str("browseId") ?: return null
        val pageType = pageTypeOf(browseEp)
        val kind = when {
            "ALBUM" in pageType || browseId.startsWith("MPRE") -> YtBrowseKind.ALBUM
            "ARTIST" in pageType || browseId.startsWith("UC") -> YtBrowseKind.ARTIST
            "PLAYLIST" in pageType || browseId.startsWith("VL") || browseId.startsWith("PL") -> YtBrowseKind.PLAYLIST
            else -> return null
        }

        val cols = row.arr("flexColumns").orEmpty()
        val title = cols.getOrNull(0).obj("musicResponsiveListItemFlexColumnRenderer").obj("text").runsText()
        if (title.isBlank()) return null
        val subtitle = cols.getOrNull(1).obj("musicResponsiveListItemFlexColumnRenderer").obj("text").runsText()
        val thumbUrl = row.obj("thumbnail").obj("musicThumbnailRenderer").obj("thumbnail").arr("thumbnails").bestUrl()

        return YtShelfItem(
            id = "browse:$browseId",
            title = title,
            subtitle = subtitle,
            artworkUrl = upscaleArtworkUrl(thumbUrl, 480),
            videoId = null,
            browseId = browseId,
            kind = kind,
        )
    }

    private fun parseResponsiveShelfItem(row: JsonObject?): YtShelfItem? {
        if (row == null) return null
        parseResponsiveBrowseItem(row)?.let { return it }
        val track = parseResponsiveTrack(row) ?: return null
        val vid = track.uri.substringAfter("astral://ytmusic/track/", "")
        return YtShelfItem(
            id = track.id,
            title = track.title,
            subtitle = track.artist,
            artworkUrl = track.artworkUri,
            videoId = vid.ifBlank { null },
            browseId = null,
            kind = YtBrowseKind.TRACK,
            durationMs = track.durationMs,
            artistBrowseId = track.artistBrowseId,
            albumBrowseId = track.albumBrowseId,
            isVideo = track.isVideo,
        )
    }

    private fun parseResponsiveTrack(
        renderer: JsonObject?,
        fallbackArtist: String? = null,
        fallbackArtistBrowseId: String? = null,
        fallbackAlbum: String? = null,
        fallbackAlbumBrowseId: String? = null,
        fallbackArtwork: String? = null,
        forceVideoFromShelf: Boolean = false,
    ): Track? {
        if (renderer == null) return null
        val playWatch = renderer.obj("overlay")
            .obj("musicItemThumbnailOverlayRenderer")
            .obj("content")
            .obj("musicPlayButtonRenderer")
            .obj("playNavigationEndpoint")
            .obj("watchEndpoint")
        val videoId = renderer.obj("playlistItemData").str("videoId")
            ?: playWatch.str("videoId")
            ?: return null

        val columns = renderer.arr("flexColumns").orEmpty()
        val title = columns.getOrNull(0)
            .obj("musicResponsiveListItemFlexColumnRenderer")
            .obj("text")
            .runsText()
        if (title.isBlank()) return null

        val allRuns = columns.flatMap { col ->
            col.obj("musicResponsiveListItemFlexColumnRenderer").obj("text").arr("runs").orEmpty()
        }
        val subtitleRuns = columns.getOrNull(1)
            .obj("musicResponsiveListItemFlexColumnRenderer")
            .obj("text")
            .arr("runs")
            .orEmpty()
        val subtitleText = subtitleRuns.joinToString("") { it.str("text").orEmpty() }
            .ifBlank { columns.getOrNull(1).obj("musicResponsiveListItemFlexColumnRenderer").obj("text").runsText() }
        val subtitleParts = subtitleText.split(SUBTITLE_SPLIT_REGEX).map(::cleanDurationToken).filter(String::isNotBlank)

        val durationMs = extractResponsiveRowDurationMs(
            renderer = renderer,
            columns = columns,
            subtitleText = subtitleText,
        )

        val (linkedArtistId, linkedAlbumId, linkedArtistName, linkedAlbumName) = extractFullCredits(allRuns)
        val plainArtist = subtitleParts.firstOrNull { part ->
            val lower = part.lowercase(Locale.ROOT)
            lower !in TYPE_WORDS &&
                !DURATION_REGEX.matches(part) &&
                !TALLY_REGEX.matches(part) &&
                !LIVE_PREMIERE_REGEX.matches(part)
        }
        val artist = linkedArtistName ?: plainArtist ?: fallbackArtist ?: "Unknown Artist"
        val album = linkedAlbumName ?: fallbackAlbum ?: "YouTube Music"
        val thumbsArray = renderer.obj("thumbnail")
            .obj("musicThumbnailRenderer")
            .obj("thumbnail")
            .arr("thumbnails")
        val thumb = thumbsArray.bestUrl() ?: fallbackArtwork
        val watchVideoType = playWatch
            .obj("watchEndpointMusicSupportedConfigs")
            .obj("watchEndpointMusicConfig")
            .str("musicVideoType")
            ?: musicVideoTypeOf(renderer)
        val isVideo = when {
            watchVideoType == "MUSIC_VIDEO_TYPE_ATV" -> false
            isVideoMusicType(watchVideoType) -> true
            forceVideoFromShelf -> true
            subtitleParts.any { it.equals("video", ignoreCase = true) } -> true
            else -> thumbsArray.isWidescreen()
        }

        return buildYtTrack(
            videoId = videoId,
            title = title,
            artist = artist,
            album = album,
            artworkUrl = thumb,
            durationMs = durationMs,
            artistBrowseId = linkedArtistId ?: fallbackArtistBrowseId,
            albumBrowseId = linkedAlbumId ?: fallbackAlbumBrowseId,
            isVideo = isVideo,
        )
    }

    private fun parsePanelVideoRenderer(row: JsonObject): Track? {
        val videoId = row.str("videoId") ?: return null
        val title = row.obj("title").runsText()
        if (title.isBlank()) return null

        val bylineRuns = row.obj("longBylineText").arr("runs").orEmpty()
        val artistSegment = bylineRuns.map { it.str("text").orEmpty() }
            .takeWhile { "•" !in it }
            .joinToString("")
            .trim()
        val (artistId, albumId, linkedArtist, linkedAlbum) = extractFullCredits(bylineRuns)
        val shortByline = row.obj("shortBylineText").runsText()
        val durationMs = if (isLiveOrPremiereRenderer(row, emptyList(), shortByline)) {
            0L
        } else {
            extractExplicitDurationMs(row)
                ?: parseDurationMsFromSubtitle(shortByline).takeIf { it > 0L }
                ?: parseDurationMsFromOverlay(row)
        }
        val thumbsArray = row.obj("thumbnail").arr("thumbnails")
        val thumb = thumbsArray.bestUrl()
        val videoType = musicVideoTypeOf(row)
        val isVideo = videoType != "MUSIC_VIDEO_TYPE_ATV" &&
            (isVideoMusicType(videoType) || thumbsArray.isWidescreen())

        return buildYtTrack(
            videoId = videoId,
            title = title,
            artist = artistSegment.ifBlank { linkedArtist ?: "YouTube Music" },
            album = linkedAlbum ?: "YouTube Music",
            artworkUrl = thumb,
            durationMs = durationMs,
            artistBrowseId = artistId,
            albumBrowseId = albumId,
            isVideo = isVideo,
        )
    }

    private fun buildYtTrack(
        videoId: String,
        title: String,
        artist: String,
        album: String,
        artworkUrl: String?,
        durationMs: Long,
        artistBrowseId: String?,
        albumBrowseId: String?,
        isVideo: Boolean = false,
    ): Track {
        return Track(
            id = "ytm:$videoId",
            sourceId = OnlineTrackEntity.YT_MUSIC_SERVER_ID,
            uri = "astral://ytmusic/track/$videoId",
            title = title,
            artist = artist.ifBlank { "YouTube Music" },
            album = album.ifBlank { "YouTube Music" },
            albumId = albumBrowseId?.let { "ytm:album:$it" } ?: "ytm:single:$videoId",
            durationMs = durationMs.coerceAtLeast(0L),
            folderPath = "YouTube Music",
            trackNumber = 0,
            sizeBytes = 0L,
            mimeType = "audio/webm",
            artworkUri = upscaleArtworkUrl(artworkUrl, 544),
            isFavorite = false,
            audioSpec = AudioSpec(codec = "YT STREAM"),
            source = TrackSource.ONLINE,
            artistBrowseId = artistBrowseId,
            albumBrowseId = albumBrowseId,
            isVideo = isVideo,
        )
    }

    private data class FullCredits(
        val artistId: String? = null,
        val albumId: String? = null,
        val artistName: String? = null,
        val albumName: String? = null,
    )

    private fun extractCreditBrowseIds(runs: List<JsonElement>): Pair<String?, String?> {
        val c = extractFullCredits(runs)
        return c.artistId to c.albumId
    }

    private fun extractFullCredits(runs: List<JsonElement>): FullCredits {
        var artistId: String? = null
        var albumId: String? = null
        val artistNames = LinkedHashSet<String>()
        var albumName: String? = null

        runs.forEach { run ->
            val browseEp = run.obj("navigationEndpoint").obj("browseEndpoint") ?: return@forEach
            val id = browseEp.str("browseId") ?: return@forEach
            val pageType = pageTypeOf(browseEp)
            val text = run.str("text")?.trim().orEmpty()
            when {
                "ARTIST" in pageType || id.startsWith("UC") -> {
                    if (artistId == null) artistId = id
                    if (text.isNotBlank()) artistNames.add(text)
                }
                "ALBUM" in pageType || id.startsWith("MPRE") -> {
                    if (albumId == null) albumId = id
                    if (albumName == null && text.isNotBlank()) albumName = text
                }
            }
        }
        return FullCredits(
            artistId = artistId,
            albumId = albumId,
            artistName = artistNames.joinToString(", ").takeIf { it.isNotBlank() },
            albumName = albumName,
        )
    }

    private fun extractPageArtist(header: JsonObject?, headerTitle: String, kind: YtBrowseKind): Pair<String?, String?> {
        if (kind == YtBrowseKind.ARTIST) {
            return headerTitle to null
        }
        val straplineRuns = header.obj("straplineTextOne").arr("runs").orEmpty()
        val subtitleRuns = header.obj("subtitle").arr("runs").orEmpty()
        val credits = extractFullCredits(straplineRuns + subtitleRuns)
        if (credits.artistName != null) {
            return credits.artistName to credits.artistId
        }
        // Join runs within each source, not across sources: strapline and subtitle
        // are separate lines, and blank-joining them concatenates artist+album words.
        val parts = (straplineRuns.map { it.str("text").orEmpty() } + subtitleRuns.map { it.str("text").orEmpty() })
            .filter(String::isNotBlank)
            .flatMap { it.split(" • ", " · ") }
            .map(String::trim)
        val fallback = parts.firstOrNull { part ->
            val lower = part.lowercase(Locale.ROOT)
            part.isNotBlank() && lower !in TYPE_WORDS && !YEAR_REGEX.matches(part) && !DURATION_REGEX.matches(part)
        }
        return fallback to credits.artistId
    }

    private fun extractHeaderArtwork(header: JsonObject?): String? {
        if (header == null) return null
        val direct = (header.obj("thumbnail")
            ?: header.obj("foregroundThumbnail"))
            .obj("musicThumbnailRenderer")
            .obj("thumbnail")
            .arr("thumbnails")
            .bestUrl()
        if (direct != null) return direct
        return collectRenderers(header, "musicThumbnailRenderer")
            .firstOrNull()
            .obj("thumbnail")
            .arr("thumbnails")
            .bestUrl()
    }

    private fun extractSubscriberCount(header: JsonObject?): String? {
        if (header == null) return null
        val listeners = header.obj("monthlyListenerCount").arr("runs")?.firstOrNull()?.str("text")
        if (!listeners.isNullOrBlank()) return listeners
        val sub2 = header.obj("subscriptionButton2").obj("subscribeButtonRenderer")
            .obj("subscriberCountWithSubscribeText").arr("runs")?.firstOrNull()?.str("text")
        if (!sub2.isNullOrBlank()) return sub2
        val sub1 = header.obj("subscriptionButton").obj("subscribeButtonRenderer")
        return sub1.obj("longSubscriberCountText").arr("runs")?.firstOrNull()?.str("text")
            ?: sub1.obj("shortSubscriberCountText").arr("runs")?.firstOrNull()?.str("text")
    }

    private fun extractHeaderWatchTarget(header: JsonObject?, buttonKey: String): Pair<String, String?>? {
        val watchEp = header.obj(buttonKey)
            .obj("buttonRenderer")
            .obj("navigationEndpoint")
            .obj("watchEndpoint")
            ?: return null
        val pid = watchEp.str("playlistId") ?: return null
        val vid = watchEp.str("videoId")
        val decodedPid = runCatching { URLDecoder.decode(pid, "UTF-8") }.getOrDefault(pid)
        return decodedPid to vid
    }

    private fun extractHeaderPlaylistTarget(header: JsonObject?): Pair<String, String?>? {
        val playNav = collectRenderers(header ?: return null, "musicPlayButtonRenderer")
            .firstOrNull()
            .obj("playNavigationEndpoint")
            ?: return null
        val pid = extractPlaylistIdFromEndpoint(playNav) ?: return null
        val vid = playNav.obj("watchEndpoint").str("videoId")
        return pid to vid
    }

    private fun extractPlaylistIdFromEndpoint(endpoint: JsonObject?): String? {
        if (endpoint == null) return null
        return endpoint.obj("watchPlaylistEndpoint").str("playlistId")
            ?: endpoint.obj("watchEndpoint").str("playlistId")
    }

    private fun extractDescription(root: JsonObject): String? {
        val shelf = collectRenderers(root, "musicDescriptionShelfRenderer")
            .firstOrNull()
            .obj("description")
            .runsText()
        if (shelf.isNotBlank()) return shelf
        return (HEADER_RENDERERS + "musicImmersiveHeaderRenderer").firstNotNullOfOrNull { name ->
            collectRenderers(root, name).firstOrNull()?.obj("description")?.runsText()?.takeIf { it.isNotBlank() }
        }
    }

    private fun extractContinuationToken(root: JsonElement): String? {
        // The load-more token for the content list is the last one in document order;
        // earlier tokens belong to header/shelf carousels (e.g. album radio shelves).
        val contItem = collectRenderers(root, "continuationItemRenderer")
            .lastOrNull()
            .obj("continuationEndpoint")
        val nested = contItem.obj("continuationCommand")
            ?: contItem.obj("commandExecutorCommand")
                .arr("commands")
                ?.firstNotNullOfOrNull { it.obj("continuationCommand") }
        nested.str("token")?.let { return it }
        return collectRenderers(root, "nextContinuationData").firstOrNull().str("continuation")
    }

    private fun extractResponsiveRowDurationMs(
        renderer: JsonObject,
        columns: List<JsonElement>,
        subtitleText: String,
    ): Long {
        if (isLiveOrPremiereRenderer(renderer, columns, subtitleText)) return 0L

        extractExplicitDurationMs(renderer)?.let { return it }

        renderer.arr("fixedColumns").orEmpty().firstNotNullOfOrNull { col ->
            val fixedRenderer = col.obj("musicResponsiveListItemFixedColumnRenderer") ?: (col as? JsonObject)
            extractDurationFromTextObject(fixedRenderer?.obj("text"), allowCapturedToken = true)
                ?: (col as? JsonObject)?.let { obj ->
                    parseDurationMsFromOverlay(obj).takeIf { it > 0L }
                }
        }?.takeIf { it > 0L }?.let { return it }

        // Check all trailing flex columns from right to left (albums/playlists often place duration last).
        for (idx in columns.lastIndex downTo 1) {
            val colObj = columns[idx].obj("musicResponsiveListItemFlexColumnRenderer") ?: continue
            extractDurationFromTextObject(colObj.obj("text"), allowCapturedToken = false)
                ?.takeIf { it > 0L }
                ?.let { return it }
            parseDurationMsFromOverlay(colObj).takeIf { it > 0L }?.let { return it }
        }

        parseDurationMsFromSubtitle(subtitleText).takeIf { it > 0L }?.let { return it }
        return parseDurationMsFromOverlay(renderer)
    }

    private fun extractExplicitDurationMs(obj: JsonObject): Long? {
        obj.obj("lengthText")
            ?.let { extractDurationFromTextObject(it, allowCapturedToken = false) }
            ?.takeIf { it > 0L }
            ?.let { return it }
        obj.obj("durationText")
            ?.let { extractDurationFromTextObject(it, allowCapturedToken = false) }
            ?.takeIf { it > 0L }
            ?.let { return it }
        obj.str("lengthSeconds")?.toLongOrNull()?.takeIf { it > 0L }?.let { return it * 1_000L }
        obj.str("lengthMs")?.toLongOrNull()?.takeIf { it > 0L }?.let { return it }
        obj.str("approxDurationMs")?.toLongOrNull()?.takeIf { it > 0L }?.let { return it }
        return null
    }

    private fun extractDurationFromTextObject(
        textObj: JsonObject?,
        allowCapturedToken: Boolean,
    ): Long? {
        if (textObj == null) return null
        val full = cleanDurationToken(textObj.runsText())
        if (isLiveOrPremiereText(full)) return null

        parseDurationTokenOrNull(full)?.let { return it }
        parseDurationMsFromSubtitle(full).takeIf { it > 0L }?.let { return it }

        val runs = textObj.arr("runs").orEmpty()
        for (i in runs.lastIndex downTo 0) {
            val runText = runs[i].str("text").orEmpty()
            parseDurationTokenOrNull(runText)?.let { return it }
        }

        if (allowCapturedToken) {
            DURATION_CAPTURE_REGEX.find(full)?.groupValues?.getOrNull(1)?.let { captured ->
                parseDurationTokenOrNull(captured)?.let { return it }
            }
            val a11yLabel = textObj.obj("accessibility").obj("accessibilityData").str("label").orEmpty()
            if (a11yLabel.isNotBlank() && !isLiveOrPremiereText(a11yLabel)) {
                DURATION_CAPTURE_REGEX.find(cleanDurationToken(a11yLabel))
                    ?.groupValues
                    ?.getOrNull(1)
                    ?.let { captured -> parseDurationTokenOrNull(captured)?.let { return it } }
            }
        }
        return null
    }

    private fun parseDurationMsFromOverlay(renderer: JsonObject): Long {
        val overlays = collectRenderers(renderer, "thumbnailOverlayTimeStatusRenderer")
        for (overlay in overlays) {
            val style = overlay.str("style").orEmpty()
            val text = overlay.obj("text").runsText()
            if (style.equals("LIVE", ignoreCase = true) ||
                style.equals("UPCOMING", ignoreCase = true) ||
                isLiveOrPremiereText(text)
            ) {
                return 0L
            }
        }
        for (overlay in overlays) {
            parseDurationTokenOrNull(overlay.obj("text").runsText())?.let { return it }
        }
        collectRenderers(renderer, "musicInlineBadgeRenderer").forEach { badge ->
            val label = badge.obj("accessibilityData").obj("accessibilityData").str("label")
                ?: badge.str("title")
                ?: badge.obj("text").runsText()
            if (isLiveOrPremiereText(label)) return 0L
            parseDurationTokenOrNull(label)?.let { return it }
        }
        return 0L
    }

    internal fun parseDurationMsFromSubtitle(subtitle: String): Long {
        val cleaned = cleanDurationToken(subtitle)
        if (cleaned.isEmpty() || isLiveOrPremiereText(cleaned)) return 0L
        parseDurationTokenOrNull(cleaned)?.let { return it }
        val last = cleaned.split(SUBTITLE_SPLIT_REGEX)
            .map(::cleanDurationToken)
            .lastOrNull { DURATION_REGEX.matches(it) }
            ?: return 0L
        return parseDurationTextToMs(last)
    }

    internal fun parseDurationTextToMs(raw: String): Long {
        val cleaned = cleanDurationToken(raw)
        if (!DURATION_REGEX.matches(cleaned)) return 0L
        val parts = cleaned.split(':').mapNotNull { it.trim().toLongOrNull() }
        val seconds = when (parts.size) {
            2 -> if (parts[1] < 60L) parts[0] * 60L + parts[1] else 0L
            3 -> if (parts[1] < 60L && parts[2] < 60L) {
                parts[0] * 3_600L + parts[1] * 60L + parts[2]
            } else {
                0L
            }
            else -> 0L
        }
        return (seconds * 1_000L).coerceAtLeast(0L)
    }

    private fun parseDurationTokenOrNull(raw: String): Long? {
        val cleaned = cleanDurationToken(raw)
        if (cleaned.isEmpty() || isLiveOrPremiereText(cleaned)) return null
        if (!DURATION_REGEX.matches(cleaned)) return null
        return parseDurationTextToMs(cleaned).takeIf { it > 0L }
    }

    private fun isLiveOrPremiereRenderer(
        renderer: JsonObject,
        columns: List<JsonElement>,
        subtitleText: String,
    ): Boolean {
        if (isLiveOrPremiereText(subtitleText)) return true
        if (collectRenderers(renderer, "liveBadgeRenderer").isNotEmpty()) return true

        val timeOverlays = collectRenderers(renderer, "thumbnailOverlayTimeStatusRenderer")
        if (timeOverlays.any { overlay ->
                val style = overlay.str("style").orEmpty()
                val text = overlay.obj("text").runsText()
                style.equals("LIVE", ignoreCase = true) ||
                    style.equals("UPCOMING", ignoreCase = true) ||
                    isLiveOrPremiereText(text)
            }
        ) {
            return true
        }

        val hasLiveBadge = renderer.arr("badges").orEmpty().any { badge ->
            if (badge.obj("liveBadgeRenderer") != null) return@any true
            val inlineTitle = badge.obj("musicInlineBadgeRenderer").let { inline ->
                inline.str("title")
                    ?: inline.obj("accessibilityData").obj("accessibilityData").str("label")
                    ?: inline.obj("text").runsText()
            }
            isLiveOrPremiereText(inlineTitle)
        }
        if (hasLiveBadge) return true

        val hasLiveFixed = renderer.arr("fixedColumns").orEmpty().any { col ->
            val text = col.obj("musicResponsiveListItemFixedColumnRenderer").obj("text").runsText()
            isLiveOrPremiereText(text)
        }
        if (hasLiveFixed) return true

        for (idx in 1..columns.lastIndex) {
            val colText = columns[idx].obj("musicResponsiveListItemFlexColumnRenderer").obj("text").runsText()
            if (isLiveOrPremiereText(colText)) return true
        }
        return false
    }

    private fun isLiveOrPremiereText(raw: String): Boolean {
        val cleaned = cleanDurationToken(raw)
        if (cleaned.isEmpty()) return false
        if (LIVE_PREMIERE_REGEX.matches(cleaned)) return true
        return cleaned.split(SUBTITLE_SPLIT_REGEX)
            .map(::cleanDurationToken)
            .any { part -> LIVE_PREMIERE_REGEX.matches(part) }
    }

    private fun cleanDurationToken(raw: String): String {
        val cleaned = raw.replace('\u00A0', ' ')
            .replace(INVISIBLE_FORMAT_REGEX, "")
            .trim()
        return DOT_DURATION_REGEX.replace(cleaned) { match ->
            val prefix = match.groupValues[1]
            val p1 = match.groupValues[2]
            val p2 = match.groupValues[3]
            val p3 = match.groupValues[4]
            if (p3.isNotEmpty()) "$prefix$p1:$p2:$p3" else "$prefix$p1:$p2"
        }
    }

    private fun cleanArtistFromSubtitle(subtitle: String): String {
        val parts = subtitle.split(SUBTITLE_SPLIT_REGEX).map(::cleanDurationToken).filter(String::isNotBlank)
        return parts.firstOrNull { part ->
            val lower = part.lowercase(Locale.ROOT)
            lower !in TYPE_WORDS &&
                !DURATION_REGEX.matches(part) &&
                !TALLY_REGEX.matches(part) &&
                !LIVE_PREMIERE_REGEX.matches(part)
        } ?: subtitle
    }

    fun upscaleArtworkUrl(url: String?, targetPx: Int): String? {
        if (url.isNullOrBlank()) return null
        if (url.contains("googleusercontent.com", ignoreCase = true) ||
            url.contains("ggpht.com", ignoreCase = true)
        ) {
            return url
                .replace(GOOGLE_WH_REGEX, "w$targetPx-h$targetPx")
                .replace(GOOGLE_S_REGEX, "=s$targetPx")
        }
        return url
    }

    private fun collectRenderers(root: JsonElement, name: String): List<JsonObject> {
        val out = ArrayList<JsonObject>()
        fun visit(node: JsonElement) {
            when (node) {
                is JsonObject -> {
                    (node[name] as? JsonObject)?.let(out::add)
                    node.values.forEach(::visit)
                }
                is JsonArray -> node.forEach(::visit)
                else -> Unit
            }
        }
        visit(root)
        return out
    }

    private fun pageTypeOf(browseEndpoint: JsonObject?): String {
        return browseEndpoint
            .obj("browseEndpointContextSupportedConfigs")
            .obj("browseEndpointContextMusicConfig")
            .str("pageType")
            .orEmpty()
    }

    private fun musicVideoTypeOf(panelRow: JsonObject): String? {
        return panelRow
            .obj("navigationEndpoint")
            .obj("watchEndpoint")
            .obj("watchEndpointMusicSupportedConfigs")
            .obj("watchEndpointMusicConfig")
            .str("musicVideoType")
    }

    private fun JsonElement?.obj(key: String): JsonObject? =
        (this as? JsonObject)?.get(key) as? JsonObject

    private fun JsonElement?.arr(key: String): JsonArray? =
        (this as? JsonObject)?.get(key) as? JsonArray

    private fun JsonElement?.str(key: String): String? =
        ((this as? JsonObject)?.get(key) as? JsonPrimitive)?.contentOrNull

    private fun JsonElement?.runsText(): String =
        this.arr("runs")
            ?.joinToString("") { it.str("text").orEmpty() }
            ?.takeIf { it.isNotBlank() }
            ?: this.str("simpleText").orEmpty()

    private fun JsonArray?.bestUrl(): String? = this?.lastOrNull().str("url")

    private fun JsonArray?.isWidescreen(): Boolean {
        val last = this?.lastOrNull() ?: return false
        val w = last.str("width")?.toDoubleOrNull() ?: return false
        val h = last.str("height")?.toDoubleOrNull() ?: return false
        if (w <= 0.0 || h <= 0.0) return false
        return (w / h) !in 0.85..1.15
    }

    private val DURATION_REGEX = Regex("""^\d+:\d{2}(?::\d{2})?$""")
    private val DOT_DURATION_REGEX = Regex("""(^|[\s•·|,;(:\[])(\d+)\.(\d{2})(?:\.(\d{2}))?(?=$|[\s•·|,;).:\]])""")
    private val DURATION_CAPTURE_REGEX = Regex("""(?<!\d)(\d+:\d{2}(?::\d{2})?)(?!\d)""")
    private val SUBTITLE_SPLIT_REGEX = Regex("""\s*[•·|]\s*""")
    private val INVISIBLE_FORMAT_REGEX = Regex("[\u200B-\u200F\u202A-\u202E\uFEFF]")
    private val LIVE_PREMIERE_REGEX = Regex(
        """^(?:live|live\s+now|premiere|premiering|upcoming|scheduled|siaran\s+langsung)$""",
        RegexOption.IGNORE_CASE,
    )
    private val YEAR_REGEX = Regex("""^\d{4}$""")
    private val GOOGLE_WH_REGEX = Regex("""w\d+-h\d+""")
    private val GOOGLE_S_REGEX = Regex("""=s\d+""")
    private val TALLY_REGEX = Regex("""^[\d.,]+\s*(?:[KMB]|rb|jt)?\s+(?:plays|views|likes|songs|tracks|subscribers|putaran|x\s+diputar).*$""", RegexOption.IGNORE_CASE)

    private val HEADER_RENDERERS = listOf(
        "musicResponsiveHeaderRenderer",
        "musicDetailHeaderRenderer",
    )

    private fun isVideoMusicType(videoType: String?): Boolean {
        if (videoType.isNullOrBlank()) return false
        if (videoType == "MUSIC_VIDEO_TYPE_ATV") return false
        return videoType in VIDEO_MUSIC_TYPES || "VIDEO" in videoType || "LIVE" in videoType
    }

    private val VIDEO_MUSIC_TYPES = setOf(
        "MUSIC_VIDEO_TYPE_OMV",
        "MUSIC_VIDEO_TYPE_UGC",
        "MUSIC_VIDEO_TYPE_OFFICIAL_SOURCE_MUSIC",
        "MUSIC_VIDEO_TYPE_PRIVATELY_OWNED_TRACK",
        "MUSIC_VIDEO_TYPE_UNSPECIFIED_VIDEO",
        "MUSIC_VIDEO_TYPE_LIVE",
    )

    private val TYPE_WORDS = setOf(
        "song", "video", "album", "single", "ep", "artist", "playlist", "podcast", "episode",
        "lagu", "artis", "daftar putar",
    )
}
