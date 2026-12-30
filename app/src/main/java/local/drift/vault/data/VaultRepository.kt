package local.drift.vault.data

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import local.drift.vault.crypto.VaultCrypto
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.util.UUID

/**
 * Manages encrypted photos, videos, thumbnails, albums, and metadata index.
 *
 * Disk layout (all inside app-private `filesDir/vault/`):
 * - `media/<id>.dvlt`   -> chunked AES-256-GCM encrypted original media
 * - `thumbs/<id>.dvlt`  -> chunked AES-256-GCM encrypted JPEG thumbnail
 * - `index.dvlt`        -> encrypted JSON metadata (names, albums, favorites, durations, sizes)
 *
 * Plaintext thumbnails and photos are decoded strictly into in-memory Bitmaps
 * and cached in an [LruCache] that is wiped instantly when the app locks.
 */
class VaultRepository(
    private val context: Context,
    val crypto: VaultCrypto
) {
    private val vaultDir = File(context.filesDir, "vault").apply { mkdirs() }
    private val mediaDir = File(vaultDir, "media").apply { mkdirs() }
    private val thumbsDir = File(vaultDir, "thumbs").apply { mkdirs() }
    private val indexFile = File(vaultDir, "index.dvlt")

    private val mutex = Mutex()

    private val _items = MutableStateFlow<List<VaultItem>>(emptyList())
    val items: StateFlow<List<VaultItem>> = _items.asStateFlow()

    private val _albums = MutableStateFlow<List<VaultAlbum>>(emptyList())
    val albums: StateFlow<List<VaultAlbum>> = _albums.asStateFlow()

    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    private val _downloads = MutableStateFlow<List<VaultDownloadRecord>>(emptyList())
    val downloads: StateFlow<List<VaultDownloadRecord>> = _downloads.asStateFlow()

    // In-memory thumbnail cache (up to ~16 MiB), cleared immediately when locked.
    private val thumbCache = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    fun mediaFileFor(id: String): File = File(mediaDir, "$id.dvlt")
    private fun thumbFileFor(id: String): File = File(thumbsDir, "$id.dvlt")

    fun clearMemoryCaches() {
        thumbCache.evictAll()
    }

    suspend fun loadIndex() = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (!indexFile.exists()) {
                _items.value = emptyList()
                _albums.value = emptyList()
                _loaded.value = true
                return@withLock
            }
            runCatching {
                val json = String(crypto.decryptBytes(indexFile), Charsets.UTF_8)
                val root = JSONObject(json)
                val albumsArr = root.optJSONArray("albums") ?: JSONArray()
                val loadedAlbums = buildList {
                    for (i in 0 until albumsArr.length()) {
                        val o = albumsArr.getJSONObject(i)
                        add(
                            VaultAlbum(
                                id = o.getString("id"),
                                name = o.getString("name"),
                                createdAt = o.optLong("createdAt", System.currentTimeMillis())
                            )
                        )
                    }
                }
                val itemsArr = root.optJSONArray("items") ?: JSONArray()
                val loadedItems = buildList {
                    for (i in 0 until itemsArr.length()) {
                        val o = itemsArr.getJSONObject(i)
                        val id = o.getString("id")
                        if (!mediaFileFor(id).exists()) continue
                        add(
                            VaultItem(
                                id = id,
                                name = o.optString("name", "Media"),
                                mimeType = o.optString("mimeType", "application/octet-stream"),
                                kind = when (o.optString("kind")) {
                                    MediaKind.VIDEO.name -> MediaKind.VIDEO
                                    MediaKind.FILE.name -> MediaKind.FILE
                                    else -> MediaKind.PHOTO
                                },
                                sizeBytes = o.optLong("sizeBytes", 0L),
                                width = o.optInt("width", 0),
                                height = o.optInt("height", 0),
                                durationMs = o.optLong("durationMs", 0L),
                                addedAt = o.optLong("addedAt", System.currentTimeMillis()),
                                isFavorite = o.optBoolean("isFavorite", false),
                                albumId = o.optString("albumId", "").ifBlank { null }
                            )
                        )
                    }
                }
                _albums.value = loadedAlbums
                _items.value = loadedItems
            }
            _loaded.value = true
        }
    }

    private fun persistIndexLocked() {
        val root = JSONObject()
        val albumsArr = JSONArray()
        for (a in _albums.value) {
            albumsArr.put(
                JSONObject()
                    .put("id", a.id)
                    .put("name", a.name)
                    .put("createdAt", a.createdAt)
            )
        }
        val itemsArr = JSONArray()
        for (item in _items.value) {
            itemsArr.put(
                JSONObject()
                    .put("id", item.id)
                    .put("name", item.name)
                    .put("mimeType", item.mimeType)
                    .put("kind", item.kind.name)
                    .put("sizeBytes", item.sizeBytes)
                    .put("width", item.width)
                    .put("height", item.height)
                    .put("durationMs", item.durationMs)
                    .put("addedAt", item.addedAt)
                    .put("isFavorite", item.isFavorite)
                    .put("albumId", item.albumId ?: "")
            )
        }
        root.put("albums", albumsArr)
        root.put("items", itemsArr)
        crypto.encryptBytes(root.toString().toByteArray(Charsets.UTF_8), indexFile)
    }

    suspend fun createAlbum(name: String): VaultAlbum = withContext(Dispatchers.IO) {
        val clean = name.trim().ifEmpty { "Untitled" }
        val album = VaultAlbum(
            id = UUID.randomUUID().toString(),
            name = clean,
            createdAt = System.currentTimeMillis()
        )
        mutex.withLock {
            _albums.value = _albums.value + album
            persistIndexLocked()
        }
        album
    }

    suspend fun deleteAlbum(albumId: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            _albums.value = _albums.value.filterNot { it.id == albumId }
            _items.value = _items.value.map {
                if (it.albumId == albumId) it.copy(albumId = null) else it
            }
            persistIndexLocked()
        }
    }

    suspend fun toggleFavorite(itemIds: Set<String>) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val allFav = _items.value.filter { it.id in itemIds }.all { it.isFavorite }
            val nextFav = !allFav
            _items.value = _items.value.map {
                if (it.id in itemIds) it.copy(isFavorite = nextFav) else it
            }
            persistIndexLocked()
        }
    }

    suspend fun moveToAlbum(itemIds: Set<String>, albumId: String?) = withContext(Dispatchers.IO) {
        mutex.withLock {
            _items.value = _items.value.map {
                if (it.id in itemIds) it.copy(albumId = albumId) else it
            }
            persistIndexLocked()
        }
    }

    suspend fun deleteItems(itemIds: Set<String>) = withContext(Dispatchers.IO) {
        mutex.withLock {
            for (id in itemIds) {
                mediaFileFor(id).delete()
                thumbFileFor(id).delete()
                thumbCache.remove(id)
            }
            _items.value = _items.value.filterNot { it.id in itemIds }
            persistIndexLocked()
        }
    }

    suspend fun importUris(
        uris: List<Uri>,
        albumId: String?,
        onProgress: (ImportProgress) -> Unit
    ): Int = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val imported = mutableListOf<VaultItem>()

        uris.forEachIndexed { index, uri ->
            val meta = queryUriMeta(resolver, uri)
            val kind = when {
                meta.mimeType.startsWith("video/") -> MediaKind.VIDEO
                meta.mimeType.startsWith("image/") -> MediaKind.PHOTO
                else -> MediaKind.FILE
            }
            val isVideo = kind == MediaKind.VIDEO
            val isPhoto = kind == MediaKind.PHOTO
            val id = UUID.randomUUID().toString()
            val outMedia = mediaFileFor(id)
            val outThumb = thumbFileFor(id)

            var width = 0
            var height = 0
            var durationMs = 0L
            var actualSize = meta.sizeBytes

            val stagingFile: File? = if (actualSize <= 0L) {
                val tmp = File(context.cacheDir, "import_$id.tmp")
                resolver.openInputStream(uri)?.use { src ->
                    FileOutputStream(tmp).use { dst -> src.copyTo(dst, 64 * 1024) }
                } ?: return@forEachIndexed
                actualSize = tmp.length()
                tmp
            } else null

            try {
                onProgress(
                    ImportProgress(
                        current = index + 1,
                        total = uris.size,
                        currentFileName = meta.displayName,
                        bytesProcessed = 0L,
                        bytesTotal = actualSize
                    )
                )

                val inputStream = if (stagingFile != null) {
                    FileInputStream(stagingFile)
                } else {
                    resolver.openInputStream(uri)
                } ?: return@forEachIndexed

                inputStream.use { stream ->
                    crypto.encryptStream(
                        input = stream,
                        outputFile = outMedia,
                        plaintextLength = actualSize,
                        onProgress = { written, total ->
                            onProgress(
                                ImportProgress(
                                    current = index + 1,
                                    total = uris.size,
                                    currentFileName = meta.displayName,
                                    bytesProcessed = written,
                                    bytesTotal = total
                                )
                            )
                        }
                    )
                }

                // Extract thumbnail & dimensions (in-memory only, then encrypt thumbnail)
                val thumbResult = when {
                    isVideo -> extractVideoThumbnail(resolver, uri, stagingFile)
                    isPhoto -> extractPhotoThumbnail(resolver, uri, stagingFile)
                    else -> null
                }

                if (thumbResult != null) {
                    width = thumbResult.width
                    height = thumbResult.height
                    durationMs = thumbResult.durationMs
                    val baos = ByteArrayOutputStream()
                    thumbResult.bitmap.compress(Bitmap.CompressFormat.JPEG, 82, baos)
                    val thumbBytes = baos.toByteArray()
                    crypto.encryptBytes(thumbBytes, outThumb)
                    thumbCache.put(id, thumbResult.bitmap)
                }

                val item = VaultItem(
                    id = id,
                    name = meta.displayName,
                    mimeType = meta.mimeType,
                    kind = kind,
                    sizeBytes = actualSize,
                    width = width,
                    height = height,
                    durationMs = durationMs,
                    addedAt = System.currentTimeMillis(),
                    isFavorite = false,
                    albumId = albumId
                )
                imported.add(item)
            } catch (e: Exception) {
                outMedia.delete()
                outThumb.delete()
                thumbCache.remove(id)
            } finally {
                stagingFile?.let {
                    if (it.exists()) {
                        it.delete()
                    }
                }
            }
        }

        if (imported.isNotEmpty()) {
            mutex.withLock {
                _items.value = imported + _items.value
                persistIndexLocked()
            }
        }
        imported.size
    }

    /**
     * Encrypts a browser download stream directly into the Vault.
     * NEVER writes to public Downloads, Pictures, Movies, or MediaStore.
     *
     * For known Content-Length, streams straight into `.dvlt` with zero plaintext on disk.
     * For unknown length <= 8 MiB, buffers in RAM so zero plaintext touches disk.
     * For larger unknown-length streams, spools strictly to app-private cacheDir, encrypts
     * immediately, and deletes the temp file in `finally`.
     */
    suspend fun ingestBrowserDownload(
        url: String,
        suggestedName: String,
        mimeType: String,
        contentLength: Long,
        inputStream: InputStream,
        albumId: String? = null
    ): VaultItem? = withContext(Dispatchers.IO) {
        val dlId = UUID.randomUUID().toString()
        val cleanMime = mimeType.substringBefore(';').trim().ifBlank { "application/octet-stream" }
        val kind = inferKind(cleanMime, suggestedName)
        val itemId = UUID.randomUUID().toString()
        val outMedia = mediaFileFor(itemId)
        val outThumb = thumbFileFor(itemId)

        upsertDownload(
            VaultDownloadRecord(
                id = dlId,
                fileName = suggestedName,
                mimeType = cleanMime,
                url = url,
                bytesDownloaded = 0L,
                totalBytes = contentLength.coerceAtLeast(-1L),
                completed = false
            )
        )

        var ramBytes: ByteArray? = null
        var tempFile: File? = null
        var lastProgressEmitMs = 0L

        fun emitProgress(bytes: Long, total: Long) {
            val now = android.os.SystemClock.elapsedRealtime()
            if (now - lastProgressEmitMs >= 120L || (total > 0L && bytes >= total)) {
                lastProgressEmitMs = now
                updateDownload(dlId) {
                    it.copy(bytesDownloaded = bytes, totalBytes = total)
                }
            }
        }

        try {
            val actualSize: Long
            if (contentLength > 0L) {
                crypto.encryptStream(
                    input = inputStream.buffered(128 * 1024),
                    outputFile = outMedia,
                    plaintextLength = contentLength,
                    onProgress = { written, total -> emitProgress(written, total) }
                )
                actualSize = contentLength
            } else {
                // Unknown Content-Length: keep <= 8 MiB in RAM; spill larger streams to private temp then shred.
                val limitRam = 8 * 1024 * 1024
                val baos = ByteArrayOutputStream(128 * 1024)
                val buf = ByteArray(128 * 1024)
                var totalRead = 0L
                var spilled: FileOutputStream? = null

                while (true) {
                    val n = inputStream.read(buf)
                    if (n < 0) break
                    if (spilled == null && totalRead + n <= limitRam) {
                        baos.write(buf, 0, n)
                    } else {
                        if (spilled == null) {
                            val f = File(context.cacheDir, "dl_$itemId.tmp")
                            tempFile = f
                            spilled = FileOutputStream(f)
                            if (baos.size() > 0) {
                                spilled.write(baos.toByteArray())
                                baos.reset()
                            }
                        }
                        spilled.write(buf, 0, n)
                    }
                    totalRead += n
                    emitProgress(totalRead, -1L)
                }
                spilled?.flush()
                spilled?.close()

                actualSize = totalRead
                if (actualSize <= 0L) {
                    throw IllegalStateException("Empty download")
                }

                if (tempFile != null) {
                    FileInputStream(tempFile!!).buffered(64 * 1024).use { fis ->
                        crypto.encryptStream(fis, outMedia, actualSize)
                    }
                } else {
                    val bytes = baos.toByteArray()
                    ramBytes = bytes
                    crypto.encryptBytes(bytes, outMedia)
                }
            }

            // Detect real image mime from magic bytes if server sent octet-stream
            val finalMime = resolveFinalMime(cleanMime, suggestedName, outMedia)
            val finalKind = inferKind(finalMime, suggestedName)

            var width = 0
            var height = 0
            var durationMs = 0L

            // Build encrypted thumbnail strictly in memory
            val thumbResult: ThumbResult? = when (finalKind) {
                MediaKind.PHOTO -> {
                    val bytes = ramBytes ?: runCatching {
                        if (actualSize <= 24 * 1024 * 1024) crypto.decryptBytes(outMedia) else null
                    }.getOrNull()
                    if (bytes != null) extractPhotoThumbnailFromBytes(bytes) else null
                }
                MediaKind.VIDEO -> {
                    val bytes = if (actualSize <= 24 * 1024 * 1024) ramBytes else null
                    when {
                        tempFile != null && tempFile!!.exists() -> extractVideoThumbnail(context.contentResolver, Uri.EMPTY, tempFile)
                        bytes != null -> {
                            // Briefly extract first frame then immediately delete temp
                            val vtmp = File(context.cacheDir, "vthumb_$itemId.tmp")
                            try {
                                FileOutputStream(vtmp).use { it.write(bytes) }
                                extractVideoThumbnail(context.contentResolver, Uri.EMPTY, vtmp)
                            } finally {
                                vtmp.delete()
                            }
                        }
                        else -> extractVideoThumbnailFromVault(outMedia, finalMime)
                    }
                }
                MediaKind.FILE -> null
            }

            if (thumbResult != null) {
                width = thumbResult.width
                height = thumbResult.height
                durationMs = thumbResult.durationMs
                val tBaos = ByteArrayOutputStream()
                thumbResult.bitmap.compress(Bitmap.CompressFormat.JPEG, 82, tBaos)
                crypto.encryptBytes(tBaos.toByteArray(), outThumb)
                thumbCache.put(itemId, thumbResult.bitmap)
            }

            val finalName = ensureExtension(suggestedName, finalMime, forceImageMime = finalMime.startsWith("image/"))
            val item = VaultItem(
                id = itemId,
                name = finalName,
                mimeType = finalMime,
                kind = finalKind,
                sizeBytes = actualSize,
                width = width,
                height = height,
                durationMs = durationMs,
                addedAt = System.currentTimeMillis(),
                isFavorite = false,
                albumId = albumId
            )

            mutex.withLock {
                _items.value = listOf(item) + _items.value
                persistIndexLocked()
            }

            updateDownload(dlId) {
                it.copy(
                    fileName = finalName,
                    mimeType = finalMime,
                    bytesDownloaded = actualSize,
                    totalBytes = actualSize,
                    completed = true,
                    vaultItemId = itemId
                )
            }
            item
        } catch (e: Exception) {
            outMedia.delete()
            outThumb.delete()
            thumbCache.remove(itemId)
            updateDownload(dlId) {
                it.copy(completed = false, failed = true, error = e.message ?: "Download failed")
            }
            null
        } finally {
            ramBytes?.fill(0)
            tempFile?.let { f ->
                if (f.exists()) f.delete()
            }
            runCatching { inputStream.close() }
        }
    }

    fun clearCompletedDownloads() {
        _downloads.value = _downloads.value.filterNot { it.completed || it.failed }
    }

    private fun upsertDownload(record: VaultDownloadRecord) {
        _downloads.value = listOf(record) + _downloads.value.filterNot { it.id == record.id }
    }

    private fun updateDownload(id: String, transform: (VaultDownloadRecord) -> VaultDownloadRecord) {
        _downloads.value = _downloads.value.map { if (it.id == id) transform(it) else it }
    }

    private fun inferKind(mime: String, name: String): MediaKind {
        val m = mime.lowercase()
        val n = name.lowercase()
        return when {
            m.startsWith("image/") -> MediaKind.PHOTO
            m.startsWith("video/") -> MediaKind.VIDEO
            n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png") ||
                n.endsWith(".webp") || n.endsWith(".gif") || n.endsWith(".bmp") ||
                n.endsWith(".avif") || n.endsWith(".heic") -> MediaKind.PHOTO
            n.endsWith(".mp4") || n.endsWith(".webm") || n.endsWith(".mkv") ||
                n.endsWith(".mov") || n.endsWith(".m4v") || n.endsWith(".avi") -> MediaKind.VIDEO
            else -> MediaKind.FILE
        }
    }

    private fun resolveFinalMime(currentMime: String, name: String, encFile: File): String {
        if (currentMime.startsWith("image/") || currentMime.startsWith("video/")) return currentMime
        val header = runCatching {
            crypto.openRandomAccessReader(encFile).use { r ->
                val buf = ByteArray(16)
                val n = r.readAt(0, buf, 0, buf.size)
                if (n > 0) buf.copyOf(n) else ByteArray(0)
            }
        }.getOrDefault(ByteArray(0))

        if (header.size >= 12) {
            if (header[0] == 0xFF.toByte() && header[1] == 0xD8.toByte() && header[2] == 0xFF.toByte()) {
                return "image/jpeg"
            }
            if (header[0] == 0x89.toByte() && header[1] == 0x50.toByte() && header[2] == 0x4E.toByte() && header[3] == 0x47.toByte()) {
                return "image/png"
            }
            if (header[0] == 'G'.code.toByte() && header[1] == 'I'.code.toByte() && header[2] == 'F'.code.toByte()) {
                return "image/gif"
            }
            if (header[0] == 'R'.code.toByte() && header[1] == 'I'.code.toByte() && header[8] == 'W'.code.toByte() && header[9] == 'E'.code.toByte()) {
                return "image/webp"
            }
            if (header[4] == 'f'.code.toByte() && header[5] == 't'.code.toByte() && header[6] == 'y'.code.toByte() && header[7] == 'p'.code.toByte()) {
                return "video/mp4"
            }
        }
        val lower = name.lowercase()
        return when {
            lower.endsWith(".jpg") || lower.endsWith(".jpeg") -> "image/jpeg"
            lower.endsWith(".png") -> "image/png"
            lower.endsWith(".webp") -> "image/webp"
            lower.endsWith(".gif") -> "image/gif"
            lower.endsWith(".mp4") -> "video/mp4"
            lower.endsWith(".webm") -> "video/webm"
            lower.endsWith(".mkv") -> "video/x-matroska"
            lower.endsWith(".pdf") -> "application/pdf"
            lower.endsWith(".zip") -> "application/zip"
            else -> currentMime
        }
    }

    private fun ensureExtension(name: String, mime: String, forceImageMime: Boolean = false): String {
        val m = mime.lowercase()
        val ext = when (m) {
            "image/jpeg" -> ".jpg"
            "image/png" -> ".png"
            "image/webp" -> ".webp"
            "image/gif" -> ".gif"
            "image/avif" -> ".avif"
            "image/bmp" -> ".bmp"
            "image/heic" -> ".heic"
            "image/heif" -> ".heif"
            "image/svg+xml" -> ".svg"
            "video/mp4" -> ".mp4"
            "video/webm" -> ".webm"
            "video/x-matroska" -> ".mkv"
            "audio/mpeg" -> ".mp3"
            "audio/ogg" -> ".ogg"
            "application/pdf" -> ".pdf"
            "application/zip" -> ".zip"
            else -> ""
        }

        val lastDot = name.lastIndexOf('.')
        val existingExt = if (lastDot > 0) name.substring(lastDot).lowercase() else ""
        val hasValidLengthExt = existingExt.length in 3..6

        if (forceImageMime && ext.isNotEmpty()) {
            val matching = when (m) {
                "image/jpeg" -> existingExt == ".jpg" || existingExt == ".jpeg" || existingExt == ".jfif"
                else -> existingExt == ext
            }
            if (matching) return name
            val base = if (hasValidLengthExt) name.substring(0, lastDot) else name
            return base + ext
        }

        if (hasValidLengthExt) return name
        return name + ext
    }

    private fun extractPhotoThumbnailFromBytes(bytes: ByteArray): ThumbResult? = runCatching {
        val orientation = runCatching {
            ExifInterface(ByteArrayInputStream(bytes)).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val sample = calculateSampleSize(bounds.outWidth, bounds.outHeight, 512)
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
        val rotated = applyExifOrientation(decoded, orientation)
        ThumbResult(
            bitmap = rotated,
            width = bounds.outWidth.coerceAtLeast(rotated.width),
            height = bounds.outHeight.coerceAtLeast(rotated.height)
        )
    }.getOrNull()

    private fun extractVideoThumbnailFromVault(encFile: File, mime: String): ThumbResult? {
        val retriever = MediaMetadataRetriever()
        return runCatching {
            val reader = crypto.openRandomAccessReader(encFile)
            retriever.setDataSource(object : android.media.MediaDataSource() {
                override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
                    return reader.readAt(position, buffer, offset, size)
                }

                override fun getSize(): Long = reader.plaintextLength
                override fun close() = reader.close()
            })
            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull() ?: 0
            val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull() ?: 0
            val frame = retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: retriever.getFrameAtTime(0L)
                ?: return null
            val scaled = scaleDownBitmap(frame, 512)
            ThumbResult(bitmap = scaled, width = width, height = height, durationMs = duration)
        }.getOrNull().also {
            runCatching { retriever.release() }
        }
    }

    suspend fun loadThumbnail(item: VaultItem): Bitmap? = withContext(Dispatchers.IO) {
        thumbCache.get(item.id)?.let { return@withContext it }
        val file = thumbFileFor(item.id)
        if (!file.exists()) return@withContext null
        runCatching {
            val bytes = crypto.decryptBytes(file)
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            if (bmp != null) {
                thumbCache.put(item.id, bmp)
            }
            bmp
        }.getOrNull()
    }

    suspend fun loadFullPhoto(item: VaultItem, maxDimension: Int = 2560): Bitmap? =
        withContext(Dispatchers.IO) {
            val file = mediaFileFor(item.id)
            if (!file.exists()) return@withContext null
            runCatching {
                val bytes = crypto.decryptBytes(file)
                val orientation = runCatching {
                    ExifInterface(bytes.inputStream()).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL
                    )
                }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                val sample = calculateSampleSize(bounds.outWidth, bounds.outHeight, maxDimension)
                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return@runCatching null
                applyExifOrientation(decoded, orientation)
            }.getOrNull()
        }

    suspend fun exportItemToUri(item: VaultItem, destUri: Uri): Boolean =
        withContext(Dispatchers.IO) {
            val file = mediaFileFor(item.id)
            if (!file.exists()) return@withContext false
            runCatching {
                context.contentResolver.openOutputStream(destUri)?.use { out ->
                    crypto.decryptToStream(file, out)
                    true
                } ?: false
            }.getOrDefault(false)
        }

    private data class UriMeta(val displayName: String, val mimeType: String, val sizeBytes: Long)
    private data class ThumbResult(
        val bitmap: Bitmap,
        val width: Int,
        val height: Int,
        val durationMs: Long = 0L
    )

    private fun queryUriMeta(resolver: ContentResolver, uri: Uri): UriMeta {
        var name = "Media_${System.currentTimeMillis()}"
        var size = -1L
        val mime = resolver.getType(uri) ?: "image/jpeg"
        runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (nameIdx >= 0) cursor.getString(nameIdx)?.let { name = it }
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) size = cursor.getLong(sizeIdx)
                    }
                }
        }
        return UriMeta(name, mime, size)
    }

    private fun extractPhotoThumbnail(
        resolver: ContentResolver,
        uri: Uri,
        stagingFile: File?
    ): ThumbResult? = runCatching {
        val orientation = runCatching {
            (if (stagingFile != null) FileInputStream(stagingFile) else resolver.openInputStream(uri))
                ?.use {
                    ExifInterface(it).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL
                    )
                } ?: ExifInterface.ORIENTATION_NORMAL
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        (if (stagingFile != null) FileInputStream(stagingFile) else resolver.openInputStream(uri))
            ?.use { BitmapFactory.decodeStream(it, null, bounds) }

        val sample = calculateSampleSize(bounds.outWidth, bounds.outHeight, 512)
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = (if (stagingFile != null) FileInputStream(stagingFile) else resolver.openInputStream(uri))
            ?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
        val rotated = applyExifOrientation(decoded, orientation)
        val w = if (orientation == ExifInterface.ORIENTATION_ROTATE_90 || orientation == ExifInterface.ORIENTATION_ROTATE_270)
            bounds.outHeight else bounds.outWidth
        val h = if (orientation == ExifInterface.ORIENTATION_ROTATE_90 || orientation == ExifInterface.ORIENTATION_ROTATE_270)
            bounds.outWidth else bounds.outHeight
        ThumbResult(bitmap = rotated, width = w.coerceAtLeast(rotated.width), height = h.coerceAtLeast(rotated.height))
    }.getOrNull()

    private fun extractVideoThumbnail(
        resolver: ContentResolver,
        uri: Uri,
        stagingFile: File?
    ): ThumbResult? {
        val retriever = MediaMetadataRetriever()
        return runCatching {
            if (stagingFile != null) {
                retriever.setDataSource(stagingFile.absolutePath)
            } else {
                retriever.setDataSource(context, uri)
            }
            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull() ?: 0
            val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull() ?: 0
            val frame = retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: retriever.getFrameAtTime(0L)
                ?: return null
            val scaled = scaleDownBitmap(frame, 512)
            ThumbResult(bitmap = scaled, width = width, height = height, durationMs = duration)
        }.getOrNull().also {
            runCatching { retriever.release() }
        }
    }

    private fun calculateSampleSize(width: Int, height: Int, maxDim: Int): Int {
        var sample = 1
        val largest = maxOf(width, height)
        if (largest <= 0) return 1
        while (largest / sample > maxDim * 2) {
            sample *= 2
        }
        return sample
    }

    private fun scaleDownBitmap(source: Bitmap, maxDim: Int): Bitmap {
        val largest = maxOf(source.width, source.height)
        if (largest <= maxDim) return source
        val ratio = maxDim.toFloat() / largest.toFloat()
        val targetW = (source.width * ratio).toInt().coerceAtLeast(1)
        val targetH = (source.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, targetW, targetH, true).also {
            if (it !== source) source.recycle()
        }
    }

    private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            else -> return bitmap
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true).also {
            if (it !== bitmap) bitmap.recycle()
        }
    }

    fun totalStorageBytes(): Long {
        val mediaBytes = mediaDir.listFiles()?.sumOf { it.length() } ?: 0L
        val thumbBytes = thumbsDir.listFiles()?.sumOf { it.length() } ?: 0L
        val idxBytes = if (indexFile.exists()) indexFile.length() else 0L
        return mediaBytes + thumbBytes + idxBytes
    }
}
