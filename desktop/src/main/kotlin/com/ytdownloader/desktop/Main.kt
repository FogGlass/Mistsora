@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.ytdownloader.desktop

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.ytdownloader.desktop.backend.BackendClient
import com.ytdownloader.desktop.model.AppSettings
import com.ytdownloader.desktop.ui.AboutPage
import com.ytdownloader.desktop.ui.FlowingBackdrop
import com.ytdownloader.desktop.ui.FavoritesPage
import com.ytdownloader.desktop.ui.HistoryPage
import com.ytdownloader.desktop.ui.HomePage
import com.ytdownloader.desktop.ui.Page
import com.ytdownloader.desktop.ui.QueuePage
import com.ytdownloader.desktop.ui.SettingsPage
import com.ytdownloader.desktop.ui.SideRail
import com.ytdownloader.desktop.ui.SnapGlyphButton
import com.ytdownloader.desktop.ui.SnapLayoutFlyout
import com.ytdownloader.desktop.ui.SnapPlacement
import com.ytdownloader.desktop.ui.StarIcon
import com.ytdownloader.desktop.ui.applySnapPlacement
import com.ytdownloader.desktop.ui.YtTheme
import com.ytdownloader.desktop.ui.Yt
import com.ytdownloader.desktop.ui.motionDurationMillis
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.dnd.DnDConstants
import java.awt.dnd.DropTarget
import java.awt.dnd.DropTargetAdapter
import java.awt.dnd.DropTargetDropEvent
import top.yukonga.miuix.kmp.basic.NavigationRail
import top.yukonga.miuix.kmp.basic.NavigationRailItem
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.rememberNavigationRailState
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Folder
import top.yukonga.miuix.kmp.icon.extended.Home
import top.yukonga.miuix.kmp.icon.extended.Info
import top.yukonga.miuix.kmp.icon.extended.Settings
import top.yukonga.miuix.kmp.icon.extended.VerticalSplit
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.LocalMiuixWindowInfo
import top.yukonga.miuix.kmp.window.MiuixCaptionBar
import top.yukonga.miuix.kmp.window.MiuixWindow
import top.yukonga.miuix.kmp.window.MiuixWindowBackgroundType
import top.yukonga.miuix.kmp.window.MiuixWindowProperties
import top.yukonga.miuix.kmp.window.WindowDraggableArea

fun main(args: Array<String>) {
    // The Add/Remove Programs entry runs `Mistsora.exe --uninstall`; `/S` keeps it
    // silent for scripted removal. Everything else is the normal application.
    if (args.any { it == "--uninstall" }) {
        com.ytdownloader.desktop.setup.runUninstaller(args)
        return
    }
    runApplication(args)
}

private fun runApplication(args: Array<String>) = application {
    val client = remember { BackendClient.create() }
    val scope = rememberCoroutineScope()
    val appState = remember { AppState(client, scope) }
    val settings by appState.settings.collectAsState()

    DisposableEffect(Unit) {
        onDispose { client.close() }
    }

    // Miuix's `ColorSchemeMode.System` samples the OS theme once, when the controller is
    // created, so switching Windows between light and dark did nothing until a restart.
    // Polling the registry keeps "跟随系统" actually following.
    var osDark by remember { mutableStateOf(readOsDarkTheme() ?: true) }
    LaunchedEffect(settings?.appearance?.theme) {
        if (settings?.appearance?.theme != "system") return@LaunchedEffect
        while (isActive) {
            delay(3000)
            val current = withContext(Dispatchers.IO) { readOsDarkTheme() }
            if (current != null && current != osDark) osDark = current
        }
    }
    val resolved = settings?.let { value ->
        if (value.appearance.theme == "system") {
            value.copy(appearance = value.appearance.copy(theme = if (osDark) "dark" else "light"))
        } else {
            value
        }
    }

    YtTheme(resolved) {
        // `sun.java2d.uiScale` is honoured by Compose, so a 1320×860 logical window becomes
        // 1980×1290 at 150% and 2640×1720 at 200% — measured, exact. A 1080p screen cannot
        // show the 200% case (its logical area is only 960×540), which is a property of the
        // screen rather than of the window; on a 4K display the same window fits.
        val windowState = rememberWindowState(size = DpSize(1320.dp, 860.dp))
        var page by remember { mutableStateOf(Page.Home) }
        // `onPreviewKeyEvent` is not a FrameWindowScope lambda, so the AWT window is
        // captured once from `init` and reused by the snapping shortcuts.
        val windowHolder = remember { mutableStateOf<androidx.compose.ui.awt.ComposeWindow?>(null) }
        // Rounded window corners must disappear when maximised, otherwise the desktop
        // shows through the four corners of a full-screen window.
        var maximized by remember { mutableStateOf(false) }
        LaunchedEffect(windowHolder.value) {
            val target = windowHolder.value ?: return@LaunchedEffect
            while (true) {
                val maximizedByState = (target.extendedState and java.awt.Frame.MAXIMIZED_BOTH) ==
                    java.awt.Frame.MAXIMIZED_BOTH
                // Undecorated windows can report the state late; treating "covers the whole
                // screen" as maximised keeps the corners square in every case.
                val screen = target.graphicsConfiguration?.bounds
                val coversScreen = screen != null &&
                    target.width >= screen.width - 4 && target.height >= screen.height - 4
                // Windows leaves a few pixels of invisible resize frame on a maximised
                // undecorated window; snapping the bounds to the screen closes the gap.
                if (maximizedByState && screen != null && target.bounds != screen) {
                    target.bounds = screen
                }
                maximized = maximizedByState || coversScreen
                kotlinx.coroutines.delay(200)
            }
        }
        val windowRadius = if (maximized) 0.dp else 12.dp
        val isDark = MiuixTheme.colorScheme.surface.luminance() < 0.5f

        // Java's URLConnection does not read HTTP_PROXY, so thumbnails and any in-app HTTP
        // would bypass the user's proxy. Mirror the network settings into JVM properties.
        LaunchedEffect(settings?.network) {
            val network = settings?.network
            val props = System.getProperties()
            props.remove("http.proxyHost"); props.remove("http.proxyPort")
            props.remove("https.proxyHost"); props.remove("https.proxyPort")

            fun applyProxy(value: String) {
                val withoutScheme = value.substringAfter("://", value)
                val host = withoutScheme.substringBefore(':').trim()
                val port = withoutScheme.substringAfter(':', "8080").substringBefore('/').trim()
                if (host.isEmpty()) return
                props["http.proxyHost"] = host
                props["http.proxyPort"] = port.ifEmpty { "8080" }
                props["https.proxyHost"] = host
                props["https.proxyPort"] = port.ifEmpty { "8080" }
            }

            when {
                network == null || network.proxyMode == "none" -> {
                    // No explicit setting: still honour the proxy env vars that yt-dlp
                    // already follows, otherwise thumbnails cannot be fetched at all.
                    val envProxy = System.getenv("HTTPS_PROXY")
                        ?: System.getenv("https_proxy")
                        ?: System.getenv("HTTP_PROXY")
                        ?: System.getenv("http_proxy")
                    if (envProxy.isNullOrBlank()) {
                        props["java.net.useSystemProxies"] = "false"
                    } else {
                        applyProxy(envProxy)
                    }
                }
                network.proxyMode == "system" -> {
                    props["java.net.useSystemProxies"] = "true"
                }
                else -> {
                    applyProxy(network.proxyUrl.trim())
                }
            }
        }

        MiuixWindow(
            state = windowState,
            onCloseRequest = {
                scope.launch { client.shutdown() }
                exitApplication()
            },
            title = "Mistsora",
            decoration = androidx.compose.ui.window.WindowDecoration.Undecorated(),
            transparent = true,
            onPreviewKeyEvent = { event ->
                if (event.type != KeyEventType.KeyDown) {
                    false
                } else if (event.isCtrlPressed && event.isAltPressed) {
                    // Ctrl+Alt+方向键 mirrors the Windows snapping shortcuts.
                    val w = windowHolder.value
                    if (w == null) {
                        false
                    } else {
                        when (event.key) {
                            Key.DirectionLeft -> {
                                applySnapPlacement(w, SnapPlacement.LeftHalf)
                                true
                            }
                            Key.DirectionRight -> {
                                applySnapPlacement(w, SnapPlacement.RightHalf)
                                true
                            }
                            Key.DirectionUp -> {
                                applySnapPlacement(w, SnapPlacement.Full)
                                true
                            }
                            Key.DirectionDown -> {
                                w.extendedState = java.awt.Frame.NORMAL
                                true
                            }
                            else -> false
                        }
                    }
                } else if (!event.isCtrlPressed) {
                    false
                } else {
                    when (event.key) {
                        Key.One -> { page = Page.Home; true }
                        Key.Two -> { page = Page.Queue; true }
                        Key.Three -> { page = Page.History; true }
                        Key.Four -> { page = Page.Favorites; true }
                        Key.Five -> { page = Page.Settings; true }
                        Key.Six -> { page = Page.About; true }
                        Key.N, Key.L -> { page = Page.Home; appState.requestFocusUrl(); true }

                        Key.Enter -> {
                            page = Page.Home
                            appState.requestSubmit()
                            true
                        }
                        Key.Comma -> { page = Page.Settings; true }
                        else -> false
                    }
                }
            },
            init = { window ->
                windowHolder.value = window
                // Never inherit an always-on-top state; a leftover WM_TOPMOST makes the
                // window float above everything and is not what the app asks for.
                window.isAlwaysOnTop = false
                installDropTarget(window) { text -> appState.offerUrl(text) }
            },
            properties = MiuixWindowProperties.default(
                captionButtonIsDarkTheme = isDark,
                backgroundIsDarkTheme = isDark,
                backgroundType = MiuixWindowBackgroundType.None,
                minSize = DpSize(900.dp, 620.dp),
            ),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(windowRadius)),
            ) {
            AppShell(
                appState = appState,
                settings = settings,
                isDark = isDark,
                page = page,
                onPage = { page = it },
                window = window,
            )
            }
        }
    }
}

@Composable
private fun AppShell(
    appState: AppState,
    settings: AppSettings?,
    isDark: Boolean,
    page: Page,
    onPage: (Page) -> Unit,
    window: androidx.compose.ui.awt.ComposeWindow,
) {
    val captionHeight = LocalMiuixWindowInfo.current.captionBarHeight
    val connected by appState.connected.collectAsState()
    val error by appState.error.collectAsState()
    val pendingUrl by appState.pendingUrl.collectAsState()

    // The rail is now a fixed 64 dp column, so the expanded/collapsed rail state is gone;
    // the setting only decides whether the 10 sp captions are drawn.
    LaunchedEffect(pendingUrl) {
        if (pendingUrl != null) onPage(Page.Home)
    }
    LaunchedEffect(settings?.general?.watchClipboard) {
        if (settings?.general?.watchClipboard != true) return@LaunchedEffect
        var last = ""
        while (isActive) {
            delay(1800)
            val text = withContext(Dispatchers.IO) { readClipboardText() }?.trim().orEmpty()
            if (text != last && looksLikeMediaUrl(text)) {
                last = text
                appState.offerUrl(text)
            }
        }
    }

    val contentPadding = if (settings?.appearance?.compact == true) 10.dp else 16.dp
    var snapOpen by remember { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxSize()) {
    FlowingBackdrop(animate = settings?.appearance?.motion != "reduced") {
    Column(modifier = Modifier.fillMaxSize()) {
        if (captionHeight > 0.dp) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(captionHeight)
            ) {
                WindowDraggableArea()
                MiuixCaptionBar {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.weight(1f))
                    }
                }
            }
        }

        Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
            SideRail(
                selected = page,
                showLabels = settings?.appearance?.showSidebarLabels == true,
                onSelect = onPage,
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(contentPadding),
            ) {
                if (!connected && error != null) {
                    ErrorPage(
                        message = error ?: "无法连接后端",
                        onRetry = appState::retryConnect,
                    )
                } else {
                    val duration = motionDurationMillis(settings?.appearance?.motion ?: "system")
                    Crossfade(
                        targetState = page,
                        animationSpec = tween(durationMillis = duration, easing = LinearEasing),
                        label = "page",
                    ) { target ->
                        when (target) {
                            Page.Home -> HomePage(appState) { onPage(Page.Queue) }
                            Page.Queue -> QueuePage(appState)
                            Page.History -> HistoryPage(appState)
                            Page.Favorites -> FavoritesPage(appState)
                            Page.Settings -> SettingsPage(appState)
                            Page.About -> AboutPage(appState)
                        }
                    }
                }
            }
        }
    }

        // Borderless window: the system Snap Layouts flyout needs WM_NCHITTEST, so the
        // app offers its own from the caption bar.
        if (snapOpen) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 12.dp, top = captionHeight + 6.dp),
            ) {
                SnapLayoutFlyout { placement ->
                    snapOpen = false
                    applySnapPlacement(window, placement)
                }
            }
        }
    }
    }
}

@Composable
private fun ErrorPage(message: String, onRetry: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(16.dp),
    ) {
        Text("后端未连接", style = MiuixTheme.textStyles.title2)
        Text(message, style = MiuixTheme.textStyles.body2)
        top.yukonga.miuix.kmp.basic.Button(onClick = onRetry) {
            Text("重试")
        }
    }
}

private fun readClipboardText(): String? = runCatching {
    Toolkit.getDefaultToolkit().systemClipboard.getData(DataFlavor.stringFlavor) as? String
}.getOrNull()

/**
 * Whether Windows is currently in dark mode for applications.
 *
 * `AppsUseLightTheme` is a per-user DWORD under `Themes\Personalize`; `reg query` is the
 * cheapest way to read it without adding a JNI/JNA bridge. Returns null when the key is
 * missing (older builds), which keeps the previous appearance.
 */
private fun readOsDarkTheme(): Boolean? = runCatching {
    val process = ProcessBuilder(
        "reg", "query",
        "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize",
        "/v", "AppsUseLightTheme",
    ).redirectErrorStream(true).start()
    val output = process.inputStream.bufferedReader().readText()
    process.waitFor()
    val value = Regex("AppsUseLightTheme\\s+REG_DWORD\\s+0x([0-9a-fA-F]+)").find(output)
        ?.groupValues?.get(1)?.toIntOrNull(16)
    value?.let { it == 0 }
}.getOrNull()

private fun installDropTarget(window: java.awt.Window, onText: (String) -> Unit) {
    val target = object : DropTargetAdapter() {
        override fun drop(event: DropTargetDropEvent) {
            event.acceptDrop(DnDConstants.ACTION_COPY)
            val transfer = event.transferable
            val text = runCatching {
                when {
                    transfer.isDataFlavorSupported(DataFlavor.stringFlavor) ->
                        transfer.getTransferData(DataFlavor.stringFlavor) as? String
                    transfer.isDataFlavorSupported(DataFlavor.javaFileListFlavor) -> {
                        @Suppress("UNCHECKED_CAST")
                        val files = transfer.getTransferData(DataFlavor.javaFileListFlavor) as? List<java.io.File>
                        files?.firstOrNull()?.absolutePath
                    }
                    else -> null
                }
            }.getOrNull()
            event.dropComplete(text != null)
            if (!text.isNullOrBlank()) onText(text)
        }
    }

    // AWT decides the drop target from the *deepest* component under the pointer. A
    // DropTarget on the Window alone never fires, because ComposePanel (the content) sits
    // on top of it. Register on every descendant, and on children that appear later.
    fun attach(component: java.awt.Component) {
        DropTarget(component, DnDConstants.ACTION_COPY, target, true)
        if (component is java.awt.Container) {
            component.components.forEach { attach(it) }
            component.addContainerListener(object : java.awt.event.ContainerAdapter() {
                override fun componentAdded(event: java.awt.event.ContainerEvent) {
                    attach(event.child)
                }
            })
        }
    }
    attach(window)
}




























