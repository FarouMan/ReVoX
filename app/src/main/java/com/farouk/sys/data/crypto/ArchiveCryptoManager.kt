package com.farouk.sys.data.crypto

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.farouk.sys.core.model.EncryptionMetadata
import java.io.InputStream
import java.io.OutputStream
import java.security.KeyStore
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ArchiveCryptoManager @Inject constructor() {

    companion object {
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val KEYSTORE_ALIAS = "backup6_passphrase_wrapper_v1"
        private const val AES_GCM = "AES/GCM/NoPadding"
        private const val PBKDF2_ALGO = "PBKDF2WithHmacSHA256"
        private const val KEY_LENGTH_BITS = 256
        private const val SALT_BYTES = 16
        private const val IV_BYTES = 12
        private const val GCM_TAG_BITS = 128
        private const val PBKDF2_ITERATIONS = 120_000
        private const val VERIFIER_PLAINTEXT = "BACKUP6_KEY_OK_V1"
    }

    private val random = SecureRandom()

    data class DerivedKeySession(
        val secretKey: SecretKeySpec,
        val metadata: EncryptionMetadata
    )

    fun createSession(password: CharArray): DerivedKeySession {
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val key = deriveKey(password, salt, PBKDF2_ITERATIONS)

        val iv = ByteArray(IV_BYTES).also(random::nextBytes)
        val cipher = Cipher.getInstance(AES_GCM).apply {
            init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        }
        val verifierCipher = cipher.doFinal(VERIFIER_PLAINTEXT.toByteArray(Charsets.UTF_8))

        val metadata = EncryptionMetadata(
            enabled = true,
            algorithm = AES_GCM,
            kdf = PBKDF2_ALGO,
            iterations = PBKDF2_ITERATIONS,
            saltBase64 = Base64.getEncoder().encodeToString(salt),
            verifierCipherBase64 = Base64.getEncoder().encodeToString(verifierCipher),
            verifierIvBase64 = Base64.getEncoder().encodeToString(iv)
        )
        return DerivedKeySession(key, metadata)
    }

    fun unlockSession(password: CharArray, metadata: EncryptionMetadata): SecretKeySpec {
        require(metadata.enabled) { "Archive is not encrypted" }
        val salt = Base64.getDecoder().decode(requireNotNull(metadata.saltBase64))
        val verifierCipher = Base64.getDecoder().decode(requireNotNull(metadata.verifierCipherBase64))
        val verifierIv = Base64.getDecoder().decode(requireNotNull(metadata.verifierIvBase64))

        val key = deriveKey(password, salt, metadata.iterations)
        val cipher = Cipher.getInstance(AES_GCM).apply {
            init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, verifierIv))
        }
        val plain = String(cipher.doFinal(verifierCipher), Charsets.UTF_8)
        check(plain == VERIFIER_PLAINTEXT) { "Invalid archive password" }
        return key
    }

    fun encryptBytes(plain: ByteArray, key: SecretKeySpec): ByteArray {
        val iv = ByteArray(IV_BYTES).also(random::nextBytes)
        val cipher = Cipher.getInstance(AES_GCM).apply {
            init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        }
        val encrypted = cipher.doFinal(plain)
        return iv + encrypted
    }

    fun decryptBytes(payloadWithIv: ByteArray, key: SecretKeySpec): ByteArray {
        require(payloadWithIv.size > IV_BYTES) { "Corrupted encrypted entry" }
        val iv = payloadWithIv.copyOfRange(0, IV_BYTES)
        val cipherBytes = payloadWithIv.copyOfRange(IV_BYTES, payloadWithIv.size)
        val cipher = Cipher.getInstance(AES_GCM).apply {
            init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        }
        return cipher.doFinal(cipherBytes)
    }

    fun wrapEncryptStream(output: OutputStream, key: SecretKeySpec): OutputStream {
        val iv = ByteArray(IV_BYTES).also(random::nextBytes)
        output.write(iv)
        val cipher = Cipher.getInstance(AES_GCM).apply {
            init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        }
        return CipherOutputStream(output, cipher)
    }

    fun wrapDecryptStream(input: InputStream, key: SecretKeySpec): InputStream {
        val iv = ByteArray(IV_BYTES)
        var offset = 0
        while (offset < IV_BYTES) {
            val read = input.read(iv, offset, IV_BYTES - offset)
            if (read <= 0) error("Truncated IV in encrypted entry")
            offset += read
        }
        val cipher = Cipher.getInstance(AES_GCM).apply {
            init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        }
        return CipherInputStream(input, cipher)
    }

    fun sealPassphraseWithKeystore(passphrase: String): Pair<String, String> {
        val key = getOrCreateKeystoreWrapperKey()
        val cipher = Cipher.getInstance(AES_GCM).apply {
            init(Cipher.ENCRYPT_MODE, key)
        }
        val encrypted = cipher.doFinal(passphrase.toByteArray(Charsets.UTF_8))
        return Base64.getEncoder().encodeToString(encrypted) to
            Base64.getEncoder().encodeToString(cipher.iv)
    }

    fun unsealPassphraseWithKeystore(cipherBase64: String, ivBase64: String): String {
        val key = getOrCreateKeystoreWrapperKey()
        val iv = Base64.getDecoder().decode(ivBase64)
        val cipher = Cipher.getInstance(AES_GCM).apply {
            init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        }
        return String(cipher.doFinal(Base64.getDecoder().decode(cipherBase64)), Charsets.UTF_8)
    }

    private fun deriveKey(password: CharArray, salt: ByteArray, iterations: Int): SecretKeySpec {
        val factory = SecretKeyFactory.getInstance(PBKDF2_ALGO)
        val spec = PBEKeySpec(password, salt, iterations, KEY_LENGTH_BITS)
        val encoded = factory.generateSecret(spec).encoded
        return SecretKeySpec(encoded, "AES")
    }

    private fun getOrCreateKeystoreWrapperKey(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = ks.getKey(KEYSTORE_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEYSTORE_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(KEY_LENGTH_BITS)
                .build()
        )
        return generator.generateKey()
    }
}
