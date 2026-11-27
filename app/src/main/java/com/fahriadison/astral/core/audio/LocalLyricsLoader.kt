package com.fahriadison.astral.core.audio

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import com.fahriadison.astral.core.model.LyricLine
import com.fahriadison.astral.core.model.LyricsResult
import com.fahriadison.astral.core.model.LyricsSource
import com.fahriadison.astral.core.model.Track
import com.fahriadison.astral.core.source.AudioFileFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream

class LocalLyricsLoader(
    private val context: Context,
    private val lrcLibClient: LrcLibClient? = null,
) {

    suspend fun loadSidecarLrc(track: Track): List<LyricLine> = loadLyrics(track, allowOnlineLrcLib = false).lines

    suspend fun loadLyrics(
        track: Track,
        allowOnlineLrcLib: Boolean = false,
    ): LyricsResult = withContext(Dispatchers.IO) {
        val isRemoteTrack = track.uri.startsWith("astral://", ignoreCase = true)

        if (!isRemoteTrack) {
            val baseName = resolveBaseFileName(track)
            if (!baseName.isNullOrBlank()) {
                val lrcFileName = "$baseName.lrc"
                val candidateDirs = linkedSetOf(track.folderPath)
                val artworkDir = track.artworkUri
                    ?.let { runCatching { Uri.parse(it) }.getOrNull() }
                    ?.takeIf { it.scheme.equals("file", ignoreCase = true) }
                    ?.path
                    ?.let { File(it).parent }
                if (!artworkDir.isNullOrBlank()) {
                    candidateDirs.add(artworkDir)
                }

                for (dirPath in candidateDirs) {
                    val fileText = readSidecarFromDirectory(dirPath, lrcFileName)
                    if (!fileText.isNullOrBlank()) {
                        return@withContext buildLocalLrcResult(fileText)
                    }
                }

                val mediaStoreContent = readViaMediaStore(lrcFileName, track.folderPath)
                if (!mediaStoreContent.isNullOrBlank()) {
                    return@withContext buildLocalLrcResult(mediaStoreContent)
                }
            }

            val trackUri = runCatching { Uri.parse(track.uri) }.getOrNull()
            if (trackUri != null) {
                val embedded = EmbeddedLyricsExtractor.extract(context, trackUri)
                if (embedded.lines.isNotEmpty()) {
                    return@withContext embedded
                }
            }
        }

        if (allowOnlineLrcLib && lrcLibClient != null) {
            val online = lrcLibClient.fetchLyrics(track)
            if (online.lines.isNotEmpty()) {
                return@withContext online
            }
        }

        LyricsResult()
    }

    private fun buildLocalLrcResult(content: String): LyricsResult {
        val synced = LrcParser.parse(content)
        if (LrcParser.isSynced(synced)) {
            return LyricsResult(
                lines = synced,
                source = LyricsSource.LOCAL_LRC,
                isSynced = true,
            )
        }
        val plain = LrcParser.parseUnsynced(content)
        return if (plain.isNotEmpty()) {
            LyricsResult(
                lines = plain,
                source = LyricsSource.LOCAL_LRC,
                isSynced = false,
            )
        } else {
            LyricsResult()
        }
    }

    private fun readSidecarFromDirectory(folderPath: String, lrcFileName: String): String? {
        val directFile = File(folderPath, lrcFileName)
        if (directFile.isFile && directFile.canRead() && directFile.length() in 1L..MAX_LRC_BYTES) {
            val content = runCatching { directFile.readText(Charsets.UTF_8) }.getOrNull()
            if (!content.isNullOrBlank()) return content
        }
        val dir = File(folderPath)
        if (!dir.isDirectory || !dir.canRead()) return null
        val matched = dir.listFiles()?.firstOrNull { candidate ->
            candidate.isFile &&
                candidate.canRead() &&
                candidate.name.equals(lrcFileName, ignoreCase = true) &&
                candidate.length() in 1L..MAX_LRC_BYTES
        } ?: return null
        return runCatching { matched.readText(Charsets.UTF_8) }.getOrNull()
    }

    private fun resolveBaseFileName(track: Track): String? {
        val uri = runCatching { Uri.parse(track.uri) }.getOrNull() ?: return null
        val displayName = runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(MediaStore.MediaColumns.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()

        val name = displayName?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment?.takeIf { it.isNotBlank() }
            ?: return null
        val stem = name.substringBeforeLast('.')
        return stem.takeIf { it.isNotBlank() }
    }

    private fun readViaMediaStore(lrcFileName: String, folderPath: String): String? {
        val filesUri = MediaStore.Files.getContentUri("external")
        @Suppress("DEPRECATION")
        val dataColumn = MediaStore.Files.FileColumns.DATA

        return runCatching {
            context.contentResolver.query(
                filesUri,
                arrayOf(
                    MediaStore.Files.FileColumns._ID,
                    dataColumn,
                ),
                "${MediaStore.MediaColumns.DISPLAY_NAME} = ?",
                arrayOf(lrcFileName),
                null,
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
                val dataIdx = cursor.getColumnIndex(dataColumn)
                val normalizedTargetFolder = AudioFileFilter.normalizePath(folderPath)
                while (cursor.moveToNext()) {
                    val path = if (dataIdx >= 0) cursor.getString(dataIdx) else null
                    val parentFolder = path?.let {
                        AudioFileFilter.normalizePath(it.substringBeforeLast('/', ""))
                    }
                    if (parentFolder != null && parentFolder.equals(normalizedTargetFolder, ignoreCase = true)) {
                        val contentUri = ContentUris.withAppendedId(filesUri, cursor.getLong(idIdx))
                        context.contentResolver.openInputStream(contentUri)?.use { stream ->
                            return@runCatching readBoundedUtf8(stream)
                        }
                    }
                }
                null
            }
        }.getOrNull()
    }

    private fun readBoundedUtf8(stream: InputStream): String {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var remaining = MAX_LRC_BYTES.toInt()
        while (remaining > 0) {
            val read = stream.read(buffer, 0, minOf(buffer.size, remaining))
            if (read <= 0) break
            output.write(buffer, 0, read)
            remaining -= read
        }
        return output.toString(Charsets.UTF_8.name())
    }

    companion object {
        private const val MAX_LRC_BYTES = 256L * 1024L
    }
}
