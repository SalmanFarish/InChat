package com.example.inchat.ui.chat

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.inchat.ui.components.M3ContentCopyIcon
import com.example.inchat.ui.theme.InChatMotion

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MessageSelectionTopBar(
    selectedCount: Int,
    canDeleteForEveryone: Boolean,
    canCopy: Boolean = true,
    canForward: Boolean = false,
    onClose: () -> Unit,
    onCopy: () -> Unit,
    onForward: () -> Unit = {},
    onDeleteForMe: () -> Unit,
    onDeleteForEveryone: () -> Unit,
    containerColor: Color = MaterialTheme.colorScheme.background,
    contentColor: Color = MaterialTheme.colorScheme.onBackground,
) {
    TopAppBar(
        navigationIcon = {
            IconButton(
                onClick = onClose,
                shapes = IconButtonDefaults.shapes(),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Exit message selection"
                )
            }
        },
        title = {
            AnimatedContent(
                targetState = selectedCount,
                transitionSpec = {
                    (
                        fadeIn(animationSpec = InChatMotion.effects(150)) +
                            slideInVertically(
                                animationSpec = InChatMotion.navigationSpring(),
                                initialOffsetY = { it / 4 }
                            )
                        ) togetherWith (
                        fadeOut(animationSpec = InChatMotion.effects(110)) +
                            slideOutVertically(
                                animationSpec = InChatMotion.navigationSpring(),
                                targetOffsetY = { -it / 4 }
                            )
                        )
                },
                label = "selectedMessageCount"
            ) { count ->
                Text(
                    text = "$count selected",
                    style = MaterialTheme.typography.titleMedium
                )
            }
        },
        actions = {
            if (canCopy) {
                IconButton(
                    onClick = onCopy,
                    shapes = IconButtonDefaults.shapes(),
                ) {
                    Icon(
                        imageVector = M3ContentCopyIcon,
                        contentDescription = "Copy selected messages"
                    )
                }
            }
            if (canForward) {
                IconButton(
                    onClick = onForward,
                    shapes = IconButtonDefaults.shapes(),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Redo,
                        contentDescription = "Forward selected messages"
                    )
                }
            }
            IconButton(
                onClick = onDeleteForMe,
                shapes = IconButtonDefaults.shapes(),
            ) {
                Icon(
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = "Delete selected messages for me"
                )
            }
            AnimatedVisibility(
                visible = canDeleteForEveryone,
                enter = fadeIn(animationSpec = InChatMotion.effects(150)) +
                    expandHorizontally(animationSpec = InChatMotion.contentSpring()),
                exit = fadeOut(animationSpec = InChatMotion.effects(110)) +
                    shrinkHorizontally(animationSpec = InChatMotion.contentSpring())
            ) {
                IconButton(
                    onClick = onDeleteForEveryone,
                    shapes = IconButtonDefaults.shapes(),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteForever,
                        contentDescription = "Delete selected messages for everyone"
                    )
                }
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = containerColor,
            scrolledContainerColor = containerColor,
            navigationIconContentColor = contentColor,
            titleContentColor = contentColor,
            actionIconContentColor = contentColor,
        )
    )
}
