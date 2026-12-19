package com.example.inchat.ui.profile

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.util.Base64
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.rounded.AddAPhoto
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import com.example.inchat.ui.components.InChatExpressiveBackButton
import com.example.inchat.ui.components.InChatLoadingIndicator
import com.example.inchat.ui.theme.GoogleSansFlex
import com.example.inchat.ui.theme.InChatMotion
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

private const val PROFILE_PHOTO_OUTPUT_SIZE =
    512

private const val PROFILE_PHOTO_MAX_BYTES =
    200 * 1024

private const val PROFILE_PHOTO_INITIAL_QUALITY =
    90

private const val PROFILE_PHOTO_MIN_QUALITY =
    45

private const val CROP_GRID_DIVISIONS =
    3

private const val CROP_CIRCLE_FRACTION =
    0.84f

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ProfilePhotoScreen(
    currentPhotoData: String,
    onBackClick: () -> Unit,
    onSavePhoto: (ByteArray) -> Unit,
    onRemovePhoto: () -> Unit,
    isSaving: Boolean = false,
    screenTitle: String = "Profile photo",
    adjustmentTitle: String = "Frame your photo",
    adjustmentDescription: String = "Pinch or drag to position inside the circle.",
    removeButtonText: String = "Remove"
) {
    val context =
        androidx.compose.ui.platform.LocalContext.current

    val scope =
        rememberCoroutineScope()

    var selectedBitmap by
    remember {
        mutableStateOf<Bitmap?>(null)
    }

    var zoom by
    remember {
        mutableFloatStateOf(1f)
    }

    var offsetX by
    remember {
        mutableFloatStateOf(0f)
    }

    var offsetY by
    remember {
        mutableFloatStateOf(0f)
    }

    var previewSize by
    remember {
        mutableStateOf(
            IntSize.Zero
        )
    }

    var isLoadingPhoto by
    remember {
        mutableStateOf(false)
    }

    var errorMessage by
    remember {
        mutableStateOf<String?>(null)
    }

    BackHandler(enabled = isSaving || isLoadingPhoto) {}

    val photoPickerLauncher =
        rememberLauncherForActivityResult(
            contract =
                ActivityResultContracts
                    .PickVisualMedia()
        ) { uri ->

            if (uri == null) {
                return@rememberLauncherForActivityResult
            }

            scope.launch {

                isLoadingPhoto =
                    true

                errorMessage =
                    null

                val bitmap =
                    withContext(
                        Dispatchers.IO
                    ) {

                        decodeSelectedBitmap(
                            contentResolver =
                                context.contentResolver,

                            uri =
                                uri
                        )
                    }

                isLoadingPhoto =
                    false

                if (bitmap == null) {

                    errorMessage =
                        "Could not open that image. Please choose another photo."

                    return@launch
                }

                selectedBitmap =
                    bitmap

                zoom =
                    1f

                offsetX =
                    0f

                offsetY =
                    0f
            }
        }

    fun openPhotoPicker() {
        if (!isSaving && !isLoadingPhoto) {
            photoPickerLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        }
    }

    fun resetFraming() {
        zoom = 1f
        offsetX = 0f
        offsetY = 0f
    }

    val hasFramingChanges = selectedBitmap != null &&
        (zoom > 1.01f || kotlin.math.abs(offsetX) > 1f || kotlin.math.abs(offsetY) > 1f)

    /*
     * Load the existing database photo once when the screen
     * opens. This allows the user to reposition an existing
     * profile picture before saving it again.
     */
    LaunchedEffect(
        currentPhotoData
    ) {

        if (
            selectedBitmap != null ||
            currentPhotoData.isBlank()
        ) {
            return@LaunchedEffect
        }

        val bitmap =
            withContext(
                Dispatchers.Default
            ) {

                decodeDatabasePhoto(
                    currentPhotoData
                )
            }

        if (bitmap != null) {

            selectedBitmap =
                bitmap
        }
    }

    /*
     * Compose may still reference the Bitmap while the screen is
     * leaving composition. Do not call Bitmap.recycle() here;
     * letting the bitmap be garbage-collected avoids rendering a
     * recycled bitmap during navigation.
     */

    Scaffold(

        containerColor =
            MaterialTheme
                .colorScheme
                .background,

        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = screenTitle,
                        fontFamily = GoogleSansFlex,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                },
                navigationIcon = {
                    InChatExpressiveBackButton(
                        onClick = {
                            if (!isSaving && !isLoadingPhoto) onBackClick()
                        },
                    )
                },
                actions = {
                    if (currentPhotoData.isNotBlank() && !isSaving && !isLoadingPhoto) {
                        IconButton(
                            onClick = { onRemovePhoto() },
                            shapes = IconButtonDefaults.shapes(),
                            modifier = Modifier.padding(end = 6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteOutline,
                                contentDescription = removeButtonText,
                                tint = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.background,
                ),
            )
        }

    ) { innerPadding ->

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 20.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val hasPhoto = selectedBitmap != null || currentPhotoData.isNotBlank()
                    val isEditing = selectedBitmap != null
                    Box(
                        modifier = Modifier
                            .then(
                                if (isEditing) {
                                    Modifier
                                        .sizeIn(maxWidth = 340.dp, maxHeight = 340.dp)
                                        .fillMaxWidth()
                                        .aspectRatio(1f)
                                        .clip(RoundedCornerShape(24.dp))
                                        .background(Color(0xFF0E0F12))
                                } else {
                                    Modifier
                                        .sizeIn(maxWidth = 260.dp, maxHeight = 260.dp)
                                        .fillMaxWidth(0.76f)
                                        .aspectRatio(1f)
                                        .clip(CircleShape)
                                        .border(
                                            width = if (hasPhoto) 2.dp else 1.5.dp,
                                            color = if (hasPhoto) {
                                                MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
                                            } else {
                                                MaterialTheme.colorScheme.outlineVariant
                                            },
                                            shape = CircleShape
                                        )
                                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                }
                            )
                            .then(
                                if (selectedBitmap == null) {
                                    Modifier.clickable(
                                        enabled = !isSaving && !isLoadingPhoto,
                                        onClick = { openPhotoPicker() }
                                    )
                                } else {
                                    Modifier
                                }
                            )
                            .onSizeChanged {
                                previewSize = it
                            }
                            .pointerInput(
                                selectedBitmap,
                                isSaving
                            ) {
                                detectTransformGestures { _, pan, gestureZoom, _ ->
                                    val activeBitmap = selectedBitmap
                                    if (
                                        activeBitmap == null ||
                                        isSaving ||
                                        isLoadingPhoto ||
                                        previewSize.width <= 0 ||
                                        previewSize.height <= 0
                                    ) {
                                        return@detectTransformGestures
                                    }

                                    zoom = (zoom * gestureZoom).coerceIn(1f, 4f)
                                    offsetX += pan.x
                                    offsetY += pan.y

                                    val vw = previewSize.width.toFloat()
                                    val vh = previewSize.height.toFloat()
                                    val baseScale = max(
                                        vw / activeBitmap.width.toFloat(),
                                        vh / activeBitmap.height.toFloat(),
                                    )
                                    val scaledW = activeBitmap.width * baseScale * zoom
                                    val scaledH = activeBitmap.height * baseScale * zoom
                                    val circleDiameter = min(vw, vh) * CROP_CIRCLE_FRACTION

                                    val maxOffsetX = max(0f, (scaledW - circleDiameter) / 2f)
                                    val maxOffsetY = max(0f, (scaledH - circleDiameter) / 2f)

                                    offsetX = offsetX.coerceIn(-maxOffsetX, maxOffsetX)
                                    offsetY = offsetY.coerceIn(-maxOffsetY, maxOffsetY)
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        val bitmap = selectedBitmap

                        if (bitmap != null) {
                            Image(
                                bitmap = bitmap.asImageBitmap(),
                                contentDescription = "Profile photo preview",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        scaleX = zoom
                                        scaleY = zoom
                                        translationX = offsetX
                                        translationY = offsetY
                                    }
                            )
                        } else if (currentPhotoData.isNotBlank()) {
                            InChatProfileAvatar(
                                profilePhotoUrl = currentPhotoData,
                                modifier = Modifier.fillMaxSize(),
                                iconSize = 84.dp,
                                contentDescription = "Current profile picture"
                            )
                        } else {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.padding(20.dp),
                            ) {
                                Surface(
                                    modifier = Modifier.size(64.dp),
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Rounded.AddAPhoto,
                                            contentDescription = null,
                                            modifier = Modifier.size(28.dp),
                                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        )
                                    }
                                }
                                Text(
                                    text = "Add photo",
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontFamily = GoogleSansFlex,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }

                        if (bitmap != null) {
                            val gridColor = Color.White.copy(alpha = 0.24f)
                            val ringColor = Color.White.copy(alpha = 0.88f)
                            val scrimColor = Color.Black.copy(alpha = 0.56f)

                            Canvas(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        compositingStrategy = CompositingStrategy.Offscreen
                                    }
                            ) {
                                val diameter = size.minDimension * CROP_CIRCLE_FRACTION
                                val radius = diameter / 2f
                                val circleLeft = (size.width - diameter) / 2f
                                val circleTop = (size.height - diameter) / 2f

                                // Dim outer area and punch a clean circular cutout
                                drawRect(color = scrimColor)
                                drawCircle(
                                    color = Color.Transparent,
                                    radius = radius,
                                    center = center,
                                    blendMode = BlendMode.Clear,
                                )

                                // Rule-of-thirds grid clipped inside the circular cutout
                                val circlePath = Path().apply {
                                    addOval(
                                        Rect(
                                            offset = Offset(circleLeft, circleTop),
                                            size = Size(diameter, diameter),
                                        )
                                    )
                                }
                                clipPath(circlePath) {
                                    val gridStroke = 0.9.dp.toPx()
                                    val step = diameter / CROP_GRID_DIVISIONS
                                    for (index in 1 until CROP_GRID_DIVISIONS) {
                                        val x = circleLeft + step * index
                                        drawLine(
                                            color = gridColor,
                                            start = Offset(x, circleTop),
                                            end = Offset(x, circleTop + diameter),
                                            strokeWidth = gridStroke,
                                        )
                                        val y = circleTop + step * index
                                        drawLine(
                                            color = gridColor,
                                            start = Offset(circleLeft, y),
                                            end = Offset(circleLeft + diameter, y),
                                            strokeWidth = gridStroke,
                                        )
                                    }
                                }

                                // Crisp circular crop ring
                                drawCircle(
                                    color = ringColor,
                                    radius = radius,
                                    center = center,
                                    style = Stroke(width = 1.5.dp.toPx()),
                                )
                            }
                        }

                        if (isLoadingPhoto || isSaving) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.45f)),
                                contentAlignment = Alignment.Center
                            ) {
                                InChatLoadingIndicator(size = 38.dp)
                            }
                        }
                    }

                    if (selectedBitmap != null) {
                        Spacer(Modifier.height(16.dp))

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            Text(
                                text = "Pinch or drag to adjust",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                            AnimatedVisibility(
                                visible = hasFramingChanges && !isSaving && !isLoadingPhoto,
                                enter = fadeIn(animationSpec = InChatMotion.effects(140)),
                                exit = fadeOut(animationSpec = InChatMotion.effects(110)),
                            ) {
                                TextButton(
                                    onClick = { resetFraming() },
                                    shapes = ButtonDefaults.shapes(),
                                    modifier = Modifier.padding(start = 6.dp),
                                ) {
                                    Text(
                                        text = "Reset",
                                        style = MaterialTheme.typography.labelLarge.copy(
                                            fontFamily = GoogleSansFlex,
                                            fontWeight = FontWeight.SemiBold,
                                        ),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            errorMessage?.let { message ->
                Spacer(modifier = Modifier.height(12.dp))
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                ) {
                    Text(
                        text = message,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            if (selectedBitmap == null && currentPhotoData.isBlank()) {
                Button(
                    onClick = { openPhotoPicker() },
                    enabled = !isSaving && !isLoadingPhoto,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PhotoLibrary,
                        contentDescription = null,
                        modifier = Modifier.size(19.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Choose photo",
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontFamily = GoogleSansFlex,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    FilledTonalButton(
                        onClick = { openPhotoPicker() },
                        enabled = !isSaving && !isLoadingPhoto,
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PhotoLibrary,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Change",
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontFamily = GoogleSansFlex,
                                fontWeight = FontWeight.SemiBold,
                            ),
                        )
                    }

                    Button(
                        onClick = {
                            val bitmap = selectedBitmap ?: return@Button

                            if (previewSize.width <= 0 || previewSize.height <= 0) {
                                errorMessage = "Could not prepare the photo."
                                return@Button
                            }

                            scope.launch {
                                val croppedBytes = withContext(Dispatchers.Default) {
                                    cropAndCompressProfilePhoto(
                                        bitmap = bitmap,
                                        previewSize = previewSize,
                                        zoom = zoom,
                                        offsetX = offsetX,
                                        offsetY = offsetY
                                    )
                                }

                                if (croppedBytes == null) {
                                    errorMessage = "Could not compress the photo. Please try another image."
                                } else {
                                    errorMessage = null
                                    onSavePhoto(croppedBytes)
                                }
                            }
                        },
                        enabled = selectedBitmap != null && !isSaving && !isLoadingPhoto,
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier
                            .weight(1.3f)
                            .height(52.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            modifier = Modifier.size(19.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (isSaving) "Saving…" else "Save",
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontFamily = GoogleSansFlex,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                        )
                    }
                }
            }
        }
    }
}

/*
 * ============================================================
 * DECODE SELECTED GALLERY IMAGE
 * ============================================================
 */

private fun decodeSelectedBitmap(
    contentResolver: android.content.ContentResolver,
    uri: android.net.Uri
): Bitmap? {

    val bounds =
        BitmapFactory.Options().apply {
            inJustDecodeBounds = true
        }

    try {

        contentResolver
            .openInputStream(
                uri
            )
            ?.use { inputStream ->

                BitmapFactory.decodeStream(
                    inputStream,
                    null,
                    bounds
                )
            }

    } catch (
        _: Exception
    ) {

        return null
    }

    if (
        bounds.outWidth <= 0 ||
        bounds.outHeight <= 0
    ) {

        return null
    }

    var sampleSize =
        1

    while (
        bounds.outWidth / sampleSize > 2048 ||
        bounds.outHeight / sampleSize > 2048
    ) {

        sampleSize *=
            2
    }

    val options =
        BitmapFactory.Options().apply {

            inSampleSize =
                sampleSize

            inPreferredConfig =
                Bitmap.Config.ARGB_8888
        }

    val decoded = try {
        contentResolver
            .openInputStream(uri)
            ?.use { inputStream ->
                BitmapFactory.decodeStream(
                    inputStream,
                    null,
                    options
                )
            }
    } catch (_: Exception) {
        null
    } ?: return null

    val orientation = try {
        contentResolver
            .openInputStream(uri)
            ?.use { inputStream ->
                ExifInterface(inputStream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
    } catch (_: Exception) {
        ExifInterface.ORIENTATION_NORMAL
    }

    val matrix = Matrix()
    when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
        ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
        ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
        else -> return decoded
    }

    return try {
        val rotated = Bitmap.createBitmap(
            decoded,
            0,
            0,
            decoded.width,
            decoded.height,
            matrix,
            true
        )
        if (rotated !== decoded) {
            decoded.recycle()
        }
        rotated
    } catch (_: Exception) {
        decoded
    }
}

/*
 * ============================================================
 * DATABASE PHOTO DECODER
 * ============================================================
 */

private fun decodeDatabasePhoto(
    value: String
): Bitmap? {

    if (
        !value.startsWith(
            "data:image/",
            ignoreCase = true
        )
    ) {

        return null
    }

    val separatorIndex =
        value.indexOf(
            ","
        )

    if (
        separatorIndex < 0
    ) {

        return null
    }

    val base64Data =
        value
            .substring(
                separatorIndex + 1
            )
            .trim()

    if (
        base64Data.isBlank()
    ) {

        return null
    }

    return try {

        val bytes =
            Base64.decode(
                base64Data,
                Base64.DEFAULT
            )

        BitmapFactory.decodeByteArray(
            bytes,
            0,
            bytes.size
        )

    } catch (
        _: Exception
    ) {

        null
    }
}

/*
 * ============================================================
 * CROP + COMPRESS
 * ============================================================
 */

private fun cropAndCompressProfilePhoto(
    bitmap: Bitmap,
    previewSize: IntSize,
    zoom: Float,
    offsetX: Float,
    offsetY: Float
): ByteArray? {

    if (
        previewSize.width <= 0 ||
        previewSize.height <= 0 ||
        bitmap.width <= 0 ||
        bitmap.height <= 0
    ) {

        return null
    }

    val viewportWidth =
        previewSize.width.toFloat()

    val viewportHeight =
        previewSize.height.toFloat()

    val baseScale =
        max(

            viewportWidth /
                    bitmap.width.toFloat(),

            viewportHeight /
                    bitmap.height.toFloat()
        )

    val scale =
        baseScale *
                zoom

    val scaledWidth =
        bitmap.width *
                scale

    val scaledHeight =
        bitmap.height *
                scale

    val imageLeft =
        (
                viewportWidth -
                        scaledWidth
                ) / 2f +
                offsetX

    val imageTop =
        (
                viewportHeight -
                        scaledHeight
                ) / 2f +
                offsetY

    val circleDiameter =
        min(
            viewportWidth,
            viewportHeight
        ) * CROP_CIRCLE_FRACTION

    val cutoutLeft =
        (
                viewportWidth -
                        circleDiameter
                ) / 2f

    val cutoutTop =
        (
                viewportHeight -
                        circleDiameter
                ) / 2f

    val cropLeft =
        (
                (cutoutLeft - imageLeft) /
                        scale
                )
            .coerceIn(
                0f,
                bitmap.width.toFloat()
            )

    val cropTop =
        (
                (cutoutTop - imageTop) /
                        scale
                )
            .coerceIn(
                0f,
                bitmap.height.toFloat()
            )

    val cropWidth =
        min(
            circleDiameter /
                    scale,

            bitmap.width -
                    cropLeft
        )

    val cropHeight =
        min(
            circleDiameter /
                    scale,

            bitmap.height -
                    cropTop
        )

    if (
        cropWidth <= 0f ||
        cropHeight <= 0f
    ) {

        return null
    }

    val cropSize =
        min(
            cropWidth,
            cropHeight
        )

    val adjustedLeft =
        (
                cropLeft +
                        (cropWidth - cropSize) / 2f
                )
            .toInt()
            .coerceIn(
                0,
                bitmap.width - 1
            )

    val adjustedTop =
        (
                cropTop +
                        (cropHeight - cropSize) / 2f
                )
            .toInt()
            .coerceIn(
                0,
                bitmap.height - 1
            )

    val maxCropSize =
        min(
            cropSize.toInt(),
            min(
                bitmap.width -
                        adjustedLeft,

                bitmap.height -
                        adjustedTop
            )
        )

    if (
        maxCropSize <= 0
    ) {

        return null
    }

    val croppedBitmap =
        Bitmap.createBitmap(

            bitmap,

            adjustedLeft,

            adjustedTop,

            maxCropSize,

            maxCropSize
        )

    val outputBitmap =
        Bitmap.createScaledBitmap(

            croppedBitmap,

            PROFILE_PHOTO_OUTPUT_SIZE,

            PROFILE_PHOTO_OUTPUT_SIZE,

            true
        )

    if (outputBitmap !== croppedBitmap) {
        croppedBitmap.recycle()
    }

    var quality =
        PROFILE_PHOTO_INITIAL_QUALITY

    var result =
        compressJpeg(
            bitmap =
                outputBitmap,

            quality =
                quality
        )

    while (
        result != null &&
        result.size >
        PROFILE_PHOTO_MAX_BYTES &&
        quality >
        PROFILE_PHOTO_MIN_QUALITY
    ) {

        quality -=
            5

        result =
            compressJpeg(
                bitmap =
                    outputBitmap,

                quality =
                    quality
            )
    }

    return if (
        result != null &&
        result.size <=
        PROFILE_PHOTO_MAX_BYTES
    ) {

        result

    } else {

        null
    }
}

/*
 * ============================================================
 * JPEG COMPRESSION
 * ============================================================
 */

private fun compressJpeg(
    bitmap: Bitmap,
    quality: Int
): ByteArray? {

    return try {

        ByteArrayOutputStream()
            .use { outputStream ->

                val success =
                    bitmap.compress(
                        Bitmap.CompressFormat.JPEG,
                        quality,
                        outputStream
                    )

                if (!success) {

                    null

                } else {

                    outputStream
                        .toByteArray()
                }
            }

    } catch (
        _: Exception
    ) {

        null
    }
}