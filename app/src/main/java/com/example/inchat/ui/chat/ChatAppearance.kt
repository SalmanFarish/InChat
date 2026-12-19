package com.example.inchat.ui.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.inchat.ui.theme.AppPalette
import com.example.inchat.ui.theme.GoogleSansFlex
import com.example.inchat.ui.theme.ThemeMode
import com.example.inchat.ui.theme.ThemePreferences

data class ChatThemePalette(
    val background: Color,
    val backgroundAccent: Color,
    val incomingBubble: Color,
    val outgoingBubble: Color,
    val incomingText: Color,
    val outgoingText: Color,
    val secondaryText: Color,
    val chromeContainer: Color,
    val chromeOnContainer: Color,
    val incomingBorder: Color = Color.Transparent,
    val outgoingBorder: Color = Color.Transparent,
    val statusAccent: Color,
    val onStatusAccent: Color,
)

enum class ChatTheme(
    val id: String,
    val title: String,
    val description: String,
    val legacyIds: List<String>,
    private val lightColors: ChatThemePalette,
    private val darkColors: ChatThemePalette,
) {
    BITCHAT_GREEN(
        id = "bitchat_green",
        title = "Mint",
        description = "Soft sage surfaces with calm mint bubbles",
        legacyIds = listOf("amoled_black", "terminal", "brackets", "ascii_minimal"),
        lightColors = mintChatPalette(isDark = false),
        darkColors = mintChatPalette(isDark = true),
    ),

    OCEAN_BLUE(
        id = "ocean_blue",
        title = "Sky",
        description = "Soft azure backdrop with calm blue bubbles",
        legacyIds = listOf("wave", "signal"),
        lightColors = skyChatPalette(isDark = false),
        darkColors = skyChatPalette(isDark = true),
    ),

    SUNSET_CORAL(
        id = "sunset_coral",
        title = "Rose",
        description = "Soft blush backdrop with dusty rose bubbles",
        legacyIds = listOf("dessert"),
        lightColors = rosewoodChatPalette(isDark = false),
        darkColors = rosewoodChatPalette(isDark = true),
    ),

    LAVENDER_DUSK(
        id = "lavender_dusk",
        title = "Lavender",
        description = "Soft iris tones with muted lavender bubbles",
        legacyIds = listOf("night_cosmos", "cosmos", "starfield", "star_dust"),
        lightColors = electricChatPalette(isDark = false),
        darkColors = electricChatPalette(isDark = true),
    ),

    ROSE_QUARTZ(
        id = "rose_quartz",
        title = "Rose",
        description = "Soft blush backdrop with dusty rose bubbles",
        legacyIds = listOf("cats", "space_cats", "sticker"),
        lightColors = rosewoodChatPalette(isDark = false),
        darkColors = rosewoodChatPalette(isDark = true),
    ),

    AMBER_HONEY(
        id = "amber_honey",
        title = "Amber",
        description = "Warm cream backdrop with soft butter bubbles",
        legacyIds = listOf("football", "dots"),
        lightColors = amberChatPalette(isDark = false),
        darkColors = amberChatPalette(isDark = true),
    ),

    TEAL_LAGOON(
        id = "teal_lagoon",
        title = "Lagoon",
        description = "Soft mist surfaces with muted teal bubbles",
        legacyIds = listOf("cyberpunk_neon", "spectrum"),
        lightColors = lagoonChatPalette(isDark = false),
        darkColors = lagoonChatPalette(isDark = true),
    ),

    LIME_CITRUS(
        id = "lime_citrus",
        title = "Mint",
        description = "Soft sage surfaces with calm mint bubbles",
        legacyIds = listOf("grid"),
        lightColors = mintChatPalette(isDark = false),
        darkColors = mintChatPalette(isDark = true),
    ),

    MONOCHROME(
        id = "monochrome",
        title = "Monochrome",
        description = "Neutral slate surfaces with soft gray bubbles",
        legacyIds = listOf("pure_white", "pure_black"),
        lightColors = monochromeChatPalette(isDark = false),
        darkColors = monochromeChatPalette(isDark = true),
    );

    fun palette(): ChatThemePalette = darkColors

    @Composable
    fun activePalette(): ChatThemePalette {
        val isDark = isDarkActive()
        val appPalette by ThemePreferences.appPalette.collectAsState()
        return chatPaletteFor(appPalette, isDark) ?: if (isDark) darkColors else lightColors
    }

    @Composable
    fun isDarkActive(): Boolean {
        val themeMode by ThemePreferences.themeMode.collectAsState()
        return when (themeMode) {
            ThemeMode.SYSTEM -> isSystemInDarkTheme()
            ThemeMode.LIGHT -> false
            ThemeMode.DARK -> true
        }
    }

    @Composable
    fun groupSenderBubbleColors(senderId: String): Pair<Color, Color> {
        val palette = activePalette()
        return palette.incomingBubble to palette.incomingText
    }

    val backgroundColor: Color
        @Composable get() = activePalette().background

    val backgroundAccentColor: Color
        @Composable get() = activePalette().backgroundAccent

    val incomingBubbleColor: Color
        @Composable get() = activePalette().incomingBubble

    val outgoingBubbleColor: Color
        @Composable get() = activePalette().outgoingBubble

    val incomingTextColor: Color
        @Composable get() = activePalette().incomingText

    val outgoingTextColor: Color
        @Composable get() = activePalette().outgoingText

    val secondaryTextColor: Color
        @Composable get() = activePalette().secondaryText

    val chromeContainerColor: Color
        @Composable get() = activePalette().chromeContainer

    val chromeOnContainerColor: Color
        @Composable get() = activePalette().chromeOnContainer

    val incomingBorderColor: Color
        @Composable get() = activePalette().incomingBorder

    val outgoingBorderColor: Color
        @Composable get() = activePalette().outgoingBorder

    val statusAccentColor: Color
        @Composable get() = activePalette().statusAccent

    val onStatusAccentColor: Color
        @Composable get() = activePalette().onStatusAccent

    companion object {
        fun chatPaletteFor(appPalette: AppPalette, isDark: Boolean): ChatThemePalette? = when (appPalette) {
            AppPalette.MONOCHROME -> monochromeChatPalette(isDark)
            AppPalette.SKY -> skyChatPalette(isDark)
            AppPalette.INDIGO -> indigoChatPalette(isDark)
            AppPalette.LAGOON -> lagoonChatPalette(isDark)
            AppPalette.MINT -> mintChatPalette(isDark)
            AppPalette.ELECTRIC -> electricChatPalette(isDark)
            AppPalette.ROSEWOOD -> rosewoodChatPalette(isDark)
            AppPalette.AMBER -> amberChatPalette(isDark)
        }

        fun fromId(
            id: String?,
            defaultTheme: ChatTheme = BITCHAT_GREEN
        ): ChatTheme =
            entries.firstOrNull {
                it.id == id || it.legacyIds.contains(id)
            } ?: defaultTheme

        fun isValidId(id: String): Boolean =
            entries.any { it.id == id }

        fun legacyIdFor(id: String): String? =
            entries.firstOrNull { it.id == id }
                ?.legacyIds
                ?.firstOrNull()

        val all: List<ChatTheme>
            get() = entries
    }
}

internal val LocalDrawChatWallpaper = androidx.compose.runtime.compositionLocalOf { true }

@Composable
fun ChatWallpaper(
    theme: ChatTheme,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val shouldDraw = LocalDrawChatWallpaper.current
    val pattern by ThemePreferences.wallpaperPattern.collectAsState()
    val opacity by ThemePreferences.wallpaperOpacity.collectAsState()
    val isDark = theme.isDarkActive()
    Box(
        modifier = if (shouldDraw) {
            modifier.chatWallpaperPattern(
                pattern = pattern,
                isDark = isDark,
                opacity = opacity,
            )
        } else {
            modifier
        },
        content = content
    )
}

@Composable
fun ChatThemePreview(
    theme: ChatTheme,
    selected: Boolean,
    modifier: Modifier = Modifier
) {
    val palette = theme.activePalette()

    Surface(
        modifier = modifier.then(
            if (selected) {
                Modifier.border(
                    width = 2.dp,
                    color = palette.statusAccent,
                    shape = RoundedCornerShape(20.dp)
                )
            } else {
                Modifier
            }
        ),
        shape = RoundedCornerShape(20.dp),
        color = palette.background
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(palette.backgroundAccent, palette.background)
                    )
                )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(10.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Surface(
                        modifier = Modifier.align(Alignment.Start),
                        shape = RoundedCornerShape(
                            topStart = 14.dp,
                            topEnd = 14.dp,
                            bottomEnd = 14.dp,
                            bottomStart = 5.dp,
                        ),
                        color = palette.incomingBubble
                    ) {
                        Text(
                            text = "Hey! Ready?",
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                            fontFamily = GoogleSansFlex,
                            fontSize = 10.sp,
                            color = palette.incomingText
                        )
                    }

                    Surface(
                        modifier = Modifier.align(Alignment.End),
                        shape = RoundedCornerShape(
                            topStart = 14.dp,
                            topEnd = 14.dp,
                            bottomStart = 14.dp,
                            bottomEnd = 5.dp,
                        ),
                        color = palette.outgoingBubble
                    ) {
                        Text(
                            text = "On my way",
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                            fontFamily = GoogleSansFlex,
                            fontSize = 10.sp,
                            color = palette.outgoingText
                        )
                    }

                    Text(
                        text = "NICE",
                        modifier = Modifier
                            .align(Alignment.End)
                            .padding(end = 2.dp, top = 1.dp),
                        fontFamily = GoogleSansFlex,
                        fontWeight = FontWeight.Black,
                        fontSize = 18.sp,
                        letterSpacing = (-0.5).sp,
                        color = palette.statusAccent
                    )
                }

                // Harmonized mini composer pill
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .height(16.dp),
                        shape = CircleShape,
                        color = palette.chromeContainer
                    ) {}
                    Surface(
                        modifier = Modifier.size(16.dp),
                        shape = CircleShape,
                        color = palette.statusAccent
                    ) {}
                }
            }

            if (selected) {
                Surface(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp),
                    shape = CircleShape,
                    color = palette.statusAccent
                ) {
                    Icon(
                        imageVector = Icons.Filled.Check,
                        contentDescription = "Selected",
                        modifier = Modifier
                            .padding(5.dp)
                            .size(12.dp),
                        tint = palette.onStatusAccent
                    )
                }
            }
        }
    }
}

@Composable
fun ChatThemeCard(
    theme: ChatTheme,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = theme.activePalette()

    Card(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        elevation = CardDefaults.cardElevation(
            defaultElevation = 0.dp,
            pressedElevation = 2.dp
        ),
        border = if (selected) {
            BorderStroke(
                2.dp,
                palette.statusAccent
            )
        } else {
            null
        }
    ) {
        Column {
            ChatThemePreview(
                theme = theme,
                selected = selected,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1.28f)
                    .padding(8.dp)
            )

            Column(
                modifier = Modifier.padding(
                    start = 12.dp,
                    end = 12.dp,
                    top = 2.dp,
                    bottom = 12.dp
                )
            ) {
                Text(
                    text = theme.title,
                    fontFamily = GoogleSansFlex,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Spacer(Modifier.height(2.dp))

                Text(
                    text = theme.description,
                    fontFamily = GoogleSansFlex,
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2
                )
            }
        }
    }
}

@Composable
fun ChatThemeRow(
    theme: ChatTheme,
    selected: Boolean,
    onClick: () -> Unit
) {
    val palette = theme.activePalette()

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = null,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ChatThemePreview(
            theme = theme,
            selected = selected,
            modifier = Modifier.size(width = 110.dp, height = 82.dp)
        )

        Spacer(Modifier.width(14.dp))

        Column(Modifier.weight(1f)) {
            Text(
                text = theme.title,
                fontFamily = GoogleSansFlex,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )

            Spacer(Modifier.height(2.dp))

            Text(
                text = theme.description,
                fontFamily = GoogleSansFlex,
                fontSize = 13.sp,
                color = palette.secondaryText
            )
        }

        Box(
            modifier = Modifier
                .size(20.dp)
                .border(
                    width = 2.dp,
                    color = if (selected) {
                        palette.statusAccent
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                    },
                    shape = CircleShape
                )
                .padding(4.dp)
        ) {
            if (selected) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            palette.statusAccent,
                            CircleShape
                        )
                )
            }
        }
    }
}

private val UNIFIED_INCOMING_BUBBLE_LIGHT = Color(0xFFECEEF2)
private val UNIFIED_INCOMING_TEXT_LIGHT = Color(0xFF1A1C21)
private val UNIFIED_INCOMING_BUBBLE_DARK = Color(0xFF20222A)
private val UNIFIED_INCOMING_TEXT_DARK = Color(0xFFE3E5EA)

private fun monochromeChatPalette(isDark: Boolean): ChatThemePalette = if (isDark) {
    ChatThemePalette(
        background = Color(0xFF000000),
        backgroundAccent = Color(0xFF1A1C21),
        incomingBubble = UNIFIED_INCOMING_BUBBLE_DARK,
        outgoingBubble = Color(0xFF333742),
        incomingText = UNIFIED_INCOMING_TEXT_DARK,
        outgoingText = Color(0xFFF5F6F8),
        secondaryText = Color(0xFF9BA1AC),
        chromeContainer = Color(0xFF21242B),
        chromeOnContainer = Color(0xFFF4F5F7),
        statusAccent = Color(0xFFB3BAC6),
        onStatusAccent = Color(0xFF141518),
    )
} else {
    ChatThemePalette(
        background = Color(0xFFFFFFFF),
        backgroundAccent = Color(0xFFF3F4F7),
        incomingBubble = UNIFIED_INCOMING_BUBBLE_LIGHT,
        outgoingBubble = Color(0xFFDCDFE5),
        incomingText = UNIFIED_INCOMING_TEXT_LIGHT,
        outgoingText = Color(0xFF141418),
        secondaryText = Color(0xFF4D5059),
        chromeContainer = Color(0xFFE4E6EB),
        chromeOnContainer = Color(0xFF141418),
        statusAccent = Color(0xFF4B4E56),
        onStatusAccent = Color(0xFFFFFFFF),
    )
}

private fun skyChatPalette(isDark: Boolean): ChatThemePalette = if (isDark) {
    ChatThemePalette(
        background = Color(0xFF000000),
        backgroundAccent = Color(0xFF141D26),
        incomingBubble = UNIFIED_INCOMING_BUBBLE_DARK,
        outgoingBubble = Color(0xFF244763),
        incomingText = UNIFIED_INCOMING_TEXT_DARK,
        outgoingText = Color(0xFFD8ECFC),
        secondaryText = Color(0xFFB0C0CF),
        chromeContainer = Color(0xFF1D2833),
        chromeOnContainer = Color(0xFFEAF1F7),
        statusAccent = Color(0xFF9CC7EB),
        onStatusAccent = Color(0xFF112F47),
    )
} else {
    ChatThemePalette(
        background = Color(0xFFFFFFFF),
        backgroundAccent = Color(0xFFEEF4FA),
        incomingBubble = UNIFIED_INCOMING_BUBBLE_LIGHT,
        outgoingBubble = Color(0xFFD8ECFC),
        incomingText = UNIFIED_INCOMING_TEXT_LIGHT,
        outgoingText = Color(0xFF0F2D45),
        secondaryText = Color(0xFF4B5B6B),
        chromeContainer = Color(0xFFE3ECF5),
        chromeOnContainer = Color(0xFF0F2D45),
        statusAccent = Color(0xFF3B6F99),
        onStatusAccent = Color(0xFFFFFFFF),
    )
}

private fun indigoChatPalette(isDark: Boolean): ChatThemePalette = if (isDark) {
    ChatThemePalette(
        background = Color(0xFF000000),
        backgroundAccent = Color(0xFF151A2E),
        incomingBubble = UNIFIED_INCOMING_BUBBLE_DARK,
        outgoingBubble = Color(0xFF2E3666),
        incomingText = UNIFIED_INCOMING_TEXT_DARK,
        outgoingText = Color(0xFFDCE1FF),
        secondaryText = Color(0xFFB5BDD6),
        chromeContainer = Color(0xFF1E243B),
        chromeOnContainer = Color(0xFFECEEF8),
        statusAccent = Color(0xFFA5B0F0),
        onStatusAccent = Color(0xFF151E54),
    )
} else {
    ChatThemePalette(
        background = Color(0xFFFFFFFF),
        backgroundAccent = Color(0xFFEFF2FA),
        incomingBubble = UNIFIED_INCOMING_BUBBLE_LIGHT,
        outgoingBubble = Color(0xFFDCE1FF),
        incomingText = UNIFIED_INCOMING_TEXT_LIGHT,
        outgoingText = Color(0xFF151E54),
        secondaryText = Color(0xFF4F5466),
        chromeContainer = Color(0xFFE6EAF5),
        chromeOnContainer = Color(0xFF151E54),
        statusAccent = Color(0xFF4A5699),
        onStatusAccent = Color(0xFFFFFFFF),
    )
}

private fun lagoonChatPalette(isDark: Boolean): ChatThemePalette = if (isDark) {
    ChatThemePalette(
        background = Color(0xFF000000),
        backgroundAccent = Color(0xFF141E20),
        incomingBubble = UNIFIED_INCOMING_BUBBLE_DARK,
        outgoingBubble = Color(0xFF20464A),
        incomingText = UNIFIED_INCOMING_TEXT_DARK,
        outgoingText = Color(0xFFD5ECEE),
        secondaryText = Color(0xFFABC0C2),
        chromeContainer = Color(0xFF1C2729),
        chromeOnContainer = Color(0xFFE9F2F3),
        statusAccent = Color(0xFF92C8CC),
        onStatusAccent = Color(0xFF0E3236),
    )
} else {
    ChatThemePalette(
        background = Color(0xFFFFFFFF),
        backgroundAccent = Color(0xFFEDF5F6),
        incomingBubble = UNIFIED_INCOMING_BUBBLE_LIGHT,
        outgoingBubble = Color(0xFFD5ECEE),
        incomingText = UNIFIED_INCOMING_TEXT_LIGHT,
        outgoingText = Color(0xFF0B2E30),
        secondaryText = Color(0xFF485A5C),
        chromeContainer = Color(0xFFE1ECEE),
        chromeOnContainer = Color(0xFF0B2E30),
        statusAccent = Color(0xFF2F6E73),
        onStatusAccent = Color(0xFFFFFFFF),
    )
}

private fun mintChatPalette(isDark: Boolean): ChatThemePalette = if (isDark) {
    ChatThemePalette(
        background = Color(0xFF000000),
        backgroundAccent = Color(0xFF151E19),
        incomingBubble = UNIFIED_INCOMING_BUBBLE_DARK,
        outgoingBubble = Color(0xFF224735),
        incomingText = UNIFIED_INCOMING_TEXT_DARK,
        outgoingText = Color(0xFFD7EFE1),
        secondaryText = Color(0xFFACC2B5),
        chromeContainer = Color(0xFF1D2922),
        chromeOnContainer = Color(0xFFE9F2EC),
        statusAccent = Color(0xFF9AD1B4),
        onStatusAccent = Color(0xFF103622),
    )
} else {
    ChatThemePalette(
        background = Color(0xFFFFFFFF),
        backgroundAccent = Color(0xFFEDF6F0),
        incomingBubble = UNIFIED_INCOMING_BUBBLE_LIGHT,
        outgoingBubble = Color(0xFFD7EFE1),
        incomingText = UNIFIED_INCOMING_TEXT_LIGHT,
        outgoingText = Color(0xFF0E301E),
        secondaryText = Color(0xFF495C51),
        chromeContainer = Color(0xFFE2EDE6),
        chromeOnContainer = Color(0xFF0E301E),
        statusAccent = Color(0xFF356E52),
        onStatusAccent = Color(0xFFFFFFFF),
    )
}

private fun electricChatPalette(isDark: Boolean): ChatThemePalette = if (isDark) {
    ChatThemePalette(
        background = Color(0xFF000000),
        backgroundAccent = Color(0xFF1A1726),
        incomingBubble = UNIFIED_INCOMING_BUBBLE_DARK,
        outgoingBubble = Color(0xFF3A3063),
        incomingText = UNIFIED_INCOMING_TEXT_DARK,
        outgoingText = Color(0xFFE5E0FA),
        secondaryText = Color(0xFFC0BAD4),
        chromeContainer = Color(0xFF231F33),
        chromeOnContainer = Color(0xFFEEEBF7),
        statusAccent = Color(0xFFBEB2EE),
        onStatusAccent = Color(0xFF271D54),
    )
} else {
    ChatThemePalette(
        background = Color(0xFFFFFFFF),
        backgroundAccent = Color(0xFFF2EFFA),
        incomingBubble = UNIFIED_INCOMING_BUBBLE_LIGHT,
        outgoingBubble = Color(0xFFE5E0FA),
        incomingText = UNIFIED_INCOMING_TEXT_LIGHT,
        outgoingText = Color(0xFF21174A),
        secondaryText = Color(0xFF524D61),
        chromeContainer = Color(0xFFEBE7F5),
        chromeOnContainer = Color(0xFF21174A),
        statusAccent = Color(0xFF5D4D99),
        onStatusAccent = Color(0xFFFFFFFF),
    )
}

private fun rosewoodChatPalette(isDark: Boolean): ChatThemePalette = if (isDark) {
    ChatThemePalette(
        background = Color(0xFF000000),
        backgroundAccent = Color(0xFF21171B),
        incomingBubble = UNIFIED_INCOMING_BUBBLE_DARK,
        outgoingBubble = Color(0xFF572E3C),
        incomingText = UNIFIED_INCOMING_TEXT_DARK,
        outgoingText = Color(0xFFF5DCE4),
        secondaryText = Color(0xFFD1BCC3),
        chromeContainer = Color(0xFF2E2025),
        chromeOnContainer = Color(0xFFF4EAEF),
        statusAccent = Color(0xFFE3B0C0),
        onStatusAccent = Color(0xFF4A1D2D),
    )
} else {
    ChatThemePalette(
        background = Color(0xFFFFFFFF),
        backgroundAccent = Color(0xFFF7EFF2),
        incomingBubble = UNIFIED_INCOMING_BUBBLE_LIGHT,
        outgoingBubble = Color(0xFFF5DCE4),
        incomingText = UNIFIED_INCOMING_TEXT_LIGHT,
        outgoingText = Color(0xFF421726),
        secondaryText = Color(0xFF5C4B50),
        chromeContainer = Color(0xFFF0E4E8),
        chromeOnContainer = Color(0xFF421726),
        statusAccent = Color(0xFF8C4B60),
        onStatusAccent = Color(0xFFFFFFFF),
    )
}

private fun amberChatPalette(isDark: Boolean): ChatThemePalette = if (isDark) {
    ChatThemePalette(
        background = Color(0xFF000000),
        backgroundAccent = Color(0xFF1E1B14),
        incomingBubble = UNIFIED_INCOMING_BUBBLE_DARK,
        outgoingBubble = Color(0xFF493E19),
        incomingText = UNIFIED_INCOMING_TEXT_DARK,
        outgoingText = Color(0xFFF3EBC8),
        secondaryText = Color(0xFFCCC4B0),
        chromeContainer = Color(0xFF29251B),
        chromeOnContainer = Color(0xFFF2EFE6),
        statusAccent = Color(0xFFDEC98C),
        onStatusAccent = Color(0xFF3D3110),
    )
} else {
    ChatThemePalette(
        background = Color(0xFFFFFFFF),
        backgroundAccent = Color(0xFFF5F2EA),
        incomingBubble = UNIFIED_INCOMING_BUBBLE_LIGHT,
        outgoingBubble = Color(0xFFF3EBC8),
        incomingText = UNIFIED_INCOMING_TEXT_LIGHT,
        outgoingText = Color(0xFF332908),
        secondaryText = Color(0xFF544F40),
        chromeContainer = Color(0xFFEDEAE0),
        chromeOnContainer = Color(0xFF332908),
        statusAccent = Color(0xFF756328),
        onStatusAccent = Color(0xFFFFFFFF),
    )
}
