package local.drift.vault.crypto

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import java.io.File
import java.io.FileNotFoundException

/**
 * Custom Media3 [DataSource] that streams and seeks directly inside encrypted `.dvlt`
 * video files using chunked AES-256-GCM decryption in memory.
 *
 * ZERO plaintext video data is ever written to disk or cacheDir.
 */
@UnstableApi
class VaultDataSource(
    private val vaultCrypto: VaultCrypto,
    private val resolveFile: (id: String) -> File?
) : BaseDataSource(/* isNetwork = */ false) {

    companion object {
        const val SCHEME = "dvlt"

        fun uriFor(itemId: String): Uri = Uri.Builder()
            .scheme(SCHEME)
            .authority("media")
            .appendPath(itemId)
            .build()
    }

    private var currentUri: Uri? = null
    private var reader: VaultCrypto.RandomAccessVaultReader? = null
    private var position: Long = 0L
    private var bytesRemaining: Long = C.LENGTH_UNSET.toLong()
    private var opened = false

    override fun open(dataSpec: DataSpec): Long {
        val uri = dataSpec.uri
        currentUri = uri
        val itemId = uri.lastPathSegment
            ?: throw FileNotFoundException("Missing vault item ID in URI: $uri")
        val file = resolveFile(itemId)
            ?: throw FileNotFoundException("Encrypted vault file not found for ID: $itemId")
        if (!file.exists()) {
            throw FileNotFoundException("Encrypted vault file missing on disk: $itemId")
        }

        transferInitializing(dataSpec)
        val r = vaultCrypto.openRandomAccessReader(file)
        reader = r
        position = dataSpec.position
        if (position > r.plaintextLength) {
            r.close()
            reader = null
            throw androidx.media3.datasource.DataSourceException(
                androidx.media3.common.PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE
            )
        }
        val available = r.plaintextLength - position
        bytesRemaining = if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
            minOf(dataSpec.length, available)
        } else {
            available
        }
        opened = true
        transferStarted(dataSpec)
        return bytesRemaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT
        val r = reader ?: return C.RESULT_END_OF_INPUT
        val toRead = minOf(length.toLong(), bytesRemaining).toInt()
        val read = r.readAt(position, buffer, offset, toRead)
        if (read <= 0) return C.RESULT_END_OF_INPUT
        position += read
        bytesRemaining -= read
        bytesTransferred(read)
        return read
    }

    override fun getUri(): Uri? = currentUri

    override fun close() {
        currentUri = null
        try {
            reader?.close()
        } finally {
            reader = null
            if (opened) {
                opened = false
                transferEnded()
            }
        }
    }

    class Factory(
        private val vaultCrypto: VaultCrypto,
        private val resolveFile: (id: String) -> File?
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource = VaultDataSource(vaultCrypto, resolveFile)
    }
}
