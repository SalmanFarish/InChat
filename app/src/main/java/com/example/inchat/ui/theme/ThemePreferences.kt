package com.example.inchat.ui.theme

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.roundToInt

enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark"),
}

enum class AppPalette(val label: String) {
    MONOCHROME("Monochrome"),
    SKY("Sky"),
    INDIGO("Indigo"),
    LAGOON("Lagoon"),
    MINT("Mint"),
    ELECTRIC("Lavender"),
    ROSEWOOD("Rose"),
    AMBER("Amber"),
}

enum class ChatWallpaperPattern(val label: String, val subtitle: String) {
    MEADOW("Retro & Daily", "Boombox, snacks & classic doodles"),
    COZY_PETS("Cats & Cozy", "Sleepy cats, mugs & yarn"),
    AURORA("Space", "Planets, moons, UFOs & stars"),
    COZY_CHILL("Nature", "Leaves, mushrooms & mountains"),
    MINIMAL("Clean Solid", "Pure black or white canvas"),
}

object ThemePreferences {
    private const val PREFS_NAME = "inchat_theme_prefs"
    private const val KEY_THEME_MODE = "theme_mode"
    private const val KEY_APP_PALETTE = "app_palette"
    private const val KEY_WALLPAPER_PATTERN = "chat_wallpaper_pattern"
    private const val KEY_WALLPAPER_OPACITY = "chat_wallpaper_opacity"
    private const val KEY_CHAT_FONT_SIZE_SP = "chat_font_size_sp"

    const val DEFAULT_WALLPAPER_OPACITY = 0.80f
    const val MIN_CHAT_FONT_SIZE_SP = 12f
    const val MAX_CHAT_FONT_SIZE_SP = 22f
    const val DEFAULT_CHAT_FONT_SIZE_SP = 16f

    private val _themeMode = MutableStateFlow(ThemeMode.SYSTEM)
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    private val _appPalette = MutableStateFlow(AppPalette.MONOCHROME)
    val appPalette: StateFlow<AppPalette> = _appPalette.asStateFlow()

    private val _wallpaperPattern = MutableStateFlow(ChatWallpaperPattern.MEADOW)
    val wallpaperPattern: StateFlow<ChatWallpaperPattern> = _wallpaperPattern.asStateFlow()

    private val _wallpaperOpacity = MutableStateFlow(DEFAULT_WALLPAPER_OPACITY)
    val wallpaperOpacity: StateFlow<Float> = _wallpaperOpacity.asStateFlow()

    private val _chatFontSizeSp = MutableStateFlow(DEFAULT_CHAT_FONT_SIZE_SP)
    val chatFontSizeSp: StateFlow<Float> = _chatFontSizeSp.asStateFlow()

    @Volatile
    private var initialized = false

    fun init(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val savedMode = prefs.getString(KEY_THEME_MODE, ThemeMode.SYSTEM.name)
            _themeMode.value = runCatching { ThemeMode.valueOf(savedMode ?: ThemeMode.SYSTEM.name) }
                .getOrDefault(ThemeMode.SYSTEM)
            val savedPalette = prefs.getString(KEY_APP_PALETTE, AppPalette.MONOCHROME.name)
            _appPalette.value = when (savedPalette) {
                "SLATE" -> AppPalette.SKY
                "SAGE", "GREEN" -> AppPalette.MINT
                "MAUVE", "PURPLE" -> AppPalette.ELECTRIC
                "CORAL" -> AppPalette.ROSEWOOD
                "APRICOT", "SAND" -> AppPalette.AMBER
                null -> AppPalette.MONOCHROME
                else -> runCatching { AppPalette.valueOf(savedPalette) }
                    .getOrDefault(AppPalette.MONOCHROME)
            }
            val savedWallpaper = prefs.getString(KEY_WALLPAPER_PATTERN, ChatWallpaperPattern.MEADOW.name)
            _wallpaperPattern.value = when (savedWallpaper) {
                "PAWS", "CATS_AND_DOGS" -> ChatWallpaperPattern.COZY_PETS
                "DOODLES", "CLASSIC_DOODLES", "WILDLIFE", "WILD_MEADOW", "BOTANICAL", "GEOMETRIC", "RETRO_POP" -> ChatWallpaperPattern.MEADOW
                "VIBE", "GAME_AND_CHILL" -> ChatWallpaperPattern.COZY_CHILL
                "COSMOS", "MIDNIGHT_COSMOS" -> ChatWallpaperPattern.AURORA
                "NONE" -> ChatWallpaperPattern.MINIMAL
                null -> ChatWallpaperPattern.MEADOW
                else -> runCatching { ChatWallpaperPattern.valueOf(savedWallpaper) }
                    .getOrDefault(ChatWallpaperPattern.MEADOW)
            }
            _wallpaperOpacity.value = prefs
                .getFloat(KEY_WALLPAPER_OPACITY, DEFAULT_WALLPAPER_OPACITY)
                .coerceIn(0f, 1f)
            _chatFontSizeSp.value = prefs
                .getFloat(KEY_CHAT_FONT_SIZE_SP, DEFAULT_CHAT_FONT_SIZE_SP)
                .roundToInt()
                .toFloat()
                .coerceIn(MIN_CHAT_FONT_SIZE_SP, MAX_CHAT_FONT_SIZE_SP)
            initialized = true
        }
    }

    fun setThemeMode(context: Context, mode: ThemeMode) {
        initialized = true
        _themeMode.value = mode
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_THEME_MODE, mode.name)
            .apply()
    }

    fun setAppPalette(context: Context, palette: AppPalette) {
        initialized = true
        _appPalette.value = palette
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_APP_PALETTE, palette.name)
            .apply()
    }

    fun setWallpaperPattern(context: Context, pattern: ChatWallpaperPattern) {
        initialized = true
        _wallpaperPattern.value = pattern
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_WALLPAPER_PATTERN, pattern.name)
            .apply()
    }

    fun setWallpaperOpacity(context: Context, opacity: Float) {
        val clamped = opacity.coerceIn(0f, 1f)
        initialized = true
        _wallpaperOpacity.value = clamped
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putFloat(KEY_WALLPAPER_OPACITY, clamped)
            .apply()
    }

    fun setChatFontSizeSp(context: Context, sizeSp: Float) {
        val clamped = sizeSp
            .roundToInt()
            .toFloat()
            .coerceIn(MIN_CHAT_FONT_SIZE_SP, MAX_CHAT_FONT_SIZE_SP)
        initialized = true
        _chatFontSizeSp.value = clamped
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putFloat(KEY_CHAT_FONT_SIZE_SP, clamped)
            .apply()
    }
}
