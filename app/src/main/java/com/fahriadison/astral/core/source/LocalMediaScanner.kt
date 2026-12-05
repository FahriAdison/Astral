package com.fahriadison.astral.core.source

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import androidx.room.withTransaction
import com.fahriadison.astral.core.database.AstralDatabase
import com.fahriadison.astral.core.database.dao.TrackDao
import com.fahriadison.astral.core.database.entity.TrackEntity
import com.fahriadison.astral.core.datastore.UserPreferences
import com.fahriadison.astral.core.model.ScanSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

class LocalMediaScanner(
    private val context: Context,
    private val database: AstralDatabase,
    private val trackDao: TrackDao,
) {

    fun audioPermissionName(): String {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
    }

    fun hasAudioPermission(): Boolean {
        return ContextCompat.checkSelfPermission(context, audioPermissionName()) == PackageManager.PERMISSION_GRANTED
    }

    fun hasNotificationPermission(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun requiredRuntimePermissions(): Array<String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(
                Manifest.permission.READ_MEDIA_AUDIO,
                Manifest.permission.POST_NOTIFICATIONS,
            )
        } else {
            arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }

    suspend fun scanAndSync(prefs: UserPreferences): ScanSummary = withContext(Dispatchers.IO) {
        val startMs = System.currentTimeMillis()
        if (!hasAudioPermission()) {
            return@withContext ScanSummary(
                totalTracks = trackDao.countTracks(),
                addedCount = 0,
                updatedCount = 0,
                removedCount = 0,
                durationMs = 0L,
            )
        }

        val existingMap = trackDao.getAllTrackSignatures().associateBy { it.id }
        val noMediaCache = HashMap<String, Boolean>()
        val scannedIds = HashSet<String>()
        val toUpsert = ArrayList<TrackEntity>()
        var addedCount = 0
        var updatedCount = 0

        @Suppress("DEPRECATION")
        val dataColumn = MediaStore.Audio.Media.DATA

        val projection = buildList {
            add(MediaStore.Audio.Media._ID)
            add(MediaStore.Audio.Media.TITLE)
            add(MediaStore.Audio.Media.ARTIST)
            add(MediaStore.Audio.Media.ALBUM)
            add(MediaStore.Audio.Media.ALBUM_ID)
            add(MediaStore.Audio.Media.DURATION)
            add(MediaStore.Audio.Media.TRACK)
            add(MediaStore.Audio.Media.DATE_ADDED)
            add(MediaStore.Audio.Media.DATE_MODIFIED)
            add(MediaStore.Audio.Media.SIZE)
            add(MediaStore.Audio.Media.MIME_TYPE)
            add(MediaStore.Audio.Media.DISPLAY_NAME)
            add(dataColumn)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.Audio.Media.RELATIVE_PATH)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                add(MediaStore.Audio.Media.BITRATE)
            }
        }.toTypedArray()

        val resolver = context.contentResolver
        val albumArtBaseUri = Uri.parse("content://media/external/audio/albumart")

        try {
            resolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                null,
                null,
                "${MediaStore.Audio.Media.DATE_ADDED} DESC",
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val albumIdIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                val durationIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val trackIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TRACK)
                val addedIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
                val modifiedIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_MODIFIED)
                val sizeIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
                val mimeIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.MIME_TYPE)
                val displayNameIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
                val dataIdx = cursor.getColumnIndex(dataColumn)
                val relPathIdx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Audio.Media.RELATIVE_PATH)
                } else {
                    -1
                }
                val bitrateIdx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    cursor.getColumnIndex(MediaStore.Audio.Media.BITRATE)
                } else {
                    -1
                }

                while (cursor.moveToNext()) {
                    val sizeBytes = cursor.getLong(sizeIdx)
                    if (sizeBytes <= 0L) {
                        continue
                    }

                    var durationMs = cursor.getLong(durationIdx).coerceAtLeast(0L)
                    val mediaId = cursor.getLong(idIdx)
                    val contentUri = ContentUris.withAppendedId(
                        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                        mediaId,
                    ).toString()
                    if (durationMs <= 0L) {
                        durationMs = fallbackExtractDurationMs(Uri.parse(contentUri))
                    }
                    if (!AudioFileFilter.meetsDurationFilter(durationMs, prefs.minDurationSeconds)) {
                        continue
                    }

                    val displayName = cursor.getString(displayNameIdx).orEmpty()
                    val mimeType = cursor.getString(mimeIdx).orEmpty()
                    val filePath = if (dataIdx >= 0) cursor.getString(dataIdx).orEmpty() else ""
                    val nameOrPath = filePath.ifBlank { displayName }

                    if (!AudioFileFilter.isSupportedAudioFile(nameOrPath, mimeType)) {
                        continue
                    }

                    val folderPath = resolveFolderPath(
                        filePath = filePath,
                        relativePath = if (relPathIdx >= 0) cursor.getString(relPathIdx) else null,
                    )
                    if (!AudioFileFilter.isFolderAllowed(folderPath, prefs.includedFolders, prefs.excludedFolders)) {
                        continue
                    }
                    if (hasNoMediaMarker(folderPath, noMediaCache)) {
                        continue
                    }

                    val trackId = "local:ms:$mediaId"
                    scannedIds.add(trackId)

                    val dateModifiedSec = cursor.getLong(modifiedIdx)
                    val albumId = cursor.getLong(albumIdIdx)
                    val albumIdStr = albumId.toString()
                    val rawTitle = cursor.getString(titleIdx).orEmpty().trim()
                    val fallbackTitle = displayName.substringBeforeLast('.').ifBlank { "Unknown Track" }
                    val title = rawTitle.ifBlank { fallbackTitle }
                    val artist = normalizeTagText(cursor.getString(artistIdx), "Unknown Artist")
                    val album = normalizeTagText(cursor.getString(albumIdx), "Unknown Album")
                    val trackNumber = cursor.getInt(trackIdx).coerceAtLeast(0)
                    val rawDateAddedSec = cursor.getLong(addedIdx)
                    val dateAddedSec = if (rawDateAddedSec > 0L) rawDateAddedSec else dateModifiedSec.coerceAtLeast(0L)
                    val mediaStoreBitrate = if (bitrateIdx >= 0) {
                        (cursor.getInt(bitrateIdx) / 1000).takeIf { it > 0 }
                    } else {
                        null
                    }
                    val inferredCodec = AudioFileFilter.inferCodecLabel(nameOrPath, mimeType)

                    val artworkUri = if (albumId > 0L) {
                        ContentUris.withAppendedId(albumArtBaseUri, albumId).toString()
                    } else {
                        null
                    }

                    val existing = existingMap[trackId]
                    val sameFileBinary = existing != null &&
                        existing.sizeBytes == sizeBytes &&
                        existing.dateModifiedSec == dateModifiedSec

                    val unchanged = sameFileBinary &&
                        existing != null &&
                        existing.uri == contentUri &&
                        existing.durationMs == durationMs &&
                        existing.folderPath == folderPath &&
                        existing.title == title &&
                        existing.artist == artist &&
                        existing.album == album &&
                        existing.albumId == albumIdStr &&
                        existing.trackNumber == trackNumber

                    if (unchanged) {
                        continue
                    }

                    if (existing == null) addedCount++ else updatedCount++

                    toUpsert.add(
                        TrackEntity(
                            id = trackId,
                            sourceId = LocalMusicSource.SOURCE_ID,
                            uri = contentUri,
                            title = title,
                            artist = artist,
                            album = album,
                            albumId = albumIdStr,
                            durationMs = durationMs,
                            folderPath = folderPath,
                            trackNumber = trackNumber,
                            dateAddedEpochSec = dateAddedSec,
                            dateModifiedSec = dateModifiedSec,
                            sizeBytes = sizeBytes,
                            mimeType = mimeType,
                            artworkUri = artworkUri,
                            isFavorite = existing?.isFavorite ?: false,
                            codec = if (sameFileBinary && existing != null && existing.codec.isNotBlank()) {
                                existing.codec
                            } else {
                                inferredCodec
                            },
                            bitDepth = if (sameFileBinary) existing?.bitDepth else null,
                            sampleRateHz = if (sameFileBinary) existing?.sampleRateHz else null,
                            bitrateKbps = mediaStoreBitrate ?: if (sameFileBinary) existing?.bitrateKbps else null,
                            channelCount = if (sameFileBinary) existing?.channelCount else null,
                            replayGainTrackDb = if (sameFileBinary) existing?.replayGainTrackDb else null,
                            replayGainTrackPeak = if (sameFileBinary) existing?.replayGainTrackPeak else null,
                            replayGainAlbumDb = if (sameFileBinary) existing?.replayGainAlbumDb else null,
                        ),
                    )
                }
            }
        } catch (se: SecurityException) {
            return@withContext ScanSummary(
                totalTracks = trackDao.countTracks(),
                addedCount = 0,
                updatedCount = 0,
                removedCount = 0,
                durationMs = (System.currentTimeMillis() - startMs).coerceAtLeast(0L),
            )
        }

        val toDeleteIds = (existingMap.keys - scannedIds).toList()

        database.withTransaction {
            // Upsert updates existing rows in place instead of DELETE+INSERT, preserving playlist/history FKs.
            toUpsert.chunked(500).forEach { chunk ->
                trackDao.upsertTracks(chunk)
            }
            toDeleteIds.chunked(500).forEach { chunk ->
                trackDao.deleteTracksByIdsChunk(chunk)
            }
        }

        ScanSummary(
            totalTracks = scannedIds.size,
            addedCount = addedCount,
            updatedCount = updatedCount,
            removedCount = toDeleteIds.size,
            durationMs = (System.currentTimeMillis() - startMs).coerceAtLeast(0L),
        )
    }

    private fun resolveFolderPath(filePath: String, relativePath: String?): String {
        if (filePath.isNotBlank()) {
            val parent = filePath.substringBeforeLast('/', "")
            val normalized = AudioFileFilter.normalizePath(parent)
            if (normalized.isNotEmpty()) return normalized
        }
        if (!relativePath.isNullOrBlank()) {
            val normalizedRel = AudioFileFilter.normalizePath(relativePath)
            if (normalizedRel.isNotEmpty()) {
                return if (normalizedRel.startsWith("/")) normalizedRel else "/$normalizedRel"
            }
        }
        return "/Music"
    }

    private fun hasNoMediaMarker(folderPath: String, cache: MutableMap<String, Boolean>): Boolean {
        cache[folderPath]?.let { return it }
        val result = runCatching {
            val visited = ArrayList<String>()
            var dir: File? = File(folderPath)
            var found = false
            while (dir != null) {
                val path = AudioFileFilter.normalizePath(dir.path)
                val cached = cache[path]
                if (cached != null) {
                    found = cached
                    break
                }
                visited.add(path)
                if (dir.isDirectory && File(dir, ".nomedia").exists()) {
                    found = true
                    break
                }
                if (path == "/" || path == "/storage/emulated/0" || path == "/storage") {
                    break
                }
                dir = dir.parentFile
            }
            if (found) {
                for (path in visited) {
                    cache[path] = true
                }
            } else {
                for (path in visited) {
                    cache[path] = false
                }
            }
            found
        }.getOrDefault(false)
        cache[folderPath] = result
        return result
    }

    private fun normalizeTagText(raw: String?, fallback: String): String {
        val cleaned = raw?.trim().orEmpty()
        return if (cleaned.isEmpty() || cleaned == "<unknown>") fallback else cleaned
    }

    private fun fallbackExtractDurationMs(uri: Uri): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()
                ?.coerceAtLeast(0L)
                ?: 0L
        } catch (_: Throwable) {
            0L
        } finally {
            runCatching { retriever.release() }
        }
    }
}
