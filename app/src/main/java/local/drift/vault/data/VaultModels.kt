package local.drift.vault.data

enum class MediaKind {
    PHOTO,
    VIDEO,
    FILE
}

enum class SortOrder(val label: String) {
    NEWEST("Newest"),
    OLDEST("Oldest"),
    NAME("Name"),
    SIZE("Largest")
}

data class VaultAlbum(
    val id: String,
    val name: String,
    val createdAt: Long
)

data class VaultItem(
    val id: String,
    val name: String,
    val mimeType: String,
    val kind: MediaKind,
    val sizeBytes: Long,
    val width: Int,
    val height: Int,
    val durationMs: Long,
    val addedAt: Long,
    val isFavorite: Boolean = false,
    val albumId: String? = null
) {
    fun formattedDuration(): String {
        if (durationMs <= 0L) return "0:00"
        val totalSeconds = durationMs / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            "%d:%02d:%02d".format(hours, minutes, seconds)
        } else {
            "%d:%02d".format(minutes, seconds)
        }
    }

    fun formattedSize(): String = formatBytes(sizeBytes)
}

fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return "%.1f KB".format(kb)
    val mb = kb / 1024.0
    if (mb < 1024) return "%.1f MB".format(mb)
    val gb = mb / 1024.0
    return "%.2f GB".format(gb)
}

data class ImportProgress(
    val current: Int,
    val total: Int,
    val currentFileName: String,
    val bytesProcessed: Long,
    val bytesTotal: Long
)

data class VaultDownloadRecord(
    val id: String,
    val fileName: String,
    val mimeType: String,
    val url: String,
    val bytesDownloaded: Long,
    val totalBytes: Long,
    val completed: Boolean,
    val failed: Boolean = false,
    val error: String? = null,
    val vaultItemId: String? = null,
    val timestamp: Long = System.currentTimeMillis()
)
