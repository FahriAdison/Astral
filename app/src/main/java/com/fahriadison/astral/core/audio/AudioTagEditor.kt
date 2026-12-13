package com.fahriadison.astral.core.audio

import android.app.RecoverableSecurityException
import android.content.Context
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import com.fahriadison.astral.core.model.AudioContainerFormat
import com.fahriadison.astral.core.model.EditableAudioTags
import com.fahriadison.astral.core.model.TagWriteOutcome
import com.fahriadison.astral.core.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import kotlin.text.Charsets

class AudioTagEditor(
    private val context: Context,
) {
    private val writeMutex = Mutex()

    suspend fun readTags(track: Track): EditableAudioTags = withContext(Dispatchers.IO) {
        val uri = runCatching { Uri.parse(track.uri) }.getOrNull()
        val format = uri?.let { detectContainerFormat(it) } ?: AudioContainerFormat.WAV_OR_OTHER
        val retrieverTags = uri?.let { readViaRetriever(it) } ?: RetrieverFields()
        val rawFallback = uri?.let { readGenreYearFallback(it, format) } ?: RetrieverFields()

        val title = retrieverTags.title?.takeIf { it.isNotBlank() } ?: track.title
        val artist = retrieverTags.artist?.takeIf { it.isNotBlank() } ?: track.artist
        val album = retrieverTags.album?.takeIf { it.isNotBlank() } ?: track.album
        val genre = retrieverTags.genre?.takeIf { it.isNotBlank() } ?: rawFallback.genre.orEmpty()
        val year = normalizeYear(
            retrieverTags.year?.takeIf { it.isNotBlank() } ?: rawFallback.year.orEmpty(),
        )

        val codecLabel = track.audioSpec?.codec?.takeIf { it.isNotBlank() } ?: when (format) {
            AudioContainerFormat.MP3_ID3 -> "MP3"
            AudioContainerFormat.FLAC -> "FLAC"
            AudioContainerFormat.MP4_M4A -> "M4A / AAC"
            AudioContainerFormat.OGG_VORBIS -> "OGG"
            AudioContainerFormat.OGG_OPUS -> "OPUS"
            AudioContainerFormat.WAV_OR_OTHER -> "AUDIO"
        }

        val writable = uri != null && format != AudioContainerFormat.WAV_OR_OTHER
        EditableAudioTags(
            trackId = track.id,
            uri = track.uri,
            title = title,
            artist = artist,
            album = album,
            genre = genre,
            year = year,
            codecLabel = codecLabel,
            containerFormat = format,
            isWritableFormat = writable,
            readError = if (!writable) "Format kontainer ini hanya didukung baca." else null,
        )
    }

    suspend fun writeTags(tags: EditableAudioTags): TagWriteOutcome = withContext(Dispatchers.IO) {
        writeMutex.withLock {
            val cleanTitle = tags.title.trim()
            if (cleanTitle.isEmpty()) {
                return@withLock TagWriteOutcome.Failure("Judul lagu tidak boleh kosong.")
            }
            val cleanArtist = tags.artist.trim().ifEmpty { "Unknown Artist" }
            val cleanAlbum = tags.album.trim().ifEmpty { "Unknown Album" }
            val cleanGenre = tags.genre.trim()
            val cleanYear = tags.year.trim()

            val normalized = tags.copy(
                title = cleanTitle,
                artist = cleanArtist,
                album = cleanAlbum,
                genre = cleanGenre,
                year = cleanYear,
            )

            val uri = runCatching { Uri.parse(normalized.uri) }.getOrNull()
                ?: return@withLock TagWriteOutcome.Failure("URI file tidak valid.")

            if (!normalized.isWritableFormat) {
                return@withLock TagWriteOutcome.Failure("Format ${normalized.codecLabel} belum mendukung edit tag.")
            }

            // Probe scoped-storage write permission before building temp container.
            val permissionIssue = probeWritePermission(uri, normalized)
            if (permissionIssue != null) {
                return@withLock permissionIssue
            }

            val tempFile = File.createTempFile("astral_tag_", ".tmp", context.cacheDir)
            val backupFile = File.createTempFile("astral_tag_bak_", ".tmp", context.cacheDir)
            var preserveBackup = false
            try {
                val backupBytes = context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(backupFile).use { backupOut ->
                        val copied = copyStreamCounted(input, backupOut)
                        backupOut.flush()
                        copied
                    }
                } ?: -1L

                if (backupBytes <= 0L || backupFile.length() != backupBytes) {
                    return@withLock TagWriteOutcome.Failure("Gagal mencadangkan file asli sebelum modifikasi.")
                }

                val rewritten = FileInputStream(backupFile).use { input ->
                    when (normalized.containerFormat) {
                        AudioContainerFormat.MP3_ID3 -> rewriteMp3Id3(input, tempFile, normalized)
                        AudioContainerFormat.FLAC -> rewriteFlac(input, tempFile, normalized)
                        AudioContainerFormat.MP4_M4A -> rewriteMp4(input, tempFile, normalized)
                        AudioContainerFormat.OGG_VORBIS -> rewriteOgg(input, tempFile, normalized, isOpus = false)
                        AudioContainerFormat.OGG_OPUS -> rewriteOgg(input, tempFile, normalized, isOpus = true)
                        AudioContainerFormat.WAV_OR_OTHER -> false
                    }
                }

                if (!rewritten || tempFile.length() <= 0L || !verifyContainerFile(tempFile, normalized.containerFormat)) {
                    return@withLock TagWriteOutcome.Failure("Struktur file audio hasil modifikasi tidak valid.")
                }

                val commitOutcome = writeTempBackToUri(
                    uri = uri,
                    tempFile = tempFile,
                    backupFile = backupFile,
                    format = normalized.containerFormat,
                    pending = normalized,
                    onPreserveBackup = { preserveBackup = true },
                )
                if (commitOutcome != null) {
                    return@withLock commitOutcome
                }

                resolveFilePath(uri)?.let { fsPath ->
                    MediaScannerConnection.scanFile(context, arrayOf(fsPath), null, null)
                }

                TagWriteOutcome.Success(normalized)
            } catch (e: SecurityException) {
                mapSecurityException(uri, e, normalized)
            } catch (t: Throwable) {
                TagWriteOutcome.Failure(t.message ?: "Gagal menulis tag audio.")
            } finally {
                runCatching { tempFile.delete() }
                if (!preserveBackup) {
                    runCatching { backupFile.delete() }
                }
            }
        }
    }

    fun resolveUpdatedFileStats(uriString: String): Pair<Long, Long>? {
        val uri = runCatching { Uri.parse(uriString) }.getOrNull() ?: return null
        val projection = arrayOf(
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_MODIFIED,
        )
        runCatching {
            context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val size = cursor.getLong(0)
                    val mtime = cursor.getLong(1)
                    if (size > 0L && mtime > 0L) return size to mtime
                }
            }
        }
        val path = resolveFilePath(uri)
        if (path != null) {
            val f = File(path)
            if (f.isFile && f.length() > 0L) {
                val mtime = f.lastModified() / 1000L
                if (mtime > 0L) return f.length() to mtime
            }
        }
        return null
    }

    private fun probeWritePermission(uri: Uri, pending: EditableAudioTags): TagWriteOutcome? {
        return try {
            context.contentResolver.openFileDescriptor(uri, "rw")?.close()
                ?: return TagWriteOutcome.Failure("File tidak dapat dibuka untuk ditulis.")
            null
        } catch (e: SecurityException) {
            mapSecurityException(uri, e, pending)
        } catch (_: Exception) {
            null
        }
    }

    private fun writeTempBackToUri(
        uri: Uri,
        tempFile: File,
        backupFile: File,
        format: AudioContainerFormat,
        pending: EditableAudioTags,
        onPreserveBackup: () -> Unit,
    ): TagWriteOutcome? {
        val writeError = streamFileToUri(uri, tempFile, pending)
        if (writeError is TagWriteOutcome.NeedsPermission) {
            return writeError
        }
        val verified = writeError == null && verifyWrittenUri(uri, expectedSize = tempFile.length(), format = format)
        if (verified) {
            return null
        }

        val rollbackError = streamFileToUri(uri, backupFile, pending)
        val restoredOk = rollbackError == null && verifyWrittenUri(uri, expectedSize = backupFile.length(), format = format)
        if (!restoredOk) {
            onPreserveBackup()
            return TagWriteOutcome.Failure(
                "Penulisan tag gagal dan pemulihan otomatis gagal. Cadangan tersimpan di ${backupFile.absolutePath}.",
            )
        }
        return TagWriteOutcome.Failure(
            (writeError as? TagWriteOutcome.Failure)?.message
                ?: "Verifikasi ukuran atau header gagal; isi file asli dipulihkan dari cadangan.",
        )
    }

    private fun streamFileToUri(
        uri: Uri,
        sourceFile: File,
        pending: EditableAudioTags,
    ): TagWriteOutcome? {
        try {
            val expectedLength = sourceFile.length()
            val modes = listOf("rwt", "wt")
            var wroteExact = false
            for (mode in modes) {
                try {
                    context.contentResolver.openOutputStream(uri, mode)?.use { out ->
                        val copied = FileInputStream(sourceFile).use { input ->
                            copyStreamCounted(input, out)
                        }
                        out.flush()
                        wroteExact = copied == expectedLength
                    }
                    if (wroteExact) break
                } catch (sec: SecurityException) {
                    throw sec
                } catch (_: IllegalArgumentException) {
                    // Try fallback mode.
                }
            }
            if (!wroteExact) {
                context.contentResolver.openFileDescriptor(uri, "rw")?.use { pfd ->
                    FileOutputStream(pfd.fileDescriptor).use { out ->
                        out.channel.position(0L)
                        val copied = FileInputStream(sourceFile).use { input ->
                            copyStreamCounted(input, out)
                        }
                        out.flush()
                        out.channel.truncate(copied)
                        wroteExact = copied == expectedLength
                    }
                }
            }
            return if (wroteExact) null else TagWriteOutcome.Failure("Gagal menulis seluruh byte file audio.")
        } catch (e: SecurityException) {
            return mapSecurityException(uri, e, pending)
        } catch (t: Throwable) {
            return TagWriteOutcome.Failure(t.message ?: "Gagal menulis stream file audio.")
        }
    }

    private fun verifyContainerFile(file: File, format: AudioContainerFormat): Boolean {
        return runCatching {
            FileInputStream(file).use { input -> verifyStreamHeader(input, format) }
        }.getOrDefault(false)
    }

    private fun verifyWrittenUri(uri: Uri, expectedSize: Long, format: AudioContainerFormat): Boolean {
        if (expectedSize <= 0L) return false
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val head = ByteArray(12)
                var headLen = 0
                while (headLen < head.size) {
                    val r = stream.read(head, headLen, head.size - headLen)
                    if (r <= 0) break
                    headLen += r
                }
                if (!matchesExpectedMagic(head, headLen, format)) return@use false
                var totalRead = headLen.toLong()
                val buf = ByteArray(65536)
                while (true) {
                    val n = stream.read(buf)
                    if (n <= 0) break
                    totalRead += n
                }
                totalRead == expectedSize
            } ?: false
        }.getOrDefault(false)
    }

    private fun verifyStreamHeader(input: InputStream, format: AudioContainerFormat): Boolean {
        val head = readAtMost(input, 12)
        return matchesExpectedMagic(head, head.size, format)
    }

    private fun matchesExpectedMagic(head: ByteArray, len: Int, format: AudioContainerFormat): Boolean {
        if (len < 4) return false
        return when (format) {
            AudioContainerFormat.MP3_ID3 ->
                head[0] == 'I'.code.toByte() && head[1] == 'D'.code.toByte() && head[2] == '3'.code.toByte()
            AudioContainerFormat.FLAC ->
                head[0] == 'f'.code.toByte() && head[1] == 'L'.code.toByte() &&
                    head[2] == 'a'.code.toByte() && head[3] == 'C'.code.toByte()
            AudioContainerFormat.MP4_M4A ->
                len >= 8 && head[4] == 'f'.code.toByte() && head[5] == 't'.code.toByte() &&
                    head[6] == 'y'.code.toByte() && head[7] == 'p'.code.toByte()
            AudioContainerFormat.OGG_VORBIS, AudioContainerFormat.OGG_OPUS ->
                head[0] == 'O'.code.toByte() && head[1] == 'g'.code.toByte() &&
                    head[2] == 'g'.code.toByte() && head[3] == 'S'.code.toByte()
            AudioContainerFormat.WAV_OR_OTHER -> false
        }
    }

    private fun copyStreamCounted(input: InputStream, output: OutputStream): Long {
        val buf = ByteArray(65536)
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            output.write(buf, 0, n)
            total += n
        }
        return total
    }

    private fun mapSecurityException(
        uri: Uri,
        e: SecurityException,
        pending: EditableAudioTags,
    ): TagWriteOutcome {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val pi = runCatching {
                MediaStore.createWriteRequest(context.contentResolver, listOf(uri))
            }.getOrNull()
            if (pi != null) {
                return TagWriteOutcome.NeedsPermission(pi.intentSender, pending)
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && e is RecoverableSecurityException) {
            return TagWriteOutcome.NeedsPermission(e.userAction.actionIntent.intentSender, pending)
        }
        return TagWriteOutcome.Failure(
            "Aplikasi tidak memiliki izin tulis ke lokasi penyimpanan file ini.",
        )
    }

    private fun resolveFilePath(uri: Uri): String? {
        if (uri.scheme.equals("file", ignoreCase = true)) return uri.path
        @Suppress("DEPRECATION")
        val dataCol = MediaStore.MediaColumns.DATA
        return runCatching {
            context.contentResolver.query(uri, arrayOf(dataCol), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0)?.takeIf { it.isNotBlank() } else null
            }
        }.getOrNull()
    }

    private data class RetrieverFields(
        val title: String? = null,
        val artist: String? = null,
        val album: String? = null,
        val genre: String? = null,
        val year: String? = null,
    )

    private fun readViaRetriever(uri: Uri): RetrieverFields {
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(context, uri)
            RetrieverFields(
                title = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.trim(),
                artist = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.trim(),
                album = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.trim(),
                genre = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE)?.trim(),
                year = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_YEAR)
                    ?: mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE),
            )
        } catch (_: Exception) {
            RetrieverFields()
        } finally {
            runCatching { mmr.release() }
        }
    }

    private fun detectContainerFormat(uri: Uri): AudioContainerFormat {
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val head = ByteArray(128)
                val n = stream.read(head)
                if (n < 4) return@use AudioContainerFormat.WAV_OR_OTHER
                when {
                    head[0] == 'I'.code.toByte() && head[1] == 'D'.code.toByte() && head[2] == '3'.code.toByte() ->
                        AudioContainerFormat.MP3_ID3
                    n >= 2 && (head[0].toInt() and 0xFF) == 0xFF && (head[1].toInt() and 0xE0) == 0xE0 ->
                        AudioContainerFormat.MP3_ID3
                    head[0] == 'f'.code.toByte() && head[1] == 'L'.code.toByte() &&
                        head[2] == 'a'.code.toByte() && head[3] == 'C'.code.toByte() ->
                        AudioContainerFormat.FLAC
                    n >= 8 && head[4] == 'f'.code.toByte() && head[5] == 't'.code.toByte() &&
                        head[6] == 'y'.code.toByte() && head[7] == 'p'.code.toByte() ->
                        AudioContainerFormat.MP4_M4A
                    head[0] == 'O'.code.toByte() && head[1] == 'g'.code.toByte() &&
                        head[2] == 'g'.code.toByte() && head[3] == 'S'.code.toByte() -> {
                        val headerText = String(head, 0, n, Charsets.ISO_8859_1)
                        if (headerText.contains("OpusHead")) AudioContainerFormat.OGG_OPUS else AudioContainerFormat.OGG_VORBIS
                    }
                    else -> AudioContainerFormat.WAV_OR_OTHER
                }
            } ?: AudioContainerFormat.WAV_OR_OTHER
        }.getOrDefault(AudioContainerFormat.WAV_OR_OTHER)
    }

    private fun readGenreYearFallback(uri: Uri, format: AudioContainerFormat): RetrieverFields {
        if (format != AudioContainerFormat.FLAC && format != AudioContainerFormat.OGG_VORBIS && format != AudioContainerFormat.OGG_OPUS) {
            return RetrieverFields()
        }
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                if (format == AudioContainerFormat.FLAC) {
                    val sig = ByteArray(4)
                    if (!readFully(stream, sig, 0, 4)) return@use RetrieverFields()
                    val hdr = ByteArray(4)
                    for (step in 0 until 64) {
                        if (!readFully(stream, hdr, 0, 4)) break
                        val last = (hdr[0].toInt() and 0x80) != 0
                        val type = hdr[0].toInt() and 0x7F
                        val len = readU24BE(hdr, 1)
                        if (len < 0 || len > MAX_METADATA_BYTES) break
                        if (type == 4) {
                            val payload = ByteArray(len)
                            if (readFully(stream, payload, 0, len)) {
                                val map = parseVorbisMap(payload)
                                return@use RetrieverFields(
                                    genre = map["GENRE"],
                                    year = map["DATE"] ?: map["YEAR"],
                                )
                            }
                            break
                        } else if (!skipExact(stream, len.toLong())) {
                            break
                        }
                        if (last) break
                    }
                }
                RetrieverFields()
            } ?: RetrieverFields()
        }.getOrDefault(RetrieverFields())
    }

    private fun normalizeYear(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val match = Regex("""\b(\d{4})\b""").find(trimmed)
        return match?.groupValues?.get(1) ?: trimmed.take(10)
    }

    // --- MP3 ID3v2 Rewriter ---

    private fun rewriteMp3Id3(input: InputStream, dest: File, tags: EditableAudioTags): Boolean {
        val prefix = ByteArray(10)
        val firstRead = readAtMost(input, 10)
        if (firstRead.isEmpty()) return false
        System.arraycopy(firstRead, 0, prefix, 0, firstRead.size)

        val hasId3v2 = firstRead.size == 10 &&
            prefix[0] == 'I'.code.toByte() &&
            prefix[1] == 'D'.code.toByte() &&
            prefix[2] == '3'.code.toByte()

        var majorVersion = 3
        val preservedFrames = ArrayList<Id3Frame>()
        val trailingStream: InputStream

        if (hasId3v2) {
            val major = prefix[3].toInt() and 0xFF
            if (major !in 3..4) return false // Avoid dropping v2.2 frames blindly.
            majorVersion = major
            val flags = prefix[5].toInt() and 0xFF
            val tagSize = readSyncsafeInt(prefix, 6)
            if (tagSize < 0 || tagSize > MAX_METADATA_BYTES) return false
            val body = ByteArray(tagSize)
            if (!readFully(input, body, 0, tagSize)) return false

            var cursor = if ((flags and 0x40) != 0) skipId3ExtHeader(body, major) else 0
            val unsyncTag = (flags and 0x80) != 0
            while (cursor + 10 <= tagSize) {
                if (body[cursor].toInt() == 0) break
                val id = String(body, cursor, 4, Charsets.ISO_8859_1)
                val size = if (major == 4) readSyncsafeInt(body, cursor + 4) else readU32BE(body, cursor + 4)
                val f1 = body[cursor + 8].toInt() and 0xFF
                val f2 = body[cursor + 9].toInt() and 0xFF
                cursor += 10
                if (size <= 0 || cursor + size > tagSize) break
                val rawData = body.copyOfRange(cursor, cursor + size)
                cursor += size
                if (id in REPLACED_ID3_FRAMES) continue
                val cleanData = if (major == 4 && ((f2 and 0x02) != 0 || unsyncTag)) {
                    deUnsync(rawData)
                } else if (major == 3 && unsyncTag) {
                    deUnsync(rawData)
                } else {
                    rawData
                }
                val cleanF2 = if (major == 4) (f2 and 0x02.inv()) else f2
                preservedFrames.add(Id3Frame(id, f1, cleanF2, cleanData))
            }
            trailingStream = input
        } else {
            trailingStream = PrefixedInputStream(firstRead, input)
        }

        val editedFrames = buildId3TextFrames(majorVersion, tags)
        val bodyBytes = serializeId3Body(majorVersion, editedFrames + preservedFrames)

        FileOutputStream(dest).use { out ->
            out.write('I'.code)
            out.write('D'.code)
            out.write('3'.code)
            out.write(majorVersion)
            out.write(0)
            out.write(0)
            out.write(encodeSyncsafeInt(bodyBytes.size))
            out.write(bodyBytes)
            copyStream(trailingStream, out)
        }
        return true
    }

    private data class Id3Frame(val id: String, val f1: Int, val f2: Int, val payload: ByteArray)

    private fun buildId3TextFrames(major: Int, tags: EditableAudioTags): List<Id3Frame> {
        val frames = ArrayList<Id3Frame>()
        fun addText(id: String, value: String) {
            if (value.isBlank()) return
            frames.add(Id3Frame(id, 0, 0, encodeId3TextPayload(major, value)))
        }
        addText("TIT2", tags.title)
        addText("TPE1", tags.artist)
        addText("TALB", tags.album)
        addText("TCON", tags.genre)
        if (tags.year.isNotBlank()) {
            addText(if (major == 4) "TDRC" else "TYER", tags.year)
        }
        return frames
    }

    private fun encodeId3TextPayload(major: Int, text: String): ByteArray {
        val out = ByteArrayOutputStream()
        if (major == 4) {
            out.write(0x03) // UTF-8
            out.write(text.toByteArray(Charsets.UTF_8))
        } else {
            out.write(0x01) // UTF-16 LE with BOM for maximum ID3v2.3 compatibility.
            out.write(0xFF)
            out.write(0xFE)
            out.write(text.toByteArray(Charsets.UTF_16LE))
        }
        return out.toByteArray()
    }

    private fun serializeId3Body(major: Int, frames: List<Id3Frame>): ByteArray {
        val out = ByteArrayOutputStream()
        for (frame in frames) {
            val idBytes = frame.id.toByteArray(Charsets.ISO_8859_1)
            if (idBytes.size != 4) continue
            out.write(idBytes)
            if (major == 4) {
                out.write(encodeSyncsafeInt(frame.payload.size))
            } else {
                out.write(encodeU32BE(frame.payload.size))
            }
            out.write(frame.f1)
            out.write(frame.f2)
            out.write(frame.payload)
        }
        out.write(ByteArray(1024))
        return out.toByteArray()
    }

    // --- FLAC VORBIS_COMMENT Rewriter ---

    private fun rewriteFlac(input: InputStream, dest: File, tags: EditableAudioTags): Boolean {
        val magic = ByteArray(4)
        if (!readFully(input, magic, 0, 4)) return false
        if (magic[0] != 'f'.code.toByte() || magic[1] != 'L'.code.toByte() ||
            magic[2] != 'a'.code.toByte() || magic[3] != 'C'.code.toByte()
        ) {
            return false
        }

        data class FlacBlock(val type: Int, val payload: ByteArray)

        val blocks = ArrayList<FlacBlock>()
        var vendor = "Astral"
        val existingEntries = ArrayList<String>()
        val hdr = ByteArray(4)

        for (step in 0 until 128) {
            if (!readFully(input, hdr, 0, 4)) return false
            val isLast = (hdr[0].toInt() and 0x80) != 0
            val blockType = hdr[0].toInt() and 0x7F
            val len = readU24BE(hdr, 1)
            if (len < 0 || len > MAX_METADATA_BYTES) return false
            val payload = ByteArray(len)
            if (len > 0 && !readFully(input, payload, 0, len)) return false

            when (blockType) {
                1 -> {
                    // Replace old PADDING at the end.
                }
                4 -> {
                    val parsed = parseVorbisCommentEntries(payload)
                    if (parsed != null) {
                        vendor = parsed.first
                        existingEntries.addAll(parsed.second)
                    }
                }
                else -> blocks.add(FlacBlock(blockType, payload))
            }
            if (isLast) break
        }

        if (blocks.isEmpty() || blocks[0].type != 0) return false // STREAMINFO must remain first.
        val commentPayload = buildVorbisCommentPayload(vendor, existingEntries, tags, addFramingBit = false)
        if (commentPayload.size > 0xFFFFFF) return false

        val finalBlocks = ArrayList<FlacBlock>(blocks.size + 2).apply {
            add(blocks[0])
            for (i in 1 until blocks.size) {
                add(blocks[i])
            }
            add(FlacBlock(4, commentPayload))
            add(FlacBlock(1, ByteArray(1024)))
        }

        FileOutputStream(dest).use { out ->
            out.write(magic)
            finalBlocks.forEachIndexed { idx, block ->
                val isLastFlag = if (idx == finalBlocks.lastIndex) 0x80 else 0x00
                out.write(isLastFlag or (block.type and 0x7F))
                out.write(encodeU24BE(block.payload.size))
                out.write(block.payload)
            }
            copyStream(input, out)
        }
        return true
    }

    // --- MP4 / M4A Box Rewriter (moov/udta/meta/ilst + stco/co64 fixup) ---

    private fun rewriteMp4(input: InputStream, dest: File, tags: EditableAudioTags): Boolean {
        val rawAll = readBoundedFileForMp4(input) ?: return false
        val topBoxes = parseMp4Boxes(rawAll, 0, rawAll.size)
        val moovBox = topBoxes.firstOrNull { it.type == "moov" } ?: return false
        val oldMoovStart = moovBox.startOffset
        val oldMoovEnd = moovBox.endOffset

        val newMoovContent = rebuildMp4MoovWithTags(rawAll, moovBox.contentStart, moovBox.endOffset, tags)
        val wrappedMoov = wrapMp4Box("moov", newMoovContent)
        val delta = wrappedMoov.size - (oldMoovEnd - oldMoovStart)

        if (delta != 0) {
            shiftMp4ChunkOffsetsInPlace(wrappedMoov, thresholdOffset = oldMoovEnd.toLong(), delta = delta.toLong())
        }

        FileOutputStream(dest).use { out ->
            out.write(rawAll, 0, oldMoovStart)
            out.write(wrappedMoov)
            if (oldMoovEnd < rawAll.size) {
                out.write(rawAll, oldMoovEnd, rawAll.size - oldMoovEnd)
            }
        }
        return true
    }

    private fun readBoundedFileForMp4(input: InputStream): ByteArray? {
        // Cap in-memory MP4 buffering at 48 MB so large files reject safely instead of causing OOM on 4 GB devices.
        val out = ByteArrayOutputStream()
        val buf = ByteArray(65536)
        var total = 0L
        while (true) {
            val r = input.read(buf)
            if (r <= 0) break
            total += r
            if (total > MAX_IN_MEMORY_MP4_BYTES) return null
            out.write(buf, 0, r)
        }
        return out.toByteArray()
    }

    private data class Mp4Box(
        val type: String,
        val startOffset: Int,
        val contentStart: Int,
        val endOffset: Int,
    )

    private fun parseMp4Boxes(buf: ByteArray, start: Int, end: Int): List<Mp4Box> {
        val list = ArrayList<Mp4Box>()
        var cursor = start
        while (cursor + 8 <= end) {
            val rawSize = readU32BE(buf, cursor).toLong() and 0xFFFF_FFFFL
            val type = String(buf, cursor + 4, 4, Charsets.ISO_8859_1)
            val headerLen = if (rawSize == 1L && cursor + 16 <= end) 16 else 8
            val boxLen = when {
                rawSize == 0L -> (end - cursor).toLong()
                rawSize == 1L && cursor + 16 <= end -> readI64BE(buf, cursor + 8)
                else -> rawSize
            }
            if (boxLen < headerLen || cursor + boxLen > end) break
            val boxEnd = (cursor + boxLen).toInt()
            list.add(Mp4Box(type, cursor, cursor + headerLen, boxEnd))
            cursor = boxEnd
        }
        return list
    }

    private fun rebuildMp4MoovWithTags(
        buf: ByteArray,
        moovStart: Int,
        moovEnd: Int,
        tags: EditableAudioTags,
    ): ByteArray {
        val children = parseMp4Boxes(buf, moovStart, moovEnd)
        val out = ByteArrayOutputStream()
        var wroteUdta = false
        for (child in children) {
            if (child.type == "udta") {
                val udtaContent = rebuildUdtaWithTags(buf, child.contentStart, child.endOffset, tags)
                out.write(wrapMp4Box("udta", udtaContent))
                wroteUdta = true
            } else {
                out.write(buf, child.startOffset, child.endOffset - child.startOffset)
            }
        }
        if (!wroteUdta) {
            out.write(wrapMp4Box("udta", rebuildUdtaWithTags(buf, 0, 0, tags)))
        }
        return out.toByteArray()
    }

    private fun rebuildUdtaWithTags(
        buf: ByteArray,
        start: Int,
        end: Int,
        tags: EditableAudioTags,
    ): ByteArray {
        val children = if (end > start) parseMp4Boxes(buf, start, end) else emptyList()
        val out = ByteArrayOutputStream()
        var wroteMeta = false
        for (child in children) {
            if (child.type == "meta") {
                val metaContent = rebuildMetaWithTags(buf, child.contentStart, child.endOffset, tags)
                out.write(wrapMp4Box("meta", metaContent))
                wroteMeta = true
            } else {
                out.write(buf, child.startOffset, child.endOffset - child.startOffset)
            }
        }
        if (!wroteMeta) {
            out.write(wrapMp4Box("meta", rebuildMetaWithTags(buf, 0, 0, tags)))
        }
        return out.toByteArray()
    }

    private fun rebuildMetaWithTags(
        buf: ByteArray,
        start: Int,
        end: Int,
        tags: EditableAudioTags,
    ): ByteArray {
        val out = ByteArrayOutputStream()
        // `meta` is a FullBox: preserve 4B version/flags if present else zero.
        val flagsStart: Int
        if (end - start >= 4) {
            out.write(buf, start, 4)
            flagsStart = start + 4
        } else {
            out.write(ByteArray(4))
            flagsStart = start
        }
        val children = if (end > flagsStart) parseMp4Boxes(buf, flagsStart, end) else emptyList()
        val hasHdlr = children.any { it.type == "hdlr" }
        var wroteIlst = false
        if (!hasHdlr) {
            out.write(buildDefaultMdirHdlrBox())
        }
        for (child in children) {
            if (child.type == "ilst") {
                val ilstContent = rebuildIlstWithTags(buf, child.contentStart, child.endOffset, tags)
                out.write(wrapMp4Box("ilst", ilstContent))
                wroteIlst = true
            } else {
                out.write(buf, child.startOffset, child.endOffset - child.startOffset)
            }
        }
        if (!wroteIlst) {
            out.write(wrapMp4Box("ilst", rebuildIlstWithTags(buf, 0, 0, tags)))
        }
        return out.toByteArray()
    }

    private fun buildDefaultMdirHdlrBox(): ByteArray {
        val payload = ByteArrayOutputStream().apply {
            write(ByteArray(8)) // version/flags + pre_defined
            write("mdir".toByteArray(Charsets.ISO_8859_1))
            write("appl".toByteArray(Charsets.ISO_8859_1))
            write(ByteArray(13)) // reserved[3] + empty name
        }.toByteArray()
        return wrapMp4Box("hdlr", payload)
    }

    private fun rebuildIlstWithTags(
        buf: ByteArray,
        start: Int,
        end: Int,
        tags: EditableAudioTags,
    ): ByteArray {
        val children = if (end > start) parseMp4Boxes(buf, start, end) else emptyList()
        val out = ByteArrayOutputStream()

        val titleKey = mp4Key('\u00A9', "nam")
        val artistKey = mp4Key('\u00A9', "ART")
        val albumKey = mp4Key('\u00A9', "alb")
        val genreKey = mp4Key('\u00A9', "gen")
        val dayKey = mp4Key('\u00A9', "day")
        val replaced = setOf(titleKey, artistKey, albumKey, genreKey, "gnre", dayKey)

        for (child in children) {
            if (child.type !in replaced) {
                out.write(buf, child.startOffset, child.endOffset - child.startOffset)
            }
        }
        out.write(buildMp4TextTagBox(titleKey, tags.title))
        out.write(buildMp4TextTagBox(artistKey, tags.artist))
        out.write(buildMp4TextTagBox(albumKey, tags.album))
        if (tags.genre.isNotBlank()) out.write(buildMp4TextTagBox(genreKey, tags.genre))
        if (tags.year.isNotBlank()) out.write(buildMp4TextTagBox(dayKey, tags.year))
        return out.toByteArray()
    }

    private fun mp4Key(prefix: Char, tail: String): String {
        val bytes = byteArrayOf(
            prefix.code.toByte(),
            tail[0].code.toByte(),
            tail[1].code.toByte(),
            tail[2].code.toByte(),
        )
        return String(bytes, Charsets.ISO_8859_1)
    }

    private fun buildMp4TextTagBox(atomFourCc: String, value: String): ByteArray {
        val dataBody = ByteArrayOutputStream().apply {
            write(encodeU32BE(1)) // Type indicator 1 = UTF-8
            write(ByteArray(4))   // Locale = 0
            write(value.toByteArray(Charsets.UTF_8))
        }.toByteArray()
        val dataBox = wrapMp4Box("data", dataBody)
        return wrapMp4Box(atomFourCc, dataBox)
    }

    private fun wrapMp4Box(type: String, content: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(content.size + 8)
        out.write(encodeU32BE(content.size + 8))
        out.write(type.toByteArray(Charsets.ISO_8859_1))
        out.write(content)
        return out.toByteArray()
    }

    private fun shiftMp4ChunkOffsetsInPlace(moovBoxBytes: ByteArray, thresholdOffset: Long, delta: Long) {
        if (moovBoxBytes.size < 8) return
        shiftContainerChildren(moovBoxBytes, 8, moovBoxBytes.size, thresholdOffset, delta)
    }

    private fun shiftContainerChildren(
        buf: ByteArray,
        start: Int,
        end: Int,
        thresholdOffset: Long,
        delta: Long,
    ) {
        for (box in parseMp4Boxes(buf, start, end)) {
            when (box.type) {
                "trak", "mdia", "minf", "stbl" -> {
                    shiftContainerChildren(buf, box.contentStart, box.endOffset, thresholdOffset, delta)
                }
                "stco" -> {
                    if (box.endOffset - box.contentStart >= 8) {
                        val count = readU32BE(buf, box.contentStart + 4)
                        var pos = box.contentStart + 8
                        for (i in 0 until count) {
                            if (pos + 4 > box.endOffset) break
                            val oldVal = readU32BE(buf, pos).toLong() and 0xFFFF_FFFFL
                            if (oldVal >= thresholdOffset) {
                                val updated = (oldVal + delta).coerceAtLeast(0L)
                                val encoded = encodeU32BE(updated.toInt())
                                System.arraycopy(encoded, 0, buf, pos, 4)
                            }
                            pos += 4
                        }
                    }
                }
                "co64" -> {
                    if (box.endOffset - box.contentStart >= 8) {
                        val count = readU32BE(buf, box.contentStart + 4)
                        var pos = box.contentStart + 8
                        for (i in 0 until count) {
                            if (pos + 8 > box.endOffset) break
                            val oldVal = readI64BE(buf, pos)
                            if (oldVal >= thresholdOffset) {
                                val updated = (oldVal + delta).coerceAtLeast(0L)
                                writeI64BE(buf, pos, updated)
                            }
                            pos += 8
                        }
                    }
                }
            }
        }
    }

    // --- OGG (Vorbis / Opus) Page Rewriter ---

    private fun rewriteOgg(
        input: InputStream,
        dest: File,
        tags: EditableAudioTags,
        isOpus: Boolean,
    ): Boolean = rewriteOggStream(input = input, dest = dest, tags = tags, isOpus = isOpus)

    // --- Shared VorbisComment + Binary Utilities ---

    private fun parseVorbisMap(payload: ByteArray): Map<String, String> {
        val parsed = parseVorbisCommentEntries(payload) ?: return emptyMap()
        val map = LinkedHashMap<String, String>()
        for (entry in parsed.second) {
            val idx = entry.indexOf('=')
            if (idx > 0) {
                map.putIfAbsent(entry.substring(0, idx).uppercase(), entry.substring(idx + 1).trim())
            }
        }
        return map
    }

    private fun skipId3ExtHeader(body: ByteArray, major: Int): Int {
        if (body.size < 6) return 0
        val extSize = if (major == 4) readSyncsafeInt(body, 0) else readU32BE(body, 0)
        if (extSize <= 0) return 0
        return if (major == 4) extSize.coerceIn(0, body.size) else (extSize + 4).coerceIn(0, body.size)
    }

    private fun deUnsync(bytes: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(bytes.size)
        var i = 0
        while (i < bytes.size) {
            val b = bytes[i]
            out.write(b.toInt() and 0xFF)
            if (b == 0xFF.toByte() && i + 1 < bytes.size && bytes[i + 1] == 0x00.toByte()) {
                i += 2
            } else {
                i++
            }
        }
        return out.toByteArray()
    }

    private fun copyStream(input: InputStream, output: OutputStream) {
        val buf = ByteArray(65536)
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            output.write(buf, 0, n)
        }
    }

    private fun readAtMost(stream: InputStream, count: Int): ByteArray {
        val out = ByteArray(count)
        var total = 0
        while (total < count) {
            val r = stream.read(out, total, count - total)
            if (r <= 0) break
            total += r
        }
        return if (total == count) out else out.copyOf(total)
    }

    private fun skipExact(stream: InputStream, count: Long): Boolean {
        var remaining = count
        val scratch = ByteArray(8192)
        while (remaining > 0L) {
            val skipped = stream.skip(remaining)
            if (skipped > 0L) {
                remaining -= skipped
            } else {
                val read = stream.read(scratch, 0, minOf(scratch.size.toLong(), remaining).toInt())
                if (read < 0) return false
                remaining -= read
            }
        }
        return true
    }

    private fun readSyncsafeInt(bytes: ByteArray, offset: Int): Int {
        return ((bytes[offset].toInt() and 0x7F) shl 21) or
            ((bytes[offset + 1].toInt() and 0x7F) shl 14) or
            ((bytes[offset + 2].toInt() and 0x7F) shl 7) or
            (bytes[offset + 3].toInt() and 0x7F)
    }

    private fun encodeSyncsafeInt(value: Int): ByteArray {
        return byteArrayOf(
            ((value ushr 21) and 0x7F).toByte(),
            ((value ushr 14) and 0x7F).toByte(),
            ((value ushr 7) and 0x7F).toByte(),
            (value and 0x7F).toByte(),
        )
    }

    private fun readU24BE(b: ByteArray, o: Int): Int {
        return ((b[o].toInt() and 0xFF) shl 16) or
            ((b[o + 1].toInt() and 0xFF) shl 8) or
            (b[o + 2].toInt() and 0xFF)
    }

    private fun encodeU24BE(v: Int): ByteArray {
        return byteArrayOf(
            ((v ushr 16) and 0xFF).toByte(),
            ((v ushr 8) and 0xFF).toByte(),
            (v and 0xFF).toByte(),
        )
    }

    private fun readU32BE(b: ByteArray, o: Int): Int {
        return ((b[o].toInt() and 0xFF) shl 24) or
            ((b[o + 1].toInt() and 0xFF) shl 16) or
            ((b[o + 2].toInt() and 0xFF) shl 8) or
            (b[o + 3].toInt() and 0xFF)
    }

    private fun encodeU32BE(v: Int): ByteArray {
        return byteArrayOf(
            ((v ushr 24) and 0xFF).toByte(),
            ((v ushr 16) and 0xFF).toByte(),
            ((v ushr 8) and 0xFF).toByte(),
            (v and 0xFF).toByte(),
        )
    }

    private fun readI64BE(b: ByteArray, o: Int): Long {
        var res = 0L
        for (i in 0 until 8) {
            res = (res shl 8) or (b[o + i].toLong() and 0xFFL)
        }
        return res
    }

    private fun writeI64BE(b: ByteArray, o: Int, v: Long) {
        for (i in 0 until 8) {
            b[o + i] = ((v ushr (56 - i * 8)) and 0xFFL).toByte()
        }
    }

    private class PrefixedInputStream(
        private val prefix: ByteArray,
        private val delegate: InputStream,
    ) : InputStream() {
        private var pos = 0

        override fun read(): Int {
            return if (pos < prefix.size) prefix[pos++].toInt() and 0xFF else delegate.read()
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (pos < prefix.size) {
                val avail = minOf(len, prefix.size - pos)
                System.arraycopy(prefix, pos, b, off, avail)
                pos += avail
                return avail
            }
            return delegate.read(b, off, len)
        }
    }

    companion object {
        private const val MAX_METADATA_BYTES = 16 * 1024 * 1024
        internal const val MAX_IN_MEMORY_MP4_BYTES = 48L * 1024L * 1024L
        internal const val MAX_OGG_PAGE_PAYLOAD = 254 * 255
        private val REPLACED_ID3_FRAMES = setOf("TIT2", "TPE1", "TALB", "TCON", "TYER", "TDRC")
        private val REPLACED_VORBIS_KEYS = setOf("TITLE", "ARTIST", "ALBUM", "GENRE", "DATE", "YEAR")

        private val OGG_CRC_TABLE = IntArray(256) { i ->
            var r = i shl 24
            repeat(8) {
                r = if ((r and 0x8000_0000.toInt()) != 0) (r shl 1) xor 0x04C11DB7 else r shl 1
            }
            r
        }

        private class OggPage(
            val rawHeader: ByteArray,
            val lacing: ByteArray,
            val data: ByteArray,
            val serial: Int,
            val seqNo: Int,
            val granule: Long,
        ) {
            val headerType: Int get() = rawHeader[5].toInt() and 0xFF
        }

        private fun readNextOggPage(input: InputStream): OggPage? {
            val header = ByteArray(27)
            if (!readFully(input, header, 0, 27)) return null
            if (header[0] != 'O'.code.toByte() || header[1] != 'g'.code.toByte() ||
                header[2] != 'g'.code.toByte() || header[3] != 'S'.code.toByte()
            ) {
                return null
            }
            val segCount = header[26].toInt() and 0xFF
            val lacing = ByteArray(segCount)
            if (segCount > 0 && !readFully(input, lacing, 0, segCount)) return null
            val payloadLen = lacing.sumOf { it.toInt() and 0xFF }
            val data = ByteArray(payloadLen)
            if (payloadLen > 0 && !readFully(input, data, 0, payloadLen)) return null
            return OggPage(
                header, lacing, data,
                serial = readU32LE(header, 14),
                seqNo = readU32LE(header, 18),
                granule = readI64LE(header, 6),
            )
        }

        internal fun rewriteOggStream(
            input: InputStream,
            dest: File,
            tags: EditableAudioTags,
            isOpus: Boolean,
        ): Boolean {
            val firstPage = readNextOggPage(input) ?: return false
            val serial = firstPage.serial

            // Collect all pages carrying the comment packet until it terminates (< 255 lacing segment).
            val commentPages = ArrayList<OggPage>()
            val packetBuf = ByteArrayOutputStream()
            var hasTrailingPackets = false
            var pageSeqNext = 1
            var commentFinished = false

            for (pIdx in 0 until 64) {
                val page = readNextOggPage(input) ?: break
                // Multiplexed secondary streams (e.g. embedded cover art) interleaved in the
                // header region are not supported for rewrite — pages consumed here would be
                // lost from the output. Abort safely; the original file stays untouched.
                if (page.serial != serial) {
                    return false
                }
                commentPages.add(page)
                pageSeqNext = page.seqNo + 1

                var dataPos = 0
                for (segIdx in page.lacing.indices) {
                    val len = page.lacing[segIdx].toInt() and 0xFF
                    if (dataPos + len > page.data.size) return false
                    packetBuf.write(page.data, dataPos, len)
                    dataPos += len
                    if (len < 255) {
                        commentFinished = true
                        if (segIdx < page.lacing.lastIndex || dataPos < page.data.size) {
                            hasTrailingPackets = true
                        }
                        // Stop immediately once comment packet terminates so trailing setup/audio packets stay detected.
                        break
                    }
                }
                if (commentFinished) {
                    if (dataPos < page.data.size) {
                        hasTrailingPackets = true
                    }
                    break
                }
            }
            if (!commentFinished || commentPages.isEmpty() || hasTrailingPackets) {
                return false
            }

            val packet = packetBuf.toByteArray()
            val prefixLen = if (isOpus) 8 else 7
            val expectedPrefix = if (isOpus) "OpusTags" else "\u0003vorbis"
            if (packet.size <= prefixLen || String(packet, 0, prefixLen, Charsets.ISO_8859_1) != expectedPrefix) {
                return false
            }

            val commentSlice = packet.copyOfRange(prefixLen, packet.size)
            val parsed = parseVorbisCommentEntries(commentSlice) ?: return false
            val newCommentBody = buildVorbisCommentPayload(
                vendor = parsed.first,
                existingEntries = parsed.second,
                tags = tags,
                addFramingBit = !isOpus,
            )
            val newPacket = ByteArray(prefixLen + newCommentBody.size)
            System.arraycopy(packet, 0, newPacket, 0, prefixLen)
            System.arraycopy(newCommentBody, 0, newPacket, prefixLen, newCommentBody.size)

            val rebuiltPages = packetizeOggPacket(
                packet = newPacket,
                serial = serial,
                startSeqNo = 1,
                granulePos = commentPages.last().granule,
            )
            if (rebuiltPages.isEmpty()) return false
            val nextSeq = 1 + rebuiltPages.size
            val seqDelta = nextSeq - pageSeqNext

            FileOutputStream(dest).use { out ->
                writeOggPageBytes(out, firstPage.rawHeader, firstPage.lacing, firstPage.data)
                for (p in rebuiltPages) {
                    out.write(p)
                }
                while (true) {
                    val page = readNextOggPage(input) ?: break
                    if (seqDelta != 0 && page.serial == serial) {
                        val updatedHeader = page.rawHeader.copyOf()
                        val newSeq = page.seqNo + seqDelta
                        writeU32LE(updatedHeader, 18, newSeq)
                        writeOggPageWithRecomputedCrc(out, updatedHeader, page.lacing, page.data)
                    } else {
                        writeOggPageBytes(out, page.rawHeader, page.lacing, page.data)
                    }
                }
            }
            return true
        }

        internal fun encodeOggPageLacing(chunkLen: Int, isLastChunk: Boolean): ByteArray {
            val lacingOut = ByteArrayOutputStream()
            var r = chunkLen
            while (r >= 255) {
                lacingOut.write(255)
                r -= 255
            }
            if (isLastChunk) {
                lacingOut.write(r)
            }
            val lacing = lacingOut.toByteArray()
            require(lacing.size in 1..255) {
                "OGG lacing segment count overflow: ${lacing.size}"
            }
            return lacing
        }

        internal fun buildOggPageBytesForTest(
            packets: List<ByteArray>,
            serial: Int,
            seqNo: Int,
            granulePos: Long = 0L,
            headerType: Int = 0,
        ): ByteArray {
            val lacingOut = ByteArrayOutputStream()
            val dataOut = ByteArrayOutputStream()
            for (pkt in packets) {
                var r = pkt.size
                while (r >= 255) {
                    lacingOut.write(255)
                    r -= 255
                }
                lacingOut.write(r)
                dataOut.write(pkt)
            }
            val lacing = lacingOut.toByteArray()
            val data = dataOut.toByteArray()
            require(lacing.size <= 255)
            val header = ByteArray(27).apply {
                this[0] = 'O'.code.toByte()
                this[1] = 'g'.code.toByte()
                this[2] = 'g'.code.toByte()
                this[3] = 'S'.code.toByte()
                this[4] = 0
                this[5] = headerType.toByte()
                writeI64LE(this, 6, granulePos)
                writeU32LE(this, 14, serial)
                writeU32LE(this, 18, seqNo)
                this[26] = lacing.size.toByte()
            }
            return ByteArrayOutputStream().apply {
                writeOggPageWithRecomputedCrc(this, header, lacing, data)
            }.toByteArray()
        }

        private fun packetizeOggPacket(
            packet: ByteArray,
            serial: Int,
            startSeqNo: Int,
            granulePos: Long,
        ): List<ByteArray> {
            val pages = ArrayList<ByteArray>()
            var offset = 0
            var seqNo = startSeqNo
            while (true) {
                val remaining = packet.size - offset
                val chunkLen = minOf(remaining, MAX_OGG_PAGE_PAYLOAD)
                val isLastChunk = offset + chunkLen == packet.size
                val continued = offset > 0

                val lacing = encodeOggPageLacing(chunkLen, isLastChunk)
                val header = ByteArray(27).apply {
                    this[0] = 'O'.code.toByte()
                    this[1] = 'g'.code.toByte()
                    this[2] = 'g'.code.toByte()
                    this[3] = 'S'.code.toByte()
                    this[4] = 0
                    this[5] = (if (continued) 0x01 else 0x00).toByte()
                    writeI64LE(this, 6, if (isLastChunk) granulePos else -1L)
                    writeU32LE(this, 14, serial)
                    writeU32LE(this, 18, seqNo++)
                    this[26] = lacing.size.toByte()
                }
                val pageData = packet.copyOfRange(offset, offset + chunkLen)
                val pageBytes = ByteArrayOutputStream()
                writeOggPageWithRecomputedCrc(pageBytes, header, lacing, pageData)
                pages.add(pageBytes.toByteArray())
                offset += chunkLen
                if (isLastChunk) break
            }
            return pages
        }

        private fun writeOggPageBytes(out: OutputStream, header: ByteArray, lacing: ByteArray, data: ByteArray) {
            out.write(header)
            out.write(lacing)
            out.write(data)
        }

        private fun writeOggPageWithRecomputedCrc(
            out: OutputStream,
            header: ByteArray,
            lacing: ByteArray,
            data: ByteArray,
        ) {
            val copyHdr = header.copyOf()
            copyHdr[22] = 0
            copyHdr[23] = 0
            copyHdr[24] = 0
            copyHdr[25] = 0
            var crc = oggCrcUpdate(0, copyHdr)
            crc = oggCrcUpdate(crc, lacing)
            crc = oggCrcUpdate(crc, data)
            writeU32LE(copyHdr, 22, crc)
            writeOggPageBytes(out, copyHdr, lacing, data)
        }

        private fun oggCrcUpdate(initialCrc: Int, data: ByteArray): Int {
            var crc = initialCrc
            for (b in data) {
                val idx = ((crc ushr 24) xor (b.toInt() and 0xFF)) and 0xFF
                crc = (crc shl 8) xor OGG_CRC_TABLE[idx]
            }
            return crc
        }

        private fun parseVorbisCommentEntries(payload: ByteArray): Pair<String, List<String>>? {
            if (payload.size < 8) return null
            var pos = 0
            val vendorLen = readU32LE(payload, pos)
            pos += 4
            if (vendorLen < 0 || pos.toLong() + vendorLen + 4 > payload.size) return null
            val vendor = String(payload, pos, vendorLen, Charsets.UTF_8)
            pos += vendorLen
            val count = readU32LE(payload, pos)
            pos += 4
            if (count < 0 || count > 4096) return null
            val entries = ArrayList<String>(count)
            for (i in 0 until count) {
                if (pos + 4 > payload.size) break
                val len = readU32LE(payload, pos)
                pos += 4
                if (len < 0 || pos.toLong() + len > payload.size) break
                entries.add(String(payload, pos, len, Charsets.UTF_8))
                pos += len
            }
            return vendor to entries
        }

        private fun buildVorbisCommentPayload(
            vendor: String,
            existingEntries: List<String>,
            tags: EditableAudioTags,
            addFramingBit: Boolean,
        ): ByteArray {
            val kept = existingEntries.filter { entry ->
                val eqIdx = entry.indexOf('=')
                if (eqIdx <= 0) return@filter true
                val key = entry.substring(0, eqIdx).trim().uppercase()
                key !in REPLACED_VORBIS_KEYS
            }.toMutableList()

            kept.add(0, "TITLE=${tags.title}")
            kept.add(1, "ARTIST=${tags.artist}")
            kept.add(2, "ALBUM=${tags.album}")
            if (tags.genre.isNotBlank()) kept.add("GENRE=${tags.genre}")
            if (tags.year.isNotBlank()) kept.add("DATE=${tags.year}")

            val vendorBytes = vendor.toByteArray(Charsets.UTF_8)
            val out = ByteArrayOutputStream()
            out.write(encodeU32LE(vendorBytes.size))
            out.write(vendorBytes)
            out.write(encodeU32LE(kept.size))
            for (entry in kept) {
                val bytes = entry.toByteArray(Charsets.UTF_8)
                out.write(encodeU32LE(bytes.size))
                out.write(bytes)
            }
            if (addFramingBit) {
                out.write(0x01)
            }
            return out.toByteArray()
        }

        private fun readFully(stream: InputStream, dst: ByteArray, offset: Int, length: Int): Boolean {
            var rem = length
            var pos = offset
            while (rem > 0) {
                val n = stream.read(dst, pos, rem)
                if (n <= 0) return false
                pos += n
                rem -= n
            }
            return true
        }

        private fun readU32LE(b: ByteArray, o: Int): Int {
            return (b[o].toInt() and 0xFF) or
                ((b[o + 1].toInt() and 0xFF) shl 8) or
                ((b[o + 2].toInt() and 0xFF) shl 16) or
                ((b[o + 3].toInt() and 0xFF) shl 24)
        }

        private fun encodeU32LE(v: Int): ByteArray {
            return byteArrayOf(
                (v and 0xFF).toByte(),
                ((v ushr 8) and 0xFF).toByte(),
                ((v ushr 16) and 0xFF).toByte(),
                ((v ushr 24) and 0xFF).toByte(),
            )
        }

        private fun writeU32LE(b: ByteArray, o: Int, v: Int) {
            b[o] = (v and 0xFF).toByte()
            b[o + 1] = ((v ushr 8) and 0xFF).toByte()
            b[o + 2] = ((v ushr 16) and 0xFF).toByte()
            b[o + 3] = ((v ushr 24) and 0xFF).toByte()
        }

        private fun readI64LE(b: ByteArray, o: Int): Long {
            var res = 0L
            for (i in 7 downTo 0) {
                res = (res shl 8) or (b[o + i].toLong() and 0xFFL)
            }
            return res
        }

        private fun writeI64LE(b: ByteArray, o: Int, v: Long) {
            for (i in 0 until 8) {
                b[o + i] = ((v ushr (i * 8)) and 0xFFL).toByte()
            }
        }
    }
}
