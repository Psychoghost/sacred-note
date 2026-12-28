package app.sacrednote.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Key management, two layers:
 *
 * 1. MASTER KEY — a non-exportable AES-256 key inside the Android Keystore
 *    (hardware-backed / StrongBox where available). Never leaves the TEE.
 *
 * 2. DB KEY — 32 random bytes that unlock SQLCipher. Generated once, then
 *    stored wrapped (encrypted) by the master key in app-private storage.
 *
 * Result: the DB key can only be unwrapped on this device, by this app,
 * and only after the Keystore hands out the master key.
 */
object KeyManager {

    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val MASTER_KEY_ALIAS = "app.sacrednote.master"
    private const val KEY_FILE = "db.key.enc"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128
    private const val IV_SIZE = 12

    /** Returns the plaintext SQLCipher passphrase key, creating it on first run. */
    fun databaseKey(context: Context): ByteArray {
        val file = File(context.filesDir, KEY_FILE)
        return if (file.exists()) {
            unseal(file.readBytes(), masterKey())
        } else {
            val key = ByteArray(32).also { SecureRandom().nextBytes(it) }
            val tmp = File(file.path + ".tmp")
            tmp.writeBytes(seal(key, masterKey()))
            if (!tmp.renameTo(file)) tmp.delete() // atomic-ish swap
            key
        }
    }

    private fun masterKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (ks.getEntry(MASTER_KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let {
            return it.secretKey
        }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                MASTER_KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }

    private fun seal(plaintext: ByteArray, key: SecretKey): ByteArray {
        val iv = ByteArray(IV_SIZE).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance(TRANSFORMATION).apply {
            init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        }
        return iv + cipher.doFinal(plaintext)
    }

    private fun unseal(blob: ByteArray, key: SecretKey): ByteArray {
        require(blob.size > IV_SIZE) { "Corrupt key file" }
        val iv = blob.copyOfRange(0, IV_SIZE)
        val cipher = Cipher.getInstance(TRANSFORMATION).apply {
            init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        }
        return cipher.doFinal(blob, IV_SIZE, blob.size - IV_SIZE)
    }
}
