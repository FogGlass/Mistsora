package com.ytdownloader.desktop.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.loadImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ytdownloader.desktop.AppState
import com.ytdownloader.desktop.model.AdvancedSettings
import com.ytdownloader.desktop.model.AppSettings
import com.ytdownloader.desktop.model.AppearanceSettings
import com.ytdownloader.desktop.model.CookieSettings
import com.ytdownloader.desktop.model.DownloadRequest
import com.ytdownloader.desktop.model.DownloadSettings
import com.ytdownloader.desktop.model.DownloadTask
import com.ytdownloader.desktop.model.FavoriteEntry
import com.ytdownloader.desktop.model.FormatOption
import com.ytdownloader.desktop.model.FormatSelection
import com.ytdownloader.desktop.model.GeneralSettings
import com.ytdownloader.desktop.model.HistoryEntry
import com.ytdownloader.desktop.model.LimitSettings
import com.ytdownloader.desktop.model.MediaProbe
import com.ytdownloader.desktop.model.NetworkSettings
import com.ytdownloader.desktop.model.RuntimeStatus
import com.ytdownloader.desktop.model.YoutubeSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.CloudFill
import top.yukonga.miuix.kmp.icon.extended.Download
import top.yukonga.miuix.kmp.icon.extended.Lock
import top.yukonga.miuix.kmp.icon.extended.Play
import top.yukonga.miuix.kmp.icon.extended.Settings
import top.yukonga.miuix.kmp.icon.extended.Theme
import top.yukonga.miuix.kmp.icon.extended.Tune
import top.yukonga.miuix.kmp.theme.MiuixTheme

enum class Page { Home, Queue, History, Favorites, Settings, About }

// ---------------------------------------------------------------------------
// New download
// ---------------------------------------------------------------------------

@Composable
fun HomePage(appState: AppState, onOpenQueue: () -> Unit) {
    val settings by appState.settings.collectAsState()
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var probe by remember { mutableStateOf<MediaProbe?>(null) }
    var selectedId by remember { mutableStateOf<String?>(null) }
    var excluded by remember { mutableStateOf<Set<String>>(emptySet()) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val focusRequester = remember { FocusRequester() }
    val pendingUrl by appState.pendingUrl.collectAsState()
    val focusUrlRequests by appState.focusUrlRequests.collectAsState()
    val submitRequests by appState.submitRequests.collectAsState()

    fun parse() {
        val source = text.trim()
        if (source.isEmpty() || busy) return
        busy = true
        error = null
        message = null
        probe = null
        scope.launch {
            try {
                val valid = appState.validateUrls(source).filter { it.valid }
                if (valid.isEmpty()) {
                    error = appState.validateUrls(source).firstOrNull()?.reason ?: "没有识别到有效的视频链接"
                    return@launch
                }
                val first = valid.first()
                val result = appState.probe(first.url, first.playlist)
                probe = result
                selectedId = result.options.firstOrNull { it.recommended }?.id ?: result.options.firstOrNull()?.id
                excluded = emptySet()
                message = if (result.kind == "video") {
                    "已解析 ${result.formats.size} 个可用格式"
                } else {
                    "已解析 ${result.entries.size} 个条目"
                }
            } catch (failure: Throwable) {
                error = failure.message ?: "解析失败"
            } finally {
                busy = false
            }
        }
    }

    fun start() {
        val current = probe ?: return
        val option = current.options.firstOrNull { it.id == selectedId }
            ?: current.options.firstOrNull { it.recommended }
            ?: current.options.firstOrNull()
        if (current.kind == "video" && option == null) {
            error = "请选择一个可用格式"
            return
        }
        scope.launch {
            try {
                val requests = if (current.kind == "video") {
                    listOf(
                        DownloadRequest(
                            url = current.webpageUrl,
                            selection = option?.let(::toSelection),
                            titleHint = current.title,
                            thumbnailHint = current.thumbnail,
                            uploaderHint = current.uploader,
                            durationHint = current.duration,
                        ),
                    )
                } else {
                    current.entries.filter { it.url !in excluded }.map { entry ->
                        DownloadRequest(
                            url = entry.url,
                            titleHint = entry.title,
                            thumbnailHint = entry.thumbnail,
                            uploaderHint = entry.uploader,
                            durationHint = entry.duration,
                        )
                    }
                }
                if (requests.isEmpty()) {
                    error = "没有选中任何条目"
                    return@launch
                }
                val result = appState.enqueue(requests)
                message = "已加入 ${result.queued} 个下载任务"
                onOpenQueue()
            } catch (failure: Throwable) {
                error = failure.message ?: "加入队列失败"
            }
        }
    }

    LaunchedEffect(pendingUrl) {
        pendingUrl?.let {
            text = it
            error = null
            appState.consumePendingUrl()
        }
    }
    LaunchedEffect(focusUrlRequests) {
        if (focusUrlRequests > 0) runCatching { focusRequester.requestFocus() }
    }
    LaunchedEffect(submitRequests) { if (submitRequests > 0) parse() }

    Box(modifier = Modifier.fillMaxSize()) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 26.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 22.dp),
    ) {
        item {
            PageTitle("新建下载", "粘贴链接 → 解析 → 选择格式 → 开始下载")
        }

        item {
            HeroCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("下载链接", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = Yt.textPrimary)
                        Spacer(Modifier.height(3.dp))
                        Text(
                            "支持 YouTube 视频、播放列表、频道与直链",
                            style = MiuixTheme.textStyles.footnote2,
                            color = Yt.textSecondary,
                        )
                    }
                }
                Spacer(Modifier.height(14.dp))
                TextField(
                    value = text,
                    onValueChange = {
                        text = it
                        error = null
                    },
                    label = "https://…",
                    useLabelAsPlaceholder = true,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
                )
                Spacer(Modifier.height(12.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Button(onClick = ::parse, enabled = !busy) {
                        Text(if (busy) "解析中…" else "解析")
                    }
                    if (settings != null) {
                        Text(
                            "输出到 ${settings?.downloads?.outputDir.orEmpty().substringAfterLast('\\')}",
                            style = MiuixTheme.textStyles.footnote2,
                            color = Yt.textTertiary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        error?.let { item { NoticeCard(it, Yt.danger) } }
        message?.let { item { NoticeCard(it, Yt.success) } }

        val current = probe
        if (current == null) {
            item {
                EmptyState(
                    title = if (busy) "正在解析链接…" else "等待链接",
                    description = if (busy) {
                        "正在调用 yt-dlp 读取可用格式，通常需要几秒。"
                    } else {
                        "在上方粘贴链接后点击「解析」。也可以把链接直接拖进窗口，或按 Ctrl+Enter。"
                    },
                    glyph = if (busy) "…" else "↓",
                )
            }
        } else if (current.kind == "video") {
            item { MediaHeaderCard(current) }
            item { SectionLabel("可用格式 · ${current.options.size}") }
            items(current.options, key = { it.id }) { option ->
                FormatRow(
                    option = option,
                    selected = option.id == selectedId,
                    onClick = { selectedId = option.id },
                )
            }
        } else {
            item { MediaHeaderCard(current) }
            item { SectionLabel("播放列表 · ${current.entries.size} 个条目") }
            items(current.entries, key = { it.url }) { entry ->
                PlaylistRow(
                    title = entry.title,
                    subtitle = listOfNotNull(entry.uploader, durationLabel(entry.duration)).joinToString(" · "),
                    included = entry.url !in excluded,
                    onToggle = {
                        excluded = if (entry.url in excluded) excluded - entry.url else excluded + entry.url
                    },
                )
            }
        }
    }

    // Floating actions: the primary verbs stay reachable without scrolling to the end.
    val media = probe
    if (media != null) {
        Column(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 28.dp, bottom = 22.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Destination can be changed right before the download starts.
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(Yt.raised)
                    .border(1.dp, Yt.hairline, RoundedCornerShape(14.dp))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "保存到 " + settings?.downloads?.outputDir.orEmpty().substringAfterLast('\\')
                        .ifBlank { "下载" },
                    style = MiuixTheme.textStyles.footnote2,
                    color = Yt.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 260.dp),
                )
                Button(onClick = {
                    val current = settings?.downloads?.outputDir.orEmpty()
                    scope.launch(Dispatchers.IO) {
                        val picked = NativePicker.pickDirectory("选择下载目录", current)
                        if (picked != null) withContext(Dispatchers.Main) { appState.setOutputDir(picked) }
                    }
                }) { Text("选择") }
            }
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(Yt.raised)
                    .border(1.dp, Yt.hairline, RoundedCornerShape(16.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (media.kind == "playlist") {
                    Button(onClick = { excluded = emptySet() }) { Text("全选") }
                    Button(onClick = ::start) { Text("下载选中条目") }
                } else {
                    Button(onClick = { appState.addFavorite(media) }) { Text("收藏") }
                    Button(onClick = ::parse) { Text("重新解析") }
                    Button(onClick = ::start, enabled = !busy) {
                        Text(if (busy) "下载中…" else "开始下载")
                    }
                }
            }
        }
    }
    }
}

@Composable
private fun NoticeCard(text: String, color: Color) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(color.copy(alpha = 0.12f))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(10.dp))
        Text(text, style = MiuixTheme.textStyles.footnote1, color = color)
    }
}

@Composable
private fun MediaHeaderCard(probe: MediaProbe) {
    YtCard {
        Row(verticalAlignment = Alignment.Top) {
            RemoteThumbnail(
                probe.thumbnail ?: probe.id.takeIf { it.isNotBlank() }
                    ?.let { "https://i.ytimg.com/vi/$it/hqdefault.jpg" },
            )
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
        Text(
            probe.title.ifBlank { probe.webpageUrl },
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            color = Yt.textPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            probe.uploader?.let { StatusPill(it, Yt.accent) }
            durationLabel(probe.duration)?.let { StatusPill(it, Yt.textSecondary) }
            if (probe.isLive) StatusPill("直播", Yt.danger)
            StatusPill(if (probe.kind == "video") "视频" else "播放列表", Yt.textSecondary)
        }
        if (!probe.description.isNullOrBlank()) {
            Spacer(Modifier.height(10.dp))
            Text(
                probe.description.orEmpty().replace('\n', ' '),
                style = MiuixTheme.textStyles.footnote1,
                color = Yt.textSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
            }
        }
    }
}

/** 16:9 thumbnail; silently degrades to an empty plate when it cannot be fetched. */
@Composable
private fun RemoteThumbnail(url: String?) {
    var bitmap by remember(url) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(url) {
        if (url.isNullOrBlank()) return@LaunchedEffect
        bitmap = runCatching {
            withContext(Dispatchers.IO) {
                java.net.URL(url).openStream().use { loadImageBitmap(it) }
            }
        }.getOrNull()
    }
    Box(
        modifier = Modifier
            .width(176.dp)
            .height(99.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Yt.sunken),
        contentAlignment = Alignment.Center,
    ) {
        val image = bitmap
        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text("无缩略图", style = MiuixTheme.textStyles.footnote2, color = Yt.textTertiary)
        }
    }
}

@Composable
private fun FormatRow(option: FormatOption, selected: Boolean, onClick: () -> Unit) {
    val accent = Yt.accent
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(36.dp))
            .background(if (selected) Yt.accentSoft else Yt.surface)
            .border(2.dp, if (selected) accent.copy(alpha = 0.6f) else Yt.hairline, RoundedCornerShape(36.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(18.dp)
                .clip(CircleShape)
                .background(if (selected) accent else Color.Transparent)
                .border(1.5.dp, if (selected) accent else Yt.textTertiary, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) Text("✓", fontSize = 10.sp, color = Color.White)
        }
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(option.label, style = MiuixTheme.textStyles.body2, color = Yt.textPrimary)
                if (option.recommended) {
                    Spacer(Modifier.width(8.dp))
                    StatusPill("推荐", accent)
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                option.detail,
                style = MiuixTheme.textStyles.footnote2,
                color = Yt.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        option.sizeBytes?.let {
            Text(bytesLabel(it), style = MiuixTheme.textStyles.footnote2, color = Yt.textTertiary)
        }
    }
}

@Composable
private fun PlaylistRow(title: String, subtitle: String, included: Boolean, onToggle: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Yt.surface)
            .border(1.dp, Yt.hairline, RoundedCornerShape(14.dp))
            .clickable(onClick = onToggle)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(18.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(if (included) Yt.accent else Color.Transparent)
                .border(1.5.dp, if (included) Yt.accent else Yt.textTertiary, RoundedCornerShape(5.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (included) Text("✓", fontSize = 10.sp, color = Color.White)
        }
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MiuixTheme.textStyles.body2, color = Yt.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank()) {
                Text(subtitle, style = MiuixTheme.textStyles.footnote2, color = Yt.textSecondary, maxLines = 1)
            }
        }
    }
}

@Composable
private fun ActionBar(
    primary: String,
    onPrimary: () -> Unit,
    secondary: String,
    onSecondary: () -> Unit,
    tertiary: String,
    onTertiary: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Button(onClick = onPrimary) { Text(primary) }
        Button(onClick = onSecondary) { Text(secondary) }
        Spacer(Modifier.weight(1f))
        Button(onClick = onTertiary) { Text(tertiary) }
    }
}

private fun toSelection(option: FormatOption): FormatSelection = FormatSelection(
    kind = option.kind,
    label = option.label,
    container = option.container,
    videoFormatId = option.videoFormatId,
    audioFormatId = option.audioFormatId,
    singleFormatId = option.singleFormatId,
    height = option.height,
    fps = option.fps,
    videoCodec = option.videoCodec,
    audioCodec = option.audioCodec,
    hdr = option.hdr,
    sizeBytes = option.sizeBytes,
    mode = if (option.singleFormatId != null) "single" else "video+audio",
)

// ---------------------------------------------------------------------------
// Queue
// ---------------------------------------------------------------------------

@Composable
fun QueuePage(appState: AppState) {
    val summary by appState.summary.collectAsState()
    val tasks by appState.tasks.collectAsState()

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 26.dp, vertical = 22.dp)) {
        PageTitle(
            "下载队列",
            "任务状态由 Rust 后端实时推送",
            trailing = {
                Button(onClick = appState::refreshTasks) { Text("刷新") }
                Button(onClick = { appState.clearFinished(false) }) { Text("清理已完成") }
            },
        )
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            StatTile(summary.total.toString(), "总任务", Yt.textPrimary, Modifier.weight(1f))
            StatTile(summary.active.toString(), "进行中", Yt.accent, Modifier.weight(1f))
            StatTile(summary.completed.toString(), "已完成", Yt.success, Modifier.weight(1f))
            StatTile(summary.failed.toString(), "失败", Yt.danger, Modifier.weight(1f))
        }
        Spacer(Modifier.height(14.dp))
        if (tasks.isEmpty()) {
            EmptyState("队列为空", "在「新建下载」里解析链接并开始下载，任务会出现在这里。", glyph = "≡")
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(tasks, key = { it.id }) { task -> TaskCard(task, appState) }
            }
        }
    }
}

@Composable
private fun stateColor(state: String): Color = when (state) {
    "downloading", "merging", "probing" -> Yt.accent
    "completed" -> Yt.success
    "failed" -> Yt.danger
    "paused" -> Yt.warning
    else -> Yt.textTertiary
}

@Composable
private fun TaskCard(task: DownloadTask, appState: AppState) {
    val color = stateColor(task.state)
    YtCard(accentEdge = color, padding = 16.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    task.title.ifBlank { task.url },
                    style = MiuixTheme.textStyles.body1,
                    color = Yt.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    StatusPill(stateLabel(task.state), color)
                    Text(
                        buildString {
                            // A finished task always reads 100%, even if the last fragment
                            // event was dropped before the completion callback. Speed and
                            // byte counts are dropped too: once the bar is full they only
                            // repeat it, and the file size lives in the history page.
                            if (task.state == "completed") {
                                append("100%")
                            } else {
                                append("${task.progress.percent.toInt()}%")
                                task.progress.speed?.takeIf { it > 0 }?.let { append(" · ${speedLabel(it)}") }
                                task.progress.downloadedBytes.takeIf { it > 0 }?.let { append(" · ${bytesLabel(it)}") }
                            }
                        },
                        style = MiuixTheme.textStyles.footnote2,
                        color = Yt.textSecondary,
                    )
                }
            }
            TaskActions(task, appState)
        }
        Spacer(Modifier.height(12.dp))
        YtProgress(if (task.state == "completed") 1f else (task.progress.percent / 100.0).toFloat(), color)
        val stage = task.progress.stage
        if (stage.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(stage, style = MiuixTheme.textStyles.footnote2, color = Yt.textTertiary, maxLines = 1)
        }
        task.error?.let {
            Spacer(Modifier.height(6.dp))
            Text(it.summary, style = MiuixTheme.textStyles.footnote2, color = Yt.danger, maxLines = 2)
        }
    }
}

@Composable
private fun TaskActions(task: DownloadTask, appState: AppState) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        when (task.state) {
            "queued", "downloading", "merging", "probing" -> {
                Button(onClick = { appState.pauseTask(task.id) }) { Text("暂停", style = MiuixTheme.textStyles.footnote2) }
                Button(onClick = { appState.cancelTask(task.id) }) { Text("取消", style = MiuixTheme.textStyles.footnote2) }
            }
            "paused" -> {
                Button(onClick = { appState.resumeTask(task.id) }) { Text("继续", style = MiuixTheme.textStyles.footnote2) }
                Button(onClick = { appState.cancelTask(task.id) }) { Text("取消", style = MiuixTheme.textStyles.footnote2) }
            }
            "failed" -> {
                Button(onClick = { appState.retryTask(task.id) }) { Text("重试", style = MiuixTheme.textStyles.footnote2) }
                if (task.mergeReady) {
                    Button(onClick = { appState.retryMerge(task.id) }) { Text("只重试合并", style = MiuixTheme.textStyles.footnote2) }
                }
                Button(onClick = { appState.removeTask(task.id) }) { Text("移除", style = MiuixTheme.textStyles.footnote2) }
            }
            else -> Button(onClick = { appState.removeTask(task.id) }) {
                Text("移除", style = MiuixTheme.textStyles.footnote2)
            }
        }
    }
}

// ---------------------------------------------------------------------------
// History / Favorites
// ---------------------------------------------------------------------------

@Composable
fun HistoryPage(appState: AppState) {
    val history by appState.history.collectAsState()
    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 26.dp, vertical = 22.dp)) {
        PageTitle(
            "下载历史",
            "记录保存在 data\\history\\history.json，升级不会丢失",
            trailing = {
                Button(onClick = appState::refreshLibrary) { Text("刷新") }
                Button(onClick = { appState.clearHistory(onlyFailed = true) }) { Text("清理失败") }
            },
        )
        Spacer(Modifier.height(14.dp))
        if (history.isEmpty()) {
            EmptyState("还没有下载记录", "完成一次下载后，这里会按时间倒序显示。", glyph = "◷")
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(history, key = { it.id }) { entry -> HistoryCard(entry, appState) }
            }
        }
    }
}

@Composable
private fun HistoryCard(entry: HistoryEntry, appState: AppState) {
    val color = when (entry.status) {
        "completed" -> Yt.success
        "failed" -> Yt.danger
        else -> Yt.textTertiary
    }
    YtCard(accentEdge = color, padding = 16.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    entry.title.ifBlank { entry.url },
                    style = MiuixTheme.textStyles.body1,
                    color = Yt.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatusPill(statusLabel(entry.status), color)
                    Text(
                        "${bytesLabel(entry.sizeBytes)} · ${entry.finishedAt}",
                        style = MiuixTheme.textStyles.footnote2,
                        color = Yt.textSecondary,
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (entry.filePath != null) {
                    Button(onClick = { appState.openPath(entry.filePath) }) { Text("打开", style = MiuixTheme.textStyles.footnote2) }
                    Button(onClick = { appState.revealPath(entry.filePath) }) { Text("定位", style = MiuixTheme.textStyles.footnote2) }
                }
                Button(onClick = { appState.removeHistory(entry.id) }) { Text("移除", style = MiuixTheme.textStyles.footnote2) }
            }
        }
        entry.filePath?.let {
            Spacer(Modifier.height(8.dp))
            Text(
                it,
                style = MiuixTheme.textStyles.footnote2,
                color = Yt.textTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun FavoritesPage(appState: AppState) {
    val favorites by appState.favorites.collectAsState()
    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 26.dp, vertical = 22.dp)) {
        PageTitle(
            "收藏",
            "只保存链接与标题，不占用下载目录",
            trailing = { Button(onClick = appState::refreshLibrary) { Text("刷新") } },
        )
        Spacer(Modifier.height(14.dp))
        if (favorites.isEmpty()) {
            EmptyState("还没有收藏", "解析视频后点「收藏」，链接会出现在这里。", glyph = "☆")
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(favorites, key = { it.id }) { entry -> FavoriteCard(entry, appState) }
            }
        }
    }
}

@Composable
private fun FavoriteCard(entry: FavoriteEntry, appState: AppState) {
    YtCard(padding = 16.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(Yt.accentSoft),
                contentAlignment = Alignment.Center,
            ) {
                Text("★", fontSize = 16.sp, color = Yt.accent)
            }
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    entry.title.ifBlank { entry.url },
                    style = MiuixTheme.textStyles.body2,
                    color = Yt.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    entry.url,
                    style = MiuixTheme.textStyles.footnote2,
                    color = Yt.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Button(onClick = { appState.removeFavorite(entry.id) }) {
                Text("移除", style = MiuixTheme.textStyles.footnote2)
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Settings
// ---------------------------------------------------------------------------

@Composable
fun SettingsPage(appState: AppState) {
    val settings by appState.settings.collectAsState()
    val lastSave by appState.lastSave.collectAsState()
    var draft by remember(settings) { mutableStateOf(settings ?: AppSettings()) }
    val scope = rememberCoroutineScope()
    // System dialogs instead of the in-app picker.
    val browseDirectory: (String, (String) -> Unit) -> Unit = { current, onPicked ->
        scope.launch(Dispatchers.IO) {
            val picked = NativePicker.pickDirectory("选择文件夹", current)
            if (picked != null) withContext(Dispatchers.Main) { onPicked(picked) }
        }
    }
    // Settings save themselves: every edit is persisted after a short debounce.
    var hydrated by remember { mutableStateOf(false) }
    LaunchedEffect(draft) {
        if (!hydrated) {
            hydrated = true
            return@LaunchedEffect
        }
        kotlinx.coroutines.delay(400)
        appState.saveSettings(draft)
    }
    val browseFile: (String, (String) -> Unit) -> Unit = { current, onPicked ->
        scope.launch(Dispatchers.IO) {
            val picked = NativePicker.pickFile("选择文件", current)
            if (picked != null) withContext(Dispatchers.Main) { onPicked(picked) }
        }
    }

    // One category at a time: eight stacked groups in a single scroll made every option a
    // hunt. The rail mirrors the app's own side rail so the two navigation levels match.
    var section by remember { mutableStateOf(SettingsSection.General) }

    Row(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .width(202.dp)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, top = 24.dp, end = 10.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                "设置分类",
                style = MiuixTheme.textStyles.footnote2,
                color = Yt.textTertiary,
                modifier = Modifier.padding(start = 12.dp, bottom = 6.dp),
            )
            SettingsSection.entries.forEach { entry ->
                SettingsRailItem(entry, entry == section) { section = entry }
            }
        }
        Box(Modifier.width(1.dp).fillMaxHeight().background(Yt.hairline))
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxHeight().padding(horizontal = 26.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 22.dp),
            // A fresh list state per category so switching starts at the top instead of
            // dropping the user halfway down the previous category.
            state = remember(section) { LazyListState() },
        ) {
            item {
                PageTitle(
                    section.label,
                    if (lastSave.isNotBlank()) lastSave else "改动会自动保存",
                )
            }
            when (section) {
                SettingsSection.General ->
                    item { GeneralGroup(draft.general) { draft = draft.copy(general = it) } }
                SettingsSection.Downloads -> {
                    item { DownloadsGroup(draft.downloads, browseDirectory) { draft = draft.copy(downloads = it) } }
                    item { LimitsGroup(draft.limits) { draft = draft.copy(limits = it) } }
                }
                SettingsSection.Youtube ->
                    item { YoutubeGroup(draft.youtube) { draft = draft.copy(youtube = it) } }
                SettingsSection.Cookies ->
                    item { CookiesGroup(draft.cookies, appState, browseFile) { draft = draft.copy(cookies = it) } }
                SettingsSection.Network ->
                    item { NetworkGroup(draft.network) { draft = draft.copy(network = it) } }
                SettingsSection.Appearance ->
                    item { AppearanceGroup(draft.appearance, appState) { draft = draft.copy(appearance = it) } }
                SettingsSection.Advanced ->
                    item { AdvancedGroup(draft.advanced, browseDirectory) { draft = draft.copy(advanced = it) } }
            }
        }
    }
}

/**
 * Settings categories. Each one owns a slice of [AppSettings]; the rail shows the label the
 * user is looking for rather than the JSON section name.
 */
private enum class SettingsSection(val label: String, val icon: ImageVector) {
    General("通用", MiuixIcons.Settings),
    Downloads("下载", MiuixIcons.Download),
    Youtube("YouTube", MiuixIcons.Play),
    Cookies("Cookies", MiuixIcons.Lock),
    Network("网络", MiuixIcons.CloudFill),
    Appearance("外观", MiuixIcons.Theme),
    Advanced("高级", MiuixIcons.Tune),
}

@Composable
private fun SettingsRailItem(entry: SettingsSection, active: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(11.dp))
            .background(if (active) Yt.accentSoft else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            imageVector = entry.icon,
            contentDescription = null,
            tint = if (active) Yt.accent else Yt.textSecondary,
            modifier = Modifier.size(18.dp),
        )
        Text(
            entry.label,
            style = MiuixTheme.textStyles.body2,
            color = if (active) Yt.accent else Yt.textSecondary,
            fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
        )
    }
}

@Composable
private fun SwitchLine(label: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    SettingRow(title = label, trailing = {
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    })
}

@Composable
private fun TextLine(label: String, value: String, onChange: (String) -> Unit) {
    Column(modifier = Modifier.padding(vertical = 6.dp)) {
        // A persistent label: with `useLabelAsPlaceholder` the caption disappears as soon as
        // the field has a value, which left rows like 上次页面 / 上次目录 unreadable.
        TextField(
            value = value,
            onValueChange = onChange,
            label = label,
            useLabelAsPlaceholder = false,
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun PathLine(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    onBrowse: (String, (String) -> Unit) -> Unit,
    onOpen: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f)) {
            TextField(
                value = value,
                onValueChange = onChange,
                label = label,
                useLabelAsPlaceholder = false,
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (onOpen != null) {
            Button(onClick = onOpen) {
                Text("打开", style = MiuixTheme.textStyles.footnote2)
            }
        }
        Button(onClick = { onBrowse(value, onChange) }) {
            Text("选择", style = MiuixTheme.textStyles.footnote2)
        }
    }
}

@Composable
private fun NumberLine(label: String, value: Int, onChange: (Int) -> Unit) {
    TextLine(label, value.toString()) { input -> input.toIntOrNull()?.let(onChange) }
}

@Composable
private fun LongLine(label: String, value: Long, onChange: (Long) -> Unit) {
    TextLine(label, value.toString()) { input -> input.toLongOrNull()?.let(onChange) }
}

@Composable
private fun ChoiceRow(label: String, options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
    Column(modifier = Modifier.padding(vertical = 6.dp)) {
        Text(label, style = MiuixTheme.textStyles.footnote1, color = Yt.textSecondary)
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            options.forEach { (value, text) ->
                val active = selected == value
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(9.dp))
                        .background(if (active) Yt.accent else Yt.sunken)
                        .clickable { onSelect(value) }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(
                        text,
                        style = MiuixTheme.textStyles.footnote2,
                        color = if (active) Color.White else Yt.textPrimary,
                        fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
                    )
                }
            }
        }
    }
}

@Composable
private fun GeneralGroup(value: GeneralSettings, onChange: (GeneralSettings) -> Unit) {
    SettingsGroup("通用") {
        SwitchLine("退出前确认", value.confirmBeforeExit) { onChange(value.copy(confirmBeforeExit = it)) }
        RowDivider()
        SwitchLine("监听剪贴板", value.watchClipboard) { onChange(value.copy(watchClipboard = it)) }
        RowDivider()
        SwitchLine("下载完成通知", value.notifyOnComplete) { onChange(value.copy(notifyOnComplete = it)) }
        RowDivider()
        SwitchLine("恢复上次页面", value.restoreLastPage) { onChange(value.copy(restoreLastPage = it)) }
        RowDivider()
        TextLine("上次页面", value.lastPage) { onChange(value.copy(lastPage = it)) }
    }
}

@Composable
private fun DownloadsGroup(
    value: DownloadSettings,
    onBrowseDirectory: (String, (String) -> Unit) -> Unit,
    onChange: (DownloadSettings) -> Unit,
) {
    SettingsGroup("下载") {
        PathLine(
            "输出目录",
            value.outputDir,
            { onChange(value.copy(outputDir = it)) },
            onBrowseDirectory,
            onOpen = {
                runCatching {
                    val dir = java.io.File(value.outputDir)
                    if (dir.isDirectory) java.awt.Desktop.getDesktop().open(dir)
                }
            },
        )
        RowDivider()
        TextLine("文件名模板", value.filenameTemplate) { onChange(value.copy(filenameTemplate = it)) }
        RowDivider()
        SwitchLine("播放列表子目录", value.playlistSubfolder) { onChange(value.copy(playlistSubfolder = it)) }
        RowDivider()
        NumberLine("并发数 1–8", value.concurrency) { onChange(value.copy(concurrency = it.coerceIn(1, 8))) }
        RowDivider()
        ChoiceRow(
            "合并容器",
            listOf("auto" to "自动", "matroska" to "MKV", "mp4" to "MP4", "webm" to "WebM"),
            value.mergeContainer,
        ) { onChange(value.copy(mergeContainer = it)) }
        RowDivider()
        SwitchLine("保留原始流", value.keepStreams) { onChange(value.copy(keepStreams = it)) }
        RowDivider()
        SwitchLine("嵌入封面", value.embedThumbnail) { onChange(value.copy(embedThumbnail = it)) }
        RowDivider()
        SwitchLine("写入元数据", value.embedMetadata) { onChange(value.copy(embedMetadata = it)) }
        RowDivider()
        SwitchLine("写入章节", value.embedChapters) { onChange(value.copy(embedChapters = it)) }
        RowDivider()
        SwitchLine("下载字幕", value.writeSubtitles) { onChange(value.copy(writeSubtitles = it)) }
        RowDivider()
        TextLine("字幕语言", value.subtitleLanguages) { onChange(value.copy(subtitleLanguages = it)) }
        RowDivider()
        SwitchLine("自动字幕", value.writeAutoSubtitles) { onChange(value.copy(writeAutoSubtitles = it)) }
    }
}

@Composable
private fun YoutubeGroup(value: YoutubeSettings, onChange: (YoutubeSettings) -> Unit) {
    SettingsGroup("YouTube") {
        ChoiceRow(
            "视频编码偏好",
            listOf("auto" to "自动", "av1" to "AV1", "vp9" to "VP9", "h264" to "H.264"),
            value.videoCodecPreference,
        ) { onChange(value.copy(videoCodecPreference = it)) }
        RowDivider()
        ChoiceRow(
            "音频编码偏好",
            listOf("auto" to "自动", "opus" to "Opus", "aac" to "AAC"),
            value.audioCodecPreference,
        ) { onChange(value.copy(audioCodecPreference = it)) }
        RowDivider()
        TextLine("最大高度（空=最佳）", value.maxHeight) { onChange(value.copy(maxHeight = it)) }
        RowDivider()
        SwitchLine("优先 HDR", value.preferHdr) { onChange(value.copy(preferHdr = it)) }
        RowDivider()
        SwitchLine("优先 60fps", value.prefer60fps) { onChange(value.copy(prefer60fps = it)) }
        RowDivider()
        TextLine("JS 运行时（空=自动）", value.jsRuntime) { onChange(value.copy(jsRuntime = it)) }
        RowDivider()
        TextLine("extractor-args", value.extractorArgs) { onChange(value.copy(extractorArgs = it)) }
    }
}

@Composable
private fun CookiesGroup(
    value: CookieSettings,
    appState: AppState,
    onBrowseFile: (String, (String) -> Unit) -> Unit,
    onChange: (CookieSettings) -> Unit,
) {
    val status by appState.cookieStatus.collectAsState()
    val check by appState.cookieCheck.collectAsState()
    var tutorialOpen by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    SettingsGroup("Cookies") {
        ChoiceRow(
            "使用方式",
            listOf("none" to "不使用", "browser" to "浏览器", "file" to "cookies.txt"),
            value.mode,
        ) { onChange(value.copy(mode = it)) }
        RowDivider()
        TextLine("浏览器 key（edge/chrome/firefox…）", value.browser) { onChange(value.copy(browser = it)) }
        RowDivider()
        TextLine("浏览器 profile", value.profile) { onChange(value.copy(profile = it)) }
        RowDivider()
        PathLine("cookies.txt 路径", value.file, { onChange(value.copy(file = it)) }, onBrowseFile)
        RowDivider()
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(onClick = { appState.refreshCookieStatus(value) }) { Text("检测浏览器") }
            Button(onClick = { appState.validateCookieFile(value.file) }) { Text("校验 cookies.txt") }
        }
        status?.let {
            Text(it.message, style = MiuixTheme.textStyles.footnote1, color = Yt.textPrimary)
            it.hint?.let { hint ->
                Text(hint, style = MiuixTheme.textStyles.footnote2, color = Yt.textSecondary)
            }
            Text(
                "数据库：${it.databasePath ?: "—"}",
                style = MiuixTheme.textStyles.footnote2,
                color = Yt.textTertiary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "浏览器运行：${if (it.browserRunning) "是" else "否"} · 占用：${if (it.locked) "是" else "否"} · 应用绑定加密：${if (it.appBoundEncryption) "是" else "否"}",
                style = MiuixTheme.textStyles.footnote2,
                color = Yt.textTertiary,
            )
            Text(
                "已安装：" + it.installedBrowsers.filter { browser -> browser.installed }.joinToString { browser -> browser.name },
                style = MiuixTheme.textStyles.footnote2,
                color = Yt.textTertiary,
            )
        }
        check?.let {
            Text(
                it.message,
                style = MiuixTheme.textStyles.footnote1,
                color = if (it.looksLikeCookiejar) Yt.success else Yt.danger,
            )
        }
        Text(
            "浏览器应用绑定加密时请改用导出的 cookies.txt。",
            style = MiuixTheme.textStyles.footnote2,
            color = Yt.textTertiary,
        )
    }

    // Collapsed by default: the tutorial is long, and the point of the category rail was to
    // stop the settings page from being one endless scroll.
    SettingsGroup("使用教程") {
        SettingRow(
            title = "cookies 怎么配置？",
            subtitle = "什么时候需要 · 三种方式怎么选 · cookies.txt 怎么导出",
            trailing = {
                Button(onClick = { tutorialOpen = !tutorialOpen }) {
                    Text(
                        if (tutorialOpen) "收起" else "展开",
                        style = MiuixTheme.textStyles.footnote2,
                    )
                }
            },
        )
        if (tutorialOpen) {
            RowDivider()
            TutorialHeading("什么时候需要")
            TutorialParagraph(
                "YouTube 要登录才能看的视频——年龄限制、会员专享、私享/不公开——" +
                    "以及下载时报「Sign in to confirm you're not a bot」时，都要带上账号的 cookie。",
            )
            RowDivider()
            TutorialHeading("三种方式怎么选")
            TutorialBullet("不使用", "只下公开视频，不碰账号，最省事。")
            TutorialBullet(
                "浏览器",
                "直接读本机已登录的 Edge / Chrome / Firefox。要先关掉浏览器，否则数据库被占用；" +
                    "Chrome 127 之后有应用绑定加密（App-Bound Encryption），大概率读不到。",
            )
            TutorialBullet(
                "cookies.txt",
                "兼容性最好，推荐。用浏览器扩展导出成文本文件，再在这里选中它。",
            )
            RowDivider()
            TutorialHeading("导出 cookies.txt")
            TutorialStep(
                1,
                "装扩展",
                "在 Chrome / Edge 应用商店装一个能导出 Netscape 格式的扩展，例如开源的 " +
                    "Get cookies.txt LOCALLY。",
            )
            TutorialStep(2, "先登录", "在同一个浏览器里打开 youtube.com，确认已经登录。")
            TutorialStep(3, "导出", "点扩展图标 → Export，得到 youtube.com_cookies.txt。")
            TutorialStep(
                4,
                "选文件",
                "回到这里把「使用方式」选成 cookies.txt，用「选择」按钮挑这个文件。",
            )
            TutorialStep(
                5,
                "校验",
                "点「校验 cookies.txt」，提示是 Netscape 格式就能用；再解析一次视频确认。",
            )
            RowDivider()
            TutorialHeading("注意")
            TutorialBullet(
                "别外传",
                "cookie 等同于账号登录凭证，不要上传或发给别人；导出后用不上就删掉。",
            )
            TutorialBullet(
                "会过期",
                "通常几周就失效。下载又报 401 / 403，或提示需要登录时，重新导出一次。",
            )
            TutorialBullet(
                "更保险",
                "在无痕窗口里单独登录再导出，避免把主账号的 cookie 交出去。",
            )
        }
    }
    }
}

@Composable
private fun TutorialHeading(text: String) {
    Text(
        text,
        style = MiuixTheme.textStyles.footnote1,
        color = Yt.textPrimary,
        fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
    )
}

@Composable
private fun TutorialParagraph(text: String) {
    Text(
        text,
        style = MiuixTheme.textStyles.footnote2,
        color = Yt.textSecondary,
        modifier = Modifier.padding(bottom = 10.dp),
    )
}

@Composable
private fun TutorialBullet(title: String, body: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .padding(top = 7.dp)
                .size(5.dp)
                .clip(CircleShape)
                .background(Yt.accent),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MiuixTheme.textStyles.body2, color = Yt.textPrimary)
            Text(
                body,
                style = MiuixTheme.textStyles.footnote2,
                color = Yt.textSecondary,
            )
        }
    }
}

@Composable
private fun TutorialStep(index: Int, title: String, body: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier.size(22.dp).clip(CircleShape).background(Yt.accentSoft),
            contentAlignment = Alignment.Center,
        ) {
            Text("$index", fontSize = 11.sp, color = Yt.accent, fontWeight = FontWeight.Medium)
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MiuixTheme.textStyles.body2, color = Yt.textPrimary)
            Text(
                body,
                style = MiuixTheme.textStyles.footnote2,
                color = Yt.textSecondary,
            )
        }
    }
}

@Composable
private fun NetworkGroup(value: NetworkSettings, onChange: (NetworkSettings) -> Unit) {
    SettingsGroup("网络") {
        ChoiceRow(
            "代理",
            listOf("none" to "不使用", "system" to "系统", "manual" to "手动"),
            value.proxyMode,
        ) { onChange(value.copy(proxyMode = it)) }
        RowDivider()
        TextLine("代理地址", value.proxyUrl) { onChange(value.copy(proxyUrl = it)) }
        RowDivider()
        LongLine("限速 KiB/s（0=不限）", value.rateLimitKib) { onChange(value.copy(rateLimitKib = it)) }
        RowDivider()
        NumberLine("重试次数", value.retries) { onChange(value.copy(retries = it)) }
        RowDivider()
        NumberLine("分片重试", value.fragmentRetries) { onChange(value.copy(fragmentRetries = it)) }
        RowDivider()
        NumberLine("并发分片", value.concurrentFragments) { onChange(value.copy(concurrentFragments = it)) }
        RowDivider()
        NumberLine("Socket 超时（秒）", value.socketTimeoutSeconds) { onChange(value.copy(socketTimeoutSeconds = it)) }
        RowDivider()
        SwitchLine("强制 IPv4", value.forceIpv4) { onChange(value.copy(forceIpv4 = it)) }
        RowDivider()
        SwitchLine("跳过证书校验", value.noCheckCertificates) { onChange(value.copy(noCheckCertificates = it)) }
    }
}

@Composable
private fun AppearanceGroup(value: AppearanceSettings, appState: AppState, onChange: (AppearanceSettings) -> Unit) {
    SettingsGroup("外观") {
        ChoiceRow(
            "主题",
            listOf("system" to "跟随系统", "light" to "浅色", "dark" to "深色"),
            value.theme,
        ) { onChange(value.copy(theme = it)) }
        RowDivider()
        ChoiceRow(
            "强调色",
            listOf("violet" to "紫罗兰", "azure" to "天蓝", "emerald" to "翡翠", "rose" to "玫瑰", "amber" to "琥珀", "wallpaper" to "壁纸"),
            value.accent,
        ) {
            // Accent is a live preview: apply immediately so the click visibly does something.
            onChange(value.copy(accent = it))
            appState.updateAppearance(value.copy(accent = it))
        }
        RowDivider()
        SwitchLine("紧凑布局", value.compact) { onChange(value.copy(compact = it)) }
        RowDivider()
        ChoiceRow(
            "动效",
            listOf("system" to "跟随系统", "full" to "全量", "reduced" to "减少"),
            value.motion,
        ) { onChange(value.copy(motion = it)) }
        RowDivider()
        SwitchLine("侧栏文字", value.showSidebarLabels) { onChange(value.copy(showSidebarLabels = it)) }
        RowDivider()
        Text(
            "窗口固定为不透明 Miuix 表面：已移除 Mica / Acrylic 与原生标题栏切换。",
            style = MiuixTheme.textStyles.footnote2,
            color = Yt.textTertiary,
            modifier = Modifier.padding(vertical = 10.dp),
        )
    }
}

@Composable
private fun AdvancedGroup(
    value: AdvancedSettings,
    onBrowseDirectory: (String, (String) -> Unit) -> Unit,
    onChange: (AdvancedSettings) -> Unit,
) {
    SettingsGroup("高级") {
        PathLine("运行库目录", value.toolsDir, { onChange(value.copy(toolsDir = it)) }, onBrowseDirectory)
        RowDivider()
        ChoiceRow(
            "yt-dlp 模式",
            listOf("auto" to "自动", "executable" to "可执行文件", "pythonModule" to "Python 模块"),
            value.ytdlpMode,
        ) { onChange(value.copy(ytdlpMode = it)) }
        RowDivider()
        PathLine("Python 路径", value.pythonPath, { onChange(value.copy(pythonPath = it)) }, onBrowseDirectory)
        RowDivider()
        PathLine("Python 模块目录", value.pythonModuleDir, { onChange(value.copy(pythonModuleDir = it)) }, onBrowseDirectory)
        RowDivider()
        TextLine("yt-dlp 额外参数", value.ytdlpExtraArgs) { onChange(value.copy(ytdlpExtraArgs = it)) }
        RowDivider()
        TextLine("FFmpeg 额外参数", value.ffmpegExtraArgs) { onChange(value.copy(ffmpegExtraArgs = it)) }
        RowDivider()
        ChoiceRow(
            "日志级别",
            listOf("debug" to "debug", "info" to "info", "warn" to "warn", "error" to "error"),
            value.logLevel,
        ) { onChange(value.copy(logLevel = it)) }
        RowDivider()
        SwitchLine("专家模式", value.expertMode) { onChange(value.copy(expertMode = it)) }
        RowDivider()
        SwitchLine("保留原始输出", value.keepRawOutput) { onChange(value.copy(keepRawOutput = it)) }
    }
}

@Composable
private fun LimitsGroup(value: LimitSettings, onChange: (LimitSettings) -> Unit) {
    SettingsGroup("限制") {
        NumberLine("播放列表最大条目（0=全部）", value.maxPlaylistItems) { onChange(value.copy(maxPlaylistItems = it)) }
        RowDivider()
        NumberLine("播放列表起始序号", value.playlistStart) { onChange(value.copy(playlistStart = it)) }
        RowDivider()
        LongLine("最大文件 MiB（0=不限）", value.maxFilesizeMib) { onChange(value.copy(maxFilesizeMib = it)) }
        RowDivider()
        SwitchLine("跳过已存在文件", value.skipExisting) { onChange(value.copy(skipExisting = it)) }
        RowDivider()
        TextLine("下载片段（如 1:00-1:30）", value.downloadSections) { onChange(value.copy(downloadSections = it)) }
    }
}

// ---------------------------------------------------------------------------
// About
// ---------------------------------------------------------------------------

@Composable
fun AboutPage(appState: AppState) {
    val info by appState.info.collectAsState()
    val runtime by appState.runtime.collectAsState()
    val dataRoot by appState.dataRoot.collectAsState()

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 26.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 22.dp),
    ) {
        item {
            HeroCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(Yt.accent.copy(alpha = 0.22f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("▶", fontSize = 24.sp, color = Yt.accent)
                    }
                    Spacer(Modifier.width(16.dp))
                    Column {
                        Text("Mistsora", fontSize = 24.sp, fontWeight = FontWeight.SemiBold, color = Yt.textPrimary)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            "版本 ${info?.version ?: "1.0.5"} · Open-source Media Downloader",
                            style = MiuixTheme.textStyles.footnote1,
                            color = Yt.textSecondary,
                        )
                    }
                }
                Spacer(Modifier.height(14.dp))
                Text(
                    "yt-dlp + FFmpeg 驱动的桌面下载器，下载队列、格式选择、历史与收藏全部由 Rust 后端真实处理。",
                    style = MiuixTheme.textStyles.body2,
                    color = Yt.textSecondary,
                )
            }
        }

        item {
            SettingsGroup("运行环境") {
                SettingRow(
                    "yt-dlp",
                    runtime?.ytDlp?.version ?: runtime?.ytDlp?.error ?: "未知",
                    trailing = {
                        StatusPill(
                            if (runtime?.ytDlp?.available == true) "可用" else "缺失",
                            if (runtime?.ytDlp?.available == true) Yt.success else Yt.danger,
                        )
                    },
                )
                RowDivider()
                SettingRow(
                    "FFmpeg",
                    runtime?.ffmpeg?.version ?: "未知",
                    trailing = {
                        StatusPill(
                            if (runtime?.ffmpeg?.available == true) "可用" else "缺失",
                            if (runtime?.ffmpeg?.available == true) Yt.success else Yt.danger,
                        )
                    },
                )
                RowDivider()
                SettingRow("运行库目录", runtime?.binDir ?: "—")
                RowDivider()
                SettingRow("数据目录", dataRoot.ifBlank { "—" })
                RowDivider()
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(onClick = appState::refreshRuntime) { Text("重新检测") }
                    Button(onClick = { appState.openPath(dataRoot) }) { Text("打开数据目录") }
                }
            }
        }

        item {
            SettingsGroup("关于本项目") {
                SettingRow("界面框架", "Compose Desktop 1.13 + Miuix 0.9.5")
                RowDivider()
                SettingRow("后端", "Rust · 复用 src-tauri 业务模块")
                RowDivider()
                SettingRow("字体", "MiSans（版权归小米科技，字体文件未修改）")
                RowDivider()
                SettingRow("许可", "第三方组件遵循各自许可；不绕过 DRM 与付费墙")
            }
        }

        item {
            Text(
                "本软件使用了 MiSans 字体，版权归小米科技有限责任公司所有；字体文件未做修改，" +
                    "使用须遵守 MiSans 字体知识产权许可协议。",
                style = MiuixTheme.textStyles.footnote2,
                color = Yt.textTertiary,
                modifier = Modifier.padding(6.dp),
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Formatting helpers
// ---------------------------------------------------------------------------

private fun durationLabel(seconds: Double?): String? {
    if (seconds == null || seconds <= 0) return null
    val total = seconds.toLong()
    val hours = total / 3600
    val minutes = (total % 3600) / 60
    val secs = total % 60
    return if (hours > 0) "%d:%02d:%02d".format(hours, minutes, secs) else "%d:%02d".format(minutes, secs)
}

private fun stateLabel(state: String): String = when (state) {
    "queued" -> "等待中"
    "probing" -> "解析中"
    "downloading" -> "下载中"
    "merging" -> "合并中"
    "completed" -> "已完成"
    "paused" -> "已暂停"
    "cancelled" -> "已取消"
    "failed" -> "失败"
    else -> state
}

private fun statusLabel(status: String): String = when (status) {
    "completed" -> "已完成"
    "failed" -> "失败"
    "cancelled" -> "已取消"
    else -> status
}

private fun speedLabel(bytesPerSecond: Double): String {
    val units = arrayOf("B/s", "KB/s", "MB/s", "GB/s")
    var value = bytesPerSecond
    var index = 0
    while (value >= 1024 && index < units.lastIndex) {
        value /= 1024
        index++
    }
    return "%.1f %s".format(value, units[index])
}

private fun bytesLabel(bytes: Long): String {
    if (bytes <= 0) return "—"
    val units = arrayOf("B", "KB", "MB", "GB")
    var value = bytes.toDouble()
    var index = 0
    while (value >= 1024 && index < units.lastIndex) {
        value /= 1024
        index++
    }
    return "%.1f %s".format(value, units[index])
}
























