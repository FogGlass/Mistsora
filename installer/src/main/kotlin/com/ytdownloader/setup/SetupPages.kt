package com.ytdownloader.setup

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * Installer design tokens.
 *
 * Mirrors the application's 1.0.5 tokens so the setup and uninstall windows read as part
 * of the same product: translucent cards over one gradient, a single blue accent, hairline
 * borders and the same radii.
 */
private object Sd {
    val isDark: Boolean
        @Composable get() = MiuixTheme.colorScheme.surface.luminance() < 0.5f

    val surface: Color @Composable get() = if (isDark) Color(0x0DFFFFFF) else Color(0xB8FFFFFF)
    val raised: Color @Composable get() = if (isDark) Color(0x1AFFFFFF) else Color(0xE6FFFFFF)
    val sunken: Color @Composable get() = if (isDark) Color(0x33000000) else Color(0x10000000)
    val hairline: Color @Composable get() = if (isDark) Color(0x1FFFFFFF) else Color(0x14000000)
    val textPrimary: Color @Composable get() = if (isDark) Color(0xFFF2F3F5) else Color(0xFF12141A)
    val textSecondary: Color @Composable get() = if (isDark) Color(0xFF9AA0AC) else Color(0xFF5C6270)
    val textTertiary: Color @Composable get() = if (isDark) Color(0xFF6B7280) else Color(0xFF8A90A0)
    val accent: Color @Composable get() = MiuixTheme.colorScheme.primary
    val success: Color @Composable get() = if (isDark) Color(0xFF3DDC84) else Color(0xFF1AA85C)
    val warning: Color @Composable get() = if (isDark) Color(0xFFFFB020) else Color(0xFFC77A00)
    val danger: Color @Composable get() = if (isDark) Color(0xFFFF5A5F) else Color(0xFFD92D3A)
}

private fun Color.luminance(): Float {
    fun channel(value: Float): Float =
        if (value <= 0.04045f) value / 12.92f
        else Math.pow(((value + 0.055f) / 1.055f).toDouble(), 2.4).toFloat()
    return 0.2126f * channel(red) + 0.7152f * channel(green) + 0.0722f * channel(blue)
}

@Composable
private fun SetupCard(modifier: Modifier = Modifier, padding: Int = 18, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Sd.surface)
            .border(1.dp, Sd.hairline, RoundedCornerShape(18.dp))
            .padding(padding.dp),
        content = content,
    )
}

@Composable
private fun SetupHero(content: @Composable ColumnScope.() -> Unit) {
    val accent = Sd.accent
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(
                Brush.linearGradient(
                    listOf(accent.copy(alpha = 0.30f), accent.copy(alpha = 0.10f), Sd.surface),
                )
            )
            .border(1.dp, accent.copy(alpha = 0.22f), RoundedCornerShape(24.dp))
            .padding(22.dp),
        content = content,
    )
}

@Composable
private fun PageHeading(title: String, subtitle: String) {
    Column {
        Text(title, fontSize = 26.sp, fontWeight = FontWeight.SemiBold, color = Sd.textPrimary)
        Spacer(Modifier.height(4.dp))
        Text(subtitle, style = MiuixTheme.textStyles.footnote1, color = Sd.textSecondary)
    }
}

@Composable
private fun BulletRow(text: String) {
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(
            modifier = Modifier
                .padding(top = 6.dp)
                .size(5.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(Sd.accent),
        )
        Text(text, style = MiuixTheme.textStyles.body2, color = Sd.textSecondary)
    }
}

@Composable
private fun SwitchLine(label: String, detail: String? = null, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(label, style = MiuixTheme.textStyles.body2, color = Sd.textPrimary)
            if (detail != null) {
                Spacer(Modifier.height(2.dp))
                Text(detail, style = MiuixTheme.textStyles.footnote2, color = Sd.textTertiary)
            }
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

@Composable
private fun Hairline() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(Sd.hairline))
}

@Composable
private fun BottomBar(content: @Composable () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        content()
    }
}

// ---------------------------------------------------------------------------
// Installer pages
// ---------------------------------------------------------------------------

@Composable
internal fun ColumnScope.WelcomePage(version: String, onAccept: () -> Unit, onExit: () -> Unit) {
    SetupHero {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(15.dp))
                    .background(Sd.accent.copy(alpha = 0.22f)),
                contentAlignment = Alignment.Center,
            ) {
                Text("▶", fontSize = 20.sp, color = Sd.accent)
            }
            Spacer(Modifier.width(14.dp))
            Column {
                Text("Mistsora", fontSize = 24.sp, fontWeight = FontWeight.SemiBold, color = Sd.textPrimary)
                Text("Open-source Media Downloader · $version", style = MiuixTheme.textStyles.footnote1, color = Sd.textSecondary)
            }
        }
    }

    Spacer(Modifier.height(12.dp))
    SetupCard {
        Text("许可与说明", style = MiuixTheme.textStyles.title3, color = Sd.textPrimary)
        Spacer(Modifier.height(10.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            BulletRow("本程序基于 yt-dlp 与 FFmpeg，仅用于下载你有权保存的内容，请遵守当地法律与平台条款。")
            BulletRow("安装会写入程序文件与内置运行库、可选的开始菜单/桌面快捷方式，以及当前用户的卸载信息。")
            BulletRow("你的设置与下载保存在安装目录的 data 文件夹；升级安装不会覆盖或删除它们。")
            BulletRow("本软件使用了 MiSans 字体（版权归小米科技），字体文件未做修改，使用须遵守 MiSans 字体许可协议。")
        }
    }

    Spacer(Modifier.weight(1f))
    BottomBar {
        Spacer(Modifier.weight(1f))
        Button(onClick = onExit) { Text("退出") }
        Button(onClick = onAccept) { Text("同意并继续") }
    }
}

@Composable
internal fun ColumnScope.DirectoryPage(
    dir: String,
    onDir: (String) -> Unit,
    message: String?,
    onDefault: () -> Unit,
    onBrowse: () -> Unit,
    onNext: () -> Unit,
) {
    PageHeading("选择安装位置", "程序文件会放在这里，data 子目录保存设置与下载。")
    Spacer(Modifier.height(14.dp))
    SetupCard {
        TextField(
            value = dir,
            onValueChange = onDir,
            label = "安装目录",
            useLabelAsPlaceholder = true,
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = onBrowse) { Text("浏览…") }
            Button(onClick = onDefault) { Text("使用默认位置") }
        }
        message?.let {
            Spacer(Modifier.height(10.dp))
            Text(it, style = MiuixTheme.textStyles.footnote1, color = Sd.danger)
        }
    }
    Spacer(Modifier.weight(1f))
    BottomBar {
        Spacer(Modifier.weight(1f))
        Button(onClick = onNext) { Text("下一步") }
    }
}

@Composable
internal fun ColumnScope.OptionsPage(
    dir: String,
    payloadBytes: Long,
    payloadFiles: Int,
    startMenu: Boolean,
    desktop: Boolean,
    launchAfter: Boolean,
    onStartMenu: (Boolean) -> Unit,
    onDesktop: (Boolean) -> Unit,
    onLaunchAfter: (Boolean) -> Unit,
    onBack: () -> Unit,
    onInstall: () -> Unit,
) {
    PageHeading("准备安装", "确认安装位置与附加选项。")
    Spacer(Modifier.height(14.dp))
    SetupCard {
        Text("安装到", style = MiuixTheme.textStyles.footnote2, color = Sd.textTertiary)
        Spacer(Modifier.height(4.dp))
        Text(dir, style = MiuixTheme.textStyles.body2, color = Sd.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(10.dp))
        Hairline()
        Spacer(Modifier.height(10.dp))
        Text(
            "共 $payloadFiles 个文件，约 ${human(payloadBytes)}",
            style = MiuixTheme.textStyles.footnote1,
            color = Sd.textSecondary,
        )
    }
    Spacer(Modifier.height(12.dp))
    SetupCard {
        SwitchLine("创建开始菜单快捷方式", null, startMenu, onChange = onStartMenu)
        Hairline()
        SwitchLine("创建桌面快捷方式", null, desktop, onChange = onDesktop)
        Hairline()
        SwitchLine("安装完成后启动", null, launchAfter, onChange = onLaunchAfter)
    }
    Spacer(Modifier.weight(1f))
    BottomBar {
        Button(onClick = onBack) { Text("上一步") }
        Spacer(Modifier.weight(1f))
        Button(onClick = onInstall) { Text("开始安装") }
    }
}

@Composable
internal fun ColumnScope.UninstallPage(
    dir: String,
    removeAppData: Boolean,
    removeDownloads: Boolean,
    onRemoveAppData: (Boolean) -> Unit,
    onRemoveDownloads: (Boolean) -> Unit,
    onCancel: () -> Unit,
    onUninstall: () -> Unit,
) {
    PageHeading("卸载 Mistsora", "卸载只会移除程序文件，用户数据默认保留。")
    Spacer(Modifier.height(14.dp))
    SetupCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(Sd.warning.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Text("!", fontSize = 16.sp, color = Sd.warning)
            }
            Spacer(Modifier.width(12.dp))
            Text(dir, style = MiuixTheme.textStyles.footnote1, color = Sd.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
    Spacer(Modifier.height(12.dp))
    SetupCard {
        SwitchLine(
            "同时删除应用数据",
            "设置、历史、收藏、日志与缓存",
            removeAppData,
            onChange = onRemoveAppData,
        )
        Hairline()
        SwitchLine(
            "同时删除已下载的视频",
            "仅限安装目录下的 data\\downloads",
            removeDownloads,
            onChange = onRemoveDownloads,
        )
    }
    Spacer(Modifier.weight(1f))
    BottomBar {
        Button(onClick = onCancel) { Text("取消") }
        Spacer(Modifier.weight(1f))
        Button(onClick = onUninstall) { Text("开始卸载") }
    }
}

@Composable
internal fun ColumnScope.RunningPage(progress: SetupProgress, mode: String, onCancel: () -> Unit) {
    val uninstall = mode == "uninstall"
    PageHeading(if (uninstall) "正在卸载" else "正在安装", if (uninstall) "正在移除程序文件…" else "正在写入程序文件…")
    Spacer(Modifier.height(14.dp))
    SetupCard {
        val animated by animateFloatAsState(progress.percent.toFloat().coerceIn(0f, 1f), label = "setupProgress")
        Text(
            "${(progress.percent * 100).toInt()}%",
            fontSize = 30.sp,
            fontWeight = FontWeight.SemiBold,
            color = Sd.textPrimary,
        )
        Spacer(Modifier.height(10.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(Sd.sunken),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(animated)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(4.dp))
                    .background(Brush.horizontalGradient(listOf(Sd.accent, Sd.accent.copy(alpha = 0.7f)))),
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            progress.detail.ifBlank { "请稍候…" },
            style = MiuixTheme.textStyles.footnote2,
            color = Sd.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
    Spacer(Modifier.height(12.dp))
    SetupCard {
        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
            progress.steps.forEach { step ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(
                        modifier = Modifier
                            .size(18.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(
                                when (step.state) {
                                    "done" -> Sd.success.copy(alpha = 0.18f)
                                    "active" -> Sd.accent.copy(alpha = 0.18f)
                                    "failed" -> Sd.danger.copy(alpha = 0.18f)
                                    else -> Sd.sunken
                                }
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            when (step.state) {
                                "done" -> "✓"
                                "active" -> "•"
                                "failed" -> "✕"
                                else -> "·"
                            },
                            fontSize = 10.sp,
                            color = when (step.state) {
                                "done" -> Sd.success
                                "active" -> Sd.accent
                                "failed" -> Sd.danger
                                else -> Sd.textTertiary
                            },
                        )
                    }
                    Text(
                        step.label,
                        style = MiuixTheme.textStyles.body2,
                        color = if (step.state == "pending") Sd.textTertiary else Sd.textPrimary,
                    )
                }
            }
        }
    }
    Spacer(Modifier.weight(1f))
    BottomBar {
        Spacer(Modifier.weight(1f))
        Button(onClick = onCancel) { Text("取消") }
    }
}

@Composable
internal fun ColumnScope.DonePage(
    finished: SetupFinished?,
    message: String?,
    uninstallMode: Boolean,
    onOpen: () -> Unit,
    onLaunch: () -> Unit,
    onClose: () -> Unit,
) {
    val ok = finished?.ok == true
    val tint = if (ok) Sd.success else Sd.danger
    val title = when {
        !ok -> if (uninstallMode) "卸载未完成" else "安装未完成"
        uninstallMode -> "卸载完成"
        else -> "安装完成"
    }
    SetupHero {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(15.dp))
                    .background(tint.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center,
            ) {
                Text(if (ok) "✓" else "✕", fontSize = 22.sp, color = tint)
            }
            Spacer(Modifier.width(14.dp))
            Column {
                Text(title, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = Sd.textPrimary)
                Text(
                    finished?.error ?: message ?: if (ok) "可以开始使用了。" else "请查看下方信息。",
                    style = MiuixTheme.textStyles.footnote1,
                    color = Sd.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
    Spacer(Modifier.height(12.dp))
    SetupCard {
        finished?.installDir?.let {
            Text("位置", style = MiuixTheme.textStyles.footnote2, color = Sd.textTertiary)
            Spacer(Modifier.height(4.dp))
            Text(it, style = MiuixTheme.textStyles.body2, color = Sd.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        finished?.detail?.takeIf { it.isNotBlank() }?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, style = MiuixTheme.textStyles.footnote2, color = Sd.textSecondary, maxLines = 4, overflow = TextOverflow.Ellipsis)
        }
        if (ok && uninstallMode) {
            Spacer(Modifier.height(8.dp))
            Text(
                "应用数据：${if (finished?.appDataKept == true) "已保留" else "已删除"}　下载文件：${if (finished?.downloadsKept == true) "已保留" else "已删除"}",
                style = MiuixTheme.textStyles.footnote2,
                color = Sd.textSecondary,
            )
        }
    }
    Spacer(Modifier.weight(1f))
    BottomBar {
        if (ok && !uninstallMode) {
            Button(onClick = onOpen) { Text("打开文件夹") }
            Button(onClick = onLaunch) { Text("启动应用") }
        }
        Spacer(Modifier.weight(1f))
        Button(onClick = onClose) { Text("完成") }
    }
}

/**
 * Animated backdrop for the setup windows.
 *
 * The installer is the first thing a new user sees, so it gets the same drifting light
 * blooms as the application instead of a flat fill. 22 s per leg keeps it slow enough to
 * read as ambience rather than animation.
 */
@Composable
internal fun SetupBackdrop(content: @Composable () -> Unit) {
    val accent = Sd.accent
    val secondary = Color(0xFF7B5CFF)
    val dark = Sd.isDark
    val transition = rememberInfiniteTransition(label = "setupBackdrop")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 22_000, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "setupPhase",
    )
    val top = if (dark) Color(0xFF12151C) else Color(0xFFFBFCFE)
    val bottom = if (dark) Color(0xFF08090C) else Color(0xFFEFF1F6)
    Box(modifier = Modifier.fillMaxSize()) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawRect(Brush.verticalGradient(listOf(top, bottom)))
            val w = size.width
            val h = size.height
            val firstCenter = Offset(w * (0.18f + 0.18f * phase), h * (0.05f + 0.08f * phase))
            val firstRadius = w * 0.65f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(accent.copy(alpha = if (dark) 0.24f else 0.16f), Color.Transparent),
                    center = firstCenter,
                    radius = firstRadius,
                ),
                radius = firstRadius,
                center = firstCenter,
            )
            val secondCenter = Offset(w * (0.85f - 0.18f * phase), h * (0.70f + 0.10f * phase))
            val secondRadius = w * 0.55f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(secondary.copy(alpha = if (dark) 0.16f else 0.10f), Color.Transparent),
                    center = secondCenter,
                    radius = secondRadius,
                ),
                radius = secondRadius,
                center = secondCenter,
            )
        }
        content()
    }
}


