package local.drift.vault.browser

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import local.drift.vault.data.VaultRepository
import org.json.JSONObject
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.GeckoWebExecutor
import org.mozilla.geckoview.StorageController
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebExtensionController
import org.mozilla.geckoview.WebRequest
import org.mozilla.geckoview.WebRequestError
import org.mozilla.geckoview.WebResponse
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.PushbackInputStream
import java.net.URLDecoder
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

data class BrowserTab(
    val id: String = UUID.randomUUID().toString(),
    val parentTabId: String? = null,
    val isPrivate: Boolean = false,
    val url: String = "",
    val title: String = "",
    val isHome: Boolean = true,
    val progress: Int = 100,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val desktopMode: Boolean = false,
    val isLoading: Boolean = false,
    var session: GeckoSession? = null
) {
    fun displayTitle(): String = when {
        isHome -> if (isPrivate) "Private start page" else "Start page"
        title.isNotBlank() -> title
        url.isNotBlank() -> url
        else -> "New tab"
    }
}

data class DetectedMediaItem(
    val url: String,
    val mimeType: String,
    val kind: String, // "VIDEO", "AUDIO", "HLS"
    val sizeBytes: Long = -1L,
    val title: String = "",
    val width: Int = 0,
    val height: Int = 0,
    val durationMs: Long = 0L,
    val playing: Boolean = false,
    val pageUrl: String = ""
) {
    fun displayName(): String {
        if (title.isNotBlank()) return title
        val seg = runCatching { Uri.parse(url).lastPathSegment }.getOrNull()
        return seg?.takeIf { it.isNotBlank() } ?: url.substringAfter("://").take(48)
    }

    fun isHls(): Boolean = kind == "HLS" || url.lowercase().contains(".m3u8")
}

data class InstalledExtensionInfo(
    val id: String,
    val name: String,
    val version: String,
    val description: String,
    val enabled: Boolean,
    val optionsPageUrl: String?,
    val extension: WebExtension
)

data class PendingExtensionPrompt(
    val extension: WebExtension,
    val name: String,
    val version: String,
    val description: String,
    val permissions: List<String>,
    val origins: List<String>,
    val result: GeckoResult<WebExtension.PermissionPromptResponse>
)

data class ActiveExtensionPopup(
    val title: String,
    val session: GeckoSession
)

data class ActiveWebPrompt(
    val type: String, // "alert", "confirm", "prompt"
    val title: String,
    val message: String,
    val defaultValue: String = "",
    val onResult: (confirmed: Boolean, text: String) -> Unit
)

data class BrowserContextMenu(
    val tabId: String,
    val type: Int,
    val srcUri: String?,
    val linkUri: String?,
    val linkText: String?,
    val title: String?,
    val altText: String?,
    val baseUri: String?,
    val isPrivate: Boolean,
    val screenX: Int = 0,
    val screenY: Int = 0
) {
    val isImage: Boolean get() = type == GeckoSession.ContentDelegate.ContextElement.TYPE_IMAGE
    val isVideo: Boolean get() = type == GeckoSession.ContentDelegate.ContextElement.TYPE_VIDEO
    val isAudio: Boolean get() = type == GeckoSession.ContentDelegate.ContextElement.TYPE_AUDIO
    val hasMedia: Boolean get() = !srcUri.isNullOrBlank() && (isImage || isVideo || isAudio)
    val hasLink: Boolean get() = !linkUri.isNullOrBlank()
}

private data class ResolvedGoogleImage(
    val url: String,
    val pageOrigin: String,
    val thumbnailUrl: String,
    val linkUri: String,
    val tbnId: String,
    val source: String,
    val timestampMs: Long = System.currentTimeMillis()
)

/**
 * Manages the shared [GeckoRuntime], multi-tab [GeckoSession] lifecycle,
 * and full WebExtension support (`.xpi` install from file/URL/AMO, enable/disable,
 * uninstall, permission prompts, toolbar action popups, and options tabs).
 */
class GeckoEngine(private val appContext: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var runtime: GeckoRuntime? = null
    private var webExecutor: GeckoWebExecutor? = null
    private val actionsMap = mutableMapOf<String, WebExtension.Action>()
    private val sessionActionsMap = mutableMapOf<String, WebExtension.Action>()
    private val actionDelegatesMap = mutableMapOf<String, WebExtension.ActionDelegate>()

    var vaultRepository: VaultRepository? = null
    var onStatusMessage: ((String) -> Unit)? = null
    var onPageVisited: ((url: String, title: String) -> Unit)? = null
    var keepBarVisible: Boolean = false
        set(value) {
            field = value
            if (value) _barVisible.value = true
        }
    var defaultDesktopMode: Boolean = false
    var onDesktopModeChanged: ((Boolean) -> Unit)? = null

    private val _tabs = MutableStateFlow<List<BrowserTab>>(listOf(BrowserTab()))
    val tabs: StateFlow<List<BrowserTab>> = _tabs.asStateFlow()

    private val _activeTabId = MutableStateFlow(_tabs.value.first().id)
    val activeTabId: StateFlow<String> = _activeTabId.asStateFlow()

    private val _extensions = MutableStateFlow<List<InstalledExtensionInfo>>(emptyList())
    val extensions: StateFlow<List<InstalledExtensionInfo>> = _extensions.asStateFlow()

    private val _pendingInstallPrompt = MutableStateFlow<PendingExtensionPrompt?>(null)
    val pendingInstallPrompt: StateFlow<PendingExtensionPrompt?> = _pendingInstallPrompt.asStateFlow()

    private val _activePopup = MutableStateFlow<ActiveExtensionPopup?>(null)
    val activePopup: StateFlow<ActiveExtensionPopup?> = _activePopup.asStateFlow()

    private val _activeWebPrompt = MutableStateFlow<ActiveWebPrompt?>(null)
    val activeWebPrompt: StateFlow<ActiveWebPrompt?> = _activeWebPrompt.asStateFlow()

    private val _activeContextMenu = MutableStateFlow<BrowserContextMenu?>(null)
    val activeContextMenu: StateFlow<BrowserContextMenu?> = _activeContextMenu.asStateFlow()

    private val _barVisible = MutableStateFlow(true)
    val barVisible: StateFlow<Boolean> = _barVisible.asStateFlow()

    private val _targetFolderId = MutableStateFlow<String?>(null)
    val targetFolderId: StateFlow<String?> = _targetFolderId.asStateFlow()

    private val _targetFolderName = MutableStateFlow<String?>(null)
    val targetFolderName: StateFlow<String?> = _targetFolderName.asStateFlow()

    private val _detectedMediaByTab = MutableStateFlow<Map<String, List<DetectedMediaItem>>>(emptyMap())
    val detectedMediaByTab: StateFlow<Map<String, List<DetectedMediaItem>>> = _detectedMediaByTab.asStateFlow()

    private val resolvedGoogleImagesByTab = ConcurrentHashMap<String, MutableList<ResolvedGoogleImage>>()
    private val pendingImageLookups = ConcurrentHashMap<String, CompletableDeferred<ResolvedGoogleImage?>>()
    @Volatile
    private var googleImagesPort: WebExtension.Port? = null

    companion object {
        const val MEDIA_GRABBER_ID = "media-grabber@drift.vault"
        private const val MEDIA_GRABBER_ASSET = "resource://android/assets/media_grabber/"
        private const val MEDIA_GRABBER_NATIVE_APP = "drift_media_grabber"

        const val GOOGLE_IMAGES_RESOLVER_ID = "google-images-resolver@drift.vault"
        private const val GOOGLE_IMAGES_RESOLVER_ASSET = "resource://android/assets/google_images_resolver/"
        private const val GOOGLE_IMAGES_RESOLVER_NATIVE_APP = "drift_google_images_resolver"

        private const val RESOLVE_LOOKUP_TIMEOUT_MS = 3_000L
        private const val IMAGE_FETCH_TIMEOUT_MS = 12_000L

        private val GOOGLE_HOST_REGEX = Regex(
            """(^|\.)google\.(com|co\.in|co\.uk|ca|com\.au|de|fr|es|it|co\.jp|com\.br|nl|pl|se|no|ch|at|be|com\.mx|com\.sg|com\.hk|co\.kr|co\.nz|co\.za|com\.tr|ae)$""",
            RegexOption.IGNORE_CASE
        )
        private val THUMB_HOST_REGEX = Regex(
            """(^|\.)(encrypted-tbn\d*|tbn\d*)\.gstatic\.com$""",
            RegexOption.IGNORE_CASE
        )
    }

    fun clearDetectedMedia(tabId: String) {
        _detectedMediaByTab.value = _detectedMediaByTab.value - tabId
    }

    fun grabMediaToVault(item: DetectedMediaItem, isPrivate: Boolean) {
        downloadUrlToVault(
            url = item.url,
            referrer = item.pageUrl.takeIf { it.startsWith("http", ignoreCase = true) },
            isPrivate = isPrivate
        )
    }

    private fun installBuiltInMediaGrabber(rt: GeckoRuntime) {
        val messageDelegate = object : WebExtension.MessageDelegate {
            override fun onMessage(
                nativeApp: String,
                message: Any,
                sender: WebExtension.MessageSender
            ): GeckoResult<Any>? {
                if (nativeApp != MEDIA_GRABBER_NATIVE_APP) return null
                val json = message as? org.json.JSONObject ?: return null
                if (json.optString("type") != "detected_media") return null
                val arr = json.optJSONArray("items") ?: return null
                val tabUrl = json.optString("tabUrl", "")

                // Match the message to the active tab or the tab with matching URL
                val targetTab = _tabs.value.firstOrNull { tab ->
                    tab.session != null && tab.session === sender.session
                } ?: _tabs.value.firstOrNull { tab ->
                    tabUrl.isNotBlank() && tab.url.isNotBlank() &&
                        runCatching { Uri.parse(tab.url).host == Uri.parse(tabUrl).host }.getOrDefault(false)
                } ?: activeTab()

                val incoming = mutableListOf<DetectedMediaItem>()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val u = o.optString("url", "")
                    if (!u.startsWith("http://") && !u.startsWith("https://")) continue
                    incoming.add(
                        DetectedMediaItem(
                            url = u,
                            mimeType = o.optString("mimeType", "video/mp4"),
                            kind = o.optString("kind", "VIDEO"),
                            sizeBytes = o.optLong("sizeBytes", -1L),
                            title = o.optString("title", ""),
                            width = o.optInt("width", 0),
                            height = o.optInt("height", 0),
                            durationMs = o.optLong("durationMs", 0L),
                            playing = o.optBoolean("playing", false),
                            pageUrl = tabUrl.ifBlank { targetTab.url }
                        )
                    )
                }

                if (incoming.isNotEmpty()) {
                    val current = _detectedMediaByTab.value[targetTab.id].orEmpty().toMutableList()
                    for (item in incoming) {
                        val existingIdx = current.indexOfFirst { it.url == item.url }
                        if (existingIdx >= 0) {
                            val prev = current[existingIdx]
                            current[existingIdx] = prev.copy(
                                sizeBytes = if (item.sizeBytes > 0) item.sizeBytes else prev.sizeBytes,
                                width = if (item.width > 0) item.width else prev.width,
                                height = if (item.height > 0) item.height else prev.height,
                                durationMs = if (item.durationMs > 0) item.durationMs else prev.durationMs,
                                playing = item.playing || prev.playing,
                                title = item.title.ifBlank { prev.title }
                            )
                        } else {
                            current.add(0, item)
                        }
                    }
                    _detectedMediaByTab.value = _detectedMediaByTab.value + (targetTab.id to current.take(40))
                }
                return null
            }
        }

        rt.webExtensionController.ensureBuiltIn(MEDIA_GRABBER_ASSET, MEDIA_GRABBER_ID).accept(
            { ext ->
                ext?.setMessageDelegate(messageDelegate, MEDIA_GRABBER_NATIVE_APP)
                android.util.Log.i("DriftExt", "Built-in Media Grabber ready: ${ext?.id}")
            },
            { err ->
                android.util.Log.e("DriftExt", "Media Grabber install failed", err)
            }
        )
    }

    private fun installBuiltInGoogleImagesResolver(rt: GeckoRuntime) {
        val portDelegate = object : WebExtension.PortDelegate {
            override fun onPortMessage(message: Any, port: WebExtension.Port) {
                val json = message as? JSONObject ?: return
                if (json.optString("type") == "resolve_result") {
                    handleResolveResultJson(json, port.sender)
                }
            }

            override fun onDisconnect(port: WebExtension.Port) {
                if (googleImagesPort === port) {
                    googleImagesPort = null
                }
                android.util.Log.i("DriftExt", "Google Images Resolver port disconnected")
            }
        }

        val messageDelegate = object : WebExtension.MessageDelegate {
            override fun onMessage(
                nativeApp: String,
                message: Any,
                sender: WebExtension.MessageSender
            ): GeckoResult<Any>? {
                if (nativeApp != GOOGLE_IMAGES_RESOLVER_NATIVE_APP) return null
                val json = message as? JSONObject ?: return null
                when (json.optString("type")) {
                    "resolved_image" -> {
                        val originalUrl = json.optString("originalUrl", "").trim()
                        if (isRealOriginalImageUrl(originalUrl)) {
                            val tabUrl = json.optString("tabUrl", "")
                            val tab = matchTabForSender(sender, tabUrl)
                            val entry = ResolvedGoogleImage(
                                url = originalUrl,
                                pageOrigin = json.optString("pageOrigin", "").ifBlank { originForUrl(originalUrl).orEmpty() },
                                thumbnailUrl = json.optString("thumbnailUrl", ""),
                                linkUri = json.optString("linkUri", ""),
                                tbnId = json.optString("tbnId", ""),
                                source = json.optString("source", "content")
                            )
                            cacheResolvedGoogleImage(tab.id, entry)
                        }
                    }
                    "resolve_result" -> handleResolveResultJson(json, sender)
                }
                return null
            }

            override fun onConnect(port: WebExtension.Port) {
                if (port.name != GOOGLE_IMAGES_RESOLVER_NATIVE_APP) return
                googleImagesPort = port
                port.setDelegate(portDelegate)
                android.util.Log.i("DriftExt", "Google Images Resolver port connected")
            }
        }

        rt.webExtensionController.ensureBuiltIn(GOOGLE_IMAGES_RESOLVER_ASSET, GOOGLE_IMAGES_RESOLVER_ID).accept(
            { ext ->
                ext?.setMessageDelegate(messageDelegate, GOOGLE_IMAGES_RESOLVER_NATIVE_APP)
                android.util.Log.i("DriftExt", "Built-in Google Images Resolver ready: ${ext?.id}")
            },
            { err ->
                android.util.Log.e("DriftExt", "Google Images Resolver install failed", err)
            }
        )
    }

    private fun matchTabForSender(sender: WebExtension.MessageSender, tabUrl: String): BrowserTab {
        return _tabs.value.firstOrNull { tab ->
            tab.session != null && tab.session === sender.session
        } ?: _tabs.value.firstOrNull { tab ->
            tabUrl.isNotBlank() && tab.url.isNotBlank() &&
                runCatching { Uri.parse(tab.url).host == Uri.parse(tabUrl).host }.getOrDefault(false)
        } ?: activeTab()
    }

    private fun cacheResolvedGoogleImage(tabId: String, entry: ResolvedGoogleImage) {
        val list = resolvedGoogleImagesByTab.computeIfAbsent(tabId) { java.util.Collections.synchronizedList(mutableListOf()) }
        synchronized(list) {
            list.removeAll { it.url == entry.url && it.thumbnailUrl == entry.thumbnailUrl && it.tbnId == entry.tbnId }
            list.add(0, entry)
            while (list.size > 30) {
                list.removeAt(list.lastIndex)
            }
        }
    }

    private fun handleResolveResultJson(json: JSONObject, sender: WebExtension.MessageSender) {
        val requestId = json.optString("requestId", "")
        val originalUrl = json.optString("originalUrl", "").trim()
        val resolved = if (isRealOriginalImageUrl(originalUrl)) {
            ResolvedGoogleImage(
                url = originalUrl,
                pageOrigin = json.optString("pageOrigin", "").ifBlank { originForUrl(originalUrl).orEmpty() },
                thumbnailUrl = json.optString("thumbnailUrl", ""),
                linkUri = json.optString("linkUri", ""),
                tbnId = json.optString("tbnId", ""),
                source = json.optString("source", "on_demand")
            ).also { entry ->
                val tab = matchTabForSender(sender, json.optString("tabUrl", ""))
                cacheResolvedGoogleImage(tab.id, entry)
            }
        } else {
            null
        }
        if (requestId.isNotBlank()) {
            pendingImageLookups.remove(requestId)?.complete(resolved)
        }
    }

    fun setDownloadFolder(folderId: String?, folderName: String?) {
        _targetFolderId.value = folderId
        _targetFolderName.value = if (folderId == null) null else folderName
    }

    private val _extensionActionStatus = MutableStateFlow<String?>(null)
    val extensionActionStatus: StateFlow<String?> = _extensionActionStatus.asStateFlow()

    private var lastScrollY: Int = 0
    private var scrollAccum: Int = 0

    fun ensureRuntime(preferDark: Boolean = true, strictTracking: Boolean = true): GeckoRuntime {
        runtime?.let { return it }

        val cbSettings = ContentBlocking.Settings.Builder()
            .antiTracking(
                if (strictTracking) {
                    ContentBlocking.AntiTracking.STRICT
                } else {
                    ContentBlocking.AntiTracking.DEFAULT
                }
            )
            .enhancedTrackingProtectionLevel(
                if (strictTracking) {
                    ContentBlocking.EtpLevel.STRICT
                } else {
                    ContentBlocking.EtpLevel.DEFAULT
                }
            )
            .cookieBehavior(ContentBlocking.CookieBehavior.ACCEPT_NON_TRACKERS)
            .build()

        val settings = GeckoRuntimeSettings.Builder()
            .javaScriptEnabled(true)
            .webFontsEnabled(true)
            .preferredColorScheme(
                if (preferDark) {
                    GeckoRuntimeSettings.COLOR_SCHEME_DARK
                } else {
                    GeckoRuntimeSettings.COLOR_SCHEME_LIGHT
                }
            )
            .contentBlocking(cbSettings)
            .allowInsecureConnections(GeckoRuntimeSettings.ALLOW_ALL)
            .aboutConfigEnabled(false)
            .consoleOutput(false)
            .build()

        val rt = GeckoRuntime.create(appContext, settings)
        runtime = rt
        webExecutor = GeckoWebExecutor(rt)
        installBuiltInMediaGrabber(rt)
        installBuiltInGoogleImagesResolver(rt)

        rt.webExtensionController.promptDelegate = object : WebExtensionController.PromptDelegate {
            override fun onInstallPromptRequest(
                extension: WebExtension,
                permissions: Array<out String>,
                origins: Array<out String>,
                dataCollectionPermissions: Array<out String>
            ): GeckoResult<WebExtension.PermissionPromptResponse> {
                val res = GeckoResult<WebExtension.PermissionPromptResponse>()
                _pendingInstallPrompt.value = PendingExtensionPrompt(
                    extension = extension,
                    name = extension.metaData.name ?: extension.id,
                    version = extension.metaData.version ?: "",
                    description = extension.metaData.description ?: "",
                    permissions = permissions.toList(),
                    origins = origins.toList(),
                    result = res
                )
                return res
            }

            override fun onUpdatePrompt(
                extension: WebExtension,
                newPermissions: Array<out String>,
                newOrigins: Array<out String>,
                newDataCollectionPermissions: Array<out String>
            ): GeckoResult<AllowOrDeny> = GeckoResult.fromValue(AllowOrDeny.ALLOW)
        }

        rt.webExtensionController.setExtensionProcessDelegate(
            object : WebExtensionController.ExtensionProcessDelegate {
                override fun onDisabledProcessSpawning() {
                    rt.webExtensionController.enableExtensionProcessSpawning()
                }
            }
        )

        refreshExtensions()
        return rt
    }

    fun applyRuntimeSettings(preferDark: Boolean, strictTracking: Boolean) {
        val rt = runtime ?: return
        rt.settings.preferredColorScheme = if (preferDark) {
            GeckoRuntimeSettings.COLOR_SCHEME_DARK
        } else {
            GeckoRuntimeSettings.COLOR_SCHEME_LIGHT
        }
        rt.settings.contentBlocking.setEnhancedTrackingProtectionLevel(
            if (strictTracking) ContentBlocking.EtpLevel.STRICT else ContentBlocking.EtpLevel.DEFAULT
        )
    }

    fun activeTab(): BrowserTab =
        _tabs.value.firstOrNull { it.id == _activeTabId.value } ?: _tabs.value.first()

    private var activeExtensionTabSession: GeckoSession? = null

    /**
     * CRITICAL for GeckoView WebExtensions: marks exactly ONE session as active
     * via `WebExtensionController.setTabActive(...)` so extensions see the active tab
     * (`browser.tabs.query({ active: true })`), update badge counts, inject scripts,
     * and resolve `action.click()` popup URLs!
     */
    fun syncActiveTabForExtensions(session: GeckoSession? = activeTab().session) {
        val rt = runtime ?: return
        val prev = activeExtensionTabSession
        if (prev === session) {
            if (session != null && session.isOpen) {
                session.setActive(true)
            }
            return
        }
        if (prev != null && prev.isOpen) {
            runCatching { rt.webExtensionController.setTabActive(prev, false) }
            runCatching { prev.setActive(false) }
        }
        activeExtensionTabSession = session
        if (session != null && session.isOpen) {
            runCatching { session.setActive(true) }
            runCatching { rt.webExtensionController.setTabActive(session, true) }
            // Ensure every installed extension delegate is bound to this newly active session
            _extensions.value.forEach { info ->
                bindExtensionDelegates(info.extension, session)
            }
            android.util.Log.i("DriftExt", "Synced active tab session for ${_extensions.value.size} extension(s)")
        }
    }

    /**
     * Creates a GeckoSession with all delegates attached WITHOUT calling open(rt).
     * Required by GeckoView's NavigationDelegate.onNewSession() and WebExtension.TabDelegate.onNewTab()
     * which throw IllegalArgumentException if an already-open session is returned.
     */
    private fun createUnopenedSessionFor(tabId: String): GeckoSession {
        val tab = _tabs.value.firstOrNull { it.id == tabId } ?: activeTab()
        val useDesktop = tab.desktopMode || defaultDesktopMode
        val sessionSettings = GeckoSessionSettings.Builder()
            .usePrivateMode(tab.isPrivate)
            .userAgentMode(
                if (useDesktop) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP
                else GeckoSessionSettings.USER_AGENT_MODE_MOBILE
            )
            .viewportMode(
                if (useDesktop) GeckoSessionSettings.VIEWPORT_MODE_DESKTOP
                else GeckoSessionSettings.VIEWPORT_MODE_MOBILE
            )
            .build()

        val session = GeckoSession(sessionSettings)
        attachDelegates(session, tab.id)
        _extensions.value.forEach { info ->
            bindExtensionDelegates(info.extension, session)
        }
        updateTab(tab.id) { it.copy(session = session, desktopMode = useDesktop) }
        return session
    }

    fun ensureSessionFor(tabId: String, preferDark: Boolean = true, strictTracking: Boolean = true): GeckoSession {
        val rt = ensureRuntime(preferDark, strictTracking)
        val tab = _tabs.value.firstOrNull { it.id == tabId } ?: activeTab()
        tab.session?.let { existing ->
            if (!existing.isOpen) existing.open(rt)
            if (tab.id == _activeTabId.value) {
                syncActiveTabForExtensions(existing)
            }
            return existing
        }

        val useDesktop = tab.desktopMode || defaultDesktopMode
        val sessionSettings = GeckoSessionSettings.Builder()
            .usePrivateMode(tab.isPrivate)
            .userAgentMode(
                if (useDesktop) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP
                else GeckoSessionSettings.USER_AGENT_MODE_MOBILE
            )
            .viewportMode(
                if (useDesktop) GeckoSessionSettings.VIEWPORT_MODE_DESKTOP
                else GeckoSessionSettings.VIEWPORT_MODE_MOBILE
            )
            .build()

        val session = GeckoSession(sessionSettings)
        attachDelegates(session, tab.id)
        session.open(rt)

        // Bind installed extension action delegates to every new session.
        _extensions.value.forEach { info ->
            bindExtensionDelegates(info.extension, session)
        }

        updateTab(tab.id) { it.copy(session = session, desktopMode = useDesktop) }
        if (tab.id == _activeTabId.value) {
            syncActiveTabForExtensions(session)
        }
        return session
    }

    private fun attachDelegates(session: GeckoSession, tabId: String) {
        session.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onTitleChange(session: GeckoSession, title: String?) {
                val safeTitle = title.orEmpty()
                updateTab(tabId) { it.copy(title = safeTitle) }
                val tab = _tabs.value.firstOrNull { it.id == tabId }
                if (tab != null && !tab.isPrivate && tab.url.startsWith("http", ignoreCase = true) && safeTitle.isNotBlank()) {
                    onPageVisited?.invoke(tab.url, safeTitle)
                }
            }

            override fun onCrash(session: GeckoSession) {
                onStatusMessage?.invoke("Tab crashed — reload to restore")
                updateTab(tabId) { it.copy(isLoading = false, progress = 100) }
            }

            override fun onKill(session: GeckoSession) {
                updateTab(tabId) { it.copy(session = null, isLoading = false, progress = 100) }
            }

            override fun onContextMenu(
                session: GeckoSession,
                screenX: Int,
                screenY: Int,
                element: GeckoSession.ContentDelegate.ContextElement
            ) {
                val hasMedia = !element.srcUri.isNullOrBlank() &&
                    element.type != GeckoSession.ContentDelegate.ContextElement.TYPE_NONE
                val hasLink = !element.linkUri.isNullOrBlank()
                if (!hasMedia && !hasLink) return

                val isPrivate = _tabs.value.firstOrNull { it.id == tabId }?.isPrivate ?: false
                _activeContextMenu.value = BrowserContextMenu(
                    tabId = tabId,
                    type = element.type,
                    srcUri = element.srcUri,
                    linkUri = element.linkUri,
                    linkText = element.linkText,
                    title = element.title,
                    altText = element.altText,
                    baseUri = element.baseUri ?: _tabs.value.firstOrNull { it.id == tabId }?.url,
                    isPrivate = isPrivate,
                    screenX = screenX,
                    screenY = screenY
                )
            }

            override fun onExternalResponse(session: GeckoSession, response: WebResponse) {
                // Intercept EVERY browser download and stream-encrypt it straight into the Vault.
                handleExternalResponseToVault(response)
            }
        }

        session.scrollDelegate = object : GeckoSession.ScrollDelegate {
            override fun onScrollChanged(session: GeckoSession, scrollX: Int, scrollY: Int) {
                if (keepBarVisible) {
                    _barVisible.value = true
                    return
                }
                if (tabId != _activeTabId.value) return
                if (scrollY <= 12) {
                    scrollAccum = 0
                    lastScrollY = scrollY
                    _barVisible.value = true
                    return
                }
                val delta = scrollY - lastScrollY
                lastScrollY = scrollY
                if (delta == 0) return
                if ((delta > 0) != (scrollAccum > 0)) scrollAccum = 0
                scrollAccum += delta
                if (scrollAccum > 48) {
                    _barVisible.value = false
                    scrollAccum = 0
                } else if (scrollAccum < -28) {
                    _barVisible.value = true
                    scrollAccum = 0
                }
            }
        }

        session.progressDelegate = object : GeckoSession.ProgressDelegate {
            override fun onPageStart(session: GeckoSession, url: String) {
                val prevUrl = _tabs.value.firstOrNull { it.id == tabId }?.url.orEmpty()
                val prevHost = runCatching { Uri.parse(prevUrl).host }.getOrNull()
                val nextHost = runCatching { Uri.parse(url).host }.getOrNull()
                if (url != prevUrl && prevHost != nextHost) {
                    clearDetectedMedia(tabId)
                    resolvedGoogleImagesByTab.remove(tabId)
                }
                updateTab(tabId) {
                    it.copy(url = url, isHome = false, isLoading = true, progress = 10)
                }
            }

            override fun onProgressChange(session: GeckoSession, progress: Int) {
                updateTab(tabId) {
                    it.copy(progress = progress.coerceIn(0, 100), isLoading = progress < 100)
                }
            }

            override fun onPageStop(session: GeckoSession, success: Boolean) {
                updateTab(tabId) { it.copy(isLoading = false, progress = 100) }
                val tab = _tabs.value.firstOrNull { it.id == tabId }
                if (success && tab != null && !tab.isPrivate && tab.url.startsWith("http", ignoreCase = true)) {
                    onPageVisited?.invoke(tab.url, tab.title)
                }
            }
        }

        session.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onLocationChange(
                session: GeckoSession,
                url: String?,
                perms: MutableList<GeckoSession.PermissionDelegate.ContentPermission>,
                hasUserGesture: Boolean
            ) {
                if (url != null && url != "about:blank") {
                    updateTab(tabId) { it.copy(url = url, isHome = false) }
                }
            }

            override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) {
                updateTab(tabId) { it.copy(canGoBack = canGoBack) }
            }

            override fun onCanGoForward(session: GeckoSession, canGoForward: Boolean) {
                updateTab(tabId) { it.copy(canGoForward = canGoForward) }
            }

            override fun onLoadRequest(
                session: GeckoSession,
                request: GeckoSession.NavigationDelegate.LoadRequest
            ): GeckoResult<AllowOrDeny> {
                val uri = request.uri
                // Intercept direct .xpi links so users can install add-ons straight from AMO!
                if (uri.lowercase().endsWith(".xpi") ||
                    (uri.contains("addons.mozilla.org") && uri.contains("/downloads/file/") && uri.contains(".xpi"))
                ) {
                    installExtensionFromUrl(uri)
                    return GeckoResult.fromValue(AllowOrDeny.DENY)
                }
                return GeckoResult.fromValue(AllowOrDeny.ALLOW)
            }

            override fun onNewSession(
                session: GeckoSession,
                uri: String
            ): GeckoResult<GeckoSession> {
                val parentPrivate = _tabs.value.firstOrNull { it.id == tabId }?.isPrivate ?: false
                val newTab = createTab(
                    isPrivate = parentPrivate,
                    navigateTo = null,
                    parentTabId = tabId
                )
                // CRITICAL: Must return an UNOPENED session; GeckoView opens it internally!
                val unopenedSession = createUnopenedSessionFor(newTab.id)
                updateTab(newTab.id) { it.copy(url = uri, isHome = false) }
                return GeckoResult.fromValue(unopenedSession)
            }

            override fun onLoadError(
                session: GeckoSession,
                uri: String?,
                error: WebRequestError
            ): GeckoResult<String>? {
                onStatusMessage?.invoke("Failed to load page (${error.code})")
                return null
            }
        }

        session.promptDelegate = object : GeckoSession.PromptDelegate {
            override fun onAlertPrompt(
                session: GeckoSession,
                prompt: GeckoSession.PromptDelegate.AlertPrompt
            ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
                val result = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
                _activeWebPrompt.value = ActiveWebPrompt(
                    type = "alert",
                    title = prompt.title ?: "Alert",
                    message = prompt.message ?: ""
                ) { _, _ ->
                    result.complete(prompt.dismiss())
                }
                return result
            }

            override fun onButtonPrompt(
                session: GeckoSession,
                prompt: GeckoSession.PromptDelegate.ButtonPrompt
            ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
                val result = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
                _activeWebPrompt.value = ActiveWebPrompt(
                    type = "confirm",
                    title = prompt.title ?: "Confirm",
                    message = prompt.message ?: ""
                ) { confirmed, _ ->
                    val btn = if (confirmed) {
                        GeckoSession.PromptDelegate.ButtonPrompt.Type.POSITIVE
                    } else {
                        GeckoSession.PromptDelegate.ButtonPrompt.Type.NEGATIVE
                    }
                    result.complete(prompt.confirm(btn))
                }
                return result
            }

            override fun onTextPrompt(
                session: GeckoSession,
                prompt: GeckoSession.PromptDelegate.TextPrompt
            ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
                val result = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
                _activeWebPrompt.value = ActiveWebPrompt(
                    type = "prompt",
                    title = prompt.title ?: "Input",
                    message = prompt.message ?: "",
                    defaultValue = prompt.defaultValue ?: ""
                ) { confirmed, text ->
                    if (confirmed) result.complete(prompt.confirm(text))
                    else result.complete(prompt.dismiss())
                }
                return result
            }
        }
    }

    private fun openPopupSessionFor(
        extension: WebExtension,
        action: WebExtension.Action
    ): GeckoResult<GeckoSession> {
        val rt = ensureRuntime()
        android.util.Log.i("DriftExt", "openPopupSessionFor: ${extension.id} title=${action.title}")
        // Close any previous popup cleanly first
        _activePopup.value?.let { prev ->
            _activePopup.value = null
            runCatching { prev.session.setActive(false) }
            runCatching { prev.session.close() }
        }
        val popupSession = GeckoSession()
        popupSession.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onCloseRequest(session: GeckoSession) {
                if (_activePopup.value?.session === session) {
                    closePopup()
                }
            }
        }
        popupSession.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onNewSession(
                session: GeckoSession,
                uri: String
            ): GeckoResult<GeckoSession> {
                val newTab = createTab(isPrivate = false, navigateTo = null)
                val unopened = createUnopenedSessionFor(newTab.id)
                updateTab(newTab.id) { it.copy(url = uri, isHome = false) }
                closePopup()
                return GeckoResult.fromValue(unopened)
            }
        }
        popupSession.open(rt)
        popupSession.setActive(true)
        _activePopup.value = ActiveExtensionPopup(
            title = action.title?.takeIf { it.isNotBlank() } ?: extension.metaData.name ?: extension.id,
            session = popupSession
        )
        return GeckoResult.fromValue(popupSession)
    }

    private fun bindExtensionDelegates(extension: WebExtension, session: GeckoSession?) {
        val actionDelegate = actionDelegatesMap.getOrPut(extension.id) {
            object : WebExtension.ActionDelegate {
                override fun onBrowserAction(
                    extension: WebExtension,
                    session: GeckoSession?,
                    action: WebExtension.Action
                ) {
                    android.util.Log.i(
                        "DriftExt",
                        "onBrowserAction ext=${extension.id} session=${session != null} title=${action.title} enabled=${action.enabled}"
                    )
                    if (session == null) {
                        actionsMap[extension.id] = action
                    } else {
                        val tabId = _tabs.value.firstOrNull { it.session === session }?.id
                        if (tabId != null) {
                            sessionActionsMap["${tabId}_${extension.id}"] = action
                        } else {
                            actionsMap[extension.id] = action
                        }
                    }
                }

                override fun onPageAction(
                    extension: WebExtension,
                    session: GeckoSession?,
                    action: WebExtension.Action
                ) {
                    android.util.Log.i(
                        "DriftExt",
                        "onPageAction ext=${extension.id} session=${session != null} title=${action.title} enabled=${action.enabled}"
                    )
                    if (session == null) {
                        if (!actionsMap.containsKey(extension.id)) {
                            actionsMap[extension.id] = action
                        }
                    } else {
                        val tabId = _tabs.value.firstOrNull { it.session === session }?.id
                        if (tabId != null && !sessionActionsMap.containsKey("${tabId}_${extension.id}")) {
                            sessionActionsMap["${tabId}_${extension.id}"] = action
                        }
                    }
                }

                override fun onTogglePopup(
                    extension: WebExtension,
                    action: WebExtension.Action
                ): GeckoResult<GeckoSession> {
                    android.util.Log.i("DriftExt", "onTogglePopup ext=${extension.id}")
                    return openPopupSessionFor(extension, action)
                }

                override fun onOpenPopup(
                    extension: WebExtension,
                    action: WebExtension.Action
                ): GeckoResult<GeckoSession> {
                    android.util.Log.i("DriftExt", "onOpenPopup ext=${extension.id}")
                    return openPopupSessionFor(extension, action)
                }
            }
        }

        extension.setActionDelegate(actionDelegate)
        extension.tabDelegate = object : WebExtension.TabDelegate {
            override fun onNewTab(
                source: WebExtension,
                createDetails: WebExtension.CreateTabDetails
            ): GeckoResult<GeckoSession> {
                val targetUrl = createDetails.url
                val tab = createTab(
                    isPrivate = false,
                    navigateTo = null,
                    parentTabId = _activeTabId.value
                )
                // CRITICAL: Must return an UNOPENED session; GeckoView opens it internally!
                val unopenedSession = createUnopenedSessionFor(tab.id)
                if (!targetUrl.isNullOrBlank()) {
                    updateTab(tab.id) { it.copy(url = targetUrl, isHome = false) }
                }
                return GeckoResult.fromValue(unopenedSession)
            }

            override fun onOpenOptionsPage(source: WebExtension) {
                val url = source.metaData.optionsPageUrl
                if (!url.isNullOrBlank()) {
                    createTab(isPrivate = false, navigateTo = url)
                }
            }
        }

        if (session != null && session.isOpen) {
            runCatching {
                session.webExtensionController.setActionDelegate(extension, actionDelegate)
            }
        }
    }

    fun showBar() {
        _barVisible.value = true
        scrollAccum = 0
    }

    fun dismissContextMenu() {
        _activeContextMenu.value = null
    }

    fun downloadImageFromContextMenu(cm: BrowserContextMenu) {
        val previewSrc = cm.srcUri?.takeIf { it.isNotBlank() } ?: return
        val repo = vaultRepository ?: run {
            onStatusMessage?.invoke("Vault not ready")
            return
        }

        scope.launch {
            val isGoogleImages = isGoogleImagesContext(cm.baseUri, previewSrc, cm.linkUri)
            if (isGoogleImages) {
                var resolved = findCachedOriginalImage(cm)
                if (resolved == null) {
                    resolved = requestOnDemandGoogleImageResolve(cm)
                }
                if (resolved == null) {
                    resolved = extractImgresFromLink(cm.linkUri)
                }

                val candidateUrl = resolved?.url?.takeIf { isRealOriginalImageUrl(it) }
                if (candidateUrl != null && candidateUrl != previewSrc) {
                    val saved = fetchAndIngestValidatedImage(
                        repo = repo,
                        url = candidateUrl,
                        isPrivate = cm.isPrivate,
                        tabId = cm.tabId
                    )
                    if (saved) return@launch

                    // Original host blocked, timed out, or returned non-image content -> fall back gracefully
                    val fallbackSaved = savePreviewFallback(repo, previewSrc, cm.isPrivate, cm.tabId)
                    if (fallbackSaved) {
                        onStatusMessage?.invoke("Original blocked or invalid — saved preview image")
                    } else {
                        onStatusMessage?.invoke("Image download failed")
                    }
                    return@launch
                }

                // Could not resolve an external original URL -> fall back to preview image
                val fallbackSaved = savePreviewFallback(repo, previewSrc, cm.isPrivate, cm.tabId)
                if (fallbackSaved) {
                    onStatusMessage?.invoke("Original unavailable — saved preview image")
                } else {
                    onStatusMessage?.invoke("Image download failed")
                }
                return@launch
            }

            // Non-Google Images: still validate Content-Type starts with image/ and HTTP 2xx
            val ok = savePreviewFallback(repo, previewSrc, cm.isPrivate, cm.tabId)
            if (!ok) {
                onStatusMessage?.invoke("Image download failed")
            }
        }
    }

    private suspend fun savePreviewFallback(
        repo: VaultRepository,
        url: String,
        isPrivate: Boolean,
        tabId: String
    ): Boolean {
        if (url.startsWith("data:", ignoreCase = true)) {
            return ingestDataImageUri(repo, url)
        }
        return fetchAndIngestValidatedImage(
            repo = repo,
            url = url,
            isPrivate = isPrivate,
            tabId = tabId
        )
    }

    private suspend fun ingestDataImageUri(
        repo: VaultRepository,
        dataUri: String
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            val comma = dataUri.indexOf(',')
            if (comma <= 0) return@withContext false
            val meta = dataUri.substring(5, comma)
            val mime = meta.substringBefore(';').trim().lowercase()
            if (!mime.startsWith("image/")) return@withContext false
            val payload = dataUri.substring(comma + 1)
            val bytes = if (meta.contains(";base64", ignoreCase = true)) {
                Base64.getDecoder().decode(payload)
            } else {
                URLDecoder.decode(payload, "UTF-8").toByteArray(Charsets.UTF_8)
            }
            if (bytes.isEmpty() || looksLikeHtml(bytes, bytes.size)) {
                bytes.fill(0)
                return@withContext false
            }
            val item = repo.ingestBrowserDownload(
                url = "data:$mime",
                suggestedName = "vault_${System.currentTimeMillis()}",
                mimeType = mime,
                contentLength = bytes.size.toLong(),
                inputStream = ByteArrayInputStream(bytes),
                albumId = _targetFolderId.value
            )
            bytes.fill(0)
            item != null
        } catch (_: Exception) {
            false
        }
    }

    private suspend fun fetchAndIngestValidatedImage(
        repo: VaultRepository,
        url: String,
        isPrivate: Boolean,
        tabId: String
    ): Boolean {
        if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
            return false
        }
        val executor = withContext(Dispatchers.Main) {
            ensureRuntime()
            webExecutor
        } ?: return false

        val tabDesktop = _tabs.value.firstOrNull { it.id == tabId }?.desktopMode ?: defaultDesktopMode
        val reqBuilder = WebRequest.Builder(url)
            .header("User-Agent", buildRealisticUserAgent(tabDesktop))
            .header("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8")
        // Set Referer to the source image host's origin (not google.com) to bypass hotlink blocks
        originForUrl(url)?.let { hostOrigin ->
            if (!isGoogleHost(hostOrigin)) {
                reqBuilder.referrer(hostOrigin)
            }
        }
        val flags = if (isPrivate) {
            GeckoWebExecutor.FETCH_FLAGS_PRIVATE
        } else {
            GeckoWebExecutor.FETCH_FLAGS_NONE
        }

        val deferred = CompletableDeferred<WebResponse?>()
        val timedOut = AtomicBoolean(false)
        try {
            executor.fetch(reqBuilder.build(), flags).accept(
                { response ->
                    if (timedOut.get()) {
                        runCatching { response?.body?.close() }
                    } else {
                        deferred.complete(response)
                    }
                },
                { _ ->
                    if (!timedOut.get()) {
                        deferred.complete(null)
                    }
                }
            )
        } catch (_: Exception) {
            return false
        }

        val response = withTimeoutOrNull(IMAGE_FETCH_TIMEOUT_MS) {
            deferred.await()
        } ?: run {
            timedOut.set(true)
            return false
        }

        // Hard rule: strictly require HTTP 2xx before writing
        if (response.statusCode !in 200..299) {
            runCatching { response.body?.close() }
            return false
        }

        val rawStream = response.body ?: return false
        val headers = response.headers
        val rawContentType = headers.entries
            .firstOrNull { it.key.equals("content-type", ignoreCase = true) }
            ?.value.orEmpty()
        val cleanMime = rawContentType.substringBefore(';').trim().lowercase()

        // Hard rule: verify Content-Type starts with image/ (never save HTML error/challenge pages)
        if (!cleanMime.startsWith("image/")) {
            runCatching { rawStream.close() }
            return false
        }

        val contentLength = headers.entries
            .firstOrNull { it.key.equals("content-length", ignoreCase = true) }
            ?.value?.trim()?.toLongOrNull() ?: -1L
        val disposition = headers.entries
            .firstOrNull { it.key.equals("content-disposition", ignoreCase = true) }
            ?.value

        // Extra defense-in-depth: peek leading bytes to reject HTML mislabelled as image/*
        val checkedStream = withContext(Dispatchers.IO) {
            val pb = PushbackInputStream(rawStream, 64)
            val peek = ByteArray(64)
            val read = runCatching { pb.read(peek) }.getOrDefault(-1)
            if (read <= 0) {
                runCatching { pb.close() }
                return@withContext null
            }
            if (looksLikeHtml(peek, read)) {
                runCatching { pb.close() }
                return@withContext null
            }
            pb.unread(peek, 0, read)
            pb as InputStream
        } ?: return false

        val fileName = parseDispositionFilename(disposition)
            ?: deriveFilenameFromUrl(response.uri.ifBlank { url })

        val saved = repo.ingestBrowserDownload(
            url = response.uri.ifBlank { url },
            suggestedName = fileName,
            mimeType = cleanMime,
            contentLength = contentLength,
            inputStream = checkedStream,
            albumId = _targetFolderId.value
        )
        return saved != null
    }

    private fun looksLikeHtml(bytes: ByteArray, length: Int): Boolean {
        if (length <= 0) return false
        val snippet = String(bytes, 0, length.coerceAtMost(64), Charsets.ISO_8859_1)
            .trimStart()
            .lowercase()
        return snippet.startsWith("<!doctype") ||
            snippet.startsWith("<html") ||
            snippet.startsWith("<head") ||
            snippet.startsWith("<body") ||
            snippet.startsWith("<script") ||
            snippet.startsWith("<!--")
    }

    private fun buildRealisticUserAgent(desktopMode: Boolean): String {
        val ver = runCatching { org.mozilla.geckoview.BuildConfig.MOZ_APP_VERSION }
            .getOrNull()?.takeIf { it.isNotBlank() } ?: "162.0"
        val major = ver.substringBefore('.')
        val uaVer = "$major.0"
        return if (desktopMode) {
            "Mozilla/5.0 (X11; Linux x86_64; rv:$uaVer) Gecko/20100101 Firefox/$uaVer"
        } else {
            "Mozilla/5.0 (Android 14; Mobile; rv:$uaVer) Gecko/$uaVer Firefox/$uaVer"
        }
    }

    private fun isGoogleHost(urlOrOrigin: String?): Boolean {
        if (urlOrOrigin.isNullOrBlank()) return false
        val host = runCatching { Uri.parse(urlOrOrigin).host }.getOrNull() ?: return false
        return GOOGLE_HOST_REGEX.containsMatchIn(host)
    }

    private fun isGoogleThumbnailUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return false
        val host = uri.host?.lowercase() ?: return false
        if (THUMB_HOST_REGEX.containsMatchIn(host)) return true
        return host.endsWith(".gstatic.com") && uri.path.orEmpty().startsWith("/images")
    }

    private fun isGoogleImagesContext(baseUri: String?, srcUri: String?, linkUri: String?): Boolean {
        if (isGoogleThumbnailUrl(srcUri)) return true
        if (!linkUri.isNullOrBlank() && isGoogleHost(linkUri) &&
            (linkUri.contains("imgurl=", ignoreCase = true) || linkUri.contains("/imgres", ignoreCase = true))
        ) {
            return true
        }
        if (baseUri.isNullOrBlank()) return false
        val uri = runCatching { Uri.parse(baseUri) }.getOrNull() ?: return false
        val host = uri.host?.lowercase() ?: return false
        if (!GOOGLE_HOST_REGEX.containsMatchIn(host)) return false
        val path = uri.path.orEmpty().lowercase()
        val query = uri.query.orEmpty().lowercase()
        return host.startsWith("images.") ||
            path.startsWith("/imgres") ||
            path.startsWith("/imghp") ||
            query.contains("tbm=isch") ||
            query.contains("udm=2") ||
            query.contains("imgurl=")
    }

    private fun isRealOriginalImageUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
            return false
        }
        if (isGoogleThumbnailUrl(url)) return false
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return false
        val host = uri.host?.lowercase() ?: return false
        if (GOOGLE_HOST_REGEX.containsMatchIn(host)) {
            val path = uri.path.orEmpty().lowercase()
            if (path.startsWith("/images") || path.startsWith("/imgres") ||
                path.startsWith("/url") || path == "/search" || path == "/imghp"
            ) {
                return false
            }
        }
        return true
    }

    private fun originForUrl(url: String?): String? {
        if (url.isNullOrBlank()) return null
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null
        val authority = uri.encodedAuthority?.takeIf { it.isNotBlank() } ?: return null
        return "$scheme://$authority/"
    }

    private fun extractTbnIdFromUrl(url: String?): String {
        if (url.isNullOrBlank()) return ""
        val q = runCatching { Uri.parse(url).getQueryParameter("q") }.getOrNull().orEmpty()
        return if (q.startsWith("tbn:")) q.removePrefix("tbn:").substringBefore(':') else ""
    }

    private fun extractImgresFromLink(linkUri: String?): ResolvedGoogleImage? {
        if (linkUri.isNullOrBlank()) return null
        val uri = runCatching { Uri.parse(linkUri) }.getOrNull() ?: return null
        val imgUrl = uri.getQueryParameter("imgurl")?.trim() ?: return null
        if (!isRealOriginalImageUrl(imgUrl)) return null
        val imgRef = uri.getQueryParameter("imgrefurl")?.trim()
        return ResolvedGoogleImage(
            url = imgUrl,
            pageOrigin = originForUrl(imgRef) ?: originForUrl(imgUrl).orEmpty(),
            thumbnailUrl = "",
            linkUri = linkUri,
            tbnId = "",
            source = "native_imgres"
        )
    }

    private fun findCachedOriginalImage(cm: BrowserContextMenu): ResolvedGoogleImage? {
        val list = resolvedGoogleImagesByTab[cm.tabId] ?: return null
        val src = cm.srcUri.orEmpty()
        val link = cm.linkUri.orEmpty()
        val tbn = extractTbnIdFromUrl(src)
        val now = System.currentTimeMillis()
        synchronized(list) {
            if (src.isNotBlank()) {
                list.firstOrNull { it.thumbnailUrl == src || it.url == src }?.let { return it }
            }
            if (link.isNotBlank()) {
                list.firstOrNull { it.linkUri.isNotBlank() && it.linkUri == link }?.let { return it }
            }
            if (tbn.isNotBlank()) {
                list.firstOrNull { it.tbnId.isNotBlank() && it.tbnId == tbn }?.let { return it }
            }
            if (src.startsWith("data:", ignoreCase = true)) {
                list.firstOrNull { now - it.timestampMs < 10_000L }?.let { return it }
            }
        }
        return null
    }

    private suspend fun requestOnDemandGoogleImageResolve(cm: BrowserContextMenu): ResolvedGoogleImage? {
        val port = googleImagesPort ?: return null
        val requestId = UUID.randomUUID().toString()
        val deferred = CompletableDeferred<ResolvedGoogleImage?>()
        pendingImageLookups[requestId] = deferred
        return try {
            val payload = JSONObject()
                .put("type", "resolve_image")
                .put("requestId", requestId)
                .put("srcUri", cm.srcUri.orEmpty())
                .put("linkUri", cm.linkUri.orEmpty())
                .put("title", cm.title.orEmpty())
                .put("altText", cm.altText.orEmpty())
                .put("tabUrl", cm.baseUri.orEmpty())
            withContext(Dispatchers.Main) {
                port.postMessage(payload)
            }
            withTimeoutOrNull(RESOLVE_LOOKUP_TIMEOUT_MS) {
                deferred.await()
            }
        } catch (_: Exception) {
            null
        } finally {
            pendingImageLookups.remove(requestId)
        }
    }

    /**
     * Downloads any URL (image, video, audio, or file) directly into the encrypted Vault
     * using GeckoView's own network stack (`GeckoWebExecutor`), preserving session cookies,
     * Referer, and private mode. Handles `data:` URIs in-memory too.
     * ZERO bytes are ever saved to public Downloads or Gallery.
     */
    fun downloadUrlToVault(
        url: String,
        referrer: String? = null,
        isPrivate: Boolean = false,
        suggestedFileName: String? = null
    ) {
        val repo = vaultRepository ?: run {
            onStatusMessage?.invoke("Vault not ready")
            return
        }

        // Handle inline data:image/...;base64,... directly in memory
        if (url.startsWith("data:", ignoreCase = true)) {
            scope.launch {
                try {
                    val comma = url.indexOf(',')
                    if (comma <= 0) throw IllegalArgumentException("Invalid data URI")
                    val meta = url.substring(5, comma)
                    val mime = meta.substringBefore(';').ifBlank { "image/png" }
                    val payload = url.substring(comma + 1)
                    val bytes = if (meta.contains(";base64", ignoreCase = true)) {
                        Base64.getDecoder().decode(payload)
                    } else {
                        URLDecoder.decode(payload, "UTF-8").toByteArray(Charsets.UTF_8)
                    }
                    val name = suggestedFileName ?: "vault_${System.currentTimeMillis()}"
                    val item = repo.ingestBrowserDownload(
                        url = "data:$mime",
                        suggestedName = name,
                        mimeType = mime,
                        contentLength = bytes.size.toLong(),
                        inputStream = ByteArrayInputStream(bytes),
                        albumId = _targetFolderId.value
                    )
                    bytes.fill(0)
                    if (item == null) {
                        onStatusMessage?.invoke("Save failed")
                    }
                } catch (e: Exception) {
                    onStatusMessage?.invoke("Save failed: ${e.message}")
                }
            }
            return
        }

        ensureRuntime()
        val executor = webExecutor ?: return
        val reqBuilder = WebRequest.Builder(url)
        if (!referrer.isNullOrBlank() && referrer.startsWith("http", ignoreCase = true)) {
            reqBuilder.referrer(referrer)
        }
        val flags = if (isPrivate) {
            GeckoWebExecutor.FETCH_FLAGS_PRIVATE
        } else {
            GeckoWebExecutor.FETCH_FLAGS_NONE
        }

        executor.fetch(reqBuilder.build(), flags).accept(
            { response ->
                if (response == null) {
                    onStatusMessage?.invoke("Download failed")
                    return@accept
                }
                if (response.statusCode >= 400) {
                    runCatching { response.body?.close() }
                    onStatusMessage?.invoke("Download failed (HTTP ${response.statusCode})")
                    return@accept
                }
                handleExternalResponseToVault(response, suggestedFileName)
            },
            { err ->
                onStatusMessage?.invoke("Download failed: ${err?.message ?: "network error"}")
            }
        )
    }

    private fun handleExternalResponseToVault(
        response: WebResponse,
        overrideName: String? = null
    ) {
        val repo = vaultRepository ?: run {
            runCatching { response.body?.close() }
            onStatusMessage?.invoke("Vault not ready")
            return
        }
        val stream = response.body ?: run {
            onStatusMessage?.invoke("Download has no body")
            return
        }
        val headers = response.headers
        val contentType = headers.entries
            .firstOrNull { it.key.equals("content-type", ignoreCase = true) }
            ?.value ?: "application/octet-stream"
        val contentLength = headers.entries
            .firstOrNull { it.key.equals("content-length", ignoreCase = true) }
            ?.value?.trim()?.toLongOrNull() ?: -1L
        val disposition = headers.entries
            .firstOrNull { it.key.equals("content-disposition", ignoreCase = true) }
            ?.value

        val fileName = overrideName?.takeIf { it.isNotBlank() }
            ?: parseDispositionFilename(disposition)
            ?: deriveFilenameFromUrl(response.uri)

        scope.launch {
            val saved = repo.ingestBrowserDownload(
                url = response.uri,
                suggestedName = fileName,
                mimeType = contentType,
                contentLength = contentLength,
                inputStream = stream,
                albumId = _targetFolderId.value
            )
            if (saved == null) {
                onStatusMessage?.invoke("Failed to save $fileName")
            }
        }
    }

    private fun parseDispositionFilename(header: String?): String? {
        if (header.isNullOrBlank()) return null
        val utf8Match = Regex("""filename\*\s*=\s*UTF-8''([^;\r\n]+)""", RegexOption.IGNORE_CASE)
            .find(header)
        if (utf8Match != null) {
            return runCatching {
                URLDecoder.decode(utf8Match.groupValues[1].trim(), "UTF-8")
            }.getOrNull()?.let { sanitizeName(it) }
        }
        val plainMatch = Regex("""filename\s*=\s*"?([^";\r\n]+)"?""", RegexOption.IGNORE_CASE)
            .find(header)
        if (plainMatch != null) {
            return sanitizeName(plainMatch.groupValues[1].trim())
        }
        return null
    }

    private fun deriveFilenameFromUrl(url: String): String {
        val last = runCatching {
            val path = Uri.parse(url).lastPathSegment
            if (!path.isNullOrBlank()) URLDecoder.decode(path, "UTF-8") else null
        }.getOrNull()
        return if (!last.isNullOrBlank()) sanitizeName(last) else "download_${System.currentTimeMillis()}"
    }

    private fun sanitizeName(raw: String): String {
        val cleaned = raw.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim()
        return cleaned.ifBlank { "download_${System.currentTimeMillis()}" }.take(120)
    }

    fun dismissWebPrompt(confirmed: Boolean, text: String = "") {
        val current = _activeWebPrompt.value ?: return
        _activeWebPrompt.value = null
        current.onResult(confirmed, text)
    }

    fun resolveInstallPrompt(allow: Boolean, allowPrivate: Boolean = true) {
        val pending = _pendingInstallPrompt.value ?: return
        _pendingInstallPrompt.value = null
        pending.result.complete(
            WebExtension.PermissionPromptResponse(
                /* isPermissionsGranted = */ allow,
                /* isPrivateModeGranted = */ allow && allowPrivate,
                /* isTechnicalAndInteractionDataGranted = */ false
            )
        )
    }

    fun closePopup() {
        val popup = _activePopup.value ?: return
        _activePopup.value = null
        runCatching { popup.session.setActive(false) }
        runCatching { popup.session.close() }
        // Restore active state on the main browser tab
        syncActiveTabForExtensions(activeTab().session)
    }

    fun openExtensionPopup(info: InstalledExtensionInfo) {
        val rt = ensureRuntime()
        val tab = activeTab()
        val activeSession = tab.session
        // Always ensure GeckoView knows which tab is active BEFORE triggering click()!
        if (activeSession != null && activeSession.isOpen) {
            syncActiveTabForExtensions(activeSession)
        }
        // Re-bind delegate so mDelegateController.getActionDelegate() is guaranteed non-null
        bindExtensionDelegates(info.extension, activeSession)

        val globalAction = actionsMap[info.id]
        val sessionAction = sessionActionsMap["${tab.id}_${info.id}"]
        val resolvedAction = when {
            sessionAction != null && globalAction != null -> sessionAction.withDefault(globalAction)
            sessionAction != null -> sessionAction
            else -> globalAction
        }

        android.util.Log.i(
            "DriftExt",
            "openExtensionPopup id=${info.id} enabled=${info.enabled} hasGlobal=${globalAction != null} hasSession=${sessionAction != null} hasOptions=${!info.optionsPageUrl.isNullOrBlank()}"
        )

        if (!info.enabled) {
            onStatusMessage?.invoke("Enable ${info.name} first")
            return
        }

        if (resolvedAction != null) {
            resolvedAction.click()
            // Some extensions need a short nudge if they don't register a popup HTML on mobile
            if (!info.optionsPageUrl.isNullOrBlank()) {
                android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                    if (_activePopup.value == null && activeTab().url != info.optionsPageUrl) {
                        android.util.Log.w("DriftExt", "Popup did not open for ${info.id} — trying options page fallback")
                    }
                }, 400L)
            }
        } else if (!info.optionsPageUrl.isNullOrBlank()) {
            val newTab = createTab(isPrivate = false, navigateTo = info.optionsPageUrl)
            _activeTabId.value = newTab.id
        } else {
            onStatusMessage?.invoke("${info.name} has no popup UI (open a webpage first or check Options)")
        }
    }

    fun createTab(
        isPrivate: Boolean = false,
        navigateTo: String? = null,
        parentTabId: String? = null
    ): BrowserTab {
        val tab = BrowserTab(
            parentTabId = parentTabId,
            isPrivate = isPrivate,
            url = navigateTo.orEmpty(),
            isHome = navigateTo.isNullOrBlank(),
            desktopMode = defaultDesktopMode
        )
        _tabs.value = _tabs.value + tab
        _activeTabId.value = tab.id
        if (!navigateTo.isNullOrBlank()) {
            ensureSessionFor(tab.id).loadUri(navigateTo)
        }
        return tab
    }

    fun selectTab(tabId: String) {
        val tab = _tabs.value.firstOrNull { it.id == tabId } ?: return
        _activeTabId.value = tabId
        _barVisible.value = true
        scrollAccum = 0
        syncActiveTabForExtensions(tab.session)
    }

    fun closeTab(tabId: String) {
        val list = _tabs.value
        val index = list.indexOfFirst { it.id == tabId }
        if (index == -1) return
        val removed = list[index]
        if (activeExtensionTabSession === removed.session) {
            activeExtensionTabSession = null
        }
        clearDetectedMedia(tabId)
        resolvedGoogleImagesByTab.remove(tabId)
        runCatching { removed.session?.close() }
        val remaining = list.filterNot { it.id == tabId }
        if (remaining.isEmpty()) {
            val fresh = BrowserTab(desktopMode = defaultDesktopMode)
            _tabs.value = listOf(fresh)
            _activeTabId.value = fresh.id
            syncActiveTabForExtensions(null)
        } else {
            _tabs.value = remaining
            if (_activeTabId.value == tabId) {
                // Return to the parent tab that opened this tab if it still exists!
                val parentTab = removed.parentTabId?.let { pid -> remaining.firstOrNull { it.id == pid } }
                val nextTab = parentTab ?: remaining[index.coerceAtMost(remaining.lastIndex)]
                _activeTabId.value = nextTab.id
                syncActiveTabForExtensions(nextTab.session)
            }
        }
    }

    fun navigate(url: String) {
        val tab = activeTab()
        updateTab(tab.id) { it.copy(url = url, isHome = false, progress = 5, isLoading = true) }
        ensureSessionFor(tab.id).loadUri(url)
    }

    fun goHome() {
        updateTab(activeTab().id) { it.copy(isHome = true) }
        _barVisible.value = true
        scrollAccum = 0
    }

    fun goBack() {
        val tab = activeTab()
        if (tab.isHome) return
        if (tab.canGoBack) {
            tab.session?.goBack()
        } else if (tab.parentTabId != null && _tabs.value.any { it.id == tab.parentTabId }) {
            // Child tab opened from a link: close it and jump straight back to the parent tab!
            closeTab(tab.id)
        } else {
            goHome()
        }
    }

    fun goForward() {
        val tab = activeTab()
        if (tab.isHome && tab.url.isNotBlank()) {
            updateTab(tab.id) { it.copy(isHome = false) }
        } else {
            tab.session?.goForward()
        }
    }

    fun reload() {
        activeTab().session?.reload()
    }

    fun toggleDesktopMode() {
        val next = !defaultDesktopMode
        defaultDesktopMode = next
        onDesktopModeChanged?.invoke(next)
        // Apply persistently to ALL open tabs so new tabs & reloads remember your choice!
        _tabs.value.forEach { tab ->
            tab.session?.settings?.userAgentMode = if (next) {
                GeckoSessionSettings.USER_AGENT_MODE_DESKTOP
            } else {
                GeckoSessionSettings.USER_AGENT_MODE_MOBILE
            }
            tab.session?.settings?.viewportMode = if (next) {
                GeckoSessionSettings.VIEWPORT_MODE_DESKTOP
            } else {
                GeckoSessionSettings.VIEWPORT_MODE_MOBILE
            }
        }
        _tabs.value = _tabs.value.map { it.copy(desktopMode = next) }
        activeTab().session?.reload()
    }

    fun refreshExtensions() {
        val rt = runtime ?: return
        val currentSession = activeTab().session
        rt.webExtensionController.list().accept(
            { list ->
                val rawList = (list ?: emptyList()).filterNot {
                    it.id == MEDIA_GRABBER_ID || it.id == GOOGLE_IMAGES_RESOLVER_ID
                }
                android.util.Log.i("DriftExt", "refreshExtensions found ${rawList.size} extension(s): ${rawList.map { "${it.id}(enabled=${it.metaData.enabled})" }}")
                val mapped = rawList.map { ext ->
                    bindExtensionDelegates(ext, currentSession)
                    InstalledExtensionInfo(
                        id = ext.id,
                        name = ext.metaData.name ?: ext.id,
                        version = ext.metaData.version ?: "",
                        description = ext.metaData.description ?: "",
                        enabled = ext.metaData.enabled,
                        optionsPageUrl = ext.metaData.optionsPageUrl,
                        extension = ext
                    )
                }
                _extensions.value = mapped
                if (currentSession != null && currentSession.isOpen) {
                    syncActiveTabForExtensions(currentSession)
                }
            },
            { err ->
                android.util.Log.e("DriftExt", "refreshExtensions failed", err)
                onStatusMessage?.invoke("Failed to list extensions")
            }
        )
    }

    fun installExtensionFromUrl(url: String) {
        val rt = ensureRuntime()
        _extensionActionStatus.value = "Downloading & installing extension…"
        rt.webExtensionController.install(url).accept(
            { ext ->
                _extensionActionStatus.value = null
                if (ext != null) {
                    bindExtensionDelegates(ext, activeTab().session)
                    onStatusMessage?.invoke("Installed ${ext.metaData.name ?: ext.id}")
                }
                refreshExtensions()
            },
            { err ->
                _extensionActionStatus.value = null
                onStatusMessage?.invoke("Install failed: ${err?.message ?: "unknown error"}")
            }
        )
    }

    suspend fun installExtensionFromUri(uri: Uri) = withContext(Dispatchers.IO) {
        val tmpDir = File(appContext.cacheDir, "xpi_import").apply { mkdirs() }
        val tmpFile = File(tmpDir, "ext_${UUID.randomUUID()}.xpi")
        try {
            appContext.contentResolver.openInputStream(uri)?.use { src ->
                FileOutputStream(tmpFile).use { dst -> src.copyTo(dst) }
            } ?: run {
                withContext(Dispatchers.Main) {
                    onStatusMessage?.invoke("Could not read .xpi file")
                }
                return@withContext
            }
            val fileUri = Uri.fromFile(tmpFile).toString()
            withContext(Dispatchers.Main) {
                val rt = ensureRuntime()
                _extensionActionStatus.value = "Installing local extension…"
                rt.webExtensionController.install(fileUri).accept(
                    { ext ->
                        tmpFile.delete()
                        _extensionActionStatus.value = null
                        if (ext != null) {
                            bindExtensionDelegates(ext, activeTab().session)
                            onStatusMessage?.invoke("Installed ${ext.metaData.name ?: ext.id}")
                        }
                        refreshExtensions()
                    },
                    { err ->
                        tmpFile.delete()
                        _extensionActionStatus.value = null
                        onStatusMessage?.invoke("Install failed: ${err?.message ?: "invalid .xpi"}")
                    }
                )
            }
        } catch (e: Exception) {
            tmpFile.delete()
            withContext(Dispatchers.Main) {
                _extensionActionStatus.value = null
                onStatusMessage?.invoke("Install error: ${e.message}")
            }
        }
    }

    fun toggleExtension(info: InstalledExtensionInfo) {
        val rt = runtime ?: return
        val op = if (info.enabled) {
            rt.webExtensionController.disable(info.extension, WebExtensionController.EnableSource.USER)
        } else {
            rt.webExtensionController.enable(info.extension, WebExtensionController.EnableSource.USER)
        }
        op.accept(
            { refreshExtensions() },
            { onStatusMessage?.invoke("Failed to update ${info.name}") }
        )
    }

    fun uninstallExtension(info: InstalledExtensionInfo) {
        val rt = runtime ?: return
        rt.webExtensionController.uninstall(info.extension).accept(
            {
                actionsMap.remove(info.id)
                onStatusMessage?.invoke("Removed ${info.name}")
                refreshExtensions()
            },
            { onStatusMessage?.invoke("Failed to uninstall ${info.name}") }
        )
    }

    fun clearBrowsingData(onDone: () -> Unit) {
        val rt = runtime
        if (rt == null) {
            onDone()
            return
        }
        val flags = StorageController.ClearFlags.COOKIES or
            StorageController.ClearFlags.SITE_DATA or
            StorageController.ClearFlags.ALL_CACHES
        rt.storageController.clearData(flags).accept(
            {
                onStatusMessage?.invoke("Cleared cookies, cache & site data")
                onDone()
            },
            {
                onStatusMessage?.invoke("Could not clear some site data")
                onDone()
            }
        )
    }

    private fun updateTab(tabId: String, transform: (BrowserTab) -> BrowserTab) {
        _tabs.value = _tabs.value.map { if (it.id == tabId) transform(it) else it }
    }
}
