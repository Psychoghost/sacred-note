package app.sacrednote.security

import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Privacy-first recovery codes for the app lock.
 *
 * A 160-bit code (32 chars, Crockford base32, grouped in fives) is generated
 * locally with [SecureRandom]. Nothing ever touches the network:
 *
 * - The code itself is sealed by the Keystore master key in app-private
 *   storage ([KeyManager]), so Settings can re-show it while the app is
 *   unlocked. It is never stored in plaintext.
 * - The settings table (itself SQLCipher-encrypted) stores only:
 *   `recovery_salt`, `recovery_check` (a magic string encrypted with the
 *   code-derived key, for verification), and `recovery_key` (the DB key
 *   wrapped with the code-derived key).
 *
 * Forgot the password? Enter the code on the lock screen; it verifies
 * against `recovery_check`, unwraps nothing the app doesn't already have,
 * and a fresh password is set. Regenerating invalidates old codes.
 */
object RecoveryCode {

    /** Crockford base32 — no I/L/O/U, unambiguous when read aloud or typed. */
    private const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ" // 32 chars, no I/L/O/U
    private const val CODE_BYTES = 32 // 32 chars; 5 bits each → 160 bits min, 256 bits actual
    private const val GROUP = 4
    private const val ITERATIONS = 210_000 // OWASP 2024 PBKDF2-HMAC-SHA256
    private const val KEY_BITS = 256
    private const val SALT_BYTES = 16
    private const val IV_SIZE = 12
    private const val GCM_TAG_BITS = 128

    /** Magic plaintext; decrypting it and comparing proves the code is right. */
    private val CHECK_PLAINTEXT = "sacred-note-recovery-check".toByteArray(Charsets.UTF_8)

    private data class Derived(val key: SecretKeySpec, val salt: ByteArray)

    // ------------------------------------------------------------- generate

    /** New random code, e.g. `K7M2X-Q4R9B-D8F3N-W5JTC-P6VH2-8M4KD-3B9XR-QF7TN`. */
    fun generate(): String {
        val bytes = ByteArray(CODE_BYTES).also { SecureRandom().nextBytes(it) }
        val chars = StringBuilder()
        for ((i, b) in bytes.withIndex()) {
            if (i > 0 && i % GROUP == 0) chars.append('-')
            chars.append(ALPHABET[(b.toInt() and 0xFF) % 32])
        }
        return chars.toString()
    }

    /** Canonical form for derivation/verification: uppercase, no dashes. */
    fun normalize(code: String): String =
        code.trim().uppercase().filter { it in ALPHABET }

    fun isValidFormat(code: String): Boolean = normalize(code).length == 32

    // ------------------------------------------------------------ wrap/verify

    /**
     * Salt + AES-GCM blob wrapping [dbKey] with a key derived from [code].
     * Returns base64 (salt, check, wrapped) — safe to store in settings.
     */
    fun wrap(dbKey: ByteArray, code: String): Wrapped {
        val salt = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }
        val key = derive(normalize(code), salt)
        return Wrapped(
            salt = b64(salt),
            check = b64(encrypt(key, CHECK_PLAINTEXT)),
            key = b64(encrypt(key, dbKey)),
        )
    }

    /** True when [code] decrypts the stored check blob. */
    fun verify(code: String, saltB64: String, checkB64: String): Boolean {
        val key = derive(normalize(code), unb64(saltB64))
        return runCatching {
            MessageDigest.isEqual(CHECK_PLAINTEXT, decrypt(key, unb64(checkB64)))
        }.getOrDefault(false)
    }

    /** Unwraps the DB key. Null when the code is wrong or the blob is corrupt. */
    fun unwrap(code: String, saltB64: String, keyB64: String): ByteArray? {
        val key = derive(normalize(code), unb64(saltB64))
        return runCatching { decrypt(key, unb64(keyB64)) }.getOrNull()
    }

    data class Wrapped(val salt: String, val check: String, val key: String)

    // ---------------------------------------------------------------- crypto

    private fun derive(code: String, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(code.toCharArray(), salt, ITERATIONS, KEY_BITS)
        val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(spec).encoded
        return SecretKeySpec(bytes, "AES")
    }

    private fun encrypt(key: SecretKeySpec, plaintext: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, key)
        }
        return cipher.iv + cipher.doFinal(plaintext)
    }

    private fun decrypt(key: SecretKeySpec, blob: ByteArray): ByteArray {
        require(blob.size > IV_SIZE) { "Corrupt recovery blob" }
        val iv = blob.copyOfRange(0, IV_SIZE)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        }
        return cipher.doFinal(blob, IV_SIZE, blob.size - IV_SIZE)
    }

    private fun b64(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.NO_WRAP)
    private fun unb64(s: String) = Base64.decode(s, Base64.NO_WRAP)
}