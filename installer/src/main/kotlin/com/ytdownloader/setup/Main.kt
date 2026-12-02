@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.ytdownloader.setup

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController
import top.yukonga.miuix.kmp.theme.defaultTextStyles
import top.yukonga.miuix.kmp.window.MiuixCaptionBar
import top.yukonga.miuix.kmp.window.MiuixWindow
import top.yukonga.miuix.kmp.window.MiuixWindowBackgroundType
import top.yukonga.miuix.kmp.window.MiuixWindowProperties
import top.yukonga.miuix.kmp.window.WindowDraggableArea

private val MiSans: FontFamily = FontFamily(
    Font("fonts/MiSans-Regular.ttf", FontWeight.Normal),
    Font("fonts/MiSans-Medium.ttf", FontWeight.Medium),
    Font("fonts/MiSans-Semibold.ttf", FontWeight.SemiBold),
    Font("fonts/MiSans-Bold.ttf", FontWeight.Bold),
)

private fun styles() = defaultTextStyles().let { base ->
    base.copy(
        main = base.main.copy(fontFamily = MiSans),
        paragraph = base.paragraph.copy(fontFamily = MiSans),
        body1 = base.body1.copy(fontFamily = MiSans),
        body2 = base.body2.copy(fontFamily = MiSans),
        button = base.button.copy(fontFamily = MiSans),
        footnote1 = base.footnote1.copy(fontFamily = MiSans),
        footnote2 = base.footnote2.copy(fontFamily = MiSans),
        headline1 = base.headline1.copy(fontFamily = MiSans),
        headline2 = base.headline2.copy(fontFamily = MiSans),
        subtitle = base.subtitle.copy(fontFamily = MiSans),
        title1 = base.title1.copy(fontFamily = MiSans),
        title2 = base.title2.copy(fontFamily = MiSans),
        title3 = base.title3.copy(fontFamily = MiSans),
        title4 = base.title4.copy(fontFamily = MiSans),
    )
}

@Composable
private fun SetupTheme(content: @Composable () -> Unit) {
    val controller = remember { ThemeController(ColorSchemeMode.System, keyColor = Color(0xFF2F7FF0)) }
    val textStyles = remember { styles() }
    MiuixTheme(controller = controller, textStyles = textStyles, content = content)
}

private enum class Stage { Welcome, Directory, Options, Running, Done, Uninstall }

fun main(args: Array<String>) {
    if (args.any { it.equals("/S", ignoreCase = true) }) {
        runSilentInstall(args)
        return
    }
    runGui(args)
}

/**
 * Silent install: `/S` plus optional `/D=<dir>`.
 *
 * Used by scripted installs and by the packaging smoke test. Shortcuts are created and
 * the application is not launched, which matches the classic installer default.
 */
private fun runSilentInstall(args: Array<String>) {
    val explicitDir = resolveSilentDir(args)
    val client = runCatching { SetupClient.create() }.getOrNull()
        ?: kotlin.system.exitProcess(2)
    try {
        val json = Json { ignoreUnknownKeys = true }
        val info = kotlinx.coroutines.runBlocking { client.call("installer_info") }
            .jsonObject
        val dir = explicitDir?.takeIf { it.isNotBlank() }
            ?: info["defaultDir"]?.jsonPrimitive?.contentOrNull
            ?: "C:\\Program Files\\Mistsora"

        kotlinx.coroutines.runBlocking {
            client.call(
                "install",
                buildJsonObject {
                    put("dir", dir)
                    put("startMenuShortcut", true)
                    put("desktopShortcut", true)
                    put("launchAfterInstall", false)
                },
            )
        }
        client.close()
        kotlin.system.exitProcess(0)
    } catch (error: Throwable) {
        System.err.println("silent install failed: ${error.message}")
        client.close()
        kotlin.system.exitProcess(1)
    }
}

/**
 * Read `/D=<dir>` from the launcher's arguments.
 *
 * Windows splits the command line itself, so an unquoted path with spaces arrives as
 * several tokens (`/D=E:\Some`, `Folder`). Tokens are appended until the path exists,
 * which makes both `/D="E:\Some Folder"` and `/D=E:\Some Folder` work.
 */
private fun resolveSilentDir(args: Array<String>): String? {
    val start = args.indexOfFirst { it.startsWith("/D=", ignoreCase = true) }
    if (start < 0) return null
    val base = args[start].substring(3)
    val tail = args.drop(start + 1).takeWhile { !it.startsWith("/") }
    if (tail.isEmpty()) return base
    var candidate = base
    for (token in tail) {
        candidate = "$candidate $token"
        if (java.io.File(candidate).isDirectory) return candidate
    }
    return candidate
}

private fun runGui(args: Array<String>) = application {
    val uninstallMode = args.any { it == "--uninstall" }
    val client = remember { SetupClient.create() }
    DisposableEffect(Unit) { onDispose { client.close() } }

    SetupTheme {
        val windowState = rememberWindowState(size = DpSize(760.dp, 620.dp))
        val isDark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
        MiuixWindow(
            state = windowState,
            onCloseRequest = {
                client.close()
                exitApplication()
            },
            title = if (uninstallMode) "卸载 Mistsora" else "安装 Mistsora",
            decoration = androidx.compose.ui.window.WindowDecoration.Undecorated(),
            transparent = true,
            resizable = false,
            properties = MiuixWindowProperties.default(
                captionButtonIsDarkTheme = isDark,
                backgroundIsDarkTheme = isDark,
                backgroundType = MiuixWindowBackgroundType.None,
                minSize = DpSize(760.dp, 620.dp),
            ),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(12.dp)),
            ) {
            SetupBackdrop {
            Column(modifier = Modifier.fillMaxSize()) {
                WindowDraggableArea()
                MiuixCaptionBar { }
                SetupApp(client, uninstallMode)
            }
            }
            }
        }
    }
}

private fun Color.luminance(): Float {
    val red = ((red + 0.055f) / 1.055f).let { if (it <= 0.04045f) red / 12.92f else Math.pow(it.toDouble(), 2.4).toFloat() }
    val green = ((green + 0.055f) / 1.055f).let { if (it <= 0.04045f) green / 12.92f else Math.pow(it.toDouble(), 2.4).toFloat() }
    val blue = ((blue + 0.055f) / 1.055f).let { if (it <= 0.04045f) blue / 12.92f else Math.pow(it.toDouble(), 2.4).toFloat() }
    return 0.2126f * red + 0.7152f * green + 0.0722f * blue
}

@Composable
private fun SetupApp(client: SetupClient, uninstallMode: Boolean) {
    val scope = rememberCoroutineScope()
    val json = remember { Json { ignoreUnknownKeys = true } }

    var stage by remember { mutableStateOf(if (uninstallMode) Stage.Uninstall else Stage.Welcome) }
    var installDir by remember { mutableStateOf("") }
    var existingInstall by remember { mutableStateOf<String?>(null) }
    var payloadBytes by remember { mutableStateOf(0L) }
    var payloadFiles by remember { mutableStateOf(0) }
    var version by remember { mutableStateOf("1.0.4") }
    var startMenu by remember { mutableStateOf(true) }
    var desktop by remember { mutableStateOf(true) }
    var launchAfter by remember { mutableStateOf(true) }
    var removeAppData by remember { mutableStateOf(false) }
    var removeDownloads by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableStateOf(SetupProgress()) }
    var finished by remember { mutableStateOf<SetupFinished?>(null) }
    var pickerOpen by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val info = runCatching {
            val result = client.call("installer_info").jsonObject
            version = result["version"]?.jsonPrimitive?.contentOrNull ?: version
            payloadBytes = result["payloadBytes"]?.jsonPrimitive?.longOrNull ?: 0L
            payloadFiles = result["payloadFiles"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0
            existingInstall = result["existingInstall"]?.jsonPrimitive?.contentOrNull
            installDir = existingInstall ?: result["defaultDir"]?.jsonPrimitive?.contentOrNull.orEmpty()
            existingInstall != null
        }.getOrElse {
            message = "无法读取安装信息：${it.message}"
            false
        }
        if (info) stage = if (uninstallMode) Stage.Uninstall else Stage.Directory
    }

    LaunchedEffect(Unit) {
        client.events.collect { (name, payload) ->
            when (name) {
                "setup:progress" -> progress = parseProgress(payload)
                "setup:finished" -> finished = parseFinished(payload)
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
    Column(modifier = Modifier.fillMaxSize().padding(28.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        AnimatedContent(
            targetState = stage,
            transitionSpec = {
                (fadeIn(tween(240)) + slideInHorizontally { it / 14 }) togetherWith
                    (fadeOut(tween(150)) + slideOutHorizontally { -it / 14 })
            },
            label = "setupStage",
        ) { current ->
        Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        when (current) {
            Stage.Welcome -> WelcomePage(
                version = version,
                onAccept = { stage = if (existingInstall != null) Stage.Options else Stage.Directory },
                onExit = { client.close(); throw IllegalStateException("cancelled") },
            )

            Stage.Directory -> DirectoryPage(
                dir = installDir,
                onDir = { installDir = it },
                message = message,
                onDefault = {
                    scope.launch {
                        runCatching {
                            val info = client.call("installer_info").jsonObject
                            installDir = info["defaultDir"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        }
                    }
                },
                onBrowse = {
                    scope.launch {
                        val picked = withContext(Dispatchers.IO) {
                            NativeFolderPicker.pick("选择安装位置", installDir)
                        }
                        if (picked != null) {
                            installDir = picked
                            message = null
                        }
                    }
                },
                onNext = {
                    scope.launch {
                        val params = buildJsonObject { put("dir", installDir) }
                        val result = runCatching { client.call("validate_dir", params).jsonObject }.getOrNull()
                        val ok = result?.get("ok")?.jsonPrimitive?.booleanOrNull == true
                        message = if (ok) null else result?.get("message")?.jsonPrimitive?.contentOrNull ?: "目录不可用"
                        if (ok) {
                            // A bare drive root becomes "<drive>\Mistsora" from here on.
                            installDir = normalizeInstallDir(installDir)
                            stage = Stage.Options
                        }
                    }
                },
            )

            Stage.Options -> OptionsPage(
                dir = installDir,
                payloadBytes = payloadBytes,
                payloadFiles = payloadFiles,
                startMenu = startMenu,
                desktop = desktop,
                launchAfter = launchAfter,
                onStartMenu = { startMenu = it },
                onDesktop = { desktop = it },
                onLaunchAfter = { launchAfter = it },
                onBack = { stage = Stage.Directory },
                onInstall = {
                    stage = Stage.Running
                    progress = SetupProgress()
                    finished = null
                    scope.launch {
                        val params = buildJsonObject {
                            put("dir", installDir)
                            put("startMenuShortcut", startMenu)
                            put("desktopShortcut", desktop)
                            put("launchAfterInstall", launchAfter)
                        }
                        runCatching { client.call("install", params) }
                            .onFailure { message = it.message }
                        stage = Stage.Done
                    }
                },
            )

            Stage.Uninstall -> UninstallPage(
                dir = existingInstall ?: installDir,
                removeAppData = removeAppData,
                removeDownloads = removeDownloads,
                onRemoveAppData = { removeAppData = it },
                onRemoveDownloads = { removeDownloads = it },
                onCancel = { client.close(); kotlin.system.exitProcess(0) },
                onUninstall = {
                    stage = Stage.Running
                    progress = SetupProgress()
                    finished = null
                    scope.launch {
                        val params = buildJsonObject {
                            put("dir", existingInstall ?: installDir)
                            put("removeAppData", removeAppData)
                            put("removeDownloads", removeDownloads)
                        }
                        runCatching { client.call("uninstall", params) }
                            .onFailure { message = it.message }
                        stage = Stage.Done
                    }
                },
            )

            Stage.Running -> RunningPage(
                progress = progress,
                mode = if (uninstallMode) "uninstall" else "install",
                onCancel = {
                    scope.launch { runCatching { client.call("cancel") } }
                },
            )

            Stage.Done -> DonePage(
                finished = finished,
                message = message,
                uninstallMode = uninstallMode,
                onOpen = {
                    scope.launch {
                        val dir = finished?.installDir ?: installDir
                        runCatching { client.call("open_in_explorer", buildJsonObject { put("path", dir) }) }
                    }
                },
                onLaunch = {
                    scope.launch {
                        runCatching { client.call("launch", buildJsonObject { put("dir", finished?.installDir ?: installDir) }) }
                    }
                },
                onClose = {
                    client.close()
                    kotlin.system.exitProcess(0)
                },
            )
        }
        }
        }
    }
}
}

private fun parseProgress(payload: kotlinx.serialization.json.JsonElement): SetupProgress {
    val obj: JsonObject = payload.jsonObject
    val steps = obj["steps"]?.let { element ->
        runCatching {
            element.jsonArray.mapNotNull { item ->
                val step = item.jsonObject
                StepInfo(
                    id = step["id"]?.jsonPrimitive?.contentOrNull ?: "",
                    label = step["label"]?.jsonPrimitive?.contentOrNull ?: "",
                    state = step["state"]?.jsonPrimitive?.contentOrNull ?: "pending",
                )
            }
        }.getOrDefault(emptyList())
    } ?: emptyList()
    return SetupProgress(
        percent = obj["percent"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull() ?: 0.0,
        steps = steps,
        detail = obj["detail"]?.jsonPrimitive?.contentOrNull.orEmpty(),
    )
}

private fun parseFinished(payload: kotlinx.serialization.json.JsonElement): SetupFinished {
    val obj = payload.jsonObject
    fun text(key: String) = obj[key]?.jsonPrimitive?.contentOrNull
    fun flag(key: String) = obj[key]?.jsonPrimitive?.booleanOrNull ?: false
    return SetupFinished(
        ok = flag("ok"),
        mode = text("mode") ?: "install",
        installDir = text("installDir"),
        error = text("error"),
        detail = text("detail"),
        appDataKept = flag("appDataKept"),
        downloadsKept = flag("downloadsKept"),
        keptDataPath = text("keptDataPath"),
    )
}

internal fun human(bytes: Long): String {
    if (bytes <= 0) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB")
    var value = bytes.toDouble()
    var index = 0
    while (value >= 1024 && index < units.lastIndex) {
        value /= 1024
        index++
    }
    return "%.1f %s".format(value, units[index])
}

/** "E:" / "E:\" become "<drive>\Mistsora"; every other path is returned as typed. */
private fun normalizeInstallDir(raw: String): String {
    val trimmed = raw.trim()
    val withoutTrailing = trimmed.trimEnd('\\', '/')
    val isDriveRoot = withoutTrailing.length == 2 &&
        withoutTrailing[1] == ':' &&
        withoutTrailing[0].isLetter()
    return if (isDriveRoot) {
        val root = java.io.File(trimmed)
        val target = root.resolve("Mistsora")
        // A stray <drive>\bin (old JRE) makes the launcher pick the wrong Java, so nest
        // one level deeper in that case.
        if (java.io.File(root, "bin").isDirectory) java.io.File(target, "app").absolutePath
        else target.absolutePath
    } else trimmed
}

