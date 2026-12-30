package local.drift.vault.ui.settings

import androidx.compose.animation.animateColorAsState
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Password
import androidx.compose.material.icons.rounded.Screenshot
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import local.drift.vault.browser.GeckoEngine
import local.drift.vault.data.BrowserPrefsRepository
import local.drift.vault.data.MediaKind
import local.drift.vault.data.SearchEngine
import local.drift.vault.data.VaultRepository
import local.drift.vault.data.formatBytes
import local.drift.vault.security.AutoLockTimeout
import local.drift.vault.security.PinManager
import local.drift.vault.ui.theme.AccentTheme
import local.drift.vault.ui.theme.AdaptiveDivider
import local.drift.vault.ui.theme.BrandHeading
import local.drift.vault.ui.theme.DesignStyle
import local.drift.vault.ui.theme.DriftColors
import local.drift.vault.ui.theme.NothingAccent
import local.drift.vault.ui.theme.NothingFonts
import local.drift.vault.ui.theme.OneUiShapes
import local.drift.vault.ui.theme.UiScale
import local.drift.vault.ui.theme.nothingDotGrid

@Composable
fun SettingsScreen(
    pinManager: PinManager,
    repository: VaultRepository,
    browserPrefs: BrowserPrefsRepository,
    geckoEngine: GeckoEngine,
    designStyle: DesignStyle,
    onDesignStyleChanged: (DesignStyle) -> Unit,
    accentTheme: AccentTheme,
    onAccentThemeChanged: (AccentTheme) -> Unit,
    nothingAccent: NothingAccent,
    onNothingAccentChanged: (NothingAccent) -> Unit,
    uiScale: UiScale,
    onUiScaleChanged: (UiScale) -> Unit,
    biometricAvailable: Boolean,
    onBack: () -> Unit,
    onLockNow: () -> Unit,
    onChangePin: () -> Unit,
    onScreenProtectChanged: (Boolean) -> Unit,
    onOpenBrowserExtensions: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    val items by repository.items.collectAsState()
    val albums by repository.albums.collectAsState()
    val extensions by geckoEngine.extensions.collectAsState()

    val photoCount = items.count { it.kind == MediaKind.PHOTO }
    val videoCount = items.count { it.kind == MediaKind.VIDEO }
    val fileCount = items.count { it.kind == MediaKind.FILE }
    val storageBytes = remember(items) { repository.totalStorageBytes() }

    var biometricEnabled by remember { mutableStateOf(pinManager.isBiometricEnabled) }
    var screenProtect by remember { mutableStateOf(pinManager.isScreenProtectEnabled) }
    var exportAllowed by remember { mutableStateOf(pinManager.isExportAllowed) }
    var autoLock by remember { mutableStateOf(pinManager.autoLockTimeout) }
    var searchEngine by remember { mutableStateOf(browserPrefs.searchEngine) }
    var strictTp by remember { mutableStateOf(browserPrefs.strictTrackingProtection) }
    var preferDark by remember { mutableStateOf(browserPrefs.preferDarkSites) }
    var keepBarVisible by remember { mutableStateOf(browserPrefs.keepBarVisible) }
    var desktopDefault by remember { mutableStateOf(browserPrefs.desktopModeDefault) }

    var showAutoLockDialog by remember { mutableStateOf(false) }
    var showSearchDialog by remember { mutableStateOf(false) }

    val colors = DriftColors
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.Black)
            .nothingDotGrid(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 760.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .padding(bottom = 32.dp)
        ) {
            // One UI Viewing Area header
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 6.dp, bottom = 14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(DriftColors.Surface)
                        .clickable(onClick = onBack),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.AutoMirrored.Rounded.ArrowBack,
                        "Back",
                        tint = DriftColors.Ink,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(modifier = Modifier.width(14.dp))
                Column {
                    BrandHeading(text = "Settings", fontSize = 30.sp)
                    Text(
                        text = if (colors.isNothing) "NOTHING OS • ${nothingAccent.label.uppercase()}" else "One UI 8.5 / 9 • ${accentTheme.label}",
                        color = colors.Accent,
                        fontFamily = colors.BodyFont,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            // Storage Overview Focus Block
            Row(
                modifier = Modifier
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
                    .padding(vertical = 18.dp, horizontal = 12.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                StatPill("Photos", photoCount.toString())
                StatPill("Videos", videoCount.toString())
                StatPill("Files", fileCount.toString())
                StatPill("Albums", albums.size.toString())
                StatPill("Vault", formatBytes(storageBytes))
            }

            Spacer(modifier = Modifier.height(18.dp))
            SectionHeader("Design style")

            // Full Design System Switcher: One UI 8.5 / 9 vs Nothing OS
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                DesignStyle.entries.forEach { style ->
                    val active = style == designStyle
                    val isNothingCard = style == DesignStyle.NOTHING_OS
                    val cardShape = RoundedCornerShape(OneUiShapes.FocusBlock)
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(cardShape)
                            .background(
                                if (active) DriftColors.AccentContainer else DriftColors.Surface
                            )
                            .border(
                                width = if (active) 1.5.dp else if (colors.isNothing) 1.dp else 0.8.dp,
                                color = if (active) DriftColors.Accent else DriftColors.Border,
                                shape = cardShape
                            )
                            .clickable { onDesignStyleChanged(style) }
                            .padding(14.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (isNothingCard) Color(0xFFD71921)
                                        else accentTheme.accent
                                    )
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (isNothingCard) "NOTHING" else "One UI",
                                color = DriftColors.Ink,
                                fontFamily = if (isNothingCard) NothingFonts.DotMatrix else androidx.compose.ui.text.font.FontFamily.Default,
                                fontSize = if (isNothingCard) 18.sp else 16.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = if (isNothingCard) "Dot-matrix & red" else "Frosted glass 8.5/9",
                            color = if (active) DriftColors.Ink.copy(alpha = 0.85f) else DriftColors.Muted,
                            fontFamily = if (isNothingCard) NothingFonts.Mono else androidx.compose.ui.text.font.FontFamily.Default,
                            fontSize = 11.sp
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))
            SectionHeader(if (colors.isNothing) "Nothing theme color" else "Theme color")

            // Accent Color Picker Focus Block (adapts live to One UI OR Nothing OS!)
            Column(
                modifier = Modifier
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
                    .padding(horizontal = 18.dp, vertical = 16.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconBadge(Icons.Rounded.Palette, DriftColors.AccentContainer, DriftColors.Accent)
                    Spacer(modifier = Modifier.width(14.dp))
                    Column {
                        Text(
                            text = if (colors.isNothing) "NOTHING ACCENT" else "Accent palette",
                            color = DriftColors.Ink,
                            fontFamily = colors.BodyFont,
                            fontSize = if (colors.isNothing) 14.sp else 16.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (colors.isNothing) nothingAccent.label else accentTheme.label,
                            color = DriftColors.Muted,
                            fontFamily = colors.BodyFont,
                            fontSize = 12.sp
                        )
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    if (colors.isNothing) {
                        NothingAccent.entries.forEach { option ->
                            val selected = option == nothingAccent
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(16.dp))
                                    .clickable { onNothingAccentChanged(option) }
                                    .padding(horizontal = 4.dp, vertical = 4.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(CircleShape)
                                        .border(
                                            width = if (selected) 2.5.dp else 1.dp,
                                            color = if (selected) DriftColors.Ink else DriftColors.Border,
                                            shape = CircleShape
                                        )
                                        .padding(if (selected) 3.dp else 0.dp)
                                        .clip(CircleShape)
                                        .background(option.accent),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (selected) {
                                        Icon(
                                            Icons.Rounded.Check,
                                            contentDescription = option.label,
                                            tint = option.onAccent,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(5.dp))
                                Text(
                                    text = option.label.substringBefore(' '),
                                    color = if (selected) DriftColors.Ink else DriftColors.Muted,
                                    fontFamily = colors.BodyFont,
                                    fontSize = 9.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                                )
                            }
                        }
                    } else {
                        AccentTheme.entries.forEach { option ->
                            val selected = option == accentTheme
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(16.dp))
                                    .clickable { onAccentThemeChanged(option) }
                                    .padding(horizontal = 4.dp, vertical = 4.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(CircleShape)
                                        .border(
                                            width = if (selected) 2.5.dp else 0.dp,
                                            color = if (selected) DriftColors.Ink else Color.Transparent,
                                            shape = CircleShape
                                        )
                                        .padding(if (selected) 3.dp else 0.dp)
                                        .clip(CircleShape)
                                        .background(option.accent),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (selected) {
                                        Icon(
                                            Icons.Rounded.Check,
                                            contentDescription = option.label,
                                            tint = option.onAccent,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(5.dp))
                                Text(
                                    text = option.label.substringBefore(' '),
                                    color = if (selected) DriftColors.Ink else DriftColors.Muted,
                                    fontSize = 10.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))
            SectionHeader("UI size")

            // Global UI Scale Selector Focus Block
            Column(
                modifier = Modifier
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
                    .padding(horizontal = 18.dp, vertical = 14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    UiScale.entries.forEach { option ->
                        val active = option == uiScale
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(CircleShape)
                                .background(
                                    if (active) DriftColors.AccentContainer else DriftColors.SurfaceElevated
                                )
                                .then(
                                    if (active || colors.isNothing) {
                                        Modifier.border(
                                            width = 1.dp,
                                            color = if (active) DriftColors.Accent else DriftColors.Border,
                                            shape = CircleShape
                                        )
                                    } else Modifier
                                )
                                .clickable { onUiScaleChanged(option) }
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = option.label,
                                color = if (active) DriftColors.Accent else DriftColors.Ink,
                                fontFamily = colors.BodyFont,
                                fontSize = if (colors.isNothing) 10.sp else 12.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))
            SectionHeader("Security")

            SettingsCard {
                SettingsActionRow(
                    icon = Icons.Rounded.Lock,
                    title = "Lock Vault Now",
                    subtitle = "Clears decrypted cache from RAM immediately",
                    badgeBg = DriftColors.AccentContainer,
                    badgeTint = DriftColors.Accent,
                    onClick = onLockNow
                )
                SettingsDivider()
                SettingsActionRow(
                    icon = Icons.Rounded.Password,
                    title = "Change PIN",
                    subtitle = "Currently ${pinManager.getPinLength()} digits (PBKDF2-SHA256)",
                    onClick = onChangePin
                )
                if (biometricAvailable) {
                    SettingsDivider()
                    SettingsToggleRow(
                        icon = Icons.Rounded.Fingerprint,
                        title = "Biometric unlock",
                        subtitle = "Use fingerprint or face to unlock",
                        checked = biometricEnabled,
                        onCheckedChange = {
                            biometricEnabled = it
                            pinManager.isBiometricEnabled = it
                        }
                    )
                }
                SettingsDivider()
                SettingsActionRow(
                    icon = Icons.Rounded.Timer,
                    title = "Auto-lock timeout",
                    subtitle = autoLock.label,
                    onClick = { showAutoLockDialog = true }
                )
                SettingsDivider()
                SettingsToggleRow(
                    icon = Icons.Rounded.Screenshot,
                    title = "Block screenshots & Recents",
                    subtitle = "Enables FLAG_SECURE across vault & browser",
                    checked = screenProtect,
                    onCheckedChange = {
                        screenProtect = it
                        pinManager.isScreenProtectEnabled = it
                        onScreenProtectChanged(it)
                    }
                )
                SettingsDivider()
                SettingsToggleRow(
                    icon = Icons.Rounded.Download,
                    title = "Allow moving files out of Vault",
                    subtitle = if (exportAllowed) {
                        "Export button visible — exported copies are unencrypted"
                    } else {
                        "Disabled (default) — files cannot be exported from Vault"
                    },
                    checked = exportAllowed,
                    onCheckedChange = {
                        exportAllowed = it
                        pinManager.isExportAllowed = it
                        onShowMessage(
                            if (it) "Export enabled (exported files are unencrypted)"
                            else "Export disabled — all files locked in Vault"
                        )
                    }
                )
            }

            Spacer(modifier = Modifier.height(18.dp))
            SectionHeader("Browser & Extensions")

            SettingsCard {
                SettingsActionRow(
                    icon = Icons.Rounded.Extension,
                    title = "Manage extensions",
                    subtitle = "${extensions.size} WebExtension(s) installed (.xpi)",
                    badgeBg = DriftColors.AccentContainer,
                    badgeTint = DriftColors.Cyan,
                    onClick = onOpenBrowserExtensions
                )
                SettingsDivider()
                SettingsActionRow(
                    icon = Icons.Rounded.Search,
                    title = "Default search engine",
                    subtitle = searchEngine.label,
                    onClick = { showSearchDialog = true }
                )
                SettingsDivider()
                SettingsToggleRow(
                    icon = Icons.Rounded.Shield,
                    title = "Strict tracking protection",
                    subtitle = "Blocks cross-site trackers & fingerprinters",
                    checked = strictTp,
                    onCheckedChange = {
                        strictTp = it
                        browserPrefs.strictTrackingProtection = it
                        geckoEngine.applyRuntimeSettings(preferDark, it)
                    }
                )
                SettingsDivider()
                SettingsToggleRow(
                    icon = Icons.Rounded.DarkMode,
                    title = "Prefer dark websites",
                    subtitle = "Signals AMOLED dark mode to pages",
                    checked = preferDark,
                    onCheckedChange = {
                        preferDark = it
                        browserPrefs.preferDarkSites = it
                        geckoEngine.applyRuntimeSettings(it, strictTp)
                    }
                )
                SettingsDivider()
                SettingsToggleRow(
                    icon = Icons.Rounded.Shield,
                    title = "Keep browser pill always visible",
                    subtitle = "Never auto-hide toolbar when scrolling pages",
                    checked = keepBarVisible,
                    onCheckedChange = {
                        keepBarVisible = it
                        browserPrefs.keepBarVisible = it
                        geckoEngine.keepBarVisible = it
                    }
                )
                SettingsDivider()
                SettingsToggleRow(
                    icon = Icons.Rounded.Search,
                    title = "Request desktop site by default",
                    subtitle = "Remembered across all tabs & app restarts",
                    checked = desktopDefault,
                    onCheckedChange = {
                        desktopDefault = it
                        browserPrefs.desktopModeDefault = it
                        if (geckoEngine.defaultDesktopMode != it) {
                            geckoEngine.toggleDesktopMode()
                        }
                    }
                )
                SettingsDivider()
                SettingsActionRow(
                    icon = Icons.Rounded.DeleteSweep,
                    title = "Clear browsing data",
                    subtitle = "Wipes cookies, cache, and site storage",
                    titleColor = DriftColors.Danger,
                    badgeBg = DriftColors.DangerContainer,
                    badgeTint = DriftColors.Danger,
                    onClick = {
                        geckoEngine.clearBrowsingData {
                            onShowMessage("Browser data cleared")
                        }
                    }
                )
            }

            Spacer(modifier = Modifier.height(18.dp))
            SectionHeader("About")

            SettingsCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    IconBadge(Icons.Rounded.Info, DriftColors.SurfaceElevated, DriftColors.Muted)
                    Spacer(modifier = Modifier.width(14.dp))
                    Text(
                        text = "Vault media, files, and metadata use chunked AES-256-GCM encryption (.dvlt v1, 256 KiB chunks) with per-file keys wrapped by AndroidKeyStore. All browser downloads stay strictly inside the Vault. Videos stream via Media3 with zero plaintext written to disk.",
                        color = DriftColors.Muted,
                        fontSize = 12.sp,
                        lineHeight = 18.sp
                    )
                }
            }
        }
    }

    if (showAutoLockDialog) {
        AlertDialog(
            onDismissRequest = { showAutoLockDialog = false },
            containerColor = DriftColors.Surface,
            shape = RoundedCornerShape(OneUiShapes.Dialog),
            title = { Text("Auto-lock timeout", color = DriftColors.Ink, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    AutoLockTimeout.entries.forEach { option ->
                        val active = option == autoLock
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(CircleShape)
                                .background(if (active) DriftColors.AccentContainer else Color.Transparent)
                                .clickable {
                                    autoLock = option
                                    pinManager.autoLockTimeout = option
                                    showAutoLockDialog = false
                                }
                                .padding(horizontal = 16.dp, vertical = 12.dp)
                        ) {
                            Text(
                                text = option.label,
                                color = if (active) DriftColors.Accent else DriftColors.Ink,
                                fontSize = 15.sp,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAutoLockDialog = false }) {
                    Text("Close", color = DriftColors.Accent)
                }
            }
        )
    }

    if (showSearchDialog) {
        AlertDialog(
            onDismissRequest = { showSearchDialog = false },
            containerColor = DriftColors.Surface,
            shape = RoundedCornerShape(OneUiShapes.Dialog),
            title = { Text("Search engine", color = DriftColors.Ink, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SearchEngine.entries.forEach { engine ->
                        val active = engine == searchEngine
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(CircleShape)
                                .background(if (active) DriftColors.AccentContainer else Color.Transparent)
                                .clickable {
                                    searchEngine = engine
                                    browserPrefs.searchEngine = engine
                                    showSearchDialog = false
                                }
                                .padding(horizontal = 16.dp, vertical = 12.dp)
                        ) {
                            Text(
                                text = engine.label,
                                color = if (active) DriftColors.Accent else DriftColors.Ink,
                                fontSize = 15.sp,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSearchDialog = false }) {
                    Text("Close", color = DriftColors.Accent)
                }
            }
        )
    }
}

@Composable
private fun StatPill(label: String, value: String) {
    val colors = DriftColors
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            color = colors.Ink,
            fontFamily = colors.DisplayFont,
            fontSize = if (colors.isNothing) 19.sp else 17.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = if (colors.isNothing) label.uppercase() else label,
            color = colors.Muted,
            fontFamily = colors.BodyFont,
            fontSize = 10.sp
        )
    }
}

@Composable
private fun SectionHeader(title: String) {
    val colors = DriftColors
    Text(
        text = if (colors.isNothing) title.uppercase() else title,
        color = colors.Muted,
        fontFamily = colors.BodyFont,
        fontSize = if (colors.isNothing) 11.sp else 13.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = if (colors.isNothing) 1.2.sp else 0.sp,
        modifier = Modifier.padding(start = 16.dp, bottom = 8.dp)
    )
}

@Composable
private fun SettingsCard(content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(OneUiShapes.FocusBlock)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(DriftColors.Surface)
            .then(
                if (OneUiShapes.CardBorderWidth > 0.dp) {
                    Modifier.border(OneUiShapes.CardBorderWidth, DriftColors.Border, shape)
                } else Modifier
            )
    ) {
        content()
    }
}

@Composable
private fun SettingsDivider() {
    AdaptiveDivider(startPadding = 68.dp, endPadding = 18.dp)
}

@Composable
private fun IconBadge(icon: ImageVector, bg: Color, tint: Color) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(bg),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(19.dp))
    }
}

@Composable
private fun SettingsActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    titleColor: Color? = null,
    badgeBg: Color? = null,
    badgeTint: Color? = null,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconBadge(
            icon = icon,
            bg = badgeBg ?: DriftColors.SurfaceElevated,
            tint = badgeTint ?: DriftColors.Ink
        )
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                title,
                color = titleColor ?: DriftColors.Ink,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium
            )
            Text(subtitle, color = DriftColors.Muted, fontSize = 12.sp)
        }
    }
}

@Composable
private fun SettingsToggleRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val thumbBg by animateColorAsState(
        targetValue = if (checked) DriftColors.OnAccent else DriftColors.Ink,
        label = "switchThumb"
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 18.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconBadge(
            icon = icon,
            bg = if (checked) DriftColors.AccentContainer else DriftColors.SurfaceElevated,
            tint = if (checked) DriftColors.Accent else DriftColors.Ink
        )
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = DriftColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = DriftColors.Muted, fontSize = 12.sp)
        }
        Spacer(modifier = Modifier.width(10.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = thumbBg,
                checkedTrackColor = DriftColors.Accent,
                uncheckedThumbColor = DriftColors.Muted,
                uncheckedTrackColor = DriftColors.SurfaceHigh,
                uncheckedBorderColor = Color.Transparent
            )
        )
    }
}
