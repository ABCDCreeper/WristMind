package com.wristmind.app.data.config

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.ProviderException
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

interface SecretCipher {
    fun encrypt(plain: String): String
    fun decrypt(encoded: String): String
}

/**
 * Encrypts sensitive configuration values with AndroidKeyStore AES/GCM/NoPadding,
 * falling back to reversible local obfuscation when vendor API 30 Keystore fails.
 */
class AndroidKeystoreCipher(
    private val keyAlias: String = DEFAULT_KEY_ALIAS
) : SecretCipher {

    override fun encrypt(plain: String): String {
        if (plain.isEmpty()) return ""
        return try {
            val secretKey = getOrCreateSecretKey()
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, secretKey)
            val iv = cipher.iv
            val ciphertext = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
            val payload = ByteArray(1 + iv.size + ciphertext.size)
            payload[0] = iv.size.toByte()
            iv.copyInto(payload, destinationOffset = 1)
            ciphertext.copyInto(payload, destinationOffset = 1 + iv.size)
            ENC_PREFIX + Base64.getEncoder().encodeToString(payload)
        } catch (_: GeneralSecurityException) {
            obfuscate(plain)
        } catch (_: ProviderException) {
            obfuscate(plain)
        }
    }

    override fun decrypt(encoded: String): String {
        if (encoded.isEmpty()) return ""
        return when {
            encoded.startsWith(ENC_PREFIX) -> decryptAesGcm(encoded.removePrefix(ENC_PREFIX))
            encoded.startsWith(OBF_PREFIX) -> deobfuscate(encoded.removePrefix(OBF_PREFIX))
            else -> encoded
        }
    }

    private fun decryptAesGcm(base64Payload: String): String {
        return try {
            val payload = Base64.getDecoder().decode(base64Payload)
            if (payload.isEmpty()) return ""
            val ivLength = payload[0].toInt() and 0xFF
            if (ivLength <= 0 || payload.size <= 1 + ivLength) return ""
            val iv = payload.copyOfRange(1, 1 + ivLength)
            val ciphertext = payload.copyOfRange(1 + ivLength, payload.size)
            val secretKey = getExistingSecretKey() ?: return ""
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        } catch (_: GeneralSecurityException) {
            ""
        } catch (_: ProviderException) {
            ""
        } catch (_: IllegalArgumentException) {
            ""
        }
    }

    private fun getOrCreateSecretKey(): SecretKey {
        getExistingSecretKey()?.let { return it }
        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(AES_KEY_SIZE_BITS)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    private fun getExistingSecretKey(): SecretKey? {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        if (!keyStore.containsAlias(keyAlias)) return null
        return keyStore.getKey(keyAlias, null) as? SecretKey
    }

    private fun obfuscate(plain: String): String {
        val xored = xorBytes(plain.toByteArray(Charsets.UTF_8))
        return OBF_PREFIX + Base64.getEncoder().encodeToString(xored)
    }

    private fun deobfuscate(base64Payload: String): String {
        return try {
            val decoded = Base64.getDecoder().decode(base64Payload)
            String(xorBytes(decoded), Charsets.UTF_8)
        } catch (_: IllegalArgumentException) {
            ""
        }
    }

    private fun xorBytes(input: ByteArray): ByteArray =
        ByteArray(input.size) { index ->
            (input[index].toInt() xor OBFUSCATION_KEY[index % OBFUSCATION_KEY.size].toInt()).toByte()
        }

    companion object {
        private const val DEFAULT_KEY_ALIAS = "wristmind_config_aes_key"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_LENGTH_BITS = 128
        private const val AES_KEY_SIZE_BITS = 256
        const val ENC_PREFIX = "enc:v1:"
        const val OBF_PREFIX = "obf:v1:"
        private val OBFUSCATION_KEY = "WristMind-API30-Keystore-Fallback".toByteArray(Charsets.UTF_8)
    }
}
