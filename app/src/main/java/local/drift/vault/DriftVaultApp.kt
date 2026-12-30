package local.drift.vault

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import local.drift.vault.browser.GeckoEngine
import local.drift.vault.crypto.AndroidKeyStoreWrapper
import local.drift.vault.crypto.VaultCrypto
import local.drift.vault.data.BrowserPrefsRepository
import local.drift.vault.data.VaultRepository
import local.drift.vault.security.AutoLockTimeout
import local.drift.vault.security.PinManager

class DriftVaultApp : Application(), DefaultLifecycleObserver {

    lateinit var pinManager: PinManager
        private set
    lateinit var vaultCrypto: VaultCrypto
        private set
    lateinit var vaultRepository: VaultRepository
        private set
    lateinit var browserPrefs: BrowserPrefsRepository
        private set
    lateinit var geckoEngine: GeckoEngine
        private set

    private val _isUnlocked = MutableStateFlow(false)
    val isUnlocked: StateFlow<Boolean> = _isUnlocked.asStateFlow()

    private var lastBackgroundedAtMs: Long = 0L

    override fun onCreate() {
        super<Application>.onCreate()
        pinManager = PinManager(this)
        vaultCrypto = VaultCrypto(AndroidKeyStoreWrapper())
        vaultRepository = VaultRepository(this, vaultCrypto)
        browserPrefs = BrowserPrefsRepository(this, vaultCrypto)
        geckoEngine = GeckoEngine(this).apply {
            vaultRepository = this@DriftVaultApp.vaultRepository
            keepBarVisible = browserPrefs.keepBarVisible
            defaultDesktopMode = browserPrefs.desktopModeDefault
            onDesktopModeChanged = { enabled ->
                browserPrefs.desktopModeDefault = enabled
            }
        }

        ProcessLifecycleOwner.get().lifecycle.addObserver(this)
    }

    fun unlock() {
        _isUnlocked.value = true
        lastBackgroundedAtMs = 0L
    }

    fun lock() {
        _isUnlocked.value = false
        vaultRepository.clearMemoryCaches()
    }

    override fun onStop(owner: LifecycleOwner) {
        if (_isUnlocked.value) {
            lastBackgroundedAtMs = SystemClock.elapsedRealtime()
            if (pinManager.autoLockTimeout == AutoLockTimeout.IMMEDIATE) {
                lock()
            }
        }
    }

    override fun onStart(owner: LifecycleOwner) {
        if (_isUnlocked.value && lastBackgroundedAtMs > 0L) {
            val timeout = pinManager.autoLockTimeout
            if (timeout != AutoLockTimeout.MANUAL) {
                val elapsed = SystemClock.elapsedRealtime() - lastBackgroundedAtMs
                if (elapsed >= timeout.millis) {
                    lock()
                }
            }
        }
        lastBackgroundedAtMs = 0L
    }
}
