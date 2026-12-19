package com.example.inchat.ui.chat

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.IconButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.example.inchat.crypto.EncryptedMediaEnvelope
import com.example.inchat.data.media.EncryptedMediaCache
import com.example.inchat.data.media.toMediaEnvelope
import com.example.inchat.data.model.Message
import com.example.inchat.ui.components.InChatExpressiveBackButton
import com.example.inchat.ui.theme.GoogleSansFlex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val SHARED_URL_REGEX =
    Regex("https?://[\\w\\-._~:/?#\\[\\]@!$&'()*+,;=%]+", RegexOption.IGNORE_CASE)

internal data class SharedMediaItem(
    val messageId: String,
    val timestamp: Long,
    val envelope: EncryptedMediaEnvelope,
    val senderNickname: String = "",
)

internal data class SharedLinkItem(
    val messageId: String = "",
    val url: String,
    val senderNickname: String,
    val timestamp: Long,
)

internal data class SharedFileItem(
    val messageId: String,
    val timestamp: Long,
    val envelope: EncryptedMediaEnvelope,
    val senderNickname: String = "",
)

internal data class SharedVoiceItem(
    val messageId: String,
    val timestamp: Long,
    val envelope: EncryptedMediaEnvelope,
    val senderNickname: String = "",
)

internal fun extractSharedMediaItems(messages: List<Message>): List<SharedMediaItem> =
    messages.asReversed().mapNotNull { msg ->
        val envelope = msg.attachment?.toMediaEnvelope() ?: return@mapNotNull null
        if (envelope.viewOnce) return@mapNotNull null
        if (envelope.kind != "photo" && envelope.kind != "video") return@mapNotNull null
        SharedMediaItem(
            messageId = msg.id,
            timestamp = msg.timestamp,
            envelope = envelope,
            senderNickname = msg.senderNickname.trim(),
        )
    }

internal fun extractSharedLinkItems(messages: List<Message>): List<SharedLinkItem> {
    val result = mutableListOf<SharedLinkItem>()
    for (msg in messages.asReversed()) {
        if (msg.text.isBlank()) continue
        SHARED_URL_REGEX.findAll(msg.text).forEach { match ->
            val rawUrl = match.value.trimEnd('.', ',', ';', ':', ')', ']', '!')
            if (rawUrl.isNotBlank()) {
                result.add(
                    SharedLinkItem(
                        messageId = msg.id,
                        url = rawUrl,
                        senderNickname = msg.senderNickname.ifBlank { "Message" },
                        timestamp = msg.timestamp,
                    )
                )
            }
        }
    }
    return result
}

internal fun extractSharedFileItems(messages: List<Message>): List<SharedFileItem> =
    messages.asReversed().mapNotNull { msg ->
        val envelope = msg.attachment?.toMediaEnvelope() ?: return@mapNotNull null
        if (envelope.viewOnce) return@mapNotNull null
        if (envelope.kind != "file") return@mapNotNull null
        SharedFileItem(
            messageId = msg.id,
            timestamp = msg.timestamp,
            envelope = envelope,
            senderNickname = msg.senderNickname.trim().ifBlank { "Message" },
        )
    }

internal fun extractSharedVoiceItems(messages: List<Message>): List<SharedVoiceItem> =
    messages.asReversed().mapNotNull { msg ->
        val envelope = msg.attachment?.toMediaEnvelope() ?: return@mapNotNull null
        if (envelope.viewOnce) return@mapNotNull null
        if (envelope.kind != "audio") return@mapNotNull null
        SharedVoiceItem(
            messageId = msg.id,
            timestamp = msg.timestamp,
            envelope = envelope,
            senderNickname = msg.senderNickname.trim().ifBlank { "Message" },
        )
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SharedContentDialog(
    messages: List<Message>,
    initialTab: Int,
    onDismiss: () -> Unit,
) {
    var selectedTab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 1)) }
    val mediaItems = remember(messages) { extractSharedMediaItems(messages) }
    val linkItems = remember(messages) { extractSharedLinkItems(messages) }

    var viewerItem by remember { mutableStateOf<Pair<EncryptedMediaEnvelope, File>?>(null) }
    val mediaBoundsMap = remember { mutableMapOf<String, Rect>() }

    CompositionLocalProvider(LocalChatMediaBounds provides mediaBoundsMap) {
        Dialog(
            onDismissRequest = onDismiss,
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                topBar = {
                    Column {
                        TopAppBar(
                            title = {
                                Text(
                                    text = "Shared content",
                                    fontFamily = GoogleSansFlex,
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            },
                            navigationIcon = {
                                InChatExpressiveBackButton(onClick = onDismiss)
                            },
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = MaterialTheme.colorScheme.background,
                                titleContentColor = MaterialTheme.colorScheme.onBackground,
                                navigationIconContentColor = MaterialTheme.colorScheme.onBackground,
                            ),
                        )
                        TabRow(
                            selectedTabIndex = selectedTab,
                            containerColor = MaterialTheme.colorScheme.background,
                        ) {
                            Tab(
                                selected = selectedTab == 0,
                                onClick = { selectedTab = 0 },
                                text = { Text("Media (${mediaItems.size})") },
                            )
                            Tab(
                                selected = selectedTab == 1,
                                onClick = { selectedTab = 1 },
                                text = { Text("Links (${linkItems.size})") },
                            )
                        }
                    }
                },
            ) { innerPadding ->
                when (selectedTab) {
                    0 -> SharedMediaGrid(
                        items = mediaItems,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding),
                        onOpenItem = { envelope, file ->
                            viewerItem = envelope to file
                        },
                    )

                    1 -> SharedLinksList(
                        items = linkItems,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding),
                    )
                }
            }
        }

        val activeViewer = viewerItem
        if (activeViewer != null) {
            val (envelope, file) = activeViewer
            SharedMediaViewerDialog(
                envelope = envelope,
                file = file,
                allItems = mediaItems,
                onDismiss = { viewerItem = null },
            )
        }
    }
}

@Composable
internal fun SharedMediaViewerDialog(
    envelope: EncryptedMediaEnvelope,
    file: File,
    allItems: List<SharedMediaItem> = emptyList(),
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val pages = remember(allItems, file.absolutePath) {
        val mapped = allItems.mapNotNull { item ->
            val cached = EncryptedMediaCache.getCachedIfPresent(context.applicationContext, item.envelope)
                ?: return@mapNotNull null
            FullscreenMediaPage(
                file = cached,
                kind = item.envelope.kind,
                sizeBytes = item.envelope.sizeBytes,
                mimeType = item.envelope.mimeType,
                senderName = item.senderNickname,
            )
        }
        if (mapped.any { it.file.absolutePath == file.absolutePath }) {
            mapped
        } else {
            listOf(
                FullscreenMediaPage(
                    file = file,
                    kind = envelope.kind,
                    sizeBytes = envelope.sizeBytes,
                    mimeType = envelope.mimeType,
                    senderName = allItems.firstOrNull { it.envelope.mediaId == envelope.mediaId }?.senderNickname.orEmpty(),
                )
            )
        }
    }
    val initialIndex = pages.indexOfFirst { it.file.absolutePath == file.absolutePath }.coerceAtLeast(0)
    InChatFullscreenMediaDialog(
        pages = pages,
        initialIndex = initialIndex,
        onDismiss = onDismiss,
    )
}

@Composable
private fun SharedMediaGrid(
    items: List<SharedMediaItem>,
    modifier: Modifier = Modifier,
    onOpenItem: (EncryptedMediaEnvelope, File) -> Unit,
) {
    if (items.isEmpty()) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    imageVector = Icons.Outlined.PhotoLibrary,
                    contentDescription = null,
                    modifier = Modifier.size(40.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "No photos or videos shared yet",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 14.sp,
                )
            }
        }
        return
    }

    val context = LocalContext.current

    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        modifier = modifier,
        contentPadding = PaddingValues(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        items(items, key = { it.messageId }) { item ->
            SharedMediaThumbnailTile(
                item = item,
                onOpenItem = onOpenItem,
            )
        }
    }
}

@Composable
internal fun SharedMediaThumbnailTile(
    item: SharedMediaItem,
    onOpenItem: (EncryptedMediaEnvelope, File) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val hostView = LocalView.current
    val mediaBoundsMap = LocalChatMediaBounds.current
    val downloadStates by EncryptedMediaCache.downloadStates.collectAsState()
    val envelope = item.envelope
    val activeState = downloadStates[envelope.mediaId]
    val cachedFile = remember(envelope.mediaId, activeState?.file) {
        activeState?.file ?: EncryptedMediaCache.getCachedIfPresent(context.applicationContext, envelope)
    }
    val isDownloading = activeState?.isDownloading == true
    val loadError = activeState?.error
    val isExpiredByAge =
        item.timestamp > 0L &&
            (System.currentTimeMillis() - item.timestamp) >= 7L * 24L * 60L * 60L * 1000L
    val isServerNotFound =
        loadError != null &&
            (loadError.contains("404", ignoreCase = true) ||
                loadError.contains("not found", ignoreCase = true) ||
                loadError.contains("expired", ignoreCase = true))
    val isUnavailable = cachedFile == null && (isExpiredByAge || isServerNotFound)
    val denomBytes = (activeState?.totalBytes ?: envelope.sizeBytes).coerceAtLeast(1L)
    val progress = if (isDownloading) {
        ((activeState?.bytesRead ?: 0L).toFloat() / denomBytes.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    if (cachedFile != null) {
        DisposableEffect(cachedFile.absolutePath) {
            onDispose {
                mediaBoundsMap?.remove(cachedFile.absolutePath)
            }
        }
    }

    Box(
        modifier = modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .then(
                if (cachedFile != null) {
                    Modifier.onGloballyPositioned { coords ->
                        if (coords.isAttached) {
                            mediaBoundsMap?.set(cachedFile.absolutePath, coords.boundsOnScreen(hostView))
                        }
                    }
                } else {
                    Modifier
                }
            )
            .clickable(enabled = !isUnavailable) {
                if (isDownloading) {
                    EncryptedMediaCache.cancelDownload(envelope.mediaId)
                } else if (cachedFile != null) {
                    onOpenItem(envelope, cachedFile)
                } else {
                    EncryptedMediaCache.startDownload(context.applicationContext, envelope)
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        when {
            cachedFile != null && envelope.kind == "photo" -> {
                AsyncImage(
                    model = cachedFile,
                    contentDescription = "Shared photo",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            cachedFile != null && envelope.kind == "video" -> {
                val thumbPreviewBitmap = remember(envelope.thumbBase64) {
                    decodeThumbPreview(envelope.thumbBase64)
                }
                val videoFrame by produceState<ImageBitmap?>(
                    initialValue = thumbPreviewBitmap,
                    cachedFile.absolutePath,
                ) {
                    val decoded = withContext(Dispatchers.IO) {
                        extractVideoPreviewFrame(cachedFile)?.asImageBitmap()
                    }
                    if (decoded != null) value = decoded
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0xFF14181D)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (videoFrame != null) {
                        Image(
                            bitmap = videoFrame!!,
                            contentDescription = "Shared video",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.22f)),
                    )
                    Surface(
                        shape = CircleShape,
                        color = Color.Black.copy(alpha = 0.62f),
                        modifier = Modifier.size(38.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Filled.PlayArrow,
                                contentDescription = "Play video",
                                tint = Color.White,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                    if (envelope.durationMs > 0L) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = Color.Black.copy(alpha = 0.62f),
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(6.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Videocam,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(11.dp),
                                )
                                Text(
                                    text = formatDuration(envelope.durationMs),
                                    color = Color.White,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                }
            }

            else -> {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier.padding(6.dp),
                ) {
                    if (isDownloading) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(28.dp)) {
                            CircularProgressIndicator(
                                progress = { progress },
                                modifier = Modifier.size(28.dp),
                                strokeWidth = 2.5.dp,
                            )
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "Cancel download",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    } else {
                        Icon(
                            imageVector = Icons.Filled.Download,
                            contentDescription = "Download media",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = when {
                            isDownloading -> "${(progress * 100).toInt()}%"
                            isUnavailable -> "Unavailable"
                            loadError != null -> "Retry"
                            else -> formatShortBytes(envelope.sizeBytes)
                        },
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (isDownloading) {
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .align(Alignment.BottomCenter),
                    )
                }
            }
        }
    }
}

@Composable
private fun SharedLinksList(
    items: List<SharedLinkItem>,
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    imageVector = Icons.Outlined.Link,
                    contentDescription = null,
                    modifier = Modifier.size(40.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "No links shared yet",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 14.sp,
                )
            }
        }
        return
    }

    LazyColumn(modifier = modifier) {
        items(items) { item ->
            SharedLinkRow(item = item)
            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 16.dp),
                color = MaterialTheme.colorScheme.outlineVariant,
            )
        }
    }
}

@Composable
internal fun SharedLinkRow(
    item: SharedLinkItem,
    onJumpToMessage: ((String) -> Unit)? = null,
) {
    val uriHandler = LocalUriHandler.current
    val dateFormat = remember { SimpleDateFormat("MMM d, yyyy", Locale.getDefault()) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { runCatching { uriHandler.openUri(item.url) } }
            .padding(start = 16.dp, end = if (onJumpToMessage != null && item.messageId.isNotBlank()) 6.dp else 16.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            modifier = Modifier.size(40.dp),
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Outlined.Link,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.url,
                color = MaterialTheme.colorScheme.primary,
                fontSize = 14.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val dateText = if (item.timestamp > 0L) {
                " · ${dateFormat.format(Date(item.timestamp))}"
            } else {
                ""
            }
            Text(
                text = "${item.senderNickname}$dateText",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp,
            )
        }
        if (onJumpToMessage != null && item.messageId.isNotBlank()) {
            IconButton(onClick = { onJumpToMessage(item.messageId) }) {
                Icon(
                    imageVector = Icons.Outlined.ChatBubbleOutline,
                    contentDescription = "Show in chat",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
internal fun SharedFileRow(
    item: SharedFileItem,
    onJumpToMessage: ((String) -> Unit)? = null,
) {
    val dateFormat = remember { SimpleDateFormat("MMM d, yyyy", Locale.getDefault()) }
    val displayName = item.envelope.fileName.trim().ifBlank { "Document" }
    val sizeText = if (item.envelope.sizeBytes > 0L) formatShortBytes(item.envelope.sizeBytes) else ""
    val dateText = if (item.timestamp > 0L) dateFormat.format(Date(item.timestamp)) else ""
    val subtitle = listOfNotNull(
        sizeText.takeIf { it.isNotBlank() },
        item.senderNickname.takeIf { it.isNotBlank() },
        dateText.takeIf { it.isNotBlank() },
    ).joinToString(" · ")

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = onJumpToMessage != null && item.messageId.isNotBlank()) {
                onJumpToMessage?.invoke(item.messageId)
            }
            .padding(start = 16.dp, end = if (onJumpToMessage != null && item.messageId.isNotBlank()) 6.dp else 16.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            modifier = Modifier.size(40.dp),
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.secondaryContainer,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Outlined.Description,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = displayName,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (onJumpToMessage != null && item.messageId.isNotBlank()) {
            IconButton(onClick = { onJumpToMessage(item.messageId) }) {
                Icon(
                    imageVector = Icons.Outlined.ChatBubbleOutline,
                    contentDescription = "Show in chat",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
internal fun SharedVoiceRow(
    item: SharedVoiceItem,
    onJumpToMessage: ((String) -> Unit)? = null,
) {
    val dateFormat = remember { SimpleDateFormat("MMM d, yyyy", Locale.getDefault()) }
    val durationText = if (item.envelope.durationMs > 0L) formatDuration(item.envelope.durationMs) else "Voice note"
    val dateText = if (item.timestamp > 0L) dateFormat.format(Date(item.timestamp)) else ""
    val subtitle = listOfNotNull(
        durationText,
        dateText.takeIf { it.isNotBlank() },
    ).joinToString(" · ")

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = onJumpToMessage != null && item.messageId.isNotBlank()) {
                onJumpToMessage?.invoke(item.messageId)
            }
            .padding(start = 16.dp, end = if (onJumpToMessage != null && item.messageId.isNotBlank()) 6.dp else 16.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            modifier = Modifier.size(40.dp),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Outlined.Mic,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.senderNickname.ifBlank { "Voice message" },
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (onJumpToMessage != null && item.messageId.isNotBlank()) {
            IconButton(onClick = { onJumpToMessage(item.messageId) }) {
                Icon(
                    imageVector = Icons.Outlined.ChatBubbleOutline,
                    contentDescription = "Show in chat",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

private fun formatShortBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.0f KB", kb)
    return String.format(Locale.US, "%.1f MB", kb / 1024.0)
}
