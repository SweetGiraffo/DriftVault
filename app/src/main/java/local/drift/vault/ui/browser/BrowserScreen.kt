package local.drift.vault.ui.browser

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.BookmarkRemove
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.launch
import local.drift.vault.browser.ExtensionCatalog
import local.drift.vault.browser.GeckoEngine
import local.drift.vault.data.BrowserBookmark
import local.drift.vault.data.BrowserPrefsRepository
import local.drift.vault.data.SearchEngine
import local.drift.vault.data.VaultRepository
import local.drift.vault.data.formatBytes
import local.drift.vault.ui.theme.BrandHeading
import local.drift.vault.ui.theme.DriftColors
import local.drift.vault.ui.theme.OneUiShapes
import local.drift.vault.ui.theme.nothingDotGrid
import org.mozilla.geckoview.GeckoView

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserScreen(
    engine: GeckoEngine,
    browserPrefs: BrowserPrefsRepository,
    repository: VaultRepository,
    onOpenVault: () -> Unit,
    onOpenSettings: () -> Unit,
    onLockNow: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val tabs by engine.tabs.collectAsState()
    val activeTabId by engine.activeTabId.collectAsState()
    val extensions by engine.extensions.collectAsState()
    val bookmarks by browserPrefs.bookmarks.collectAsState()
    val history by browserPrefs.history.collectAsState()
    val downloads by repository.downloads.collectAsState()
    val detectedMediaMap by engine.detectedMediaByTab.collectAsState()
    val pendingPrompt by engine.pendingInstallPrompt.collectAsState()
    val activePopup by engine.activePopup.collectAsState()
    val activeWebPrompt by engine.activeWebPrompt.collectAsState()
    val activeContextMenu by engine.activeContextMenu.collectAsState()
    val barVisible by engine.barVisible.collectAsState()
    val targetFolderName by engine.targetFolderName.collectAsState()

    val currentTab = tabs.firstOrNull { it.id == activeTabId } ?: tabs.first()
    val detectedMedia = detectedMediaMap[currentTab.id].orEmpty()
    val activeDownloadsList = downloads.filter { !it.completed && !it.failed }
    val activeDownloadCount = activeDownloadsList.size

    var showTabsSheet by remember { mutableStateOf(false) }
    var showMenuSheet by remember { mutableStateOf(false) }
    var showExtensionsSheet by remember { mutableStateOf(false) }
    var showDownloadsSheet by remember { mutableStateOf(false) }
    var showMediaGrabberSheet by remember { mutableStateOf(false) }
    var showHistorySheet by remember { mutableStateOf(false) }
    var showSearchEngineDialog by remember { mutableStateOf(false) }
    var currentSearchEngine by remember { mutableStateOf(browserPrefs.searchEngine) }
    var keepBarAlwaysVisible by remember { mutableStateOf(browserPrefs.keepBarVisible) }
    var urlInput by remember { mutableStateOf("") }
    var urlFocused by remember { mutableStateOf(false) }
    var rootSize by remember { mutableStateOf(IntSize.Zero) }

    LaunchedEffect(currentTab.url, currentTab.isHome, urlFocused) {
        if (!urlFocused) {
            urlInput = if (currentTab.isHome) "" else {
                Uri.parse(currentTab.url).host?.removePrefix("www.") ?: currentTab.url
            }
        }
    }

    fun submitUrl(raw: String) {
        val s = raw.trim()
        if (s.isEmpty()) return
        val resolved = resolveInputToUrl(s, currentSearchEngine.searchUrlPrefix)
        engine.navigate(resolved)
    }

    fun copyToClipboard(label: String, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
        onShowMessage("Copied to clipboard")
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(DriftColors.Black)
            .onSizeChanged { rootSize = it }
    ) {
        // 100% full-screen Start Page or live GeckoView surface
        if (currentTab.isHome) {
            BrowserStartPage(
                isPrivate = currentTab.isPrivate,
                extensionCount = extensions.size,
                targetFolderName = targetFolderName,
                onClearTargetFolder = { engine.setDownloadFolder(null, null) },
                bookmarks = bookmarks,
                onSearchSubmit = ::submitUrl,
                onOpenExtensions = { showExtensionsSheet = true },
                onOpenVault = onOpenVault,
                onNavigate = { engine.navigate(it) },
                onRemoveBookmark = { url ->
                    scope.launch { browserPrefs.removeBookmark(url) }
                }
            )
        } else {
            val activeSession = remember(currentTab.id, currentTab.session) {
                engine.ensureSessionFor(
                    tabId = currentTab.id,
                    preferDark = browserPrefs.preferDarkSites,
                    strictTracking = browserPrefs.strictTrackingProtection
                )
            }
            AndroidView(
                factory = { ctx ->
                    GeckoView(ctx).apply {
                        setBackgroundColor(android.graphics.Color.BLACK)
                        setSession(activeSession)
                    }
                },
                update = { view ->
                    if (view.session !== activeSession) {
                        view.setSession(activeSession)
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        }

        // Live Floating Download Progress Pill (Now Bar style above browser pill!)
        AnimatedVisibility(
            visible = activeDownloadsList.isNotEmpty(),
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(
                    start = 16.dp,
                    end = 16.dp,
                    bottom = if (barVisible || currentTab.isHome || urlFocused) 68.dp else 14.dp
                )
        ) {
            val active = activeDownloadsList.firstOrNull() ?: return@AnimatedVisibility
            val progressFraction = if (active.totalBytes > 0L) {
                (active.bytesDownloaded.toFloat() / active.totalBytes.toFloat()).coerceIn(0f, 1f)
            } else null
            Column(
                modifier = Modifier
                    .widthIn(max = 460.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(DriftColors.GlassBar)
                    .border(0.8.dp, DriftColors.SubtleRim, RoundedCornerShape(18.dp))
                    .clickable { showDownloadsSheet = true }
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Rounded.Download,
                        contentDescription = null,
                        tint = DriftColors.Accent,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = active.fileName,
                        color = DriftColors.Ink,
                        fontFamily = DriftColors.BodyFont,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = buildString {
                            if (progressFraction != null) {
                                append("${(progressFraction * 100).toInt()}%")
                            } else {
                                append(formatBytes(active.bytesDownloaded))
                            }
                            if (activeDownloadCount > 1) append(" (+${activeDownloadCount - 1})")
                        },
                        color = DriftColors.Accent,
                        fontFamily = DriftColors.BodyFont,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                if (progressFraction != null) {
                    LinearProgressIndicator(
                        progress = { progressFraction },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(CircleShape),
                        color = DriftColors.Accent,
                        trackColor = DriftColors.SurfaceHigh
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(CircleShape),
                        color = DriftColors.Accent,
                        trackColor = DriftColors.SurfaceHigh
                    )
                }
            }
        }

        // Single slim floating translucent pill bar (auto-hides on scroll down unless locked visible!)
        AnimatedVisibility(
            visible = keepBarAlwaysVisible || barVisible || currentTab.isHome || urlFocused,
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Row(
                modifier = Modifier
                    .widthIn(max = 680.dp)
                    .fillMaxWidth()
                    .height(48.dp)
                    .clip(CircleShape)
                    .background(
                        if (currentTab.isPrivate) DriftColors.PrivateGlassBar else DriftColors.GlassBar
                    )
                    .border(
                        width = 0.8.dp,
                        color = if (currentTab.isPrivate) Color(0x55A682FF) else DriftColors.SubtleRim,
                        shape = CircleShape
                    )
                    .padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CompactBarIcon(
                    icon = Icons.Rounded.PhotoLibrary,
                    description = "Vault",
                    tint = DriftColors.Cyan,
                    onClick = onOpenVault
                )
                CompactBarIcon(
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    description = "Back",
                    tint = if (!currentTab.isHome) DriftColors.Ink else DriftColors.Muted.copy(alpha = 0.35f),
                    onClick = { engine.goBack() }
                )
                CompactBarIcon(
                    icon = Icons.Rounded.Home,
                    description = "Home",
                    tint = if (currentTab.isHome) DriftColors.Accent else DriftColors.Ink,
                    onClick = { engine.goHome() }
                )

                // One UI capsule address / search field with inline progress bar
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(36.dp)
                        .clip(CircleShape)
                        .background(DriftColors.SurfaceHigh.copy(alpha = 0.85f))
                ) {
                    if (!currentTab.isHome && currentTab.progress in 1..99) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(currentTab.progress / 100f)
                                .height(36.dp)
                                .background(DriftColors.Accent.copy(alpha = 0.28f))
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(start = 11.dp, end = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BasicTextField(
                            value = urlInput,
                            onValueChange = { urlInput = it },
                            singleLine = true,
                            textStyle = TextStyle(color = DriftColors.Ink, fontSize = 13.sp),
                            cursorBrush = SolidColor(DriftColors.Accent),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                            keyboardActions = KeyboardActions(onGo = { submitUrl(urlInput) }),
                            decorationBox = { inner ->
                                if (urlInput.isEmpty()) {
                                    Text(
                                        text = if (currentTab.isPrivate) "Private search…" else "Search or URL",
                                        color = DriftColors.Muted,
                                        fontSize = 12.sp,
                                        maxLines = 1
                                    )
                                }
                                inner()
                            },
                            modifier = Modifier
                                .weight(1f)
                                .onFocusChanged { focus ->
                                    urlFocused = focus.isFocused
                                    if (focus.isFocused && !currentTab.isHome) {
                                        urlInput = currentTab.url
                                    }
                                }
                        )
                        if (!currentTab.isHome) {
                            IconButton(
                                onClick = { engine.reload() },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.Refresh,
                                    contentDescription = "Reload",
                                    tint = DriftColors.Muted,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }

                // Media Grabber button (appears automatically when video/audio is detected on page!)
                if (!currentTab.isHome && detectedMedia.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .clickable { showMediaGrabberSheet = true },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Rounded.PlayCircle,
                            contentDescription = "Media Grabber",
                            tint = DriftColors.Accent,
                            modifier = Modifier.size(19.dp)
                        )
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = 4.dp, end = 3.dp)
                                .size(13.dp)
                                .clip(CircleShape)
                                .background(DriftColors.Accent),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = detectedMedia.size.coerceAtMost(9).toString(),
                                color = DriftColors.OnAccent,
                                fontSize = 8.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                // Downloads button right on the browser pill bar!
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .clickable { showDownloadsSheet = true },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Rounded.Download,
                        contentDescription = "Vault Downloads",
                        tint = if (activeDownloadCount > 0) DriftColors.Accent else DriftColors.Ink,
                        modifier = Modifier.size(19.dp)
                    )
                    if (activeDownloadCount > 0) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = 4.dp, end = 3.dp)
                                .size(13.dp)
                                .clip(CircleShape)
                                .background(DriftColors.Accent),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = activeDownloadCount.coerceAtMost(9).toString(),
                                color = DriftColors.OnAccent,
                                fontSize = 8.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                // Extensions button with count badge
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .clickable { showExtensionsSheet = true },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Rounded.Extension,
                        contentDescription = "Extensions",
                        tint = DriftColors.Accent,
                        modifier = Modifier.size(18.dp)
                    )
                    if (extensions.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = 4.dp, end = 3.dp)
                                .size(13.dp)
                                .clip(CircleShape)
                                .background(DriftColors.Cyan),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = extensions.size.coerceAtMost(9).toString(),
                                color = Color.Black,
                                fontSize = 8.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                // Tab count button
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .clickable { showTabsSheet = true },
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .border(1.5.dp, DriftColors.Ink, RoundedCornerShape(5.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = tabs.size.toString(),
                            color = DriftColors.Ink,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                // Menu button with dot if downloading
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .clickable { showMenuSheet = true },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = "Menu", tint = DriftColors.Ink, modifier = Modifier.size(19.dp))
                    if (activeDownloadCount > 0) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = 6.dp, end = 6.dp)
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(DriftColors.Cyan)
                        )
                    }
                }
            }
        }

        // Tiny floating summon chip when bar is auto-hidden during scrolling
        AnimatedVisibility(
            visible = !keepBarAlwaysVisible && !barVisible && !currentTab.isHome && !urlFocused,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(Color(0xB30C0D10))
                    .border(1.dp, DriftColors.Border, CircleShape)
                    .clickable { engine.showBar() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Rounded.KeyboardArrowUp,
                    contentDescription = "Show toolbar",
                    tint = DriftColors.Accent,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }

    // PC-Style Anchored Right-Click / Long-Press Context Menu
    activeContextMenu?.let { cm ->
        val density = LocalDensity.current
        val menuWidthPx = with(density) { 248.dp.roundToPx() }
        val approxHeightPx = with(density) { 260.dp.roundToPx() }
        val padPx = with(density) { 10.dp.roundToPx() }

        val clampedX = if (rootSize.width > 0) {
            cm.screenX.coerceIn(padPx, (rootSize.width - menuWidthPx - padPx).coerceAtLeast(padPx))
        } else cm.screenX.coerceAtLeast(padPx)
        val clampedY = if (rootSize.height > 0) {
            cm.screenY.coerceIn(padPx, (rootSize.height - approxHeightPx - padPx).coerceAtLeast(padPx))
        } else cm.screenY.coerceAtLeast(padPx)

        val headerText = when {
            cm.isImage -> cm.title?.takeIf { it.isNotBlank() } ?: cm.altText?.takeIf { it.isNotBlank() } ?: "Image"
            cm.isVideo -> cm.title?.takeIf { it.isNotBlank() } ?: "Video"
            cm.isAudio -> cm.title?.takeIf { it.isNotBlank() } ?: "Audio"
            else -> cm.linkText?.takeIf { it.isNotBlank() } ?: "Link"
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.25f))
                .clickable(
                    interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                    indication = null,
                    onClick = { engine.dismissContextMenu() }
                )
        ) {
            Column(
                modifier = Modifier
                    .offset { IntOffset(clampedX, clampedY) }
                    .width(248.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(DriftColors.GlassBar)
                    .border(
                        width = if (DriftColors.isNothing) 1.dp else 0.8.dp,
                        color = if (DriftColors.isNothing) DriftColors.Border else DriftColors.SubtleRim,
                        shape = RoundedCornerShape(14.dp)
                    )
                    .clickable(
                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
                    .padding(vertical = 6.dp)
            ) {
                Text(
                    text = headerText,
                    color = DriftColors.Muted,
                    fontFamily = DriftColors.BodyFont,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                )
                HorizontalDivider(color = DriftColors.Border, modifier = Modifier.padding(vertical = 2.dp))

                if (cm.hasMedia) {
                    val saveLabel = when {
                        cm.isImage -> "Save image to Vault"
                        cm.isVideo -> "Save video to Vault"
                        else -> "Save audio to Vault"
                    }
                    PcContextMenuItem(Icons.Rounded.Download, saveLabel, DriftColors.Accent) {
                        engine.dismissContextMenu()
                        if (cm.isImage) {
                            engine.downloadImageFromContextMenu(cm)
                        } else {
                            engine.downloadUrlToVault(
                                url = cm.srcUri!!,
                                referrer = cm.baseUri,
                                isPrivate = cm.isPrivate
                            )
                        }
                    }
                    PcContextMenuItem(Icons.AutoMirrored.Rounded.OpenInNew, "Open in new tab") {
                        engine.dismissContextMenu()
                        engine.createTab(isPrivate = cm.isPrivate, navigateTo = cm.srcUri, parentTabId = currentTab.id)
                    }
                    PcContextMenuItem(Icons.Rounded.ContentCopy, "Copy media link") {
                        engine.dismissContextMenu()
                        copyToClipboard("Media URL", cm.srcUri!!)
                    }
                }

                if (cm.hasMedia && cm.hasLink) {
                    HorizontalDivider(color = DriftColors.Border, modifier = Modifier.padding(vertical = 2.dp))
                }

                if (cm.hasLink) {
                    PcContextMenuItem(Icons.AutoMirrored.Rounded.OpenInNew, "Open link in new tab") {
                        engine.dismissContextMenu()
                        engine.createTab(isPrivate = cm.isPrivate, navigateTo = cm.linkUri, parentTabId = currentTab.id)
                    }
                    PcContextMenuItem(Icons.Rounded.VisibilityOff, "Open in private tab") {
                        engine.dismissContextMenu()
                        engine.createTab(isPrivate = true, navigateTo = cm.linkUri, parentTabId = currentTab.id)
                    }
                    PcContextMenuItem(Icons.Rounded.Download, "Download link to Vault", DriftColors.Cyan) {
                        engine.dismissContextMenu()
                        engine.downloadUrlToVault(
                            url = cm.linkUri!!,
                            referrer = cm.baseUri,
                            isPrivate = cm.isPrivate
                        )
                    }
                    PcContextMenuItem(Icons.Rounded.ContentCopy, "Copy link address") {
                        engine.dismissContextMenu()
                        copyToClipboard("Link URL", cm.linkUri!!)
                    }
                }
            }
        }
    }

    // Encrypted Downloads Sheet
    if (showDownloadsSheet) {
        ModalBottomSheet(
            onDismissRequest = { showDownloadsSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = DriftColors.Surface,
            shape = RoundedCornerShape(topStart = OneUiShapes.Sheet, topEnd = OneUiShapes.Sheet)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp)
                    .padding(bottom = 26.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "Vault Downloads",
                            color = DriftColors.Ink,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "Every file stays encrypted inside the Vault",
                            color = DriftColors.Muted,
                            fontSize = 12.sp
                        )
                    }
                    if (downloads.any { it.completed || it.failed }) {
                        TextButton(onClick = { repository.clearCompletedDownloads() }) {
                            Text("Clear", color = DriftColors.Accent)
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                if (downloads.isEmpty()) {
                    Text(
                        "No browser downloads yet. Long-press any image, video, or link to save it directly into the Vault, or tap any download link.",
                        color = DriftColors.Muted,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(vertical = 12.dp)
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        downloads.forEach { dl ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(DriftColors.SurfaceElevated)
                                    .border(1.dp, DriftColors.Border, RoundedCornerShape(14.dp))
                                    .padding(12.dp)
                            ) {
                                Text(
                                    text = dl.fileName,
                                    color = DriftColors.Ink,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(modifier = Modifier.height(3.dp))
                                Text(
                                    text = when {
                                        dl.completed -> "Encrypted in Vault • ${formatBytes(dl.bytesDownloaded)}"
                                        dl.failed -> "Failed: ${dl.error ?: "error"}"
                                        dl.totalBytes > 0 -> "${formatBytes(dl.bytesDownloaded)} / ${formatBytes(dl.totalBytes)}"
                                        else -> "Encrypting… ${formatBytes(dl.bytesDownloaded)}"
                                    },
                                    color = when {
                                        dl.completed -> DriftColors.Success
                                        dl.failed -> DriftColors.Danger
                                        else -> DriftColors.Cyan
                                    },
                                    fontSize = 11.sp
                                )
                                if (!dl.completed && !dl.failed) {
                                    Spacer(modifier = Modifier.height(6.dp))
                                    if (dl.totalBytes > 0L) {
                                        LinearProgressIndicator(
                                            progress = { (dl.bytesDownloaded.toFloat() / dl.totalBytes.toFloat()).coerceIn(0f, 1f) },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(4.dp)
                                                .clip(RoundedCornerShape(2.dp)),
                                            color = DriftColors.Accent,
                                            trackColor = DriftColors.SurfaceHigh
                                        )
                                    } else {
                                        LinearProgressIndicator(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(4.dp)
                                                .clip(RoundedCornerShape(2.dp)),
                                            color = DriftColors.Accent,
                                            trackColor = DriftColors.SurfaceHigh
                                        )
                                    }
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                    TextButton(
                        onClick = {
                            showDownloadsSheet = false
                            onOpenVault()
                        },
                        modifier = Modifier.align(Alignment.End)
                    ) {
                        Text("Open Vault", color = DriftColors.Accent, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }

    // Tabs Bottom Sheet
    if (showTabsSheet) {
        ModalBottomSheet(
            onDismissRequest = { showTabsSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = DriftColors.Surface,
            shape = RoundedCornerShape(topStart = OneUiShapes.Sheet, topEnd = OneUiShapes.Sheet)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 26.dp)
            ) {
                Text("Tabs (${tabs.size})", color = DriftColors.Ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(12.dp))
                tabs.forEach { tab ->
                    val isCurrent = tab.id == activeTabId
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (isCurrent) DriftColors.AccentContainer else DriftColors.SurfaceElevated)
                            .clickable {
                                engine.selectTab(tab.id)
                                showTabsSheet = false
                            }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (tab.isPrivate) {
                            Icon(
                                Icons.Rounded.VisibilityOff,
                                null,
                                tint = Color(0xFFB794F4),
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                        Text(
                            text = tab.displayTitle(),
                            color = if (isCurrent) DriftColors.Accent else DriftColors.Ink,
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { engine.closeTab(tab.id) }) {
                            Icon(Icons.Rounded.Close, "Close tab", tint = DriftColors.Muted, modifier = Modifier.size(18.dp))
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SheetActionChip(Icons.Rounded.Add, "New tab", Modifier.weight(1f)) {
                        engine.createTab(isPrivate = false)
                        showTabsSheet = false
                    }
                    SheetActionChip(Icons.Rounded.VisibilityOff, "Private tab", Modifier.weight(1f)) {
                        engine.createTab(isPrivate = true)
                        showTabsSheet = false
                    }
                }
            }
        }
    }

    // Browser Menu Sheet
    if (showMenuSheet) {
        val isBookmarked = !currentTab.isHome && browserPrefs.isBookmarked(currentTab.url)
        ModalBottomSheet(
            onDismissRequest = { showMenuSheet = false },
            containerColor = DriftColors.Surface,
            shape = RoundedCornerShape(topStart = OneUiShapes.Sheet, topEnd = OneUiShapes.Sheet)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 26.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    "Drift Browser",
                    color = DriftColors.Ink,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
                MenuOptionRow(Icons.Rounded.Add, "New tab") {
                    showMenuSheet = false
                    engine.createTab(false)
                }
                MenuOptionRow(Icons.Rounded.VisibilityOff, "New private tab") {
                    showMenuSheet = false
                    engine.createTab(true)
                }
                MenuOptionRow(
                    Icons.Rounded.PlayCircle,
                    if (detectedMedia.isNotEmpty()) "Media Grabber (${detectedMedia.size} found)" else "Media Grabber",
                    tint = DriftColors.Accent
                ) {
                    showMenuSheet = false
                    showMediaGrabberSheet = true
                }
                MenuOptionRow(
                    Icons.Rounded.Download,
                    if (activeDownloadCount > 0) "Vault Downloads ($activeDownloadCount active)" else "Vault Downloads (${downloads.size})",
                    tint = DriftColors.Cyan
                ) {
                    showMenuSheet = false
                    showDownloadsSheet = true
                }
                MenuOptionRow(Icons.Rounded.History, "History (${history.size})") {
                    showMenuSheet = false
                    showHistorySheet = true
                }
                MenuOptionRow(Icons.Rounded.Extension, "Extensions (${extensions.size})", tint = DriftColors.Accent) {
                    showMenuSheet = false
                    showExtensionsSheet = true
                }
                if (!currentTab.isHome) {
                    if (currentTab.canGoForward) {
                        MenuOptionRow(Icons.AutoMirrored.Rounded.ArrowForward, "Forward") {
                            showMenuSheet = false
                            engine.goForward()
                        }
                    }
                    MenuOptionRow(
                        if (isBookmarked) Icons.Rounded.BookmarkRemove else Icons.Rounded.BookmarkAdd,
                        if (isBookmarked) "Remove bookmark" else "Bookmark page"
                    ) {
                        showMenuSheet = false
                        scope.launch {
                            if (isBookmarked) {
                                browserPrefs.removeBookmark(currentTab.url)
                                onShowMessage("Bookmark removed")
                            } else {
                                browserPrefs.addBookmark(currentTab.url, currentTab.displayTitle())
                                onShowMessage("Saved encrypted bookmark")
                            }
                        }
                    }
                    MenuOptionRow(
                        Icons.Rounded.DesktopWindows,
                        if (currentTab.desktopMode) "Switch to mobile site" else "Request desktop site"
                    ) {
                        showMenuSheet = false
                        engine.toggleDesktopMode()
                    }
                }
                HorizontalDivider(color = DriftColors.Border, modifier = Modifier.padding(vertical = 4.dp))
                MenuOptionRow(Icons.Rounded.Search, "Search engine • ${currentSearchEngine.label}") {
                    showMenuSheet = false
                    showSearchEngineDialog = true
                }
                MenuOptionRow(
                    Icons.Rounded.KeyboardArrowUp,
                    if (keepBarAlwaysVisible) "Toolbar auto-hide: OFF (always shown)" else "Toolbar auto-hide: ON"
                ) {
                    val next = !keepBarAlwaysVisible
                    keepBarAlwaysVisible = next
                    browserPrefs.keepBarVisible = next
                    engine.keepBarVisible = next
                    showMenuSheet = false
                }
                MenuOptionRow(Icons.Rounded.PhotoLibrary, "Open Encrypted Vault") {
                    showMenuSheet = false
                    onOpenVault()
                }
                MenuOptionRow(Icons.Rounded.Settings, "Settings") {
                    showMenuSheet = false
                    onOpenSettings()
                }
                MenuOptionRow(Icons.Rounded.DeleteSweep, "Clear cookies & site data") {
                    showMenuSheet = false
                    engine.clearBrowsingData {}
                }
                MenuOptionRow(Icons.Rounded.Lock, "Lock Vault Now", tint = DriftColors.Danger) {
                    showMenuSheet = false
                    onLockNow()
                }
            }
        }
    }

    // Media Grabber Sheet — download any playing/embedded video or audio straight to Vault!
    if (showMediaGrabberSheet) {
        ModalBottomSheet(
            onDismissRequest = { showMediaGrabberSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = DriftColors.Surface,
            shape = RoundedCornerShape(topStart = OneUiShapes.Sheet, topEnd = OneUiShapes.Sheet)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 540.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp)
                    .padding(bottom = 26.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "Media Grabber",
                            color = DriftColors.Ink,
                            fontFamily = DriftColors.DisplayFont,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "Saves playing video & audio encrypted inside Vault",
                            color = DriftColors.Muted,
                            fontFamily = DriftColors.BodyFont,
                            fontSize = 11.sp
                        )
                    }
                    if (detectedMedia.isNotEmpty()) {
                        TextButton(onClick = { engine.clearDetectedMedia(currentTab.id) }) {
                            Text("Clear", color = DriftColors.Muted)
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                if (detectedMedia.isEmpty()) {
                    Text(
                        "No playable media detected on this tab yet. Start playing a video or audio clip on the page, then tap Media Grabber again.",
                        color = DriftColors.Muted,
                        fontFamily = DriftColors.BodyFont,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(vertical = 14.dp)
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        detectedMedia.forEach { item ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(OneUiShapes.NestedCard))
                                    .background(DriftColors.SurfaceElevated)
                                    .padding(14.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(DriftColors.AccentContainer)
                                            .padding(horizontal = 8.dp, vertical = 3.dp)
                                    ) {
                                        Text(
                                            text = if (item.playing) "● ${item.kind}" else item.kind,
                                            color = DriftColors.Accent,
                                            fontFamily = DriftColors.BodyFont,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = item.displayName(),
                                        color = DriftColors.Ink,
                                        fontFamily = DriftColors.BodyFont,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = buildString {
                                        append(item.mimeType)
                                        if (item.width > 0 && item.height > 0) append(" • ${item.width}×${item.height}")
                                        if (item.durationMs > 0) append(" • ${item.durationMs / 1000}s")
                                        if (item.sizeBytes > 0) append(" • ${formatBytes(item.sizeBytes)}")
                                    },
                                    color = DriftColors.Muted,
                                    fontFamily = DriftColors.BodyFont,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (!item.isHls()) {
                                        Row(
                                            modifier = Modifier
                                                .clip(CircleShape)
                                                .background(DriftColors.Accent)
                                                .clickable {
                                                    engine.grabMediaToVault(item, currentTab.isPrivate)
                                                    showMediaGrabberSheet = false
                                                }
                                                .padding(horizontal = 14.dp, vertical = 7.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(Icons.Rounded.Download, null, tint = DriftColors.OnAccent, modifier = Modifier.size(15.dp))
                                            Spacer(modifier = Modifier.width(5.dp))
                                            Text("Save to Vault", color = DriftColors.OnAccent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                        }
                                    } else {
                                        Text(
                                            "HLS playlist (.m3u8)",
                                            color = DriftColors.Muted,
                                            fontFamily = DriftColors.BodyFont,
                                            fontSize = 11.sp
                                        )
                                    }
                                    TextButton(onClick = { copyToClipboard("Media URL", item.url) }) {
                                        Icon(Icons.Rounded.ContentCopy, null, tint = DriftColors.Ink, modifier = Modifier.size(14.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Copy URL", color = DriftColors.Ink, fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showHistorySheet) {
        var historyQuery by remember { mutableStateOf("") }
        val filteredHistory = remember(history, historyQuery) {
            val q = historyQuery.trim().lowercase()
            if (q.isEmpty()) history
            else history.filter { it.title.lowercase().contains(q) || it.url.lowercase().contains(q) }
        }
        val timeFmt = remember { java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT) }

        ModalBottomSheet(
            onDismissRequest = { showHistorySheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = DriftColors.Surface,
            shape = RoundedCornerShape(topStart = OneUiShapes.Sheet, topEnd = OneUiShapes.Sheet)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 560.dp)
                    .padding(horizontal = 18.dp)
                    .padding(bottom = 24.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "History",
                            color = DriftColors.Ink,
                            fontFamily = DriftColors.DisplayFont,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "Encrypted in Vault • Private tabs are never saved",
                            color = DriftColors.Muted,
                            fontFamily = DriftColors.BodyFont,
                            fontSize = 11.sp
                        )
                    }
                    if (history.isNotEmpty()) {
                        TextButton(onClick = { scope.launch { browserPrefs.clearHistory() } }) {
                            Text("Clear all", color = DriftColors.Danger)
                        }
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = historyQuery,
                    onValueChange = { historyQuery = it },
                    placeholder = { Text("Search history…", color = DriftColors.Muted, fontSize = 13.sp) },
                    singleLine = true,
                    shape = CircleShape,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(12.dp))
                if (filteredHistory.isEmpty()) {
                    Text(
                        text = if (history.isEmpty()) "No history yet." else "No matching sites.",
                        color = DriftColors.Muted,
                        fontFamily = DriftColors.BodyFont,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(vertical = 18.dp)
                    )
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        filteredHistory.forEach { entry ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(DriftColors.SurfaceElevated)
                                    .clickable {
                                        showHistorySheet = false
                                        engine.navigate(entry.url)
                                    }
                                    .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = entry.title,
                                        color = DriftColors.Ink,
                                        fontFamily = DriftColors.BodyFont,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${entry.url} • ${timeFmt.format(java.util.Date(entry.visitedAt))}",
                                        color = DriftColors.Muted,
                                        fontFamily = DriftColors.BodyFont,
                                        fontSize = 10.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(
                                    onClick = { scope.launch { browserPrefs.removeHistoryEntry(entry.url) } },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(Icons.Rounded.Close, "Delete", tint = DriftColors.Muted, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showSearchEngineDialog) {
        AlertDialog(
            onDismissRequest = { showSearchEngineDialog = false },
            containerColor = DriftColors.Surface,
            shape = RoundedCornerShape(OneUiShapes.Dialog),
            title = { Text("Default search engine", color = DriftColors.Ink, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SearchEngine.entries.forEach { se ->
                        val active = se == currentSearchEngine
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(CircleShape)
                                .background(if (active) DriftColors.AccentContainer else Color.Transparent)
                                .clickable {
                                    currentSearchEngine = se
                                    browserPrefs.searchEngine = se
                                    showSearchEngineDialog = false
                                    onShowMessage("Search engine: ${se.label}")
                                }
                                .padding(horizontal = 16.dp, vertical = 12.dp)
                        ) {
                            Text(
                                text = se.label,
                                color = if (active) DriftColors.Accent else DriftColors.Ink,
                                fontFamily = DriftColors.BodyFont,
                                fontSize = 14.sp,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSearchEngineDialog = false }) {
                    Text("Close", color = DriftColors.Accent)
                }
            }
        )
    }

    if (showExtensionsSheet) {
        ExtensionsSheet(
            engine = engine,
            onDismiss = { showExtensionsSheet = false },
            onOpenUrl = { engine.navigate(it) }
        )
    }

    // WebExtension Install Permission Approval Dialog
    pendingPrompt?.let { prompt ->
        AlertDialog(
            onDismissRequest = { engine.resolveInstallPrompt(false) },
            containerColor = DriftColors.SurfaceElevated,
            title = { Text("Add ${prompt.name}?", color = DriftColors.Ink) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    if (prompt.version.isNotBlank()) {
                        Text("Version ${prompt.version}", color = DriftColors.Muted, fontSize = 12.sp)
                        Spacer(modifier = Modifier.height(6.dp))
                    }
                    if (prompt.description.isNotBlank()) {
                        Text(prompt.description, color = DriftColors.Ink, fontSize = 13.sp)
                        Spacer(modifier = Modifier.height(10.dp))
                    }
                    if (prompt.permissions.isNotEmpty() || prompt.origins.isNotEmpty()) {
                        Text("Requested permissions:", color = DriftColors.Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(modifier = Modifier.height(4.dp))
                        (prompt.permissions + prompt.origins).distinct().forEach { p ->
                            Text("• $p", color = DriftColors.Muted, fontSize = 12.sp)
                        }
                    } else {
                        Text("No special permissions requested.", color = DriftColors.Muted, fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { engine.resolveInstallPrompt(true, true) }) {
                    Text("Add Extension", color = DriftColors.Accent, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { engine.resolveInstallPrompt(false) }) {
                    Text("Cancel", color = DriftColors.Muted)
                }
            }
        )
    }

    // Active WebExtension Popup Dialog (properly sized & updated for uBlock Origin / Dark Reader / etc.)
    activePopup?.let { popup ->
        Dialog(
            onDismissRequest = { engine.closePopup() },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Column(
                modifier = Modifier
                    .padding(horizontal = 20.dp, vertical = 28.dp)
                    .widthIn(max = 440.dp)
                    .fillMaxWidth()
                    .height(560.dp)
                    .clip(RoundedCornerShape(OneUiShapes.Dialog))
                    .background(DriftColors.Surface)
                    .border(
                        width = if (DriftColors.isNothing) 1.dp else 0.8.dp,
                        color = if (DriftColors.isNothing) DriftColors.Border else DriftColors.SubtleRim,
                        shape = RoundedCornerShape(OneUiShapes.Dialog)
                    )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Extension, null, tint = DriftColors.Accent, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        popup.title,
                        color = DriftColors.Ink,
                        fontFamily = DriftColors.BodyFont,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = { engine.closePopup() }) {
                        Icon(Icons.Rounded.Close, "Close", tint = DriftColors.Muted)
                    }
                }
                AndroidView(
                    factory = { ctx ->
                        GeckoView(ctx).apply {
                            setBackgroundColor(android.graphics.Color.BLACK)
                            setSession(popup.session)
                        }
                    },
                    update = { view ->
                        if (view.session !== popup.session) {
                            view.setSession(popup.session)
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                )
            }
        }
    }

    // JS Alert / Confirm / Prompt dialog
    activeWebPrompt?.let { wp ->
        var textVal by remember(wp) { mutableStateOf(wp.defaultValue) }
        AlertDialog(
            onDismissRequest = { engine.dismissWebPrompt(false) },
            containerColor = DriftColors.SurfaceElevated,
            title = { Text(wp.title, color = DriftColors.Ink) },
            text = {
                Column {
                    if (wp.message.isNotBlank()) {
                        Text(wp.message, color = DriftColors.Muted, fontSize = 14.sp)
                    }
                    if (wp.type == "prompt") {
                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedTextField(
                            value = textVal,
                            onValueChange = { textVal = it },
                            singleLine = true
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { engine.dismissWebPrompt(true, textVal) }) {
                    Text("OK", color = DriftColors.Accent)
                }
            },
            dismissButton = {
                if (wp.type != "alert") {
                    TextButton(onClick = { engine.dismissWebPrompt(false) }) {
                        Text("Cancel", color = DriftColors.Muted)
                    }
                }
            }
        )
    }
}

@Composable
private fun CompactBarIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    tint: Color,
    onClick: () -> Unit
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(34.dp)
    ) {
        Icon(icon, contentDescription = description, tint = tint, modifier = Modifier.size(19.dp))
    }
}

@Composable
private fun BrowserStartPage(
    isPrivate: Boolean,
    extensionCount: Int,
    targetFolderName: String?,
    onClearTargetFolder: () -> Unit,
    bookmarks: List<BrowserBookmark>,
    onSearchSubmit: (String) -> Unit,
    onOpenExtensions: () -> Unit,
    onOpenVault: () -> Unit,
    onNavigate: (String) -> Unit,
    onRemoveBookmark: (String) -> Unit
) {
    var query by remember { mutableStateOf("") }

    val colors = DriftColors
    Column(
        modifier = Modifier
            .fillMaxSize()
            .nothingDotGrid()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 28.dp)
            .padding(bottom = 72.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(modifier = Modifier.height(18.dp))
        Box(
            modifier = Modifier
                .size(60.dp)
                .clip(CircleShape)
                .background(if (isPrivate) Color(0xFF281F42) else colors.AccentContainer)
                .then(
                    if (colors.isNothing) Modifier.border(1.dp, colors.Accent, CircleShape) else Modifier
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (isPrivate) Icons.Rounded.VisibilityOff else Icons.Rounded.Shield,
                contentDescription = null,
                tint = if (isPrivate) Color(0xFFC4A5FF) else colors.Accent,
                modifier = Modifier.size(28.dp)
            )
        }
        Spacer(modifier = Modifier.height(14.dp))
        BrandHeading(
            text = if (isPrivate) "Private Mode" else "Drift Browser",
            fontSize = if (colors.isNothing) 30.sp else 28.sp
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = if (colors.isNothing) {
                "ENCRYPTED VAULT DOWNLOADS • $extensionCount EXT"
            } else {
                "All downloads stay encrypted in Vault • $extensionCount ext"
            },
            color = colors.Muted,
            fontFamily = colors.BodyFont,
            fontSize = 11.sp
        )
        if (!targetFolderName.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(colors.AccentContainer)
                    .clickable(onClick = onClearTargetFolder)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Rounded.Download,
                    contentDescription = null,
                    tint = colors.Accent,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Saving downloads to: $targetFolderName",
                    color = colors.Accent,
                    fontFamily = colors.BodyFont,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.width(6.dp))
                Icon(
                    Icons.Rounded.Close,
                    contentDescription = "Clear target folder",
                    tint = colors.Muted,
                    modifier = Modifier.size(14.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        Row(
            modifier = Modifier
                .widthIn(max = 580.dp)
                .fillMaxWidth()
                .height(54.dp)
                .clip(CircleShape)
                .background(DriftColors.Surface)
                .then(
                    if (DriftColors.isNothing) {
                        Modifier.border(1.dp, DriftColors.Border, CircleShape)
                    } else Modifier
                )
                .padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Rounded.Search, null, tint = DriftColors.Accent, modifier = Modifier.size(20.dp))
            Spacer(modifier = Modifier.width(10.dp))
            BasicTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                textStyle = TextStyle(color = DriftColors.Ink, fontSize = 15.sp),
                cursorBrush = SolidColor(DriftColors.Accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { onSearchSubmit(query) }),
                decorationBox = { inner ->
                    if (query.isEmpty()) {
                        Text("Search the web or enter address", color = DriftColors.Muted, fontSize = 14.sp)
                    }
                    inner()
                },
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(modifier = Modifier.height(22.dp))

        Row(
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            StartShortcut("Vault", Icons.Rounded.PhotoLibrary, DriftColors.Cyan, onOpenVault)
            StartShortcut("Extensions", Icons.Rounded.Extension, DriftColors.Accent, onOpenExtensions)
            StartShortcut("Add-ons", Icons.Rounded.Storefront, DriftColors.Success) {
                onNavigate(ExtensionCatalog.AMO_STORE_URL)
            }
            StartShortcut("DuckDuckGo", Icons.Rounded.Search, Color(0xFFDE5833)) {
                onNavigate("https://duckduckgo.com/")
            }
        }

        Spacer(modifier = Modifier.height(26.dp))

        Column(
            modifier = Modifier
                .widthIn(max = 580.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(OneUiShapes.FocusBlock))
                .background(DriftColors.Surface)
                .then(
                    if (OneUiShapes.CardBorderWidth > 0.dp) {
                        Modifier.border(
                            OneUiShapes.CardBorderWidth,
                            DriftColors.Border,
                            RoundedCornerShape(OneUiShapes.FocusBlock)
                        )
                    } else Modifier
                )
                .padding(18.dp)
        ) {
            Text("Encrypted Bookmarks", color = DriftColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Spacer(modifier = Modifier.height(8.dp))
            if (bookmarks.isEmpty()) {
                Text(
                    "Long-press any image, video, or link to save it directly into your encrypted Vault.",
                    color = DriftColors.Muted,
                    fontSize = 13.sp
                )
            } else {
                bookmarks.forEach { bm ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onNavigate(bm.url) }
                            .padding(vertical = 8.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(bm.title, color = DriftColors.Ink, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(bm.url, color = DriftColors.Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        IconButton(onClick = { onRemoveBookmark(bm.url) }) {
                            Icon(Icons.Rounded.Close, "Remove", tint = DriftColors.Muted, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StartShortcut(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(CircleShape)
                .background(DriftColors.Surface)
                .then(
                    if (DriftColors.isNothing) {
                        Modifier.border(1.dp, DriftColors.Border, CircleShape)
                    } else Modifier
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(22.dp))
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(label, color = DriftColors.Ink, fontSize = 12.sp)
    }
}

@Composable
private fun SheetActionChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(DriftColors.AccentContainer)
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = DriftColors.Accent, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(6.dp))
        Text(label, color = DriftColors.Accent, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
    }
}

@Composable
private fun PcContextMenuItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color = DriftColors.Ink,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(16.dp))
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = label,
            color = tint,
            fontFamily = DriftColors.BodyFont,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun MenuOptionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color = DriftColors.Ink,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(20.dp))
        Spacer(modifier = Modifier.width(14.dp))
        Text(label, color = tint, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
}

private fun resolveInputToUrl(input: String, searchPrefix: String): String {
    if (input.startsWith("http://", ignoreCase = true) ||
        input.startsWith("https://", ignoreCase = true) ||
        input.startsWith("about:", ignoreCase = true)
    ) {
        return input
    }
    val looksLikeDomain = !input.contains(' ') && (
        input.matches(Regex("(?i)^(?:[a-z0-9-]+\\.)+[a-z]{2,}(?::[0-9]+)?(?:[/?#]\\S*)?$")) ||
            input.matches(Regex("^(?:localhost|[0-9.]+)(?::[0-9]+)?(?:/\\S*)?$"))
        )
    return if (looksLikeDomain) {
        "https://$input"
    } else {
        searchPrefix + Uri.encode(input)
    }
}
