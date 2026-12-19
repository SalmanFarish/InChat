package com.example.inchat.ui.profile

import android.graphics.BitmapFactory
import android.os.Build
import android.util.Base64
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.example.inchat.ui.theme.InChatMotion
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import coil.compose.AsyncImage
import com.example.inchat.ui.theme.GoogleSansFlex

@Composable
fun InChatProfileAvatar(
    profilePhotoUrl: String,
    modifier: Modifier = Modifier,
    iconSize: Dp = 54.dp,
    contentDescription: String? = "Profile picture"
) {
    val isDataUri = profilePhotoUrl.startsWith("data:image/", ignoreCase = true)

    val profilePhoto by produceState<ImageBitmap?>(
        initialValue = if (isDataUri) ProfilePhotoCache.getFromMemory(profilePhotoUrl) else null,
        key1 = profilePhotoUrl,
    ) {
        value = if (isDataUri) {
            ProfilePhotoCache.getOrDecode(profilePhotoUrl)
        } else {
            null
        }
    }

    var imageLoadFailed by
    remember(
        profilePhotoUrl
    ) {
        mutableStateOf(false)
    }

    /*
     * No photo at all.
     */
    if (
        profilePhotoUrl.isBlank()
    ) {

        EmptyProfileAvatar(
            modifier =
                modifier,

            iconSize =
                iconSize,

            contentDescription =
                contentDescription
        )

        return
    }

    /*
     * New free-plan database photo.
     *
     * It is stored as:
     *
     * data:image/jpeg;base64,...
     */
    if (isDataUri) {
        val decoded = profilePhoto
        if (decoded != null) {
            Image(
                bitmap = decoded,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = modifier.clip(CircleShape)
            )
        } else {
            EmptyProfileAvatar(
                modifier = modifier,
                iconSize = iconSize,
                contentDescription = contentDescription
            )
        }
        return
    }

    /*
     * Older profiles may still contain a Firebase Storage URL.
     *
     * Keep supporting those URLs so existing users do not
     * suddenly lose their profile picture.
     */
    if (
        imageLoadFailed
    ) {

        EmptyProfileAvatar(
            modifier =
                modifier,

            iconSize =
                iconSize,

            contentDescription =
                contentDescription
        )

        return
    }

    AsyncImage(

        model =
            profilePhotoUrl,

        contentDescription =
            contentDescription,

        contentScale =
            ContentScale.Crop,

        modifier =
            modifier
                .clip(
                    CircleShape
                ),

        onError = {

            imageLoadFailed =
                true
        }
    )
}

/*
 * ============================================================
 * DATABASE PROFILE PHOTO DECODER
 * ============================================================
 *
 * Returns null when the supplied value is not a database
 * Base64 image. That allows the caller to fall back to the
 * older URL-based profile photo system.
 */
private fun decodeDatabaseProfilePhoto(
    value: String
): android.graphics.Bitmap? {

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

        val imageBytes =
            Base64.decode(
                base64Data,
                Base64.DEFAULT
            )

        BitmapFactory.decodeByteArray(
            imageBytes,
            0,
            imageBytes.size
        )

    } catch (
        _: Exception
    ) {

        null
    }
}

/*
 * ============================================================
 * EMPTY PROFILE AVATAR
 * ============================================================
 */

@Composable
private fun EmptyProfileAvatar(
    modifier: Modifier,
    iconSize: Dp,
    contentDescription: String?
) {

    Box(

        modifier =
            modifier
                .clip(
                    CircleShape
                )
                .background(
                    MaterialTheme
                        .colorScheme
                        .surfaceVariant
                ),

        contentAlignment =
            Alignment.Center
    ) {

        Icon(

            imageVector =
                Icons.Default.Person,

            contentDescription =
                contentDescription,

            modifier =
                Modifier.size(
                    iconSize
                ),

            tint =
                MaterialTheme
                    .colorScheme
                    .onSurfaceVariant
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ProfilePhotoViewerDialog(
    profilePhotoUrl: String,
    displayName: String = "",
    onEditPhoto: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    if (profilePhotoUrl.isBlank()) return

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        val dialogWindow = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                dialogWindow?.let { window ->
                    window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                    window.attributes = window.attributes.apply {
                        blurBehindRadius = 64
                    }
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.56f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                ),
            contentAlignment = Alignment.Center,
        ) {
            FilledTonalIconButton(
                onClick = onDismiss,
                shapes = IconButtonDefaults.shapes(),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(top = 12.dp, end = 16.dp)
                    .size(44.dp),
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = Color.White.copy(alpha = 0.16f),
                    contentColor = Color.White,
                ),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Close profile photo",
                    modifier = Modifier.size(20.dp),
                )
            }

            val viewerVisibility = remember(profilePhotoUrl) {
                MutableTransitionState(false).apply { targetState = true }
            }
            AnimatedVisibility(
                visibleState = viewerVisibility,
                enter = fadeIn(animationSpec = InChatMotion.effects(180)) +
                    scaleIn(
                        initialScale = 0.88f,
                        animationSpec = InChatMotion.mediaViewerSpring(),
                    ),
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier.padding(horizontal = 24.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .sizeIn(maxWidth = 300.dp, maxHeight = 300.dp)
                            .fillMaxWidth(0.76f)
                            .aspectRatio(1f)
                            .clip(CircleShape)
                            .border(
                                width = 2.dp,
                                color = Color.White.copy(alpha = 0.24f),
                                shape = CircleShape,
                            )
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = {},
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        InChatProfileAvatar(
                            profilePhotoUrl = profilePhotoUrl,
                            modifier = Modifier.fillMaxSize(),
                            iconSize = 96.dp,
                            contentDescription = displayName.ifBlank { "Profile picture" },
                        )
                    }

                    if (displayName.isNotBlank()) {
                        Spacer(Modifier.height(18.dp))
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = Color.Black.copy(alpha = 0.42f),
                            contentColor = Color.White,
                        ) {
                            Text(
                                text = displayName,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp),
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontFamily = GoogleSansFlex,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 14.sp,
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    if (onEditPhoto != null) {
                        Spacer(Modifier.height(12.dp))
                        FilledTonalButton(
                            onClick = onEditPhoto,
                            shapes = ButtonDefaults.shapes(),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = Color.White.copy(alpha = 0.16f),
                                contentColor = Color.White,
                            ),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PhotoCamera,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Change photo",
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontFamily = GoogleSansFlex,
                                    fontWeight = FontWeight.Medium,
                                ),
                            )
                        }
                    }
                }
            }
        }
    }
}