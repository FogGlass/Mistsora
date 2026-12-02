@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.ytdownloader.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * Mistsora 1.0.5 design tokens.
 *
 * MIUI X in spirit: layered near-black surfaces instead of one flat grey, one blue accent
 * reserved for action and state, generous radii, and hairline borders that separate cards
 * without dropping shadows everywhere. Values live here so every page reads the same set.
 */
object Yt {
    val isDark: Boolean
        @Composable get() = MiuixTheme.colorScheme.surface.luminanceValue() < 0.5f

    val bg: Color @Composable get() = if (isDark) Color(0xFF0A0B0E) else Color(0xFFF3F4F7)
    val surface: Color @Composable get() = if (isDark) Color(0x0DFFFFFF) else Color(0xB8FFFFFF)
    val raised: Color @Composable get() = if (isDark) Color(0x1AFFFFFF) else Color(0xE6FFFFFF)
    val sunken: Color @Composable get() = if (isDark) Color(0x33000000) else Color(0x10000000)
    val hairline: Color @Composable get() = if (isDark) Color(0x1FFFFFFF) else Color(0x14000000)

    val textPrimary: Color @Composable get() = if (isDark) Color(0xFFF2F3F5) else Color(0xFF12141A)
    val textSecondary: Color @Composable get() = if (isDark) Color(0xFF9AA0AC) else Color(0xFF5C6270)
    val textTertiary: Color @Composable get() = if (isDark) Color(0xFF6B7280) else Color(0xFF8A90A0)

    val accent: Color @Composable get() = MiuixTheme.colorScheme.primary
    /** Tint of the left rail; also used for the soft strip that fades it into the content. */
    val railTint: Color @Composable get() = if (isDark) Color(0xFF0C0E13).copy(alpha = 0.62f) else Color(0xFFFFFFFF).copy(alpha = 0.60f)
    val accentSoft: Color @Composable get() = accent.copy(alpha = if (isDark) 0.16f else 0.10f)
    val success: Color @Composable get() = if (isDark) Color(0xFF3DDC84) else Color(0xFF1AA85C)
    val warning: Color @Composable get() = if (isDark) Color(0xFFFFB020) else Color(0xFFC77A00)
    val danger: Color @Composable get() = if (isDark) Color(0xFFFF5A5F) else Color(0xFFD92D3A)

    val rSmall = 10.dp
    val rCard = 18.dp
    val rHero = 24.dp
    val gap = 12.dp
}

private fun Color.luminanceValue(): Float {
    fun channel(value: Float): Float =
        if (value <= 0.04045f) value / 12.92f else Math.pow(((value + 0.055f) / 1.055f).toDouble(), 2.4).toFloat()
    return 0.2126f * channel(red) + 0.7152f * channel(green) + 0.0722f * channel(blue)
}

// ---------------------------------------------------------------------------
// Shell
// ---------------------------------------------------------------------------

/** Window backdrop: a soft vertical wash rather than one flat colour. */
@Composable
fun AppBackdrop(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val top = if (Yt.isDark) Color(0xFF12151C) else Color(0xFFFAFBFD)
    val bottom = if (Yt.isDark) Color(0xFF0A0B0E) else Color(0xFFF0F1F5)
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(top, bottom))),
        content = content,
    )
}

// ---------------------------------------------------------------------------
// Cards
// ---------------------------------------------------------------------------

/**
 * Standard card. `accentEdge` paints a status stripe on the left, which is how the queue
 * separates running / paused / failed tasks without recolouring the whole card.
 */
@Composable
fun YtCard(
    modifier: Modifier = Modifier,
    padding: Dp = 18.dp,
    accentEdge: Color? = null,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    var hovered by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(Yt.rCard)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .graphicsLayer {
                val lift = if (hovered && onClick != null) 1f else 0f
                scaleX = 1f + 0.004f * lift
                scaleY = 1f + 0.004f * lift
                translationY = -2f * lift
            }
            .clip(shape)
            .background(if (hovered && onClick != null) Yt.raised else Yt.surface)
            .border(1.dp, Yt.hairline, shape)
            .then(
                if (onClick == null) {
                    Modifier
                } else {
                    Modifier
                        .onPointerEvent(PointerEventType.Enter) { hovered = true }
                        .onPointerEvent(PointerEventType.Exit) { hovered = false }
                        .clickable(onClick = onClick)
                }
            ),
    ) {
        if (accentEdge != null) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .fillMaxHeight()
                    .background(accentEdge),
            )
        }
        Column(modifier = Modifier.padding(padding), content = content)
    }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier.padding(start = 4.dp, top = 8.dp, bottom = 2.dp),
        style = MiuixTheme.textStyles.footnote1,
        color = Yt.textTertiary,
        fontWeight = FontWeight.Medium,
    )
}

@Composable
fun PageTitle(title: String, subtitle: String, trailing: (@Composable RowScope.() -> Unit)? = null) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontSize = 30.sp, fontWeight = FontWeight.SemiBold, color = Yt.textPrimary)
            Spacer(Modifier.height(4.dp))
            Text(subtitle, style = MiuixTheme.textStyles.footnote1, color = Yt.textSecondary)
        }
        if (trailing != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), content = trailing)
        }
    }
}

/** The one place a gradient is allowed: the download entry point and the About header. */
@Composable
fun HeroCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val accent = Yt.accent
    val shape = RoundedCornerShape(Yt.rHero)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(accent.copy(alpha = 0.30f), accent.copy(alpha = 0.10f), Yt.surface),
                )
            )
            .border(1.dp, accent.copy(alpha = 0.22f), shape)
            .padding(22.dp),
        content = content,
    )
}

@Composable
fun StatTile(value: String, label: String, accent: Color, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Yt.raised)
            .border(1.dp, Yt.hairline, RoundedCornerShape(14.dp))
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Text(value, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, color = accent)
        Spacer(Modifier.height(2.dp))
        Text(label, style = MiuixTheme.textStyles.footnote2, color = Yt.textSecondary)
    }
}

@Composable
fun StatusPill(text: String, color: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(7.dp))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(text, style = MiuixTheme.textStyles.footnote2, color = color, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun YtProgress(percent: Float, color: Color, modifier: Modifier = Modifier) {
    val animated by androidx.compose.animation.core.animateFloatAsState(
        targetValue = percent.coerceIn(0f, 1f),
        animationSpec = androidx.compose.animation.core.tween(420),
        label = "progress",
    )
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(Yt.sunken),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(animated)
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(Brush.horizontalGradient(listOf(color, color.copy(alpha = 0.75f)))),
        )
    }
}

@Composable
fun EmptyState(
    title: String,
    description: String,
    modifier: Modifier = Modifier,
    glyph: String = "◦",
    action: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Yt.rCard))
            .background(Yt.surface)
            .border(1.dp, Yt.hairline, RoundedCornerShape(Yt.rCard))
            .padding(vertical = 34.dp, horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Yt.accentSoft),
            contentAlignment = Alignment.Center,
        ) {
            Text(glyph, fontSize = 20.sp, color = Yt.accent)
        }
        Spacer(Modifier.height(12.dp))
        Text(title, style = MiuixTheme.textStyles.title3, color = Yt.textPrimary)
        Spacer(Modifier.height(4.dp))
        Text(
            description,
            style = MiuixTheme.textStyles.footnote1,
            color = Yt.textSecondary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (action != null) {
            Spacer(Modifier.height(14.dp))
            action()
        }
    }
}

@Composable
fun SettingsGroup(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        SectionLabel(title)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(Yt.rCard))
                .background(Yt.surface)
                .border(1.dp, Yt.hairline, RoundedCornerShape(Yt.rCard))
                .padding(horizontal = 18.dp, vertical = 6.dp),
            content = content,
        )
    }
}

@Composable
fun SettingRow(title: String, subtitle: String? = null, trailing: @Composable (() -> Unit)? = null) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MiuixTheme.textStyles.body2, color = Yt.textPrimary)
            if (subtitle != null) {
                Spacer(Modifier.height(2.dp))
                Text(
                    subtitle,
                    style = MiuixTheme.textStyles.footnote2,
                    color = Yt.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(12.dp))
            trailing()
        }
    }
}

@Composable
fun RowDivider() {
    Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(Yt.hairline))
}

/**
 * Liquid-glass surface: translucent gradient, bright top rim and a soft outer shadow.
 *
 * This is the visual half of the iOS/macOS "glass" look. A true backdrop blur needs to
 * sample what is drawn behind the node, which plain Compose cannot do; the layered rim and
 * tint are what reads as glass at this size.
 */
@Composable
fun Modifier.glassSurface(radius: Dp = 16.dp, strong: Boolean = false): Modifier {
    val shape = RoundedCornerShape(radius)
    val dark = Yt.isDark
    val bodyTop = if (dark) (if (strong) 0.05f else 0.04f) else 0.30f
    val bodyBottom = if (dark) 0.01f else 0.16f
    return this
        .shadow(if (dark) 20.dp else 12.dp, shape, clip = false)
        .clip(shape)
        .background(
            Brush.verticalGradient(
                listOf(
                    Color.White.copy(alpha = bodyTop),
                    Color.White.copy(alpha = bodyBottom),
                ),
            ),
        )
        // Refraction: a bright rim where light enters (top-left) fading to nothing, plus a
        // faint counter-rim bottom-right.
        .border(
            width = 1.2.dp,
            brush = Brush.linearGradient(
                0f to Color.White.copy(alpha = 0.95f),
                0.35f to Color.White.copy(alpha = if (dark) 0.10f else 0.25f),
                0.7f to Color.White.copy(alpha = if (dark) 0.04f else 0.12f),
                1f to Color.White.copy(alpha = if (dark) 0.22f else 0.5f),
            ),
            shape = shape,
        )
        // Chromatic dispersion: two 1px fringes pulled apart, cool on one edge and warm on
        // the other, which is what sells "glass" at a glance.
        .border(
            width = 1.dp,
            brush = Brush.linearGradient(
                0f to Color(0xFF19E3FF).copy(alpha = 0.95f),
                0.5f to Color.Transparent,
                1f to Color(0xFFFF2FA0).copy(alpha = 0.90f),
            ),
            shape = RoundedCornerShape(radius),
        )
}



