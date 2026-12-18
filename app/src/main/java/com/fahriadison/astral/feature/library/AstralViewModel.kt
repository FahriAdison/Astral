package com.fahriadison.astral.feature.library

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.fahriadison.astral.core.audio.AstralEqualizerController
import com.fahriadison.astral.core.audio.AudioTagEditor
import com.fahriadison.astral.core.audio.BluetoothAudioMonitor
import com.fahriadison.astral.core.audio.PlaybackManager
import com.fahriadison.astral.core.audio.UsbAudioDeviceMonitor
import com.fahriadison.astral.core.datastore.UserPreferences
import com.fahriadison.astral.core.datastore.UserPreferencesRepository
import com.fahriadison.astral.core.di.AppContainer
import com.fahriadison.astral.core.model.AlbumSortOrder
import com.fahriadison.astral.core.model.AlbumSummary
import com.fahriadison.astral.core.model.ArtistSortOrder
import com.fahriadison.astral.core.model.ArtistSummary
import com.fahriadison.astral.core.model.AstralFontScale
import com.fahriadison.astral.core.model.AstralVisualStyle
import com.fahriadison.astral.core.model.AudioPipelineStatus
import com.fahriadison.astral.core.model.EditableAudioTags
import com.fahriadison.astral.core.model.EqConfig
import com.fahriadison.astral.core.model.EqPreset
import com.fahriadison.astral.core.model.EqualizerRuntimeStatus
import com.fahriadison.astral.core.model.FolderNode
import com.fahriadison.astral.core.model.LibrarySourceMode
import com.fahriadison.astral.core.model.LibraryTab
import com.fahriadison.astral.core.model.LyricsResult
import com.fahriadison.astral.core.model.PlaybackState
import com.fahriadison.astral.core.model.Playlist
import com.fahriadison.astral.core.model.ReplayGainMode
import com.fahriadison.astral.core.model.ScanSummary
import com.fahriadison.astral.core.model.SearchResults
import com.fahriadison.astral.core.model.SleepTimerState
import com.fahriadison.astral.core.model.StreamAudioQuality
import com.fahriadison.astral.core.model.TagWriteOutcome
import com.fahriadison.astral.core.model.Track
import com.fahriadison.astral.core.model.TrackSortOrder
import com.fahriadison.astral.core.model.UsbDacRuntimeStatus
import com.fahriadison.astral.core.model.UsbDacTransportMode
import com.fahriadison.astral.core.model.YtBrowseDetail
import com.fahriadison.astral.core.model.YtSearchFilter
import com.fahriadison.astral.core.model.YtSearchPage
import com.fahriadison.astral.core.source.FuzzyMatcher
import com.fahriadison.astral.core.source.HistoryTimeGroup
import com.fahriadison.astral.core.source.HomeDiscoveryEngine
import com.fahriadison.astral.core.source.LibraryGrouping
import com.fahriadison.astral.core.source.LibraryRepository
import com.fahriadison.astral.core.source.OnlineSourceRepository
import com.fahriadison.astral.core.source.SearchContinuationState
import com.fahriadison.astral.core.source.SearchPaginationKey
import com.fahriadison.astral.core.source.YtHomeFeedState
import com.fahriadison.astral.core.source.YtMusicRepository
import com.fahriadison.astral.core.updater.ApkInstallLaunchResult
import com.fahriadison.astral.core.updater.AppUpdaterUiState
import com.fahriadison.astral.core.updater.GitHubAppUpdater
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong

@Immutable
data class AstralUiState(
    val hasAudioPermission: Boolean = false,
    val hasNotificationPermission: Boolean = true,
    val isAudioPermissionPermanentlyDenied: Boolean = false,
    val isScanning: Boolean = false,
    val scanError: String? = null,
    val lastScanSummary: ScanSummary? = null,
    val allTracks: List<Track> = emptyList(),
    val tracks: List<Track> = emptyList(),
    val favoriteTracks: List<Track> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
    val albums: List<AlbumSummary> = emptyList(),
    val artists: List<ArtistSummary> = emptyList(),
    val recentlyPlayed: List<Track> = emptyList(),
    val mostPlayed: List<Track> = emptyList(),
    val newestTracks: List<Track> = emptyList(),
    val recentlyAddedAlbums: List<AlbumSummary> = emptyList(),
    val quickPicks: List<Track> = emptyList(),
    val forgottenFavorites: List<Track> = emptyList(),
    val trendingTracks: List<Track> = emptyList(),
    val isHomeRefreshing: Boolean = false,
    val folderRoots: List<FolderNode> = emptyList(),
    val collapseSingleFolders: Boolean = false,
    val selectedLibraryTab: LibraryTab = LibraryTab.TRACKS,
    val searchQuery: String = "",
    val instantSearchQuery: String = "",
    val searchResults: SearchResults = SearchResults(),
    val sortOrder: TrackSortOrder = TrackSortOrder.DATE_ADDED_DESC,
    val albumSortOrder: AlbumSortOrder = AlbumSortOrder.TITLE_ASC,
    val artistSortOrder: ArtistSortOrder = ArtistSortOrder.NAME_ASC,
    val preferences: UserPreferences = UserPreferences(),
    val librarySourceMode: LibrarySourceMode = LibrarySourceMode.LOCAL,
    val onlineTracks: List<Track> = emptyList(),
    val onlineAlbums: List<AlbumSummary> = emptyList(),
    val onlineArtists: List<ArtistSummary> = emptyList(),
    val onlineFavoriteTracks: List<Track> = emptyList(),
)

private data class HomeDiscoverySnapshot(
    val quickPicks: List<Track> = emptyList(),
    val forgottenFavorites: List<Track> = emptyList(),
    val trendingTracks: List<Track> = emptyList(),
    val isRefreshing: Boolean = false,
)

private data class LocalUiControls(
    val hasAudioPermission: Boolean,
    val hasNotificationPermission: Boolean,
    val canShowAudioRationale: Boolean = false,
    val activeScanCount: Int = 0,
    val scanError: String? = null,
    val lastScanSummary: ScanSummary? = null,
    val collapseSingleFolders: Boolean = false,
    val selectedLibraryTab: LibraryTab = LibraryTab.TRACKS,
    val librarySourceMode: LibrarySourceMode = LibrarySourceMode.LOCAL,
    val searchQuery: String = "",
)

private data class LibrarySnapshot(
    val allTracks: List<Track>,
    val favorites: List<Track>,
    val playlists: List<Playlist>,
    val recentlyPlayed: List<Track>,
    val mostPlayed: List<Track>,
    val cachedOnlineTracks: List<Track> = emptyList(),
)

@Immutable
data class TagEditorUiState(
    val isOpen: Boolean = false,
    val track: Track? = null,
    val tags: EditableAudioTags? = null,
    val isLoading: Boolean = false,
    val isSaving: Boolean = false,
    val errorMessage: String? = null,
    val pendingPermission: TagWriteOutcome.NeedsPermission? = null,
    val savedSuccessfully: Boolean = false,
)

@Immutable
data class YtSearchUiState(
    val query: String = "",
    val filter: YtSearchFilter = YtSearchFilter.ALL,
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val page: YtSearchPage = YtSearchPage(),
    val errorMessage: String? = null,
    val hasSearched: Boolean = false,
    val generation: Long = 0L,
)

@Immutable
data class YtBrowseDetailUiState(
    val browseId: String = "",
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val detail: YtBrowseDetail? = null,
    val errorMessage: String? = null,
)

class AstralViewModel(
    private val libraryRepository: LibraryRepository,
    private val preferencesRepository: UserPreferencesRepository,
    private val playbackManager: PlaybackManager,
    private val equalizerController: AstralEqualizerController,
    private val audioTagEditor: AudioTagEditor,
    private val onlineSourceRepository: OnlineSourceRepository,
    private val ytMusicRepository: YtMusicRepository,
    private val usbAudioDeviceMonitor: UsbAudioDeviceMonitor,
    private val bluetoothAudioMonitor: BluetoothAudioMonitor,
    private val usbDacStatusMutableFlow: MutableStateFlow<UsbDacRuntimeStatus>,
    private val audioPipelineStatusMutableFlow: MutableStateFlow<AudioPipelineStatus>,
    private val appUpdater: GitHubAppUpdater,
) : ViewModel() {

    val playbackState: StateFlow<PlaybackState> = playbackManager.playbackState
    val playbackPositionMs: StateFlow<Long> = playbackManager.playbackPositionMs
    val lyricsResult: StateFlow<LyricsResult> = playbackManager.lyricsResult
    val sleepTimerState: StateFlow<SleepTimerState> = playbackManager.sleepTimerState
    val eqConfig: StateFlow<EqConfig> = equalizerController.eqConfig
    val eqStatus: StateFlow<EqualizerRuntimeStatus> = equalizerController.status
    val usbDacStatus: StateFlow<UsbDacRuntimeStatus> = usbDacStatusMutableFlow.asStateFlow()
    val audioPipelineStatus: StateFlow<AudioPipelineStatus> = audioPipelineStatusMutableFlow.asStateFlow()
    val appUpdateState: StateFlow<AppUpdaterUiState> = appUpdater.state
    val ytHomeFeed: StateFlow<YtHomeFeedState> = ytMusicRepository.homeFeed

    val totalListenedMinutes: StateFlow<Long> = libraryRepository.totalListenedMsFlow
        .map { it / 60_000L }
        .distinctUntilChanged()
        .catch { e ->
            if (e is CancellationException) throw e
            emit(0L)
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = 0L,
        )

    private val _tagEditorState = MutableStateFlow(TagEditorUiState())
    val tagEditorState: StateFlow<TagEditorUiState> = _tagEditorState.asStateFlow()

    private val _ytSearchFilter = MutableStateFlow(YtSearchFilter.ALL)
    val ytSearchFilter: StateFlow<YtSearchFilter> = _ytSearchFilter.asStateFlow()

    private val ytSearchRetryTrigger = MutableStateFlow(0)

    private val _ytBrowseDetails = MutableStateFlow<Map<String, YtBrowseDetailUiState>>(emptyMap())
    val ytBrowseDetails: StateFlow<Map<String, YtBrowseDetailUiState>> = _ytBrowseDetails.asStateFlow()

    private val _isStartingRadio = MutableStateFlow(false)
    val isStartingRadio: StateFlow<Boolean> = _isStartingRadio.asStateFlow()

    private val _ytActionError = MutableStateFlow<String?>(null)
    val ytActionError: StateFlow<String?> = _ytActionError.asStateFlow()

    private val _dataTransferNotice = MutableStateFlow<String?>(null)
    val dataTransferNotice: StateFlow<String?> = _dataTransferNotice.asStateFlow()

    private var ytRadioJob: Job? = null
    private var homeDiscoveryJob: Job? = null
    private var ytSearchContinuationJob: Job? = null
    private val _quickPicksRelatedTracks = MutableStateFlow<List<Track>>(emptyList())
    private val _isHomeRefreshing = MutableStateFlow(false)
    private val ytSearchGeneration = AtomicLong(0L)
    private val suggestionGeneration = AtomicLong(0L)
    private val _ytSearchContinuation = MutableStateFlow(SearchContinuationState())

    private val controls = MutableStateFlow(
        LocalUiControls(
            hasAudioPermission = libraryRepository.hasAudioPermission(),
            hasNotificationPermission = libraryRepository.hasNotificationPermission(),
        ),
    )
    private val instantSearchQueryFlow = MutableStateFlow("")
    private var initialScanTriggered = false

    private val combinedFavoriteTracksFlow: Flow<List<Track>> = combine(
        libraryRepository.favoriteTracks,
        onlineSourceRepository.favoriteOnlineTracks,
    ) { localFavorites, onlineFavorites ->
        (localFavorites + onlineFavorites).distinctBy { it.id }
    }.catch { e ->
        if (e is CancellationException) throw e
        emit(emptyList())
    }

    private val librarySnapshotFlow: Flow<LibrarySnapshot> = combine(
        libraryRepository.allTracks,
        combinedFavoriteTracksFlow,
        libraryRepository.playlists,
        libraryRepository.recentlyPlayed,
        combine(
            libraryRepository.mostPlayed,
            onlineSourceRepository.youtubeCachedTracks,
        ) { mostPlayed, cachedOnline -> mostPlayed to cachedOnline },
    ) { allTracks, favorites, playlists, recents, (mostPlayed, cachedOnline) ->
        LibrarySnapshot(
            allTracks = allTracks,
            favorites = favorites,
            playlists = playlists,
            recentlyPlayed = recents,
            mostPlayed = mostPlayed,
            cachedOnlineTracks = cachedOnline,
        )
    }

    private val mergedPlayTimestampsFlow: Flow<Map<String, Long>> = combine(
        libraryRepository.recentPlayTimestampsFlow,
        preferencesRepository.trackLastPlayedMsFlow,
    ) { localTimestamps, prefTimestamps ->
        if (localTimestamps.isEmpty()) {
            prefTimestamps
        } else if (prefTimestamps.isEmpty()) {
            localTimestamps
        } else {
            val merged = HashMap<String, Long>(localTimestamps.size + prefTimestamps.size)
            localTimestamps.forEach { (id, ts) -> merged[id] = ts }
            prefTimestamps.forEach { (id, ts) ->
                val cur = merged[id] ?: 0L
                if (ts > cur) merged[id] = ts
            }
            merged
        }
    }.catch { e ->
        if (e is CancellationException) throw e
        emit(emptyMap())
    }

    private val homeDiscoveryFlow: Flow<HomeDiscoverySnapshot> = combine(
        librarySnapshotFlow,
        onlineSourceRepository.youtubeCachedTracks,
        mergedPlayTimestampsFlow,
        ytHomeFeed,
        combine(_quickPicksRelatedTracks, _isHomeRefreshing) { rel, refreshing -> rel to refreshing },
    ) { lib, cachedOnline, timestamps, homeFeed, (related, refreshing) ->
        val favoriteIds = lib.favorites.mapTo(HashSet()) { it.id }
        val nowMs = System.currentTimeMillis()
        HomeDiscoverySnapshot(
            quickPicks = HomeDiscoveryEngine.buildQuickPicks(
                recentLocal = lib.recentlyPlayed,
                cachedOnline = cachedOnline,
                lastPlayedById = timestamps,
                relatedTracks = related,
                favoriteIds = favoriteIds,
            ),
            forgottenFavorites = HomeDiscoveryEngine.buildForgottenFavorites(
                favorites = lib.favorites,
                lastPlayedById = timestamps,
                nowMs = nowMs,
            ),
            trendingTracks = HomeDiscoveryEngine.extractTrendingTracks(
                chartsShelves = homeFeed.chartsShelves,
                homeShelves = homeFeed.shelves,
                favoriteIds = favoriteIds,
            ),
            isRefreshing = refreshing,
        )
    }.catch { e ->
        if (e is CancellationException) throw e
        emit(HomeDiscoverySnapshot())
    }

    // Ignore volatile playback session fields so 5s position ticks never trigger library re-grouping.
    private val uiPreferencesFlow: Flow<UserPreferences> = libraryRepository.preferences
        .distinctUntilChanged { old, new ->
            old.visualStyle == new.visualStyle &&
                old.fontScale == new.fontScale &&
                old.usePureBlack == new.usePureBlack &&
                old.dynamicArtworkAccent == new.dynamicArtworkAccent &&
                old.fullScreenArtworkBackdrop == new.fullScreenArtworkBackdrop &&
                old.customPlayerBackdropUri == new.customPlayerBackdropUri &&
                old.customAppWallpaperUri == new.customAppWallpaperUri &&
                old.hasRequestedAudioPermission == new.hasRequestedAudioPermission &&
                old.minDurationSeconds == new.minDurationSeconds &&
                old.includedFolders == new.includedFolders &&
                old.excludedFolders == new.excludedFolders &&
                old.pauseOnHeadsetDisconnect == new.pauseOnHeadsetDisconnect &&
                old.resumeOnHeadsetConnect == new.resumeOnHeadsetConnect &&
                old.broadcastPlaybackStatus == new.broadcastPlaybackStatus &&
                old.splitMultiArtists == new.splitMultiArtists &&
                old.crossfadeSeconds == new.crossfadeSeconds &&
                old.rememberLastQueue == new.rememberLastQueue &&
                old.lastScanEpochMs == new.lastScanEpochMs &&
                old.customEqPresets == new.customEqPresets &&
                old.audioBoostPercent == new.audioBoostPercent &&
                old.replayGainEnabled == new.replayGainEnabled &&
                old.replayGainMode == new.replayGainMode &&
                old.playbackSpeed == new.playbackSpeed &&
                old.preservePitch == new.preservePitch &&
                old.skipSilenceEnabled == new.skipSilenceEnabled &&
                old.usbDacBitPerfectEnabled == new.usbDacBitPerfectEnabled &&
                old.onlineLyricsEnabled == new.onlineLyricsEnabled &&
                old.ytMusicEnabled == new.ytMusicEnabled &&
                old.ytAudioQualityWifi == new.ytAudioQualityWifi &&
                old.ytAudioQualityCellular == new.ytAudioQualityCellular &&
                old.saveSearchHistory == new.saveSearchHistory &&
                old.searchHistory == new.searchHistory &&
                old.ignoredUpdateVersion == new.ignoredUpdateVersion &&
                old.libraryTrackSortOrder == new.libraryTrackSortOrder &&
                old.libraryAlbumSortOrder == new.libraryAlbumSortOrder &&
                old.libraryArtistSortOrder == new.libraryArtistSortOrder
        }

    val playHistoryGroups: StateFlow<List<HistoryTimeGroup>> = combine(
        librarySnapshotFlow,
        mergedPlayTimestampsFlow,
        preferencesRepository.playHistorySnapshotsFlow,
    ) { lib, timestamps, snapshots ->
        val favoriteIds = lib.favorites.mapTo(HashSet()) { it.id }
        val items = HomeDiscoveryEngine.buildPlayHistoryItems(
            localTracks = lib.allTracks,
            cachedOnline = lib.cachedOnlineTracks,
            timestamps = timestamps,
            favoriteIds = favoriteIds,
            limit = HomeDiscoveryEngine.HISTORY_MAX_ITEMS,
            snapshots = snapshots,
        )
        HomeDiscoveryEngine.groupPlayHistory(items)
    }
        .flowOn(Dispatchers.Default)
        .catch { e ->
            if (e is CancellationException) throw e
            emit(emptyList())
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = emptyList(),
        )

    @OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
    val searchSuggestions: StateFlow<List<String>> = combine(
        instantSearchQueryFlow.map { it.trim() }.debounce(300L).distinctUntilChanged(),
        uiPreferencesFlow.map { it.ytMusicEnabled }.distinctUntilChanged(),
    ) { query, ytEnabled ->
        query to ytEnabled
    }
        .flatMapLatest { (query, ytEnabled) ->
            if (!ytEnabled || query.length < 2) {
                flowOf(emptyList())
            } else {
                val expectedGen = suggestionGeneration.get()
                flow {
                    val suggestions = ytMusicRepository.fetchSearchSuggestions(query)
                    val stillFresh = suggestionGeneration.get() == expectedGen &&
                        instantSearchQueryFlow.value.trim() == query
                    emit(if (stillFresh) suggestions else emptyList())
                }
            }
        }
        .catch { e ->
            if (e is CancellationException) throw e
            emit(emptyList())
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = emptyList(),
        )

    @OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
    private val baseYtSearchFlow: Flow<YtSearchUiState> = combine(
        instantSearchQueryFlow.map { it.trim() }.debounce(380L).distinctUntilChanged(),
        _ytSearchFilter,
        uiPreferencesFlow.map { it.ytMusicEnabled }.distinctUntilChanged(),
        ytSearchRetryTrigger,
    ) { query, filter, ytEnabled, _ ->
        Triple(query, filter, ytEnabled)
    }
        .flatMapLatest { (query, filter, ytEnabled) ->
            ytSearchContinuationJob?.cancel()
            _ytSearchContinuation.value = SearchContinuationState()
            val expectedGen = ytSearchGeneration.get()
            if (!ytEnabled || query.length < 2) {
                flowOf(
                    YtSearchUiState(
                        query = query,
                        filter = filter,
                        isLoading = false,
                        page = YtSearchPage(),
                        errorMessage = null,
                        hasSearched = false,
                        generation = expectedGen,
                    ),
                )
            } else {
                flow {
                    emit(
                        YtSearchUiState(
                            query = query,
                            filter = filter,
                            isLoading = true,
                            page = YtSearchPage(),
                            errorMessage = null,
                            hasSearched = false,
                            generation = expectedGen,
                        ),
                    )
                    val result = ytMusicRepository.searchUnified(query, filter)
                    if (ytSearchGeneration.get() != expectedGen ||
                        instantSearchQueryFlow.value.trim() != query ||
                        _ytSearchFilter.value != filter
                    ) {
                        return@flow
                    }
                    val page = result.getOrNull()
                    if (page == null) {
                        val error = result.exceptionOrNull()
                        emit(
                            YtSearchUiState(
                                query = query,
                                filter = filter,
                                isLoading = false,
                                page = YtSearchPage(),
                                errorMessage = error?.message ?: "Gagal mencari di YouTube Music",
                                hasSearched = true,
                                generation = expectedGen,
                            ),
                        )
                        return@flow
                    }
                    emit(
                        YtSearchUiState(
                            query = query,
                            filter = filter,
                            isLoading = false,
                            page = page,
                            errorMessage = null,
                            hasSearched = true,
                            generation = expectedGen,
                        ),
                    )
                    var currentTracks = page.tracks
                    var currentVideos = page.videos
                    val missingIds = (currentTracks + currentVideos)
                        .asSequence()
                        .filter { it.durationMs <= 0L }
                        .map { it.id }
                        .distinct()
                        .toList()
                    if (missingIds.isNotEmpty()) {
                        val cachedById = runCatching {
                            onlineSourceRepository.getCachedTracksByIds(missingIds)
                                .associateBy { it.id }
                        }.getOrDefault(emptyMap())
                        val mergedTracksNow = mergeMissingTrackDurations(currentTracks, cachedById)
                        val mergedVideosNow = mergeMissingTrackDurations(currentVideos, cachedById)
                        if (mergedTracksNow != currentTracks || mergedVideosNow != currentVideos) {
                            currentTracks = mergedTracksNow
                            currentVideos = mergedVideosNow
                            emit(
                                YtSearchUiState(
                                    query = query,
                                    filter = filter,
                                    isLoading = false,
                                    page = page.copy(tracks = currentTracks, videos = currentVideos),
                                    errorMessage = null,
                                    hasSearched = true,
                                    generation = expectedGen,
                                ),
                            )
                        }
                        if ((currentTracks + currentVideos).any { it.durationMs <= 0L }) {
                            emitAll(
                                onlineSourceRepository.youtubeCachedTracks
                                    .transformWhile<List<Track>, YtSearchUiState> { cachedList ->
                                        val byId = cachedList.associateBy { it.id }
                                        val nextTracks = mergeMissingTrackDurations(currentTracks, byId)
                                        val nextVideos = mergeMissingTrackDurations(currentVideos, byId)
                                        if (nextTracks != currentTracks || nextVideos != currentVideos) {
                                            currentTracks = nextTracks
                                            currentVideos = nextVideos
                                            emit(
                                                YtSearchUiState(
                                                    query = query,
                                                    filter = filter,
                                                    isLoading = false,
                                                    page = page.copy(tracks = currentTracks, videos = currentVideos),
                                                    errorMessage = null,
                                                    hasSearched = true,
                                                    generation = expectedGen,
                                                ),
                                            )
                                        }
                                        (currentTracks + currentVideos).any { it.durationMs <= 0L }
                                    },
                            )
                        }
                    }
                }
            }
        }
        .catch { e ->
            if (e is CancellationException) throw e
            emit(YtSearchUiState(errorMessage = e.message))
        }

    val ytSearchState: StateFlow<YtSearchUiState> = combine(
        baseYtSearchFlow,
        _ytSearchContinuation,
    ) { base, continuation ->
        val baseKey = SearchPaginationKey(
            query = base.query,
            filter = base.filter,
            params = base.filter.params,
            generation = base.generation,
        )
        val mergedPage = if (continuation.key == baseKey && continuation.mergedExtra != null) {
            HomeDiscoveryEngine.mergeYtSearchPages(base.page, continuation.mergedExtra)
        } else {
            base.page
        }
        val loadingMore = continuation.isLoadingMore && continuation.key == baseKey
        base.copy(
            page = mergedPage,
            isLoadingMore = loadingMore,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = YtSearchUiState(),
    )

    private val fuzzySearchFlow: Flow<Pair<String, SearchResults>> = combine(
        instantSearchQueryFlow,
        libraryRepository.allTracks,
    ) { query, allTracks ->
        if (query.isBlank()) {
            query to SearchResults()
        } else {
            val albums = LibraryGrouping.groupAlbums(allTracks, AlbumSortOrder.TITLE_ASC)
            val artists = LibraryGrouping.groupArtists(allTracks, ArtistSortOrder.NAME_ASC)
            query to FuzzyMatcher.search(query, allTracks, albums, artists)
        }
    }.flowOn(Dispatchers.Default)

    val uiState: StateFlow<AstralUiState> = combine(
        controls,
        librarySnapshotFlow,
        uiPreferencesFlow,
        fuzzySearchFlow,
        homeDiscoveryFlow,
    ) { ctrl, lib, prefs, (instantQuery, searchResults), discovery ->
        val localTracks = LibraryGrouping.filterLocalOnlyTracks(lib.allTracks)
        val filteredTracks = filterAndSortTracks(
            tracks = localTracks,
            query = ctrl.searchQuery,
            sortOrder = prefs.libraryTrackSortOrder,
        )
        val albums = LibraryGrouping.groupAlbums(localTracks, prefs.libraryAlbumSortOrder)
        val artists = LibraryGrouping.groupArtists(localTracks, prefs.libraryArtistSortOrder, prefs.splitMultiArtists)

        val onlineRawTracks = LibraryGrouping.filterOnlineOnlyTracks(
            onlineFavorites = lib.favorites,
            cachedOnlineTracks = lib.cachedOnlineTracks,
            ytMusicEnabled = prefs.ytMusicEnabled,
        )
        val onlineTracks = filterAndSortTracks(
            tracks = onlineRawTracks,
            query = "",
            sortOrder = prefs.libraryTrackSortOrder,
        )
        val onlineAlbums = LibraryGrouping.groupAlbums(onlineRawTracks, prefs.libraryAlbumSortOrder)
        val onlineArtists = LibraryGrouping.groupArtists(onlineRawTracks, prefs.libraryArtistSortOrder, prefs.splitMultiArtists)
        val onlineFavorites = if (prefs.ytMusicEnabled) {
            lib.favorites.filter { it.isOnline }.distinctBy { it.id }
        } else {
            emptyList()
        }

        val sortedByAdded = localTracks.sortedByDescending { it.dateAddedEpochSec }
        val newestTracks = sortedByAdded.take(8)
        val recentAlbums = sortedByAdded
            .take(40)
            .let { LibraryGrouping.groupAlbums(it, AlbumSortOrder.TITLE_ASC) }
            .sortedByDescending { album -> album.tracks.maxOfOrNull { t -> t.dateAddedEpochSec } ?: 0L }
            .take(10)
        val folders = libraryRepository.buildFolderTree(
            tracks = localTracks,
            collapseSingleChild = ctrl.collapseSingleFolders,
        )
        val permanentlyDenied = !ctrl.hasAudioPermission &&
            prefs.hasRequestedAudioPermission &&
            !ctrl.canShowAudioRationale

        AstralUiState(
            hasAudioPermission = ctrl.hasAudioPermission,
            hasNotificationPermission = ctrl.hasNotificationPermission,
            isAudioPermissionPermanentlyDenied = permanentlyDenied,
            isScanning = ctrl.activeScanCount > 0,
            scanError = ctrl.scanError,
            lastScanSummary = ctrl.lastScanSummary,
            allTracks = localTracks,
            tracks = filteredTracks,
            favoriteTracks = lib.favorites,
            playlists = lib.playlists,
            albums = albums,
            artists = artists,
            recentlyPlayed = lib.recentlyPlayed,
            mostPlayed = lib.mostPlayed,
            newestTracks = newestTracks,
            recentlyAddedAlbums = recentAlbums,
            quickPicks = discovery.quickPicks,
            forgottenFavorites = discovery.forgottenFavorites,
            trendingTracks = discovery.trendingTracks,
            isHomeRefreshing = discovery.isRefreshing,
            folderRoots = folders,
            collapseSingleFolders = ctrl.collapseSingleFolders,
            selectedLibraryTab = ctrl.selectedLibraryTab,
            searchQuery = ctrl.searchQuery,
            instantSearchQuery = instantQuery,
            searchResults = searchResults,
            sortOrder = prefs.libraryTrackSortOrder,
            albumSortOrder = prefs.libraryAlbumSortOrder,
            artistSortOrder = prefs.libraryArtistSortOrder,
            preferences = prefs,
            librarySourceMode = ctrl.librarySourceMode,
            onlineTracks = onlineTracks,
            onlineAlbums = onlineAlbums,
            onlineArtists = onlineArtists,
            onlineFavoriteTracks = onlineFavorites,
        )
    }
        .flowOn(Dispatchers.Default)
        .catch { e ->
            if (e is CancellationException) throw e
            emit(
                AstralUiState(
                    hasAudioPermission = libraryRepository.hasAudioPermission(),
                    hasNotificationPermission = libraryRepository.hasNotificationPermission(),
                ),
            )
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = AstralUiState(
                hasAudioPermission = libraryRepository.hasAudioPermission(),
                hasNotificationPermission = libraryRepository.hasNotificationPermission(),
            ),
        )

    init {
        runCatching { usbAudioDeviceMonitor.start() }
        if (libraryRepository.hasAudioPermission()) {
            initialScanTriggered = true
            rescanLibrary()
        }
        viewModelScope.launch {
            combine(
                controls.map { it.librarySourceMode }.distinctUntilChanged(),
                uiPreferencesFlow.map { it.ytMusicEnabled }.distinctUntilChanged(),
            ) { mode, ytEnabled ->
                mode == LibrarySourceMode.ONLINE && ytEnabled
            }
                .distinctUntilChanged()
                .catch { e ->
                    if (e is CancellationException) throw e
                    emit(false)
                }
                .collect { shouldAutoLoadYt ->
                    if (shouldAutoLoadYt) {
                        ytMusicRepository.loadHomeAndCharts(forceRefresh = false)
                    }
                }
        }
        viewModelScope.launch {
            uiPreferencesFlow.map { it.ytMusicEnabled }
                .distinctUntilChanged()
                .catch { e ->
                    if (e is CancellationException) throw e
                    emit(false)
                }
                .collect { ytEnabled ->
                    if (ytEnabled) {
                        kotlinx.coroutines.delay(1_200L)
                        refreshHomeDiscovery(forceRefresh = false)
                    } else {
                        homeDiscoveryJob?.cancel()
                        _quickPicksRelatedTracks.value = emptyList()
                    }
                }
        }
        viewModelScope.launch {
            // Auto-check update saat app dibuka; retry 5 menit saat error, 4 jam saat sukses.
            kotlinx.coroutines.delay(6_000)
            runCatching { appUpdater.checkForUpdatesIfNeeded() }
            while (true) {
                val delayMs = GitHubAppUpdater.nextAutoCheckDelayMs(appUpdater.state.value.status)
                kotlinx.coroutines.delay(delayMs)
                runCatching { appUpdater.checkForUpdates(force = true) }
            }
        }
    }

    fun audioPermissionName(): String = libraryRepository.audioPermissionName()

    fun requiredRuntimePermissions(): Array<String> {
        return libraryRepository.requiredRuntimePermissions()
    }

    fun refreshPermissionState(canShowAudioRationale: Boolean = false) {
        val granted = libraryRepository.hasAudioPermission()
        val notifGranted = libraryRepository.hasNotificationPermission()
        controls.update {
            it.copy(
                hasAudioPermission = granted,
                hasNotificationPermission = notifGranted,
                canShowAudioRationale = if (granted) false else canShowAudioRationale,
            )
        }
        if (granted && !initialScanTriggered) {
            initialScanTriggered = true
            rescanLibrary()
        }
    }

    fun onPermissionResult(
        granted: Boolean,
        notificationGranted: Boolean = libraryRepository.hasNotificationPermission(),
        canShowAudioRationale: Boolean = false,
    ) {
        viewModelScope.launch {
            preferencesRepository.setHasRequestedAudioPermission(true)
        }
        controls.update {
            it.copy(
                hasAudioPermission = granted,
                hasNotificationPermission = notificationGranted,
                canShowAudioRationale = if (granted) false else canShowAudioRationale,
            )
        }
        if (granted) {
            initialScanTriggered = true
            rescanLibrary()
        }
    }

    fun rescanLibrary() {
        if (!libraryRepository.hasAudioPermission()) {
            controls.update {
                it.copy(
                    hasAudioPermission = false,
                    hasNotificationPermission = libraryRepository.hasNotificationPermission(),
                )
            }
            return
        }
        viewModelScope.launch {
            controls.update {
                it.copy(
                    activeScanCount = it.activeScanCount + 1,
                    scanError = null,
                )
            }
            try {
                val summary = libraryRepository.rescanLibrary()
                val stillPermitted = libraryRepository.hasAudioPermission()
                controls.update {
                    it.copy(
                        hasAudioPermission = stillPermitted,
                        hasNotificationPermission = libraryRepository.hasNotificationPermission(),
                        lastScanSummary = if (stillPermitted) summary else null,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val stillPermitted = libraryRepository.hasAudioPermission()
                controls.update {
                    it.copy(
                        hasAudioPermission = stillPermitted,
                        hasNotificationPermission = libraryRepository.hasNotificationPermission(),
                        scanError = if (stillPermitted) {
                            e.message ?: "Gagal memindai pustaka lokal."
                        } else {
                            null
                        },
                    )
                }
            } finally {
                controls.update {
                    it.copy(activeScanCount = (it.activeScanCount - 1).coerceAtLeast(0))
                }
            }
        }
    }

    fun dismissScanBanner() {
        controls.update { it.copy(lastScanSummary = null) }
    }

    fun selectLibraryTab(tab: LibraryTab) {
        controls.update { it.copy(selectedLibraryTab = tab) }
    }

    fun updateSearchQuery(query: String) {
        controls.update { it.copy(searchQuery = query) }
    }

    fun updateInstantSearchQuery(query: String) {
        val prevTrimmed = instantSearchQueryFlow.value.trim()
        val nextTrimmed = query.trim()
        instantSearchQueryFlow.value = query
        if (prevTrimmed != nextTrimmed) {
            suggestionGeneration.incrementAndGet()
            resetYtSearchPagination()
        }
    }

    fun updateSortOrder(order: TrackSortOrder) {
        viewModelScope.launch {
            preferencesRepository.setLibraryTrackSortOrder(order)
        }
    }

    fun updateAlbumSortOrder(order: AlbumSortOrder) {
        viewModelScope.launch {
            preferencesRepository.setLibraryAlbumSortOrder(order)
        }
    }

    fun updateArtistSortOrder(order: ArtistSortOrder) {
        viewModelScope.launch {
            preferencesRepository.setLibraryArtistSortOrder(order)
        }
    }

    fun toggleCollapseSingleFolders() {
        controls.update { it.copy(collapseSingleFolders = !it.collapseSingleFolders) }
    }

    fun toggleFavorite(track: Track) {
        viewModelScope.launch {
            if (track.isOnline) {
                onlineSourceRepository.toggleOnlineFavorite(track)
            } else {
                libraryRepository.toggleFavorite(track)
            }
        }
    }

    fun observeTracksInFolder(folderPath: String): Flow<List<Track>> {
        return libraryRepository.observeTracksInFolder(folderPath)
    }

    fun observeTracksInPlaylist(playlistId: Long): Flow<List<Track>> {
        return libraryRepository.observeTracksInPlaylist(playlistId)
    }

    fun createPlaylist(name: String) {
        viewModelScope.launch {
            libraryRepository.createPlaylist(name)
        }
    }

    fun createPlaylistAndAddTrack(name: String, trackId: String) {
        viewModelScope.launch {
            val playlistId = libraryRepository.createPlaylist(name) ?: return@launch
            libraryRepository.addTrackToPlaylist(playlistId, trackId)
        }
    }

    fun renamePlaylist(playlistId: Long, newName: String) {
        viewModelScope.launch {
            libraryRepository.renamePlaylist(playlistId, newName)
        }
    }

    fun deletePlaylist(playlistId: Long) {
        viewModelScope.launch {
            libraryRepository.deletePlaylist(playlistId)
        }
    }

    fun addTrackToPlaylist(playlistId: Long, trackId: String) {
        viewModelScope.launch {
            libraryRepository.addTrackToPlaylist(playlistId, trackId)
        }
    }

    fun removeTrackFromPlaylist(playlistId: Long, trackId: String) {
        viewModelScope.launch {
            libraryRepository.removeTrackFromPlaylist(playlistId, trackId)
        }
    }

    fun setVisualStyle(style: AstralVisualStyle) {
        viewModelScope.launch {
            preferencesRepository.setVisualStyle(style)
        }
    }

    fun setUsePureBlack(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setUsePureBlack(enabled)
        }
    }

    fun setDynamicArtworkAccent(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setDynamicArtworkAccent(enabled)
        }
    }

    fun setMinDurationSeconds(seconds: Int) {
        viewModelScope.launch {
            preferencesRepository.setMinDurationSeconds(seconds)
            if (libraryRepository.hasAudioPermission()) {
                rescanLibrary()
            }
        }
    }

    fun addIncludedFolder(path: String) {
        viewModelScope.launch {
            preferencesRepository.addIncludedFolder(path)
            if (libraryRepository.hasAudioPermission()) {
                rescanLibrary()
            }
        }
    }

    fun removeIncludedFolder(path: String) {
        viewModelScope.launch {
            preferencesRepository.removeIncludedFolder(path)
            if (libraryRepository.hasAudioPermission()) {
                rescanLibrary()
            }
        }
    }

    fun addExcludedFolder(path: String) {
        viewModelScope.launch {
            preferencesRepository.addExcludedFolder(path)
            if (libraryRepository.hasAudioPermission()) {
                rescanLibrary()
            }
        }
    }

    fun removeExcludedFolder(path: String) {
        viewModelScope.launch {
            preferencesRepository.removeExcludedFolder(path)
            if (libraryRepository.hasAudioPermission()) {
                rescanLibrary()
            }
        }
    }

    fun setPauseOnHeadsetDisconnect(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setPauseOnHeadsetDisconnect(enabled)
        }
    }

    fun setResumeOnHeadsetConnect(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setResumeOnHeadsetConnect(enabled)
        }
    }

    fun setBroadcastPlaybackStatus(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setBroadcastPlaybackStatus(enabled)
        }
    }

    fun setSplitMultiArtists(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setSplitMultiArtists(enabled)
        }
    }

    fun setCrossfadeSeconds(seconds: Int) {
        viewModelScope.launch {
            preferencesRepository.setCrossfadeSeconds(seconds)
        }
    }

    fun setRememberLastQueue(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setRememberLastQueue(enabled)
        }
    }

    fun playTracks(tracks: List<Track>, startIndex: Int, sourceLabel: String = "LIBRARY") {
        playbackManager.playTracks(tracks, startIndex, sourceLabel)
    }

    fun shufflePlayTracks(tracks: List<Track>, sourceLabel: String = "SHUFFLE") {
        if (tracks.isEmpty()) return
        val randomStart = tracks.indices.random()
        playbackManager.playTracks(tracks, randomStart, sourceLabel, shuffle = true)
    }

    fun shufflePlayAll() {
        val all = uiState.value.allTracks
        shufflePlayTracks(all, "ALL TRACKS")
    }

    fun playFolderRecursive(folderPath: String, label: String) {
        val folderTracks = LibraryGrouping.collectTracksUnderFolder(uiState.value.allTracks, folderPath)
        if (folderTracks.isNotEmpty()) {
            playbackManager.playTracks(folderTracks, 0, label.uppercase())
        }
    }

    fun playNext(tracks: List<Track>) {
        playbackManager.playNext(tracks)
    }

    fun addToQueue(tracks: List<Track>) {
        playbackManager.addToQueue(tracks)
    }

    fun reorderQueue(fromIndex: Int, toIndex: Int) {
        playbackManager.reorderQueue(fromIndex, toIndex)
    }

    fun removeFromQueue(index: Int) {
        playbackManager.removeFromQueue(index)
    }

    fun removeFromQueueByEntryId(
        entryId: String,
        onRemoved: (com.fahriadison.astral.core.audio.RemovedQueueEntry) -> Unit = {},
    ) {
        playbackManager.removeFromQueueByEntryId(entryId, onRemoved)
    }

    fun restoreQueueEntry(removed: com.fahriadison.astral.core.audio.RemovedQueueEntry) {
        playbackManager.restoreQueueEntry(removed)
    }

    fun clearQueue() {
        playbackManager.clearQueue()
    }

    fun playQueueItemAt(index: Int) {
        playbackManager.playQueueItemAt(index)
    }

    fun togglePlayPause() {
        playbackManager.togglePlayPause()
    }

    fun skipToNext() {
        playbackManager.skipToNext()
    }

    fun skipToPrevious() {
        playbackManager.skipToPrevious()
    }

    fun seekToFraction(fraction: Float) {
        playbackManager.seekToFraction(fraction)
    }

    fun seekToPosition(positionMs: Long) {
        playbackManager.seekToPosition(positionMs)
    }

    fun toggleShuffle() {
        playbackManager.toggleShuffle()
    }

    fun cycleRepeatMode() {
        playbackManager.cycleRepeatMode()
    }

    fun setEqEnabled(enabled: Boolean) {
        equalizerController.commitConfig(eqConfig.value.copy(enabled = enabled))
    }

    fun selectEqPreset(preset: EqPreset) {
        equalizerController.commitConfig(
            eqConfig.value.copy(
                presetId = preset.id,
                bandGainsDb = preset.bandGainsDb,
                preampDb = preset.preampDb,
            ),
        )
    }

    fun previewEqBand(bandIndex: Int, gainDb: Float) {
        val current = eqConfig.value
        val updatedBands = current.bandGainsDb.toMutableList()
        if (bandIndex in updatedBands.indices) {
            updatedBands[bandIndex] = gainDb
            equalizerController.updateLivePreview(current.copy(bandGainsDb = updatedBands))
        }
    }

    fun commitEqBand(bandIndex: Int, gainDb: Float) {
        val current = eqConfig.value
        val updatedBands = current.bandGainsDb.toMutableList()
        if (bandIndex in updatedBands.indices) {
            updatedBands[bandIndex] = gainDb
            equalizerController.commitConfig(current.copy(bandGainsDb = updatedBands))
        }
    }

    fun previewEqPreamp(preampDb: Float) {
        equalizerController.updateLivePreview(eqConfig.value.copy(preampDb = preampDb))
    }

    fun commitEqPreamp(preampDb: Float) {
        equalizerController.commitConfig(eqConfig.value.copy(preampDb = preampDb))
    }

    fun resetEqualizer() {
        equalizerController.reset(keepEnabled = true)
    }

    fun startSleepTimerMinutes(minutes: Int) {
        playbackManager.startSleepTimerMinutes(minutes)
    }

    fun startSleepTimerEndOfTrack() {
        playbackManager.startSleepTimerEndOfTrack()
    }

    fun cancelSleepTimer() {
        playbackManager.cancelSleepTimer()
    }

    fun openTagEditor(track: Track) {
        _tagEditorState.value = TagEditorUiState(
            isOpen = true,
            track = track,
            isLoading = true,
        )
        viewModelScope.launch {
            val loaded = audioTagEditor.readTags(track)
            _tagEditorState.update { state ->
                if (!state.isOpen || state.track?.id != track.id) return@update state
                state.copy(
                    tags = loaded,
                    isLoading = false,
                    errorMessage = loaded.readError,
                )
            }
        }
    }

    fun updateEditingTags(transform: (EditableAudioTags) -> EditableAudioTags) {
        _tagEditorState.update { state ->
            val current = state.tags ?: return@update state
            state.copy(
                tags = transform(current),
                errorMessage = null,
                savedSuccessfully = false,
            )
        }
    }

    fun saveEditedTags() {
        val currentTags = _tagEditorState.value.tags ?: return
        if (_tagEditorState.value.isSaving) return
        _tagEditorState.update {
            it.copy(
                isSaving = true,
                errorMessage = null,
                pendingPermission = null,
                savedSuccessfully = false,
            )
        }
        viewModelScope.launch {
            submitTagWrite(currentTags)
        }
    }

    fun onWritePermissionResult(granted: Boolean) {
        val pending = _tagEditorState.value.pendingPermission?.pendingTags
        _tagEditorState.update { it.copy(pendingPermission = null) }
        if (!granted || pending == null) {
            _tagEditorState.update {
                it.copy(
                    isSaving = false,
                    errorMessage = "Izin ubah file ditolak oleh sistem.",
                )
            }
            return
        }
        _tagEditorState.update { it.copy(isSaving = true, errorMessage = null) }
        viewModelScope.launch {
            submitTagWrite(pending)
        }
    }

    fun dismissTagEditor() {
        _tagEditorState.value = TagEditorUiState()
    }

    private suspend fun submitTagWrite(tags: EditableAudioTags) {
        when (val outcome = audioTagEditor.writeTags(tags)) {
            is TagWriteOutcome.Success -> {
                val updated = outcome.updatedTags
                val updatedStats = withContext(Dispatchers.IO) {
                    audioTagEditor.resolveUpdatedFileStats(updated.uri)
                }
                libraryRepository.updateTrackTags(
                    trackId = updated.trackId,
                    title = updated.title,
                    artist = updated.artist,
                    album = updated.album,
                    sizeBytes = updatedStats?.first,
                    dateModifiedSec = updatedStats?.second,
                )
                _tagEditorState.value = TagEditorUiState(
                    isOpen = true,
                    track = _tagEditorState.value.track?.copy(
                        title = updated.title,
                        artist = updated.artist,
                        album = updated.album,
                    ),
                    tags = updated,
                    isLoading = false,
                    isSaving = false,
                    savedSuccessfully = true,
                )
            }
            is TagWriteOutcome.NeedsPermission -> {
                _tagEditorState.update {
                    it.copy(
                        isSaving = false,
                        pendingPermission = outcome,
                    )
                }
            }
            is TagWriteOutcome.Failure -> {
                _tagEditorState.update {
                    it.copy(
                        isSaving = false,
                        errorMessage = outcome.message,
                    )
                }
            }
        }
    }

    fun selectLibrarySourceMode(mode: LibrarySourceMode) {
        controls.update { it.copy(librarySourceMode = mode) }
    }

    fun refreshYtMusicHome() {
        if (!uiState.value.preferences.ytMusicEnabled) return
        viewModelScope.launch {
            ytMusicRepository.loadHomeAndCharts(forceRefresh = true)
        }
    }

    fun selectYtSearchFilter(filter: YtSearchFilter) {
        if (_ytSearchFilter.value != filter) {
            _ytSearchFilter.value = filter
            resetYtSearchPagination()
        }
    }

    fun retryYtSearch() {
        resetYtSearchPagination()
        ytSearchRetryTrigger.update { it + 1 }
    }

    private fun currentSearchPaginationKey(): SearchPaginationKey {
        val filter = _ytSearchFilter.value
        return SearchPaginationKey(
            query = instantSearchQueryFlow.value.trim(),
            filter = filter,
            params = filter.params,
            generation = ytSearchGeneration.get(),
        )
    }

    private fun resetYtSearchPagination() {
        ytSearchGeneration.incrementAndGet()
        ytSearchContinuationJob?.cancel()
        _ytSearchContinuation.value = SearchContinuationState()
    }

    fun loadMoreYtSearchResults() {
        val snap = ytSearchState.value
        val token = snap.page.continuationToken?.takeIf { it.isNotBlank() } ?: return
        if (snap.isLoading || snap.isLoadingMore) return

        val expectedKey = SearchPaginationKey(
            query = snap.query,
            filter = snap.filter,
            params = snap.filter.params,
            generation = snap.generation,
        )
        if (expectedKey != currentSearchPaginationKey()) return

        val nextContState = HomeDiscoveryEngine.beginContinuationRequest(
            state = _ytSearchContinuation.value,
            expectedKey = expectedKey,
            token = token,
        ) ?: return
        _ytSearchContinuation.value = nextContState

        ytSearchContinuationJob?.cancel()
        ytSearchContinuationJob = viewModelScope.launch {
            try {
                val result = ytMusicRepository.searchContinuation(token, expectedKey.filter)
                val nextPage = result.getOrNull()
                val liveKey = currentSearchPaginationKey()
                _ytSearchContinuation.update { cur ->
                    if (nextPage == null) {
                        cur.copy(isLoadingMore = false)
                    } else {
                        HomeDiscoveryEngine.applyContinuationResult(
                            state = cur,
                            expectedKey = expectedKey,
                            usedToken = token,
                            currentLiveKey = liveKey,
                            nextPage = nextPage,
                        )
                    }
                }
            } catch (e: CancellationException) {
                _ytSearchContinuation.update { it.copy(isLoadingMore = false) }
                throw e
            }
        }
    }

    fun recordSearchQuery(query: String) {
        if (query.trim().length < 2) return
        viewModelScope.launch {
            preferencesRepository.addSearchHistoryQuery(query)
        }
    }

    fun removeSearchHistoryItem(query: String) {
        viewModelScope.launch {
            preferencesRepository.removeSearchHistoryQuery(query)
        }
    }

    fun clearSearchHistory() {
        viewModelScope.launch {
            preferencesRepository.clearSearchHistory()
        }
    }

    fun clearYtActionError() {
        _ytActionError.value = null
    }

    fun playYtTracks(
        tracks: List<Track>,
        startIndex: Int,
        sourceLabel: String = "YOUTUBE MUSIC",
    ) {
        if (tracks.isEmpty()) return
        playbackManager.playTracks(tracks, startIndex.coerceIn(0, tracks.lastIndex), sourceLabel)
    }

    /**
     * Starts immediate playback from [tracks] and replaces remaining queue items
     * in the background with a `/next` YTM radio mix for the tapped track.
     */
    fun playYtWithRadio(
        tracks: List<Track>,
        startIndex: Int,
        initialSourceLabel: String = "PENCARIAN YT",
    ) {
        if (tracks.isEmpty()) return
        val safeIndex = startIndex.coerceIn(0, tracks.lastIndex)
        val seedTrack = tracks[safeIndex]
        playbackManager.playTracks(tracks, safeIndex, initialSourceLabel)
        if (!seedTrack.isYouTubeMusic) return

        val videoId = seedTrack.uri
            .substringAfter("astral://ytmusic/track/", missingDelimiterValue = "")
            .ifBlank { seedTrack.id.removePrefix("ytm:") }
            .takeIf { it.isNotBlank() }
            ?: return

        ytRadioJob?.cancel()
        ytRadioJob = viewModelScope.launch {
            val related = ytMusicRepository.fetchRadioQueue(videoId)
                .getOrNull()
                ?.filterNot { it.id == seedTrack.id }
                ?.take(YtMusicRepository.RADIO_MAX_TRACKS)
                .orEmpty()
            if (related.isEmpty()) return@launch
            playbackManager.replaceUpcomingWithRadio(
                expectedTrackId = seedTrack.id,
                radioTracks = related,
                sourceLabel = "Radio: ${seedTrack.title}",
            )
        }
    }

    fun playHomeDiscoveryTrack(
        tracks: List<Track>,
        startIndex: Int,
        sectionLabel: String,
    ) {
        if (tracks.isEmpty()) return
        val safeIndex = startIndex.coerceIn(0, tracks.lastIndex)
        if (tracks[safeIndex].isYouTubeMusic) {
            playYtWithRadio(tracks, safeIndex, sectionLabel)
        } else {
            playbackManager.playTracks(tracks, safeIndex, sectionLabel)
        }
    }

    /**
     * Refreshes Home discovery sequentially (Trending first, then 1 Quick Picks radio seed)
     * to avoid heavy startup network bursts while wiring pull-to-refresh cleanly.
     */
    fun refreshHomeDiscovery(forceRefresh: Boolean = true) {
        if (forceRefresh && controls.value.hasAudioPermission) {
            rescanLibrary()
        }
        homeDiscoveryJob?.cancel()
        homeDiscoveryJob = viewModelScope.launch {
            if (forceRefresh) {
                _isHomeRefreshing.value = true
            }
            try {
                val ytEnabled = uiPreferencesFlow.first().ytMusicEnabled
                if (!ytEnabled) {
                    _quickPicksRelatedTracks.value = emptyList()
                    return@launch
                }
                ytMusicRepository.loadHomeAndCharts(forceRefresh = forceRefresh)
                val cachedOnline = onlineSourceRepository.youtubeCachedTracks.first()
                val timestamps = mergedPlayTimestampsFlow.first()
                val recentOnlineSeed = cachedOnline
                    .filter { (timestamps[it.id] ?: 0L) > 0L }
                    .maxByOrNull { timestamps[it.id] ?: 0L }
                val trendingFallbackSeed = HomeDiscoveryEngine.extractTrendingTracks(
                    chartsShelves = ytHomeFeed.value.chartsShelves,
                    homeShelves = ytHomeFeed.value.shelves,
                    favoriteIds = emptySet(),
                    maxItems = 1,
                ).firstOrNull()
                val seedTrack = recentOnlineSeed ?: trendingFallbackSeed
                val seedVideoId = seedTrack?.uri
                    ?.substringAfter("astral://ytmusic/track/", missingDelimiterValue = "")
                    ?.ifBlank { seedTrack.id.removePrefix("ytm:") }
                    ?.takeIf { it.isNotBlank() }
                if (seedVideoId != null) {
                    val related = ytMusicRepository.fetchRadioQueue(
                        videoId = seedVideoId,
                        forceRefresh = forceRefresh,
                    ).getOrNull()
                        ?.filterNot { it.id == seedTrack.id }
                        ?.take(HomeDiscoveryEngine.DEFAULT_DISCOVERY_LIMIT)
                        .orEmpty()
                    if (related.isNotEmpty()) {
                        _quickPicksRelatedTracks.value = related
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } finally {
                _isHomeRefreshing.value = false
            }
        }
    }

    fun startYtRadio(
        videoId: String?,
        playlistId: String? = null,
        sourceLabel: String = "RADIO YOUTUBE MUSIC",
        fallbackTrack: Track? = null,
    ) {
        val cleanVideoId = videoId?.takeIf { it.isNotBlank() }
        val cleanPlaylistId = playlistId?.takeIf { it.isNotBlank() }
        if (cleanVideoId == null && cleanPlaylistId == null) {
            if (fallbackTrack != null) {
                playbackManager.playTracks(listOf(fallbackTrack), 0, sourceLabel)
            }
            return
        }
        ytRadioJob?.cancel()
        ytRadioJob = viewModelScope.launch {
            _isStartingRadio.value = true
            _ytActionError.value = null
            try {
                val result = ytMusicRepository.fetchRadioQueue(cleanVideoId, cleanPlaylistId)
                result.fold(
                    onSuccess = { radioTracks ->
                        val seedTrack = fallbackTrack ?: radioTracks.firstOrNull()
                        val autoplayTracks = if (seedTrack != null) {
                            radioTracks.filterNot { it.id == seedTrack.id }
                        } else {
                            emptyList()
                        }
                        if (seedTrack != null) {
                            playbackManager.playTracks(
                                tracks = listOf(seedTrack),
                                startIndex = 0,
                                sourceLabel = sourceLabel,
                                autoplayTracks = autoplayTracks,
                            )
                        } else {
                            _ytActionError.value = "Antrean radio tidak tersedia"
                        }
                    },
                    onFailure = { error ->
                        if (fallbackTrack != null) {
                            playbackManager.playTracks(listOf(fallbackTrack), 0, sourceLabel)
                        } else {
                            _ytActionError.value = error.message ?: "Gagal memulai radio YouTube Music"
                        }
                    },
                )
            } catch (e: CancellationException) {
                throw e
            } finally {
                _isStartingRadio.value = false
            }
        }
    }

    fun ensureYtBrowseLoaded(browseId: String, forceRefresh: Boolean = false) {
        val cleanId = browseId.trim()
        if (cleanId.isEmpty()) return
        val existing = _ytBrowseDetails.value[cleanId]
        if (!forceRefresh && (existing?.detail != null || existing?.isLoading == true)) return

        viewModelScope.launch {
            _ytBrowseDetails.update { map ->
                val prev = map[cleanId]
                val updated = map + (cleanId to YtBrowseDetailUiState(
                    browseId = cleanId,
                    isLoading = true,
                    isLoadingMore = false,
                    detail = prev?.detail,
                    errorMessage = null,
                ))
                if (updated.size > 10) updated.toList().takeLast(10).toMap() else updated
            }
            val result = ytMusicRepository.fetchBrowseDetail(cleanId)
            result.fold(
                onSuccess = { detail ->
                    _ytBrowseDetails.update { map ->
                        map + (cleanId to YtBrowseDetailUiState(
                            browseId = cleanId,
                            isLoading = false,
                            isLoadingMore = false,
                            detail = detail,
                            errorMessage = null,
                        ))
                    }
                },
                onFailure = { error ->
                    _ytBrowseDetails.update { map ->
                        val prev = map[cleanId]
                        map + (cleanId to YtBrowseDetailUiState(
                            browseId = cleanId,
                            isLoading = false,
                            isLoadingMore = false,
                            detail = prev?.detail,
                            errorMessage = error.message ?: "Gagal memuat halaman YouTube Music",
                        ))
                    }
                },
            )
        }
    }

    fun loadMoreYtBrowseTracks(browseId: String) {
        val cleanId = browseId.trim()
        val current = _ytBrowseDetails.value[cleanId] ?: return
        val detail = current.detail ?: return
        if (current.isLoading || current.isLoadingMore || detail.continuationToken.isNullOrBlank()) return

        viewModelScope.launch {
            _ytBrowseDetails.update { map ->
                val latest = map[cleanId] ?: return@update map
                map + (cleanId to latest.copy(isLoadingMore = true, errorMessage = null))
            }
            val result = ytMusicRepository.fetchBrowseContinuation(detail)
            result.fold(
                onSuccess = { (moreTracks, nextToken) ->
                    _ytBrowseDetails.update { map ->
                        val latest = map[cleanId] ?: return@update map
                        val latestDetail = latest.detail ?: return@update map
                        val combined = (latestDetail.tracks + moreTracks).distinctBy { it.id }
                        map + (cleanId to latest.copy(
                            isLoadingMore = false,
                            detail = latestDetail.copy(
                                tracks = combined,
                                continuationToken = nextToken,
                            ),
                        ))
                    }
                },
                onFailure = { error ->
                    _ytBrowseDetails.update { map ->
                        val latest = map[cleanId] ?: return@update map
                        map + (cleanId to latest.copy(
                            isLoadingMore = false,
                            errorMessage = error.message ?: "Gagal memuat lagu tambahan",
                        ))
                    }
                },
            )
        }
    }

    fun setYtMusicEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setYtMusicEnabled(enabled)
            if (!enabled) {
                ytMusicRepository.clearStreamCache()
            }
        }
    }

    fun setYtAudioQualityWifi(quality: StreamAudioQuality) {
        viewModelScope.launch {
            preferencesRepository.setYtAudioQualityWifi(quality)
            ytMusicRepository.clearStreamCache()
        }
    }

    fun setYtAudioQualityCellular(quality: StreamAudioQuality) {
        viewModelScope.launch {
            preferencesRepository.setYtAudioQualityCellular(quality)
            ytMusicRepository.clearStreamCache()
        }
    }

    fun setUsbDacBitPerfectEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setUsbDacBitPerfectEnabled(enabled)
        }
    }

    fun requestUsbDacPermission(): Boolean {
        usbAudioDeviceMonitor.start()
        return usbAudioDeviceMonitor.requestUsbPermission()
    }

    fun refreshAudioOutputState() {
        usbAudioDeviceMonitor.start()
        bluetoothAudioMonitor.start()
        viewModelScope.launch {
            val (usbDevice, route) = withContext(Dispatchers.IO) {
                usbAudioDeviceMonitor.refreshState()
                usbAudioDeviceMonitor.connectedDevice.value to bluetoothAudioMonitor.refreshState()
            }
            val bitPerfectPref = uiState.value.preferences.usbDacBitPerfectEnabled
            usbDacStatusMutableFlow.update { cur ->
                if (cur.isBitPerfectActive) {
                    cur.copy(enabled = bitPerfectPref, activeDevice = usbDevice ?: cur.activeDevice)
                } else {
                    val msg = when {
                        usbDevice?.needsUsbPermission == true ->
                            "Izin USB diperlukan untuk ${usbDevice.productName}"
                        usbDevice != null && bitPerfectPref ->
                            "${usbDevice.productName} siap untuk rute Bit-Perfect"
                        usbDevice != null ->
                            "${usbDevice.productName} terhubung (Mixer standar)"
                        else -> "USB DAC tidak terhubung"
                    }
                    cur.copy(
                        enabled = bitPerfectPref,
                        activeDevice = usbDevice,
                        mode = if (usbDevice == null) UsbDacTransportMode.NORMAL_MIXER else cur.mode,
                        statusMessage = msg,
                    )
                }
            }
            audioPipelineStatusMutableFlow.update { cur ->
                cur.copy(
                    outputDeviceName = route.deviceName,
                    outputRouteType = route.routeType,
                    outputTransportLabel = route.transportLabel,
                    supportedDeviceRates = route.supportedRates,
                    supportedDeviceEncodings = route.supportedEncodings,
                    bluetoothStatus = route.bluetoothStatus,
                )
            }
        }
    }

    fun checkForUpdates() {
        viewModelScope.launch {
            appUpdater.checkForUpdates(force = true)
        }
    }

    fun downloadUpdateApk() {
        viewModelScope.launch {
            appUpdater.downloadReleaseApk()
        }
    }

    fun buildUpdateInstallLaunch(context: Context): ApkInstallLaunchResult {
        return appUpdater.buildInstallLaunch(context)
    }

    fun onInstallPermissionReturned() {
        appUpdater.onInstallPermissionReturned()
    }

    fun ignoreUpdateVersion(version: String) {
        viewModelScope.launch {
            preferencesRepository.setIgnoredUpdateVersion(version)
        }
    }

    fun clearIgnoredUpdateVersion() {
        viewModelScope.launch {
            preferencesRepository.setIgnoredUpdateVersion(null)
        }
    }

    fun setOnlineLyricsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setOnlineLyricsEnabled(enabled)
        }
    }

    fun setSaveSearchHistory(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setSaveSearchHistory(enabled)
        }
    }

    fun setFullScreenArtworkBackdrop(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setFullScreenArtworkBackdrop(enabled)
        }
    }

    fun setFontScale(fontScale: AstralFontScale) {
        viewModelScope.launch {
            preferencesRepository.setFontScale(fontScale)
        }
    }

    fun setCustomPlayerBackdropUri(uri: Uri?) {
        viewModelScope.launch {
            preferencesRepository.setCustomPlayerBackdropUri(uri)
        }
    }

    fun setCustomAppWallpaperUri(uri: Uri?) {
        viewModelScope.launch {
            preferencesRepository.setCustomAppWallpaperUri(uri)
        }
    }

    fun setAudioBoostPercent(percent: Int) {
        viewModelScope.launch {
            preferencesRepository.setAudioBoostPercent(percent)
        }
    }

    fun setReplayGainEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setReplayGainEnabled(enabled)
        }
    }

    fun setReplayGainMode(mode: ReplayGainMode) {
        viewModelScope.launch {
            preferencesRepository.setReplayGainMode(mode)
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        viewModelScope.launch {
            preferencesRepository.setPlaybackSpeed(speed)
        }
    }

    fun setPreservePitch(preserve: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setPreservePitch(preserve)
        }
    }

    fun setSkipSilenceEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setSkipSilenceEnabled(enabled)
        }
    }

    fun saveCustomEqPreset(name: String, config: EqConfig) {
        val cleanName = name.trim()
        if (cleanName.isEmpty()) return
        val id = "custom_${cleanName.lowercase().replace(Regex("[^a-z0-9]+"), "_")}_${System.currentTimeMillis()}"
        val preset = EqPreset(
            id = id,
            name = cleanName,
            bandGainsDb = config.bandGainsDb,
            preampDb = config.preampDb,
        )
        viewModelScope.launch {
            preferencesRepository.saveCustomEqPreset(preset)
            selectEqPreset(preset)
        }
    }

    fun importAutoEqPreset(
        context: Context,
        sourceUri: Uri,
        fallbackName: String = "AutoEQ Preset",
        onResult: (Result<String>) -> Unit = {},
    ) {
        viewModelScope.launch {
            val parsed = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    val raw = context.applicationContext.contentResolver.openInputStream(sourceUri)?.use { input ->
                        val maxBytes = 512 * 1024
                        val buf = ByteArray(4096)
                        val out = java.io.ByteArrayOutputStream()
                        var total = 0
                        while (total < maxBytes) {
                            val read = input.read(buf, 0, minOf(buf.size, maxBytes - total))
                            if (read <= 0) break
                            out.write(buf, 0, read)
                            total += read
                        }
                        out.toByteArray().toString(Charsets.UTF_8)
                    } ?: throw java.io.IOException("Gagal membuka berkas AutoEQ")
                    com.fahriadison.astral.core.audio.AutoEqParser.parse(raw, fallbackName).getOrThrow()
                }
            }
            parsed.onSuccess { imported ->
                val id = "autoeq_${imported.presetName.lowercase().replace(Regex("[^a-z0-9]+"), "_")}_${System.currentTimeMillis()}"
                val preset = EqPreset(
                    id = id,
                    name = imported.presetName,
                    bandGainsDb = imported.config.bandGainsDb,
                    preampDb = imported.config.preampDb,
                )
                preferencesRepository.saveCustomEqPreset(preset)
                equalizerController.commitConfig(
                    eqConfig.value.copy(
                        enabled = true,
                        presetId = preset.id,
                        bandGainsDb = preset.bandGainsDb,
                        preampDb = preset.preampDb,
                    ),
                )
                onResult(Result.success("AutoEQ '${imported.presetName}' (${imported.sourceFormat}) diimpor & aktif."))
            }.onFailure { err ->
                onResult(Result.failure(err))
            }
        }
    }

    fun deleteCustomEqPreset(presetId: String) {
        viewModelScope.launch {
            preferencesRepository.deleteCustomEqPreset(presetId)
        }
    }

    fun exportPlaylistM3u8(
        context: Context,
        playlistName: String,
        tracks: List<Track>,
        targetUri: Uri,
    ) {
        viewModelScope.launch {
            val result = libraryRepository.exportPlaylistM3u8(
                resolver = context.applicationContext.contentResolver,
                targetUri = targetUri,
                playlistName = playlistName,
                tracks = tracks,
            )
            _dataTransferNotice.value = result.fold(
                onSuccess = { count -> "Playlist '$playlistName' ($count lagu) diekspor ke .m3u8." },
                onFailure = { err -> "Gagal ekspor playlist: ${err.message ?: "kesalahan I/O"}" },
            )
        }
    }

    fun importPlaylistM3u8(
        context: Context,
        sourceUri: Uri,
        fallbackName: String = "Imported Playlist",
    ) {
        viewModelScope.launch {
            val result = libraryRepository.importPlaylistM3u8(
                resolver = context.applicationContext.contentResolver,
                sourceUri = sourceUri,
                fallbackName = fallbackName,
            )
            _dataTransferNotice.value = result.fold(
                onSuccess = { summary ->
                    if (summary.unmatchedCount > 0) {
                        "Playlist '${summary.playlistName}' diimpor (${summary.matchedCount} lagu cocok, ${summary.unmatchedCount} tidak ditemukan)."
                    } else {
                        "Playlist '${summary.playlistName}' diimpor (${summary.matchedCount} lagu)."
                    }
                },
                onFailure = { err -> "Gagal impor playlist: ${err.message ?: "format tidak didukung"}" },
            )
        }
    }

    fun exportBackupJson(context: Context, targetUri: Uri) {
        viewModelScope.launch {
            val result = libraryRepository.exportBackupJson(
                resolver = context.applicationContext.contentResolver,
                targetUri = targetUri,
            )
            _dataTransferNotice.value = result.fold(
                onSuccess = { s ->
                    "Backup diekspor: ${s.playlistsRestored} playlist, ${s.favoritesRestored} favorit, ${s.customPresetsRestored} preset EQ kustom."
                },
                onFailure = { err -> "Gagal ekspor backup: ${err.message ?: "kesalahan I/O"}" },
            )
        }
    }

    fun restoreBackupJson(context: Context, sourceUri: Uri) {
        viewModelScope.launch {
            val result = libraryRepository.restoreBackupJson(
                resolver = context.applicationContext.contentResolver,
                sourceUri = sourceUri,
            )
            _dataTransferNotice.value = result.fold(
                onSuccess = { s ->
                    "Dipulihkan: ${s.playlistsRestored} playlist, ${s.favoritesRestored} favorit, ${s.customPresetsRestored} preset EQ kustom."
                },
                onFailure = { err -> "Gagal memulihkan backup: ${err.message ?: "format tidak dikenali"}" },
            )
        }
    }

    fun clearDataTransferNotice() {
        _dataTransferNotice.value = null
    }

    fun flushPlaybackSession() {
        playbackManager.flushSessionPosition()
    }

    private fun filterAndSortTracks(
        tracks: List<Track>,
        query: String,
        sortOrder: TrackSortOrder,
    ): List<Track> = LibraryGrouping.filterAndSortTracks(
        tracks = tracks,
        query = query,
        sortOrder = sortOrder,
    )
}

class AstralViewModelFactory(
    private val container: AppContainer,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(AstralViewModel::class.java)) {
            return AstralViewModel(
                libraryRepository = container.libraryRepository,
                preferencesRepository = container.preferencesRepository,
                playbackManager = container.playbackManager,
                equalizerController = container.equalizerController,
                audioTagEditor = container.audioTagEditor,
                onlineSourceRepository = container.onlineSourceRepository,
                ytMusicRepository = container.ytMusicRepository,
                usbAudioDeviceMonitor = container.usbAudioDeviceMonitor,
                bluetoothAudioMonitor = container.bluetoothAudioMonitor,
                usbDacStatusMutableFlow = container.usbDacStatus,
                audioPipelineStatusMutableFlow = container.audioPipelineStatus,
                appUpdater = container.appUpdater,
            ) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
    }
}

/**
 * Merges cached [Track.durationMs] values into tracks still missing duration metadata (`<= 0L`),
 * preserving original order and all other search-time fields without network calls.
 */
internal fun mergeMissingTrackDurations(
    tracks: List<Track>,
    cachedById: Map<String, Track>,
): List<Track> {
    if (tracks.isEmpty() || cachedById.isEmpty()) return tracks
    var changed = false
    val merged = tracks.map { track ->
        if (track.durationMs > 0L) {
            track
        } else {
            val cachedDurationMs = cachedById[track.id]?.durationMs ?: 0L
            if (cachedDurationMs > 0L) {
                changed = true
                track.copy(durationMs = cachedDurationMs)
            } else {
                track
            }
        }
    }
    return if (changed) merged else tracks
}
