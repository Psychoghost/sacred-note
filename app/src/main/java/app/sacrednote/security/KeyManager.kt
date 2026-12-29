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
 * The recovery code ([RecoveryCode]) is sealed here too: app-private file,
 * unsealed by the same master key, so Settings can re-show it while the app
 * is unlocked and it never exists in plaintext on disk.
 *
 * Result: the DB key can only be unwrapped on this device, by this app,
 * and only after the Keystore hands out the master key.
 */
object KeyManager {

    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val MASTER_KEY_ALIAS = "app.sacrednote.master"
    private const val KEY_FILE = "db.key.enc"
    private const val RECOVERY_FILE = "recovery.code.enc"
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

    // ------------------------------------------------------- recovery code

    /** Seals the recovery code with the master key (app-private storage). */
    fun sealRecoveryCode(context: Context, code: String) {
        val file = File(context.filesDir, RECOVERY_FILE)
        val tmp = File(file.path + ".tmp")
        tmp.writeBytes(seal(code.toByteArray(Charsets.UTF_8), masterKey()))
        if (!tmp.renameTo(file)) tmp.delete()
    }

    /** The sealed recovery code, or null when none has been generated. */
    fun readRecoveryCode(context: Context): String? {
        val file = File(context.filesDir, RECOVERY_FILE)
        if (!file.exists()) return null
        return runCatching {
            String(unseal(file.readBytes(), masterKey()), Charsets.UTF_8)
        }.getOrNull()
    }

    fun deleteRecoveryCode(context: Context) {
        File(context.filesDir, RECOVERY_FILE).delete()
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

    /**
     * GCM + Keystore master key, with the IV handling keystore2 actually likes:
     *
     * - **Encrypt without IV params** — the Keystore generates the IV itself and
     *   we read it back via [Cipher.iv]. Passing an explicit GCMParameterSpec in
     *   ENCRYPT_MODE throws `InvalidAlgorithmParameterException: Caller-provided
     *   IV not permitted` on keystore2 devices (confirmed on Samsung A024 /
     *   Android 14, where AndroidKeyStoreBCWorkaround is the default provider).
     * - **Decrypt with the stored IV** — the decrypt path accepts it fine.
     *
     * Software providers (AndroidOpenSSL, BC) can't help here: they need
     * `key.getEncoded()`, but keystore2 secret keys are non-exportable handles
     * (`encoded == null`), so they NPE/reject instead.
     */
    private fun seal(plaintext: ByteArray, key: SecretKey): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION).apply {
            init(Cipher.ENCRYPT_MODE, key)
        }
        val iv = cipher.iv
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
