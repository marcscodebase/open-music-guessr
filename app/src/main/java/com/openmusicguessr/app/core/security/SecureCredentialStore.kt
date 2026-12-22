package com.openmusicguessr.app.core.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.openmusicguessr.app.core.datastore.SecureDataStore
import kotlinx.coroutines.flow.first
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

interface CryptoCipher {
    fun encrypt(plaintext: ByteArray): ByteArray
    fun decrypt(ciphertext: ByteArray): ByteArray
}

/**
 * AES-256-GCM master key stored inside the AndroidKeyStore. Wire format:
 * [12-byte GCM IV][ciphertext + 16-byte tag].
 */
@Singleton
class AndroidKeystoreCryptoCipher @Inject constructor() : CryptoCipher {

    override fun encrypt(plaintext: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = requireNotNull(cipher.iv)
        val encrypted = cipher.doFinal(plaintext)
        return ByteArray(iv.size + encrypted.size).apply {
            System.arraycopy(iv, 0, this, 0, iv.size)
            System.arraycopy(encrypted, 0, this, iv.size, encrypted.size)
        }
    }

    override fun decrypt(ciphertext: ByteArray): ByteArray {
        require(ciphertext.size > GCM_IV_LENGTH_BYTES + (GCM_TAG_LENGTH_BITS / 8)) {
            "Ciphertext payload is truncated"
        }
        val iv = ciphertext.copyOfRange(0, GCM_IV_LENGTH_BYTES)
        val encrypted = ciphertext.copyOfRange(GCM_IV_LENGTH_BYTES, ciphertext.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
        return cipher.doFinal(encrypted)
    }

    @Synchronized
    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = runCatching {
            keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry
        }.getOrNull()
        if (existing != null) return existing.secretKey

        runCatching {
            if (keyStore.containsAlias(KEY_ALIAS)) keyStore.deleteEntry(KEY_ALIAS)
        }

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(KEY_SIZE_BITS)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "open_music_guessr_master_key"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val KEY_SIZE_BITS = 256
        const val GCM_IV_LENGTH_BYTES = 12
        const val GCM_TAG_LENGTH_BITS = 128
    }
}

/**
 * Encrypted key/value store for credentials (Jellyfin token, Navidrome password, WireGuard
 * private keys). Values are encrypted with a non-exportable AndroidKeyStore key.
 */
interface SecureCredentialStore {
    suspend fun put(key: String, value: String?)
    suspend fun get(key: String): String?
    suspend fun remove(key: String)
}

@Singleton
class EncryptedSecureCredentialStore @Inject constructor(
    @param:SecureDataStore private val dataStore: DataStore<Preferences>,
    private val cryptoCipher: CryptoCipher,
) : SecureCredentialStore {

    override suspend fun put(key: String, value: String?) {
        if (value == null) {
            remove(key)
            return
        }
        val encrypted = cryptoCipher.encrypt(value.toByteArray(Charsets.UTF_8))
        val encoded = Base64.getEncoder().encodeToString(encrypted)
        dataStore.edit { prefs -> prefs[stringPreferencesKey(key)] = encoded }
    }

    override suspend fun get(key: String): String? {
        val encoded = dataStore.data.first()[stringPreferencesKey(key)] ?: return null
        return runCatching {
            val encrypted = Base64.getDecoder().decode(encoded)
            cryptoCipher.decrypt(encrypted).toString(Charsets.UTF_8)
        }.getOrNull()
    }

    override suspend fun remove(key: String) {
        dataStore.edit { prefs -> prefs.remove(stringPreferencesKey(key)) }
    }
}
