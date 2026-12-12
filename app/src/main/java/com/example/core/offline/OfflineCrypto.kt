package com.example.core.offline

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.security.SecureRandom
import java.util.Arrays
import java.util.Base64
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import javax.inject.Inject
import javax.inject.Singleton

data class WrappedContentKey(
    val ivBase64: String,
    val cipherBase64: String
)

data class ChunkAuthBinding(
    val lessonId: Long,
    val contentVersion: String,
    val accountId: String,
    val deviceId: String
) {
    fun keyWrapAad(): ByteArray {
        return "amarstudy:keywrap:v1|acct=$accountId|dev=$deviceId|lesson=$lessonId|ver=$contentVersion"
            .toByteArray(StandardCharsets.UTF_8)
    }

    fun chunkAad(chunkIndex: Int): ByteArray {
        return "amarstudy:chunk:v1|acct=$accountId|dev=$deviceId|lesson=$lessonId|ver=$contentVersion|idx=$chunkIndex"
            .toByteArray(StandardCharsets.UTF_8)
    }
}

interface ContentKeyWrapper {
    fun generateFreshContentKey(): ByteArray
    fun wrapKey(rawDek: ByteArray, binding: ChunkAuthBinding): WrappedContentKey
    fun unwrapKey(wrapped: WrappedContentKey, binding: ChunkAuthBinding): ByteArray
}

@Singleton
class AndroidKeystoreKeyWrapper @Inject constructor() : ContentKeyWrapper {

    private val secureRandom = SecureRandom()

    override fun generateFreshContentKey(): ByteArray {
        val key = ByteArray(DEK_BYTES)
        secureRandom.nextBytes(key)
        return key
    }

    override fun wrapKey(rawDek: ByteArray, binding: ChunkAuthBinding): WrappedContentKey {
        require(rawDek.size == DEK_BYTES) { "Content key must be 256 bits." }
        val masterKey = getOrCreateMasterKey()
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, masterKey)
        cipher.updateAAD(binding.keyWrapAad())
        val encrypted = cipher.doFinal(rawDek)
        val iv = cipher.iv
        return WrappedContentKey(
            ivBase64 = Base64.getEncoder().encodeToString(iv),
            cipherBase64 = Base64.getEncoder().encodeToString(encrypted)
        )
    }

    override fun unwrapKey(wrapped: WrappedContentKey, binding: ChunkAuthBinding): ByteArray {
        val masterKey = getOrCreateMasterKey()
        val iv = Base64.getDecoder().decode(wrapped.ivBase64)
        val ciphertext = Base64.getDecoder().decode(wrapped.cipherBase64)
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, masterKey, GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.updateAAD(binding.keyWrapAad())
        return cipher.doFinal(ciphertext)
    }

    @Synchronized
    private fun getOrCreateMasterKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(MASTER_KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                keyGenerator.init(buildKeyGenSpec(useStrongBox = true))
                return keyGenerator.generateKey()
            } catch (_: StrongBoxUnavailableException) {
                // Fall back cleanly to TEE/Keystore when hardware StrongBox is not present.
            } catch (_: Exception) {
                // Fall back cleanly to standard Android Keystore spec.
            }
        }
        keyGenerator.init(buildKeyGenSpec(useStrongBox = false))
        return keyGenerator.generateKey()
    }

    private fun buildKeyGenSpec(useStrongBox: Boolean): KeyGenParameterSpec {
        val builder = KeyGenParameterSpec.Builder(
            MASTER_KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)

        if (useStrongBox && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            builder.setIsStrongBoxBacked(true)
        }
        return builder.build()
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val MASTER_KEY_ALIAS = "amarstudy_offline_master_key_v1"
        private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        const val DEK_BYTES = 32
    }
}

/**
 * Authenticated chunked AES-256-GCM framing format for seekable offline playback.
 *
 * Each chunk index `i` is stored at deterministic file offset `i * maxFrameBytes(chunkSize)`:
 *   [4-byte big-endian plaintextLength][12-byte unique nonce][ciphertext + 16-byte GCM tag]
 *
 * AAD authenticates accountId, deviceId, lessonId, contentVersion, and chunkIndex, ensuring
 * corrupted bytes, truncated chunks, swapped chunks, or cross-lesson/cross-account copies fail
 * verification before any plaintext leaves the decryption buffer.
 */
object ChunkedMediaCipher {

    const val DEFAULT_CHUNK_SIZE = 256 * 1024 // 256 KiB plaintext
    const val LENGTH_PREFIX_BYTES = 4
    const val GCM_NONCE_BYTES = 12
    const val GCM_TAG_BYTES = 16
    const val GCM_TAG_BITS = 128
    const val FRAME_HEADER_BYTES = LENGTH_PREFIX_BYTES + GCM_NONCE_BYTES
    private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"

    private val secureRandom = SecureRandom()

    fun maxFrameBytes(chunkSize: Int): Int {
        require(chunkSize > 0) { "chunkSize must be positive" }
        return FRAME_HEADER_BYTES + chunkSize + GCM_TAG_BYTES
    }

    fun chunkFileOffset(chunkIndex: Int, chunkSize: Int): Long {
        require(chunkIndex >= 0) { "chunkIndex must be non-negative" }
        return chunkIndex.toLong() * maxFrameBytes(chunkSize).toLong()
    }

    fun encryptedFrameSize(plaintextLength: Int): Int {
        require(plaintextLength >= 0) { "plaintextLength must be non-negative" }
        return FRAME_HEADER_BYTES + plaintextLength + GCM_TAG_BYTES
    }

    fun encryptChunk(
        dek: ByteArray,
        plaintext: ByteArray,
        plaintextLength: Int,
        chunkIndex: Int,
        binding: ChunkAuthBinding
    ): ByteArray {
        require(dek.size == AndroidKeystoreKeyWrapper.DEK_BYTES) { "DEK must be 256 bits" }
        require(plaintextLength in 1..plaintext.size) { "Invalid plaintextLength=$plaintextLength" }

        val nonce = ByteArray(GCM_NONCE_BYTES)
        secureRandom.nextBytes(nonce)

        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(dek, "AES"),
            GCMParameterSpec(GCM_TAG_BITS, nonce)
        )
        cipher.updateAAD(binding.chunkAad(chunkIndex))
        val cipherAndTag = cipher.doFinal(plaintext, 0, plaintextLength)

        val frame = ByteArray(FRAME_HEADER_BYTES + cipherAndTag.size)
        ByteBuffer.wrap(frame, 0, LENGTH_PREFIX_BYTES).putInt(plaintextLength)
        System.arraycopy(nonce, 0, frame, LENGTH_PREFIX_BYTES, GCM_NONCE_BYTES)
        System.arraycopy(cipherAndTag, 0, frame, FRAME_HEADER_BYTES, cipherAndTag.size)
        return frame
    }

    /**
     * Authenticates and decrypts a framed chunk into a newly allocated or verified buffer.
     * Throws [AEADBadTagException] or [IOException] if corrupted, truncated, or chunk-swapped.
     */
    fun decryptChunk(
        dek: ByteArray,
        frameBytes: ByteArray,
        frameLength: Int,
        chunkIndex: Int,
        chunkSize: Int,
        binding: ChunkAuthBinding
    ): ByteArray {
        require(dek.size == AndroidKeystoreKeyWrapper.DEK_BYTES) { "DEK must be 256 bits" }
        if (frameLength < FRAME_HEADER_BYTES + GCM_TAG_BYTES) {
            throw IOException("Corrupted offline chunk $chunkIndex: frame too small ($frameLength bytes).")
        }

        val declaredPlaintextLen = ByteBuffer.wrap(frameBytes, 0, LENGTH_PREFIX_BYTES).int
        if (declaredPlaintextLen <= 0 || declaredPlaintextLen > chunkSize) {
            throw IOException("Corrupted offline chunk $chunkIndex: invalid declared length $declaredPlaintextLen.")
        }
        val expectedFrameLen = encryptedFrameSize(declaredPlaintextLen)
        if (frameLength < expectedFrameLen) {
            throw IOException("Truncated offline chunk $chunkIndex: expected $expectedFrameLen bytes, got $frameLength.")
        }

        val nonce = frameBytes.copyOfRange(LENGTH_PREFIX_BYTES, FRAME_HEADER_BYTES)
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(dek, "AES"),
            GCMParameterSpec(GCM_TAG_BITS, nonce)
        )
        cipher.updateAAD(binding.chunkAad(chunkIndex))

        val cipherLen = declaredPlaintextLen + GCM_TAG_BYTES
        val plaintext = cipher.doFinal(frameBytes, FRAME_HEADER_BYTES, cipherLen)
        if (plaintext.size != declaredPlaintextLen) {
            Arrays.fill(plaintext, 0)
            throw AEADBadTagException("Decrypted length mismatch for chunk $chunkIndex.")
        }
        return plaintext
    }
}

/**
 * Bounded-memory random-access reader for chunked AES-256-GCM files.
 * Decrypts only the single chunk needed for the requested byte range and authenticates
 * every chunk before exposing bytes to Media3 ExoPlayer.
 */
class EncryptedChunkFileReader(
    file: File,
    private val rawDek: ByteArray,
    private val chunkSize: Int,
    private val totalPlaintextBytes: Long,
    private val binding: ChunkAuthBinding
) : Closeable {

    private val raf = RandomAccessFile(file, "r")
    private val maxFrameBytes = ChunkedMediaCipher.maxFrameBytes(chunkSize)
    private val frameScratch = ByteArray(maxFrameBytes)
    private var cachedChunkIndex: Int = -1
    private var cachedPlaintext: ByteArray? = null
    private var closed = false

    @Synchronized
    fun readAt(
        plaintextOffset: Long,
        target: ByteArray,
        targetOffset: Int,
        requestedLength: Int
    ): Int {
        if (closed) throw IOException("EncryptedChunkFileReader is already closed.")
        if (requestedLength <= 0) return 0
        if (plaintextOffset >= totalPlaintextBytes) return -1

        val available = (totalPlaintextBytes - plaintextOffset).coerceAtMost(requestedLength.toLong()).toInt()
        if (available <= 0) return -1

        val chunkIndex = (plaintextOffset / chunkSize.toLong()).toInt()
        val offsetWithinChunk = (plaintextOffset % chunkSize.toLong()).toInt()

        val chunkPlaintext = loadAndAuthenticateChunk(chunkIndex)
        if (offsetWithinChunk >= chunkPlaintext.size) {
            return -1
        }
        val toCopy = (chunkPlaintext.size - offsetWithinChunk).coerceAtMost(available)
        System.arraycopy(chunkPlaintext, offsetWithinChunk, target, targetOffset, toCopy)
        return toCopy
    }

    private fun loadAndAuthenticateChunk(chunkIndex: Int): ByteArray {
        val existing = cachedPlaintext
        if (cachedChunkIndex == chunkIndex && existing != null) {
            return existing
        }

        // Wipe previous cached plaintext before loading the next chunk to keep plaintext memory bounded.
        existing?.let { Arrays.fill(it, 0) }
        cachedPlaintext = null
        cachedChunkIndex = -1

        val fileOffset = ChunkedMediaCipher.chunkFileOffset(chunkIndex, chunkSize)
        val fileLen = raf.length()
        if (fileOffset >= fileLen) {
            throw IOException("Chunk $chunkIndex offset $fileOffset beyond ciphertext length $fileLen.")
        }

        val toRead = (fileLen - fileOffset).coerceAtMost(maxFrameBytes.toLong()).toInt()
        raf.seek(fileOffset)
        var totalRead = 0
        while (totalRead < toRead) {
            val n = raf.read(frameScratch, totalRead, toRead - totalRead)
            if (n <= 0) break
            totalRead += n
        }

        val decrypted = ChunkedMediaCipher.decryptChunk(
            dek = rawDek,
            frameBytes = frameScratch,
            frameLength = totalRead,
            chunkIndex = chunkIndex,
            chunkSize = chunkSize,
            binding = binding
        )
        cachedChunkIndex = chunkIndex
        cachedPlaintext = decrypted
        return decrypted
    }

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        cachedPlaintext?.let { Arrays.fill(it, 0) }
        cachedPlaintext = null
        cachedChunkIndex = -1
        Arrays.fill(frameScratch, 0)
        Arrays.fill(rawDek, 0)
        raf.close()
    }
}
