package com.example.inchat.ui.chat

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.launch
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.inchat.data.model.Presence
import com.example.inchat.ui.components.InChatExpressiveBackButton
import com.example.inchat.ui.profile.InChatProfileAvatar
import com.example.inchat.ui.theme.GoogleSansFlex
import com.example.inchat.ui.theme.InChatMotion

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class
)
@Composable
fun ChatTopBar(
    otherUserNickname: String,
    otherUserProfilePhoto: String,
    otherUserPresence: Presence,
    blockState: BlockState,
    onBackClick: () -> Unit,
    onChatInfoClick: () -> Unit,
    onAudioCallClick: (() -> Unit)? = null,
    onSearchClick: () -> Unit = {},
    onClearChatClick: () -> Unit = {},
    isMuted: Boolean = false,
    disappearingTimer: DisappearingTimer = DisappearingTimer.OFF,
    chatTheme: ChatTheme = ChatTheme.BITCHAT_GREEN,
) {

    var overflowExpanded by remember { mutableStateOf(false) }
    val middleBubbleInteraction = remember { MutableInteractionSource() }
    val middleBubblePressed by middleBubbleInteraction.collectIsPressedAsState()
    val middleBubbleScale = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()
    val fastSpatialSpec = InChatMotion.pressSpring<Float>()

    LaunchedEffect(middleBubblePressed) {
        if (middleBubblePressed) {
            middleBubbleScale.animateTo(0.94f, animationSpec = fastSpatialSpec)
        } else {
            middleBubbleScale.animateTo(1f, animationSpec = fastSpatialSpec)
        }
    }

    val chromeContainer = chatTheme.chromeContainerColor
    val chromeContent = chatTheme.chromeOnContainerColor
    val middleBubbleColor by animateColorAsState(
        targetValue = if (middleBubblePressed) {
            chatTheme.statusAccentColor.copy(alpha = 0.20f)
        } else {
            chromeContainer
        },
        animationSpec = InChatMotion.effectsSpring(),
        label = "chat_header_bubble_color",
    )

    TopAppBar(

        title = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    onClick = onChatInfoClick,
                    interactionSource = middleBubbleInteraction,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 42.dp)
                        .graphicsLayer {
                            scaleX = middleBubbleScale.value
                            scaleY = middleBubbleScale.value
                        },
                    shape = CircleShape,
                    color = middleBubbleColor,
                    border = null,
                    shadowElevation = 0.dp,
                ) {
                    Row(
                        modifier = Modifier.padding(
                            start = 3.dp,
                            top = 3.dp,
                            end = 16.dp,
                            bottom = 3.dp,
                        ),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (otherUserProfilePhoto.isNotBlank()) {
                            InChatProfileAvatar(
                                profilePhotoUrl = otherUserProfilePhoto,
                                modifier = Modifier
                                    .size(36.dp)
                                    .border(
                                        width = 1.dp,
                                        color = chatTheme.backgroundColor.copy(alpha = 0.75f),
                                        shape = CircleShape,
                                    ),
                                iconSize = 19.dp,
                                contentDescription = "Profile picture",
                            )
                        } else {
                            val initials = remember(otherUserNickname) {
                                otherUserNickname
                                    .trim()
                                    .split(TOP_BAR_WHITESPACE_REGEX)
                                    .filter { it.isNotBlank() }
                                    .take(2)
                                    .joinToString("") { it.first().uppercase() }
                            }
                            Surface(
                                shape = CircleShape,
                                color = chatTheme.statusAccentColor.copy(alpha = 0.16f),
                                contentColor = chatTheme.statusAccentColor,
                                border = BorderStroke(
                                    width = 1.dp,
                                    color = chatTheme.statusAccentColor.copy(alpha = 0.24f),
                                ),
                                modifier = Modifier.size(36.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    if (initials.isNotBlank()) {
                                        Text(
                                            text = initials,
                                            fontFamily = GoogleSansFlex,
                                            fontSize = 13.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Default.Person,
                                            contentDescription = "Profile picture",
                                            modifier = Modifier.size(19.dp),
                                        )
                                    }
                                }
                            }
                        }

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(start = 10.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Text(
                                    text = otherUserNickname,
                                    modifier = Modifier.weight(1f, fill = false),
                                    fontFamily = GoogleSansFlex,
                                    fontSize = 14.5.sp,
                                    lineHeight = 17.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = chromeContent,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (disappearingTimer != DisappearingTimer.OFF) {
                                    Icon(
                                        imageVector = Icons.Outlined.Timer,
                                        contentDescription = "Disappearing messages: ${disappearingTimer.label}",
                                        modifier = Modifier.size(14.dp),
                                        tint = chatTheme.statusAccentColor,
                                    )
                                }
                                if (isMuted) {
                                    Icon(
                                        imageVector = Icons.Outlined.NotificationsOff,
                                        contentDescription = "Muted",
                                        modifier = Modifier.size(14.dp),
                                        tint = chatTheme.secondaryTextColor,
                                    )
                                }
                            }

                            if (blockState == BlockState.NONE) {
                                PresenceStatus(
                                    presence = otherUserPresence,
                                    isTyping = false,
                                    secondaryColor = chatTheme.secondaryTextColor,
                                    accentColor = chatTheme.statusAccentColor,
                                )
                            }
                        }
                    }
                }
            }
        },

        navigationIcon = {
            InChatExpressiveBackButton(
                onClick = onBackClick,
                containerColor = chromeContainer,
                contentColor = chromeContent,
            )
        },

        actions = {
            Box(modifier = Modifier.padding(end = 8.dp)) {
                Surface(
                    shape = CircleShape,
                    color = chromeContainer,
                    tonalElevation = 0.dp,
                    shadowElevation = 0.dp,
                    modifier = Modifier.height(42.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (blockState == BlockState.NONE && onAudioCallClick != null) {
                            IconButton(
                                onClick = onAudioCallClick,
                                modifier = Modifier.size(42.dp),
                                shapes = IconButtonDefaults.shapes(),
                                colors = IconButtonDefaults.iconButtonColors(
                                    contentColor = chromeContent,
                                ),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Call,
                                    contentDescription = "Audio call",
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                        IconButton(
                            onClick = { overflowExpanded = true },
                            modifier = Modifier.size(42.dp),
                            shapes = IconButtonDefaults.shapes(),
                            colors = IconButtonDefaults.iconButtonColors(
                                contentColor = chromeContent,
                            ),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MoreVert,
                                contentDescription = "More chat options",
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
                ChatOverflowMenu(
                    expanded = overflowExpanded,
                    onDismissRequest = { overflowExpanded = false },
                    onSearchClick = onSearchClick,
                    onClearChatClick = onClearChatClick,
                )
            }
        },

        colors =
            TopAppBarDefaults
                .topAppBarColors(

                    containerColor = Color.Transparent,

                    scrolledContainerColor = Color.Transparent,

                    titleContentColor = chromeContent,

                    navigationIconContentColor = chromeContent
                )
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ChatSearchTopBar(
    query: String,
    onQueryChange: (String) -> Unit,
    matchCount: Int,
    currentMatchPosition: Int,
    onPreviousMatch: () -> Unit,
    onNextMatch: () -> Unit,
    onClose: () -> Unit,
    containerColor: Color = MaterialTheme.colorScheme.background,
    contentColor: Color = MaterialTheme.colorScheme.onBackground,
) {
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }

    TopAppBar(
        navigationIcon = {
            InChatExpressiveBackButton(
                onClick = onClose,
                contentDescription = "Close search",
            )
        },
        title = {
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(
                    fontFamily = GoogleSansFlex,
                    color = contentColor,
                ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester),
                decorationBox = { innerTextField ->
                    if (query.isEmpty()) {
                        Text(
                            text = "Search messages…",
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontFamily = GoogleSansFlex,
                            ),
                            color = contentColor.copy(alpha = 0.65f),
                        )
                    }
                    innerTextField()
                },
            )
        },
        actions = {
            if (query.isNotBlank()) {
                Text(
                    text = if (matchCount > 0) "$currentMatchPosition/$matchCount" else "0",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontFamily = GoogleSansFlex,
                    ),
                    color = contentColor.copy(alpha = 0.72f),
                    modifier = Modifier.padding(end = 4.dp),
                )
                IconButton(
                    onClick = onPreviousMatch,
                    enabled = matchCount > 0,
                    shapes = IconButtonDefaults.shapes(),
                ) {
                    Icon(
                        imageVector = Icons.Filled.KeyboardArrowUp,
                        contentDescription = "Older match",
                    )
                }
                IconButton(
                    onClick = onNextMatch,
                    enabled = matchCount > 0,
                    shapes = IconButtonDefaults.shapes(),
                ) {
                    Icon(
                        imageVector = Icons.Filled.KeyboardArrowDown,
                        contentDescription = "Newer match",
                    )
                }
                IconButton(
                    onClick = { onQueryChange("") },
                    shapes = IconButtonDefaults.shapes(),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Clear search",
                    )
                }
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = containerColor,
            scrolledContainerColor = containerColor,
            titleContentColor = contentColor,
            navigationIconContentColor = contentColor,
            actionIconContentColor = contentColor,
        ),
    )
}

@Composable
fun ChatOverflowMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    onSearchClick: () -> Unit,
    onClearChatClick: () -> Unit,
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        offset = DpOffset(x = 0.dp, y = 8.dp),
        modifier = Modifier.widthIn(min = 200.dp, max = 236.dp),
        shape = RoundedCornerShape(24.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = BorderStroke(
            width = 0.75.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
        ),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            ChatOverflowMenuCardItem(
                label = "Search",
                icon = Icons.Rounded.Search,
                destructive = false,
                onClick = {
                    onDismissRequest()
                    onSearchClick()
                },
            )
            ChatOverflowMenuCardItem(
                label = "Clear chat",
                icon = Icons.Rounded.DeleteSweep,
                destructive = true,
                onClick = {
                    onDismissRequest()
                    onClearChatClick()
                },
            )
        }
    }
}

@Composable
internal fun ChatOverflowMenuCardItem(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    destructive: Boolean = false,
    onClick: () -> Unit,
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
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = if (destructive) {
            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = foreground,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(11.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontFamily = GoogleSansFlex,
                    fontSize = 13.sp,
                ),
                fontWeight = FontWeight.Medium,
                color = if (destructive) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
            )
        }
    }
}

private val TOP_BAR_WHITESPACE_REGEX = Regex("\\s+")
