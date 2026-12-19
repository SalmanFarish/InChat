package com.example.inchat.ui.theme

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.unit.IntOffset

/**
 * Shared Material 3 Expressive motion language for InChat.
 *
 * Spatial changes (screen slides, scale depth, container bounds, sheets) use
 * interruptible expressive springs. Opacity and color effects use calm,
 * non-overshooting curves so they stay crisp and never compete with movement.
 */
object InChatMotion {
    const val PressedScale = 0.968f

    /**
     * Full-screen horizontal slide spring: damped enough to avoid exposing
     * an edge gap on screen-width slides while retaining a calm, Telegram-like glide.
     */
    fun navigationOffsetSpring(): SpringSpec<IntOffset> = spring(
        dampingRatio = 0.90f,
        stiffness = 280f
    )

    /**
     * Expressive spatial spring for full-screen scale, depth, and general
     * navigation container motion.
     */
    fun <T> navigationSpring(): SpringSpec<T> = spring(
        dampingRatio = 0.88f,
        stiffness = 270f
    )

    /**
     * Tactile spring for horizontal tab-pager glides.
     */
    fun pagerSpring(): SpringSpec<Float> = spring(
        dampingRatio = 0.88f,
        stiffness = 300f
    )

    fun <T> contentSpring(): SpringSpec<T> = spring(
        dampingRatio = 0.86f,
        stiffness = 300f
    )

    fun <T> dialogSpring(): SpringSpec<T> = spring(
        dampingRatio = 0.84f,
        stiffness = 320f
    )

    fun <T> sheetContentSpring(): SpringSpec<T> = spring(
        dampingRatio = 0.88f,
        stiffness = 290f
    )

    fun <T> mediaViewerSpring(): SpringSpec<T> = spring(
        dampingRatio = 0.86f,
        stiffness = 280f
    )

    fun <T> tabSpring(): SpringSpec<T> = spring(
        dampingRatio = 0.80f,
        stiffness = 340f
    )

    fun <T> messageEnterSpring(): SpringSpec<T> = spring(
        dampingRatio = 0.82f,
        stiffness = 320f
    )

    fun <T> messagePlacementSpring(): SpringSpec<T> = spring(
        dampingRatio = 0.86f,
        stiffness = 310f
    )

    fun <T> pressSpring(): SpringSpec<T> = spring(
        dampingRatio = 0.82f,
        stiffness = 460f
    )

    fun <T> releaseSpring(): SpringSpec<T> = spring(
        dampingRatio = 0.80f,
        stiffness = 340f
    )

    /**
     * Non-overshooting effects spring for color/opacity changes when
     * spring-based effects are preferred.
     */
    fun <T> effectsSpring(stiffness: Float = 380f): SpringSpec<T> = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = stiffness
    )

    fun <T> effects(durationMillis: Int = 220): TweenSpec<T> = tween(
        durationMillis = durationMillis,
        easing = FastOutSlowInEasing
    )
}
