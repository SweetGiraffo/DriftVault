package local.drift.vault.security

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Auto-lock timeout choices (in milliseconds).
 */
enum class AutoLockTimeout(val label: String, val millis: Long) {
    IMMEDIATE("Immediately", 0L),
    SECONDS_30("30 seconds", 30_000L),
    MINUTE_1("1 minute", 60_000L),
    MINUTES_5("5 minutes", 5 * 60_000L),
    MANUAL("Only when closed", Long.MAX_VALUE)
}

sealed class PinVerifyResult {
    data object Success : PinVerifyResult()
    data class WrongPin(val attemptsRemainingBeforeCooldown: Int) : PinVerifyResult()
    data class LockedOut(val remainingSeconds: Long) : PinVerifyResult()
}

/**
 * Manages salted PBKDF2WithHmacSHA256 PIN hashing, brute-force cooldowns,
 * biometric preference, auto-lock timeout, and screen-capture protection preference.
 * Plaintext PIN is NEVER stored or logged.
 */
class PinManager(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val secureRandom = SecureRandom()

    companion object {
        private const val PREFS_NAME = "drift_vault_security"
        private const val KEY_SALT = "pin_salt"
        private const val KEY_HASH = "pin_hash"
        private const val KEY_PIN_LEN = "pin_length"
        private const val KEY_FAILED_ATTEMPTS = "failed_attempts"
        private const val KEY_LOCKOUT_UNTIL = "lockout_until_ms"
        private const val KEY_BIOMETRIC_ENABLED = "biometric_enabled"
        private const val KEY_AUTO_LOCK_MS = "auto_lock_ms"
        private const val KEY_SCREEN_PROTECT = "screen_protect"
        private const val KEY_EXPORT_ALLOWED = "export_allowed"

        private const val PBKDF2_ITERATIONS = 120_000
        private const val HASH_BITS = 256
        private const val SALT_BYTES = 16
        private const val COOLDOWN_THRESHOLD = 5
    }

    fun isPinSet(): Boolean =
        prefs.getString(KEY_HASH, null) != null && prefs.getString(KEY_SALT, null) != null

    fun getPinLength(): Int = prefs.getInt(KEY_PIN_LEN, 4).coerceIn(4, 8)

    fun setPin(pin: String) {
        require(pin.length in 4..8 && pin.all { it.isDigit() }) {
            "PIN must be 4 to 8 digits"
        }
        val salt = ByteArray(SALT_BYTES).also { secureRandom.nextBytes(it) }
        val hash = hashPin(pin, salt)
        prefs.edit()
            .putString(KEY_SALT, Base64.encodeToString(salt, Base64.NO_WRAP))
            .putString(KEY_HASH, Base64.encodeToString(hash, Base64.NO_WRAP))
            .putInt(KEY_PIN_LEN, pin.length)
            .putInt(KEY_FAILED_ATTEMPTS, 0)
            .putLong(KEY_LOCKOUT_UNTIL, 0L)
            .apply()
    }

    fun verifyPin(pin: String): PinVerifyResult {
        val now = System.currentTimeMillis()
        val lockoutUntil = prefs.getLong(KEY_LOCKOUT_UNTIL, 0L)
        if (lockoutUntil > now) {
            val remainingSec = ((lockoutUntil - now) + 999L) / 1000L
            return PinVerifyResult.LockedOut(remainingSec)
        }

        val saltB64 = prefs.getString(KEY_SALT, null) ?: return PinVerifyResult.WrongPin(0)
        val expectedB64 = prefs.getString(KEY_HASH, null) ?: return PinVerifyResult.WrongPin(0)
        val salt = Base64.decode(saltB64, Base64.NO_WRAP)
        val expected = Base64.decode(expectedB64, Base64.NO_WRAP)
        val actual = hashPin(pin, salt)

        return if (MessageDigest.isEqual(expected, actual)) {
            prefs.edit()
                .putInt(KEY_FAILED_ATTEMPTS, 0)
                .putLong(KEY_LOCKOUT_UNTIL, 0L)
                .apply()
            PinVerifyResult.Success
        } else {
            val fails = prefs.getInt(KEY_FAILED_ATTEMPTS, 0) + 1
            if (fails >= COOLDOWN_THRESHOLD) {
                val penaltySec = when {
                    fails >= 10 -> 120L
                    fails >= 8 -> 60L
                    else -> 30L
                }
                prefs.edit()
                    .putInt(KEY_FAILED_ATTEMPTS, fails)
                    .putLong(KEY_LOCKOUT_UNTIL, now + penaltySec * 1000L)
                    .apply()
                PinVerifyResult.LockedOut(penaltySec)
            } else {
                prefs.edit().putInt(KEY_FAILED_ATTEMPTS, fails).apply()
                PinVerifyResult.WrongPin(COOLDOWN_THRESHOLD - fails)
            }
        }
    }

    fun remainingLockoutSeconds(): Long {
        val remaining = prefs.getLong(KEY_LOCKOUT_UNTIL, 0L) - System.currentTimeMillis()
        return if (remaining > 0L) (remaining + 999L) / 1000L else 0L
    }

    var isBiometricEnabled: Boolean
        get() = prefs.getBoolean(KEY_BIOMETRIC_ENABLED, true)
        set(value) { prefs.edit().putBoolean(KEY_BIOMETRIC_ENABLED, value).apply() }

    var autoLockTimeout: AutoLockTimeout
        get() {
            val ms = prefs.getLong(KEY_AUTO_LOCK_MS, AutoLockTimeout.IMMEDIATE.millis)
            return AutoLockTimeout.entries.firstOrNull { it.millis == ms } ?: AutoLockTimeout.IMMEDIATE
        }
        set(value) { prefs.edit().putLong(KEY_AUTO_LOCK_MS, value.millis).apply() }

    var isScreenProtectEnabled: Boolean
        get() = prefs.getBoolean(KEY_SCREEN_PROTECT, true)
        set(value) { prefs.edit().putBoolean(KEY_SCREEN_PROTECT, value).apply() }

    /**
     * When false (default), all Export / "move out of Vault" UI actions are hidden.
     */
    var isExportAllowed: Boolean
        get() = prefs.getBoolean(KEY_EXPORT_ALLOWED, false)
        set(value) { prefs.edit().putBoolean(KEY_EXPORT_ALLOWED, value).apply() }

    private fun hashPin(pin: String, salt: ByteArray): ByteArray {
        val chars = pin.toCharArray()
        val spec = PBEKeySpec(chars, salt, PBKDF2_ITERATIONS, HASH_BITS)
        try {
            val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            return factory.generateSecret(spec).encoded
        } finally {
            chars.fill('\u0000')
            spec.clearPassword()
        }
    }
}
