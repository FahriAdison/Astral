package com.fahriadison.astral.navigation

import android.util.Base64
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import com.fahriadison.astral.core.updater.AppUpdateStatus
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fahriadison.astral.core.designsystem.ArtworkMeshBackdrop
import com.fahriadison.astral.core.designsystem.AstralBottomNav
import com.fahriadison.astral.core.designsystem.AstralColors
import com.fahriadison.astral.core.designsystem.AstralGlassSurface
import com.fahriadison.astral.core.designsystem.AstralGlassTier
import com.fahriadison.astral.core.designsystem.AstralGlassTokens
import com.fahriadison.astral.core.designsystem.AstralNavDestination
import com.fahriadison.astral.core.designsystem.BackdropScrimProfile
import com.fahriadison.astral.core.designsystem.LocalAstralBottomBarPadding
import com.fahriadison.astral.core.designsystem.LocalAstralVisualStyle
import com.fahriadison.astral.core.designsystem.rememberLiquidGlassCapabilities
import com.fahriadison.astral.core.model.AstralVisualStyle
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import com.fahriadison.astral.core.model.LibrarySourceMode
import com.fahriadison.astral.core.model.LibraryTab
import com.fahriadison.astral.core.model.PlaybackState
import com.fahriadison.astral.feature.folders.FoldersScreen
import com.fahriadison.astral.feature.home.HomeScreen
import com.fahriadison.astral.feature.library.AlbumDetailScreen
import com.fahriadison.astral.feature.library.ArtistDetailScreen
import com.fahriadison.astral.feature.library.AstralUiState
import com.fahriadison.astral.feature.library.AstralViewModel
import com.fahriadison.astral.feature.library.AstralYtActions
import com.fahriadison.astral.feature.library.LibraryScreen
import com.fahriadison.astral.feature.library.LocalAstralEditTags
import com.fahriadison.astral.feature.library.LocalAstralYtActions
import com.fahriadison.astral.feature.library.YtBrowseDetailScreen
import com.fahriadison.astral.feature.player.EqualizerSheet
import com.fahriadison.astral.feature.player.MiniPlayerBar
import com.fahriadison.astral.feature.player.NowPlayingSheet
import com.fahriadison.astral.feature.player.QueueSheet
import com.fahriadison.astral.feature.player.SleepTimerSheet
import com.fahriadison.astral.feature.player.TagEditorSheet
import com.fahriadison.astral.feature.search.SearchScreen
import com.fahriadison.astral.feature.settings.SettingsScreen

object AstralRoutes {
    const val HOME = "home"
    const val LIBRARY = "library"
    const val FOLDERS = "folders"
    const val SEARCH = "search"
    const val SETTINGS = "settings"
    const val ALBUM_DETAIL = "album_detail/{albumId}"
    const val ARTIST_DETAIL = "artist_detail/{artistName}"
    const val YT_BROWSE = "yt_browse/{browseId}"

    fun albumDetail(albumId: String): String = "album_detail/${encodeArg(albumId)}"
    fun artistDetail(artistName: String): String = "artist_detail/${encodeArg(artistName)}"
    fun ytBrowse(browseId: String): String = "yt_browse/${encodeArg(browseId)}"

    private fun encodeArg(raw: String): String {
        return Base64.encodeToString(
            raw.toByteArray(Charsets.UTF_8),
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING,
        )
    }

    fun decodeArg(encoded: String): String {
        if (encoded.isEmpty()) return ""
        return runCatching {
            String(
                Base64.decode(encoded, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING),
                Charsets.UTF_8,
            )
        }.getOrDefault("")
    }
}

private val PrimaryDestinations = listOf(
    AstralNavDestination(
        route = AstralRoutes.HOME,
        label = "Home",
        icon = Icons.Rounded.Home,
    ),
    AstralNavDestination(
        route = AstralRoutes.LIBRARY,
        label = "Library",
        icon = Icons.Rounded.LibraryMusic,
    ),
    AstralNavDestination(
        route = AstralRoutes.FOLDERS,
        label = "Folders",
        icon = Icons.Rounded.Folder,
    ),
    AstralNavDestination(
        route = AstralRoutes.SEARCH,
        label = "Search",
        icon = Icons.Rounded.Search,
    ),
)

@Composable
fun AstralAppShell(
    uiState: AstralUiState,
    playbackState: PlaybackState,
    viewModel: AstralViewModel,
    onRequestPermission: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    var showNowPlaying by rememberSaveable { mutableStateOf(false) }
    var showQueue by rememberSaveable { mutableStateOf(false) }
    var showEqualizer by rememberSaveable { mutableStateOf(false) }
    var showSleepTimer by rememberSaveable { mutableStateOf(false) }
    var openFavoritesSignal by rememberSaveable { mutableIntStateOf(0) }

    val lyricsResult by viewModel.lyricsResult.collectAsStateWithLifecycle()
    val sleepTimerState by viewModel.sleepTimerState.collectAsStateWithLifecycle()
    val eqConfig by viewModel.eqConfig.collectAsStateWithLifecycle()
    val eqStatus by viewModel.eqStatus.collectAsStateWithLifecycle()
    val usbDacStatus by viewModel.usbDacStatus.collectAsStateWithLifecycle()
    val audioPipelineStatus by viewModel.audioPipelineStatus.collectAsStateWithLifecycle()
    val totalListenedMinutes by viewModel.totalListenedMinutes.collectAsStateWithLifecycle()
    val tagEditorState by viewModel.tagEditorState.collectAsStateWithLifecycle()

    LaunchedEffect(playbackState.currentTrack == null) {
        if (playbackState.currentTrack == null) {
            showNowPlaying = false
        }
    }

    fun navigateToTab(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    fun openAlbumDetail(albumId: String) {
        if (albumId.isNotBlank()) {
            navController.navigate(AstralRoutes.albumDetail(albumId))
        }
    }

    fun openArtistDetail(artistName: String) {
        if (artistName.isNotBlank()) {
            navController.navigate(AstralRoutes.artistDetail(artistName))
        }
    }

    val containerColor = if (uiState.preferences.usePureBlack) {
        AstralColors.PureBlack
    } else {
        AstralColors.Void
    }

    val visualStyle = LocalAstralVisualStyle.current
    val glassCaps = rememberLiquidGlassCapabilities()
    val isLiquid = visualStyle == AstralVisualStyle.LIQUID_GLASS
    val hazeState = if (isLiquid && glassCaps.blurSupported) remember { HazeState() } else null
    val layoutDirection = LocalLayoutDirection.current

    fun openYtBrowse(browseId: String) {
        if (browseId.isNotBlank()) {
            navController.navigate(AstralRoutes.ytBrowse(browseId))
        }
    }

    val activeTrackId = playbackState.currentTrack?.id
    val isSettingsRoute = currentRoute == AstralRoutes.SETTINGS
    val selectedNavRoute = when {
        currentRoute?.startsWith("album_detail/") == true -> AstralRoutes.LIBRARY
        currentRoute?.startsWith("artist_detail/") == true -> AstralRoutes.LIBRARY
        currentRoute?.startsWith("yt_browse/") == true -> AstralRoutes.LIBRARY
        else -> currentRoute
    }

    val customWallpaperUri = uiState.preferences.customAppWallpaperUri?.takeIf { it.isNotBlank() }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(containerColor),
    ) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = if (customWallpaperUri != null) Color.Transparent else containerColor,
            contentWindowInsets = ScaffoldDefaults.contentWindowInsets.union(
                WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal),
            ),
        bottomBar = {
            if (!isSettingsRoute) {
                if (isLiquid) {
                    val dockShape = RoundedCornerShape(
                        topStart = AstralGlassTokens.DockCorner,
                        topEnd = AstralGlassTokens.DockCorner,
                    )
                    AstralGlassSurface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = dockShape,
                        tier = AstralGlassTier.DockBar,
                        hazeState = hazeState,
                        borderWidth = 1.dp,
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            MiniPlayerBar(
                                playbackState = playbackState,
                                onOpenNowPlaying = { showNowPlaying = true },
                                onTogglePlayPause = { viewModel.togglePlayPause() },
                                onSkipNext = { viewModel.skipToNext() },
                                onSkipPrevious = { viewModel.skipToPrevious() },
                                containerColor = Color.Transparent,
                                showTopDivider = false,
                                showBottomDivider = playbackState.currentTrack != null,
                            )
                            AstralBottomNav(
                                destinations = PrimaryDestinations,
                                currentRoute = selectedNavRoute,
                                onNavigate = { destination -> navigateToTab(destination.route) },
                                containerColor = Color.Transparent,
                                showTopDivider = false,
                            )
                        }
                    }
                } else {
                    Column {
                        MiniPlayerBar(
                            playbackState = playbackState,
                            onOpenNowPlaying = { showNowPlaying = true },
                            onTogglePlayPause = { viewModel.togglePlayPause() },
                            onSkipNext = { viewModel.skipToNext() },
                            onSkipPrevious = { viewModel.skipToPrevious() },
                        )
                        AstralBottomNav(
                            destinations = PrimaryDestinations,
                            currentRoute = selectedNavRoute,
                            onNavigate = { destination -> navigateToTab(destination.route) },
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        val bottomOverlayPadding = if (!isSettingsRoute && isLiquid) {
            innerPadding.calculateBottomPadding()
        } else {
            0.dp
        }
        val navHostBottomPadding = if (!isSettingsRoute && isLiquid) {
            0.dp
        } else {
            innerPadding.calculateBottomPadding()
        }

        CompositionLocalProvider(
            LocalAstralBottomBarPadding provides bottomOverlayPadding,
            LocalAstralEditTags provides { track -> viewModel.openTagEditor(track) },
            LocalAstralYtActions provides AstralYtActions(
                onOpenBrowse = ::openYtBrowse,
                onStartRadio = { track ->
                    val videoId = track.uri.substringAfter(
                        "astral://ytmusic/track/",
                        missingDelimiterValue = "",
                    ).takeIf { it.isNotBlank() }
                    viewModel.startYtRadio(
                        videoId = videoId,
                        sourceLabel = "RADIO ${track.title.uppercase()}",
                        fallbackTrack = track,
                    )
                },
            ),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (hazeState != null) Modifier.hazeSource(state = hazeState) else Modifier),
            ) {
                if (customWallpaperUri != null) {
                    ArtworkMeshBackdrop(
                        artworkUri = customWallpaperUri,
                        canvasColor = containerColor,
                        fullScreenArtworkBackdrop = true,
                        scrimProfile = BackdropScrimProfile.APP_WALLPAPER,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                NavHost(
                    navController = navController,
                    startDestination = AstralRoutes.HOME,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(
                            start = innerPadding.calculateStartPadding(layoutDirection),
                            top = innerPadding.calculateTopPadding(),
                            end = innerPadding.calculateEndPadding(layoutDirection),
                            bottom = navHostBottomPadding,
                        ),
                ) {
            composable(AstralRoutes.HOME) {
                HomeScreen(
                    uiState = uiState,
                    playbackState = playbackState,
                    viewModel = viewModel,
                    onRequestPermission = onRequestPermission,
                    onOpenAppSettings = onOpenAppSettings,
                    onOpenSettingsScreen = { navController.navigate(AstralRoutes.SETTINGS) },
                    onOpenNowPlaying = { showNowPlaying = true },
                    onOpenFavorites = {
                        viewModel.selectLibraryTab(LibraryTab.PLAYLISTS)
                        openFavoritesSignal++
                        navigateToTab(AstralRoutes.LIBRARY)
                    },
                    onOpenAlbum = ::openAlbumDetail,
                    totalListenedMinutes = totalListenedMinutes,
                    onOpenYouTubeMusic = {
                        viewModel.selectLibrarySourceMode(LibrarySourceMode.ONLINE)
                        navigateToTab(AstralRoutes.LIBRARY)
                    },
                )
            }
            composable(AstralRoutes.LIBRARY) {
                LibraryScreen(
                    uiState = uiState,
                    viewModel = viewModel,
                    onRequestPermission = onRequestPermission,
                    onOpenAppSettings = onOpenAppSettings,
                    onOpenSettingsTab = { navController.navigate(AstralRoutes.SETTINGS) },
                    onOpenAlbum = ::openAlbumDetail,
                    onOpenArtist = ::openArtistDetail,
                    activeTrackId = activeTrackId,
                    openFavoritesSignal = openFavoritesSignal,
                    onFavoritesSignalConsumed = { openFavoritesSignal = 0 },
                    onOpenYtBrowse = ::openYtBrowse,
                )
            }
            composable(AstralRoutes.FOLDERS) {
                FoldersScreen(
                    uiState = uiState,
                    viewModel = viewModel,
                    onRequestPermission = onRequestPermission,
                    onOpenAppSettings = onOpenAppSettings,
                    onOpenSettingsTab = { navController.navigate(AstralRoutes.SETTINGS) },
                    activeTrackId = activeTrackId,
                )
            }
            composable(AstralRoutes.SEARCH) {
                SearchScreen(
                    uiState = uiState,
                    viewModel = viewModel,
                    activeTrackId = activeTrackId,
                    onRequestPermission = onRequestPermission,
                    onOpenAppSettings = onOpenAppSettings,
                    onOpenAlbum = ::openAlbumDetail,
                    onOpenArtist = ::openArtistDetail,
                    onOpenYtBrowse = ::openYtBrowse,
                )
            }
            composable(AstralRoutes.SETTINGS) {
                SettingsScreen(
                    uiState = uiState,
                    viewModel = viewModel,
                    onRequestPermission = onRequestPermission,
                    onOpenAppSettings = onOpenAppSettings,
                    onRequestNotificationPermission = onRequestNotificationPermission,
                    onBack = { navController.popBackStack() },
                    eqConfig = eqConfig,
                    onOpenEqualizer = { showEqualizer = true },
                )
            }
            composable(
                route = AstralRoutes.ALBUM_DETAIL,
                arguments = listOf(navArgument("albumId") { type = NavType.StringType }),
            ) { entry ->
                val rawId = entry.arguments?.getString("albumId").orEmpty()
                val albumId = AstralRoutes.decodeArg(rawId)
                val album = uiState.albums.find { it.albumId == albumId }
                AlbumDetailScreen(
                    album = album,
                    uiState = uiState,
                    activeTrackId = activeTrackId,
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() },
                )
            }
            composable(
                route = AstralRoutes.ARTIST_DETAIL,
                arguments = listOf(navArgument("artistName") { type = NavType.StringType }),
            ) { entry ->
                val rawName = entry.arguments?.getString("artistName").orEmpty()
                val artistName = AstralRoutes.decodeArg(rawName)
                val artist = uiState.artists.find { it.name.equals(artistName, ignoreCase = true) }
                ArtistDetailScreen(
                    artist = artist,
                    uiState = uiState,
                    activeTrackId = activeTrackId,
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() },
                    onOpenAlbum = ::openAlbumDetail,
                )
            }
            composable(
                route = AstralRoutes.YT_BROWSE,
                arguments = listOf(navArgument("browseId") { type = NavType.StringType }),
            ) { entry ->
                val rawId = entry.arguments?.getString("browseId").orEmpty()
                val browseId = AstralRoutes.decodeArg(rawId)
                YtBrowseDetailScreen(
                    browseId = browseId,
                    uiState = uiState,
                    playbackState = playbackState,
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() },
                    onOpenBrowse = ::openYtBrowse,
                )
            }
        }
            }
        }
        }

        if (playbackState.currentTrack != null) {
            NowPlayingSheet(
                visible = showNowPlaying,
                playbackState = playbackState,
                lyricsResult = lyricsResult,
                eqEnabled = eqConfig.enabled,
                sleepTimerState = sleepTimerState,
                usePureBlack = uiState.preferences.usePureBlack,
                fullScreenArtworkBackdrop = uiState.preferences.fullScreenArtworkBackdrop,
                customPlayerBackdropUri = uiState.preferences.customPlayerBackdropUri,
                onDismiss = { showNowPlaying = false },
                onTogglePlayPause = { viewModel.togglePlayPause() },
                onSkipNext = { viewModel.skipToNext() },
                onSkipPrevious = { viewModel.skipToPrevious() },
                onSeekToFraction = { fraction -> viewModel.seekToFraction(fraction) },
                onSeekToPosition = { positionMs -> viewModel.seekToPosition(positionMs) },
                onToggleShuffle = { viewModel.toggleShuffle() },
                onCycleRepeat = { viewModel.cycleRepeatMode() },
                onToggleFavorite = { track -> viewModel.toggleFavorite(track) },
                onOpenQueue = { showQueue = true },
                onOpenEqualizer = { showEqualizer = true },
                onOpenSleepTimer = { showSleepTimer = true },
                onEditTags = { track -> viewModel.openTagEditor(track) },
                onSetPlaybackSpeed = { speed -> viewModel.setPlaybackSpeed(speed) },
                onSetPreservePitch = { preserve -> viewModel.setPreservePitch(preserve) },
                usbDacStatus = usbDacStatus,
                audioPipelineStatus = audioPipelineStatus,
            )
        }

        if (showQueue) {
            QueueSheet(
                playbackState = playbackState,
                onDismiss = { showQueue = false },
                onSelectIndex = { index -> viewModel.playQueueItemAt(index) },
                onReorder = { from, to -> viewModel.reorderQueue(from, to) },
                onRemoveEntry = { entryId -> viewModel.removeFromQueueByEntryId(entryId) },
                onClearQueue = { viewModel.clearQueue() },
            )
        }

        val appUpdateState by viewModel.appUpdateState.collectAsStateWithLifecycle()
        var dismissedUpdateVersion by rememberSaveable { mutableStateOf<String?>(null) }
        val availableUpdate = (appUpdateState.release?.versionName)
            ?.takeIf { appUpdateState.status == AppUpdateStatus.UPDATE_AVAILABLE }
            ?.takeIf { it != uiState.preferences.ignoredUpdateVersion }
            ?.takeIf { it != dismissedUpdateVersion }
        if (availableUpdate != null) {
            val release = appUpdateState.release
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { dismissedUpdateVersion = availableUpdate },
                title = {
                    androidx.compose.material3.Text("Pembaruan tersedia: v$availableUpdate")
                },
                text = {
                    androidx.compose.material3.Text(
                        (release?.changelog ?: "").take(600).ifBlank {
                            "Versi baru tersedia di GitHub."
                        } + if ((release?.changelog ?: "").length > 600) "..." else "",
                    )
                },
                confirmButton = {
                    androidx.compose.material3.TextButton(onClick = { viewModel.downloadUpdateApk() }) {
                        androidx.compose.material3.Text("Unduh")
                    }
                },
                dismissButton = {
                    androidx.compose.material3.TextButton(onClick = {
                        viewModel.ignoreUpdateVersion(availableUpdate)
                        dismissedUpdateVersion = availableUpdate
                    }) {
                        androidx.compose.material3.Text("Nanti")
                    }
                },
            )
        }

        if (showEqualizer) {
            EqualizerSheet(
                eqConfig = eqConfig,
                status = eqStatus,
                customPresets = uiState.preferences.customEqPresets,
                onDismiss = { showEqualizer = false },
                onToggleEnabled = viewModel::setEqEnabled,
                onSelectPreset = viewModel::selectEqPreset,
                onSaveCustomPreset = viewModel::saveCustomEqPreset,
                onPreviewBand = viewModel::previewEqBand,
                onCommitBand = viewModel::commitEqBand,
                onPreviewPreamp = viewModel::previewEqPreamp,
                onCommitPreamp = viewModel::commitEqPreamp,
                onReset = viewModel::resetEqualizer,
            )
        }

        if (showSleepTimer) {
            SleepTimerSheet(
                sleepTimerState = sleepTimerState,
                onDismiss = { showSleepTimer = false },
                onSelectMinutes = viewModel::startSleepTimerMinutes,
                onSelectEndOfTrack = viewModel::startSleepTimerEndOfTrack,
                onCancelTimer = viewModel::cancelSleepTimer,
            )
        }

        TagEditorSheet(
            state = tagEditorState,
            onDismiss = viewModel::dismissTagEditor,
            onUpdateTags = viewModel::updateEditingTags,
            onSave = viewModel::saveEditedTags,
        )
    }
}
