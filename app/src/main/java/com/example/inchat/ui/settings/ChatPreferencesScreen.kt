package com.example.inchat.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.outlined.BrightnessAuto
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.EmojiEmotions
import androidx.compose.material.icons.outlined.KeyboardReturn
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.inchat.ui.chat.ChatPreferencesStore
import com.example.inchat.ui.chat.ChatTheme
import com.example.inchat.ui.chat.ChatThemePalette
import com.example.inchat.ui.chat.LinkPreviewStore
import com.example.inchat.ui.chat.chatWallpaperPattern
import com.example.inchat.ui.components.InChatExpressiveBackButton
import com.example.inchat.ui.theme.AppPalette
import com.example.inchat.ui.theme.ChatWallpaperPattern
import com.example.inchat.ui.theme.GoogleSansFlex
import com.example.inchat.ui.theme.InChatMotion
import com.example.inchat.ui.theme.ThemeMode
import com.example.inchat.ui.theme.ThemePreferences
import com.example.inchat.ui.theme.colorSchemeForPalette
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatPreferencesScreen(
    onBackClick: () -> Unit,
    onThemeClick: () -> Unit = {},
    onWallpaperClick: () -> Unit = {},
) {
    val context = LocalContext.current
    val themeMode by ThemePreferences.themeMode.collectAsState()
    val appPalette by ThemePreferences.appPalette.collectAsState()
    val wallpaperPattern by ThemePreferences.wallpaperPattern.collectAsState()
    val wallpaperOpacity by ThemePreferences.wallpaperOpacity.collectAsState()
    val chatFontSizeSp by ThemePreferences.chatFontSizeSp.collectAsState()

    val sendWithEnter by ChatPreferencesStore.sendWithEnter.collectAsState()
    val alwaysShowTimestamps by ChatPreferencesStore.alwaysShowTimestamps.collectAsState()
    val largeEmoji by ChatPreferencesStore.largeEmoji.collectAsState()
    val linkPreviewsEnabled by LinkPreviewStore.enabled.collectAsState()

    val isDarkPreview = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val activeScheme = remember(appPalette, isDarkPreview) {
        colorSchemeForPalette(appPalette, isDarkPreview)
    }
    val chatPreview = remember(appPalette, isDarkPreview, activeScheme) {
        ChatTheme.chatPaletteFor(appPalette, isDarkPreview) ?: ChatThemePalette(
            background = activeScheme.background,
            backgroundAccent = activeScheme.surfaceContainer,
            incomingBubble = activeScheme.surfaceContainerHigh,
            outgoingBubble = activeScheme.primaryContainer,
            incomingText = activeScheme.onSurface,
            outgoingText = activeScheme.onPrimaryContainer,
            secondaryText = activeScheme.onSurfaceVariant,
            chromeContainer = activeScheme.surfaceContainerHigh,
            chromeOnContainer = activeScheme.onSurface,
            statusAccent = activeScheme.primary,
            onStatusAccent = activeScheme.onPrimary,
        )
    }

    val paletteRows = remember { AppPalette.entries.chunked(4) }
    val topShape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 6.dp, bottomEnd = 6.dp)
    val midShape = RoundedCornerShape(6.dp)
    val bottomShape = RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp, bottomStart = 20.dp, bottomEnd = 20.dp)

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Chat preferences",
                        fontFamily = GoogleSansFlex,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                },
                navigationIcon = {
                    InChatExpressiveBackButton(onClick = onBackClick)
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground,
                    navigationIconContentColor = MaterialTheme.colorScheme.onBackground,
                ),
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            // Pinned live preview so every theme, wallpaper, opacity & text-size tweak updates in place
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 10.dp),
            ) {
                ChatPreferencesLivePreview(
                    chatPreview = chatPreview,
                    outlineColor = activeScheme.outlineVariant,
                    wallpaperPattern = wallpaperPattern,
                    wallpaperOpacity = wallpaperOpacity,
                    isDarkPreview = isDarkPreview,
                    chatFontSizeSp = chatFontSizeSp,
                    alwaysShowTimestamps = alwaysShowTimestamps,
                    largeEmoji = largeEmoji,
                )
            }

            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    top = 4.dp,
                    end = 16.dp,
                    bottom = 28.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                // Appearance: Mode + 8-palette grid directly inline
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Appearance",
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontFamily = GoogleSansFlex,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = "${themeMode.label} · ${appPalette.label}",
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = GoogleSansFlex,
                                    fontSize = 12.sp,
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        // Mode switcher: System | Light | Dark
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            ThemeMode.entries.forEach { mode ->
                                val selected = themeMode == mode
                                val cornerRadius by animateDpAsState(
                                    targetValue = if (selected) 24.dp else 12.dp,
                                    animationSpec = InChatMotion.pressSpring(),
                                    label = "chat_pref_mode_corner",
                                )
                                val modeIcon = when (mode) {
                                    ThemeMode.SYSTEM -> Icons.Outlined.BrightnessAuto
                                    ThemeMode.LIGHT -> Icons.Outlined.LightMode
                                    ThemeMode.DARK -> Icons.Outlined.DarkMode
                                }
                                val bgColor by animateColorAsState(
                                    targetValue = if (selected) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainerHigh
                                    },
                                    animationSpec = InChatMotion.effects(140),
                                    label = "chat_pref_mode_bg",
                                )
                                val fgColor by animateColorAsState(
                                    targetValue = if (selected) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    animationSpec = InChatMotion.effects(140),
                                    label = "chat_pref_mode_fg",
                                )
                                Surface(
                                    onClick = { ThemePreferences.setThemeMode(context, mode) },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(cornerRadius),
                                    color = bgColor,
                                    border = BorderStroke(
                                        1.dp,
                                        if (selected) {
                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                                        } else {
                                            MaterialTheme.colorScheme.outlineVariant
                                        },
                                    ),
                                    shadowElevation = 0.dp,
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 10.dp, horizontal = 8.dp),
                                        horizontalArrangement = Arrangement.Center,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(
                                            imageVector = modeIcon,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                            tint = fgColor,
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = mode.label,
                                            style = MaterialTheme.typography.labelMedium.copy(
                                                fontFamily = GoogleSansFlex,
                                                fontSize = 13.sp,
                                            ),
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                            color = fgColor,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        }

                        // 4×2 inline color palette grid
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            paletteRows.forEach { rowPalettes ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    rowPalettes.forEach { palette ->
                                        InlinePaletteSwatch(
                                            palette = palette,
                                            isDarkPreview = isDarkPreview,
                                            selected = appPalette == palette,
                                            onClick = { ThemePreferences.setAppPalette(context, palette) },
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                    repeat(4 - rowPalettes.size) {
                                        Spacer(modifier = Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }
                }

                // Wallpaper: horizontal strip + 0%–100% visibility slider directly inline
                item {
                    val defaultOpacity = ThemePreferences.DEFAULT_WALLPAPER_OPACITY
                    val percent = (wallpaperOpacity.coerceIn(0f, 1f) * 100f).roundToInt()
                    val defaultPercent = (defaultOpacity * 100f).roundToInt()
                    val isOpacityModified = percent != defaultPercent

                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Wallpaper",
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontFamily = GoogleSansFlex,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = "${wallpaperPattern.label} · ${if (percent == 0) "Off" else "$percent%"}",
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = GoogleSansFlex,
                                    fontSize = 12.sp,
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            items(ChatWallpaperPattern.entries) { pattern ->
                                InlineWallpaperCard(
                                    pattern = pattern,
                                    chatPreview = chatPreview,
                                    outlineColor = activeScheme.outlineVariant,
                                    opacity = wallpaperOpacity,
                                    isDarkPreview = isDarkPreview,
                                    selected = wallpaperPattern == pattern,
                                    onClick = { ThemePreferences.setWallpaperPattern(context, pattern) },
                                )
                            }
                        }

                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
                            shadowElevation = 0.dp,
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "Visibility",
                                        style = MaterialTheme.typography.titleSmall.copy(
                                            fontFamily = GoogleSansFlex,
                                            fontSize = 13.5.sp,
                                        ),
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        if (isOpacityModified) {
                                            TextButton(
                                                onClick = { ThemePreferences.setWallpaperOpacity(context, defaultOpacity) },
                                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                                modifier = Modifier.height(26.dp),
                                            ) {
                                                Text(
                                                    text = "Reset",
                                                    style = MaterialTheme.typography.labelSmall.copy(
                                                        fontFamily = GoogleSansFlex,
                                                        fontSize = 11.5.sp,
                                                        fontWeight = FontWeight.Medium,
                                                    ),
                                                )
                                            }
                                        }
                                        Surface(
                                            shape = CircleShape,
                                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.75f),
                                            shadowElevation = 0.dp,
                                        ) {
                                            Text(
                                                text = if (percent == 0) "Off" else "$percent%",
                                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontFamily = GoogleSansFlex,
                                                    fontSize = 11.5.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                ),
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            )
                                        }
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Text(
                                        text = "0",
                                        fontFamily = GoogleSansFlex,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Slider(
                                        value = wallpaperOpacity.coerceIn(0f, 1f),
                                        onValueChange = { raw ->
                                            val snapped = ((raw.coerceIn(0f, 1f) * 20f).roundToInt()) / 20f
                                            ThemePreferences.setWallpaperOpacity(context, snapped)
                                        },
                                        valueRange = 0f..1f,
                                        steps = 19,
                                        modifier = Modifier.weight(1f),
                                        colors = SliderDefaults.colors(
                                            thumbColor = MaterialTheme.colorScheme.primary,
                                            activeTrackColor = MaterialTheme.colorScheme.primary,
                                            inactiveTrackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                                        ),
                                    )
                                    Text(
                                        text = "100",
                                        fontFamily = GoogleSansFlex,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }

                // Message text size slider
                item {
                    val currentSp = chatFontSizeSp.roundToInt()
                    val minSp = ThemePreferences.MIN_CHAT_FONT_SIZE_SP
                    val maxSp = ThemePreferences.MAX_CHAT_FONT_SIZE_SP
                    val defaultSp = ThemePreferences.DEFAULT_CHAT_FONT_SIZE_SP
                    val isModified = currentSp != defaultSp.roundToInt()

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        ChatPrefSectionHeader("Text size")

                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
                            shadowElevation = 0.dp,
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    ChatPrefIconTile(Icons.Outlined.TextFields)
                                    Spacer(Modifier.width(12.dp))
                                    Text(
                                        text = "Message text size",
                                        modifier = Modifier.weight(1f),
                                        style = MaterialTheme.typography.titleSmall.copy(
                                            fontFamily = GoogleSansFlex,
                                            fontSize = 14.sp,
                                        ),
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    if (isModified) {
                                        TextButton(
                                            onClick = { ThemePreferences.setChatFontSizeSp(context, defaultSp) },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                            modifier = Modifier.height(26.dp),
                                        ) {
                                            Text(
                                                text = "Reset",
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontFamily = GoogleSansFlex,
                                                    fontSize = 11.5.sp,
                                                    fontWeight = FontWeight.Medium,
                                                ),
                                            )
                                        }
                                        Spacer(Modifier.width(4.dp))
                                    }
                                    Surface(
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.75f),
                                        shadowElevation = 0.dp,
                                    ) {
                                        Text(
                                            text = "$currentSp sp",
                                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontFamily = GoogleSansFlex,
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                            ),
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        )
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    val canDecrease = chatFontSizeSp > minSp
                                    val canIncrease = chatFontSizeSp < maxSp
                                    Surface(
                                        onClick = { ThemePreferences.setChatFontSizeSp(context, chatFontSizeSp - 1f) },
                                        enabled = canDecrease,
                                        modifier = Modifier.size(32.dp),
                                        shape = CircleShape,
                                        color = if (canDecrease) {
                                            MaterialTheme.colorScheme.surfaceContainerHighest
                                        } else {
                                            Color.Transparent
                                        },
                                        shadowElevation = 0.dp,
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(
                                                text = "A−",
                                                fontFamily = GoogleSansFlex,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurface.copy(
                                                    alpha = if (canDecrease) 0.9f else 0.35f,
                                                ),
                                            )
                                        }
                                    }

                                    Slider(
                                        value = chatFontSizeSp,
                                        onValueChange = { ThemePreferences.setChatFontSizeSp(context, it) },
                                        valueRange = minSp..maxSp,
                                        steps = (maxSp - minSp).roundToInt() - 1,
                                        modifier = Modifier.weight(1f),
                                        colors = SliderDefaults.colors(
                                            thumbColor = MaterialTheme.colorScheme.primary,
                                            activeTrackColor = MaterialTheme.colorScheme.primary,
                                            inactiveTrackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                                        ),
                                    )

                                    Surface(
                                        onClick = { ThemePreferences.setChatFontSizeSp(context, chatFontSizeSp + 1f) },
                                        enabled = canIncrease,
                                        modifier = Modifier.size(32.dp),
                                        shape = CircleShape,
                                        color = if (canIncrease) {
                                            MaterialTheme.colorScheme.surfaceContainerHighest
                                        } else {
                                            Color.Transparent
                                        },
                                        shadowElevation = 0.dp,
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(
                                                text = "A+",
                                                fontFamily = GoogleSansFlex,
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurface.copy(
                                                    alpha = if (canIncrease) 0.9f else 0.35f,
                                                ),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Messaging behavior section
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        ChatPrefSectionHeader("Messaging")

                        ChatPrefSwitchRow(
                            icon = Icons.Outlined.KeyboardReturn,
                            title = "Send with Enter",
                            subtitle = "Press Enter on the keyboard to send instead of adding a new line.",
                            checked = sendWithEnter,
                            shape = topShape,
                            onCheckedChange = { ChatPreferencesStore.setSendWithEnter(context, it) },
                        )

                        ChatPrefSwitchRow(
                            icon = Icons.Outlined.Schedule,
                            title = "Always show timestamps",
                            subtitle = "Keep message times visible without tapping each bubble.",
                            checked = alwaysShowTimestamps,
                            shape = midShape,
                            onCheckedChange = { ChatPreferencesStore.setAlwaysShowTimestamps(context, it) },
                        )

                        ChatPrefSwitchRow(
                            icon = Icons.Outlined.EmojiEmotions,
                            title = "Large single emoji",
                            subtitle = "Display messages containing only emoji larger.",
                            checked = largeEmoji,
                            shape = midShape,
                            onCheckedChange = { ChatPreferencesStore.setLargeEmoji(context, it) },
                        )

                        ChatPrefSwitchRow(
                            icon = Icons.Outlined.Link,
                            title = "Link previews",
                            subtitle = "Fetch titles for HTTPS links. Off by default for privacy.",
                            checked = linkPreviewsEnabled,
                            shape = bottomShape,
                            onCheckedChange = { LinkPreviewStore.setEnabled(context, it) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatPreferencesLivePreview(
    chatPreview: ChatThemePalette,
    outlineColor: Color,
    wallpaperPattern: ChatWallpaperPattern,
    wallpaperOpacity: Float,
    isDarkPreview: Boolean,
    chatFontSizeSp: Float,
    alwaysShowTimestamps: Boolean,
    largeEmoji: Boolean,
) {
    val animSpec = InChatMotion.effects<Color>(durationMillis = 160)
    val incomingBg by animateColorAsState(chatPreview.incomingBubble, animSpec, label = "cp_in_bg")
    val incomingFg by animateColorAsState(chatPreview.incomingText, animSpec, label = "cp_in_fg")
    val outgoingBg by animateColorAsState(chatPreview.outgoingBubble, animSpec, label = "cp_out_bg")
    val outgoingFg by animateColorAsState(chatPreview.outgoingText, animSpec, label = "cp_out_fg")
    val secondaryFg by animateColorAsState(chatPreview.secondaryText, animSpec, label = "cp_sec_fg")
    val accentFg by animateColorAsState(chatPreview.statusAccent, animSpec, label = "cp_accent")
    val borderCol by animateColorAsState(outlineColor, animSpec, label = "cp_border")

    val bubbleTextSp = (chatFontSizeSp * 0.88f).sp
    val bubbleLineHeightSp = (chatFontSizeSp * 0.88f * 1.28f).sp

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = chatPreview.background,
        border = BorderStroke(1.dp, borderCol),
        shadowElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .height(166.dp)
                .clipToBounds()
                .chatWallpaperPattern(
                    pattern = wallpaperPattern,
                    isDark = isDarkPreview,
                    opacity = wallpaperOpacity,
                )
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
        ) {
            Column(
                modifier = Modifier.align(Alignment.Start),
                horizontalAlignment = Alignment.Start,
            ) {
                Surface(
                    modifier = Modifier.widthIn(max = 250.dp),
                    shape = RoundedCornerShape(20.dp),
                    color = incomingBg,
                    shadowElevation = 0.dp,
                ) {
                    Text(
                        text = "How does this chat look?",
                        modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp),
                        fontFamily = GoogleSansFlex,
                        fontSize = bubbleTextSp,
                        lineHeight = bubbleLineHeightSp,
                        color = incomingFg,
                    )
                }
                AnimatedVisibility(
                    visible = alwaysShowTimestamps,
                    enter = fadeIn(InChatMotion.effects(140)) + expandVertically(),
                    exit = fadeOut(InChatMotion.effects(100)) + shrinkVertically(),
                ) {
                    Text(
                        text = "10:24 AM",
                        modifier = Modifier.padding(start = 6.dp, top = 2.dp),
                        fontFamily = GoogleSansFlex,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                        color = secondaryFg.copy(alpha = 0.82f),
                    )
                }
            }

            Column(
                modifier = Modifier.align(Alignment.End),
                horizontalAlignment = Alignment.End,
            ) {
                Surface(
                    modifier = Modifier.widthIn(max = 250.dp),
                    shape = RoundedCornerShape(20.dp),
                    color = outgoingBg,
                    shadowElevation = 0.dp,
                ) {
                    Text(
                        text = if (largeEmoji) "Clean & cozy!" else "Clean & cozy! ✨",
                        modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp),
                        fontFamily = GoogleSansFlex,
                        fontSize = bubbleTextSp,
                        lineHeight = bubbleLineHeightSp,
                        color = outgoingFg,
                    )
                }
                AnimatedVisibility(
                    visible = alwaysShowTimestamps,
                    enter = fadeIn(InChatMotion.effects(140)) + expandVertically(),
                    exit = fadeOut(InChatMotion.effects(100)) + shrinkVertically(),
                ) {
                    Row(
                        modifier = Modifier.padding(end = 6.dp, top = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(
                            text = "10:25 AM",
                            fontFamily = GoogleSansFlex,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                            color = secondaryFg.copy(alpha = 0.82f),
                        )
                        Icon(
                            imageVector = Icons.Filled.DoneAll,
                            contentDescription = null,
                            modifier = Modifier.size(12.dp),
                            tint = accentFg,
                        )
                    }
                }
            }

            if (largeEmoji) {
                Text(
                    text = "✨",
                    modifier = Modifier
                        .align(Alignment.End)
                        .padding(end = 4.dp),
                    fontSize = 26.sp,
                )
            }
        }
    }
}

@Composable
private fun InlinePaletteSwatch(
    palette: AppPalette,
    isDarkPreview: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = remember(palette, isDarkPreview) {
        colorSchemeForPalette(palette, isDarkPreview)
    }
    val chatPreview = remember(palette, isDarkPreview, scheme) {
        ChatTheme.chatPaletteFor(palette, isDarkPreview) ?: ChatThemePalette(
            background = scheme.background,
            backgroundAccent = scheme.surfaceContainer,
            incomingBubble = scheme.surfaceContainerHigh,
            outgoingBubble = scheme.primaryContainer,
            incomingText = scheme.onSurface,
            outgoingText = scheme.onPrimaryContainer,
            secondaryText = scheme.onSurfaceVariant,
            chromeContainer = scheme.surfaceContainerHigh,
            chromeOnContainer = scheme.onSurface,
            statusAccent = scheme.primary,
            onStatusAccent = scheme.onPrimary,
        )
    }
    val cardRadius by animateDpAsState(
        targetValue = if (selected) 20.dp else 14.dp,
        animationSpec = InChatMotion.pressSpring(),
        label = "inline_palette_radius",
    )
    val bgColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        animationSpec = InChatMotion.effects(140),
        label = "inline_palette_bg",
    )

    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(cardRadius),
        color = bgColor,
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outlineVariant
            },
        ),
        shadowElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Box(
                modifier = Modifier.size(38.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .border(1.dp, scheme.outlineVariant, CircleShape),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .background(chatPreview.outgoingBubble),
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .background(scheme.primary),
                    )
                }

                if (selected) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary,
                        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.surface),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = "Selected",
                            modifier = Modifier
                                .padding(3.dp)
                                .size(12.dp),
                            tint = MaterialTheme.colorScheme.onPrimary,
                        )
                    }
                }
            }

            Text(
                text = palette.label,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontFamily = GoogleSansFlex,
                    fontSize = 11.sp,
                    letterSpacing = (-0.15).sp,
                ),
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun InlineWallpaperCard(
    pattern: ChatWallpaperPattern,
    chatPreview: ChatThemePalette,
    outlineColor: Color,
    opacity: Float,
    isDarkPreview: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val cardRadius by animateDpAsState(
        targetValue = if (selected) 18.dp else 14.dp,
        animationSpec = InChatMotion.pressSpring(),
        label = "inline_wp_radius",
    )
    val bgColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        animationSpec = InChatMotion.effects(140),
        label = "inline_wp_bg",
    )

    Surface(
        onClick = onClick,
        modifier = Modifier.width(114.dp),
        shape = RoundedCornerShape(cardRadius),
        color = bgColor,
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outlineVariant
            },
        ),
        shadowElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier.padding(7.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(68.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .chatWallpaperPattern(
                        pattern = pattern,
                        isDark = isDarkPreview,
                        opacity = opacity,
                        alphaBoost = 1.25f,
                    )
                    .border(
                        width = 1.dp,
                        color = outlineColor.copy(alpha = 0.5f),
                        shape = RoundedCornerShape(10.dp),
                    ),
            ) {
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 5.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth(0.58f)
                            .height(9.dp),
                        shape = RoundedCornerShape(5.dp),
                        color = chatPreview.incomingBubble.copy(alpha = 0.94f),
                        shadowElevation = 0.dp,
                    ) {}
                    Surface(
                        modifier = Modifier
                            .align(Alignment.End)
                            .fillMaxWidth(0.50f)
                            .height(9.dp),
                        shape = RoundedCornerShape(5.dp),
                        color = chatPreview.outgoingBubble.copy(alpha = 0.94f),
                        shadowElevation = 0.dp,
                    ) {}
                }

                if (selected) {
                    Surface(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(5.dp),
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary,
                        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.surface),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = "Selected",
                            modifier = Modifier
                                .padding(2.5.dp)
                                .size(11.dp),
                            tint = MaterialTheme.colorScheme.onPrimary,
                        )
                    }
                }
            }

            Text(
                text = pattern.label,
                modifier = Modifier.padding(horizontal = 2.dp),
                style = MaterialTheme.typography.labelMedium.copy(
                    fontFamily = GoogleSansFlex,
                    fontSize = 11.5.sp,
                    letterSpacing = (-0.15).sp,
                ),
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ChatPrefSectionHeader(title: String) {
    Text(
        text = title,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, bottom = 4.dp),
        style = MaterialTheme.typography.labelLarge.copy(
            fontFamily = GoogleSansFlex,
            fontWeight = FontWeight.SemiBold,
        ),
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
private fun ChatPrefIconTile(icon: ImageVector) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(19.dp),
            tint = MaterialTheme.colorScheme.onPrimaryContainer,
        )
    }
}

@Composable
private fun ChatPrefSwitchRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    shape: RoundedCornerShape,
    onCheckedChange: (Boolean) -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable { onCheckedChange(!checked) },
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ChatPrefIconTile(icon)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontFamily = GoogleSansFlex,
                        fontSize = 14.sp,
                    ),
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = GoogleSansFlex,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(12.dp))
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
            )
        }
    }
}
