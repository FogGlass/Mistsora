@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.ytdownloader.desktop.setup

import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.ytdownloader.desktop.ui.Yt
import com.ytdownloader.desktop.ui.YtTheme
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.MiuixCaptionBar
import top.yukonga.miuix.kmp.window.MiuixWindow
import top.yukonga.miuix.kmp.window.MiuixWindowBackgroundType
import top.yukonga.miuix.kmp.window.MiuixWindowProperties
import top.yukonga.miuix.kmp.window.WindowDraggableArea

/**
 * Uninstall flow, launched as `Mistsora.exe --uninstall` (the command the
 * Add/Remove Programs entry runs).
 *
 * It lives in the application rather than in a separate executable so the installed
 * footprint stays at one runtime: the only extra file is the 350 KB engine.
 */
fun runUninstaller(args: Array<String>) {
    val silent = args.any { it.equals("/S", ignoreCase = true) }
    val engine = SetupEngineClient.locateEngine()

    if (silent) {
        // Silent uninstall keeps user data, matching the documented default.
        runSilentUninstall(engine)
        return
    }

    application {
        val client = remember(engine) { engine?.let { SetupEngineClient.create(it) } }
        DisposableEffect(Unit) { onDispose { client?.close() } }

        YtTheme(settings = null) {
            val windowState = rememberWindowState(size = DpSize(620.dp, 520.dp))
            val isDark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
            MiuixWindow(
                state = windowState,
                onCloseRequest = {
                    client?.close()
                    exitApplication()
                },
                title = "卸载 Mistsora",
                decoration = androidx.compose.ui.window.WindowDecoration.Undecorated(),
                transparent = true,
                resizable = false,
                properties = MiuixWindowProperties.default(
                    captionButtonIsDarkTheme = isDark,
                    backgroundIsDarkTheme = isDark,
                    backgroundType = MiuixWindowBackgroundType.None,
                    minSize = DpSize(620.dp, 520.dp),
                ),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(12.dp)),
                ) {
                com.ytdownloader.desktop.ui.FlowingBackdrop {
                Column(modifier = Modifier.fillMaxSize()) {
                    WindowDraggableArea()
                    // No caption label: the page already carries one large heading, and a
                    // second small copy of it just looks like leftover chrome.
                    MiuixCaptionBar { }
                    UninstallScreen(client) {
                        scheduleSelfRemoval()
                        exitApplication()
                    }
                }
                }
            }
        }
    }
}
}

private fun runSilentUninstall(engine: java.io.File?) {
    if (engine == null) {
        kotlin.system.exitProcess(2)
    }
    val process = ProcessBuilder(engine.absolutePath)
        .directory(engine.parentFile)
        .redirectErrorStream(false)
        .start()
    val writer = process.outputStream.bufferedWriter(Charsets.UTF_8)
    val request = """{"jsonrpc":"2.0","id":1,"method":"uninstall","params":{"removeAppData":false,"removeDownloads":false}}"""
    writer.write(request)
    writer.newLine()
    writer.flush()
    writer.close()
    val finished = process.waitFor()
    scheduleSelfRemoval()
    kotlin.system.exitProcess(if (finished == 0) 0 else 1)
}

/**
 * Delete the running application executable after it exits.
 *
 * The uninstaller is `Mistsora.exe` itself, so Windows keeps the file locked for the
 * whole run and the engine cannot remove it. A detached shell waits two seconds, then
 * deletes the executable and the now-empty installation folder (non-recursive, so a
 * kept `data` folder survives).
 */
private fun scheduleSelfRemoval() {
    // Under a jpackage app image the JVM's own command is `runtime\bin\java.exe`, so the
    // launcher path has to come from `jpackage.app-path`.
    val candidates = listOfNotNull(
        System.getProperty("jpackage.app-path")?.let { path -> java.io.File(path) },
        ProcessHandle.current().info().command().orElse(null)?.let { path -> java.io.File(path) },
    )
    val exe = candidates.firstOrNull { it.name.equals("Mistsora.exe", ignoreCase = true) } ?: return
    val dir = exe.parentFile ?: return
    val script = "ping -n 3 127.0.0.1 >nul & del /f /q \"${exe.absolutePath}\" & rmdir \"${dir.absolutePath}\""
    runCatching {
        ProcessBuilder("cmd.exe", "/c", script)
            .directory(java.io.File(System.getProperty("java.io.tmpdir")))
            .redirectErrorStream(true)
            .start()
    }
}

@Composable
private fun ColumnScope.UninstallScreen(client: SetupEngineClient?, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var removeAppData by remember { mutableStateOf(false) }
    var removeDownloads by remember { mutableStateOf(false) }
    var running by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(UninstallProgress()) }
    var result by remember { mutableStateOf<UninstallResult?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var installDir by remember { mutableStateOf<String?>(null) }

    // Ask the engine where the app lives so the confirmation page shows the real folder.
    LaunchedEffect(client) {
        val engine = client ?: return@LaunchedEffect
        runCatching {
            val info = engine.call("installer_info").jsonObject
            val existing = info["existingInstall"]?.jsonPrimitive?.contentOrNull
            val fallback = info["defaultDir"]?.jsonPrimitive?.contentOrNull
            installDir = existing?.takeIf { it.isNotBlank() } ?: fallback
        }
    }

    LaunchedEffect(client) {
        client?.events?.collect { (name, payload) ->
            when (name) {
                "setup:progress" -> progress = parseProgress(payload)
                "setup:finished" -> result = parseResult(payload)
            }
        }
    }

    val stage = when {
        result != null -> 2
        running -> 1
        else -> 0
    }

    AnimatedContent(
        targetState = stage,
        transitionSpec = {
            (fadeIn(tween(240)) + slideInHorizontally { it / 16 }) togetherWith
                (fadeOut(tween(150)) + slideOutHorizontally { -it / 16 })
        },
        label = "uninstallStage",
    ) { current ->
        Column(
            modifier = Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (current) {
                0 -> {
                    Text("卸载 Mistsora", fontSize = 24.sp, fontWeight = FontWeight.SemiBold, color = Yt.textPrimary)
                    Text(
                        "卸载只会移除程序文件，用户数据默认保留。",
                        style = MiuixTheme.textStyles.footnote1,
                        color = Yt.textSecondary,
                    )
                    Spacer(Modifier.height(4.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(Yt.surface)
                            .border(1.dp, Yt.hairline, RoundedCornerShape(18.dp))
                            .padding(18.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(11.dp))
                                    .background(Yt.warning.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text("!", fontSize = 16.sp, color = Yt.warning)
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "将被卸载的安装目录",
                                    style = MiuixTheme.textStyles.footnote1,
                                    color = Yt.textSecondary,
                                )
                                Text(
                                    installDir ?: "正在读取安装位置…",
                                    style = MiuixTheme.textStyles.footnote2,
                                    color = Yt.textTertiary,
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("同时删除应用数据", style = MiuixTheme.textStyles.body2, color = Yt.textPrimary)
                                Text(
                                    "设置、历史、收藏、日志与缓存",
                                    style = MiuixTheme.textStyles.footnote2,
                                    color = Yt.textTertiary,
                                )
                            }
                            Switch(checked = removeAppData, onCheckedChange = { removeAppData = it })
                        }
                        Box(Modifier.fillMaxWidth().height(1.dp).background(Yt.hairline))
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("同时删除已下载的视频", style = MiuixTheme.textStyles.body2, color = Yt.textPrimary)
                                Text(
                                    "仅限安装目录下的 data\\downloads",
                                    style = MiuixTheme.textStyles.footnote2,
                                    color = Yt.textTertiary,
                                )
                            }
                            Switch(checked = removeDownloads, onCheckedChange = { removeDownloads = it })
                        }
                        error?.let {
                            Spacer(Modifier.height(8.dp))
                            Text(it, style = MiuixTheme.textStyles.footnote1, color = Yt.danger)
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(onClick = onClose) { Text("取消") }
                        Spacer(Modifier.weight(1f))
                        Button(
                            onClick = {
                                val current = client
                                if (current == null) {
                                    error = "找不到卸载引擎 ytd-setup.exe"
                                    return@Button
                                }
                                running = true
                                scope.launch {
                                    runCatching {
                                        val params: JsonObject = buildJsonObject {
                                            put("removeAppData", removeAppData)
                                            put("removeDownloads", removeDownloads)
                                        }
                                        current.call("uninstall", params)
                                    }.onFailure { error = it.message }
                                    running = false
                                }
                            },
                        ) { Text("开始卸载") }
                    }
                }

                1 -> {
                    Text("正在卸载", fontSize = 24.sp, fontWeight = FontWeight.SemiBold, color = Yt.textPrimary)
                    Spacer(Modifier.height(4.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(Yt.surface)
                            .border(1.dp, Yt.hairline, RoundedCornerShape(18.dp))
                            .padding(18.dp),
                    ) {
                        val animated by androidx.compose.animation.core.animateFloatAsState(
                            progress.percent.toFloat().coerceIn(0f, 1f),
                            label = "uninstallProgress",
                        )
                        Text(
                            "${(progress.percent * 100).toInt()}%",
                            fontSize = 30.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Yt.textPrimary,
                        )
                        Spacer(Modifier.height(10.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(Yt.sunken),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(animated)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(Yt.accent),
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            progress.detail.ifBlank { "请稍候…" },
                            style = MiuixTheme.textStyles.footnote2,
                            color = Yt.textSecondary,
                        )
                        Spacer(Modifier.height(12.dp))
                        progress.steps.forEach { step ->
                            Row(
                                modifier = Modifier.padding(vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    when (step.state) {
                                        "done" -> "✓"
                                        "active" -> "•"
                                        "failed" -> "✕"
                                        else -> "·"
                                    },
                                    fontSize = 11.sp,
                                    color = when (step.state) {
                                        "done" -> Yt.success
                                        "active" -> Yt.accent
                                        "failed" -> Yt.danger
                                        else -> Yt.textTertiary
                                    },
                                )
                                Text(
                                    step.label,
                                    style = MiuixTheme.textStyles.footnote1,
                                    color = if (step.state == "pending") Yt.textTertiary else Yt.textPrimary,
                                )
                            }
                        }
                    }
                }

                else -> {
                    val ok = result?.ok == true
                    val tint = if (ok) Yt.success else Yt.danger
                    Text(
                        if (ok) "卸载完成" else "卸载未完成",
                        fontSize = 24.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Yt.textPrimary,
                    )
                    Spacer(Modifier.height(4.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(Yt.surface)
                            .border(1.dp, Yt.hairline, RoundedCornerShape(18.dp))
                            .padding(18.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(13.dp))
                                    .background(tint.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(if (ok) "✓" else "✕", fontSize = 18.sp, color = tint)
                            }
                            Spacer(Modifier.width(12.dp))
                            Text(
                                result?.error ?: result?.detail ?: "程序文件已移除。",
                                style = MiuixTheme.textStyles.footnote1,
                                color = Yt.textSecondary,
                                maxLines = 3,
                            )
                        }
                        if (ok) {
                            Spacer(Modifier.height(10.dp))
                            Text(
                                "应用数据：${if (result?.appDataKept == true) "已保留" else "已删除"}　下载文件：${if (result?.downloadsKept == true) "已保留" else "已删除"}",
                                style = MiuixTheme.textStyles.footnote2,
                                color = Yt.textSecondary,
                            )
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    Row(modifier = Modifier.fillMaxWidth()) {
                        Spacer(Modifier.weight(1f))
                        Button(onClick = onClose) { Text("关闭") }
                    }
                }
            }
        }
    }
}

private fun parseProgress(payload: kotlinx.serialization.json.JsonElement): UninstallProgress {
    val obj = payload.jsonObject
    val steps = obj["steps"]?.let { element ->
        runCatching {
            element.jsonArray.mapNotNull { item ->
                val step = item.jsonObject
                UninstallStep(
                    id = step["id"]?.jsonPrimitive?.contentOrNull ?: "",
                    label = step["label"]?.jsonPrimitive?.contentOrNull ?: "",
                    state = step["state"]?.jsonPrimitive?.contentOrNull ?: "pending",
                )
            }
        }.getOrDefault(emptyList())
    } ?: emptyList()
    return UninstallProgress(
        percent = obj["percent"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull() ?: 0.0,
        steps = steps,
        detail = obj["detail"]?.jsonPrimitive?.contentOrNull.orEmpty(),
    )
}

private fun parseResult(payload: kotlinx.serialization.json.JsonElement): UninstallResult {
    val obj = payload.jsonObject
    fun text(key: String) = obj[key]?.jsonPrimitive?.contentOrNull
    fun flag(key: String) = obj[key]?.jsonPrimitive?.booleanOrNull ?: false
    return UninstallResult(
        ok = flag("ok"),
        error = text("error"),
        detail = text("detail"),
        installDir = text("installDir"),
        appDataKept = flag("appDataKept"),
        downloadsKept = flag("downloadsKept"),
    )
}







