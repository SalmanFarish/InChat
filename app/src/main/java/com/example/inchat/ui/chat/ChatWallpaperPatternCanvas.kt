package com.example.inchat.ui.chat

import android.graphics.BitmapFactory
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.example.inchat.R
import com.example.inchat.ui.theme.ChatWallpaperPattern
import com.example.inchat.ui.theme.ThemePreferences
import kotlin.math.max
import kotlin.math.roundToInt

@DrawableRes
private fun wallpaperDrawableRes(pattern: ChatWallpaperPattern): Int? = when (pattern) {
    ChatWallpaperPattern.MEADOW -> R.drawable.wallpaper_retro
    ChatWallpaperPattern.COZY_PETS -> R.drawable.wallpaper_cats
    ChatWallpaperPattern.AURORA -> R.drawable.wallpaper_space
    ChatWallpaperPattern.COZY_CHILL -> R.drawable.wallpaper_nature
    ChatWallpaperPattern.MINIMAL -> null
}

/**
 * Converts a black-on-white doodle bitmap into pure monochrome line art
 * that does NOT adapt to any app theme color:
 * - Dark mode: pure white ink on transparent over `#000000`.
 * - Light mode: pure black ink on transparent over `#FFFFFF`.
 */
private fun monochromeDoodleColorFilter(
    isDark: Boolean,
    alpha: Float,
): ColorFilter {
    val a = alpha.coerceIn(0f, 0.48f)
    val ink = if (isDark) 255f else 0f
    val matrix = ColorMatrix(
        floatArrayOf(
            0f, 0f, 0f, 0f, ink,
            0f, 0f, 0f, 0f, ink,
            0f, 0f, 0f, 0f, ink,
            -0.2126f * a, -0.7152f * a, -0.0722f * a, 0f, 255f * a,
        )
    )
    return ColorFilter.colorMatrix(matrix)
}

/**
 * Full-canvas edge-to-edge monochrome doodle wallpaper renderer.
 * Always renders on pure AMOLED black (`#000000`) in dark mode and pure white
 * (`#FFFFFF`) in light mode, so the wallpaper never adapts theme colors.
 *
 * Expects the four WebP assets in `app/src/main/res/drawable-nodpi/`:
 * - `wallpaper_retro.webp` ([ChatWallpaperPattern.MEADOW])
 * - `wallpaper_cats.webp` ([ChatWallpaperPattern.COZY_PETS])
 * - `wallpaper_space.webp` ([ChatWallpaperPattern.AURORA])
 * - `wallpaper_nature.webp` ([ChatWallpaperPattern.COZY_CHILL])
 */
@Composable
internal fun Modifier.chatWallpaperPattern(
    pattern: ChatWallpaperPattern,
    isDark: Boolean,
    opacity: Float = ThemePreferences.DEFAULT_WALLPAPER_OPACITY,
    alphaBoost: Float = 1f,
): Modifier {
    val context = LocalContext.current
    val pureBase = if (isDark) Color(0xFF000000) else Color(0xFFFFFFFF)
    val clampedOpacity = opacity.coerceIn(0f, 1f)
    val drawableRes = if (clampedOpacity <= 0.005f) null else wallpaperDrawableRes(pattern)

    val bitmap: ImageBitmap? = remember(context, drawableRes) {
        if (drawableRes == null) {
            null
        } else {
            BitmapFactory.decodeResource(context.resources, drawableRes)?.asImageBitmap()
        }
    }

    val maxBaseAlpha = if (isDark) 0.26f else 0.18f
    val targetAlpha = (maxBaseAlpha * clampedOpacity * alphaBoost).coerceIn(0f, 0.42f)
    val colorFilter = remember(isDark, targetAlpha) {
        monochromeDoodleColorFilter(isDark = isDark, alpha = targetAlpha)
    }

    return this.drawWithCache {
        val w = size.width
        val h = size.height

        if (bitmap == null || w <= 0f || h <= 0f) {
            onDrawBehind {
                drawRect(color = pureBase)
            }
        } else {
            val imgW = bitmap.width.toFloat()
            val imgH = bitmap.height.toFloat()
            val fillScale = max(w / imgW, h / imgH)
            val dstW = (imgW * fillScale).roundToInt()
            val dstH = (imgH * fillScale).roundToInt()
            val offsetX = ((w - dstW) / 2f).roundToInt()
            val offsetY = ((h - dstH) / 2f).roundToInt()

            val dstOffset = IntOffset(offsetX, offsetY)
            val dstSize = IntSize(dstW, dstH)

            onDrawBehind {
                drawRect(color = pureBase)
                drawImage(
                    image = bitmap,
                    dstOffset = dstOffset,
                    dstSize = dstSize,
                    colorFilter = colorFilter,
                    filterQuality = FilterQuality.Medium,
                )
            }
        }
    }
}
