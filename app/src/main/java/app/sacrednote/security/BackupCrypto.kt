package app.sacrednote.security

import android.util.Base64
import org.json.JSONObject
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Encrypted backup envelopes.
 *
 * A Sacred Note export is a JSON document. [encrypt] wraps it in an
 * envelope: a fresh random salt + AES-256-GCM ciphertext of the JSON, with
 * the key derived from the backup password via PBKDF2-HMAC-SHA256
 * (210k iterations, same parameters as [RecoveryCode]). The envelope is
 * itself JSON, so it still opens in any text editor / picker and stays
 * self-describing (kdf, iterations, salt, iv, data).
 *
 * No key material is stored anywhere — the password IS the key, so export
 * asks for it and import asks for it back. That's deliberate: it keeps
 * backups restorable on a fresh install / new device, which a master-key
 * wrap (non-exportable Keystore handle) would break.
 */
object BackupCrypto {

    const val ENVELOPE_APP_ID = "sacred-note-backup"
    const val ENVELOPE_VERSION = 1
    const val ITERATIONS = 210_000 // OWASP 2024 PBKDF2-HMAC-SHA256, matches RecoveryCode

    private const val SALT_BYTES = 16
    private const val IV_SIZE = 12
    private const val GCM_TAG_BITS = 128
    private const val KEY_BITS = 256

    /** Thrown when GCM auth fails — almost always a wrong password. */
    class WrongPasswordException : Exception("Wrong password or corrupt backup")

    /** True when [text] looks like an encrypted Sacred Note envelope. */
    fun isEnvelope(text: String): Boolean {
        val trimmed = text.trimStart('\uFEFF').trim()
        if (!trimmed.startsWith("{")) return false
        return runCatching {
            JSONObject(trimmed).optString("app") == ENVELOPE_APP_ID
        }.getOrDefault(false)
    }

    /** Wrap [json] (a plaintext export) in a password-derived envelope. */
    fun encrypt(json: String, password: String): String {
        val salt = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }
        val key = derive(password, salt)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, key)
        }
        val ciphertext = cipher.doFinal(json.toByteArray(Charsets.UTF_8))
        return JSONObject()
            .apply {
                put("app", ENVELOPE_APP_ID)
                put("version", ENVELOPE_VERSION)
                put("kdf", "PBKDF2-HMAC-SHA256")
                put("iterations", ITERATIONS)
                put("salt", b64(salt))
                put("iv", b64(cipher.iv))
                put("data", b64(ciphertext))
            }
            .toString(2)
    }

    /**
     * Unwrap an envelope back to the plaintext export JSON.
     *
     * @throws WrongPasswordException when the GCM tag doesn't verify.
     * @throws org.json.JSONException when the envelope is malformed.
     */
    fun decrypt(envelopeText: String, password: String): String {
        val o = JSONObject(envelopeText.trimStart('\uFEFF').trim())
        val salt = unb64(o.getString("salt"))
        val iv = unb64(o.getString("iv"))
        val data = unb64(o.getString("data"))
        val key = derive(password, salt)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        }
        val plaintext = try {
            cipher.doFinal(data)
        } catch (e: AEADBadTagException) {
            throw WrongPasswordException()
        }
        return plaintext.toString(Charsets.UTF_8)
    }

    private fun derive(password: String, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(password.toCharArray(), salt, ITERATIONS, KEY_BITS)
        val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(spec).encoded
        return SecretKeySpec(bytes, "AES")
    }

    private fun b64(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.NO_WRAP)
    private fun unb64(s: String) = Base64.decode(s, Base64.NO_WRAP)
}