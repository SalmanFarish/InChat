package com.example.inchat.ui.settings

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BrightnessAuto
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Wallpaper
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import com.example.inchat.ui.chat.ChatTheme
import com.example.inchat.ui.chat.ChatThemePalette
import com.example.inchat.ui.chat.chatWallpaperPattern
import com.example.inchat.ui.components.InChatExpressiveBackButton
import com.example.inchat.ui.theme.AppPalette
import com.example.inchat.ui.theme.ChatWallpaperPattern
import com.example.inchat.ui.theme.GoogleSansFlex
import com.example.inchat.ui.theme.InChatMotion
import com.example.inchat.ui.theme.ThemeMode
import com.example.inchat.ui.theme.ThemePreferences
import com.example.inchat.ui.theme.colorSchemeForPalette

private enum class AppearanceTab(val label: String) {
    COLORS("Colors"),
    WALLPAPER("Wallpaper"),
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ColorPaletteScreen(
    onBackClick: () -> Unit,
    openWallpaperTab: Boolean = false,
) {
    val context = LocalContext.current
    val themeMode by ThemePreferences.themeMode.collectAsState()
    val appPalette by ThemePreferences.appPalette.collectAsState()
    val wallpaperPattern by ThemePreferences.wallpaperPattern.collectAsState()
    val wallpaperOpacity by ThemePreferences.wallpaperOpacity.collectAsState()
    val chatFontSizeSp by ThemePreferences.chatFontSizeSp.collectAsState()
    val isDarkPreview = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    var activeTab by rememberSaveable {
        mutableStateOf(if (openWallpaperTab) AppearanceTab.WALLPAPER else AppearanceTab.COLORS)
    }
    val paletteRows = remember { AppPalette.entries.chunked(4) }
    val illustratedWallpaperRows = remember {
        ChatWallpaperPattern.entries.filter { it != ChatWallpaperPattern.MINIMAL }.chunked(2)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Appearance",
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
            // Pinned live preview stays visible while switching Colors, Mode, Wallpaper & Intensity
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 12.dp),
            ) {
                LiveChatPreviewCard(
                    palette = appPalette,
                    isDarkPreview = isDarkPreview,
                    wallpaperPattern = wallpaperPattern,
                    wallpaperOpacity = wallpaperOpacity,
                    chatFontSizeSp = chatFontSizeSp,
                )
            }

            // Segmented tab switcher: Colors | Wallpaper
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AppearanceTab.entries.forEach { tab ->
                    val selected = activeTab == tab
                    val cornerRadius by animateDpAsState(
                        targetValue = if (selected) 24.dp else 14.dp,
                        animationSpec = InChatMotion.pressSpring(),
                        label = "appearance_tab_corner",
                    )
                    val tabBg by animateColorAsState(
                        targetValue = if (selected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        animationSpec = InChatMotion.effects(durationMillis = 160),
                        label = "appearance_tab_bg",
                    )
                    val tabFg by animateColorAsState(
                        targetValue = if (selected) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        animationSpec = InChatMotion.effects(durationMillis = 160),
                        label = "appearance_tab_fg",
                    )
                    val icon = when (tab) {
                        AppearanceTab.COLORS -> Icons.Outlined.Palette
                        AppearanceTab.WALLPAPER -> Icons.Outlined.Wallpaper
                    }

                    Surface(
                        onClick = { activeTab = tab },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(cornerRadius),
                        color = tabBg,
                        border = BorderStroke(
                            width = 1.dp,
                            color = if (selected) {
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
                                .padding(vertical = 11.dp, horizontal = 12.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                modifier = Modifier.size(17.dp),
                                tint = tabFg,
                            )
                            Spacer(Modifier.width(7.dp))
                            Text(
                                text = tab.label,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontFamily = GoogleSansFlex,
                                    fontSize = 13.5.sp,
                                ),
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                color = tabFg,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            AnimatedContent(
                targetState = activeTab,
                transitionSpec = {
                    fadeIn(InChatMotion.effects(durationMillis = 160)) togetherWith
                        fadeOut(InChatMotion.effects(durationMillis = 120))
                },
                modifier = Modifier.weight(1f),
                label = "appearance_tab_content",
            ) { tab ->
                when (tab) {
                    AppearanceTab.COLORS -> {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(
                                start = 16.dp,
                                top = 2.dp,
                                end = 16.dp,
                                bottom = 24.dp,
                            ),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            item {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = "Mode",
                                        modifier = Modifier.padding(start = 4.dp),
                                        style = MaterialTheme.typography.labelLarge.copy(
                                            fontFamily = GoogleSansFlex,
                                            fontWeight = FontWeight.SemiBold,
                                        ),
                                        color = MaterialTheme.colorScheme.primary,
                                    )

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        ThemeMode.entries.forEach { mode ->
                                            val selected = themeMode == mode
                                            val cornerRadius by animateDpAsState(
                                                targetValue = if (selected) 24.dp else 12.dp,
                                                animationSpec = InChatMotion.pressSpring(),
                                                label = "palette_screen_theme_corner",
                                            )
                                            val modeIcon = when (mode) {
                                                ThemeMode.SYSTEM -> Icons.Outlined.BrightnessAuto
                                                ThemeMode.LIGHT -> Icons.Outlined.LightMode
                                                ThemeMode.DARK -> Icons.Outlined.DarkMode
                                            }
                                            Surface(
                                                onClick = { ThemePreferences.setThemeMode(context, mode) },
                                                modifier = Modifier.weight(1f),
                                                shape = RoundedCornerShape(cornerRadius),
                                                color = if (selected) {
                                                    MaterialTheme.colorScheme.primaryContainer
                                                } else {
                                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                                },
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
                                                        tint = if (selected) {
                                                            MaterialTheme.colorScheme.onPrimaryContainer
                                                        } else {
                                                            MaterialTheme.colorScheme.onSurfaceVariant
                                                        },
                                                    )
                                                    Spacer(Modifier.width(6.dp))
                                                    Text(
                                                        text = mode.label,
                                                        style = MaterialTheme.typography.labelMedium.copy(
                                                            fontFamily = GoogleSansFlex,
                                                            fontSize = 13.sp,
                                                        ),
                                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                                        color = if (selected) {
                                                            MaterialTheme.colorScheme.onPrimaryContainer
                                                        } else {
                                                            MaterialTheme.colorScheme.onSurfaceVariant
                                                        },
                                                        maxLines = 1,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            item {
                                MessageFontSizeCard(
                                    fontSizeSp = chatFontSizeSp,
                                    onFontSizeChange = { newSize ->
                                        ThemePreferences.setChatFontSizeSp(context, newSize)
                                    },
                                )
                            }

                            item {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 4.dp, end = 4.dp, top = 2.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "Color palette",
                                        style = MaterialTheme.typography.labelLarge.copy(
                                            fontFamily = GoogleSansFlex,
                                            fontWeight = FontWeight.SemiBold,
                                        ),
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                    Text(
                                        text = "${appPalette.label} · ${paletteSubtitle(appPalette)}",
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontFamily = GoogleSansFlex,
                                            fontSize = 12.sp,
                                        ),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }

                            items(paletteRows) { rowPalettes ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    rowPalettes.forEach { palette ->
                                        PaletteSwatchTile(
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

                    AppearanceTab.WALLPAPER -> {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(
                                start = 16.dp,
                                top = 2.dp,
                                end = 16.dp,
                                bottom = 24.dp,
                            ),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            item {
                                WallpaperVisibilityCard(
                                    opacity = wallpaperOpacity,
                                    onOpacityChange = { newOpacity ->
                                        ThemePreferences.setWallpaperOpacity(context, newOpacity)
                                    },
                                )
                            }

                            item {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 4.dp, end = 4.dp, top = 2.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "Pattern style",
                                        style = MaterialTheme.typography.labelLarge.copy(
                                            fontFamily = GoogleSansFlex,
                                            fontWeight = FontWeight.SemiBold,
                                        ),
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                    Text(
                                        text = wallpaperPattern.label,
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontFamily = GoogleSansFlex,
                                            fontSize = 12.sp,
                                        ),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }

                            items(illustratedWallpaperRows) { rowPatterns ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    rowPatterns.forEach { pattern ->
                                        WallpaperPatternTile(
                                            pattern = pattern,
                                            palette = appPalette,
                                            opacity = wallpaperOpacity,
                                            isDarkPreview = isDarkPreview,
                                            selected = wallpaperPattern == pattern,
                                            onClick = { ThemePreferences.setWallpaperPattern(context, pattern) },
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                    repeat(2 - rowPatterns.size) {
                                        Spacer(modifier = Modifier.weight(1f))
                                    }
                                }
                            }

                            item {
                                WallpaperPatternTile(
                                    pattern = ChatWallpaperPattern.MINIMAL,
                                    palette = appPalette,
                                    opacity = wallpaperOpacity,
                                    isDarkPreview = isDarkPreview,
                                    selected = wallpaperPattern == ChatWallpaperPattern.MINIMAL,
                                    onClick = {
                                        ThemePreferences.setWallpaperPattern(
                                            context,
                                            ChatWallpaperPattern.MINIMAL,
                                        )
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WallpaperVisibilityCard(
    opacity: Float,
    onOpacityChange: (Float) -> Unit,
) {
    val defaultOpacity = ThemePreferences.DEFAULT_WALLPAPER_OPACITY
    val percent = (opacity.coerceIn(0f, 1f) * 100f).roundToInt()
    val defaultPercent = (defaultOpacity * 100f).roundToInt()
    val isModified = percent != defaultPercent

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Wallpaper visibility",
                style = MaterialTheme.typography.labelLarge.copy(
                    fontFamily = GoogleSansFlex,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = MaterialTheme.colorScheme.primary,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (isModified) {
                    TextButton(
                        onClick = { onOpacityChange(defaultOpacity) },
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
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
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

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            shadowElevation = 0.dp,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp),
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
                    value = opacity.coerceIn(0f, 1f),
                    onValueChange = { raw ->
                        val snapped = ((raw.coerceIn(0f, 1f) * 20f).roundToInt()) / 20f
                        onOpacityChange(snapped)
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

@Composable
private fun MessageFontSizeCard(
    fontSizeSp: Float,
    onFontSizeChange: (Float) -> Unit,
) {
    val currentSp = fontSizeSp.roundToInt()
    val minSp = ThemePreferences.MIN_CHAT_FONT_SIZE_SP
    val maxSp = ThemePreferences.MAX_CHAT_FONT_SIZE_SP
    val defaultSp = ThemePreferences.DEFAULT_CHAT_FONT_SIZE_SP
    val canDecrease = fontSizeSp > minSp
    val canIncrease = fontSizeSp < maxSp
    val isModified = currentSp != defaultSp.roundToInt()

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Message text size",
                style = MaterialTheme.typography.labelLarge.copy(
                    fontFamily = GoogleSansFlex,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = MaterialTheme.colorScheme.primary,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (isModified) {
                    TextButton(
                        onClick = { onFontSizeChange(defaultSp) },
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
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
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
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            shadowElevation = 0.dp,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Surface(
                    onClick = { onFontSizeChange(fontSizeSp - 1f) },
                    enabled = canDecrease,
                    modifier = Modifier.size(34.dp),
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
                    value = fontSizeSp,
                    onValueChange = { onFontSizeChange(it) },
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
                    onClick = { onFontSizeChange(fontSizeSp + 1f) },
                    enabled = canIncrease,
                    modifier = Modifier.size(34.dp),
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
                            fontSize = 14.5.sp,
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

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LiveChatPreviewCard(
    palette: AppPalette,
    isDarkPreview: Boolean,
    wallpaperPattern: ChatWallpaperPattern,
    wallpaperOpacity: Float,
    chatFontSizeSp: Float,
) {
    val previewBubbleFontSize = (chatFontSizeSp * 0.85f).sp
    val previewBubbleLineHeight = (chatFontSizeSp * 0.85f * 1.28f).sp
    val scheme = remember(palette, isDarkPreview) {
        colorSchemeForPalette(palette, isDarkPreview)
    }
    val chatPreview = remember(palette, isDarkPreview) {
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

    val animSpec = InChatMotion.effects<Color>(durationMillis = 160)
    val bgTop by animateColorAsState(chatPreview.backgroundAccent, animSpec, label = "preview_bg_top")
    val bgBottom by animateColorAsState(chatPreview.background, animSpec, label = "preview_bg_bottom")
    val chromeBg by animateColorAsState(chatPreview.chromeContainer, animSpec, label = "preview_chrome_bg")
    val chromeFg by animateColorAsState(chatPreview.chromeOnContainer, animSpec, label = "preview_chrome_fg")
    val incomingBg by animateColorAsState(chatPreview.incomingBubble, animSpec, label = "preview_in_bg")
    val incomingFg by animateColorAsState(chatPreview.incomingText, animSpec, label = "preview_in_fg")
    val outgoingBg by animateColorAsState(chatPreview.outgoingBubble, animSpec, label = "preview_out_bg")
    val outgoingFg by animateColorAsState(chatPreview.outgoingText, animSpec, label = "preview_out_fg")
    val secondaryFg by animateColorAsState(chatPreview.secondaryText, animSpec, label = "preview_sec_fg")
    val accentBg by animateColorAsState(chatPreview.statusAccent, animSpec, label = "preview_accent")
    val onAccentFg by animateColorAsState(chatPreview.onStatusAccent, animSpec, label = "preview_on_accent")
    val borderCol by animateColorAsState(scheme.outlineVariant, animSpec, label = "preview_border")

    val outerCorner = 22.dp
    val innerCorner = 9.dp

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = bgBottom,
        border = BorderStroke(1.dp, borderCol),
        shadowElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .chatWallpaperPattern(
                    pattern = wallpaperPattern,
                    isDark = isDarkPreview,
                    opacity = wallpaperOpacity,
                ),
        ) {
            // Compact InChat TopBar replica
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(bgTop.copy(alpha = 0.92f))
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Surface(
                    modifier = Modifier.size(42.dp),
                    shape = CircleShape,
                    color = chromeBg,
                    shadowElevation = 0.dp,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = chromeFg,
                        )
                    }
                }

                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp),
                    shape = CircleShape,
                    color = chromeBg,
                    shadowElevation = 0.dp,
                ) {
                    Row(
                        modifier = Modifier.padding(
                            start = 5.dp,
                            top = 4.dp,
                            end = 12.dp,
                            bottom = 4.dp,
                        ),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(
                            modifier = Modifier.size(32.dp),
                            shape = CircleShape,
                            color = accentBg.copy(alpha = 0.16f),
                            contentColor = accentBg,
                            border = BorderStroke(1.dp, accentBg.copy(alpha = 0.24f)),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = "A",
                                    fontFamily = GoogleSansFlex,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }

                        Column(
                            modifier = Modifier.padding(start = 9.dp),
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Text(
                                text = "Alex",
                                fontFamily = GoogleSansFlex,
                                fontSize = 13.sp,
                                lineHeight = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = chromeFg,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "online",
                                fontFamily = GoogleSansFlex,
                                fontSize = 10.sp,
                                lineHeight = 11.sp,
                                color = accentBg,
                                maxLines = 1,
                            )
                        }
                    }
                }

                Surface(
                    modifier = Modifier.height(42.dp),
                    shape = CircleShape,
                    color = chromeBg,
                    shadowElevation = 0.dp,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier.size(36.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Call,
                                contentDescription = null,
                                modifier = Modifier.size(17.dp),
                                tint = chromeFg,
                            )
                        }
                        Box(
                            modifier = Modifier.size(36.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MoreVert,
                                contentDescription = null,
                                modifier = Modifier.size(17.dp),
                                tint = chromeFg,
                            )
                        }
                    }
                }
            }

            // Fixed-height chat bubble area so dragging the text size slider never shifts the screen
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(142.dp)
                    .clipToBounds()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                Surface(
                    modifier = Modifier
                        .align(Alignment.Start)
                        .widthIn(max = 240.dp),
                    shape = RoundedCornerShape(outerCorner),
                    color = incomingBg,
                    shadowElevation = 0.dp,
                ) {
                    Text(
                        text = "Hey! Are we still on for coffee?",
                        modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
                        fontFamily = GoogleSansFlex,
                        fontSize = previewBubbleFontSize,
                        lineHeight = previewBubbleLineHeight,
                        color = incomingFg,
                    )
                }

                Spacer(Modifier.height(6.dp))

                Surface(
                    modifier = Modifier
                        .align(Alignment.End)
                        .widthIn(max = 240.dp),
                    shape = RoundedCornerShape(
                        topStart = outerCorner,
                        bottomStart = outerCorner,
                        topEnd = outerCorner,
                        bottomEnd = innerCorner,
                    ),
                    color = outgoingBg,
                    shadowElevation = 0.dp,
                ) {
                    Text(
                        text = "Yep, see you at 4!",
                        modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
                        fontFamily = GoogleSansFlex,
                        fontSize = previewBubbleFontSize,
                        lineHeight = previewBubbleLineHeight,
                        color = outgoingFg,
                    )
                }

                Spacer(Modifier.height(2.dp))

                Surface(
                    modifier = Modifier
                        .align(Alignment.End)
                        .widthIn(max = 250.dp),
                    shape = RoundedCornerShape(
                        topStart = outerCorner,
                        bottomStart = outerCorner,
                        topEnd = innerCorner,
                        bottomEnd = outerCorner,
                    ),
                    color = outgoingBg,
                    shadowElevation = 0.dp,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        Text(
                            text = "Bringing the notes",
                            fontFamily = GoogleSansFlex,
                            fontSize = previewBubbleFontSize,
                            lineHeight = previewBubbleLineHeight,
                            color = outgoingFg,
                        )
                        Spacer(Modifier.width(7.dp))
                        Row(
                            modifier = Modifier.padding(bottom = 1.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Text(
                                text = "10:25 AM",
                                fontFamily = GoogleSansFlex,
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = outgoingFg.copy(alpha = 0.72f),
                            )
                            Icon(
                                imageVector = Icons.Filled.DoneAll,
                                contentDescription = null,
                                modifier = Modifier.size(12.dp),
                                tint = outgoingFg.copy(alpha = 0.78f),
                            )
                        }
                    }
                }
            }

            // Compact bottom composer replica
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 12.dp, bottom = 10.dp, top = 2.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp),
                    shape = RoundedCornerShape(21.dp),
                    color = chromeBg,
                    shadowElevation = 0.dp,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(start = 16.dp, end = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "Message",
                            fontFamily = GoogleSansFlex,
                            fontSize = 14.sp,
                            color = secondaryFg.copy(alpha = 0.72f),
                        )

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Surface(
                                modifier = Modifier.size(width = 36.dp, height = 32.dp),
                                shape = RoundedCornerShape(
                                    topStart = 16.dp,
                                    bottomStart = 16.dp,
                                    topEnd = 4.dp,
                                    bottomEnd = 4.dp,
                                ),
                                color = incomingFg.copy(alpha = 0.08f),
                                shadowElevation = 0.dp,
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.Image,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                        tint = incomingFg,
                                    )
                                }
                            }

                            Surface(
                                modifier = Modifier.size(width = 36.dp, height = 32.dp),
                                shape = RoundedCornerShape(
                                    topStart = 4.dp,
                                    bottomStart = 4.dp,
                                    topEnd = 16.dp,
                                    bottomEnd = 16.dp,
                                ),
                                color = incomingFg.copy(alpha = 0.08f),
                                shadowElevation = 0.dp,
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.PhotoCamera,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                        tint = incomingFg,
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.width(8.dp))

                Surface(
                    modifier = Modifier.size(42.dp),
                    shape = CircleShape,
                    color = accentBg,
                    shadowElevation = 0.dp,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.ArrowUpward,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = onAccentFg,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PaletteSwatchTile(
    palette: AppPalette,
    isDarkPreview: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = remember(palette, isDarkPreview) {
        colorSchemeForPalette(palette, isDarkPreview)
    }
    val chatPreview = remember(palette, isDarkPreview) {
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
        targetValue = if (selected) 20.dp else 16.dp,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "palette_tile_radius",
    )
    val containerColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "palette_tile_bg",
    )

    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(cardRadius),
        color = containerColor,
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
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier.size(42.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    modifier = Modifier
                        .size(40.dp)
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
                                .padding(3.5.dp)
                                .size(13.dp),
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

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun WallpaperPatternTile(
    pattern: ChatWallpaperPattern,
    palette: AppPalette,
    opacity: Float,
    isDarkPreview: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = remember(palette, isDarkPreview) {
        colorSchemeForPalette(palette, isDarkPreview)
    }
    val chatPreview = remember(palette, isDarkPreview) {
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
        targetValue = if (selected) 20.dp else 16.dp,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "wallpaper_tile_radius",
    )
    val containerColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "wallpaper_tile_bg",
    )

    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(cardRadius),
        color = containerColor,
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
                .padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(94.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .chatWallpaperPattern(
                        pattern = pattern,
                        isDark = isDarkPreview,
                        opacity = opacity,
                        alphaBoost = 1.25f,
                    )
                    .border(
                        width = 1.dp,
                        color = scheme.outlineVariant.copy(alpha = 0.5f),
                        shape = RoundedCornerShape(12.dp),
                    ),
            ) {
                // Miniature chat bubbles for contrast check
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 7.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth(0.56f)
                            .height(12.dp),
                        shape = RoundedCornerShape(topStart = 7.dp, topEnd = 7.dp, bottomEnd = 7.dp, bottomStart = 3.dp),
                        color = chatPreview.incomingBubble.copy(alpha = 0.94f),
                        shadowElevation = 0.dp,
                    ) {}
                    Surface(
                        modifier = Modifier
                            .align(Alignment.End)
                            .fillMaxWidth(0.50f)
                            .height(12.dp),
                        shape = RoundedCornerShape(topStart = 7.dp, topEnd = 7.dp, bottomStart = 7.dp, bottomEnd = 3.dp),
                        color = chatPreview.outgoingBubble.copy(alpha = 0.94f),
                        shadowElevation = 0.dp,
                    ) {}
                }

                if (selected) {
                    Surface(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp),
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary,
                        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.surface),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = "Selected",
                            modifier = Modifier
                                .padding(3.5.dp)
                                .size(12.dp),
                            tint = MaterialTheme.colorScheme.onPrimary,
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.padding(horizontal = 2.dp),
                verticalArrangement = Arrangement.spacedBy(1.dp),
            ) {
                Text(
                    text = pattern.label,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontFamily = GoogleSansFlex,
                        fontSize = 12.5.sp,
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
                Text(
                    text = pattern.subtitle,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = GoogleSansFlex,
                        fontSize = 10.5.sp,
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun paletteSubtitle(palette: AppPalette): String = when (palette) {
    AppPalette.MONOCHROME -> "Neutral slate"
    AppPalette.SKY -> "Calm steel blue"
    AppPalette.INDIGO -> "Soft periwinkle"
    AppPalette.LAGOON -> "Muted teal"
    AppPalette.MINT -> "Soft sage"
    AppPalette.ELECTRIC -> "Soft lavender"
    AppPalette.ROSEWOOD -> "Dusty rose"
    AppPalette.AMBER -> "Warm honey"
}
