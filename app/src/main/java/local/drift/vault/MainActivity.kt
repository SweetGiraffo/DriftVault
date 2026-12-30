package local.drift.vault

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.launch
import local.drift.vault.security.BiometricHelper
import local.drift.vault.ui.browser.BrowserScreen
import local.drift.vault.ui.gallery.GalleryScreen
import local.drift.vault.ui.gallery.MediaViewerScreen
import local.drift.vault.ui.lock.LockMode
import local.drift.vault.ui.lock.LockScreen
import local.drift.vault.ui.settings.SettingsScreen
import local.drift.vault.ui.theme.AccentTheme
import local.drift.vault.ui.theme.DesignStyle
import local.drift.vault.ui.theme.DriftColors
import local.drift.vault.ui.theme.DriftVaultTheme
import local.drift.vault.ui.theme.NothingAccent
import local.drift.vault.ui.theme.UiScale

private enum class AppTab {
    VAULT,
    BROWSER,
    SETTINGS
}

private data class ViewerState(
    val itemIds: List<String>,
    val initialIndex: Int
)

class MainActivity : FragmentActivity() {

    private lateinit var app: DriftVaultApp
    private var pendingExternalUrl by mutableStateOf<String?>(null)
    private var accentTheme by mutableStateOf(AccentTheme.GALAXY_BLUE)
    private var nothingAccent by mutableStateOf(NothingAccent.NOTHING_RED)
    private var designStyle by mutableStateOf(DesignStyle.ONE_UI)
    private var uiScale by mutableStateOf(UiScale.NORMAL)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = application as DriftVaultApp
        accentTheme = AccentTheme.load(this)
        nothingAccent = AccentTheme.loadNothingAccent(this)
        designStyle = AccentTheme.loadStyle(this)
        uiScale = AccentTheme.loadUiScale(this)

        applyScreenProtection(app.pinManager.isScreenProtectEnabled)
        enableEdgeToEdge()
        captureIntentUrl(intent)

        setContent {
            DriftVaultTheme(
                designStyle = designStyle,
                accentTheme = accentTheme,
                nothingAccent = nothingAccent,
                uiScale = uiScale
            ) {
                DriftVaultRoot(
                    activity = this,
                    app = app,
                    designStyle = designStyle,
                    onDesignStyleChanged = { next ->
                        designStyle = next
                        AccentTheme.saveStyle(this, next)
                    },
                    accentTheme = accentTheme,
                    onAccentThemeChanged = { next ->
                        accentTheme = next
                        AccentTheme.save(this, next)
                    },
                    nothingAccent = nothingAccent,
                    onNothingAccentChanged = { next ->
                        nothingAccent = next
                        AccentTheme.saveNothingAccent(this, next)
                    },
                    uiScale = uiScale,
                    onUiScaleChanged = { next ->
                        uiScale = next
                        AccentTheme.saveUiScale(this, next)
                    },
                    pendingExternalUrl = pendingExternalUrl,
                    onConsumeExternalUrl = { pendingExternalUrl = null },
                    onScreenProtectChanged = { enabled -> applyScreenProtection(enabled) }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        captureIntentUrl(intent)
    }

    private fun captureIntentUrl(intent: Intent?) {
        val data = intent?.dataString ?: return
        if (data.startsWith("http://", ignoreCase = true) ||
            data.startsWith("https://", ignoreCase = true)
        ) {
            pendingExternalUrl = data
        }
    }

    private fun applyScreenProtection(enabled: Boolean) {
        if (enabled) {
            window.setFlags(
                WindowManager.LayoutParams.FLAG_SECURE,
                WindowManager.LayoutParams.FLAG_SECURE
            )
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }
}

@Composable
private fun DriftVaultRoot(
    activity: FragmentActivity,
    app: DriftVaultApp,
    designStyle: DesignStyle,
    onDesignStyleChanged: (DesignStyle) -> Unit,
    accentTheme: AccentTheme,
    onAccentThemeChanged: (AccentTheme) -> Unit,
    nothingAccent: NothingAccent,
    onNothingAccentChanged: (NothingAccent) -> Unit,
    uiScale: UiScale,
    onUiScaleChanged: (UiScale) -> Unit,
    pendingExternalUrl: String?,
    onConsumeExternalUrl: () -> Unit,
    onScreenProtectChanged: (Boolean) -> Unit
) {
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val isUnlocked by app.isUnlocked.collectAsState()
    val biometricAvailable = remember { BiometricHelper.canAuthenticate(activity) }

    var activeTab by remember { mutableStateOf(AppTab.VAULT) }
    var previousTab by remember { mutableStateOf(AppTab.VAULT) }
    var viewerState by remember { mutableStateOf<ViewerState?>(null) }
    var changingPin by remember { mutableStateOf(false) }

    fun showMessage(message: String) {
        scope.launch {
            snackbarHostState.showSnackbar(message)
        }
    }

    fun navigateTo(tab: AppTab) {
        if (tab == AppTab.SETTINGS && activeTab != AppTab.SETTINGS) {
            previousTab = activeTab
        }
        activeTab = tab
    }

    LaunchedEffect(Unit) {
        app.geckoEngine.onStatusMessage = { msg -> showMessage(msg) }
        app.geckoEngine.onPageVisited = { url, title ->
            scope.launch { app.browserPrefs.recordVisit(url, title) }
        }
    }

    LaunchedEffect(isUnlocked) {
        if (isUnlocked) {
            app.vaultRepository.loadIndex()
            app.browserPrefs.loadBookmarks()
            app.browserPrefs.loadHistory()
        } else {
            viewerState = null
            changingPin = false
        }
    }

    LaunchedEffect(isUnlocked, pendingExternalUrl) {
        if (isUnlocked && !pendingExternalUrl.isNullOrBlank()) {
            activeTab = AppTab.BROWSER
            app.geckoEngine.createTab(isPrivate = false, navigateTo = pendingExternalUrl)
            onConsumeExternalUrl()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(DriftColors.Black)
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        when {
            !isUnlocked -> {
                val mode = if (app.pinManager.isPinSet()) LockMode.UNLOCK else LockMode.SETUP
                LockScreen(
                    pinManager = app.pinManager,
                    mode = mode,
                    biometricAvailable = biometricAvailable,
                    onAuthenticated = { app.unlock() },
                    onTriggerBiometric = {
                        BiometricHelper.authenticate(
                            activity = activity,
                            onSuccess = { app.unlock() },
                            onError = { err -> showMessage(err) }
                        )
                    }
                )
            }

            changingPin -> {
                LockScreen(
                    pinManager = app.pinManager,
                    mode = LockMode.CHANGE_VERIFY,
                    biometricAvailable = false,
                    onAuthenticated = {
                        changingPin = false
                        showMessage("PIN updated")
                    },
                    onTriggerBiometric = {},
                    onCancelChange = { changingPin = false }
                )
            }

            viewerState != null -> {
                val vs = viewerState!!
                MediaViewerScreen(
                    repository = app.vaultRepository,
                    initialItemIds = vs.itemIds,
                    initialIndex = vs.initialIndex,
                    allowExport = app.pinManager.isExportAllowed,
                    onClose = { viewerState = null },
                    onShowMessage = ::showMessage
                )
            }

            else -> {
                when (activeTab) {
                    AppTab.VAULT -> GalleryScreen(
                        repository = app.vaultRepository,
                        onOpenItem = { item, list ->
                            val idx = list.indexOfFirst { it.id == item.id }.coerceAtLeast(0)
                            viewerState = ViewerState(
                                itemIds = list.map { it.id },
                                initialIndex = idx
                            )
                        },
                        onOpenBrowser = { folderId, folderName ->
                            app.geckoEngine.setDownloadFolder(folderId, folderName)
                            navigateTo(AppTab.BROWSER)
                        },
                        onOpenSettings = { navigateTo(AppTab.SETTINGS) },
                        onLockNow = { app.lock() },
                        onShowMessage = ::showMessage
                    )

                    AppTab.BROWSER -> {
                        BackHandler(enabled = true) {
                            val tab = app.geckoEngine.activeTab()
                            if (!tab.isHome) {
                                app.geckoEngine.goBack()
                            } else {
                                activeTab = AppTab.VAULT
                            }
                        }
                        BrowserScreen(
                            engine = app.geckoEngine,
                            browserPrefs = app.browserPrefs,
                            repository = app.vaultRepository,
                            onOpenVault = { navigateTo(AppTab.VAULT) },
                            onOpenSettings = { navigateTo(AppTab.SETTINGS) },
                            onLockNow = { app.lock() },
                            onShowMessage = ::showMessage
                        )
                    }

                    AppTab.SETTINGS -> {
                        BackHandler(enabled = true) { activeTab = previousTab }
                        SettingsScreen(
                            pinManager = app.pinManager,
                            repository = app.vaultRepository,
                            browserPrefs = app.browserPrefs,
                            geckoEngine = app.geckoEngine,
                            designStyle = designStyle,
                            onDesignStyleChanged = onDesignStyleChanged,
                            accentTheme = accentTheme,
                            onAccentThemeChanged = onAccentThemeChanged,
                            nothingAccent = nothingAccent,
                            onNothingAccentChanged = onNothingAccentChanged,
                            uiScale = uiScale,
                            onUiScaleChanged = onUiScaleChanged,
                            biometricAvailable = biometricAvailable,
                            onBack = { activeTab = previousTab },
                            onLockNow = { app.lock() },
                            onChangePin = { changingPin = true },
                            onScreenProtectChanged = onScreenProtectChanged,
                            onOpenBrowserExtensions = {
                                activeTab = AppTab.BROWSER
                                showMessage("Tap the puzzle icon in the browser bar to manage extensions")
                            },
                            onShowMessage = ::showMessage
                        )
                    }
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 72.dp, start = 16.dp, end = 16.dp)
        ) { data ->
            androidx.compose.material3.Snackbar(
                snackbarData = data,
                containerColor = DriftColors.GlassBar,
                contentColor = DriftColors.Ink,
                actionColor = DriftColors.Accent,
                shape = androidx.compose.foundation.shape.CircleShape
            )
        }
    }
}
