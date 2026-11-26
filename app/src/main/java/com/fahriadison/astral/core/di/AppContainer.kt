package com.fahriadison.astral.core.di

import android.content.Context
import com.fahriadison.astral.core.audio.ArtworkAccentExtractor
import com.fahriadison.astral.core.audio.AstralEqualizerController
import com.fahriadison.astral.core.audio.AudioSpecExtractor
import com.fahriadison.astral.core.audio.AudioTagEditor
import com.fahriadison.astral.core.audio.LocalLyricsLoader
import com.fahriadison.astral.core.audio.PlaybackManager
import com.fahriadison.astral.core.audio.WaveformExtractor
import com.fahriadison.astral.core.database.AstralDatabase
import com.fahriadison.astral.core.datastore.UserPreferencesRepository
import com.fahriadison.astral.core.source.FolderIndexer
import com.fahriadison.astral.core.source.LibraryRepository
import com.fahriadison.astral.core.source.LocalMediaScanner
import com.fahriadison.astral.core.source.LocalMusicSource
import com.fahriadison.astral.core.source.MusicSource

class AppContainer(context: Context) {

    private val appContext = context.applicationContext

    val database: AstralDatabase by lazy {
        AstralDatabase.build(appContext)
    }

    val preferencesRepository: UserPreferencesRepository by lazy {
        UserPreferencesRepository(appContext)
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

    val libraryRepository: LibraryRepository by lazy {
        LibraryRepository(
            database = database,
            trackDao = database.trackDao(),
            playlistDao = database.playlistDao(),
            historyDao = database.historyDao(),
            preferencesRepository = preferencesRepository,
            mediaScanner = mediaScanner,
            folderIndexer = folderIndexer,
        )
    }

    val audioSpecExtractor: AudioSpecExtractor by lazy {
        AudioSpecExtractor(appContext)
    }

    val waveformExtractor: WaveformExtractor by lazy {
        WaveformExtractor(appContext)
    }

    val artworkAccentExtractor: ArtworkAccentExtractor by lazy {
        ArtworkAccentExtractor(appContext)
    }

    val localLyricsLoader: LocalLyricsLoader by lazy {
        LocalLyricsLoader(appContext)
    }

    val equalizerController: AstralEqualizerController by lazy {
        AstralEqualizerController(preferencesRepository)
    }

    val audioTagEditor: AudioTagEditor by lazy {
        AudioTagEditor(appContext)
    }

    val playbackManager: PlaybackManager by lazy {
        PlaybackManager(
            context = appContext,
            libraryRepository = libraryRepository,
            preferencesRepository = preferencesRepository,
            audioSpecExtractor = audioSpecExtractor,
            waveformExtractor = waveformExtractor,
            artworkAccentExtractor = artworkAccentExtractor,
            localLyricsLoader = localLyricsLoader,
        )
    }
}
