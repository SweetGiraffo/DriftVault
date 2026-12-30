package local.drift.vault.ui.browser

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import local.drift.vault.browser.ExtensionCatalog
import local.drift.vault.browser.GeckoEngine
import local.drift.vault.ui.theme.DriftColors
import local.drift.vault.ui.theme.OneUiShapes

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExtensionsSheet(
    engine: GeckoEngine,
    onDismiss: () -> Unit,
    onOpenUrl: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val installed by engine.extensions.collectAsState()
    val status by engine.extensionActionStatus.collectAsState()
    var showUrlDialog by remember { mutableStateOf(false) }

    // Ensure GeckoRuntime is alive and installed extensions list is synced even from Start Page
    LaunchedEffect(Unit) {
        engine.ensureRuntime()
        engine.refreshExtensions()
    }

    val xpiPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch { engine.installExtensionFromUri(uri) }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = DriftColors.Surface,
        shape = RoundedCornerShape(topStart = OneUiShapes.Sheet, topEnd = OneUiShapes.Sheet)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 640.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(DriftColors.AccentContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Rounded.Extension,
                        contentDescription = null,
                        tint = DriftColors.Accent,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "Extensions",
                        color = DriftColors.Ink,
                        fontSize = 21.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "Powered by GeckoView WebExtensions (.xpi)",
                        color = DriftColors.Muted,
                        fontSize = 12.sp
                    )
                }
            }

            if (status != null) {
                Spacer(modifier = Modifier.height(14.dp))
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp)),
                    color = DriftColors.Accent,
                    trackColor = DriftColors.SurfaceHigh
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(status ?: "", color = DriftColors.Accent, fontSize = 12.sp)
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Quick Install Action Buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                QuickActionTile(
                    icon = Icons.Rounded.FolderOpen,
                    label = "Load .xpi",
                    modifier = Modifier.weight(1f)
                ) {
                    xpiPicker.launch(arrayOf("*/*"))
                }
                QuickActionTile(
                    icon = Icons.Rounded.Link,
                    label = "From URL",
                    modifier = Modifier.weight(1f)
                ) {
                    showUrlDialog = true
                }
                QuickActionTile(
                    icon = Icons.Rounded.Storefront,
                    label = "AMO Store",
                    modifier = Modifier.weight(1f)
                ) {
                    onDismiss()
                    onOpenUrl(ExtensionCatalog.AMO_STORE_URL)
                }
            }

            Spacer(modifier = Modifier.height(22.dp))

            // Installed Extensions
            Text(
                "Installed (${installed.size})",
                color = DriftColors.Muted,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(8.dp))

            if (installed.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(DriftColors.SurfaceElevated)
                        .padding(16.dp)
                ) {
                    Text(
                        "No extensions installed yet. Tap one of the popular add-ons below or load any Firefox .xpi extension.",
                        color = DriftColors.Muted,
                        fontSize = 13.sp
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    installed.forEach { ext ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(OneUiShapes.NestedCard))
                                .background(DriftColors.SurfaceElevated)
                                .padding(16.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        ext.name,
                                        color = DriftColors.Ink,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        "v${ext.version}",
                                        color = DriftColors.Muted,
                                        fontSize = 11.sp
                                    )
                                }
                                Switch(
                                    checked = ext.enabled,
                                    onCheckedChange = { engine.toggleExtension(ext) },
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = DriftColors.OnAccent,
                                        checkedTrackColor = DriftColors.Accent,
                                        uncheckedBorderColor = Color.Transparent
                                    )
                                )
                            }
                            if (ext.description.isNotBlank()) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    ext.description,
                                    color = DriftColors.Muted,
                                    fontSize = 12.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TextButton(onClick = {
                                    onDismiss()
                                    engine.openExtensionPopup(ext)
                                }) {
                                    Icon(Icons.Rounded.OpenInBrowser, null, modifier = Modifier.size(16.dp), tint = DriftColors.Accent)
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Open Popup", color = DriftColors.Accent, fontSize = 12.sp)
                                }
                                if (!ext.optionsPageUrl.isNullOrBlank()) {
                                    TextButton(onClick = {
                                        onDismiss()
                                        onOpenUrl(ext.optionsPageUrl)
                                    }) {
                                        Icon(Icons.Rounded.Settings, null, modifier = Modifier.size(16.dp), tint = DriftColors.Ink)
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Options", color = DriftColors.Ink, fontSize = 12.sp)
                                    }
                                }
                                Spacer(modifier = Modifier.weight(1f))
                                IconButton(onClick = { engine.uninstallExtension(ext) }) {
                                    Icon(Icons.Rounded.DeleteOutline, "Uninstall", tint = DriftColors.Danger, modifier = Modifier.size(20.dp))
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(22.dp))
            HorizontalDivider(color = DriftColors.Border)
            Spacer(modifier = Modifier.height(16.dp))

            // Curated Popular Add-ons
            Text(
                "Recommended Add-ons",
                color = DriftColors.Muted,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(10.dp))

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ExtensionCatalog.featured.forEach { item ->
                    val alreadyInstalled = installed.any { it.id.equals(item.id, ignoreCase = true) }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(OneUiShapes.NestedCard))
                            .background(DriftColors.SurfaceElevated)
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                item.name,
                                color = DriftColors.Ink,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                item.description,
                                color = DriftColors.Muted,
                                fontSize = 12.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Button(
                            onClick = {
                                if (!alreadyInstalled) {
                                    engine.installExtensionFromUrl(item.xpiUrl)
                                }
                            },
                            enabled = !alreadyInstalled,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = DriftColors.AccentContainer,
                                contentColor = DriftColors.Accent,
                                disabledContainerColor = DriftColors.SurfaceHigh,
                                disabledContentColor = DriftColors.Muted
                            ),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            if (!alreadyInstalled) {
                                Icon(Icons.Rounded.Add, null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(3.dp))
                            }
                            Text(if (alreadyInstalled) "Added" else "Install", fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }

    if (showUrlDialog) {
        var xpiUrl by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showUrlDialog = false },
            containerColor = DriftColors.SurfaceElevated,
            title = { Text("Install Extension from URL", color = DriftColors.Ink) },
            text = {
                OutlinedTextField(
                    value = xpiUrl,
                    onValueChange = { xpiUrl = it },
                    label = { Text("https://.../*.xpi") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = DriftColors.Accent,
                        unfocusedBorderColor = DriftColors.Border,
                        focusedTextColor = DriftColors.Ink,
                        unfocusedTextColor = DriftColors.Ink
                    )
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val trimmed = xpiUrl.trim()
                    if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
                        engine.installExtensionFromUrl(trimmed)
                    }
                    showUrlDialog = false
                }) {
                    Text("Install", color = DriftColors.Accent)
                }
            },
            dismissButton = {
                TextButton(onClick = { showUrlDialog = false }) {
                    Text("Cancel", color = DriftColors.Muted)
                }
            }
        )
    }
}

@Composable
private fun QuickActionTile(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(OneUiShapes.NestedCard))
            .background(DriftColors.SurfaceElevated)
            .clickable(onClick = onClick)
            .padding(vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, contentDescription = label, tint = DriftColors.Accent, modifier = Modifier.size(20.dp))
        Spacer(modifier = Modifier.height(5.dp))
        Text(label, color = DriftColors.Ink, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}
