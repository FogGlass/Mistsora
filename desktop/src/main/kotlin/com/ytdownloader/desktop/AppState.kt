package com.ytdownloader.desktop

import com.ytdownloader.desktop.backend.BackendClient
import com.ytdownloader.desktop.model.AppInfo
import com.ytdownloader.desktop.model.AppSettings
import com.ytdownloader.desktop.model.AppearanceSettings
import com.ytdownloader.desktop.model.BackendEvent
import com.ytdownloader.desktop.model.CookieFileCheck
import com.ytdownloader.desktop.model.CookieSettings
import com.ytdownloader.desktop.model.CookieStatus
import com.ytdownloader.desktop.model.DownloadProgress
import com.ytdownloader.desktop.model.DownloadRequest
import com.ytdownloader.desktop.model.DownloadTask
import com.ytdownloader.desktop.model.EnqueueResult
import com.ytdownloader.desktop.model.FavoriteEntry
import com.ytdownloader.desktop.model.HistoryEntry
import com.ytdownloader.desktop.model.MediaProbe
import com.ytdownloader.desktop.model.QueueSummary
import com.ytdownloader.desktop.model.RuntimeStatus
import com.ytdownloader.desktop.model.UrlCheck
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

class AppState(
    private val client: BackendClient,
    private val scope: CoroutineScope,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        // Rust's FormatSelection has non-optional primitives such as `hdr`; omitting a
        // default would make the backend reject the request with "missing field".
        encodeDefaults = true
    }

    private val _settings = MutableStateFlow<AppSettings?>(null)
    private val _runtime = MutableStateFlow<RuntimeStatus?>(null)
    private val _tasks = MutableStateFlow<List<DownloadTask>>(emptyList())
    private val _history = MutableStateFlow<List<HistoryEntry>>(emptyList())
    private val _favorites = MutableStateFlow<List<FavoriteEntry>>(emptyList())
    private val _cookieStatus = MutableStateFlow<CookieStatus?>(null)
    private val _cookieCheck = MutableStateFlow<CookieFileCheck?>(null)
    private val _summary = MutableStateFlow(QueueSummary())
    private val _info = MutableStateFlow<AppInfo?>(null)
    private val _dataRoot = MutableStateFlow("")
    private val _connected = MutableStateFlow(false)
    private val _loading = MutableStateFlow(true)
    private val _error = MutableStateFlow<String?>(null)
    private val _lastSave = MutableStateFlow("")
    private val _pendingUrl = MutableStateFlow<String?>(null)
    private val _focusUrlRequests = MutableStateFlow(0)
    private val _submitRequests = MutableStateFlow(0)

    val settings: StateFlow<AppSettings?> = _settings.asStateFlow()
    val runtime: StateFlow<RuntimeStatus?> = _runtime.asStateFlow()
    val tasks: StateFlow<List<DownloadTask>> = _tasks.asStateFlow()
    val history: StateFlow<List<HistoryEntry>> = _history.asStateFlow()
    val favorites: StateFlow<List<FavoriteEntry>> = _favorites.asStateFlow()
    val cookieStatus: StateFlow<CookieStatus?> = _cookieStatus.asStateFlow()
    val cookieCheck: StateFlow<CookieFileCheck?> = _cookieCheck.asStateFlow()
    val summary: StateFlow<QueueSummary> = _summary.asStateFlow()
    val info: StateFlow<AppInfo?> = _info.asStateFlow()
    val dataRoot: StateFlow<String> = _dataRoot.asStateFlow()
    val connected: StateFlow<Boolean> = _connected.asStateFlow()
    val loading: StateFlow<Boolean> = _loading.asStateFlow()
    val error: StateFlow<String?> = _error.asStateFlow()
    val lastSave: StateFlow<String> = _lastSave.asStateFlow()
    val pendingUrl: StateFlow<String?> = _pendingUrl.asStateFlow()
    val focusUrlRequests: StateFlow<Int> = _focusUrlRequests.asStateFlow()
    val submitRequests: StateFlow<Int> = _submitRequests.asStateFlow()

    init {
        scope.launch {
            client.events.collect(::onEvent)
        }
        scope.launch {
            connect()
        }
    }

    private suspend fun connect() {
        _loading.value = true
        try {
            val hello = client.call("hello").jsonObject
            _dataRoot.value = hello["dataRoot"]?.jsonPrimitive?.content.orEmpty()

            _settings.value = decode(client.call("get_settings"))
            _info.value = decode(client.call("app_info"))
            _connected.value = true
            refreshTasks()
            // Push updates are handled by the single collector started in `init`; this
            // method runs again on every reconnect, and a collector per connect would
            // handle each event once per attempt.
            refreshSummary()
            refreshLibrary()
            refreshCookieStatus()
            _runtime.value = decode(client.call("runtime_status"))
            _error.value = null
        } catch (error: Throwable) {
            _connected.value = false
            _error.value = error.message ?: "无法连接后端"
        } finally {
            _loading.value = false
        }
    }

    fun retryConnect() {
        scope.launch { connect() }
    }

    fun offerUrl(url: String) {
        val trimmed = url.trim().take(4096)
        // Only real links are offered to the URL field. Without this check a copied file
        // path or arbitrary clipboard text was pushed into the box and parsed as a link.
        if (trimmed.isNotEmpty() && looksLikeMediaUrl(trimmed)) {
            _pendingUrl.value = trimmed
        }
    }

    fun consumePendingUrl() {
        _pendingUrl.value = null
    }

    fun requestFocusUrl() {
        _focusUrlRequests.value += 1
    }

    fun requestSubmit() {
        _submitRequests.value += 1
    }

    fun refreshRuntime() {
        scope.launch {
            runCatching { decode<RuntimeStatus>(client.call("runtime_status")) }
                .onSuccess { _runtime.value = it }
                .onFailure { _error.value = it.message }
        }
    }

    fun refreshTasks() {
        scope.launch {
            runCatching {
                _tasks.value = decode(client.call("list_tasks"))
                _summary.value = decode(client.call("queue_summary"))
            }.onFailure { _error.value = it.message }
        }
    }

    fun refreshSummary() {
        scope.launch {
            runCatching { _summary.value = decode(client.call("queue_summary")) }
        }
    }

    fun refreshLibrary() {
        scope.launch {
            runCatching {
                _history.value = decode(
                    client.call("history_list", buildJsonObject { put("limit", 1000) }),
                )
                _favorites.value = decode(client.call("favorites_list"))
            }.onFailure { error -> _error.value = error.message }
        }
    }

    fun removeHistory(id: String) {
        scope.launch {
            runCatching {
                client.call("history_remove", buildJsonObject { put("id", id) })
                refreshLibrary()
            }.onFailure { _error.value = it.message }
        }
    }

    fun clearHistory(onlyFailed: Boolean = false) {
        scope.launch {
            runCatching {
                client.call("history_clear", buildJsonObject { put("onlyFailed", onlyFailed) })
                refreshLibrary()
            }.onFailure { _error.value = it.message }
        }
    }

    fun openPath(path: String?) {
        if (path.isNullOrBlank()) return
        scope.launch {
            runCatching { client.call("open_path", buildJsonObject { put("path", path) }) }
                .onFailure { _error.value = it.message }
        }
    }

    fun revealPath(path: String?) {
        if (path.isNullOrBlank()) return
        scope.launch {
            runCatching { client.call("reveal_path", buildJsonObject { put("path", path) }) }
                .onFailure { _error.value = it.message }
        }
    }

    fun addFavorite(probe: MediaProbe) {
        scope.launch {
            try {
                val entry = FavoriteEntry(
                    id = java.util.UUID.randomUUID().toString(),
                    url = probe.webpageUrl,
                    title = probe.title,
                    thumbnail = probe.thumbnail,
                    uploader = probe.uploader,
                    duration = probe.duration,
                    createdAt = java.time.LocalDateTime.now()
                        .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")),
                )
                _favorites.value = decode(
                    client.call(
                        "favorites_upsert",
                        buildJsonObject { put("entry", json.encodeToJsonElement(entry)) },
                    ),
                )
                _lastSave.value = "已加入收藏"
            } catch (error: Throwable) {
                _error.value = error.message ?: "收藏失败"
            }
        }
    }

    fun refreshCookieStatus(cookies: CookieSettings? = null) {
        scope.launch {
            runCatching {
                val params = if (cookies == null) {
                    buildJsonObject { }
                } else {
                    buildJsonObject { put("cookies", json.encodeToJsonElement(cookies)) }
                }
                _cookieStatus.value = decode(client.call("cookie_status", params))
            }.onFailure { _error.value = it.message }
        }
    }

    fun validateCookieFile(path: String) {
        scope.launch {
            runCatching {
                _cookieCheck.value = decode(
                    client.call("validate_cookie_file", buildJsonObject { put("path", path) }),
                )
            }.onFailure { _error.value = it.message }
        }
    }

    fun removeFavorite(id: String) {
        scope.launch {
            runCatching {
                _favorites.value = decode(
                    client.call("favorites_remove", buildJsonObject { put("id", id) }),
                )
            }.onFailure { _error.value = it.message }
        }
    }

    suspend fun validateUrls(text: String): List<UrlCheck> = decode(
        client.call("validate_urls", buildJsonObject { put("text", text) }),
    )

    suspend fun probe(url: String, playlist: Boolean, ignoreCookies: Boolean = false): MediaProbe =
        decode(
            client.call(
                "probe_url",
                buildJsonObject {
                    put("url", url)
                    put("playlist", playlist)
                    put("ignoreCookies", ignoreCookies)
                },
            ),
        )

    suspend fun probePlaylist(url: String, limit: Int? = null): MediaProbe = decode(
        client.call(
            "probe_playlist",
            buildJsonObject {
                put("url", url)
                if (limit != null && limit > 0) put("limit", limit)
            },
        ),
    )

    suspend fun cancelProbe(): Boolean = decode(client.call("cancel_probe"))

    suspend fun enqueue(requests: List<DownloadRequest>): EnqueueResult {
        val result = decode<EnqueueResult>(
            client.call(
                "enqueue_downloads",
                buildJsonObject { put("requests", json.encodeToJsonElement(requests)) },
            ),
        )
        refreshTasks()
        return result
    }

    fun pauseTask(id: String) = taskAction("pause_task", id)
    fun resumeTask(id: String) = taskAction("resume_task", id)
    fun cancelTask(id: String) = taskAction("cancel_task", id)
    fun retryTask(id: String, fromScratch: Boolean = false) {
        scope.launch {
            runCatching {
                client.call(
                    "retry_task",
                    buildJsonObject {
                        put("id", id)
                        put("fromScratch", fromScratch)
                    },
                )
                refreshTasks()
            }.onFailure { _error.value = it.message }
        }
    }

    fun retryMerge(id: String) = taskAction("retry_merge", id)

    fun removeTask(id: String, deleteFiles: Boolean = false) {
        scope.launch {
            runCatching {
                client.call(
                    "remove_task",
                    buildJsonObject {
                        put("id", id)
                        put("deleteFiles", deleteFiles)
                    },
                )
                refreshTasks()
            }.onFailure { _error.value = it.message }
        }
    }

    fun clearFinished(includeFailed: Boolean = false) {
        scope.launch {
            runCatching {
                client.call(
                    "clear_finished_tasks",
                    buildJsonObject { put("includeFailed", includeFailed) },
                )
                refreshTasks()
            }.onFailure { _error.value = it.message }
        }
    }

    private fun taskAction(method: String, id: String) {
        scope.launch {
            runCatching {
                client.call(method, buildJsonObject { put("id", id) })
                refreshTasks()
            }.onFailure { _error.value = it.message }
        }
    }

    /** Persists a new download directory immediately (used by the picker on Home). */
    fun setOutputDir(path: String) {
        val current = _settings.value ?: return
        val updated = current.copy(downloads = current.downloads.copy(outputDir = path))
        _settings.value = updated
        saveSettings(updated)
    }

    fun updateAppearance(appearance: AppearanceSettings) {
        val current = _settings.value ?: return
        // Apply locally first so the preview is instant even before the backend answers.
        _settings.value = current.copy(appearance = appearance)
        saveSettings(current.copy(appearance = appearance))
    }

    fun saveSettings(settings: AppSettings) {
        scope.launch {
            try {
                val patch = buildJsonObject {
                    put("patch", buildJsonObject {
                        put("general", json.encodeToJsonElement(settings.general))
                        put("downloads", json.encodeToJsonElement(settings.downloads))
                        put("youtube", json.encodeToJsonElement(settings.youtube))
                        put("cookies", json.encodeToJsonElement(settings.cookies))
                        put("network", json.encodeToJsonElement(settings.network))
                        put("appearance", json.encodeToJsonElement(settings.appearance))
                        put("advanced", json.encodeToJsonElement(settings.advanced))
                        put("limits", json.encodeToJsonElement(settings.limits))
                    })
                }
                val updated = decode<AppSettings>(client.call("update_settings", patch))
                _settings.value = updated
                _lastSave.value = "已保存"
                refreshCookieStatus()
            } catch (error: Throwable) {
                _error.value = error.message ?: "保存设置失败"
            }
        }
    }

    fun shutdown() {
        scope.launch(Dispatchers.IO) {
            client.shutdown()
        }
    }

    private fun onEvent(event: BackendEvent) {
        when (event.name) {
            "task:update" -> {
                val task = runCatching { json.decodeFromJsonElement<DownloadTask>(event.payload) }
                    .getOrNull() ?: return
                _tasks.update { current ->
                    val index = current.indexOfFirst { it.id == task.id }
                    if (index >= 0) current.toMutableList().also { it[index] = task }
                    else current + task
                }
            }
            "task:progress" -> {
                val payload = runCatching { event.payload.jsonObject }.getOrNull() ?: return
                val id = payload["id"]?.jsonPrimitive?.content ?: return
                val progress = runCatching {
                    json.decodeFromJsonElement<DownloadProgress>(payload["progress"]!!)
                }.getOrNull() ?: return
                _tasks.update { current ->
                    current.map { task ->
                        if (task.id == id) task.copy(progress = progress) else task
                    }
                }
            }
            "task:completed", "task:failed", "task:cleared", "task:removed" -> {
                refreshTasks()
                refreshLibrary()
            }
            "runtime:status" -> {
                runCatching { json.decodeFromJsonElement<RuntimeStatus>(event.payload) }
                    .onSuccess { _runtime.value = it }
            }
            "backend:disconnected" -> {
                _connected.value = false
                _error.value = "后端进程已退出。请重启应用。"
            }
        }
    }

    private inline fun <reified T> decode(value: kotlinx.serialization.json.JsonElement): T =
        json.decodeFromJsonElement(value)
}

/** True only for text that can actually be handed to yt-dlp: an absolute http(s) URL. */
internal fun looksLikeMediaUrl(text: String): Boolean {
    if (text.isEmpty() || text.length > 4096) return false
    if (text.contains('\n') || text.contains('\r')) return false
    val prefix = when {
        text.startsWith("https://", ignoreCase = true) -> 8
        text.startsWith("http://", ignoreCase = true) -> 7
        else -> return false
    }
    val host = text.substring(prefix).substringBefore('/').substringBefore('?')
    if (host.length < 4 || !host.contains('.')) return false
    if (host.startsWith(".") || host.endsWith(".")) return false
    // A Windows path such as "C:\\folder" never reaches here, but "http:\\\\..." would.
    if (host.contains('\\') || host.contains(' ')) return false
    return true
}


