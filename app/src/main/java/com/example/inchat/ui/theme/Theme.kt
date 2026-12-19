package com.example.inchat.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Color as AndroidColor
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * A small spring press response used by every clickable component through
 * LocalIndication. It replaces box-shaped ripples with a subtle physical
 * compression and a quick, soft return.
 */
private object PressScaleIndication : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode {
        return PressScaleNode(interactionSource)
    }

    override fun equals(other: Any?): Boolean = other === this

    override fun hashCode(): Int = 7319
}

private class PressScaleNode(
    private val interactionSource: InteractionSource
) : Modifier.Node(), DrawModifierNode {
    private val animatedScale = Animatable(1f)

    override fun onAttach() {
        coroutineScope.launch {
            interactionSource.interactions.collectLatest { interaction ->
                when (interaction) {
                    is PressInteraction.Press -> {
                        animatedScale.animateTo(
                            targetValue = InChatMotion.PressedScale,
                            animationSpec = InChatMotion.pressSpring()
                        )
                    }

                    is PressInteraction.Release,
                    is PressInteraction.Cancel -> {
                        animatedScale.animateTo(
                            targetValue = 1f,
                            animationSpec = InChatMotion.releaseSpring()
                        )
                    }
                }
            }
        }
    }

    override fun ContentDrawScope.draw() {
        scale(
            scale = animatedScale.value,
            pivot = Offset(size.width / 2f, size.height / 2f)
        ) {
            this@draw.drawContent()
        }
    }
}

// Monochrome (Crisp Ink & Off-White)
private val MonochromeDarkColorScheme =
    darkColorScheme(
        primary = Color(0xFFF3F4F6),
        onPrimary = Color(0xFF141518),
        primaryContainer = Color(0xFF2B2D35),
        onPrimaryContainer = Color(0xFFF5F6F8),

        secondary = Color(0xFFD0D3DC),
        onSecondary = Color(0xFF1A1C21),
        secondaryContainer = Color(0xFF282A32),
        onSecondaryContainer = Color(0xFFE8EAEF),

        tertiary = Color(0xFFE2E4EA),
        onTertiary = Color(0xFF1E2026),
        tertiaryContainer = Color(0xFF343741),
        onTertiaryContainer = Color(0xFFF2F3F7),

        background = Color(0xFF101114),
        onBackground = Color(0xFFF4F5F7),

        surface = Color(0xFF101114),
        onSurface = Color(0xFFF4F5F7),
        surfaceVariant = Color(0xFF212329),
        onSurfaceVariant = Color(0xFFC4C7D0),
        surfaceDim = Color(0xFF0A0B0D),
        surfaceBright = Color(0xFF2A2D35),
        surfaceContainerLowest = Color(0xFF08090B),
        surfaceContainerLow = Color(0xFF16171B),
        surfaceContainer = Color(0xFF1B1D22),
        surfaceContainerHigh = Color(0xFF23262D),
        surfaceContainerHighest = Color(0xFF2D3039),
        surfaceTint = Color.Transparent,

        outline = Color(0xFF525662),
        outlineVariant = Color(0xFF2E313A),

        error = Color(0xFFFF8A80),
        onError = Color(0xFF4A1210),
        errorContainer = Color(0xFF6B221E),
        onErrorContainer = Color(0xFFFFDAD6)
    )

private val MonochromeLightColorScheme =
    lightColorScheme(
        primary = Color(0xFF1A1A1E),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFE4E4E8),
        onPrimaryContainer = Color(0xFF141418),

        secondary = Color(0xFF3A3C44),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFECEEF2),
        onSecondaryContainer = Color(0xFF1B1D22),

        tertiary = Color(0xFF52555E),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFFE0E2E8),
        onTertiaryContainer = Color(0xFF1F2126),

        background = Color(0xFFFAFAFC),
        onBackground = Color(0xFF141418),

        surface = Color(0xFFFAFAFC),
        onSurface = Color(0xFF141418),
        surfaceVariant = Color(0xFFEAECEF),
        onSurfaceVariant = Color(0xFF4D5059),
        surfaceDim = Color(0xFFE8EAEE),
        surfaceBright = Color(0xFFFFFFFF),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFF3F4F7),
        surfaceContainer = Color(0xFFECEEF2),
        surfaceContainerHigh = Color(0xFFE4E6EB),
        surfaceContainerHighest = Color(0xFFDCE0E6),
        surfaceTint = Color.Transparent,

        outline = Color(0xFF7B7F8A),
        outlineVariant = Color(0xFFD5D8DF),

        error = Color(0xFFBA1A1A),
        onError = Color(0xFFFFFFFF),
        errorContainer = Color(0xFFFFDAD6),
        onErrorContainer = Color(0xFF410002)
    )

// Indigo (Soft Periwinkle & Slate Indigo — Image 1 & Image 2)
private val ModernIndigoDarkColorScheme =
    darkColorScheme(
        primary = Color(0xFFA5B0F0),
        onPrimary = Color(0xFF151E54),
        primaryContainer = Color(0xFF2E3666),
        onPrimaryContainer = Color(0xFFDCE1FF),

        secondary = Color(0xFFB6BEE8),
        onSecondary = Color(0xFF22284B),
        secondaryContainer = Color(0xFF343B63),
        onSecondaryContainer = Color(0xFFE3E7FF),

        tertiary = Color(0xFF9FB8EB),
        onTertiary = Color(0xFF15274D),
        tertiaryContainer = Color(0xFF2B3E66),
        onTertiaryContainer = Color(0xFFD9E6FF),

        background = Color(0xFF101424),
        onBackground = Color(0xFFECEEF8),

        surface = Color(0xFF101424),
        onSurface = Color(0xFFECEEF8),
        surfaceVariant = Color(0xFF1E243B),
        onSurfaceVariant = Color(0xFFB5BDD6),
        surfaceDim = Color(0xFF0B0E1A),
        surfaceBright = Color(0xFF282F4A),
        surfaceContainerLowest = Color(0xFF090C17),
        surfaceContainerLow = Color(0xFF151A2E),
        surfaceContainer = Color(0xFF1A2036),
        surfaceContainerHigh = Color(0xFF232A45),
        surfaceContainerHighest = Color(0xFF2C3454),
        surfaceTint = Color.Transparent,

        outline = Color(0xFF464E6E),
        outlineVariant = Color(0xFF2B324D),

        error = Color(0xFFE5A4A0),
        onError = Color(0xFF4A1815),
        errorContainer = Color(0xFF6B2824),
        onErrorContainer = Color(0xFFFADAD8)
    )

private val ModernIndigoLightColorScheme =
    lightColorScheme(
        primary = Color(0xFF4A5699),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFDCE1FF),
        onPrimaryContainer = Color(0xFF151E54),

        secondary = Color(0xFF5A638F),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFE5E8FA),
        onSecondaryContainer = Color(0xFF1E2447),

        tertiary = Color(0xFF4C6B9E),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFFD9E6FF),
        onTertiaryContainer = Color(0xFF12264A),

        background = Color(0xFFF5F7FC),
        onBackground = Color(0xFF1A1D29),

        surface = Color(0xFFF5F7FC),
        onSurface = Color(0xFF1A1D29),
        surfaceVariant = Color(0xFFE6EAF5),
        onSurfaceVariant = Color(0xFF4F5466),
        surfaceDim = Color(0xFFE4E8F2),
        surfaceBright = Color(0xFFF5F7FC),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFEFF2FA),
        surfaceContainer = Color(0xFFE8ECF7),
        surfaceContainerHigh = Color(0xFFE0E5F2),
        surfaceContainerHighest = Color(0xFFD8DEED),
        surfaceTint = Color.Transparent,

        outline = Color(0xFF7D8399),
        outlineVariant = Color(0xFFD0D5E6),

        error = Color(0xFFBA1A1A),
        onError = Color(0xFFFFFFFF),
        errorContainer = Color(0xFFFFDAD6),
        onErrorContainer = Color(0xFF410002)
    )

// Rose (Soft Dusty Rose)
private val RosewoodDarkColorScheme =
    darkColorScheme(
        primary = Color(0xFFE3B0C0),
        onPrimary = Color(0xFF4A1D2D),
        primaryContainer = Color(0xFF572E3C),
        onPrimaryContainer = Color(0xFFF5DCE4),

        secondary = Color(0xFFD9B6C4),
        onSecondary = Color(0xFF422230),
        secondaryContainer = Color(0xFF4F303D),
        onSecondaryContainer = Color(0xFFF2E0E7),

        tertiary = Color(0xFFE6B8B8),
        onTertiary = Color(0xFF4A2222),
        tertiaryContainer = Color(0xFF593232),
        onTertiaryContainer = Color(0xFFF7E0E0),

        background = Color(0xFF1A1215),
        onBackground = Color(0xFFF4EAEF),

        surface = Color(0xFF1A1215),
        onSurface = Color(0xFFF4EAEF),
        surfaceVariant = Color(0xFF2E2025),
        onSurfaceVariant = Color(0xFFD1BCC3),
        surfaceDim = Color(0xFF140D10),
        surfaceBright = Color(0xFF38282E),
        surfaceContainerLowest = Color(0xFF120B0D),
        surfaceContainerLow = Color(0xFF21171B),
        surfaceContainer = Color(0xFF281C21),
        surfaceContainerHigh = Color(0xFF322329),
        surfaceContainerHighest = Color(0xFF3C2B32),
        surfaceTint = Color.Transparent,

        outline = Color(0xFF6B525B),
        outlineVariant = Color(0xFF453239),

        error = Color(0xFFE5A4A0),
        onError = Color(0xFF4A1815),
        errorContainer = Color(0xFF6B2824),
        onErrorContainer = Color(0xFFFADAD8)
    )

private val RosewoodLightColorScheme =
    lightColorScheme(
        primary = Color(0xFF8C4B60),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFF5DCE4),
        onPrimaryContainer = Color(0xFF421726),

        secondary = Color(0xFF805466),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFF2E1E8),
        onSecondaryContainer = Color(0xFF381C27),

        tertiary = Color(0xFF8F5454),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFFF7E0E0),
        onTertiaryContainer = Color(0xFF401B1B),

        background = Color(0xFFFBF6F8),
        onBackground = Color(0xFF241A1D),

        surface = Color(0xFFFBF6F8),
        onSurface = Color(0xFF241A1D),
        surfaceVariant = Color(0xFFF0E4E8),
        onSurfaceVariant = Color(0xFF5C4B50),
        surfaceDim = Color(0xFFEEE0E4),
        surfaceBright = Color(0xFFFBF6F8),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFF7EFF2),
        surfaceContainer = Color(0xFFF2E8EC),
        surfaceContainerHigh = Color(0xFFECE0E5),
        surfaceContainerHighest = Color(0xFFE6D8DD),
        surfaceTint = Color.Transparent,

        outline = Color(0xFF8C777E),
        outlineVariant = Color(0xFFDFCFD4),

        error = Color(0xFFBA1A1A),
        onError = Color(0xFFFFFFFF),
        errorContainer = Color(0xFFFFDAD6),
        onErrorContainer = Color(0xFF410002)
    )

// Sky (Soft Ice-Blue & Sky)
private val SkyDarkColorScheme =
    darkColorScheme(
        primary = Color(0xFF9CC7EB),
        onPrimary = Color(0xFF112F47),
        primaryContainer = Color(0xFF244763),
        onPrimaryContainer = Color(0xFFD8ECFC),

        secondary = Color(0xFFA8C2DB),
        onSecondary = Color(0xFF1B2E40),
        secondaryContainer = Color(0xFF2C4054),
        onSecondaryContainer = Color(0xFFDEEAF5),

        tertiary = Color(0xFFA4BEDE),
        onTertiary = Color(0xFF1A2C45),
        tertiaryContainer = Color(0xFF2C3F5C),
        onTertiaryContainer = Color(0xFFDDE8F7),

        background = Color(0xFF0F161D),
        onBackground = Color(0xFFEAF1F7),

        surface = Color(0xFF0F161D),
        onSurface = Color(0xFFEAF1F7),
        surfaceVariant = Color(0xFF1D2833),
        onSurfaceVariant = Color(0xFFB0C0CF),
        surfaceDim = Color(0xFF0A1015),
        surfaceBright = Color(0xFF263442),
        surfaceContainerLowest = Color(0xFF080D12),
        surfaceContainerLow = Color(0xFF141D26),
        surfaceContainer = Color(0xFF192430),
        surfaceContainerHigh = Color(0xFF212E3D),
        surfaceContainerHighest = Color(0xFF2A394A),
        surfaceTint = Color.Transparent,

        outline = Color(0xFF435363),
        outlineVariant = Color(0xFF293642),

        error = Color(0xFFE5A4A0),
        onError = Color(0xFF4A1815),
        errorContainer = Color(0xFF6B2824),
        onErrorContainer = Color(0xFFFADAD8)
    )

private val SkyLightColorScheme =
    lightColorScheme(
        primary = Color(0xFF3B6F99),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFD8ECFC),
        onPrimaryContainer = Color(0xFF0F2D45),

        secondary = Color(0xFF4E6B85),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFE1ECF5),
        onSecondaryContainer = Color(0xFF182B3D),

        tertiary = Color(0xFF506994),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFFDFE8F7),
        onTertiaryContainer = Color(0xFF172745),

        background = Color(0xFFF5F9FD),
        onBackground = Color(0xFF141D26),

        surface = Color(0xFFF5F9FD),
        onSurface = Color(0xFF141D26),
        surfaceVariant = Color(0xFFE3ECF5),
        onSurfaceVariant = Color(0xFF4B5B6B),
        surfaceDim = Color(0xFFE2ECF5),
        surfaceBright = Color(0xFFF5F9FD),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFEEF4FA),
        surfaceContainer = Color(0xFFE7EFF7),
        surfaceContainerHigh = Color(0xFFDEE8F2),
        surfaceContainerHighest = Color(0xFFD5E1ED),
        surfaceTint = Color.Transparent,

        outline = Color(0xFF7B8C9E),
        outlineVariant = Color(0xFFCEDAE6),

        error = Color(0xFFBA1A1A),
        onError = Color(0xFFFFFFFF),
        errorContainer = Color(0xFFFFDAD6),
        onErrorContainer = Color(0xFF410002)
    )

// Mint (Soft Sage & Mint — Image 2)
private val MintDarkColorScheme =
    darkColorScheme(
        primary = Color(0xFF9AD1B4),
        onPrimary = Color(0xFF103622),
        primaryContainer = Color(0xFF224735),
        onPrimaryContainer = Color(0xFFD7EFE1),

        secondary = Color(0xFFA6C9B8),
        onSecondary = Color(0xFF193326),
        secondaryContainer = Color(0xFF284236),
        onSecondaryContainer = Color(0xFFDCF0E6),

        tertiary = Color(0xFF9AC9C0),
        onTertiary = Color(0xFF14332D),
        tertiaryContainer = Color(0xFF23423C),
        onTertiaryContainer = Color(0xFFD6EDE9),

        background = Color(0xFF101713),
        onBackground = Color(0xFFE9F2EC),

        surface = Color(0xFF101713),
        onSurface = Color(0xFFE9F2EC),
        surfaceVariant = Color(0xFF1D2922),
        onSurfaceVariant = Color(0xFFACC2B5),
        surfaceDim = Color(0xFF0B100D),
        surfaceBright = Color(0xFF27362D),
        surfaceContainerLowest = Color(0xFF090E0B),
        surfaceContainerLow = Color(0xFF151E19),
        surfaceContainer = Color(0xFF1A251F),
        surfaceContainerHigh = Color(0xFF222F28),
        surfaceContainerHighest = Color(0xFF2B3A32),
        surfaceTint = Color.Transparent,

        outline = Color(0xFF44594D),
        outlineVariant = Color(0xFF2A3B31),

        error = Color(0xFFE5A4A0),
        onError = Color(0xFF4A1815),
        errorContainer = Color(0xFF6B2824),
        onErrorContainer = Color(0xFFFADAD8)
    )

private val MintLightColorScheme =
    lightColorScheme(
        primary = Color(0xFF356E52),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFD7EFE1),
        onPrimaryContainer = Color(0xFF0E301E),

        secondary = Color(0xFF4A6E5C),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFDEF0E6),
        onSecondaryContainer = Color(0xFF183024),

        tertiary = Color(0xFF3C6B63),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFFD8EDE9),
        onTertiaryContainer = Color(0xFF112E29),

        background = Color(0xFFF4FAF6),
        onBackground = Color(0xFF141F19),

        surface = Color(0xFFF4FAF6),
        onSurface = Color(0xFF141F19),
        surfaceVariant = Color(0xFFE2EDE6),
        onSurfaceVariant = Color(0xFF495C51),
        surfaceDim = Color(0xFFE1EDE5),
        surfaceBright = Color(0xFFF4FAF6),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFEDF6F0),
        surfaceContainer = Color(0xFFE6F0EA),
        surfaceContainerHigh = Color(0xFFDDEAE2),
        surfaceContainerHighest = Color(0xFFD4E3DA),
        surfaceTint = Color.Transparent,

        outline = Color(0xFF798F82),
        outlineVariant = Color(0xFFCCDDD3),

        error = Color(0xFFBA1A1A),
        onError = Color(0xFFFFFFFF),
        errorContainer = Color(0xFFFFDAD6),
        onErrorContainer = Color(0xFF410002)
    )

// Amber (Soft Honey & Butter)
private val AmberDarkColorScheme =
    darkColorScheme(
        primary = Color(0xFFDEC98C),
        onPrimary = Color(0xFF3D3110),
        primaryContainer = Color(0xFF493E19),
        onPrimaryContainer = Color(0xFFF3EBC8),

        secondary = Color(0xFFD1C396),
        onSecondary = Color(0xFF362E14),
        secondaryContainer = Color(0xFF443B20),
        onSecondaryContainer = Color(0xFFEDE6CF),

        tertiary = Color(0xFFDBC08C),
        onTertiary = Color(0xFF3D2D0E),
        tertiaryContainer = Color(0xFF4D3B1A),
        onTertiaryContainer = Color(0xFFF2E5CC),

        background = Color(0xFF17150F),
        onBackground = Color(0xFFF2EFE6),

        surface = Color(0xFF17150F),
        onSurface = Color(0xFFF2EFE6),
        surfaceVariant = Color(0xFF29251B),
        onSurfaceVariant = Color(0xFFCCC4B0),
        surfaceDim = Color(0xFF110F0B),
        surfaceBright = Color(0xFF342F23),
        surfaceContainerLowest = Color(0xFF0F0D09),
        surfaceContainerLow = Color(0xFF1E1B14),
        surfaceContainer = Color(0xFF242118),
        surfaceContainerHigh = Color(0xFF2E2A1F),
        surfaceContainerHighest = Color(0xFF383326),
        surfaceTint = Color.Transparent,

        outline = Color(0xFF635B49),
        outlineVariant = Color(0xFF403A2D),

        error = Color(0xFFE5A4A0),
        onError = Color(0xFF4A1815),
        errorContainer = Color(0xFF6B2824),
        onErrorContainer = Color(0xFFFADAD8)
    )

private val AmberLightColorScheme =
    lightColorScheme(
        primary = Color(0xFF756328),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFF3EBC8),
        onPrimaryContainer = Color(0xFF332908),

        secondary = Color(0xFF706338),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFF0EAD4),
        onSecondaryContainer = Color(0xFF2E270E),

        tertiary = Color(0xFF7D5F2B),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFFF5E6C9),
        onTertiaryContainer = Color(0xFF362508),

        background = Color(0xFFFAF8F2),
        onBackground = Color(0xFF211F16),

        surface = Color(0xFFFAF8F2),
        onSurface = Color(0xFF211F16),
        surfaceVariant = Color(0xFFEDEAE0),
        onSurfaceVariant = Color(0xFF544F40),
        surfaceDim = Color(0xFFEBE7DB),
        surfaceBright = Color(0xFFFAF8F2),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFF5F2EA),
        surfaceContainer = Color(0xFFEFEDE2),
        surfaceContainerHigh = Color(0xFFE8E4D8),
        surfaceContainerHighest = Color(0xFFE0DCCE),
        surfaceTint = Color.Transparent,

        outline = Color(0xFF827C6A),
        outlineVariant = Color(0xFFDAD5C5),

        error = Color(0xFFBA1A1A),
        onError = Color(0xFFFFFFFF),
        errorContainer = Color(0xFFFFDAD6),
        onErrorContainer = Color(0xFF410002)
    )

// Lagoon (Soft Aqua & Mist Teal — Image 2)
private val LagoonDarkColorScheme =
    darkColorScheme(
        primary = Color(0xFF92C8CC),
        onPrimary = Color(0xFF0E3236),
        primaryContainer = Color(0xFF20464A),
        onPrimaryContainer = Color(0xFFD5ECEE),

        secondary = Color(0xFF9EC2C9),
        onSecondary = Color(0xFF162F36),
        secondaryContainer = Color(0xFF264047),
        onSecondaryContainer = Color(0xFFDAEBEF),

        tertiary = Color(0xFF9BC2D6),
        onTertiary = Color(0xFF142E3D),
        tertiaryContainer = Color(0xFF25404F),
        onTertiaryContainer = Color(0xFFD9EAF2),

        background = Color(0xFF0F1718),
        onBackground = Color(0xFFE9F2F3),

        surface = Color(0xFF0F1718),
        onSurface = Color(0xFFE9F2F3),
        surfaceVariant = Color(0xFF1C2729),
        onSurfaceVariant = Color(0xFFABC0C2),
        surfaceDim = Color(0xFF0A1011),
        surfaceBright = Color(0xFF263436),
        surfaceContainerLowest = Color(0xFF080E0F),
        surfaceContainerLow = Color(0xFF141E20),
        surfaceContainer = Color(0xFF1A2527),
        surfaceContainerHigh = Color(0xFF222F32),
        surfaceContainerHighest = Color(0xFF2B3A3D),
        surfaceTint = Color.Transparent,

        outline = Color(0xFF435659),
        outlineVariant = Color(0xFF2A383B),

        error = Color(0xFFE5A4A0),
        onError = Color(0xFF4A1815),
        errorContainer = Color(0xFF6B2824),
        onErrorContainer = Color(0xFFFADAD8)
    )

private val LagoonLightColorScheme =
    lightColorScheme(
        primary = Color(0xFF2F6E73),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFD5ECEE),
        onPrimaryContainer = Color(0xFF0B2E30),

        secondary = Color(0xFF466970),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFDCEBEE),
        onSecondaryContainer = Color(0xFF142B30),

        tertiary = Color(0xFF44697D),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFFD9EAF2),
        onTertiaryContainer = Color(0xFF132A38),

        background = Color(0xFFF4FAFA),
        onBackground = Color(0xFF131D1E),

        surface = Color(0xFFF4FAFA),
        onSurface = Color(0xFF131D1E),
        surfaceVariant = Color(0xFFE1ECEE),
        onSurfaceVariant = Color(0xFF485A5C),
        surfaceDim = Color(0xFFE0ECEE),
        surfaceBright = Color(0xFFF4FAFA),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFEDF5F6),
        surfaceContainer = Color(0xFFE5EFF0),
        surfaceContainerHigh = Color(0xFFDCE8EA),
        surfaceContainerHighest = Color(0xFFD3E1E3),
        surfaceTint = Color.Transparent,

        outline = Color(0xFF788B8E),
        outlineVariant = Color(0xFFCADADC),

        error = Color(0xFFBA1A1A),
        onError = Color(0xFFFFFFFF),
        errorContainer = Color(0xFFFFDAD6),
        onErrorContainer = Color(0xFF410002)
    )

// Lavender (Soft Iris & Lavender — Image 2)
private val ElectricDarkColorScheme =
    darkColorScheme(
        primary = Color(0xFFBEB2EE),
        onPrimary = Color(0xFF271D54),
        primaryContainer = Color(0xFF3A3063),
        onPrimaryContainer = Color(0xFFE5E0FA),

        secondary = Color(0xFFC4BCE0),
        onSecondary = Color(0xFF2B2545),
        secondaryContainer = Color(0xFF3C3559),
        onSecondaryContainer = Color(0xFFE8E3F7),

        tertiary = Color(0xFFCAB5E8),
        onTertiary = Color(0xFF301F4A),
        tertiaryContainer = Color(0xFF42315E),
        onTertiaryContainer = Color(0xFFECE0FA),

        background = Color(0xFF14121E),
        onBackground = Color(0xFFEEEBF7),

        surface = Color(0xFF14121E),
        onSurface = Color(0xFFEEEBF7),
        surfaceVariant = Color(0xFF231F33),
        onSurfaceVariant = Color(0xFFC0BAD4),
        surfaceDim = Color(0xFF0E0C16),
        surfaceBright = Color(0xFF2D2840),
        surfaceContainerLowest = Color(0xFF0C0A13),
        surfaceContainerLow = Color(0xFF1A1726),
        surfaceContainer = Color(0xFF201C2E),
        surfaceContainerHigh = Color(0xFF29243B),
        surfaceContainerHighest = Color(0xFF322C47),
        surfaceTint = Color.Transparent,

        outline = Color(0xFF534C6B),
        outlineVariant = Color(0xFF353047),

        error = Color(0xFFE5A4A0),
        onError = Color(0xFF4A1815),
        errorContainer = Color(0xFF6B2824),
        onErrorContainer = Color(0xFFFADAD8)
    )

private val ElectricLightColorScheme =
    lightColorScheme(
        primary = Color(0xFF5D4D99),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFE5E0FA),
        onPrimaryContainer = Color(0xFF21174A),

        secondary = Color(0xFF635A85),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFE9E4F7),
        onSecondaryContainer = Color(0xFF241E3D),

        tertiary = Color(0xFF6F5094),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFFECE0FA),
        onTertiaryContainer = Color(0xFF291645),

        background = Color(0xFFF7F5FC),
        onBackground = Color(0xFF1C1926),

        surface = Color(0xFFF7F5FC),
        onSurface = Color(0xFF1C1926),
        surfaceVariant = Color(0xFFEBE7F5),
        onSurfaceVariant = Color(0xFF524D61),
        surfaceDim = Color(0xFFE8E3F2),
        surfaceBright = Color(0xFFF7F5FC),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFF2EFFA),
        surfaceContainer = Color(0xFFECE8F6),
        surfaceContainerHigh = Color(0xFFE4DFF0),
        surfaceContainerHighest = Color(0xFFDCD6EB),
        surfaceTint = Color.Transparent,

        outline = Color(0xFF817B91),
        outlineVariant = Color(0xFFD6D0E5),

        error = Color(0xFFBA1A1A),
        onError = Color(0xFFFFFFFF),
        errorContainer = Color(0xFFFFDAD6),
        onErrorContainer = Color(0xFF410002)
    )

fun colorSchemeForPalette(palette: AppPalette, darkTheme: Boolean): ColorScheme {
    val base = when (palette) {
        AppPalette.MONOCHROME -> if (darkTheme) MonochromeDarkColorScheme else MonochromeLightColorScheme
        AppPalette.SKY -> if (darkTheme) SkyDarkColorScheme else SkyLightColorScheme
        AppPalette.INDIGO -> if (darkTheme) ModernIndigoDarkColorScheme else ModernIndigoLightColorScheme
        AppPalette.LAGOON -> if (darkTheme) LagoonDarkColorScheme else LagoonLightColorScheme
        AppPalette.MINT -> if (darkTheme) MintDarkColorScheme else MintLightColorScheme
        AppPalette.ELECTRIC -> if (darkTheme) ElectricDarkColorScheme else ElectricLightColorScheme
        AppPalette.ROSEWOOD -> if (darkTheme) RosewoodDarkColorScheme else RosewoodLightColorScheme
        AppPalette.AMBER -> if (darkTheme) AmberDarkColorScheme else AmberLightColorScheme
    }
    return if (darkTheme) {
        base.copy(
            background = Color(0xFF000000),
            surface = Color(0xFF000000),
            surfaceDim = Color(0xFF000000),
            surfaceContainerLowest = Color(0xFF000000),
        )
    } else {
        base.copy(
            background = Color(0xFFFFFFFF),
            surface = Color(0xFFFFFFFF),
            surfaceBright = Color(0xFFFFFFFF),
            surfaceContainerLowest = Color(0xFFFFFFFF),
        )
    }
}

/**
 * Keeps standard Pixel-width (~411dp) horizontal padding intact while
 * gently tightening outer margins on narrower One UI / compact displays
 * (360dp–384dp) so card proportions stay consistent across devices.
 */
@Composable
fun inChatHorizontalPadding(base: Dp = 16.dp): Dp {
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    return if (screenWidthDp in 1..384) {
        (base - 4.dp).coerceAtLeast(10.dp)
    } else {
        base
    }
}

@Immutable
data class ExtendedColors(
    val highlight: Color,
    val onHighlight: Color,
    val positive: Color,
    val positiveContainer: Color,
    val onPositiveContainer: Color,
)

private val ExpressiveLightExtended = ExtendedColors(
    highlight = Color(0xFFFC9500),
    onHighlight = Color(0xFF2B1700),
    positive = Color(0xFF1B6D3B),
    positiveContainer = Color(0xFFC3EFCF),
    onPositiveContainer = Color(0xFF00210C),
)

private val ExpressiveDarkExtended = ExtendedColors(
    highlight = Color(0xFFFFB84D),
    onHighlight = Color(0xFF2B1700),
    positive = Color(0xFF7FD9A3),
    positiveContainer = Color(0xFF0F4A28),
    onPositiveContainer = Color(0xFFC3EFCF),
)

val LocalExtendedColors = staticCompositionLocalOf { ExpressiveLightExtended }

/**
 * InChat Material 3 Expressive theme with curated palettes and Light/Dark/System mode.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun InChatTheme(
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    remember(context) {
        ThemePreferences.init(context)
        true
    }
    val themeMode by ThemePreferences.themeMode.collectAsState()
    val appPalette by ThemePreferences.appPalette.collectAsState()
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val targetColorScheme = colorSchemeForPalette(appPalette, darkTheme)
    val colorScheme = rememberAnimatedColorScheme(targetColorScheme)
    val extendedColors = if (darkTheme) ExpressiveDarkExtended else ExpressiveLightExtended

    val view = LocalView.current
    if (!view.isInEditMode) {
        DisposableEffect(view, darkTheme) {
            val activity = view.context.findActivity()
            if (activity is ComponentActivity) {
                val barStyle = if (darkTheme) {
                    SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                } else {
                    SystemBarStyle.light(
                        AndroidColor.TRANSPARENT,
                        AndroidColor.TRANSPARENT,
                    )
                }
                activity.enableEdgeToEdge(
                    statusBarStyle = barStyle,
                    navigationBarStyle = barStyle,
                )
            }
            val window = activity?.window
            if (window != null) {
                WindowCompat.setDecorFitsSystemWindows(window, false)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    window.isStatusBarContrastEnforced = false
                    window.isNavigationBarContrastEnforced = false
                }
                val insetsController = WindowCompat.getInsetsController(window, view)
                insetsController.isAppearanceLightStatusBars = !darkTheme
                insetsController.isAppearanceLightNavigationBars = !darkTheme
            }
            onDispose {}
        }
    }

    MaterialExpressiveTheme(
        colorScheme = colorScheme,
        motionScheme = MotionScheme.expressive(),
        typography = Typography
    ) {
        CompositionLocalProvider(
            LocalIndication provides PressScaleIndication,
            LocalExtendedColors provides extendedColors,
            content = content
        )
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
private fun rememberAnimatedColorScheme(target: ColorScheme): ColorScheme {
    val animSpec = remember { InChatMotion.effects<Color>(durationMillis = 320) }

    val primary by animateColorAsState(target.primary, animSpec, label = "theme_primary")
    val onPrimary by animateColorAsState(target.onPrimary, animSpec, label = "theme_onPrimary")
    val primaryContainer by animateColorAsState(target.primaryContainer, animSpec, label = "theme_primaryContainer")
    val onPrimaryContainer by animateColorAsState(target.onPrimaryContainer, animSpec, label = "theme_onPrimaryContainer")
    val secondary by animateColorAsState(target.secondary, animSpec, label = "theme_secondary")
    val onSecondary by animateColorAsState(target.onSecondary, animSpec, label = "theme_onSecondary")
    val secondaryContainer by animateColorAsState(target.secondaryContainer, animSpec, label = "theme_secondaryContainer")
    val onSecondaryContainer by animateColorAsState(target.onSecondaryContainer, animSpec, label = "theme_onSecondaryContainer")
    val tertiary by animateColorAsState(target.tertiary, animSpec, label = "theme_tertiary")
    val onTertiary by animateColorAsState(target.onTertiary, animSpec, label = "theme_onTertiary")
    val tertiaryContainer by animateColorAsState(target.tertiaryContainer, animSpec, label = "theme_tertiaryContainer")
    val onTertiaryContainer by animateColorAsState(target.onTertiaryContainer, animSpec, label = "theme_onTertiaryContainer")
    val background by animateColorAsState(target.background, animSpec, label = "theme_background")
    val onBackground by animateColorAsState(target.onBackground, animSpec, label = "theme_onBackground")
    val surface by animateColorAsState(target.surface, animSpec, label = "theme_surface")
    val onSurface by animateColorAsState(target.onSurface, animSpec, label = "theme_onSurface")
    val surfaceVariant by animateColorAsState(target.surfaceVariant, animSpec, label = "theme_surfaceVariant")
    val onSurfaceVariant by animateColorAsState(target.onSurfaceVariant, animSpec, label = "theme_onSurfaceVariant")
    val surfaceDim by animateColorAsState(target.surfaceDim, animSpec, label = "theme_surfaceDim")
    val surfaceBright by animateColorAsState(target.surfaceBright, animSpec, label = "theme_surfaceBright")
    val surfaceContainerLowest by animateColorAsState(target.surfaceContainerLowest, animSpec, label = "theme_surfaceContainerLowest")
    val surfaceContainerLow by animateColorAsState(target.surfaceContainerLow, animSpec, label = "theme_surfaceContainerLow")
    val surfaceContainer by animateColorAsState(target.surfaceContainer, animSpec, label = "theme_surfaceContainer")
    val surfaceContainerHigh by animateColorAsState(target.surfaceContainerHigh, animSpec, label = "theme_surfaceContainerHigh")
    val surfaceContainerHighest by animateColorAsState(target.surfaceContainerHighest, animSpec, label = "theme_surfaceContainerHighest")
    val inverseSurface by animateColorAsState(target.inverseSurface, animSpec, label = "theme_inverseSurface")
    val inverseOnSurface by animateColorAsState(target.inverseOnSurface, animSpec, label = "theme_inverseOnSurface")
    val inversePrimary by animateColorAsState(target.inversePrimary, animSpec, label = "theme_inversePrimary")
    val scrim by animateColorAsState(target.scrim, animSpec, label = "theme_scrim")
    val outline by animateColorAsState(target.outline, animSpec, label = "theme_outline")
    val outlineVariant by animateColorAsState(target.outlineVariant, animSpec, label = "theme_outlineVariant")
    val error by animateColorAsState(target.error, animSpec, label = "theme_error")
    val onError by animateColorAsState(target.onError, animSpec, label = "theme_onError")
    val errorContainer by animateColorAsState(target.errorContainer, animSpec, label = "theme_errorContainer")
    val onErrorContainer by animateColorAsState(target.onErrorContainer, animSpec, label = "theme_onErrorContainer")

    return target.copy(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = primaryContainer,
        onPrimaryContainer = onPrimaryContainer,
        secondary = secondary,
        onSecondary = onSecondary,
        secondaryContainer = secondaryContainer,
        onSecondaryContainer = onSecondaryContainer,
        tertiary = tertiary,
        onTertiary = onTertiary,
        tertiaryContainer = tertiaryContainer,
        onTertiaryContainer = onTertiaryContainer,
        background = background,
        onBackground = onBackground,
        surface = surface,
        onSurface = onSurface,
        surfaceVariant = surfaceVariant,
        onSurfaceVariant = onSurfaceVariant,
        surfaceDim = surfaceDim,
        surfaceBright = surfaceBright,
        surfaceContainerLowest = surfaceContainerLowest,
        surfaceContainerLow = surfaceContainerLow,
        surfaceContainer = surfaceContainer,
        surfaceContainerHigh = surfaceContainerHigh,
        surfaceContainerHighest = surfaceContainerHighest,
        inverseSurface = inverseSurface,
        inverseOnSurface = inverseOnSurface,
        inversePrimary = inversePrimary,
        scrim = scrim,
        outline = outline,
        outlineVariant = outlineVariant,
        error = error,
        onError = onError,
        errorContainer = errorContainer,
        onErrorContainer = onErrorContainer,
    )
}
