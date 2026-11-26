package com.fahriadison.astral.core.audio

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import com.fahriadison.astral.core.model.LyricLine
import com.fahriadison.astral.core.model.Track
import com.fahriadison.astral.core.source.AudioFileFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream

class LocalLyricsLoader(
    private val context: Context,
) {

    suspend fun loadSidecarLrc(track: Track): List<LyricLine> = withContext(Dispatchers.IO) {
        val baseName = resolveBaseFileName(track) ?: return@withContext emptyList()
        val lrcFileName = "$baseName.lrc"

        val directFile = File(track.folderPath, lrcFileName)
        if (directFile.isFile && directFile.canRead() && directFile.length() in 1L..MAX_LRC_BYTES) {
            val content = runCatching { directFile.readText(Charsets.UTF_8) }.getOrNull()
            if (!content.isNullOrBlank()) {
                return@withContext LrcParser.parse(content)
            }
        }

        val mediaStoreContent = readViaMediaStore(lrcFileName, track.folderPath)
        if (!mediaStoreContent.isNullOrBlank()) {
            return@withContext LrcParser.parse(mediaStoreContent)
        }
        emptyList()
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

        val name = displayName?.takeIf { it.isNotBlank() } ?: return null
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
