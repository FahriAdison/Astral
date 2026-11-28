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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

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
    private val innerTubeDelegate = lazy(innerTubeProvider)
    private val innerTube: InnerTubeClient by innerTubeDelegate

    private val _homeFeed = MutableStateFlow(YtHomeFeedState())
    val homeFeed: StateFlow<YtHomeFeedState> = _homeFeed.asStateFlow()

    @Volatile
    private var cachedHomeTracks: List<Track> = emptyList()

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

                    val homeShelves = homeRes.getOrNull()
                        ?.let { InnerTubeParser.parseHomeShelves(it).first }
                        .orEmpty()
                    val chartsShelves = chartsRes.getOrNull()
                        ?.let { InnerTubeParser.parseHomeShelves(it).first }
                        .orEmpty()
                    val releasesShelves = releasesRes.getOrNull()
                        ?.let { InnerTubeParser.parseHomeShelves(it).first }
                        .orEmpty()

                    val anySucceeded = homeRes.isSuccess || chartsRes.isSuccess || releasesRes.isSuccess
                    if (!anySucceeded) {
                        val firstErr = homeRes.exceptionOrNull()
                            ?: chartsRes.exceptionOrNull()
                            ?: releasesRes.exceptionOrNull()
                        throw (firstErr ?: IllegalStateException("Gagal memuat YouTube Music"))
                    }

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

    suspend fun searchUnified(
        query: String,
        filter: YtSearchFilter,
    ): Result<YtSearchPage> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@withContext Result.success(YtSearchPage())
        try {
            val raw = innerTube.search(queryText = trimmed, params = filter.params)
            Result.success(InnerTubeParser.parseSearchPage(raw))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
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
                            val albumTracks = backingDetail.tracks.mapIndexed { idx, track ->
                                track.copy(
                                    album = detail.title,
                                    albumId = "ytm:album:$browseId",
                                    albumBrowseId = browseId,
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
            Result.success(detail)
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
            Result.success(InnerTubeParser.parseContinuationTracks(resp, fallbackAlbum, fallbackAlbumId))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun fetchRadioQueue(
        videoId: String?,
        playlistId: String? = null,
    ): Result<List<Track>> = withContext(Dispatchers.IO) {
        if (videoId.isNullOrBlank() && playlistId.isNullOrBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Seed radio kosong"))
        }
        try {
            val resp = innerTube.next(videoId = videoId, playlistId = playlistId)
            val tracks = InnerTubeParser.parseWatchQueue(resp)
            Result.success(tracks)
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
        if (!enabled && innerTubeDelegate.isInitialized()) {
            innerTube.clearStreamCache()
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
        return innerTube.resolveAudioStream(
            videoId = videoId,
            quality = quality,
            excludedProfiles = excludedProfiles,
            forceRefresh = forceRefresh,
        ).getOrNull()
    }

    fun invalidateSessionAndCache(videoId: String? = null) {
        if (innerTubeDelegate.isInitialized()) {
            innerTube.invalidateSession()
            if (!videoId.isNullOrBlank()) {
                innerTube.evictVideoStream(videoId)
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
    }

    fun clearStreamCache() {
        if (innerTubeDelegate.isInitialized()) {
            innerTube.clearStreamCache()
        }
    }

    private fun isActiveNetworkMetered(): Boolean {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        return runCatching { cm.isActiveNetworkMetered }.getOrDefault(false)
    }

    companion object {
        const val SOURCE_ID = OnlineTrackEntity.YT_MUSIC_SERVER_ID
    }
}
