package com.fahriadison.astral.navigation

import android.content.Intent
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextOverflow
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
import com.fahriadison.astral.core.designsystem.AstralShapeTokens
import com.fahriadison.astral.core.designsystem.AstralSpacing
import com.fahriadison.astral.core.designsystem.AstralTypography
import com.fahriadison.astral.core.designsystem.BackdropScrimProfile
import com.fahriadison.astral.core.designsystem.LocalAstralBottomBarPadding
import com.fahriadison.astral.core.designsystem.LocalAstralVisualStyle
import com.fahriadison.astral.core.designsystem.rememberLiquidGlassCapabilities
import com.fahriadison.astral.core.model.AstralVisualStyle
import com.fahriadison.astral.core.updater.AppUpdateStatus
import com.fahriadison.astral.core.updater.GitHubReleaseInfo
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import com.fahriadison.astral.core.model.LibrarySourceMode
import com.fahriadison.astral.core.model.LibraryTab
import com.fahriadison.astral.core.model.PlaybackState
import com.fahriadison.astral.feature.folders.FoldersScreen
import com.fahriadison.astral.feature.home.HistoryScreen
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
import com.fahriadison.astral.feature.player.ArtistNavTarget
import com.fahriadison.astral.feature.player.EqualizerSheet
import com.fahriadison.astral.feature.player.MiniPlayerBar
import com.fahriadison.astral.feature.player.NowPlayingSheet
import com.fahriadison.astral.feature.player.QueueSheet
import com.fahriadison.astral.feature.player.SleepTimerSheet
import com.fahriadison.astral.feature.player.TagEditorSheet
import com.fahriadison.astral.feature.player.resolveArtistNavTarget
import com.fahriadison.astral.feature.search.SearchScreen
import com.fahriadison.astral.feature.settings.SettingsScreen
import com.fahriadison.astral.feature.settings.launchApkInstallFlow
import com.fahriadison.astral.feature.settings.renderMarkdownLite
import java.util.Locale

object AstralRoutes {
    const val HOME = "home"
    const val HISTORY = "history"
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
    val appUpdateState by viewModel.appUpdateState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var dismissedUpdateVersion by rememberSaveable { mutableStateOf<String?>(null) }
    var reopenUpdateDialog by rememberSaveable { mutableStateOf(false) }
    var dialogInstallNote by rememberSaveable { mutableStateOf<String?>(null) }

    val unknownSourceLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) {
        viewModel.onInstallPermissionReturned()
    }

    val activeUpdateRelease = appUpdateState.release?.takeIf {
        isDialogEligibleUpdateStatus(appUpdateState.status)
    }
    val showUpdateDialog = shouldShowAutoUpdatePopup(
        status = appUpdateState.status,
        releaseVersion = activeUpdateRelease?.versionName,
        ignoredVersion = uiState.preferences.ignoredUpdateVersion,
        dismissedInSessionVersion = dismissedUpdateVersion,
        reopenRequested = reopenUpdateDialog,
    )
    val showPersistentUpdateBadge = shouldShowPersistentUpdateBadge(
        status = appUpdateState.status,
        releaseVersion = activeUpdateRelease?.versionName,
        ignoredVersion = uiState.preferences.ignoredUpdateVersion,
        dialogVisible = showUpdateDialog,
    )

    LaunchedEffect(playbackState.currentTrack == null) {
        if (playbackState.currentTrack == null) {
            showNowPlaying = false
        }
    }

    var libraryScrollToTopSignal by remember { mutableIntStateOf(0) }

    fun navigateToTab(route: String) {
        if (currentRoute == route) {
            if (route == AstralRoutes.LIBRARY) {
                libraryScrollToTopSignal++
            }
            return
        }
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
        currentRoute == AstralRoutes.HISTORY -> AstralRoutes.HOME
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
                                playbackPositionMsFlow = viewModel.playbackPositionMs,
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
                            playbackPositionMsFlow = viewModel.playbackPositionMs,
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
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(
                            start = innerPadding.calculateStartPadding(layoutDirection),
                            top = innerPadding.calculateTopPadding(),
                            end = innerPadding.calculateEndPadding(layoutDirection),
                            bottom = navHostBottomPadding,
                        ),
                ) {
                    if (showPersistentUpdateBadge && activeUpdateRelease != null) {
                        UpdateAvailableBadgeBar(
                            release = activeUpdateRelease,
                            status = appUpdateState.status,
                            downloadProgress = appUpdateState.downloadProgress,
                            onClick = {
                                dialogInstallNote = null
                                reopenUpdateDialog = true
                            },
                        )
                    }
                    NavHost(
                        navController = navController,
                        startDestination = AstralRoutes.HOME,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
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
                    onOpenYtBrowse = ::openYtBrowse,
                    onOpenHistory = { navController.navigate(AstralRoutes.HISTORY) },
                )
            }
            composable(AstralRoutes.HISTORY) {
                HistoryScreen(
                    uiState = uiState,
                    viewModel = viewModel,
                    activeTrackId = activeTrackId,
                    onBack = { navController.popBackStack() },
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
                    scrollToTopSignal = libraryScrollToTopSignal,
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
                    ?: uiState.onlineAlbums.find { it.albumId == albumId }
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
                    ?: uiState.onlineArtists.find { it.name.equals(artistName, ignoreCase = true) }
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
        }

        if (playbackState.currentTrack != null) {
            NowPlayingSheet(
                visible = showNowPlaying,
                playbackState = playbackState,
                playbackPositionMsFlow = viewModel.playbackPositionMs,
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
                onOpenArtist = { track ->
                    showNowPlaying = false
                    when (val target = resolveArtistNavTarget(track)) {
                        is ArtistNavTarget.YtBrowse -> openYtBrowse(target.browseId)
                        is ArtistNavTarget.LocalArtist -> openArtistDetail(target.artistName)
                        null -> Unit
                    }
                },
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
                onRemoveEntry = { entryId, onRemoved -> viewModel.removeFromQueueByEntryId(entryId, onRemoved) },
                onRestoreEntry = { removed -> viewModel.restoreQueueEntry(removed) },
                onClearQueue = { viewModel.clearQueue() },
            )
        }

        if (showUpdateDialog && activeUpdateRelease != null) {
            AppUpdateChangelogDialog(
                release = activeUpdateRelease,
                status = appUpdateState.status,
                downloadProgress = appUpdateState.downloadProgress,
                downloadedBytes = appUpdateState.downloadedBytes,
                totalBytes = appUpdateState.totalBytes,
                installNote = dialogInstallNote,
                onDownload = {
                    dialogInstallNote = null
                    viewModel.downloadUpdateApk()
                },
                onInstall = {
                    dialogInstallNote = null
                    launchApkInstallFlow(
                        context = context,
                        viewModel = viewModel,
                        onNeedsPermission = { settingsIntent ->
                            unknownSourceLauncher.launch(settingsIntent)
                        },
                        onStatusMessage = { msg -> dialogInstallNote = msg },
                    )
                },
                onOpenReleasePage = { url ->
                    runCatching {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    }
                },
                onDismissForSession = {
                    dismissedUpdateVersion = activeUpdateRelease.versionName
                    reopenUpdateDialog = false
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
                onImportAutoEq = { uri, fallbackName, onResult ->
                    viewModel.importAutoEqPreset(context, uri, fallbackName, onResult)
                },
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

internal fun isDialogEligibleUpdateStatus(status: AppUpdateStatus): Boolean =
    status == AppUpdateStatus.UPDATE_AVAILABLE ||
        status == AppUpdateStatus.DOWNLOADING ||
        status == AppUpdateStatus.READY_TO_INSTALL ||
        status == AppUpdateStatus.NEEDS_INSTALL_PERMISSION

internal fun shouldShowAutoUpdatePopup(
    status: AppUpdateStatus,
    releaseVersion: String?,
    ignoredVersion: String?,
    dismissedInSessionVersion: String?,
    reopenRequested: Boolean,
): Boolean {
    if (releaseVersion.isNullOrBlank() || !isDialogEligibleUpdateStatus(status)) return false
    if (reopenRequested) return true
    if (releaseVersion == ignoredVersion) return false
    return releaseVersion != dismissedInSessionVersion
}

internal fun shouldShowPersistentUpdateBadge(
    status: AppUpdateStatus,
    releaseVersion: String?,
    ignoredVersion: String?,
    dialogVisible: Boolean,
): Boolean {
    if (releaseVersion.isNullOrBlank() || !isDialogEligibleUpdateStatus(status)) return false
    if (dialogVisible) return false
    return releaseVersion != ignoredVersion
}

@Composable
private fun UpdateAvailableBadgeBar(
    release: GitHubReleaseInfo,
    status: AppUpdateStatus,
    downloadProgress: Float?,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(AstralShapeTokens.SurfaceCorner)
    val accent = MaterialTheme.colorScheme.primary
    val pct = downloadProgress?.let { (it * 100).toInt().coerceIn(0, 100) }
    val headline = when (status) {
        AppUpdateStatus.DOWNLOADING -> if (pct != null) {
            "Mengunduh update v${release.versionName} ($pct%)"
        } else {
            "Mengunduh update v${release.versionName}..."
        }
        AppUpdateStatus.READY_TO_INSTALL,
        AppUpdateStatus.NEEDS_INSTALL_PERMISSION,
        -> "Update v${release.versionName} siap diinstal"
        else -> "Update v${release.versionName} tersedia"
    }
    val actionTag = when (status) {
        AppUpdateStatus.DOWNLOADING -> "PROGRES"
        AppUpdateStatus.READY_TO_INSTALL,
        AppUpdateStatus.NEEDS_INSTALL_PERMISSION,
        -> "INSTAL"
        else -> "LIHAT"
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                horizontal = AstralSpacing.ScreenHorizontal,
                vertical = AstralSpacing.Xs,
            )
            .defaultMinSize(minHeight = AstralSpacing.MinTouchTarget)
            .clip(shape)
            .clickable(onClick = onClick),
        color = AstralColors.Surface2,
        shape = shape,
        border = BorderStroke(
            width = AstralShapeTokens.HairlineStroke,
            color = accent.copy(alpha = 0.45f),
        ),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = AstralSpacing.Md, vertical = AstralSpacing.Sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AstralSpacing.Sm),
            ) {
                Icon(
                    imageVector = Icons.Rounded.SystemUpdate,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = headline,
                    style = AstralTypography.SubtitleMeta.copy(color = AstralColors.TextPrimary),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = actionTag,
                    style = AstralTypography.TechBadgeMono.copy(color = accent),
                )
            }
            if (status == AppUpdateStatus.DOWNLOADING) {
                if (downloadProgress != null) {
                    LinearProgressIndicator(
                        progress = { downloadProgress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp),
                        color = accent,
                        trackColor = AstralColors.Surface1,
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp),
                        color = accent,
                        trackColor = AstralColors.Surface1,
                    )
                }
            }
        }
    }
}

@Composable
private fun AppUpdateChangelogDialog(
    release: GitHubReleaseInfo,
    status: AppUpdateStatus,
    downloadProgress: Float?,
    downloadedBytes: Long,
    totalBytes: Long,
    installNote: String?,
    onDownload: () -> Unit,
    onInstall: () -> Unit,
    onOpenReleasePage: (String) -> Unit,
    onDismissForSession: () -> Unit,
) {
    val isDownloading = status == AppUpdateStatus.DOWNLOADING
    val isReadyToInstall = status == AppUpdateStatus.READY_TO_INSTALL ||
        status == AppUpdateStatus.NEEDS_INSTALL_PERMISSION
    val titleText = when {
        isReadyToInstall -> "Pembaruan siap dipasang: v${release.versionName}"
        isDownloading -> "Mengunduh pembaruan: v${release.versionName}"
        else -> "Pembaruan tersedia: v${release.versionName}"
    }

    AlertDialog(
        onDismissRequest = onDismissForSession,
        containerColor = AstralColors.Surface1,
        titleContentColor = AstralColors.TextPrimary,
        textContentColor = AstralColors.TextPrimary,
        title = {
            Text(
                text = titleText,
                style = AstralTypography.TrackTitleLarge,
            )
        },
        text = {
            val maxChangelogHeight = (LocalConfiguration.current.screenHeightDp.dp * 0.40f)
                .coerceIn(180.dp, 360.dp)
            val changelogShape = RoundedCornerShape(AstralShapeTokens.SurfaceCorner)
            Column(verticalArrangement = Arrangement.spacedBy(AstralSpacing.Sm)) {
                if (release.apkSizeBytes > 0L) {
                    val mbText = String.format(Locale.US, "%.1f MB", release.apkSizeBytes / (1024.0 * 1024.0))
                    Text(
                        text = "${release.apkName ?: "APK"} · $mbText",
                        style = AstralTypography.TechBadgeMono,
                    )
                }
                Text(
                    text = "APA YANG BERUBAH",
                    style = AstralTypography.TechBadgeMono,
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = maxChangelogHeight)
                        .clip(changelogShape)
                        .background(AstralColors.Surface2)
                        .border(
                            width = AstralShapeTokens.HairlineStroke,
                            color = AstralColors.BorderSubtle,
                            shape = changelogShape,
                        )
                        .padding(AstralSpacing.Sm)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Text(
                        text = remember(release.changelog) { renderMarkdownLite(release.changelog) },
                        style = AstralTypography.SubtitleMeta.copy(color = AstralColors.TextPrimary),
                    )
                }
                if (isDownloading) {
                    if (downloadProgress != null) {
                        LinearProgressIndicator(
                            progress = { downloadProgress },
                            modifier = Modifier.fillMaxWidth(),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = AstralColors.Surface2,
                        )
                        val curMb = String.format(Locale.US, "%.1f", downloadedBytes / (1024.0 * 1024.0))
                        val totalMb = String.format(Locale.US, "%.1f", totalBytes / (1024.0 * 1024.0))
                        Text(
                            text = "Mengunduh APK: $curMb MB / $totalMb MB (${(downloadProgress * 100).toInt()}%)",
                            style = AstralTypography.TechBadgeMono,
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth(),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = AstralColors.Surface2,
                        )
                    }
                }
                if (!installNote.isNullOrBlank()) {
                    Text(
                        text = installNote,
                        style = AstralTypography.SubtitleMeta,
                        color = AstralColors.TextSecondary,
                    )
                }
            }
        },
        confirmButton = {
            when {
                isReadyToInstall -> {
                    TextButton(
                        onClick = onInstall,
                        modifier = Modifier.defaultMinSize(minHeight = AstralSpacing.MinTouchTarget),
                    ) {
                        Text("Instal")
                    }
                }
                isDownloading -> {
                    TextButton(
                        onClick = {},
                        enabled = false,
                        modifier = Modifier.defaultMinSize(minHeight = AstralSpacing.MinTouchTarget),
                    ) {
                        Text("Mengunduh...")
                    }
                }
                release.apkUrl != null -> {
                    TextButton(
                        onClick = onDownload,
                        modifier = Modifier.defaultMinSize(minHeight = AstralSpacing.MinTouchTarget),
                    ) {
                        Text("Unduh")
                    }
                }
                else -> {
                    TextButton(
                        onClick = { onOpenReleasePage(release.htmlUrl) },
                        modifier = Modifier.defaultMinSize(minHeight = AstralSpacing.MinTouchTarget),
                    ) {
                        Text("Buka Rilis")
                    }
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismissForSession,
                modifier = Modifier.defaultMinSize(minHeight = AstralSpacing.MinTouchTarget),
            ) {
                Text(if (isDownloading) "Sembunyikan" else "Nanti")
            }
        },
    )
}
