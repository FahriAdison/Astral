package com.fahriadison.astral.core.source

import android.net.Uri
import com.fahriadison.astral.core.database.OnlineTrackDao
import com.fahriadison.astral.core.database.OnlineTrackEntity
import com.fahriadison.astral.core.datastore.CredentialCipher
import com.fahriadison.astral.core.datastore.UserPreferencesRepository
import com.fahriadison.astral.core.model.ConnectionHealth
import com.fahriadison.astral.core.model.DecryptedServerCredentials
import com.fahriadison.astral.core.model.OnlineServerConfig
import com.fahriadison.astral.core.model.OnlineServerType
import com.fahriadison.astral.core.model.OnlineServerUiItem
import com.fahriadison.astral.core.model.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

data class ResolvedRemoteStream(
    val url: String,
    val headers: Map<String, String> = emptyMap(),
)

@Serializable
private data class StoredSecretPayload(
    val password: String = "",
    val token: String = "",
    val jellyfinUserId: String = "",
)

class OnlineSourceRepository(
    private val preferencesRepository: UserPreferencesRepository,
    private val onlineTrackDao: OnlineTrackDao,
    private val subsonicClient: SubsonicClient = SubsonicClient(),
    private val jellyfinClient: JellyfinClient = JellyfinClient(),
) : MusicSource {

    override val sourceId: String = SOURCE_ID

    private val repoExceptionHandler = CoroutineExceptionHandler { _, _ -> }
    private val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + repoExceptionHandler)
    private val syncMutex = Mutex()
    private val ytCacheMutex = Mutex()
    private val registryInitLock = Any()
    private val json by lazy { Json { ignoreUnknownKeys = true } }

    @Volatile
    private var registryInitialized: Boolean = false

    @Volatile
    private var decryptedRegistry: Map<String, Pair<OnlineServerConfig, DecryptedServerCredentials>> = emptyMap()

    private val _serverStatuses = MutableStateFlow<Map<String, Pair<ConnectionHealth, String>>>(emptyMap())
    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private val _syncError = MutableStateFlow<String?>(null)
    val syncError: StateFlow<String?> = _syncError.asStateFlow()

    init {
        repoScope.launch {
            preferencesRepository.onlineServersFlow
                .catch { e ->
                    if (e is CancellationException) throw e
                    emit(emptyList())
                }
                .collect { servers ->
                    try {
                        refreshDecryptedRegistry(servers)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        registryInitialized = true
                    }
                }
        }
    }

    val onlineTracks: Flow<List<Track>> = combine(
        onlineTrackDao.observeAll(),
        preferencesRepository.onlineServersFlow,
    ) { entities, servers ->
        val enabledIds = servers.filter { it.enabled }.map { it.id }.toSet()
        entities
            .filter { it.serverId != OnlineTrackEntity.YT_MUSIC_SERVER_ID && it.serverId in enabledIds }
            .map { it.toDomain() }
    }.catch { e ->
        if (e is CancellationException) throw e
        emit(emptyList())
    }

    val youtubeCachedTracks: Flow<List<Track>> = onlineTrackDao.observeAll()
        .map { entities ->
            entities
                .filter { it.serverId == OnlineTrackEntity.YT_MUSIC_SERVER_ID }
                .map { it.toDomain() }
        }
        .catch { e ->
            if (e is CancellationException) throw e
            emit(emptyList())
        }

    val favoriteOnlineTracks: Flow<List<Track>> = combine(
        onlineTrackDao.observeFavorites(),
        preferencesRepository.preferences,
    ) { entities, prefs ->
        val enabledServerIds = prefs.onlineServers.filter { it.enabled }.map { it.id }.toSet()
        entities
            .filter { entity ->
                if (entity.serverId == OnlineTrackEntity.YT_MUSIC_SERVER_ID) {
                    prefs.ytMusicEnabled
                } else {
                    entity.serverId in enabledServerIds
                }
            }
            .map { it.toDomain() }
    }.catch { e ->
        if (e is CancellationException) throw e
        emit(emptyList())
    }

    suspend fun toggleOnlineFavorite(track: Track) = withContext(Dispatchers.IO) {
        ytCacheMutex.withLock {
            val videoId = if (track.isYouTubeMusic) {
                extractYtVideoId(track)
            } else {
                ""
            }
            val entityFactory: ((Boolean) -> OnlineTrackEntity)? = if (track.isYouTubeMusic && videoId.isNotBlank()) {
                { nextFav ->
                    track.toYtCacheEntity(
                        videoId = videoId,
                        nowMs = System.currentTimeMillis(),
                        isFavorite = nextFav,
                    )
                }
            } else {
                null
            }
            onlineTrackDao.toggleFavoriteAtomic(
                trackId = track.id,
                fallbackIsFavorite = track.isFavorite,
                ytEntityBuilder = entityFactory,
            )
        }
    }

    suspend fun cacheYouTubeTracks(tracks: List<Track>) = withContext(Dispatchers.IO) {
        val ytTracks = tracks.filter { it.isYouTubeMusic }
        if (ytTracks.isEmpty()) return@withContext
        ytCacheMutex.withLock {
            val nowMs = System.currentTimeMillis()
            val entities = ytTracks.mapNotNull { track ->
                val videoId = extractYtVideoId(track)
                if (videoId.isBlank()) return@mapNotNull null
                track.toYtCacheEntity(
                    videoId = videoId,
                    nowMs = nowMs,
                    isFavorite = track.isFavorite,
                )
            }
            onlineTrackDao.cacheTracksPreservingFavorites(entities)
        }
    }

    private fun extractYtVideoId(track: Track): String {
        return track.uri.substringAfter("astral://ytmusic/track/", missingDelimiterValue = "")
            .ifBlank { track.id.removePrefix("ytm:") }
    }

    private fun Track.toYtCacheEntity(
        videoId: String,
        nowMs: Long,
        isFavorite: Boolean,
    ): OnlineTrackEntity {
        return OnlineTrackEntity(
            id = id,
            serverId = OnlineTrackEntity.YT_MUSIC_SERVER_ID,
            serverName = "YouTube Music",
            remoteTrackId = videoId,
            title = title,
            artist = artist,
            album = album,
            albumId = albumId,
            durationMs = durationMs,
            trackNumber = trackNumber,
            sizeBytes = sizeBytes,
            mimeType = mimeType,
            artworkUri = artworkUri,
            codec = audioSpec?.codec ?: "YT STREAM",
            bitDepth = audioSpec?.bitDepth,
            sampleRateHz = audioSpec?.sampleRateHz,
            bitrateKbps = audioSpec?.bitrateKbps,
            channelCount = audioSpec?.channelCount,
            cachedAtEpochMs = nowMs,
            isFavorite = isFavorite,
            artistBrowseId = artistBrowseId,
            albumBrowseId = albumBrowseId,
        )
    }

    val serverUiItems: Flow<List<OnlineServerUiItem>> = combine(
        preferencesRepository.onlineServersFlow,
        onlineTrackDao.observeCountsByServer(),
        _serverStatuses,
    ) { servers, counts, statuses ->
        val countMap = counts.associate { it.serverId to it.count }
        servers.map { cfg ->
            val st = statuses[cfg.id]
            OnlineServerUiItem(
                config = cfg,
                health = st?.first ?: ConnectionHealth.UNKNOWN,
                statusMessage = st?.second ?: if (cfg.enabled) "Siap" else "Nonaktif",
                cachedTrackCount = countMap[cfg.id] ?: 0,
            )
        }
    }.catch { e ->
        if (e is CancellationException) throw e
        emit(emptyList())
    }

    override suspend fun loadTracks(): List<Track> = withContext(Dispatchers.IO) {
        onlineTracks.first()
    }

    override suspend fun search(query: String): List<Track> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@withContext loadTracks()

        val servers = preferencesRepository.onlineServersFlow.first().filter { it.enabled }
        val enabledIds = servers.map { it.id }.toSet()
        val escapedQuery = escapeLikeQuery(trimmed)
        val cachedMatches = onlineTrackDao.search(escapedQuery).first()
            .filter { it.serverId in enabledIds }
            .map { it.toDomain() }

        if (servers.isEmpty()) return@withContext cachedMatches

        val remoteResults = ArrayList<Track>()
        for (server in servers) {
            val creds = resolveCredentials(server)
            val hits = when (server.type) {
                OnlineServerType.SUBSONIC ->
                    subsonicClient.searchTracks(server, creds, trimmed).getOrDefault(emptyList())
                OnlineServerType.JELLYFIN ->
                    jellyfinClient.searchTracks(server, creds, trimmed).getOrDefault(emptyList())
            }
            hits.forEach { remoteResults.add(it.toDomain()) }
        }
        if (remoteResults.isEmpty()) {
            cachedMatches
        } else {
            (remoteResults + cachedMatches).distinctBy { it.id }
        }
    }

    suspend fun getCachedTracksByIds(ids: List<String>): List<Track> = withContext(Dispatchers.IO) {
        if (ids.isEmpty()) return@withContext emptyList()
        val prefs = preferencesRepository.preferences.first()
        val enabledIds = prefs.onlineServers.filter { it.enabled }.map { it.id }.toSet()
        val map = ids.distinct()
            .chunked(250)
            .flatMap { chunk -> onlineTrackDao.getByIdsChunk(chunk) }
            .filter { entity ->
                if (entity.serverId == OnlineTrackEntity.YT_MUSIC_SERVER_ID) {
                    prefs.ytMusicEnabled
                } else {
                    entity.serverId in enabledIds
                }
            }
            .associate { it.id to it.toDomain() }
        ids.mapNotNull { map[it] }
    }

    suspend fun testConnectionDraft(
        type: OnlineServerType,
        baseUrl: String,
        username: String,
        password: String,
    ): Result<String> {
        val cleanUrl = baseUrl.trim().trimEnd('/')
        val cleanUser = username.trim()
        if (cleanUrl.isEmpty() || cleanUser.isEmpty()) {
            return Result.failure(IllegalArgumentException("URL dan username wajib diisi"))
        }
        return when (type) {
            OnlineServerType.SUBSONIC -> subsonicClient.ping(cleanUrl, cleanUser, password)
            OnlineServerType.JELLYFIN ->
                jellyfinClient.authenticate(cleanUrl, cleanUser, password).map { it.statusText }
        }
    }

    suspend fun saveServer(
        existingId: String?,
        type: OnlineServerType,
        name: String,
        baseUrl: String,
        username: String,
        password: String,
    ): Result<OnlineServerConfig> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanUrl = baseUrl.trim().trimEnd('/')
            val cleanUser = username.trim()
            if (cleanUrl.isEmpty() || cleanUser.isEmpty()) {
                throw IllegalArgumentException("URL dan username tidak boleh kosong")
            }
            val serverId = existingId ?: UUID.randomUUID().toString()
            val previousCreds = existingId?.let { decryptedRegistry[it]?.second }
            val effectivePassword = password.ifEmpty { previousCreds?.password.orEmpty() }

            if (effectivePassword.isEmpty() && previousCreds?.token.isNullOrBlank()) {
                throw IllegalArgumentException("Password server wajib diisi")
            }

            var resolvedToken = previousCreds?.token.orEmpty()
            var resolvedUserId = previousCreds?.jellyfinUserId.orEmpty()
            var pingText = "Tersimpan"

            when (type) {
                OnlineServerType.SUBSONIC -> {
                    pingText = subsonicClient.ping(cleanUrl, cleanUser, effectivePassword)
                        .getOrThrow()
                }
                OnlineServerType.JELLYFIN -> {
                    val auth = jellyfinClient.authenticate(cleanUrl, cleanUser, effectivePassword)
                        .getOrThrow()
                    resolvedToken = auth.accessToken
                    resolvedUserId = auth.userId
                    pingText = auth.statusText
                }
            }

            val secretJson = json.encodeToString(
                StoredSecretPayload(
                    password = effectivePassword,
                    token = resolvedToken,
                    jellyfinUserId = resolvedUserId,
                ),
            )
            val encrypted = CredentialCipher.encrypt(secretJson)
                ?: throw IllegalStateException("Enkripsi KeyStore gagal")

            val config = OnlineServerConfig(
                id = serverId,
                type = type,
                name = name.trim().ifBlank { cleanUrl.removePrefix("https://").removePrefix("http://") },
                baseUrl = cleanUrl,
                username = cleanUser,
                encryptedSecret = encrypted,
                jellyfinUserId = resolvedUserId,
                enabled = true,
            )

            preferencesRepository.upsertOnlineServer(config)
            val creds = DecryptedServerCredentials(
                password = effectivePassword,
                token = resolvedToken,
                jellyfinUserId = resolvedUserId,
            )
            decryptedRegistry = decryptedRegistry + (serverId to (config to creds))
            setStatus(serverId, ConnectionHealth.CONNECTED, pingText)
            syncSingleServer(config, creds)
            config
        }
    }

    suspend fun testExistingServer(serverId: String) = withContext(Dispatchers.IO) {
        val servers = preferencesRepository.onlineServersFlow.first()
        val server = servers.firstOrNull { it.id == serverId } ?: return@withContext
        setStatus(serverId, ConnectionHealth.CHECKING, "Menguji koneksi...")
        val creds = resolveCredentials(server)

        when (server.type) {
            OnlineServerType.SUBSONIC -> {
                subsonicClient.ping(server.baseUrl, server.username, creds.password)
                    .onSuccess { msg -> setStatus(serverId, ConnectionHealth.CONNECTED, msg) }
                    .onFailure { err ->
                        setStatus(serverId, ConnectionHealth.ERROR, err.message ?: "Koneksi gagal")
                    }
            }
            OnlineServerType.JELLYFIN -> {
                jellyfinClient.ping(server, creds)
                    .onSuccess { auth ->
                        if (auth.accessToken != creds.token || auth.userId != creds.jellyfinUserId) {
                            persistRefreshedJellyfinSession(server, creds, auth)
                        }
                        setStatus(serverId, ConnectionHealth.CONNECTED, auth.statusText)
                    }
                    .onFailure { err ->
                        setStatus(serverId, ConnectionHealth.ERROR, err.message ?: "Koneksi gagal")
                    }
            }
        }
    }

    suspend fun setServerEnabled(serverId: String, enabled: Boolean) {
        preferencesRepository.setOnlineServerEnabled(serverId, enabled)
    }

    suspend fun removeServer(serverId: String) = withContext(Dispatchers.IO) {
        preferencesRepository.removeOnlineServer(serverId)
        onlineTrackDao.deleteForServer(serverId)
        decryptedRegistry = decryptedRegistry - serverId
        _serverStatuses.update { it - serverId }
    }

    suspend fun syncAllEnabledServers() = withContext(Dispatchers.IO) {
        if (_isSyncing.value) return@withContext
        syncMutex.withLock {
            _isSyncing.value = true
            _syncError.value = null
            try {
                val servers = preferencesRepository.onlineServersFlow.first().filter { it.enabled }
                refreshDecryptedRegistry(servers)
                val errors = ArrayList<String>()
                for (server in servers) {
                    val creds = resolveCredentials(server)
                    val ok = syncSingleServer(server, creds)
                    if (!ok) {
                        val errMsg = _serverStatuses.value[server.id]?.second ?: "Gagal sinkronisasi"
                        errors.add("${server.name}: $errMsg")
                    }
                }
                if (errors.isNotEmpty()) {
                    _syncError.value = errors.first()
                }
            } finally {
                _isSyncing.value = false
            }
        }
    }

    fun resolveStreamSpec(uri: Uri): ResolvedRemoteStream? {
        if (!uri.scheme.equals("astral", ignoreCase = true)) return null
        if (!uri.host.equals("remote", ignoreCase = true)) return null
        val segments = uri.pathSegments
        if (segments.size < 2) return null
        val serverId = segments[0]
        val remoteTrackId = segments.drop(1).joinToString("/")
        ensureRegistryInitializedBlocking()
        val pair = decryptedRegistry[serverId] ?: return null
        val (server, creds) = pair
        return when (server.type) {
            OnlineServerType.SUBSONIC -> {
                val url = subsonicClient.buildStreamUrl(server, creds, remoteTrackId) ?: return null
                ResolvedRemoteStream(url = url)
            }
            OnlineServerType.JELLYFIN -> {
                val spec = jellyfinClient.buildStreamRequest(server, creds, remoteTrackId) ?: return null
                ResolvedRemoteStream(url = spec.url, headers = spec.headers)
            }
        }
    }

    suspend fun resolveCoverArtCandidates(uri: Uri): List<ResolvedRemoteStream> {
        if (!uri.scheme.equals("astral", ignoreCase = true)) return emptyList()
        if (!uri.host.equals("art", ignoreCase = true)) return emptyList()
        val segments = uri.pathSegments
        if (segments.size < 2) return emptyList()
        val serverId = segments[0]
        val coverId = segments.drop(1).joinToString("/")
        ensureRegistryInitialized()
        val pair = decryptedRegistry[serverId] ?: return emptyList()
        val (server, creds) = pair
        return when (server.type) {
            OnlineServerType.SUBSONIC -> {
                val primary = subsonicClient.buildCoverArtUrl(server, creds, coverId)
                val candidates = ArrayList<ResolvedRemoteStream>(2)
                if (primary != null) candidates.add(ResolvedRemoteStream(primary))
                val fallbackCover = subsonicClient.lookupSongCoverId(server, creds, coverId)
                if (fallbackCover != null && fallbackCover != coverId) {
                    subsonicClient.buildCoverArtUrl(server, creds, fallbackCover)?.let {
                        candidates.add(ResolvedRemoteStream(it))
                    }
                }
                candidates
            }
            OnlineServerType.JELLYFIN -> {
                val primary = jellyfinClient.buildCoverArtRequest(server, creds, coverId)
                if (primary != null) listOf(ResolvedRemoteStream(primary.url, primary.headers)) else emptyList()
            }
        }
    }

    private suspend fun syncSingleServer(
        server: OnlineServerConfig,
        creds: DecryptedServerCredentials,
    ): Boolean {
        setStatus(server.id, ConnectionHealth.CHECKING, "Menyinkronkan...")
        var activeServer = server
        var activeCreds = creds

        if (server.type == OnlineServerType.JELLYFIN && (creds.token.isBlank() || creds.jellyfinUserId.isBlank())) {
            val authRes = jellyfinClient.authenticate(server.baseUrl, server.username, creds.password)
            if (authRes.isFailure) {
                setStatus(
                    server.id,
                    ConnectionHealth.ERROR,
                    authRes.exceptionOrNull()?.message ?: "Login Jellyfin gagal",
                )
                return false
            }
            val auth = authRes.getOrThrow()
            persistRefreshedJellyfinSession(server, creds, auth)
            activeServer = server.copy(jellyfinUserId = auth.userId)
            activeCreds = creds.copy(token = auth.accessToken, jellyfinUserId = auth.userId)
        }

        val fetchRes = when (activeServer.type) {
            OnlineServerType.SUBSONIC -> subsonicClient.fetchCatalogTracks(activeServer, activeCreds)
            OnlineServerType.JELLYFIN -> jellyfinClient.fetchCatalogTracks(activeServer, activeCreds)
        }

        return fetchRes.fold(
            onSuccess = { list ->
                onlineTrackDao.replaceForServer(activeServer.id, list)
                setStatus(server.id, ConnectionHealth.CONNECTED, "Terhubung · ${list.size} lagu")
                true
            },
            onFailure = { err ->
                setStatus(server.id, ConnectionHealth.ERROR, err.message ?: "Gagal memuat katalog")
                false
            },
        )
    }

    private suspend fun persistRefreshedJellyfinSession(
        server: OnlineServerConfig,
        oldCreds: DecryptedServerCredentials,
        auth: JellyfinAuthResult,
    ) {
        val secretJson = json.encodeToString(
            StoredSecretPayload(
                password = oldCreds.password,
                token = auth.accessToken,
                jellyfinUserId = auth.userId,
            ),
        )
        val encrypted = CredentialCipher.encrypt(secretJson) ?: return
        val updatedServer = server.copy(
            encryptedSecret = encrypted,
            jellyfinUserId = auth.userId,
        )
        preferencesRepository.upsertOnlineServer(updatedServer)
        val newCreds = oldCreds.copy(token = auth.accessToken, jellyfinUserId = auth.userId)
        decryptedRegistry = decryptedRegistry + (server.id to (updatedServer to newCreds))
    }

    private suspend fun ensureRegistryInitialized() {
        if (registryInitialized) return
        val servers = preferencesRepository.onlineServersFlow.first()
        refreshDecryptedRegistry(servers)
    }

    private fun ensureRegistryInitializedBlocking() {
        if (registryInitialized) return
        synchronized(registryInitLock) {
            if (registryInitialized) return
            runCatching {
                val servers = runBlocking(Dispatchers.IO) {
                    preferencesRepository.onlineServersFlow.first()
                }
                refreshDecryptedRegistry(servers)
            }
        }
    }

    private fun refreshDecryptedRegistry(servers: List<OnlineServerConfig>) {
        val next = LinkedHashMap<String, Pair<OnlineServerConfig, DecryptedServerCredentials>>(servers.size)
        for (server in servers) {
            next[server.id] = server to resolveCredentials(server)
        }
        decryptedRegistry = next
        registryInitialized = true
    }

    private fun escapeLikeQuery(raw: String): String {
        return raw
            .replace("\\", "\\\\")
            .replace("%", "\\%")
            .replace("_", "\\_")
    }

    private fun resolveCredentials(server: OnlineServerConfig): DecryptedServerCredentials {
        val decryptedJson = runCatching { CredentialCipher.decrypt(server.encryptedSecret) }.getOrNull()
            ?: return DecryptedServerCredentials()
        val parsed = runCatching { json.decodeFromString<StoredSecretPayload>(decryptedJson) }.getOrNull()
            ?: return DecryptedServerCredentials()
        return DecryptedServerCredentials(
            password = parsed.password,
            token = parsed.token,
            jellyfinUserId = parsed.jellyfinUserId.ifBlank { server.jellyfinUserId },
        )
    }

    private fun setStatus(serverId: String, health: ConnectionHealth, message: String) {
        _serverStatuses.update { current ->
            current + (serverId to (health to message))
        }
    }

    companion object {
        const val SOURCE_ID = "online:remote"
    }
}
