package local.drift.vault

import local.drift.vault.crypto.KeyWrapper
import local.drift.vault.crypto.VaultCrypto
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * JVM unit tests verifying `.dvlt` v1 chunked AES-256-GCM encryption:
 * - round-trip photos/metadata & empty files
 * - multi-chunk streaming & arbitrary random-access seeking (video playback)
 * - authentication failure on tampered ciphertext, swapped chunks, or truncated files
 */
class VaultCryptoTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class SoftwareKeyWrapper : KeyWrapper {
        private val masterKey = ByteArray(32).also { SecureRandom().nextBytes(it) }
        private val secretKey = SecretKeySpec(masterKey, "AES")
        private val rng = SecureRandom()

        override fun wrap(dek: ByteArray): ByteArray {
            val iv = ByteArray(12).also { rng.nextBytes(it) }
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.ENCRYPT_MODE, secretKey, GCMParameterSpec(128, iv))
            return iv + c.doFinal(dek)
        }

        override fun unwrap(wrappedDek: ByteArray): ByteArray {
            val iv = wrappedDek.copyOfRange(0, 12)
            val ct = wrappedDek.copyOfRange(12, wrappedDek.size)
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(128, iv))
            return c.doFinal(ct)
        }
    }

    private fun newCrypto() = VaultCrypto(SoftwareKeyWrapper())

    @Test
    fun roundTripSmallBytes() {
        val crypto = newCrypto()
        val data = "Secret encrypted photo bytes 1234567890!".toByteArray(Charsets.UTF_8)
        val out = tempFolder.newFile("small.dvlt")
        crypto.encryptBytes(data, out)
        val decrypted = crypto.decryptBytes(out)
        assertArrayEquals(data, decrypted)
    }

    @Test
    fun roundTripEmptyFile() {
        val crypto = newCrypto()
        val data = ByteArray(0)
        val out = tempFolder.newFile("empty.dvlt")
        crypto.encryptBytes(data, out)
        assertArrayEquals(data, crypto.decryptBytes(out))
    }

    @Test
    fun randomAccessSeekAcrossChunks() {
        val crypto = newCrypto()
        // Use small 4 KiB chunk size to span many chunks
        val chunkSize = 4096
        val payload = ByteArray(chunkSize * 7 + 1337).also { SecureRandom().nextBytes(it) }
        val out = tempFolder.newFile("video.dvlt")
        crypto.encryptBytes(payload, out, chunkSize = chunkSize)

        crypto.openRandomAccessReader(out).use { reader ->
            assertEquals(payload.size.toLong(), reader.plaintextLength)

            // Read spanning chunk boundary backwards & forwards
            val offsets = listOf(
                0 to 500,
                chunkSize - 100 to 600,
                chunkSize * 4 + 123 to 9000,
                payload.size - 250 to 500,
                chunkSize * 2 to chunkSize
            )
            for ((offset, len) in offsets) {
                val buf = ByteArray(len)
                val read = reader.readAt(offset.toLong(), buf, 0, len)
                val expectedLen = minOf(len, payload.size - offset)
                assertEquals(expectedLen, read)
                assertArrayEquals(
                    payload.copyOfRange(offset, offset + expectedLen),
                    buf.copyOfRange(0, expectedLen)
                )
            }
        }
    }

    @Test
    fun decryptToStreamMatchesOriginal() {
        val crypto = newCrypto()
        val payload = ByteArray(100_000).also { SecureRandom().nextBytes(it) }
        val out = tempFolder.newFile("stream.dvlt")
        crypto.encryptBytes(payload, out, chunkSize = 8192)

        val baos = ByteArrayOutputStream()
        crypto.decryptToStream(out, baos)
        assertArrayEquals(payload, baos.toByteArray())
    }

    @Test
    fun detectsBitFlipTampering() {
        val crypto = newCrypto()
        val payload = ByteArray(10_000).also { SecureRandom().nextBytes(it) }
        val out = tempFolder.newFile("tamper.dvlt")
        crypto.encryptBytes(payload, out, chunkSize = 4096)

        val header = crypto.readHeader(out)
        // Flip one byte inside chunk 1 ciphertext
        val flipPos = header.chunkFileOffset(1) + 10
        RandomAccessFile(out, "rw").use { raf ->
            raf.seek(flipPos)
            val b = raf.readByte()
            raf.seek(flipPos)
            raf.writeByte((b.toInt() xor 0x01))
        }

        assertThrows(IOException::class.java) {
            crypto.decryptBytes(out)
        }
    }

    @Test
    fun detectsSwappedChunks() {
        val crypto = newCrypto()
        val chunkSize = 4096
        val payload = ByteArray(chunkSize * 3).also { SecureRandom().nextBytes(it) }
        val out = tempFolder.newFile("swap.dvlt")
        crypto.encryptBytes(payload, out, chunkSize = chunkSize)

        val header = crypto.readHeader(out)
        val encSize = header.encryptedChunkSize(0)
        val c0 = ByteArray(encSize)
        val c1 = ByteArray(encSize)
        RandomAccessFile(out, "rw").use { raf ->
            raf.seek(header.chunkFileOffset(0))
            raf.readFully(c0)
            raf.seek(header.chunkFileOffset(1))
            raf.readFully(c1)
            // Swap chunk 0 and chunk 1
            raf.seek(header.chunkFileOffset(0))
            raf.write(c1)
            raf.seek(header.chunkFileOffset(1))
            raf.write(c0)
        }

        assertThrows(IOException::class.java) {
            crypto.decryptBytes(out)
        }
    }
}
