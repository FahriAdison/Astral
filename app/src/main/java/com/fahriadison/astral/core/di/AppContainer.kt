package com.fahriadison.astral.core.di

import android.content.Context
import com.fahriadison.astral.core.audio.ArtworkAccentExtractor
import com.fahriadison.astral.core.audio.AstralEqualizerController
import com.fahriadison.astral.core.audio.AudioSpecExtractor
import com.fahriadison.astral.core.audio.AudioTagEditor
import com.fahriadison.astral.core.audio.BluetoothAudioMonitor
import com.fahriadison.astral.core.audio.LocalLyricsLoader
import com.fahriadison.astral.core.audio.LrcLibClient
import com.fahriadison.astral.core.audio.PlaybackManager
import com.fahriadison.astral.core.audio.ReplayGainAnalyzer
import com.fahriadison.astral.core.audio.UsbAudioDeviceMonitor
import com.fahriadison.astral.core.audio.VocalInstrumentalController
import com.fahriadison.astral.core.audio.WaveformExtractor
import com.fahriadison.astral.core.database.AstralDatabase
import com.fahriadison.astral.core.database.OnlineCacheDatabase
import com.fahriadison.astral.core.datastore.UserPreferencesRepository
import com.fahriadison.astral.core.designsystem.AstralDeviceCapabilities
import com.fahriadison.astral.core.model.AudioPipelineStatus
import com.fahriadison.astral.core.model.UsbDacRuntimeStatus
import com.fahriadison.astral.core.updater.GitHubAppUpdater
import com.fahriadison.astral.core.source.FolderIndexer
import com.fahriadison.astral.core.source.InnerTubeClient
import com.fahriadison.astral.core.source.LibraryRepository
import com.fahriadison.astral.core.source.LocalMediaScanner
import com.fahriadison.astral.core.source.LocalMusicSource
import com.fahriadison.astral.core.source.MusicSource
import com.fahriadison.astral.core.source.OnlineSourceRepository
import com.fahriadison.astral.core.source.YtMusicRepository
import kotlinx.coroutines.flow.MutableStateFlow

class AppContainer(context: Context) {

    private val appContext = context.applicationContext

    val database: AstralDatabase by lazy {
        AstralDatabase.build(appContext)
    }

    val onlineCacheDatabase: OnlineCacheDatabase by lazy {
        OnlineCacheDatabase.build(appContext)
    }

    val preferencesRepository: UserPreferencesRepository by lazy {
        UserPreferencesRepository(appContext)
    }

    val onlineSourceRepository: OnlineSourceRepository by lazy {
        OnlineSourceRepository(
            preferencesRepository = preferencesRepository,
            onlineTrackDao = onlineCacheDatabase.onlineTrackDao(),
        )
    }

    val innerTubeClient: InnerTubeClient by lazy {
        InnerTubeClient()
    }

    val ytMusicRepository: YtMusicRepository by lazy {
        YtMusicRepository(
            context = appContext,
            preferencesRepository = preferencesRepository,
            onlineTrackDao = onlineCacheDatabase.onlineTrackDao(),
            innerTubeProvider = { innerTubeClient },
        )
    }

    val folderIndexer: FolderIndexer by lazy {
        FolderIndexer()
    }

    val mediaScanner: LocalMediaScanner by lazy {
        LocalMediaScanner(
            context = appContext,
            database = database,
            trackDao = database.trackDao(),
        )
    }

    val localMusicSource: MusicSource by lazy {
        LocalMusicSource(trackDao = database.trackDao())
    }

    val replayGainAnalyzer: ReplayGainAnalyzer by lazy {
        ReplayGainAnalyzer(appContext)
    }

    val libraryRepository: LibraryRepository by lazy {
        LibraryRepository(
            database = database,
            trackDao = database.trackDao(),
            playlistDao = database.playlistDao(),
            historyDao = database.historyDao(),
            preferencesRepository = preferencesRepository,
            mediaScanner = mediaScanner,
            folderIndexer = folderIndexer,
            replayGainAnalyzer = replayGainAnalyzer,
        )
    }

    val audioSpecExtractor: AudioSpecExtractor by lazy {
        AudioSpecExtractor(appContext)
    }

    val waveformExtractor: WaveformExtractor by lazy {
        WaveformExtractor(appContext)
    }

    val artworkAccentExtractor: ArtworkAccentExtractor by lazy {
        ArtworkAccentExtractor(
            context = appContext,
        )
    }

    val lrcLibClient: LrcLibClient by lazy {
        LrcLibClient(appContext)
    }

    val localLyricsLoader: LocalLyricsLoader by lazy {
        LocalLyricsLoader(
            context = appContext,
            lrcLibClient = lrcLibClient,
        )
    }

    val equalizerController: AstralEqualizerController by lazy {
        AstralEqualizerController(preferencesRepository)
    }

    val vocalInstrumentalController: VocalInstrumentalController by lazy {
        VocalInstrumentalController(
            preferencesRepository = preferencesRepository,
            isLowRamDevice = AstralDeviceCapabilities.isLowRamDevice(appContext),
        )
    }

    val usbAudioDeviceMonitor: UsbAudioDeviceMonitor by lazy {
        UsbAudioDeviceMonitor(appContext)
    }

    val usbDacStatus = MutableStateFlow(UsbDacRuntimeStatus())

    val bluetoothAudioMonitor: BluetoothAudioMonitor by lazy {
        BluetoothAudioMonitor(appContext)
    }

    val audioPipelineStatus = MutableStateFlow(AudioPipelineStatus())

    val appUpdater: GitHubAppUpdater by lazy {
        GitHubAppUpdater(appContext)
    }

    val audioTagEditor: AudioTagEditor by lazy {
        AudioTagEditor(appContext)
    }

    val playbackManager: PlaybackManager by lazy {
        PlaybackManager(
            context = appContext,
            libraryRepository = libraryRepository,
            onlineSourceRepository = onlineSourceRepository,
            ytMusicRepository = ytMusicRepository,
            preferencesRepository = preferencesRepository,
            audioSpecExtractor = audioSpecExtractor,
            waveformExtractor = waveformExtractor,
            artworkAccentExtractor = artworkAccentExtractor,
            localLyricsLoader = localLyricsLoader,
            equalizerController = equalizerController,
        )
    }
}
