package com.ytdownloader.desktop.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Folder
import top.yukonga.miuix.kmp.icon.extended.Home
import top.yukonga.miuix.kmp.icon.extended.Info
import top.yukonga.miuix.kmp.icon.extended.Settings
import top.yukonga.miuix.kmp.icon.extended.VerticalSplit

/**
 * Window backdrop with two slow drifting light blooms.
 *
 * The motion is deliberately long (26 s per leg) and low-contrast: it should read as
 * "the surface is alive", never as something competing with the content. `animate = false`
 * keeps a static frame for the reduced-motion setting.
 */
@Composable
fun FlowingBackdrop(
    animate: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
) {
    val accent = Yt.accent
    val secondary = Color(0xFF7B5CFF)
    val phase = if (animate) {
        val transition = rememberInfiniteTransition(label = "backdrop")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 26_000, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "backdropPhase",
        ).value
    } else {
        0.5f
    }

    val dark = Yt.isDark
    val top = if (dark) Color(0xFF11141B) else Color(0xFFFBFCFE)
    val bottom = if (dark) Color(0xFF08090C) else Color(0xFFEFF1F6)
    // An 8-bit surface bands on a gradient this smooth. A fixed dither pattern breaks the
    // bands without shifting the colour, which is as close as a standard desktop swap chain
    // gets to a 10-bit surface.
    val dither = remember(dark) {
        val random = kotlin.random.Random(20261202)
        List(9000) {
            floatArrayOf(
                random.nextFloat(),
                random.nextFloat(),
                if (random.nextBoolean()) 1f else -1f,
                0.010f + random.nextFloat() * 0.014f,
            )
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawRect(Brush.verticalGradient(listOf(top, bottom)))
            val w = size.width
            val h = size.height
            val firstCenter = Offset(w * (0.12f + 0.20f * phase), h * (0.06f + 0.10f * phase))
            val firstRadius = w * 0.55f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(accent.copy(alpha = if (dark) 0.22f else 0.14f), Color.Transparent),
                    center = firstCenter,
                    radius = firstRadius,
                ),
                radius = firstRadius,
                center = firstCenter,
            )
            val secondCenter = Offset(w * (0.88f - 0.22f * phase), h * (0.72f + 0.12f * phase))
            val secondRadius = w * 0.45f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(secondary.copy(alpha = if (dark) 0.14f else 0.09f), Color.Transparent),
                    center = secondCenter,
                    radius = secondRadius,
                ),
                radius = secondRadius,
                center = secondCenter,
            )
            for (dot in dither) {
                val value = if (dot[2] > 0f) Color.White else Color.Black
                drawRect(
                    color = value.copy(alpha = dot[3]),
                    topLeft = Offset(dot[0] * w, dot[1] * h),
                    size = Size(1.4f, 1.4f),
                )
            }
        }
        content()
    }
}

private data class RailEntry(val page: Page, val label: String, val icon: ImageVector)

/**
 * Compact left rail.
 *
 * The old Miuix NavigationRail reserved a wide column for two-character labels; this one
 * is 64 dp wide, keeps the icon and a 10 sp caption stacked, and marks the active page with
 * an accent plate. The rail has its own tint so it reads as a separate surface from the
 * content, and `showLabels` collapses it to icons only.
 */
@Composable
fun SideRail(
    selected: Page,
    showLabels: Boolean,
    onSelect: (Page) -> Unit,
) {
    val entries = listOf(
        RailEntry(Page.Home, "新建", MiuixIcons.Home),
        RailEntry(Page.Queue, "队列", MiuixIcons.VerticalSplit),
        RailEntry(Page.History, "历史", MiuixIcons.Folder),
        RailEntry(Page.Favorites, "收藏", StarIcon),
        RailEntry(Page.Settings, "设置", MiuixIcons.Settings),
        RailEntry(Page.About, "关于", MiuixIcons.Info),
    )
    val railTint = Yt.railTint
    val railFade = railTint.copy(alpha = 0f)

    Box(modifier = Modifier.width(64.dp).fillMaxHeight()) {
        // One diagonal gradient instead of a DstIn mask: a mask erases the backdrop that
        // was already drawn and left a real transparent hole in the window.
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawRect(
                brush = Brush.linearGradient(
                    colors = listOf(railTint.copy(alpha = 0f), railTint.copy(alpha = railTint.alpha * 0.7f), railTint),
                    start = Offset(0f, 0f),
                    end = Offset(size.width * 0.9f, size.height * 0.55f),
                ),
                size = size,
            )
        }
        Column(
            modifier = Modifier
                .width(56.dp)
                .padding(start = 8.dp)
                .fillMaxHeight(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
        Spacer(Modifier.height(10.dp))
        // Brand mark sits in the rail with the same 20dp size and the same centre axis as
        // the navigation icons, so the whole column reads as one grid.
        Image(
            painter = painterResource("branding/mistsora-512.png"),
            contentDescription = "Mistsora",
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(8.dp)),
        )
        Spacer(Modifier.height(12.dp))

        entries.forEach { entry ->
            val active = entry.page == selected
            val interaction = remember { MutableInteractionSource() }
            val hovered by interaction.collectIsHoveredAsState()
            val tint by animateColorAsState(
                when {
                    active -> Yt.accentSoft
                    hovered -> Yt.surface
                    else -> Color.Transparent
                },
                label = "railItem",
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 2.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(tint)
                    .hoverable(interaction)
                    .clickable { onSelect(entry.page) }
                    .padding(vertical = 7.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Icon(
                    imageVector = entry.icon,
                    contentDescription = entry.label,
                    tint = if (active) Yt.accent else Yt.textSecondary,
                    modifier = Modifier.size(20.dp),
                )
                if (showLabels) {
                    Text(
                        entry.label,
                        fontSize = 10.sp,
                        color = if (active) Yt.accent else Yt.textTertiary,
                        fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
                    )
                }
            }
        }

        Spacer(Modifier.weight(1f))
        Text(
            "1.0.5",
            fontSize = 9.sp,
            color = Yt.textTertiary,
            modifier = Modifier.padding(bottom = 12.dp),
        )
        }
    }
}





/**
 * Brand lockup used in the caption bar: the app icon in a soft plate plus the wordmark.
 * A bare text label read as a placeholder next to a real application icon.
 */
@Composable
fun BrandLockup() {
    Image(
        painter = painterResource("branding/mistsora-512.png"),
        contentDescription = "Mistsora",
        contentScale = ContentScale.Crop,
        modifier = Modifier
            .size(20.dp)
            .clip(RoundedCornerShape(6.dp)),
    )
}




















