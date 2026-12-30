package local.drift.vault.ui.gallery

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import local.drift.vault.data.ImportProgress
import local.drift.vault.data.MediaKind
import local.drift.vault.data.SortOrder
import local.drift.vault.data.VaultAlbum
import local.drift.vault.data.VaultItem
import local.drift.vault.data.VaultRepository
import local.drift.vault.ui.theme.BrandHeading
import local.drift.vault.ui.theme.DriftColors
import local.drift.vault.ui.theme.OneUiShapes
import local.drift.vault.ui.theme.nothingDotGrid

private const val FILTER_ALL = "__all__"
private const val FILTER_PHOTOS = "__photos__"
private const val FILTER_VIDEOS = "__videos__"
private const val FILTER_FILES = "__files__"
private const val FILTER_FAVORITES = "__favorites__"

@Composable
fun GalleryScreen(
    repository: VaultRepository,
    onOpenItem: (item: VaultItem, currentList: List<VaultItem>) -> Unit,
    onOpenBrowser: (targetFolderId: String?, targetFolderName: String?) -> Unit,
    onOpenSettings: () -> Unit,
    onLockNow: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val allItems by repository.items.collectAsState()
    val albums by repository.albums.collectAsState()
    val downloads by repository.downloads.collectAsState()
    val activeDownloads = downloads.count { !it.completed && !it.failed }

    var selectedFilter by remember { mutableStateOf(FILTER_ALL) }
    var openedFolderId by remember { mutableStateOf<String?>(null) }
    var folderToDelete by remember { mutableStateOf<VaultAlbum?>(null) }
    var sortOrder by remember { mutableStateOf(SortOrder.NEWEST) }
    var gridColumns by remember { mutableIntStateOf(4) }
    var sortMenuOpen by remember { mutableStateOf(false) }

    var selectedIds by remember { mutableStateOf(setOf<String>()) }
    val selectionMode = selectedIds.isNotEmpty()

    var importProgress by remember { mutableStateOf<ImportProgress?>(null) }
    var showAddMenu by remember { mutableStateOf(false) }
    var showNewAlbumDialog by remember { mutableStateOf(false) }
    var showMoveDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    BackHandler(enabled = openedFolderId != null && !selectionMode) {
        openedFolderId = null
    }

    val activeAlbum = remember(albums, openedFolderId) {
        albums.firstOrNull { it.id == openedFolderId }
    }
    val activeAlbumId = activeAlbum?.id

    // Show real visual folder tiles inside the `All` root view
    val visibleFolders = remember(albums, selectedFilter, openedFolderId) {
        if (openedFolderId == null && selectedFilter == FILTER_ALL) albums else emptyList()
    }

    val filteredItems = remember(allItems, selectedFilter, openedFolderId, sortOrder) {
        val base = when {
            openedFolderId != null -> allItems.filter { it.albumId == openedFolderId }
            selectedFilter == FILTER_ALL -> allItems.filter { it.albumId == null }
            selectedFilter == FILTER_PHOTOS -> allItems.filter { it.kind == MediaKind.PHOTO }
            selectedFilter == FILTER_VIDEOS -> allItems.filter { it.kind == MediaKind.VIDEO }
            selectedFilter == FILTER_FILES -> allItems.filter { it.kind == MediaKind.FILE }
            selectedFilter == FILTER_FAVORITES -> allItems.filter { it.isFavorite }
            else -> allItems.filter { it.albumId == null }
        }
        when (sortOrder) {
            SortOrder.NEWEST -> base.sortedByDescending { it.addedAt }
            SortOrder.OLDEST -> base.sortedBy { it.addedAt }
            SortOrder.NAME -> base.sortedBy { it.name.lowercase() }
            SortOrder.SIZE -> base.sortedByDescending { it.sizeBytes }
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 50)
    ) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                val count = repository.importUris(uris, activeAlbumId) { p ->
                    importProgress = p
                }
                importProgress = null
                onShowMessage("Encrypted $count item${if (count == 1) "" else "s"} into vault")
            }
        }
    }

    val documentPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                val count = repository.importUris(uris, activeAlbumId) { p ->
                    importProgress = p
                }
                importProgress = null
                onShowMessage("Encrypted $count file${if (count == 1) "" else "s"} into vault")
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(DriftColors.Black)
            .nothingDotGrid()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top bar
            if (selectionMode) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(DriftColors.SurfaceElevated)
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { selectedIds = emptySet() }) {
                        Icon(Icons.Rounded.Close, "Cancel selection", tint = DriftColors.Ink)
                    }
                    Text(
                        text = "${selectedIds.size} selected",
                        color = DriftColors.Ink,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = {
                        scope.launch {
                            repository.toggleFavorite(selectedIds)
                            selectedIds = emptySet()
                        }
                    }) {
                        Icon(Icons.Rounded.FavoriteBorder, "Favorite", tint = DriftColors.Accent)
                    }
                    IconButton(onClick = { showMoveDialog = true }) {
                        Icon(Icons.AutoMirrored.Rounded.DriveFileMove, "Move to album", tint = DriftColors.Ink)
                    }
                    IconButton(onClick = { showDeleteConfirm = true }) {
                        Icon(Icons.Rounded.Delete, "Delete", tint = DriftColors.Danger)
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (activeAlbum != null) {
                        IconButton(
                            onClick = { openedFolderId = null },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back to Vault", tint = DriftColors.Ink)
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        BrandHeading(
                            text = activeAlbum?.name ?: "Vault",
                            fontSize = if (DriftColors.isNothing) 27.sp else 24.sp
                        )
                        Text(
                            text = buildString {
                                if (activeAlbum != null) {
                                    append("${filteredItems.size} item${if (filteredItems.size == 1) "" else "s"} in folder")
                                } else {
                                    append(if (DriftColors.isNothing) "${allItems.size} ENCRYPTED" else "${allItems.size} encrypted")
                                }
                                if (activeDownloads > 0) append(" • $activeDownloads downloading")
                            },
                            color = if (activeDownloads > 0) DriftColors.Accent else DriftColors.Muted,
                            fontFamily = DriftColors.BodyFont,
                            fontSize = 10.sp
                        )
                    }
                    // One UI 8.5 / 9 frosted pill Browser button (targets active folder!)
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(DriftColors.GlassBar)
                            .border(0.8.dp, DriftColors.SubtleRim, CircleShape)
                            .clickable { onOpenBrowser(activeAlbum?.id, activeAlbum?.name) }
                            .padding(horizontal = 13.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Language, "Browser", tint = DriftColors.Accent, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (activeAlbum != null) "Browser → ${activeAlbum.name}" else "Browser",
                            color = DriftColors.Ink,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    // Frosted glass action pill group
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(DriftColors.GlassBar)
                            .border(0.8.dp, DriftColors.SubtleRim, CircleShape)
                            .padding(horizontal = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = {
                                gridColumns = when (gridColumns) {
                                    2 -> 3
                                    3 -> 4
                                    4 -> 5
                                    else -> 2
                                }
                            },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(Icons.Rounded.GridView, "Grid density", tint = DriftColors.Ink, modifier = Modifier.size(18.dp))
                        }
                        Box {
                            IconButton(
                                onClick = { sortMenuOpen = true },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.Sort, "Sort", tint = DriftColors.Ink, modifier = Modifier.size(18.dp))
                            }
                            DropdownMenu(
                                expanded = sortMenuOpen,
                                onDismissRequest = { sortMenuOpen = false },
                                containerColor = DriftColors.Surface
                            ) {
                                SortOrder.entries.forEach { order ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                order.label,
                                                color = if (sortOrder == order) DriftColors.Accent else DriftColors.Ink
                                            )
                                        },
                                        onClick = {
                                            sortOrder = order
                                            sortMenuOpen = false
                                        }
                                    )
                                }
                            }
                        }
                        IconButton(
                            onClick = onOpenSettings,
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(Icons.Rounded.Settings, "Settings", tint = DriftColors.Ink, modifier = Modifier.size(18.dp))
                        }
                        IconButton(
                            onClick = onLockNow,
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(Icons.Rounded.Lock, "Lock vault", tint = DriftColors.Accent, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            // Tag Filter Chips (shown at Vault root; hidden inside an open folder for a clean folder view)
            if (openedFolderId == null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChipPill("All", selectedFilter == FILTER_ALL) { selectedFilter = FILTER_ALL }
                    FilterChipPill("Photos", selectedFilter == FILTER_PHOTOS) { selectedFilter = FILTER_PHOTOS }
                    FilterChipPill("Videos", selectedFilter == FILTER_VIDEOS) { selectedFilter = FILTER_VIDEOS }
                    FilterChipPill("Files", selectedFilter == FILTER_FILES) { selectedFilter = FILTER_FILES }
                    FilterChipPill("Favorites", selectedFilter == FILTER_FAVORITES) { selectedFilter = FILTER_FAVORITES }
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(DriftColors.Surface)
                            .clickable { showNewAlbumDialog = true }
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Rounded.CreateNewFolder,
                                contentDescription = "New folder",
                                tint = DriftColors.Accent,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                if (DriftColors.isNothing) "FOLDER" else "Folder",
                                color = DriftColors.Accent,
                                fontFamily = DriftColors.BodyFont,
                                fontSize = if (DriftColors.isNothing) 11.sp else 13.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }

            // Main grid (real Folder tiles + media items) or empty state
            if (visibleFolders.isEmpty() && filteredItems.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            modifier = Modifier
                                .size(76.dp)
                                .clip(CircleShape)
                                .background(DriftColors.AccentContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Shield,
                                contentDescription = null,
                                tint = DriftColors.Accent,
                                modifier = Modifier.size(38.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(18.dp))
                        Text(
                            text = if (allItems.isEmpty()) "Your vault is empty" else "No items in this view",
                            color = DriftColors.Ink,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Imported photos and videos are encrypted chunk-by-chunk with AES-256-GCM and a Keystore-protected key.",
                            color = DriftColors.Muted,
                            fontSize = 13.sp,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(22.dp))
                        Button(
                            onClick = {
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                                )
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = DriftColors.Accent,
                                contentColor = Color(0xFF06132B)
                            ),
                            shape = RoundedCornerShape(24.dp)
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Import Photos & Videos", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(gridColumns),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 6.dp,
                        end = 6.dp,
                        top = 4.dp,
                        bottom = 110.dp
                    ),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(visibleFolders, key = { "folder_${it.id}" }) { folder ->
                        val folderItems = remember(allItems, folder.id) {
                            allItems.filter { it.albumId == folder.id }
                        }
                        val previewItem = remember(folderItems) {
                            folderItems.firstOrNull { it.kind != MediaKind.FILE }
                        }
                        VaultFolderTile(
                            folder = folder,
                            itemCount = folderItems.size,
                            previewItem = previewItem,
                            repository = repository,
                            onClick = { openedFolderId = folder.id },
                            onLongClick = { folderToDelete = folder }
                        )
                    }
                    items(filteredItems, key = { it.id }) { item ->
                        VaultMediaTile(
                            item = item,
                            repository = repository,
                            selected = item.id in selectedIds,
                            selectionMode = selectionMode,
                            onClick = {
                                if (selectionMode) {
                                    selectedIds = if (item.id in selectedIds) {
                                        selectedIds - item.id
                                    } else {
                                        selectedIds + item.id
                                    }
                                } else {
                                    onOpenItem(item, filteredItems)
                                }
                            },
                            onLongClick = {
                                selectedIds = selectedIds + item.id
                            }
                        )
                    }
                }
            }
        }

        // One UI Pill Import FAB
        if (!selectionMode) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 18.dp, bottom = 18.dp)
            ) {
                FloatingActionButton(
                    onClick = { showAddMenu = true },
                    containerColor = DriftColors.Accent,
                    contentColor = DriftColors.OnAccent,
                    shape = CircleShape
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = "Import media")
                }
                DropdownMenu(
                    expanded = showAddMenu,
                    onDismissRequest = { showAddMenu = false },
                    containerColor = DriftColors.SurfaceElevated
                ) {
                    DropdownMenuItem(
                        leadingIcon = {
                            Icon(Icons.Rounded.PhotoLibrary, null, tint = DriftColors.Accent)
                        },
                        text = { Text("Import from Photos", color = DriftColors.Ink) },
                        onClick = {
                            showAddMenu = false
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                            )
                        }
                    )
                    DropdownMenuItem(
                        leadingIcon = {
                            Icon(Icons.Rounded.Videocam, null, tint = DriftColors.Cyan)
                        },
                        text = { Text("Import any file (Photos / Videos / Files)", color = DriftColors.Ink) },
                        onClick = {
                            showAddMenu = false
                            documentPickerLauncher.launch(arrayOf("*/*"))
                        }
                    )
                }
            }
        }

        // Encryption progress overlay
        AnimatedVisibility(
            visible = importProgress != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center)
        ) {
            importProgress?.let { p ->
                Column(
                    modifier = Modifier
                        .padding(horizontal = 32.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(DriftColors.SurfaceElevated)
                        .border(1.dp, DriftColors.Border, RoundedCornerShape(24.dp))
                        .padding(22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    CircularProgressIndicator(
                        color = DriftColors.Accent,
                        strokeWidth = 3.dp,
                        modifier = Modifier.size(34.dp)
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = "Encrypting ${p.current} of ${p.total}",
                        color = DriftColors.Ink,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 16.sp
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = p.currentFileName,
                        color = DriftColors.Muted,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (p.bytesTotal > 0L) {
                        Spacer(modifier = Modifier.height(12.dp))
                        LinearProgressIndicator(
                            progress = { (p.bytesProcessed.toFloat() / p.bytesTotal.toFloat()).coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp)),
                            color = DriftColors.Accent,
                            trackColor = DriftColors.SurfaceHigh
                        )
                    }
                }
            }
        }
    }

    if (showNewAlbumDialog) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewAlbumDialog = false },
            containerColor = DriftColors.SurfaceElevated,
            title = { Text("New Folder", color = DriftColors.Ink) },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Folder name") },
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
                    val trimmed = name.trim()
                    if (trimmed.isNotEmpty()) {
                        scope.launch {
                            repository.createAlbum(trimmed)
                            selectedFilter = FILTER_ALL
                        }
                    }
                    showNewAlbumDialog = false
                }) {
                    Text("Create", color = DriftColors.Accent)
                }
            },
            dismissButton = {
                TextButton(onClick = { showNewAlbumDialog = false }) {
                    Text("Cancel", color = DriftColors.Muted)
                }
            }
        )
    }

    if (showMoveDialog) {
        AlertDialog(
            onDismissRequest = { showMoveDialog = false },
            containerColor = DriftColors.SurfaceElevated,
            title = { Text("Move to album", color = DriftColors.Ink) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                scope.launch {
                                    repository.moveToAlbum(selectedIds, null)
                                    selectedIds = emptySet()
                                }
                                showMoveDialog = false
                            }
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("No album (General)", color = DriftColors.Ink, fontSize = 15.sp)
                    }
                    albums.forEach { album ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    scope.launch {
                                        repository.moveToAlbum(selectedIds, album.id)
                                        selectedIds = emptySet()
                                    }
                                    showMoveDialog = false
                                }
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(album.name, color = DriftColors.Ink, fontSize = 15.sp)
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showMoveDialog = false }) {
                    Text("Cancel", color = DriftColors.Muted)
                }
            }
        )
    }

    if (folderToDelete != null) {
        val target = folderToDelete!!
        AlertDialog(
            onDismissRequest = { folderToDelete = null },
            containerColor = DriftColors.Surface,
            shape = RoundedCornerShape(OneUiShapes.Dialog),
            title = { Text("Delete folder \"${target.name}\"?", color = DriftColors.Ink, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "Items inside this folder will be moved back to the main Vault (nothing is deleted).",
                    color = DriftColors.Muted
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    folderToDelete = null
                    scope.launch {
                        repository.deleteAlbum(target.id)
                        if (openedFolderId == target.id) openedFolderId = null
                        onShowMessage("Removed folder ${target.name}")
                    }
                }) {
                    Text("Remove Folder", color = DriftColors.Danger)
                }
            },
            dismissButton = {
                TextButton(onClick = { folderToDelete = null }) {
                    Text("Cancel", color = DriftColors.Muted)
                }
            }
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            containerColor = DriftColors.SurfaceElevated,
            title = { Text("Delete ${selectedIds.size} item(s)?", color = DriftColors.Ink) },
            text = {
                Text(
                    "Encrypted files will be permanently deleted from this vault.",
                    color = DriftColors.Muted
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val toDelete = selectedIds
                    selectedIds = emptySet()
                    showDeleteConfirm = false
                    scope.launch {
                        repository.deleteItems(toDelete)
                        onShowMessage("Deleted ${toDelete.size} item(s)")
                    }
                }) {
                    Text("Delete", color = DriftColors.Danger)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("Cancel", color = DriftColors.Muted)
                }
            }
        )
    }
}

@Composable
private fun FilterChipPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val colors = DriftColors
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(if (selected) colors.AccentContainer else colors.Surface)
            .then(
                if (colors.isNothing) {
                    Modifier.border(
                        1.dp,
                        if (selected) colors.Accent else colors.Border,
                        CircleShape
                    )
                } else Modifier
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 15.dp, vertical = 8.dp)
    ) {
        Text(
            text = if (colors.isNothing) label.uppercase() else label,
            color = if (selected) colors.Accent else colors.Ink,
            fontFamily = colors.BodyFont,
            fontSize = if (colors.isNothing) 11.sp else 13.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun VaultFolderTile(
    folder: VaultAlbum,
    itemCount: Int,
    previewItem: VaultItem?,
    repository: VaultRepository,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val colors = DriftColors
    var previewBitmap by remember(previewItem?.id) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(previewItem?.id) {
        previewBitmap = if (previewItem != null) repository.loadThumbnail(previewItem) else null
    }

    Box(
        modifier = Modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(OneUiShapes.MediaTile))
            .background(colors.Surface)
            .border(
                width = if (colors.isNothing) 1.dp else 0.8.dp,
                color = colors.Border,
                shape = RoundedCornerShape(OneUiShapes.MediaTile)
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        val bmp = previewBitmap
        if (bmp != null && !bmp.isRecycled) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = folder.name,
                contentScale = ContentScale.Crop,
                alpha = 0.42f,
                modifier = Modifier.fillMaxSize()
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(colors.AccentContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Folder,
                    contentDescription = folder.name,
                    tint = colors.Accent,
                    modifier = Modifier.size(22.dp)
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = if (colors.isNothing) folder.name.uppercase() else folder.name,
                color = colors.Ink,
                fontFamily = colors.BodyFont,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
            Text(
                text = if (itemCount == 0) "Empty" else "$itemCount item${if (itemCount == 1) "" else "s"}",
                color = colors.Muted,
                fontFamily = colors.BodyFont,
                fontSize = 10.sp
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun VaultMediaTile(
    item: VaultItem,
    repository: VaultRepository,
    selected: Boolean,
    selectionMode: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    var bitmap by remember(item.id) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(item.id) {
        bitmap = repository.loadThumbnail(item)
    }

    val colors = DriftColors
    Box(
        modifier = Modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(OneUiShapes.MediaTile))
            .background(colors.Surface)
            .border(
                width = when {
                    selected -> 2.5.dp
                    colors.isNothing -> 0.8.dp
                    else -> 0.dp
                },
                color = when {
                    selected -> colors.Accent
                    colors.isNothing -> colors.Border
                    else -> Color.Transparent
                },
                shape = RoundedCornerShape(OneUiShapes.MediaTile)
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        val bmp = bitmap
        if (item.kind == MediaKind.FILE) {
            val ext = item.name.substringAfterLast('.', "").uppercase().take(5).ifBlank { "FILE" }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.InsertDriveFile,
                    contentDescription = item.name,
                    tint = DriftColors.Cyan,
                    modifier = Modifier.size(30.dp)
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = ext,
                    color = DriftColors.Accent,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = item.name,
                    color = DriftColors.Ink,
                    fontSize = 10.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
            }
        } else if (bmp != null && !bmp.isRecycled) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = item.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = if (item.kind == MediaKind.VIDEO) Icons.Rounded.Videocam else Icons.Rounded.PhotoLibrary,
                    contentDescription = null,
                    tint = DriftColors.Muted.copy(alpha = 0.4f),
                    modifier = Modifier.size(28.dp)
                )
            }
        }

        // Bottom subtle scrim for video duration or favorite
        if (item.kind == MediaKind.VIDEO || item.isFavorite) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(42.dp)
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f))
                        )
                    )
            )
        }

        // Video badge
        if (item.kind == MediaKind.VIDEO) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = "Video",
                    tint = Color.White,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = item.formattedDuration(),
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        // Favorite icon
        if (item.isFavorite) {
            Icon(
                imageVector = Icons.Rounded.Favorite,
                contentDescription = "Favorite",
                tint = DriftColors.Danger,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
                    .size(16.dp)
            )
        }

        // Selection overlay
        if (selectionMode) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(if (selected) DriftColors.Accent.copy(alpha = 0.18f) else Color.Black.copy(alpha = 0.18f))
            )
            Icon(
                imageVector = if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                contentDescription = null,
                tint = if (selected) DriftColors.Accent else Color.White.copy(alpha = 0.85f),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(22.dp)
            )
        }
    }
}
