package com.ytdownloader.desktop.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * A five-point star for the 收藏 entry.
 *
 * Miuix 0.9.5 ships `Favorites` as a heart, which reads as "like" rather than "bookmark".
 * The star is drawn here as a plain [ImageVector] so no extra icon dependency is needed.
 * It is stroked rather than filled so its weight matches the other outline icons in the
 * navigation rail; the rail tints it like any other icon.
 */
val StarIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "Star",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.7f,
            strokeLineJoin = StrokeJoin.Round,
            strokeLineCap = StrokeCap.Round,
        ) {
            moveTo(12f, 3.2f)
            lineTo(14.72f, 9.05f)
            lineTo(20.94f, 9.63f)
            lineTo(16.28f, 13.92f)
            lineTo(17.62f, 20.2f)
            lineTo(12f, 16.98f)
            lineTo(6.38f, 20.2f)
            lineTo(7.72f, 13.92f)
            lineTo(3.06f, 9.63f)
            lineTo(9.28f, 9.05f)
            close()
        }
    }.build()
}
