package com.example.inchat.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.inchat.ui.theme.InChatMotion

/**
 * InChat's compact action-card dialog.
 *
 * Destructive confirmations use the same red cancel and warning-action rows
 * as the contextual chat and message action cards.
 */
@Composable
fun InChatActionDialog(
    title: String,
    description: String? = null,
    confirmLabel: String,
    confirmIcon: ImageVector,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    titleIcon: ImageVector? = null,
    confirmEnabled: Boolean = true,
    dismissEnabled: Boolean = true,
    confirmDestructive: Boolean = true,
    showCancel: Boolean = true,
    cancelLabel: String = "Cancel",
    secondaryActionLabel: String? = null,
    secondaryActionIcon: ImageVector? = null,
    secondaryActionDestructive: Boolean = true,
    secondaryActionEnabled: Boolean = true,
    onSecondaryAction: (() -> Unit)? = null,
    isLoading: Boolean = false,
    content: @Composable ColumnScope.() -> Unit = {}
) {
    Dialog(
        onDismissRequest = {
            if (dismissEnabled) onDismiss()
        }
    ) {
        val visibilityState = remember {
            MutableTransitionState(false).apply { targetState = true }
        }
        AnimatedVisibility(
            visibleState = visibilityState,
            enter = fadeIn(animationSpec = InChatMotion.effects(160)) +
                scaleIn(
                    initialScale = 0.90f,
                    animationSpec = InChatMotion.dialogSpring()
                )
        ) {
            Surface(
                modifier = Modifier
                    .widthIn(min = 240.dp, max = 320.dp)
                    .animateContentSize(animationSpec = InChatMotion.sheetContentSpring()),
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
                tonalElevation = 0.dp,
                shadowElevation = 0.dp,
                border = BorderStroke(
                    width = 0.75.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
                )
            ) {
                Column(
                    modifier = Modifier.padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (titleIcon != null) {
                            Icon(
                                imageVector = titleIcon,
                                contentDescription = null,
                                modifier = Modifier.size(19.dp),
                                tint = if (confirmDestructive) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.primary
                                }
                            )
                            Spacer(Modifier.width(10.dp))
                        }
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp),
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    if (!description.isNullOrBlank()) {
                        Text(
                            text = description,
                            modifier = Modifier.padding(
                                start = 10.dp,
                                end = 10.dp,
                                bottom = 8.dp
                            ),
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = 12.sp,
                                lineHeight = 17.sp
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    content()

                    if (showCancel) {
                        ActionDialogRow(
                            icon = Icons.Rounded.Close,
                            title = cancelLabel,
                            destructive = true,
                            enabled = dismissEnabled,
                            onClick = onDismiss
                        )
                    }

                    if (
                        secondaryActionLabel != null &&
                        secondaryActionIcon != null &&
                        onSecondaryAction != null
                    ) {
                        ActionDialogRow(
                            icon = secondaryActionIcon,
                            title = secondaryActionLabel,
                            destructive = secondaryActionDestructive,
                            enabled = secondaryActionEnabled,
                            onClick = onSecondaryAction
                        )
                    }

                    ActionDialogRow(
                        icon = confirmIcon,
                        title = confirmLabel,
                        destructive = confirmDestructive,
                        enabled = confirmEnabled && !isLoading,
                        loading = isLoading,
                        onClick = onConfirm
                    )
                }
            }
        }
    }
}

@Composable
private fun ActionDialogRow(
    icon: ImageVector,
    title: String,
    destructive: Boolean,
    enabled: Boolean,
    loading: Boolean = false,
    onClick: () -> Unit
) {
    val foreground = if (destructive) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.primary
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .height(46.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = if (destructive) {
            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        }
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 13.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (loading) {
                InChatLoadingIndicator(
                    size = 18.dp,
                    color = foreground
                )
            } else {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = foreground
                )
            }
            Spacer(Modifier.width(11.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.sp),
                fontWeight = FontWeight.Medium,
                color = if (destructive) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurface
                }
            )
        }
    }
}
