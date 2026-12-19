package com.example.inchat.ui.chat

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.RotateRight
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private enum class CropAspect(val label: String, val ratio: Float?) {
    FREE("Free", null),
    SQUARE("1:1", 1f),
    THREE_FOUR("3:4", 3f / 4f),
    FOUR_THREE("4:3", 4f / 3f),
    NINE_SIXTEEN("9:16", 9f / 16f),
    SIXTEEN_NINE("16:9", 16f / 9f),
}

private enum class DragTarget {
    NONE,
    TOP_LEFT,
    TOP_RIGHT,
    BOTTOM_LEFT,
    BOTTOM_RIGHT,
    MOVE,
}

@Composable
internal fun PhotoCropOverlay(
    sourceUri: Uri,
    onCancel: () -> Unit,
    onCropped: (Uri) -> Unit,
    onError: (String) -> Unit,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    var baseBitmap by remember(sourceUri) { mutableStateOf<Bitmap?>(null) }
    var rotationDegrees by remember(sourceUri) { mutableIntStateOf(0) }
    var selectedAspect by remember(sourceUri) { mutableStateOf(CropAspect.FREE) }
    var isSaving by remember { mutableStateOf(false) }

    // Normalized [0f..1f] crop rect relative to the displayed image bounds (starts uncropped)
    var normLeft by remember(sourceUri) { mutableStateOf(0f) }
    var normTop by remember(sourceUri) { mutableStateOf(0f) }
    var normRight by remember(sourceUri) { mutableStateOf(1f) }
    var normBottom by remember(sourceUri) { mutableStateOf(1f) }

    LaunchedEffect(sourceUri) {
        val loaded = withContext(Dispatchers.IO) {
            loadEditableBitmap(context, sourceUri, maxDimension = 2048)
        }
        if (loaded == null) {
            onError("Could not load photo for cropping.")
            onCancel()
        } else {
            baseBitmap = loaded
        }
    }

    val rotatedBitmap = remember(baseBitmap, rotationDegrees) {
        val bmp = baseBitmap ?: return@remember null
        if (rotationDegrees % 360 == 0) {
            bmp
        } else {
            val matrix = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
            Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, matrix, true)
        }
    }

    DisposableEffect(rotatedBitmap, baseBitmap) {
        val currentRotated = rotatedBitmap
        val currentBase = baseBitmap
        onDispose {
            if (currentRotated != null && currentRotated !== currentBase && !currentRotated.isRecycled) {
                currentRotated.recycle()
            }
        }
    }

    DisposableEffect(baseBitmap) {
        val currentBase = baseBitmap
        onDispose {
            if (currentBase != null && !currentBase.isRecycled) {
                currentBase.recycle()
            }
        }
    }

    BackHandler(onBack = onCancel)

    fun resetCrop(aspect: CropAspect, bmp: Bitmap?) {
        selectedAspect = aspect
        val ratio = aspect.ratio
        if (ratio == null || bmp == null || bmp.width <= 0 || bmp.height <= 0) {
            normLeft = 0f
            normTop = 0f
            normRight = 1f
            normBottom = 1f
            return
        }
        val imgAspect = bmp.width.toFloat() / bmp.height.toFloat()
        if (imgAspect > ratio) {
            val w = (ratio / imgAspect) * 0.9f
            val padX = (1f - w) / 2f
            normLeft = padX
            normRight = 1f - padX
            normTop = 0.05f
            normBottom = 0.95f
        } else {
            val h = (imgAspect / ratio) * 0.9f
            val padY = (1f - h) / 2f
            normLeft = 0.05f
            normRight = 0.95f
            normTop = padY
            normBottom = 1f - padY
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        val bmp = rotatedBitmap
        if (bmp == null) {
            CircularProgressIndicator(
                modifier = Modifier.align(Alignment.Center),
                color = MaterialTheme.colorScheme.primary,
            )
        } else {
            val imageBitmap = remember(bmp) { bmp.asImageBitmap() }

            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .align(Alignment.TopCenter),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.55f),
                    border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.22f)),
                ) {
                    IconButton(onClick = onCancel, modifier = Modifier.size(40.dp)) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Cancel crop",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }

                Text(
                    text = "Crop & Rotate",
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                )

                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .size(40.dp)
                        .clickable(enabled = !isSaving) {
                            isSaving = true
                            scope.launch {
                                val outUri = withContext(Dispatchers.IO) {
                                    saveCroppedBitmap(
                                        context = context,
                                        bitmap = bmp,
                                        normLeft = normLeft,
                                        normTop = normTop,
                                        normRight = normRight,
                                        normBottom = normBottom,
                                    )
                                }
                                isSaving = false
                                if (outUri != null) {
                                    onCropped(outUri)
                                } else {
                                    onError("Could not save cropped photo.")
                                }
                            }
                        },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (isSaving) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = "Apply crop",
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }

            // Center image + interactive 3x3 crop grid
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(top = 64.dp, bottom = 112.dp, start = 16.dp, end = 16.dp),
                contentAlignment = Alignment.Center,
            ) {
                val containerW = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
                val containerH = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
                val imgAspect = bmp.width.toFloat() / bmp.height.toFloat().coerceAtLeast(1f)
                val containerAspect = containerW / containerH

                val dispW: Float
                val dispH: Float
                if (imgAspect > containerAspect) {
                    dispW = containerW
                    dispH = containerW / imgAspect
                } else {
                    dispH = containerH
                    dispW = containerH * imgAspect
                }

                val handleHitPx = with(density) { 30.dp.toPx() }
                val minCropPx = with(density) { 64.dp.toPx() }
                val minNormW = (minCropPx / dispW).coerceIn(0.1f, 0.5f)
                val minNormH = (minCropPx / dispH).coerceIn(0.1f, 0.5f)

                Box(
                    modifier = Modifier
                        .size(
                            width = with(density) { dispW.toDp() },
                            height = with(density) { dispH.toDp() },
                        )
                        .pointerInput(bmp, selectedAspect) {
                            var activeTarget = DragTarget.NONE
                            detectDragGestures(
                                onDragStart = { start ->
                                    val l = normLeft * dispW
                                    val t = normTop * dispH
                                    val r = normRight * dispW
                                    val b = normBottom * dispH
                                    activeTarget = when {
                                        hypotDist(start, Offset(l, t)) <= handleHitPx -> DragTarget.TOP_LEFT
                                        hypotDist(start, Offset(r, t)) <= handleHitPx -> DragTarget.TOP_RIGHT
                                        hypotDist(start, Offset(l, b)) <= handleHitPx -> DragTarget.BOTTOM_LEFT
                                        hypotDist(start, Offset(r, b)) <= handleHitPx -> DragTarget.BOTTOM_RIGHT
                                        start.x in l..r && start.y in t..b -> DragTarget.MOVE
                                        else -> DragTarget.NONE
                                    }
                                },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    val dx = dragAmount.x / dispW
                                    val dy = dragAmount.y / dispH
                                    val lockedRatio = selectedAspect.ratio?.let { targetRatio ->
                                        targetRatio * (bmp.height.toFloat() / bmp.width.toFloat().coerceAtLeast(1f))
                                    }
                                    when (activeTarget) {
                                        DragTarget.MOVE -> {
                                            val w = normRight - normLeft
                                            val h = normBottom - normTop
                                            val newL = (normLeft + dx).coerceIn(0f, 1f - w)
                                            val newT = (normTop + dy).coerceIn(0f, 1f - h)
                                            normLeft = newL
                                            normTop = newT
                                            normRight = newL + w
                                            normBottom = newT + h
                                        }
                                        DragTarget.TOP_LEFT -> {
                                            if (lockedRatio != null) {
                                                val anchorR = normRight
                                                val anchorB = normBottom
                                                val maxW = anchorR
                                                val maxH = anchorB
                                                val candidateW = (anchorR - (normLeft + dx)).coerceIn(minNormW, maxW)
                                                val candidateH = (candidateW / lockedRatio).coerceIn(minNormH, maxH)
                                                val finalW = (candidateH * lockedRatio).coerceIn(minNormW, maxW)
                                                val finalH = (finalW / lockedRatio).coerceIn(minNormH, maxH)
                                                normLeft = anchorR - finalW
                                                normTop = anchorB - finalH
                                            } else {
                                                normLeft = (normLeft + dx).coerceIn(0f, normRight - minNormW)
                                                normTop = (normTop + dy).coerceIn(0f, normBottom - minNormH)
                                            }
                                        }
                                        DragTarget.TOP_RIGHT -> {
                                            if (lockedRatio != null) {
                                                val anchorL = normLeft
                                                val anchorB = normBottom
                                                val maxW = 1f - anchorL
                                                val maxH = anchorB
                                                val candidateW = ((normRight + dx) - anchorL).coerceIn(minNormW, maxW)
                                                val candidateH = (candidateW / lockedRatio).coerceIn(minNormH, maxH)
                                                val finalW = (candidateH * lockedRatio).coerceIn(minNormW, maxW)
                                                val finalH = (finalW / lockedRatio).coerceIn(minNormH, maxH)
                                                normRight = anchorL + finalW
                                                normTop = anchorB - finalH
                                            } else {
                                                normRight = (normRight + dx).coerceIn(normLeft + minNormW, 1f)
                                                normTop = (normTop + dy).coerceIn(0f, normBottom - minNormH)
                                            }
                                        }
                                        DragTarget.BOTTOM_LEFT -> {
                                            if (lockedRatio != null) {
                                                val anchorR = normRight
                                                val anchorT = normTop
                                                val maxW = anchorR
                                                val maxH = 1f - anchorT
                                                val candidateW = (anchorR - (normLeft + dx)).coerceIn(minNormW, maxW)
                                                val candidateH = (candidateW / lockedRatio).coerceIn(minNormH, maxH)
                                                val finalW = (candidateH * lockedRatio).coerceIn(minNormW, maxW)
                                                val finalH = (finalW / lockedRatio).coerceIn(minNormH, maxH)
                                                normLeft = anchorR - finalW
                                                normBottom = anchorT + finalH
                                            } else {
                                                normLeft = (normLeft + dx).coerceIn(0f, normRight - minNormW)
                                                normBottom = (normBottom + dy).coerceIn(normTop + minNormH, 1f)
                                            }
                                        }
                                        DragTarget.BOTTOM_RIGHT -> {
                                            if (lockedRatio != null) {
                                                val anchorL = normLeft
                                                val anchorT = normTop
                                                val maxW = 1f - anchorL
                                                val maxH = 1f - anchorT
                                                val candidateW = ((normRight + dx) - anchorL).coerceIn(minNormW, maxW)
                                                val candidateH = (candidateW / lockedRatio).coerceIn(minNormH, maxH)
                                                val finalW = (candidateH * lockedRatio).coerceIn(minNormW, maxW)
                                                val finalH = (finalW / lockedRatio).coerceIn(minNormH, maxH)
                                                normRight = anchorL + finalW
                                                normBottom = anchorT + finalH
                                            } else {
                                                normRight = (normRight + dx).coerceIn(normLeft + minNormW, 1f)
                                                normBottom = (normBottom + dy).coerceIn(normTop + minNormH, 1f)
                                            }
                                        }
                                        DragTarget.NONE -> Unit
                                    }
                                },
                                onDragEnd = { activeTarget = DragTarget.NONE },
                                onDragCancel = { activeTarget = DragTarget.NONE },
                            )
                        },
                ) {
                    Image(
                        bitmap = imageBitmap,
                        contentDescription = "Crop preview",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )

                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val l = normLeft * size.width
                        val t = normTop * size.height
                        val r = normRight * size.width
                        val b = normBottom * size.height
                        val cropRect = Rect(l, t, r, b)

                        // Dim outside crop area
                        val scrimPath = Path().apply {
                            fillType = PathFillType.EvenOdd
                            addRect(Rect(Offset.Zero, size))
                            addRect(cropRect)
                        }
                        drawPath(scrimPath, color = Color.Black.copy(alpha = 0.58f))

                        // Border
                        drawRect(
                            color = Color.White.copy(alpha = 0.9f),
                            topLeft = cropRect.topLeft,
                            size = Size(cropRect.width, cropRect.height),
                            style = Stroke(width = 1.4.dp.toPx()),
                        )

                        // 3x3 rule-of-thirds grid inside crop box
                        val gridColor = Color.White.copy(alpha = 0.42f)
                        val gridStroke = 0.9.dp.toPx()
                        val thirdW = cropRect.width / 3f
                        val thirdH = cropRect.height / 3f
                        drawLine(gridColor, Offset(l + thirdW, t), Offset(l + thirdW, b), gridStroke)
                        drawLine(gridColor, Offset(l + thirdW * 2f, t), Offset(l + thirdW * 2f, b), gridStroke)
                        drawLine(gridColor, Offset(l, t + thirdH), Offset(r, t + thirdH), gridStroke)
                        drawLine(gridColor, Offset(l, t + thirdH * 2f), Offset(r, t + thirdH * 2f), gridStroke)

                        // Crisp corner L-brackets
                        val bracketLen = 18.dp.toPx()
                        val bracketStroke = 3.dp.toPx()
                        val cornerColor = Color.White
                        // Top-left
                        drawLine(cornerColor, Offset(l, t), Offset(l + bracketLen, t), bracketStroke)
                        drawLine(cornerColor, Offset(l, t), Offset(l, t + bracketLen), bracketStroke)
                        // Top-right
                        drawLine(cornerColor, Offset(r, t), Offset(r - bracketLen, t), bracketStroke)
                        drawLine(cornerColor, Offset(r, t), Offset(r, t + bracketLen), bracketStroke)
                        // Bottom-left
                        drawLine(cornerColor, Offset(l, b), Offset(l + bracketLen, b), bracketStroke)
                        drawLine(cornerColor, Offset(l, b), Offset(l, b - bracketLen), bracketStroke)
                        // Bottom-right
                        drawLine(cornerColor, Offset(r, b), Offset(r - bracketLen, b), bracketStroke)
                        drawLine(cornerColor, Offset(r, b), Offset(r, b - bracketLen), bracketStroke)
                    }
                }
            }

            // Bottom toolbar: Aspect ratio chips + Rotate 90 + Reset
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CropAspect.entries.forEach { aspect ->
                        val active = selectedAspect == aspect
                        Surface(
                            shape = CircleShape,
                            color = if (active) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                            } else {
                                Color.White.copy(alpha = 0.10f)
                            },
                            border = BorderStroke(
                                width = 1.dp,
                                color = if (active) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    Color.White.copy(alpha = 0.2f)
                                },
                            ),
                            modifier = Modifier.clickable { resetCrop(aspect, bmp) },
                        ) {
                            Text(
                                text = aspect.label,
                                color = if (active) MaterialTheme.colorScheme.primary else Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        }
                    }

                    Surface(
                        shape = CircleShape,
                        color = Color.White.copy(alpha = 0.12f),
                        modifier = Modifier.clickable {
                            rotationDegrees = (rotationDegrees + 90) % 360
                            normLeft = 0f
                            normTop = 0f
                            normRight = 1f
                            normBottom = 1f
                        },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.RotateRight,
                                contentDescription = "Rotate 90 degrees",
                                tint = Color.White,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = "90°",
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun hypotDist(a: Offset, b: Offset): Float =
    kotlin.math.hypot(a.x - b.x, a.y - b.y)

private fun loadEditableBitmap(context: Context, uri: Uri, maxDimension: Int): Bitmap? {
    return runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = ImageDecoder.createSource(context.contentResolver, uri)
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val w = info.size.width
                val h = info.size.height
                val longest = max(w, h)
                if (longest > maxDimension) {
                    val scale = maxDimension.toFloat() / longest.toFloat()
                    decoder.setTargetSize(
                        (w * scale).roundToInt().coerceAtLeast(1),
                        (h * scale).roundToInt().coerceAtLeast(1),
                    )
                }
            }
        } else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
            var sampleSize = 1
            while (max(bounds.outWidth, bounds.outHeight) / sampleSize > maxDimension * 2) {
                sampleSize *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val decoded = context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, opts)
            } ?: return null
            val rotation = readExifRotationDegrees(context, uri)
            if (rotation != 0) {
                val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
                Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
                    .also { if (it !== decoded) decoded.recycle() }
            } else {
                decoded
            }
        }
    }.getOrNull()
}

private fun readExifRotationDegrees(context: Context, uri: Uri): Int = runCatching {
    context.contentResolver.openInputStream(uri)?.use { stream ->
        val exif = ExifInterface(stream)
        when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90
            ExifInterface.ORIENTATION_ROTATE_180 -> 180
            ExifInterface.ORIENTATION_ROTATE_270 -> 270
            else -> 0
        }
    } ?: 0
}.getOrDefault(0)

private fun saveCroppedBitmap(
    context: Context,
    bitmap: Bitmap,
    normLeft: Float,
    normTop: Float,
    normRight: Float,
    normBottom: Float,
): Uri? = runCatching {
    val x = (normLeft * bitmap.width).roundToInt().coerceIn(0, bitmap.width - 1)
    val y = (normTop * bitmap.height).roundToInt().coerceIn(0, bitmap.height - 1)
    val w = ((normRight - normLeft) * bitmap.width).roundToInt().coerceIn(1, bitmap.width - x)
    val h = ((normBottom - normTop) * bitmap.height).roundToInt().coerceIn(1, bitmap.height - y)
    val cropped = Bitmap.createBitmap(bitmap, x, y, w, h)
    val snapDir = File(context.cacheDir, "camera_snaps").apply { mkdirs() }
    val outFile = File(snapDir, "crop_${System.currentTimeMillis()}.jpg")
    FileOutputStream(outFile).use { out ->
        cropped.compress(Bitmap.CompressFormat.JPEG, 92, out)
    }
    if (cropped !== bitmap) cropped.recycle()
    Uri.fromFile(outFile)
}.getOrNull()
