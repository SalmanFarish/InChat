package com.example.inchat.ui.settings

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.TrafficStats
import android.net.Uri
import android.os.Process
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Audiotrack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DataUsage
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Photo
import androidx.compose.material.icons.outlined.Sort
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import android.widget.MediaController
import android.widget.VideoView
import coil.compose.AsyncImage
import com.example.inchat.data.media.CachedMediaBreakdown
import com.example.inchat.data.media.CachedMediaItem
import com.example.inchat.data.media.EncryptedMediaCache
import com.example.inchat.data.media.MediaPreferences
import com.example.inchat.ui.components.InChatExpressiveBackButton
import com.example.inchat.ui.components.InChatLoadingIndicator
import com.example.inchat.ui.theme.GoogleSansFlex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private enum class ClearingPhase {
    IDLE,
    CLEARING,
    DONE,
}

private enum class MediaFilter(val label: String) {
    ALL("All"),
    PHOTOS("Photos"),
    VIDEOS("Videos"),
}

private enum class MediaSort(val label: String) {
    NEWEST("Newest"),
    LARGEST("Largest"),
}

private data class MediaSection(
    val title: String,
    val visualItems: List<CachedMediaItem>,
)

internal data class DataUsageSnapshot(
    val receivedBytes: Long,
    val sentBytes: Long,
    val sinceMs: Long,
    val supported: Boolean,
) {
    val totalBytes: Long get() = receivedBytes + sentBytes
}

internal object DataUsageTracker {
    private const val PREFS_NAME = "inchat_data_usage"
    private const val KEY_HAS_BASELINE = "has_baseline"
    private const val KEY_ACC_RX = "acc_rx"
    private const val KEY_ACC_TX = "acc_tx"
    private const val KEY_LAST_RX = "last_rx"
    private const val KEY_LAST_TX = "last_tx"
    private const val KEY_SINCE_MS = "since_ms"

    fun getSnapshot(context: Context): DataUsageSnapshot {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val uid = Process.myUid()
        val currentRx = TrafficStats.getUidRxBytes(uid)
        val currentTx = TrafficStats.getUidTxBytes(uid)
        val supported = currentRx != TrafficStats.UNSUPPORTED.toLong() &&
            currentTx != TrafficStats.UNSUPPORTED.toLong() &&
            currentRx >= 0L &&
            currentTx >= 0L

        if (!supported) {
            val accRx = prefs.getLong(KEY_ACC_RX, 0L)
            val accTx = prefs.getLong(KEY_ACC_TX, 0L)
            val sinceMs = prefs.getLong(KEY_SINCE_MS, System.currentTimeMillis())
            return DataUsageSnapshot(
                receivedBytes = accRx,
                sentBytes = accTx,
                sinceMs = sinceMs,
                supported = false,
            )
        }

        val hasBaseline = prefs.getBoolean(KEY_HAS_BASELINE, false)
        if (!hasBaseline) {
            val now = System.currentTimeMillis()
            prefs.edit()
                .putBoolean(KEY_HAS_BASELINE, true)
                .putLong(KEY_ACC_RX, currentRx)
                .putLong(KEY_ACC_TX, currentTx)
                .putLong(KEY_LAST_RX, currentRx)
                .putLong(KEY_LAST_TX, currentTx)
                .putLong(KEY_SINCE_MS, now)
                .apply()
            return DataUsageSnapshot(
                receivedBytes = currentRx,
                sentBytes = currentTx,
                sinceMs = now,
                supported = true,
            )
        }

        val lastRx = prefs.getLong(KEY_LAST_RX, currentRx)
        val lastTx = prefs.getLong(KEY_LAST_TX, currentTx)
        val deltaRx = if (currentRx >= lastRx) currentRx - lastRx else currentRx
        val deltaTx = if (currentTx >= lastTx) currentTx - lastTx else currentTx
        val accRx = prefs.getLong(KEY_ACC_RX, 0L) + deltaRx
        val accTx = prefs.getLong(KEY_ACC_TX, 0L) + deltaTx
        val sinceMs = prefs.getLong(KEY_SINCE_MS, System.currentTimeMillis())

        prefs.edit()
            .putLong(KEY_ACC_RX, accRx)
            .putLong(KEY_ACC_TX, accTx)
            .putLong(KEY_LAST_RX, currentRx)
            .putLong(KEY_LAST_TX, currentTx)
            .apply()

        return DataUsageSnapshot(
            receivedBytes = accRx,
            sentBytes = accTx,
            sinceMs = sinceMs,
            supported = true,
        )
    }

    fun reset(context: Context): DataUsageSnapshot {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val uid = Process.myUid()
        val currentRx = TrafficStats.getUidRxBytes(uid).coerceAtLeast(0L)
        val currentTx = TrafficStats.getUidTxBytes(uid).coerceAtLeast(0L)
        val now = System.currentTimeMillis()
        prefs.edit()
            .putBoolean(KEY_HAS_BASELINE, true)
            .putLong(KEY_ACC_RX, 0L)
            .putLong(KEY_ACC_TX, 0L)
            .putLong(KEY_LAST_RX, currentRx)
            .putLong(KEY_LAST_TX, currentTx)
            .putLong(KEY_SINCE_MS, now)
            .apply()
        return DataUsageSnapshot(
            receivedBytes = 0L,
            sentBytes = 0L,
            sinceMs = now,
            supported = true,
        )
    }
}

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalFoundationApi::class,
)
@Composable
fun StorageAndMediaScreen(
    onBackClick: () -> Unit,
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    var breakdown by remember {
        mutableStateOf(EncryptedMediaCache.getStorageBreakdown(context))
    }
    var dataUsage by remember {
        mutableStateOf<DataUsageSnapshot?>(null)
    }
    var cachedItems by remember {
        mutableStateOf<List<CachedMediaItem>>(emptyList())
    }
    var selectedFilter by remember { mutableStateOf(MediaFilter.ALL) }
    var selectedSort by remember { mutableStateOf(MediaSort.NEWEST) }

    var clearPhotos by remember { mutableStateOf(false) }
    var clearAudio by remember { mutableStateOf(false) }
    var clearVideos by remember { mutableStateOf(false) }

    var isSelectionMode by remember { mutableStateOf(false) }
    var selectedPaths by remember { mutableStateOf<Set<String>>(emptySet()) }

    var clearingPhase by remember { mutableStateOf(ClearingPhase.IDLE) }
    var lastFreedBytes by remember { mutableLongStateOf(0L) }
    var clearProgressTarget by remember { mutableStateOf(0f) }

    var previewItem by remember { mutableStateOf<CachedMediaItem?>(null) }
    val autoSaveToGallery by MediaPreferences.observeAutoSaveToGallery(context).collectAsState()

    suspend fun reloadCache() {
        val (newBreakdown, newItems) = withContext(Dispatchers.IO) {
            EncryptedMediaCache.getStorageBreakdown(context) to
                EncryptedMediaCache.listCachedMedia(context)
        }
        val usage = withContext(Dispatchers.IO) {
            DataUsageTracker.getSnapshot(context)
        }
        breakdown = newBreakdown
        cachedItems = newItems
        dataUsage = usage
        if (newBreakdown.photoCount == 0) clearPhotos = false
        if (newBreakdown.audioCount == 0) clearAudio = false
        if (newBreakdown.videoCount == 0) clearVideos = false
        val validPaths = newItems.mapTo(mutableSetOf()) { it.file.absolutePath }
        selectedPaths = selectedPaths.intersect(validPaths)
        if (selectedPaths.isEmpty()) isSelectionMode = false
    }

    LaunchedEffect(Unit) {
        reloadCache()
    }

    BackHandler(enabled = clearingPhase == ClearingPhase.CLEARING || isSelectionMode) {
        if (isSelectionMode && clearingPhase != ClearingPhase.CLEARING) {
            isSelectionMode = false
            selectedPaths = emptySet()
        }
    }

    val visualCachedItems = remember(cachedItems) {
        cachedItems.filter { it.type == "photo" || it.type == "video" }
    }

    val filteredItems = remember(visualCachedItems, selectedFilter, selectedSort) {
        val base = when (selectedFilter) {
            MediaFilter.ALL -> visualCachedItems
            MediaFilter.PHOTOS -> visualCachedItems.filter { it.type == "photo" }
            MediaFilter.VIDEOS -> visualCachedItems.filter { it.type == "video" }
        }
        when (selectedSort) {
            MediaSort.NEWEST -> base.sortedByDescending { it.lastModifiedMs }
            MediaSort.LARGEST -> base.sortedByDescending { it.sizeBytes }
        }
    }

    val mediaSections = remember(filteredItems, selectedSort) {
        if (selectedSort == MediaSort.LARGEST) {
            if (filteredItems.isEmpty()) {
                emptyList()
            } else {
                listOf(
                    MediaSection(
                        title = "Largest files",
                        visualItems = filteredItems,
                    )
                )
            }
        } else {
            groupMediaByDate(filteredItems)
        }
    }

    val allCategoriesSelected =
        (breakdown.photoCount == 0 || clearPhotos) &&
            (breakdown.audioCount == 0 || clearAudio) &&
            (breakdown.videoCount == 0 || clearVideos) &&
            breakdown.totalCount > 0

    val categorySelectedBytes =
        (if (clearPhotos) breakdown.photoBytes else 0L) +
            (if (clearAudio) breakdown.audioBytes else 0L) +
            (if (clearVideos) breakdown.videoBytes else 0L)
    val categorySelectedCount =
        (if (clearPhotos) breakdown.photoCount else 0) +
            (if (clearAudio) breakdown.audioCount else 0) +
            (if (clearVideos) breakdown.videoCount else 0)

    val selectedFiles = remember(cachedItems, selectedPaths) {
        cachedItems.filter { it.file.absolutePath in selectedPaths }
    }
    val selectedFilesBytes = remember(selectedFiles) {
        selectedFiles.sumOf { it.sizeBytes }
    }

    val animatedTotalBytes by animateFloatAsState(
        targetValue = breakdown.totalBytes.toFloat(),
        animationSpec = tween(durationMillis = 650, easing = FastOutSlowInEasing),
        label = "totalStorageBytes",
    )
    val animatedClearProgress by animateFloatAsState(
        targetValue = clearProgressTarget,
        animationSpec = tween(durationMillis = 750, easing = FastOutSlowInEasing),
        label = "clearProgress",
    )

    val photoColor = MaterialTheme.colorScheme.primary
    val audioColor = MaterialTheme.colorScheme.tertiary
    val videoColor = MaterialTheme.colorScheme.secondary

    fun runCleanup(deleteBlock: () -> Long) {
        if (clearingPhase == ClearingPhase.CLEARING) return
        clearingPhase = ClearingPhase.CLEARING
        clearProgressTarget = 0.25f

        coroutineScope.launch {
            val deleteJob = async(Dispatchers.IO) { deleteBlock() }
            delay(260)
            clearProgressTarget = 0.72f
            val freed = deleteJob.await()
            delay(320)
            clearProgressTarget = 1f
            reloadCache()
            lastFreedBytes = freed
            delay(220)
            clearingPhase = ClearingPhase.DONE
            delay(1500)
            clearingPhase = ClearingPhase.IDLE
            clearProgressTarget = 0f
        }
    }

    fun toggleItemSelection(item: CachedMediaItem) {
        val path = item.file.absolutePath
        val updated = if (path in selectedPaths) {
            selectedPaths - path
        } else {
            selectedPaths + path
        }
        selectedPaths = updated
        isSelectionMode = updated.isNotEmpty()
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = if (isSelectionMode) {
                            "${selectedPaths.size} selected"
                        } else {
                            "Storage & media"
                        },
                        fontFamily = GoogleSansFlex,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                },
                navigationIcon = {
                    InChatExpressiveBackButton(
                        onClick = {
                            if (clearingPhase != ClearingPhase.CLEARING) {
                                if (isSelectionMode) {
                                    isSelectionMode = false
                                    selectedPaths = emptySet()
                                } else {
                                    onBackClick()
                                }
                            }
                        },
                    )
                },
                actions = {
                    if (isSelectionMode) {
                        val allVisibleSelected = filteredItems.isNotEmpty() &&
                            filteredItems.all { it.file.absolutePath in selectedPaths }
                        TextButton(
                            onClick = {
                                selectedPaths = if (allVisibleSelected) {
                                    emptySet()
                                } else {
                                    filteredItems.mapTo(mutableSetOf()) { it.file.absolutePath }
                                }
                                if (selectedPaths.isEmpty()) isSelectionMode = false
                            },
                            shapes = ButtonDefaults.shapes(),
                        ) {
                            Text(if (allVisibleSelected) "Deselect all" else "Select all")
                        }
                    } else if (filteredItems.isNotEmpty()) {
                        TextButton(
                            onClick = { isSelectionMode = true },
                            shapes = ButtonDefaults.shapes(),
                        ) {
                            Text("Select")
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground,
                    navigationIconContentColor = MaterialTheme.colorScheme.onBackground,
                ),
            )
        },
        bottomBar = {
            AnimatedVisibility(
                visible = isSelectionMode && selectedPaths.isNotEmpty(),
                enter = slideInVertically { it } + fadeIn(),
                exit = slideOutVertically { it } + fadeOut(),
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(
                            onClick = {
                                isSelectionMode = false
                                selectedPaths = emptySet()
                            },
                            shapes = ButtonDefaults.shapes(),
                        ) {
                            Text("Cancel")
                        }
                        Button(
                            onClick = {
                                val filesToDelete = selectedFiles.map { it.file }
                                isSelectionMode = false
                                selectedPaths = emptySet()
                                runCleanup {
                                    EncryptedMediaCache.deleteCachedFiles(context, filesToDelete)
                                }
                            },
                            enabled = clearingPhase != ClearingPhase.CLEARING,
                            shapes = ButtonDefaults.shapes(),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError,
                            ),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Delete ${selectedFiles.size} (${formatStorageBytes(selectedFilesBytes)})")
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(
                start = 16.dp,
                top = 8.dp,
                end = 16.dp,
                bottom = if (isSelectionMode) 96.dp else 36.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                StorageOverviewCard(
                    breakdown = breakdown,
                    animatedTotalBytes = animatedTotalBytes.toLong(),
                    clearingPhase = clearingPhase,
                    clearProgress = animatedClearProgress,
                    lastFreedBytes = lastFreedBytes,
                    photoColor = photoColor,
                    audioColor = audioColor,
                    videoColor = videoColor,
                )
            }

            dataUsage?.let { usage ->
                item {
                    DataUsageOverviewCard(
                        snapshot = usage,
                        receivedColor = photoColor,
                        sentColor = videoColor,
                        onResetClick = {
                            coroutineScope.launch {
                                dataUsage = withContext(Dispatchers.IO) {
                                    DataUsageTracker.reset(context)
                                }
                            }
                        },
                    )
                }
            }

            item {
                Text(
                    text = "Gallery",
                    modifier = Modifier.padding(start = 6.dp, bottom = 8.dp),
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontFamily = GoogleSansFlex,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    tonalElevation = 0.dp,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                MediaPreferences.setAutoSaveToGalleryEnabled(
                                    context,
                                    !autoSaveToGallery,
                                )
                            }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(
                            modifier = Modifier.size(44.dp),
                            shape = RoundedCornerShape(14.dp),
                            color = photoColor.copy(alpha = 0.14f),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Outlined.Photo,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp),
                                    tint = photoColor,
                                )
                            }
                        }

                        Spacer(Modifier.width(12.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Auto-save to gallery",
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontFamily = GoogleSansFlex,
                                    fontSize = 14.sp,
                                ),
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = "Automatically save downloaded photos and videos to your device gallery.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        Spacer(Modifier.width(12.dp))

                        Switch(
                            checked = autoSaveToGallery,
                            onCheckedChange = { enabled ->
                                MediaPreferences.setAutoSaveToGalleryEnabled(context, enabled)
                            },
                        )
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Clear by type",
                        modifier = Modifier.padding(start = 6.dp),
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontFamily = GoogleSansFlex,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (breakdown.totalCount > 0) {
                        TextButton(
                            onClick = {
                                val next = !allCategoriesSelected
                                clearPhotos = next && breakdown.photoCount > 0
                                clearAudio = next && breakdown.audioCount > 0
                                clearVideos = next && breakdown.videoCount > 0
                            },
                            enabled = clearingPhase != ClearingPhase.CLEARING,
                            shapes = ButtonDefaults.shapes(),
                        ) {
                            Text(if (allCategoriesSelected) "Deselect all" else "Select all")
                        }
                    }
                }

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    tonalElevation = 0.dp,
                ) {
                    Column {
                        MediaCategoryRoundRow(
                            icon = Icons.Outlined.Photo,
                            accentColor = photoColor,
                            label = "Photos",
                            count = breakdown.photoCount,
                            bytes = breakdown.photoBytes,
                            selected = clearPhotos && breakdown.photoCount > 0,
                            enabled = clearingPhase != ClearingPhase.CLEARING && breakdown.photoCount > 0,
                            isClearing = clearingPhase == ClearingPhase.CLEARING && clearPhotos && breakdown.photoCount > 0,
                            onToggle = { clearPhotos = !clearPhotos },
                        )

                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                        )

                        MediaCategoryRoundRow(
                            icon = Icons.Outlined.Audiotrack,
                            accentColor = audioColor,
                            label = "Audio & voice notes",
                            count = breakdown.audioCount,
                            bytes = breakdown.audioBytes,
                            selected = clearAudio && breakdown.audioCount > 0,
                            enabled = clearingPhase != ClearingPhase.CLEARING && breakdown.audioCount > 0,
                            isClearing = clearingPhase == ClearingPhase.CLEARING && clearAudio && breakdown.audioCount > 0,
                            onToggle = { clearAudio = !clearAudio },
                        )

                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                        )

                        MediaCategoryRoundRow(
                            icon = Icons.Outlined.Videocam,
                            accentColor = videoColor,
                            label = "Videos",
                            count = breakdown.videoCount,
                            bytes = breakdown.videoBytes,
                            selected = clearVideos && breakdown.videoCount > 0,
                            enabled = clearingPhase != ClearingPhase.CLEARING && breakdown.videoCount > 0,
                            isClearing = clearingPhase == ClearingPhase.CLEARING && clearVideos && breakdown.videoCount > 0,
                            onToggle = { clearVideos = !clearVideos },
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))

                val canClear = categorySelectedCount > 0 && clearingPhase != ClearingPhase.CLEARING
                InChatClearActionButton(
                    clearingPhase = clearingPhase,
                    enabled = canClear,
                    label = when {
                        categorySelectedCount > 0 -> "Clear selected (${formatStorageBytes(categorySelectedBytes)})"
                        breakdown.totalCount == 0 -> "Nothing cached"
                        else -> "Select types above to clear"
                    },
                    lastFreedBytes = lastFreedBytes,
                    onClick = {
                        if (!canClear) return@InChatClearActionButton
                        val p = clearPhotos
                        val a = clearAudio
                        val v = clearVideos
                        runCleanup {
                            EncryptedMediaCache.clearCachedMedia(
                                context = context,
                                clearPhotos = p,
                                clearAudio = a,
                                clearVideos = v,
                            )
                        }
                    },
                )
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Downloaded media",
                        modifier = Modifier.padding(start = 6.dp),
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontFamily = GoogleSansFlex,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    Surface(
                        onClick = {
                            selectedSort = if (selectedSort == MediaSort.NEWEST) {
                                MediaSort.LARGEST
                            } else {
                                MediaSort.NEWEST
                            }
                        },
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Sort,
                                contentDescription = "Sort",
                                modifier = Modifier.size(15.dp),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = selectedSort.label,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontFamily = GoogleSansFlex,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MediaFilter.entries.forEach { filter ->
                        val count = when (filter) {
                            MediaFilter.ALL -> visualCachedItems.size
                            MediaFilter.PHOTOS -> breakdown.photoCount
                            MediaFilter.VIDEOS -> breakdown.videoCount
                        }
                        val selected = selectedFilter == filter
                        val cornerRadius by animateDpAsState(
                            targetValue = if (selected) 20.dp else 12.dp,
                            animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
                            label = "mediaFilterCorner",
                        )
                        Surface(
                            onClick = { selectedFilter = filter },
                            shape = RoundedCornerShape(cornerRadius),
                            color = if (selected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLow
                            },
                        ) {
                            Text(
                                text = "${filter.label} ($count)",
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontFamily = GoogleSansFlex,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                ),
                                color = if (selected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                    }
                }
            }

            if (mediaSections.isEmpty()) {
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(24.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 28.dp, horizontal = 16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Storage,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                modifier = Modifier.size(28.dp),
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = if (selectedFilter == MediaFilter.ALL) {
                                    "No downloaded photos or videos on this device."
                                } else {
                                    "No ${selectedFilter.label.lowercase()} cached on this device."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                mediaSections.forEach { section ->
                    item(key = "header_${section.title}") {
                        Text(
                            text = section.title,
                            modifier = Modifier.padding(start = 6.dp, top = 4.dp),
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontFamily = GoogleSansFlex,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 12.sp,
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    if (section.visualItems.isNotEmpty()) {
                        val rows = section.visualItems.chunked(3)
                        items(
                            items = rows,
                            key = { row -> "${section.title}_grid_${row.first().file.absolutePath}" },
                        ) { rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                rowItems.forEach { item ->
                                    val selected = item.file.absolutePath in selectedPaths
                                    CachedMediaGridTile(
                                        item = item,
                                        selectionMode = isSelectionMode,
                                        selected = selected,
                                        modifier = Modifier.weight(1f),
                                        onClick = {
                                            if (isSelectionMode) {
                                                toggleItemSelection(item)
                                            } else {
                                                previewItem = item
                                            }
                                        },
                                        onLongClick = {
                                            toggleItemSelection(item)
                                        },
                                    )
                                }
                                repeat(3 - rowItems.size) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    previewItem?.let { item ->
        CachedMediaPreviewDialog(
            item = item,
            onDismiss = { previewItem = null },
            onDelete = {
                previewItem = null
                runCleanup {
                    EncryptedMediaCache.deleteCachedFiles(context, listOf(item.file))
                }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun InChatClearActionButton(
    clearingPhase: ClearingPhase,
    enabled: Boolean,
    label: String,
    lastFreedBytes: Long,
    onClick: () -> Unit,
) {
    val isDone = clearingPhase == ClearingPhase.DONE
    val foreground = when {
        isDone -> MaterialTheme.colorScheme.primary
        enabled || clearingPhase == ClearingPhase.CLEARING -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
    }
    val containerColor = when {
        isDone -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
        enabled || clearingPhase == ClearingPhase.CLEARING ->
            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
        else -> MaterialTheme.colorScheme.surfaceContainerLow
    }
    val effectsSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .height(50.dp)
            .clip(RoundedCornerShape(20.dp))
            .clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(20.dp),
        color = containerColor,
    ) {
        AnimatedContent(
            targetState = clearingPhase,
            transitionSpec = {
                (fadeIn(effectsSpec) + scaleIn(initialScale = 0.96f)) togetherWith
                    (fadeOut(effectsSpec) + scaleOut(targetScale = 0.96f))
            },
            label = "inChatClearButton",
        ) { phase ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                when (phase) {
                    ClearingPhase.CLEARING -> {
                        InChatLoadingIndicator(
                            size = 18.dp,
                            color = foreground,
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = "Clearing cache…",
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontFamily = GoogleSansFlex,
                                fontSize = 14.sp,
                            ),
                            fontWeight = FontWeight.Medium,
                            color = foreground,
                        )
                    }

                    ClearingPhase.DONE -> {
                        Icon(
                            imageVector = Icons.Outlined.CheckCircle,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = foreground,
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = "Freed ${formatStorageBytes(lastFreedBytes)}",
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontFamily = GoogleSansFlex,
                                fontSize = 14.sp,
                            ),
                            fontWeight = FontWeight.SemiBold,
                            color = foreground,
                        )
                    }

                    ClearingPhase.IDLE -> {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = foreground,
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = label,
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontFamily = GoogleSansFlex,
                                fontSize = 14.sp,
                            ),
                            fontWeight = FontWeight.Medium,
                            color = foreground,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StorageOverviewCard(
    breakdown: CachedMediaBreakdown,
    animatedTotalBytes: Long,
    clearingPhase: ClearingPhase,
    clearProgress: Float,
    lastFreedBytes: Long,
    photoColor: Color,
    audioColor: Color,
    videoColor: Color,
) {
    val total = breakdown.totalBytes.coerceAtLeast(1L).toFloat()
    val photoFraction by animateFloatAsState(
        targetValue = if (breakdown.totalBytes == 0L) 0f else (breakdown.photoBytes / total),
        animationSpec = tween(durationMillis = 600, easing = FastOutSlowInEasing),
        label = "photoFraction",
    )
    val audioFraction by animateFloatAsState(
        targetValue = if (breakdown.totalBytes == 0L) 0f else (breakdown.audioBytes / total),
        animationSpec = tween(durationMillis = 600, easing = FastOutSlowInEasing),
        label = "audioFraction",
    )
    val videoFraction by animateFloatAsState(
        targetValue = if (breakdown.totalBytes == 0L) 0f else (breakdown.videoBytes / total),
        animationSpec = tween(durationMillis = 600, easing = FastOutSlowInEasing),
        label = "videoFraction",
    )

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier.size(46.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                    ) {}

                    if (clearingPhase == ClearingPhase.CLEARING) {
                        CircularProgressIndicator(
                            progress = { clearProgress },
                            modifier = Modifier.size(28.dp),
                            strokeWidth = 2.4.dp,
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.outlineVariant,
                        )
                    } else {
                        Icon(
                            imageVector = if (clearingPhase == ClearingPhase.DONE) {
                                Icons.Outlined.CheckCircle
                            } else {
                                Icons.Outlined.Storage
                            },
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(21.dp),
                        )
                    }
                }

                Spacer(Modifier.width(14.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = when (clearingPhase) {
                            ClearingPhase.CLEARING -> "Cleaning up…"
                            ClearingPhase.DONE -> "Freed ${formatStorageBytes(lastFreedBytes)}"
                            ClearingPhase.IDLE -> formatStorageBytes(animatedTotalBytes)
                        },
                        style = MaterialTheme.typography.headlineSmall.copy(
                            fontFamily = GoogleSansFlex,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 22.sp,
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                    )

                    Spacer(Modifier.height(2.dp))

                    Text(
                        text = if (breakdown.totalCount == 0) {
                            "No downloaded media cached"
                        } else {
                            "${breakdown.totalCount} cached file${if (breakdown.totalCount == 1) "" else "s"} · messages stay in chat"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            AnimatedVisibility(
                visible = clearingPhase == ClearingPhase.CLEARING,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                Column {
                    LinearProgressIndicator(
                        progress = { clearProgress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp)
                            .clip(CircleShape),
                        color = MaterialTheme.colorScheme.error,
                        trackColor = MaterialTheme.colorScheme.surface,
                        strokeCap = StrokeCap.Round,
                    )
                    Spacer(Modifier.height(10.dp))
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surface),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (photoFraction > 0.005f) {
                    Box(
                        modifier = Modifier
                            .weight(photoFraction)
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .background(photoColor),
                    )
                }
                if (audioFraction > 0.005f) {
                    Box(
                        modifier = Modifier
                            .weight(audioFraction)
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .background(audioColor),
                    )
                }
                if (videoFraction > 0.005f) {
                    Box(
                        modifier = Modifier
                            .weight(videoFraction)
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .background(videoColor),
                    )
                }
                val emptyWeight = (1f - (photoFraction + audioFraction + videoFraction)).coerceAtLeast(0f)
                if (emptyWeight > 0.005f) {
                    Spacer(Modifier.weight(emptyWeight))
                }
            }

            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                StorageLegendDot(color = photoColor, label = "Photos")
                StorageLegendDot(color = audioColor, label = "Audio")
                StorageLegendDot(color = videoColor, label = "Videos")
            }
        }
    }
}

@Composable
private fun StorageLegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DataUsageOverviewCard(
    snapshot: DataUsageSnapshot,
    receivedColor: Color,
    sentColor: Color,
    onResetClick: () -> Unit,
) {
    val sinceLabel = remember(snapshot.sinceMs) {
        SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(snapshot.sinceMs))
    }
    val total = snapshot.totalBytes.coerceAtLeast(1L).toFloat()

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    modifier = Modifier.size(40.dp),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.DataUsage,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Network data used",
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontFamily = GoogleSansFlex,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 15.sp,
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = if (snapshot.supported) {
                            "Since $sinceLabel · Messages & media"
                        } else {
                            "Data counters unavailable on this device"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (snapshot.supported) {
                    TextButton(
                        onClick = onResetClick,
                        enabled = snapshot.totalBytes > 0L,
                        shapes = ButtonDefaults.shapes(),
                    ) {
                        Text("Reset")
                    }
                }
            }

            Text(
                text = formatStorageBytes(snapshot.totalBytes),
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontFamily = GoogleSansFlex,
                    fontWeight = FontWeight.Bold,
                    fontSize = 24.sp,
                ),
                color = MaterialTheme.colorScheme.onSurface,
            )

            if (snapshot.totalBytes > 0L) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    if (snapshot.receivedBytes > 0L) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .weight((snapshot.receivedBytes / total).coerceAtLeast(0.03f))
                                .background(receivedColor),
                        )
                    }
                    if (snapshot.sentBytes > 0L) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .weight((snapshot.sentBytes / total).coerceAtLeast(0.03f))
                                .background(sentColor),
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DataUsageLegendItem(
                    color = receivedColor,
                    label = "Received · ${formatStorageBytes(snapshot.receivedBytes)}",
                )
                DataUsageLegendItem(
                    color = sentColor,
                    label = "Sent · ${formatStorageBytes(snapshot.sentBytes)}",
                )
            }
        }
    }
}

@Composable
private fun DataUsageLegendItem(
    color: Color,
    label: String,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun MediaCategoryRoundRow(
    icon: ImageVector,
    accentColor: Color,
    label: String,
    count: Int,
    bytes: Long,
    selected: Boolean,
    enabled: Boolean,
    isClearing: Boolean,
    onToggle: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onToggle)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            modifier = Modifier.size(44.dp),
            shape = RoundedCornerShape(14.dp),
            color = accentColor.copy(alpha = if (count > 0) 0.14f else 0.06f),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = if (count > 0) {
                        accentColor
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                    },
                )
            }
        }

        Spacer(Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontFamily = GoogleSansFlex,
                    fontSize = 14.sp,
                ),
                fontWeight = FontWeight.Medium,
                color = if (count > 0) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                },
            )

            Spacer(Modifier.height(2.dp))

            Text(
                text = when {
                    isClearing -> "Clearing…"
                    count == 0 -> "No cached files"
                    else -> "$count file${if (count == 1) "" else "s"} · ${formatStorageBytes(bytes)}"
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (isClearing) accentColor else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Spacer(Modifier.width(10.dp))

        RoundSelectionCircle(
            selected = selected,
            enabled = enabled,
            isLoading = isClearing,
            accentColor = accentColor,
            onClick = onToggle,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun RoundSelectionCircle(
    selected: Boolean,
    enabled: Boolean,
    isLoading: Boolean = false,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    onClick: () -> Unit,
) {
    val spatialSpec = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
    val colorSpec = MaterialTheme.motionScheme.fastEffectsSpec<Color>()
    val effectsSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    val scale by animateFloatAsState(
        targetValue = if (selected) 1f else 0.92f,
        animationSpec = spatialSpec,
        label = "roundToggleScale",
    )
    val fill by animateColorAsState(
        targetValue = if (selected) accentColor else Color.Transparent,
        animationSpec = colorSpec,
        label = "roundToggleFill",
    )
    val border by animateColorAsState(
        targetValue = when {
            selected -> accentColor
            enabled -> MaterialTheme.colorScheme.outline
            else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
        },
        animationSpec = colorSpec,
        label = "roundToggleBorder",
    )

    Box(
        modifier = Modifier
            .size(26.dp)
            .scale(scale)
            .clip(CircleShape)
            .background(fill)
            .border(width = 1.8.dp, color = border, shape = CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (isLoading) {
            InChatLoadingIndicator(
                size = 14.dp,
                color = MaterialTheme.colorScheme.onPrimary,
            )
        } else {
            AnimatedVisibility(
                visible = selected,
                enter = fadeIn(effectsSpec) + scaleIn(initialScale = 0.5f),
                exit = fadeOut(effectsSpec) + scaleOut(targetScale = 0.5f),
            ) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = "Selected",
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(15.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CachedMediaGridTile(
    item: CachedMediaItem,
    selectionMode: Boolean,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val thumb by produceState<ImageBitmap?>(initialValue = null, item.file.absolutePath) {
        value = withContext(Dispatchers.IO) {
            loadMediaThumbnail(item.file, item.type == "video")?.asImageBitmap()
        }
    }

    Box(
        modifier = modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .then(
                if (selected) {
                    Modifier.border(
                        width = 2.5.dp,
                        color = MaterialTheme.colorScheme.primary,
                        shape = RoundedCornerShape(16.dp),
                    )
                } else {
                    Modifier
                }
            )
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            ),
    ) {
        if (thumb != null) {
            Image(
                bitmap = thumb!!,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (item.type == "video") Icons.Outlined.Videocam else Icons.Outlined.Photo,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.size(26.dp),
                )
            }
        }

        if (item.type == "video") {
            Surface(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(36.dp),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.82f),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = "Video",
                        tint = MaterialTheme.colorScheme.inverseOnSurface,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }

        if (selectionMode) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(
                        if (selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.surface.copy(alpha = 0.75f)
                        }
                    )
                    .border(
                        width = 1.5.dp,
                        color = if (selected) MaterialTheme.colorScheme.primary else Color.White,
                        shape = CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (selected) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = "Selected",
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(13.dp),
                    )
                }
            }
        }

        Surface(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(8.dp),
            shape = RoundedCornerShape(50),
            color = MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.82f),
        ) {
            Text(
                text = formatStorageBytes(item.sizeBytes),
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = MaterialTheme.colorScheme.inverseOnSurface,
            )
        }
    }
}

@Composable
private fun CachedMediaPreviewDialog(
    item: CachedMediaItem,
    onDismiss: () -> Unit,
    onDelete: () -> Unit,
) {
    val dateLabel = remember(item.lastModifiedMs) {
        SimpleDateFormat("MMM d, yyyy · h:mm a", Locale.getDefault()).format(Date(item.lastModifiedMs))
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.94f))
                .clickable(onClick = onDismiss),
        ) {
            if (item.type == "video") {
                AndroidView(
                    factory = { ctx ->
                        VideoView(ctx).apply {
                            setVideoURI(Uri.fromFile(item.file))
                            val controller = MediaController(ctx)
                            controller.setAnchorView(this)
                            setMediaController(controller)
                            setOnPreparedListener { mp ->
                                mp.isLooping = true
                                start()
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.Center),
                )
            } else {
                AsyncImage(
                    model = item.file,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .align(Alignment.TopCenter)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f),
                ) {
                    Text(
                        text = "${formatStorageBytes(item.sizeBytes)} · $dateLabel",
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(
                        onClick = onDelete,
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.9f),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = "Delete",
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                    Surface(
                        onClick = onDismiss,
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.9f),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Close",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }
            }
        }
    }
}

private fun groupMediaByDate(items: List<CachedMediaItem>): List<MediaSection> {
    if (items.isEmpty()) return emptyList()

    val now = Calendar.getInstance()
    val todayYear = now.get(Calendar.YEAR)
    val todayDay = now.get(Calendar.DAY_OF_YEAR)

    val yesterday = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
    val yesterdayYear = yesterday.get(Calendar.YEAR)
    val yesterdayDay = yesterday.get(Calendar.DAY_OF_YEAR)

    val weekAgoMs = now.timeInMillis - 7L * 24L * 60L * 60L * 1000L
    val monthFormat = SimpleDateFormat("MMMM yyyy", Locale.getDefault())

    val grouped = LinkedHashMap<String, MutableList<CachedMediaItem>>()
    val itemCal = Calendar.getInstance()

    for (item in items) {
        itemCal.timeInMillis = item.lastModifiedMs
        val year = itemCal.get(Calendar.YEAR)
        val day = itemCal.get(Calendar.DAY_OF_YEAR)

        val bucket = when {
            year == todayYear && day == todayDay -> "Today"
            year == yesterdayYear && day == yesterdayDay -> "Yesterday"
            item.lastModifiedMs >= weekAgoMs -> "This week"
            else -> monthFormat.format(Date(item.lastModifiedMs))
        }
        grouped.getOrPut(bucket) { mutableListOf() }.add(item)
    }

    return grouped.map { (title, groupItems) ->
        MediaSection(
            title = title,
            visualItems = groupItems,
        )
    }
}

private fun loadMediaThumbnail(file: File, isVideo: Boolean): Bitmap? {
    if (!file.exists()) return null
    if (isVideo) {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            retriever.getFrameAtTime(0)
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    var sample = 1
    while (bounds.outWidth / sample > 360 || bounds.outHeight / sample > 360) {
        sample *= 2
    }
    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
    return BitmapFactory.decodeFile(file.absolutePath, opts)
}

private fun formatStorageBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.0f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
    return String.format(Locale.US, "%.2f GB", mb / 1024.0)
}
