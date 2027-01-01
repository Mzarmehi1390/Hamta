package app.hamta.messenger.security

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

object AppLockPreferenceManager {

    private const val PREFS_NAME = "bitchat_applock"
    private const val KEY_ENABLED = "app_lock_enabled"
    private const val KEY_PIN_HASH = "pin_hash"
    private const val KEY_PIN_SALT = "pin_salt"
    private const val KEY_PIN_LENGTH = "pin_length"
    private const val KEY_SETUP_PROMPT_SHOWN = "setup_prompt_shown"
    private const val KEY_FAILED_PIN_ATTEMPTS = "failed_pin_attempts"
    private const val KEY_LOCKOUT_UNTIL_MS = "lockout_until_ms"

    const val MAX_PIN_ATTEMPTS = 5
    const val BASE_LOCKOUT_MS = 30_000L
    const val MAX_LOCKOUT_MS = 300_000L

    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        if (prefs != null) return
        val masterKey = MasterKey.Builder(context, MasterKey.DEFAULT_MASTER_KEY_ALIAS)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        prefs = EncryptedSharedPreferences.create(
            context,
            PREFS_NAME,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    fun isEnabled(): Boolean = prefs?.getBoolean(KEY_ENABLED, false) ?: false

    fun setEnabled(enabled: Boolean) {
        prefs?.edit()?.putBoolean(KEY_ENABLED, enabled)?.apply()
    }

    fun hasPinSet(): Boolean = prefs?.getString(KEY_PIN_HASH, null) != null

    fun hasShownSetupPrompt(): Boolean = prefs?.getBoolean(KEY_SETUP_PROMPT_SHOWN, false) ?: false

    fun markSetupPromptShown() {
        prefs?.edit()?.putBoolean(KEY_SETUP_PROMPT_SHOWN, true)?.apply()
    }

    fun getPinLength(): Int {
        val len = prefs?.getInt(KEY_PIN_LENGTH, 6) ?: 6
        return if (len in 4..6) len else 6
    }

    fun savePin(pin: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val hash = hashPin(pin, salt)
        prefs?.edit()
            ?.putString(KEY_PIN_HASH, Base64.encodeToString(hash, Base64.DEFAULT))
            ?.putString(KEY_PIN_SALT, Base64.encodeToString(salt, Base64.DEFAULT))
            ?.putInt(KEY_PIN_LENGTH, pin.length)
            ?.apply()
    }

    fun verifyPin(pin: String): Boolean {
        val saltStr = prefs?.getString(KEY_PIN_SALT, null) ?: return false
        val hashStr = prefs?.getString(KEY_PIN_HASH, null) ?: return false
        val salt = Base64.decode(saltStr, Base64.DEFAULT)
        val storedHash = Base64.decode(hashStr, Base64.DEFAULT)
        val inputHash = hashPin(pin, salt)
        val matches = java.security.MessageDigest.isEqual(storedHash, inputHash)
        if (matches) resetFailedPinAttempts()
        return matches
    }

    fun getFailedPinAttempts(): Int =
        prefs?.getInt(KEY_FAILED_PIN_ATTEMPTS, 0) ?: 0

    fun getRemainingLockoutMs(nowMs: Long = System.currentTimeMillis()): Long {
        val until = prefs?.getLong(KEY_LOCKOUT_UNTIL_MS, 0L) ?: 0L
        return (until - nowMs).coerceAtLeast(0L)
    }

    /**
     * Records a wrong PIN entry. After [MAX_PIN_ATTEMPTS] the app enters a
     * persistent cooldown that survives restarts and grows with repeated failures.
     * @return length of the new lockout in ms, or 0 if still in the attempt phase.
     */
    fun recordFailedPin(nowMs: Long = System.currentTimeMillis()): Long {
        val attempts = getFailedPinAttempts() + 1
        if (attempts >= MAX_PIN_ATTEMPTS) {
            val extra = (attempts - MAX_PIN_ATTEMPTS).coerceAtMost(4)
            val duration = (BASE_LOCKOUT_MS shl extra).coerceAtMost(MAX_LOCKOUT_MS)
            prefs?.edit()
                ?.putInt(KEY_FAILED_PIN_ATTEMPTS, 0)
                ?.putLong(KEY_LOCKOUT_UNTIL_MS, nowMs + duration)
                ?.apply()
            return duration
        }
        prefs?.edit()?.putInt(KEY_FAILED_PIN_ATTEMPTS, attempts)?.apply()
        return 0L
    }

    fun resetFailedPinAttempts() {
        prefs?.edit()
            ?.remove(KEY_FAILED_PIN_ATTEMPTS)
            ?.remove(KEY_LOCKOUT_UNTIL_MS)
            ?.apply()
    }

    fun clearPin() {
        prefs?.edit()
            ?.remove(KEY_PIN_HASH)
            ?.remove(KEY_PIN_SALT)
            ?.remove(KEY_PIN_LENGTH)
            ?.remove(KEY_FAILED_PIN_ATTEMPTS)
            ?.remove(KEY_LOCKOUT_UNTIL_MS)
            ?.apply()
    }

    private fun hashPin(pin: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, 100_000, 256)
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    }
}
