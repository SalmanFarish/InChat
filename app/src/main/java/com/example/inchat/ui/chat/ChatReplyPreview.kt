package com.example.inchat.ui.chat

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Photo
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.inchat.data.media.EncryptedMediaCache
import com.example.inchat.data.media.toMediaEnvelope
import com.example.inchat.data.model.Attachment
import com.example.inchat.data.model.Message
import com.example.inchat.data.model.ReplyTo

@Composable
fun ReplyMessagePreview(
    reply: ReplyTo,
    isMe: Boolean,
    chatTheme: ChatTheme,
    currentUserId: String = "",
    isSelected: Boolean = false,
    repliedMessage: Message? = null,
    onClick: () -> Unit
) {

    val backgroundColor =
        if (isMe) {
            chatTheme.outgoingTextColor.copy(alpha = 0.10f)
        } else {
            chatTheme.incomingTextColor.copy(alpha = 0.06f)
        }

    val primaryTextColor =
        if (isMe) {
            chatTheme.outgoingTextColor
        } else {
            chatTheme.incomingTextColor
        }

    val secondaryTextColor =
        if (isMe) {
            chatTheme.outgoingTextColor.copy(alpha = 0.74f)
        } else {
            chatTheme.secondaryTextColor
        }

    val accentBarColor =
        if (isMe) {
            chatTheme.outgoingTextColor.copy(alpha = 0.65f)
        } else {
            chatTheme.statusAccentColor
        }

    val displaySender =
        if (currentUserId.isNotBlank() && reply.senderId == currentUserId) {
            "You"
        } else {
            reply.senderNickname.ifBlank { "Message" }
        }

    val formattedText = formatSharedLocationPreview(formatSharedProfilePreview(reply.text)).ifBlank { "Message" }
    val mediaKind = repliedMessage?.attachment?.type ?: when (formattedText) {
        "Photo", "View once photo" -> "photo"
        "Video", "View once video" -> "video"
        "Voice message" -> "audio"
        "Document" -> "file"
        else -> null
    }
    val mediaIcon = when (mediaKind) {
        "photo" -> Icons.Outlined.Photo
        "video" -> Icons.Outlined.Videocam
        "audio" -> Icons.Outlined.Mic
        "file" -> Icons.Outlined.Description
        else -> null
    }

    Row(
        modifier =
            Modifier
                .height(IntrinsicSize.Min)
                .clip(RoundedCornerShape(12.dp))
                .background(backgroundColor)
                .clickable(
                    interactionSource = null,
                    indication = LocalIndication.current,
                    onClick = onClick
                )
                .padding(horizontal = 9.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {

        Box(
            modifier =
                Modifier
                    .width(3.dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(2.dp))
                    .background(accentBarColor)
        )

        Spacer(modifier = Modifier.width(8.dp))

        Column(
            modifier = Modifier.widthIn(max = 204.dp)
        ) {

            Text(
                text = displaySender,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = primaryTextColor
            )

            Spacer(modifier = Modifier.height(2.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (mediaIcon != null) {
                    Icon(
                        imageVector = mediaIcon,
                        contentDescription = null,
                        tint = secondaryTextColor,
                        modifier = Modifier.size(13.dp),
                    )
                }
                Text(
                    text = formattedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall,
                    color = secondaryTextColor
                )
            }
        }

        ReplyMediaThumbnail(
            attachment = repliedMessage?.attachment,
            modifier = Modifier.padding(start = 8.dp),
        )
    }
}

@Composable
fun ReplyComposerPreview(
    message: Message,
    currentUserId: String = "",
    onCancel: () -> Unit
) {
    val isSelfReply =
        (currentUserId.isNotBlank() && message.senderId == currentUserId) ||
            message.senderNickname == "You"
    val replyLabel =
        if (isSelfReply) {
            "Replying to yourself"
        } else {
            "Replying to ${message.senderNickname}"
        }

    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {

        Row(
            modifier =
                Modifier
                    .weight(1f)
                    .height(IntrinsicSize.Min),
            verticalAlignment = Alignment.CenterVertically
        ) {

            Box(
                modifier =
                    Modifier
                        .width(3.dp)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(2.dp))
                        .background(MaterialTheme.colorScheme.primary)
            )

            Spacer(modifier = Modifier.width(10.dp))

            Column(
                modifier = Modifier.weight(1f)
            ) {

                Text(
                    text = replyLabel,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.primary
                )

                Spacer(modifier = Modifier.height(2.dp))

                val previewIcon = when (message.attachment?.type) {
                    "photo" -> Icons.Outlined.Photo
                    "video" -> Icons.Outlined.Videocam
                    "audio" -> Icons.Outlined.Mic
                    "file" -> Icons.Outlined.Description
                    else -> null
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (previewIcon != null) {
                        Icon(
                            imageVector = previewIcon,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                    Text(
                        text =
                            message.text
                                .let(::formatSharedProfilePreview)
                                .let(::formatSharedLocationPreview)
                                .ifBlank {
                                    val isViewOnce = message.attachment?.viewOnce == true
                                    when (message.attachment?.type) {
                                        "photo" -> if (isViewOnce) "View once photo" else "Photo"
                                        "video" -> if (isViewOnce) "View once video" else "Video"
                                        "audio" -> "Voice message"
                                        "file" -> message.attachment?.fileName?.ifBlank { "Document" } ?: "Document"
                                        else -> ""
                                    }
                                },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            ReplyMediaThumbnail(
                attachment = message.attachment,
                modifier = Modifier.padding(start = 8.dp),
            )
        }

        IconButton(onClick = onCancel) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = "Cancel reply"
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun EditComposerPreview(
    message: Message,
    onCancel: () -> Unit
) {

    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {

        Row(
            modifier =
                Modifier
                    .weight(1f)
                    .height(IntrinsicSize.Min),
            verticalAlignment = Alignment.CenterVertically
        ) {

            Box(
                modifier =
                    Modifier
                        .width(3.dp)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(2.dp))
                        .background(MaterialTheme.colorScheme.primary)
            )

            Spacer(modifier = Modifier.width(10.dp))

            Column(
                modifier = Modifier.weight(1f)
            ) {

                Text(
                    text = "Editing message",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.primary
                )

                Spacer(modifier = Modifier.height(2.dp))

                Text(
                    text = message.text,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        IconButton(
            onClick = onCancel,
            shapes = IconButtonDefaults.shapes(),
        ) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = "Cancel edit"
            )
        }
    }
}

@Composable
private fun ReplyMediaThumbnail(
    attachment: Attachment?,
    modifier: Modifier = Modifier,
) {
    if (attachment == null || attachment.viewOnce) return
    val envelope = remember(attachment) { attachment.toMediaEnvelope() } ?: return
    if (envelope.kind != "photo" && envelope.kind != "video") return

    val context = LocalContext.current
    val cachedFile = remember(envelope.mediaId) {
        EncryptedMediaCache.getCachedIfPresent(context.applicationContext, envelope)
    }
    val thumbBitmap = remember(envelope.thumbBase64) {
        if (envelope.thumbBase64.isBlank()) {
            null
        } else {
            runCatching {
                val raw = Base64.decode(envelope.thumbBase64, Base64.DEFAULT)
                BitmapFactory.decodeByteArray(raw, 0, raw.size)?.asImageBitmap()
            }.getOrNull()
        }
    }

    if (cachedFile == null && thumbBitmap == null) return

    Box(
        modifier = modifier
            .size(34.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xFF14181D)),
        contentAlignment = Alignment.Center,
    ) {
        if (cachedFile != null && envelope.kind == "photo") {
            AsyncImage(
                model = cachedFile,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else if (thumbBitmap != null) {
            Image(
                bitmap = thumbBitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (envelope.kind == "video") {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.25f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Videocam,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}