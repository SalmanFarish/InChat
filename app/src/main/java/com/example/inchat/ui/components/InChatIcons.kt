package com.example.inchat.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Material Symbols Rounded `content_copy` icon for consistent Material 3 Expressive copy buttons.
 */
val M3ContentCopyIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "M3ContentCopy",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.9f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) {
            // Back sheet edge (top + left)
            moveTo(15.6f, 3.8f)
            lineTo(6.5f, 3.8f)
            quadTo(4.5f, 3.8f, 4.5f, 5.8f)
            lineTo(4.5f, 16.4f)

            // Front rounded sheet
            moveTo(10.2f, 6.8f)
            lineTo(17.2f, 6.8f)
            quadTo(19.2f, 6.8f, 19.2f, 8.8f)
            lineTo(19.2f, 18.2f)
            quadTo(19.2f, 20.2f, 17.2f, 20.2f)
            lineTo(10.2f, 20.2f)
            quadTo(8.2f, 20.2f, 8.2f, 18.2f)
            lineTo(8.2f, 8.8f)
            quadTo(8.2f, 6.8f, 10.2f, 6.8f)
            close()
        }
    }.build()
}
