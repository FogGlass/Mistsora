package com.ytdownloader.desktop.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.awt.GraphicsEnvironment
import java.awt.Rectangle
import java.awt.Frame

/**
 * Snap Layouts for the borderless Miuix window.
 *
 * Windows 11 only shows its own flyout when a window answers `WM_NCHITTEST` with
 * `HTMAXBUTTON`. A borderless Miuix window never does, and Miuix paints its caption
 * buttons above the content, so an invisible hover surface cannot receive the pointer.
 * The flyout is therefore opened from a caption button; the placements themselves are
 * applied through the AWT window so they behave like the system ones.
 */
enum class SnapPlacement { LeftHalf, RightHalf, TopLeft, TopRight, BottomLeft, BottomRight, Full }

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun SnapGlyphButton(modifier: Modifier = Modifier, onClick: () -> Unit) {
    var hovered by remember { mutableStateOf(false) }
    Box(
        modifier = modifier
            .size(width = 30.dp, height = 24.dp)
            .background(
                if (hovered) MiuixTheme.colorScheme.surfaceVariant else Color.Transparent,
                RoundedCornerShape(6.dp),
            )
            .onPointerEvent(PointerEventType.Enter) { hovered = true }
            .onPointerEvent(PointerEventType.Exit) { hovered = false }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(13.dp)) {
            val gap = 2.5.dp.toPx()
            val stroke = 1.3.dp.toPx()
            val cellWidth = (size.width - gap) / 2f
            val cellHeight = (size.height - gap) / 2f
            val color = Color(0xFF9AA0A6)
            for (column in 0..1) {
                for (row in 0..1) {
                    drawRoundRect(
                        color = color,
                        topLeft = Offset(column * (cellWidth + gap), row * (cellHeight + gap)),
                        size = Size(cellWidth, cellHeight),
                        cornerRadius = CornerRadius(1.5.dp.toPx()),
                        style = Stroke(width = stroke),
                    )
                }
            }
        }
    }
}

@Composable
fun SnapLayoutFlyout(
    modifier: Modifier = Modifier,
    onPick: (SnapPlacement) -> Unit,
) {
    Column(
        modifier = modifier
            .width(232.dp)
            .background(MiuixTheme.colorScheme.surface, RoundedCornerShape(16.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            "贴靠布局",
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurfaceSecondary,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SnapCell("左半屏") { onPick(SnapPlacement.LeftHalf) }
            SnapCell("右半屏") { onPick(SnapPlacement.RightHalf) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SnapCell("左上") { onPick(SnapPlacement.TopLeft) }
            SnapCell("右上") { onPick(SnapPlacement.TopRight) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SnapCell("左下") { onPick(SnapPlacement.BottomLeft) }
            SnapCell("右下") { onPick(SnapPlacement.BottomRight) }
        }
        SnapCell("全屏", wide = true) { onPick(SnapPlacement.Full) }
    }
}

@Composable
private fun SnapCell(label: String, wide: Boolean = false, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .width(if (wide) 208.dp else 34.dp * 2.94f)
            .height(34.dp)
            .background(MiuixTheme.colorScheme.surfaceVariant, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = MiuixTheme.textStyles.footnote1)
    }
}

fun applySnapPlacement(window: ComposeWindow, placement: SnapPlacement) {
    val work: Rectangle = runCatching {
        GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds
    }.getOrElse { Rectangle(0, 0, 1280, 720) }
    val halfWidth = work.width / 2
    val halfHeight = work.height / 2
    val bounds = when (placement) {
        SnapPlacement.LeftHalf -> Rectangle(work.x, work.y, halfWidth, work.height)
        SnapPlacement.RightHalf -> Rectangle(work.x + halfWidth, work.y, work.width - halfWidth, work.height)
        SnapPlacement.TopLeft -> Rectangle(work.x, work.y, halfWidth, halfHeight)
        SnapPlacement.TopRight -> Rectangle(work.x + halfWidth, work.y, work.width - halfWidth, halfHeight)
        SnapPlacement.BottomLeft -> Rectangle(work.x, work.y + halfHeight, halfWidth, work.height - halfHeight)
        SnapPlacement.BottomRight -> Rectangle(work.x + halfWidth, work.y + halfHeight, work.width - halfWidth, work.height - halfHeight)
        SnapPlacement.Full -> Rectangle(work.x, work.y, work.width, work.height)
    }
    window.extendedState = Frame.NORMAL
    window.setBounds(bounds)
    window.toFront()
}
