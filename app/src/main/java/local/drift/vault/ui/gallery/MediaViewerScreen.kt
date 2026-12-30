package local.drift.vault.ui.gallery

import android.graphics.Bitmap
import android.view.LayoutInflater
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.rounded.ZoomOut
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import local.drift.vault.R
import local.drift.vault.crypto.VaultDataSource
import local.drift.vault.data.MediaKind
import local.drift.vault.data.VaultItem
import local.drift.vault.data.VaultRepository
import local.drift.vault.ui.theme.DriftColors
import local.drift.vault.ui.theme.OneUiShapes
import java.text.DateFormat
import java.util.Date

@Composable
fun MediaViewerScreen(
    repository: VaultRepository,
    initialItemIds: List<String>,
    initialIndex: Int,
    allowExport: Boolean = false,
    onClose: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    BackHandler { onClose() }

    val scope = rememberCoroutineScope()
    val allItems by repository.items.collectAsState()
    val itemMap = remember(allItems) { allItems.associateBy { it.id } }
    val items = remember(initialItemIds, itemMap) {
        initialItemIds.mapNotNull { itemMap[it] }
    }

    if (items.isEmpty()) {
        LaunchedEffect(Unit) { onClose() }
        return
    }

    val safeInitial = initialIndex.coerceIn(0, items.lastIndex)
    val pagerState = rememberPagerState(initialPage = safeInitial, pageCount = { items.size })
    val currentItem = items.getOrNull(pagerState.currentPage) ?: items.first()

    var showChrome by remember { mutableStateOf(true) }
    var currentPageScale by remember { mutableFloatStateOf(1f) }
    var zoomToggleSignal by remember { mutableStateOf(0) }
    var showInfoDialog by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }

    // Reset reported scale when user flips to another page
    LaunchedEffect(pagerState.currentPage) {
        currentPageScale = 1f
    }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(currentItem.mimeType)
    ) { destUri ->
        if (destUri != null) {
            scope.launch {
                val ok = repository.exportItemToUri(currentItem, destUri)
                onShowMessage(if (ok) "Exported ${currentItem.name}" else "Export failed")
            }
        }
    }

    val isZoomed = currentPageScale > 1.03f

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        HorizontalPager(
            state = pagerState,
            beyondViewportPageCount = 1,
            // Only lock horizontal swiping when the active photo/video is actually zoomed in!
            userScrollEnabled = !isZoomed,
            modifier = Modifier.fillMaxSize()
        ) { page ->
            val item = items[page]
            val isActivePage = page == pagerState.currentPage
            when (item.kind) {
                MediaKind.VIDEO -> EncryptedVideoPage(
                    item = item,
                    repository = repository,
                    isActive = isActivePage,
                    showControls = showChrome,
                    zoomToggleSignal = if (isActivePage) zoomToggleSignal else 0,
                    onToggleControls = { showChrome = !showChrome },
                    onScaleChanged = { s ->
                        if (isActivePage) currentPageScale = s
                    }
                )
                MediaKind.PHOTO -> EncryptedPhotoPage(
                    item = item,
                    repository = repository,
                    isActive = isActivePage,
                    zoomToggleSignal = if (isActivePage) zoomToggleSignal else 0,
                    onSingleTap = { showChrome = !showChrome },
                    onScaleChanged = { s ->
                        if (isActivePage) currentPageScale = s
                    }
                )
                MediaKind.FILE -> EncryptedFilePage(
                    item = item,
                    allowExport = allowExport,
                    onSingleTap = { showChrome = !showChrome },
                    onExport = { exportLauncher.launch(item.name) }
                )
            }
        }

        // One UI 8.5 / 9 Frosted Glass Floating Top Pill Bar
        AnimatedVisibility(
            visible = showChrome,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Row(
                modifier = Modifier
                    .widthIn(max = 760.dp)
                    .fillMaxWidth()
                    .clip(CircleShape)
                    .background(DriftColors.GlassBar)
                    .border(0.8.dp, DriftColors.SubtleRim, CircleShape)
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onClose, modifier = Modifier.size(38.dp)) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = DriftColors.Ink)
                }
                Column(modifier = Modifier.weight(1f).padding(horizontal = 4.dp)) {
                    Text(
                        text = currentItem.name,
                        color = DriftColors.Ink,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${pagerState.currentPage + 1} / ${items.size} • ${currentItem.formattedSize()}",
                        color = DriftColors.Muted,
                        fontSize = 11.sp
                    )
                }

                // One-tap Zoom toggle pill button for BOTH photos AND videos!
                if (currentItem.kind != MediaKind.FILE) {
                    IconButton(
                        onClick = { zoomToggleSignal++ },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = if (isZoomed) Icons.Rounded.ZoomOut else Icons.Rounded.ZoomIn,
                            contentDescription = if (isZoomed) "Reset zoom" else "Zoom in",
                            tint = if (isZoomed) DriftColors.Accent else DriftColors.Ink,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                IconButton(
                    onClick = { scope.launch { repository.toggleFavorite(setOf(currentItem.id)) } },
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = if (currentItem.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        contentDescription = "Favorite",
                        tint = if (currentItem.isFavorite) DriftColors.Danger else DriftColors.Ink,
                        modifier = Modifier.size(20.dp)
                    )
                }
                if (allowExport) {
                    IconButton(
                        onClick = { exportLauncher.launch(currentItem.name) },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(Icons.Rounded.Download, "Export decrypted copy", tint = DriftColors.Ink, modifier = Modifier.size(20.dp))
                    }
                }
                IconButton(
                    onClick = { showInfoDialog = true },
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(Icons.Rounded.Info, "Details", tint = DriftColors.Ink, modifier = Modifier.size(20.dp))
                }
                IconButton(
                    onClick = { showDeleteDialog = true },
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(Icons.Rounded.Delete, "Delete", tint = DriftColors.Danger, modifier = Modifier.size(20.dp))
                }
            }
        }

        // Live frosted Zoom Reset Pill when zoomed in on a photo or video
        AnimatedVisibility(
            visible = isZoomed,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 72.dp)
        ) {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(DriftColors.GlassBar)
                    .border(0.8.dp, DriftColors.Accent.copy(alpha = 0.55f), CircleShape)
                    .clickable { zoomToggleSignal++ }
                    .padding(horizontal = 14.dp, vertical = 6.dp)
            ) {
                Text(
                    text = "%.1f×  •  Tap to reset".format(currentPageScale),
                    color = DriftColors.Accent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }

    if (showInfoDialog) {
        val dateStr = remember(currentItem.addedAt) {
            DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                .format(Date(currentItem.addedAt))
        }
        AlertDialog(
            onDismissRequest = { showInfoDialog = false },
            containerColor = DriftColors.Surface,
            shape = RoundedCornerShape(OneUiShapes.Dialog),
            title = { Text("Encrypted Item Info", color = DriftColors.Ink, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    InfoLine("Name", currentItem.name)
                    InfoLine("Type", "${currentItem.kind.name} (${currentItem.mimeType})")
                    InfoLine("Size", currentItem.formattedSize())
                    if (currentItem.width > 0 && currentItem.height > 0) {
                        InfoLine("Resolution", "${currentItem.width} × ${currentItem.height}")
                    }
                    if (currentItem.kind == MediaKind.VIDEO && currentItem.durationMs > 0L) {
                        InfoLine("Duration", currentItem.formattedDuration())
                    }
                    InfoLine("Added", dateStr)
                    InfoLine("Encryption", "AES-256-GCM (256 KiB chunks, Android Keystore DEK)")
                }
            },
            confirmButton = {
                TextButton(onClick = { showInfoDialog = false }) {
                    Text("Close", color = DriftColors.Accent)
                }
            }
        )
    }

    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            containerColor = DriftColors.Surface,
            shape = RoundedCornerShape(OneUiShapes.Dialog),
            title = { Text("Delete item?", color = DriftColors.Ink, fontWeight = FontWeight.Bold) },
            text = {
                Text("Permanently remove \"${currentItem.name}\" from the encrypted vault?", color = DriftColors.Muted)
            },
            confirmButton = {
                TextButton(onClick = {
                    val targetId = currentItem.id
                    showDeleteDialog = false
                    scope.launch {
                        repository.deleteItems(setOf(targetId))
                        onShowMessage("Deleted from vault")
                    }
                }) {
                    Text("Delete", color = DriftColors.Danger)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) {
                    Text("Cancel", color = DriftColors.Muted)
                }
            }
        )
    }
}

/**
 * Shared smart zoom/pan modifier that NEVER steals single-finger horizontal drags
 * when at 1× scale — so HorizontalPager swipes smoothly across both photos & videos!
 * - Pinch with 2+ fingers from ANY scale → smooth zoom 1×..5×
 * - Single-finger drag when zoomed in (`scale > 1.03f`) → clamped pan
 * - Double-tap → toggle 1× ↔ 2.5×
 * - Single-tap → toggle viewer chrome
 */
private fun Modifier.smartZoomPan(
    currentScale: () -> Float,
    currentOffset: () -> Offset,
    containerSize: () -> IntSize,
    onTransform: (scale: Float, offset: Offset) -> Unit,
    onSingleTap: () -> Unit,
    onDoubleTap: () -> Unit
): Modifier = this
    .pointerInput(Unit) {
        detectTapGestures(
            onTap = { onSingleTap() },
            onDoubleTap = { onDoubleTap() }
        )
    }
    .pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            do {
                val event = awaitPointerEvent()
                val pointerCount = event.changes.count { it.pressed }
                val oldScale = currentScale()
                val oldOffset = currentOffset()

                // Only handle gestures if pinching (2+ fingers) OR already zoomed in!
                if (pointerCount >= 2 || oldScale > 1.03f) {
                    val zoom = event.calculateZoom()
                    val pan = event.calculatePan()
                    val nextScale = (oldScale * zoom).coerceIn(1f, 5f)
                    val clampedOffset = if (nextScale > 1.02f) {
                        val size = containerSize()
                        val maxX = ((size.width * (nextScale - 1f)) / 2f).coerceAtLeast(0f)
                        val maxY = ((size.height * (nextScale - 1f)) / 2f).coerceAtLeast(0f)
                        Offset(
                            x = (oldOffset.x + pan.x).coerceIn(-maxX, maxX),
                            y = (oldOffset.y + pan.y).coerceIn(-maxY, maxY)
                        )
                    } else {
                        Offset.Zero
                    }

                    if (pointerCount >= 2 || nextScale != oldScale || pan != Offset.Zero) {
                        onTransform(nextScale, clampedOffset)
                        // Consume only when actively zooming or panning while zoomed
                        if (pointerCount >= 2 || oldScale > 1.03f) {
                            event.changes.forEach { it.consume() }
                        }
                    }
                }
                // At 1× scale with 1 finger: DO NOT CONSUME — HorizontalPager swipes effortlessly!
            } while (event.changes.any { it.pressed })
        }
    }

@Composable
private fun InfoLine(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = "$label: ",
            color = DriftColors.Muted,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.width(86.dp)
        )
        Text(
            text = value,
            color = DriftColors.Ink,
            fontSize = 13.sp,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun EncryptedFilePage(
    item: VaultItem,
    allowExport: Boolean,
    onSingleTap: () -> Unit,
    onExport: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(item.id) {
                detectTapGestures(onTap = { onSingleTap() })
            }
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(92.dp)
                .clip(CircleShape)
                .background(DriftColors.AccentContainer),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.InsertDriveFile,
                contentDescription = null,
                tint = DriftColors.Accent,
                modifier = Modifier.size(44.dp)
            )
        }
        Spacer(modifier = Modifier.height(18.dp))
        Text(
            text = item.name,
            color = DriftColors.Ink,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "${item.mimeType} • ${item.formattedSize()}",
            color = DriftColors.Muted,
            fontSize = 13.sp
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Encrypted in Vault (.dvlt) — never exposed to public storage",
            color = DriftColors.Accent,
            fontSize = 12.sp,
            textAlign = TextAlign.Center
        )
        if (allowExport) {
            Spacer(modifier = Modifier.height(22.dp))
            Button(
                onClick = onExport,
                colors = ButtonDefaults.buttonColors(
                    containerColor = DriftColors.Accent,
                    contentColor = DriftColors.OnAccent
                ),
                shape = CircleShape
            ) {
                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Export decrypted copy", fontWeight = FontWeight.SemiBold)
            }
        } else {
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = "Export disabled • Enable in Settings → Security to move out",
                color = DriftColors.Muted,
                fontSize = 11.sp,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun EncryptedPhotoPage(
    item: VaultItem,
    repository: VaultRepository,
    isActive: Boolean,
    zoomToggleSignal: Int,
    onSingleTap: () -> Unit,
    onScaleChanged: (Float) -> Unit
) {
    var fullBitmap by remember(item.id) { mutableStateOf<Bitmap?>(null) }
    var failed by remember(item.id) { mutableStateOf(false) }

    var scale by remember(item.id) { mutableFloatStateOf(1f) }
    var offset by remember(item.id) { mutableStateOf(Offset.Zero) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    var lastToggle by remember(item.id) { mutableStateOf(zoomToggleSignal) }

    LaunchedEffect(isActive) {
        if (!isActive && scale != 1f) {
            scale = 1f
            offset = Offset.Zero
        }
    }

    LaunchedEffect(zoomToggleSignal) {
        if (zoomToggleSignal != lastToggle) {
            lastToggle = zoomToggleSignal
            if (scale > 1.05f) {
                scale = 1f
                offset = Offset.Zero
            } else {
                scale = 2.5f
            }
            onScaleChanged(scale)
        }
    }

    LaunchedEffect(item.id) {
        val loaded = repository.loadFullPhoto(item)
        if (loaded != null) fullBitmap = loaded else failed = true
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clipToBounds()
            .onSizeChanged { containerSize = it }
            .smartZoomPan(
                currentScale = { scale },
                currentOffset = { offset },
                containerSize = { containerSize },
                onTransform = { nextScale, nextOffset ->
                    scale = nextScale
                    offset = nextOffset
                    onScaleChanged(nextScale)
                },
                onSingleTap = onSingleTap,
                onDoubleTap = {
                    if (scale > 1.1f) {
                        scale = 1f
                        offset = Offset.Zero
                    } else {
                        scale = 2.5f
                    }
                    onScaleChanged(scale)
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        val bmp = fullBitmap
        when {
            bmp != null && !bmp.isRecycled -> {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = item.name,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            translationX = offset.x
                            translationY = offset.y
                        }
                )
            }
            failed -> {
                Text("Could not decrypt image", color = DriftColors.Danger, fontSize = 14.sp)
            }
            else -> {
                CircularProgressIndicator(color = DriftColors.Accent)
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun EncryptedVideoPage(
    item: VaultItem,
    repository: VaultRepository,
    isActive: Boolean,
    showControls: Boolean,
    zoomToggleSignal: Int,
    onToggleControls: () -> Unit,
    onScaleChanged: (Float) -> Unit
) {
    val context = LocalContext.current

    val exoPlayer = remember(item.id) {
        val dataSourceFactory = VaultDataSource.Factory(repository.crypto) { id ->
            repository.mediaFileFor(id)
        }
        val mediaSourceFactory = ProgressiveMediaSource.Factory(dataSourceFactory)
        val mediaItem = MediaItem.Builder()
            .setUri(VaultDataSource.uriFor(item.id))
            .setMimeType(item.mimeType)
            .build()
        ExoPlayer.Builder(context).build().apply {
            setMediaSource(mediaSourceFactory.createMediaSource(mediaItem))
            prepare()
            playWhenReady = isActive
            repeatMode = Player.REPEAT_MODE_ONE
        }
    }

    var isPlaying by remember(item.id) { mutableStateOf(isActive) }
    var positionMs by remember(item.id) { mutableLongStateOf(0L) }
    var durationMs by remember(item.id) { mutableLongStateOf(item.durationMs.coerceAtLeast(1L)) }
    var isMuted by remember(item.id) { mutableStateOf(false) }
    var speed by remember(item.id) { mutableFloatStateOf(1f) }
    var speedMenuOpen by remember { mutableStateOf(false) }
    var fillScreen by remember { mutableStateOf(false) }
    var userDragging by remember { mutableStateOf(false) }
    var dragPosition by remember { mutableFloatStateOf(0f) }

    // Smooth pinch-to-zoom & pan state for VIDEOS too!
    var scale by remember(item.id) { mutableFloatStateOf(1f) }
    var offset by remember(item.id) { mutableStateOf(Offset.Zero) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    var lastToggle by remember(item.id) { mutableStateOf(zoomToggleSignal) }

    LaunchedEffect(isActive) {
        if (!isActive) {
            exoPlayer.pause()
            if (scale != 1f) {
                scale = 1f
                offset = Offset.Zero
            }
        } else {
            exoPlayer.play()
        }
    }

    LaunchedEffect(zoomToggleSignal) {
        if (zoomToggleSignal != lastToggle) {
            lastToggle = zoomToggleSignal
            if (scale > 1.05f) {
                scale = 1f
                offset = Offset.Zero
            } else {
                scale = 2.2f
            }
            onScaleChanged(scale)
        }
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (exoPlayer.duration > 0L) durationMs = exoPlayer.duration
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    LaunchedEffect(exoPlayer, isActive, isPlaying) {
        while (isActive) {
            if (!userDragging) {
                positionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
                if (exoPlayer.duration > 0L) durationMs = exoPlayer.duration
            }
            delay(250L)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .clipToBounds()
            .onSizeChanged { containerSize = it }
            .smartZoomPan(
                currentScale = { scale },
                currentOffset = { offset },
                containerSize = { containerSize },
                onTransform = { nextScale, nextOffset ->
                    scale = nextScale
                    offset = nextOffset
                    onScaleChanged(nextScale)
                },
                onSingleTap = onToggleControls,
                onDoubleTap = {
                    if (scale > 1.1f) {
                        scale = 1f
                        offset = Offset.Zero
                    } else {
                        scale = 2.2f
                    }
                    onScaleChanged(scale)
                }
            )
    ) {
        // TextureView PlayerView — scales, pans, clips, and swipes inside HorizontalPager cleanly!
        AndroidView(
            factory = { ctx ->
                (LayoutInflater.from(ctx).inflate(R.layout.vault_player_view, null, false) as PlayerView).apply {
                    player = exoPlayer
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    setBackgroundColor(android.graphics.Color.BLACK)
                }
            },
            update = { view ->
                view.player = exoPlayer
                view.resizeMode = if (fillScreen) {
                    AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                } else {
                    AspectRatioFrameLayout.RESIZE_MODE_FIT
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                }
        )

        // One UI 8.5 / 9 Frosted Center Play/Pause + Skip ±10s controls
        AnimatedVisibility(
            visible = showControls,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center)
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CircleControlButton(icon = Icons.Rounded.Replay10, label = "Back 10s") {
                    exoPlayer.seekTo((exoPlayer.currentPosition - 10_000L).coerceAtLeast(0L))
                }
                Box(
                    modifier = Modifier
                        .size(70.dp)
                        .clip(CircleShape)
                        .background(DriftColors.GlassBar)
                        .border(0.8.dp, DriftColors.SubtleRim, CircleShape)
                        .clickable {
                            if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (isPlaying) "Pause" else "Play",
                        tint = DriftColors.Ink,
                        modifier = Modifier.size(38.dp)
                    )
                }
                CircleControlButton(icon = Icons.Rounded.Forward10, label = "Forward 10s") {
                    exoPlayer.seekTo((exoPlayer.currentPosition + 10_000L).coerceAtMost(durationMs))
                }
            }
        }

        // One UI 8.5 / 9 Frosted Glass Floating Bottom Controls Pill Card
        AnimatedVisibility(
            visible = showControls,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 14.dp, vertical = 14.dp)
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 680.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(OneUiShapes.FocusBlock))
                    .background(DriftColors.GlassBar)
                    .border(0.8.dp, DriftColors.SubtleRim, RoundedCornerShape(OneUiShapes.FocusBlock))
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                val displayPos = if (userDragging) dragPosition.toLong() else positionMs
                Slider(
                    value = displayPos.toFloat().coerceIn(0f, durationMs.toFloat()),
                    onValueChange = {
                        userDragging = true
                        dragPosition = it
                    },
                    onValueChangeFinished = {
                        exoPlayer.seekTo(dragPosition.toLong())
                        userDragging = false
                    },
                    valueRange = 0f..durationMs.toFloat().coerceAtLeast(1f),
                    colors = SliderDefaults.colors(
                        thumbColor = DriftColors.Accent,
                        activeTrackColor = DriftColors.Accent,
                        inactiveTrackColor = DriftColors.SurfaceHigh
                    )
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = formatTime(displayPos),
                        color = DriftColors.Ink,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "/ ${formatTime(durationMs)}",
                        color = DriftColors.Muted,
                        fontSize = 12.sp,
                        modifier = Modifier.weight(1f)
                    )

                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(DriftColors.AccentContainer)
                            .padding(horizontal = 9.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = "LIVE DECRYPT",
                            color = DriftColors.Accent,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Spacer(modifier = Modifier.width(4.dp))

                    Box {
                        IconButton(onClick = { speedMenuOpen = true }, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Rounded.Speed, "Playback speed", tint = DriftColors.Ink, modifier = Modifier.size(19.dp))
                        }
                        DropdownMenu(
                            expanded = speedMenuOpen,
                            onDismissRequest = { speedMenuOpen = false },
                            containerColor = DriftColors.Surface
                        ) {
                            listOf(0.5f, 1.0f, 1.25f, 1.5f, 2.0f).forEach { s ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            "${s}×",
                                            color = if (speed == s) DriftColors.Accent else DriftColors.Ink
                                        )
                                    },
                                    onClick = {
                                        speed = s
                                        exoPlayer.playbackParameters = PlaybackParameters(s)
                                        speedMenuOpen = false
                                    }
                                )
                            }
                        }
                    }

                    IconButton(
                        onClick = {
                            isMuted = !isMuted
                            exoPlayer.volume = if (isMuted) 0f else 1f
                        },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            imageVector = if (isMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                            contentDescription = "Mute toggle",
                            tint = DriftColors.Ink,
                            modifier = Modifier.size(19.dp)
                        )
                    }

                    IconButton(
                        onClick = { fillScreen = !fillScreen },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AspectRatio,
                            contentDescription = "Aspect ratio",
                            tint = if (fillScreen) DriftColors.Accent else DriftColors.Ink,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CircleControlButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(50.dp)
            .clip(CircleShape)
            .background(DriftColors.GlassBar)
            .border(0.8.dp, DriftColors.SubtleRim, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = label, tint = DriftColors.Ink, modifier = Modifier.size(26.dp))
    }
}

private fun formatTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0L) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
