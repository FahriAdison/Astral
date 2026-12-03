package com.fahriadison.astral.core.source

import android.content.Context
import android.net.ConnectivityManager
import com.fahriadison.astral.core.database.OnlineTrackDao
import com.fahriadison.astral.core.database.OnlineTrackEntity
import com.fahriadison.astral.core.datastore.UserPreferencesRepository
import com.fahriadison.astral.core.model.StreamAudioQuality
import com.fahriadison.astral.core.model.Track
import com.fahriadison.astral.core.model.YtBrowseDetail
import com.fahriadison.astral.core.model.YtBrowseKind
import com.fahriadison.astral.core.model.YtHomeShelf
import com.fahriadison.astral.core.model.YtResolvedStream
import com.fahriadison.astral.core.model.YtSearchFilter
import com.fahriadison.astral.core.model.YtSearchPage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

private data class CachedRadioQueue(
    val tracks: List<Track>,
    val cachedAtMs: Long,
)

data class YtHomeFeedState(
    val isLoading: Boolean = false,
    val shelves: List<YtHomeShelf> = emptyList(),
    val chartsShelves: List<YtHomeShelf> = emptyList(),
    val newReleaseShelves: List<YtHomeShelf> = emptyList(),
    val errorMessage: String? = null,
    val hasLoadedOnce: Boolean = false,
)

class YtMusicRepository(
    context: Context,
    private val preferencesRepository: UserPreferencesRepository,
    private val onlineTrackDao: OnlineTrackDao,
    innerTubeProvider: () -> InnerTubeClient = { InnerTubeClient() },
) : MusicSource {

    constructor(
        context: Context,
        preferencesRepository: UserPreferencesRepository,
        onlineTrackDao: OnlineTrackDao,
        innerTube: InnerTubeClient,
    ) : this(
        context = context,
        preferencesRepository = preferencesRepository,
        onlineTrackDao = onlineTrackDao,
        innerTubeProvider = { innerTube },
    )

    override val sourceId: String = OnlineTrackEntity.YT_MUSIC_SERVER_ID

    private val appContext = context.applicationContext
    private val homeMutex = Mutex()
    private val streamHydrationMutex = Mutex()
    private val repoScope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, _ -> },
    )
    private val innerTubeDelegate = lazy(innerTubeProvider)
    private val innerTube: InnerTubeClient by innerTubeDelegate

    private val _homeFeed = MutableStateFlow(YtHomeFeedState())
    val homeFeed: StateFlow<YtHomeFeedState> = _homeFeed.asStateFlow()

    @Volatile
    private var streamCacheHydrated: Boolean = false

    @Volatile
    private var cachedHomeTracks: List<Track> = emptyList()

    private val radioCache = ConcurrentHashMap<String, CachedRadioQueue>()

    init {
        repoScope.launch {
            runCatching { hydratePersistedStreamsIfNeeded() }
        }
    }

    override suspend fun loadTracks(): List<Track> {
        if (cachedHomeTracks.isEmpty() && !_homeFeed.value.hasLoadedOnce) {
            loadHomeAndCharts(forceRefresh = false)
        }
        return cachedHomeTracks
    }

    override suspend fun search(query: String): List<Track> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()
        return searchUnified(trimmed, YtSearchFilter.SONGS)
            .getOrNull()
            ?.tracks
            .orEmpty()
    }

    suspend fun loadHomeAndCharts(forceRefresh: Boolean = false) = withContext(Dispatchers.IO) {
        val current = _homeFeed.value
        if (!forceRefresh && current.hasLoadedOnce && current.shelves.isNotEmpty()) {
            return@withContext
        }
        homeMutex.withLock {
            val latest = _homeFeed.value
            if (!forceRefresh && latest.hasLoadedOnce && latest.shelves.isNotEmpty()) {
                return@withLock
            }
            _homeFeed.value = latest.copy(isLoading = true, errorMessage = null)
            try {
                coroutineScope {
                    val homeDef = async {
                        runCatching { innerTube.browse("FEmusic_home") }
                    }
                    val chartsDef = async {
                        runCatching {
                            innerTube.browse("FEmusic_charts", params = "sgYPRkVtdXNpY19leHBsb3Jl")
                        }
                    }
                    val releasesDef = async {
                        runCatching { innerTube.browse("FEmusic_new_releases") }
                    }

                    val homeRes = homeDef.await()
                    val chartsRes = chartsDef.await()
                    val releasesRes = releasesDef.await()

                    val homeShelvesRaw = homeRes.getOrNull()
                        ?.let { InnerTubeParser.parseHomeShelves(it).first }
                        .orEmpty()
                    val chartsShelvesRaw = chartsRes.getOrNull()
                        ?.let { InnerTubeParser.parseHomeShelves(it).first }
                        .orEmpty()
                    val releasesShelvesRaw = releasesRes.getOrNull()
                        ?.let { InnerTubeParser.parseHomeShelves(it).first }
                        .orEmpty()

                    val anySucceeded = homeRes.isSuccess || chartsRes.isSuccess || releasesRes.isSuccess
                    if (!anySucceeded) {
                        val firstErr = homeRes.exceptionOrNull()
                            ?: chartsRes.exceptionOrNull()
                            ?: releasesRes.exceptionOrNull()
                        throw (firstErr ?: IllegalStateException("Gagal memuat YouTube Music"))
                    }

                    val homeShelves = enrichShelvesWithCachedDurations(homeShelvesRaw)
                    val chartsShelves = enrichShelvesWithCachedDurations(chartsShelvesRaw)
                    val releasesShelves = enrichShelvesWithCachedDurations(releasesShelvesRaw)

                    cachedHomeTracks = (homeShelves + chartsShelves + releasesShelves)
                        .flatMap { it.items }
                        .mapNotNull { InnerTubeParser.shelfItemToTrack(it) }
                        .distinctBy { it.id }

                    _homeFeed.value = YtHomeFeedState(
                        isLoading = false,
                        shelves = homeShelves,
                        chartsShelves = chartsShelves,
                        newReleaseShelves = releasesShelves,
                        errorMessage = null,
                        hasLoadedOnce = true,
                    )
                }
            } catch (e: CancellationException) {
                _homeFeed.value = _homeFeed.value.copy(isLoading = false)
                throw e
            } catch (e: Exception) {
                _homeFeed.value = _homeFeed.value.copy(
                    isLoading = false,
                    errorMessage = e.message ?: "Gagal memuat beranda YouTube Music",
                )
            }
        }
    }

    suspend fun loadTrendingCharts(forceRefresh: Boolean = false) = withContext(Dispatchers.IO) {
        if (!ytEnabled) return@withContext
        val current = _homeFeed.value
        if (!forceRefresh && current.chartsShelves.isNotEmpty()) {
            return@withContext
        }
        homeMutex.withLock {
            val latest = _homeFeed.value
            if (!forceRefresh && latest.chartsShelves.isNotEmpty()) {
                return@withLock
            }
            try {
                val chartsJson = innerTube.browse("FEmusic_charts", params = "sgYPRkVtdXNpY19leHBsb3Jl")
                val rawCharts = InnerTubeParser.parseHomeShelves(chartsJson).first
                val chartsShelves = enrichShelvesWithCachedDurations(rawCharts)
                _homeFeed.value = _homeFeed.value.copy(
                    chartsShelves = chartsShelves,
                    hasLoadedOnce = true,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Keep existing shelves untouched if charts endpoint transiently fails.
            }
        }
    }

    suspend fun searchUnified(
        query: String,
        filter: YtSearchFilter,
    ): Result<YtSearchPage> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@withContext Result.success(YtSearchPage())
        try {
            val raw = innerTube.search(queryText = trimmed, params = filter.params)
            val parsed = if (filter == YtSearchFilter.ALL) {
                InnerTubeParser.parseSearchPage(raw)
            } else {
                // Filtered search pages can group tracks under a single video/song shelf.
                InnerTubeParser.parseSearchPage(raw).let { page ->
                    if (filter == YtSearchFilter.VIDEOS && page.tracks.isNotEmpty()) {
                        page.copy(
                            tracks = emptyList(),
                            videos = (page.videos + page.tracks.map { it.copy(isVideo = true) })
                                .distinctBy { it.id },
                        )
                    } else {
                        page
                    }
                }
            }
            Result.success(enrichSearchPage(parsed))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun searchContinuation(
        token: String,
        filter: YtSearchFilter,
    ): Result<YtSearchPage> = withContext(Dispatchers.IO) {
        val cleanToken = token.trim()
        if (cleanToken.isEmpty()) return@withContext Result.success(YtSearchPage())
        try {
            val raw = innerTube.search(queryText = "", params = null, continuation = cleanToken)
            val parsed = InnerTubeParser.parseSearchContinuation(raw, filter)
            Result.success(enrichSearchPage(parsed))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun fetchSearchSuggestions(query: String): List<String> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (!ytEnabled || trimmed.length < 2) return@withContext emptyList()
        try {
            val raw = innerTube.getSearchSuggestions(trimmed)
            InnerTubeParser.parseSearchSuggestions(raw)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }

    private suspend fun enrichSearchPage(page: YtSearchPage): YtSearchPage {
        val enrichedTracks = enrichAndCacheBrowseTracks(page.tracks)
        val enrichedVideos = enrichAndCacheBrowseTracks(page.videos)
        return page.copy(tracks = enrichedTracks, videos = enrichedVideos)
    }

    suspend fun fetchBrowseDetail(browseId: String): Result<YtBrowseDetail> = withContext(Dispatchers.IO) {
        try {
            val response = innerTube.browse(browseId = browseId)
            var detail = InnerTubeParser.parseBrowseDetail(browseId, response)
            if (browseId.startsWith("MPRE")) {
                val backingId = InnerTubeParser.parseAlbumBackingPlaylistId(response)
                if (!backingId.isNullOrBlank()) {
                    val backingBrowseId = if (backingId.startsWith("VL")) backingId else "VL$backingId"
                    val backingResp = runCatching { innerTube.browse(browseId = backingBrowseId) }.getOrNull()
                    if (backingResp != null) {
                        val backingDetail = InnerTubeParser.parseBrowseDetail(backingBrowseId, backingResp)
                        val shouldPreferBacking = backingDetail.tracks.isNotEmpty() && (
                            backingDetail.tracks.size >= detail.tracks.size ||
                                !backingDetail.continuationToken.isNullOrBlank()
                            )
                        if (shouldPreferBacking) {
                            val initialDurationsById = detail.tracks.associate { it.id to it.durationMs }
                            val albumTracks = backingDetail.tracks.mapIndexed { idx, track ->
                                track.copy(
                                    album = detail.title,
                                    albumId = "ytm:album:$browseId",
                                    albumBrowseId = browseId,
                                    durationMs = track.durationMs.takeIf { it > 0L }
                                        ?: initialDurationsById[track.id]?.takeIf { it > 0L }
                                        ?: 0L,
                                    artworkUri = track.artworkUri ?: detail.artworkUrl,
                                    trackNumber = idx + 1,
                                )
                            }
                            detail = detail.copy(
                                tracks = albumTracks,
                                continuationToken = backingDetail.continuationToken,
                            )
                        }
                    }
                }
            }
            val enrichedTracks = enrichAndCacheBrowseTracks(detail.tracks)
            val enrichedShelves = enrichShelvesWithCachedDurations(detail.shelves)
            Result.success(detail.copy(tracks = enrichedTracks, shelves = enrichedShelves))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun fetchBrowseContinuation(
        detail: YtBrowseDetail,
    ): Result<Pair<List<Track>, String?>> = withContext(Dispatchers.IO) {
        val token = detail.continuationToken
            ?: return@withContext Result.success(emptyList<Track>() to null)
        try {
            val resp = innerTube.browse(continuation = token)
            val fallbackAlbum = if (detail.kind == YtBrowseKind.ALBUM) detail.title else null
            val fallbackAlbumId = if (detail.kind == YtBrowseKind.ALBUM) detail.browseId else null
            val (rawTracks, nextToken) = InnerTubeParser.parseContinuationTracks(resp, fallbackAlbum, fallbackAlbumId)
            Result.success(enrichAndCacheBrowseTracks(rawTracks) to nextToken)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun fetchRadioQueue(
        videoId: String?,
        playlistId: String? = null,
        forceRefresh: Boolean = false,
    ): Result<List<Track>> = withContext(Dispatchers.IO) {
        if (videoId.isNullOrBlank() && playlistId.isNullOrBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Seed radio kosong"))
        }
        val cacheKey = "${videoId.orEmpty()}|${playlistId.orEmpty()}"
        val nowMs = System.currentTimeMillis()
        if (!forceRefresh) {
            radioCache[cacheKey]
                ?.takeIf { nowMs - it.cachedAtMs < RADIO_CACHE_TTL_MS && it.tracks.isNotEmpty() }
                ?.let { return@withContext Result.success(it.tracks) }
        }
        try {
            val resp = innerTube.next(videoId = videoId, playlistId = playlistId)
            val tracks = InnerTubeParser.parseWatchQueue(resp).take(RADIO_MAX_TRACKS)
            val enriched = enrichAndCacheBrowseTracks(tracks)
            if (enriched.isNotEmpty()) {
                if (radioCache.size >= RADIO_CACHE_MAX_ENTRIES) {
                    val oldestKey = radioCache.entries.minByOrNull { it.value.cachedAtMs }?.key
                    if (oldestKey != null) radioCache.remove(oldestKey)
                }
                radioCache[cacheKey] = CachedRadioQueue(enriched, System.currentTimeMillis())
            }
            Result.success(enriched)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    @Volatile
    private var ytEnabled: Boolean = true

    @Volatile
    private var cachedWifiQuality: StreamAudioQuality = StreamAudioQuality.HIGH

    @Volatile
    private var cachedCellularQuality: StreamAudioQuality = StreamAudioQuality.MEDIUM

    fun updateEnabled(enabled: Boolean) {
        ytEnabled = enabled
        if (!enabled) {
            radioCache.clear()
            clearStreamCache()
        }
    }

    fun updateQualitySettings(
        wifi: StreamAudioQuality,
        cellular: StreamAudioQuality,
    ) {
        cachedWifiQuality = wifi
        cachedCellularQuality = cellular
    }

    fun peekCachedStream(videoId: String): YtResolvedStream? {
        if (!ytEnabled) return null
        val quality = if (isActiveNetworkMetered()) cachedCellularQuality else cachedWifiQuality
        return innerTube.getCachedAudioStream(videoId, quality)
    }

    suspend fun peekOrHydrateCachedStream(videoId: String): YtResolvedStream? {
        val prefs = preferencesRepository.preferences.first()
        ytEnabled = prefs.ytMusicEnabled
        cachedWifiQuality = prefs.ytAudioQualityWifi
        cachedCellularQuality = prefs.ytAudioQualityCellular
        if (!prefs.ytMusicEnabled) return null
        hydratePersistedStreamsIfNeeded()
        return peekCachedStream(videoId)
    }

    suspend fun resolvePlayableStream(
        videoId: String,
        excludedProfiles: Set<String> = emptySet(),
        forceRefresh: Boolean = false,
    ): YtResolvedStream? {
        val prefs = preferencesRepository.preferences.first()
        ytEnabled = prefs.ytMusicEnabled
        cachedWifiQuality = prefs.ytAudioQualityWifi
        cachedCellularQuality = prefs.ytAudioQualityCellular
        if (!prefs.ytMusicEnabled) return null
        val quality = if (isActiveNetworkMetered()) {
            prefs.ytAudioQualityCellular
        } else {
            prefs.ytAudioQualityWifi
        }
        hydratePersistedStreamsIfNeeded()
        if (!forceRefresh && excludedProfiles.isEmpty()) {
            innerTube.getCachedAudioStream(videoId, quality)?.let { return it }
        }
        val resolved = innerTube.resolveAudioStream(
            videoId = videoId,
            quality = quality,
            excludedProfiles = excludedProfiles,
            forceRefresh = forceRefresh,
        ).getOrNull()
        if (resolved != null) {
            repoScope.launch {
                runCatching {
                    preferencesRepository.upsertPersistedYtStream(videoId, quality.name, resolved)
                    if (resolved.durationMs > 0L) {
                        onlineTrackDao.updateDurationIfMissing("ytm:$videoId", resolved.durationMs)
                    }
                }
            }
        }
        return resolved
    }

    fun invalidateSessionAndCache(videoId: String? = null) {
        if (innerTubeDelegate.isInitialized()) {
            innerTube.invalidateSession()
            if (!videoId.isNullOrBlank()) {
                innerTube.evictVideoStream(videoId)
            }
        }
        if (!videoId.isNullOrBlank()) {
            repoScope.launch {
                runCatching { preferencesRepository.evictPersistedYtStream(videoId) }
            }
        }
    }

    suspend fun getEffectiveQuality(): StreamAudioQuality {
        val prefs = preferencesRepository.preferences.first()
        return if (isActiveNetworkMetered()) {
            prefs.ytAudioQualityCellular
        } else {
            prefs.ytAudioQualityWifi
        }
    }

    fun evictStreamCache(videoId: String) {
        if (innerTubeDelegate.isInitialized()) {
            innerTube.evictVideoStream(videoId)
        }
        repoScope.launch {
            runCatching { preferencesRepository.evictPersistedYtStream(videoId) }
        }
    }

    fun clearStreamCache() {
        if (innerTubeDelegate.isInitialized()) {
            innerTube.clearStreamCache()
        }
        repoScope.launch {
            runCatching { preferencesRepository.evictPersistedYtStream(null) }
        }
    }

    private suspend fun hydratePersistedStreamsIfNeeded() {
        if (streamCacheHydrated) return
        streamHydrationMutex.withLock {
            if (streamCacheHydrated) return@withLock
            val persisted = runCatching { preferencesRepository.getPersistedYtStreams() }.getOrDefault(emptyList())
            val nowMs = System.currentTimeMillis()
            if (persisted.isNotEmpty()) {
                val client = innerTube
                persisted.forEach { entry ->
                    val q = runCatching { StreamAudioQuality.valueOf(entry.qualityName) }.getOrNull()
                    if (q != null && entry.stream.expiresAtMs > nowMs) {
                        client.seedCachedStream(entry.videoId, q, entry.stream, nowMs)
                    }
                }
            }
            streamCacheHydrated = true
        }
    }

    private suspend fun enrichAndCacheBrowseTracks(tracks: List<Track>): List<Track> {
        if (tracks.isEmpty()) return tracks
        return runCatching {
            val ids = tracks.map { it.id }.distinct()
            val cachedDurationById = ids.chunked(250)
                .flatMap { chunk -> onlineTrackDao.getByIdsChunk(chunk) }
                .associate { it.id to it.durationMs }
            val enriched = tracks.map { track ->
                if (track.durationMs > 0L) {
                    track
                } else {
                    val cachedDur = cachedDurationById[track.id] ?: 0L
                    if (cachedDur > 0L) track.copy(durationMs = cachedDur) else track
                }
            }
            val nowMs = System.currentTimeMillis()
            val toPersist = enriched.mapNotNull { track ->
                if (!track.isYouTubeMusic) return@mapNotNull null
                val videoId = track.uri.substringAfter("astral://ytmusic/track/", "")
                    .ifBlank { track.id.removePrefix("ytm:") }
                    .takeIf { it.isNotBlank() } ?: return@mapNotNull null
                OnlineSourceRepository.buildYtCacheEntity(
                    track = track,
                    videoId = videoId,
                    nowMs = nowMs,
                    isFavorite = track.isFavorite,
                )
            }
            if (toPersist.isNotEmpty()) {
                onlineTrackDao.cacheTracksPreservingFavorites(toPersist)
                enriched.forEach { track ->
                    if (track.isYouTubeMusic &&
                        track.durationMs > 0L &&
                        cachedDurationById[track.id]?.let { it <= 0L } == true
                    ) {
                        onlineTrackDao.updateDurationIfMissing(track.id, track.durationMs)
                    }
                }
            }
            enriched
        }.getOrDefault(tracks)
    }

    private suspend fun enrichShelvesWithCachedDurations(shelves: List<YtHomeShelf>): List<YtHomeShelf> {
        if (shelves.isEmpty()) return shelves
        val tracks = shelves.flatMap { it.items }.mapNotNull { InnerTubeParser.shelfItemToTrack(it) }
        if (tracks.isEmpty()) return shelves
        val enrichedByVideoId = enrichAndCacheBrowseTracks(tracks)
            .associateBy { it.uri.substringAfter("astral://ytmusic/track/", "") }
        return shelves.map { shelf ->
            shelf.copy(
                items = shelf.items.map { item ->
                    val vid = item.videoId ?: return@map item
                    val resolvedDur = enrichedByVideoId[vid]?.durationMs ?: 0L
                    if (item.durationMs <= 0L && resolvedDur > 0L) {
                        item.copy(durationMs = resolvedDur)
                    } else {
                        item
                    }
                },
            )
        }
    }

    private fun isActiveNetworkMetered(): Boolean {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        return runCatching { cm.isActiveNetworkMetered }.getOrDefault(false)
    }

    companion object {
        const val SOURCE_ID = OnlineTrackEntity.YT_MUSIC_SERVER_ID
        const val RADIO_MAX_TRACKS = 50
        private const val RADIO_CACHE_TTL_MS = 15 * 60_000L
        private const val RADIO_CACHE_MAX_ENTRIES = 24
    }
}
