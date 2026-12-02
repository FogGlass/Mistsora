package com.ytdownloader.desktop.backend

import com.ytdownloader.desktop.model.BackendError
import com.ytdownloader.desktop.model.BackendEvent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.BufferedWriter
import java.io.Closeable
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * NDJSON client for `ytd-backend.exe`.
 *
 * One writer lock protects stdin; one reader coroutine owns stdout. Requests are
 * matched by id, events are re-published through [events]. When the child exits, every
 * pending request fails and [alive] becomes false so the shell can show a recovery page.
 */
class BackendClient private constructor(
    private val backend: Path,
    private val dataDir: Path?,
    private val appDir: Path?,
) : Closeable {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        explicitNulls = false
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val nextId = AtomicLong(1)
    private val pending = ConcurrentHashMap<Long, CompletableDeferred<JsonElement>>()
    private val writerLock = Any()
    private val eventsFlow = MutableSharedFlow<BackendEvent>(extraBufferCapacity = 256)
    private val aliveFlow = MutableStateFlow(true)

    private val process: Process
    private val writer: BufferedWriter

    val events: SharedFlow<BackendEvent> = eventsFlow.asSharedFlow()
    val alive: StateFlow<Boolean> = aliveFlow.asStateFlow()

    init {
        val command = mutableListOf(backend.toString())
        val builder = ProcessBuilder(command)
            .directory(backend.parent.toFile())
            .redirectError(ProcessBuilder.Redirect.DISCARD)
        dataDir?.let { builder.environment()["YTD_DATA_DIR"] = it.toString() }
        appDir?.let { builder.environment()["YTD_APP_DIR"] = it.toString() }
        process = builder.start()
        writer = BufferedWriter(OutputStreamWriter(process.outputStream, StandardCharsets.UTF_8))
        scope.launch { readLoop() }
    }

    private fun readLoop() {
        try {
            process.inputStream.bufferedReader(StandardCharsets.UTF_8).useLines { lines ->
                lines.forEach { line ->
                    if (line.isNotBlank()) {
                        handleLine(line)
                    }
                }
            }
        } catch (_: Throwable) {
            // The exit path below produces the user-visible error.
        } finally {
            aliveFlow.value = false
            val error = BackendError(
                kind = "backend",
                message = "后端进程已退出",
                detail = "ytd-backend.exe 意外结束，请重启应用。",
            )
            pending.values.forEach { it.completeExceptionally(error) }
            pending.clear()
            eventsFlow.tryEmit(BackendEvent("backend:disconnected", JsonObject(emptyMap())))
        }
    }

    private fun handleLine(line: String) {
        val message = runCatching { json.parseToJsonElement(line).jsonObject }.getOrNull() ?: return
        val method = message["method"]?.jsonPrimitive?.contentOrNull
        if (method == "event") {
            val params = message["params"]?.jsonObject ?: return
            val name = params["event"]?.jsonPrimitive?.contentOrNull ?: return
            val payload = params["payload"] ?: return
            eventsFlow.tryEmit(BackendEvent(name, payload))
            return
        }

        val id = message["id"]?.jsonPrimitive?.longOrNull ?: return
        val deferred = pending.remove(id) ?: return
        val error = message["error"]
        if (error != null) {
            val objectError = error.jsonObject
            deferred.completeExceptionally(
                BackendError(
                    kind = objectError["kind"]?.jsonPrimitive?.contentOrNull ?: "unknown",
                    message = objectError["message"]?.jsonPrimitive?.contentOrNull ?: "后端调用失败",
                    detail = objectError["detail"]?.jsonPrimitive?.contentOrNull,
                    hint = objectError["hint"]?.jsonPrimitive?.contentOrNull,
                ),
            )
        } else {
            deferred.complete(message["result"] ?: JsonObject(emptyMap()))
        }
    }

    suspend fun call(method: String, params: JsonObject = JsonObject(emptyMap())): JsonElement {
        if (!aliveFlow.value) {
            throw BackendError("backend", "后端未运行", hint = "请重启应用")
        }
        val id = nextId.getAndIncrement()
        val deferred = CompletableDeferred<JsonElement>()
        pending[id] = deferred
        val request = buildJsonObject {
            put("jsonrpc", "2.0")
            put("id", id)
            put("method", method)
            put("params", params)
        }
        try {
            synchronized(writerLock) {
                writer.write(request.toString())
                writer.newLine()
                writer.flush()
            }
        } catch (error: Throwable) {
            pending.remove(id)
            throw BackendError("backend", "无法写入后端", detail = error.message)
        }
        return withTimeout(60_000) { deferred.await() }
    }

    suspend fun shutdown() = withContext(Dispatchers.IO) {
        runCatching { call("shutdown") }
        runCatching { writer.close() }
        if (!process.waitFor(5, TimeUnit.SECONDS)) {
            killTree()
        }
        process.destroy()
        scope.cancel()
    }

    private fun killTree() {
        val pid = process.pid()
        runCatching {
            ProcessBuilder("taskkill", "/PID", pid.toString(), "/T", "/F")
                .redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .start()
                .waitFor(5, TimeUnit.SECONDS)
        }
    }

    override fun close() {
        runCatching { writer.close() }
        if (process.isAlive) {
            killTree()
        }
        scope.cancel()
    }

    companion object {
        fun create(): BackendClient {
            val backend = locateBackend()
            return BackendClient(backend, devDataDir(backend), devAppDir(backend))
        }

        private fun locateBackend(): Path {
            System.getenv("YTD_BACKEND")?.takeIf { it.isNotBlank() }?.let { return Path.of(it) }

            System.getProperty("jpackage.app-path")?.let { appPath ->
                val candidate = Path.of(appPath).parent.resolve("ytd-backend.exe")
                if (Files.isRegularFile(candidate)) return candidate
            }

            val command = ProcessHandle.current().info().command().orElse(null)
            if (command != null) {
                val candidate = Path.of(command).parent.resolve("ytd-backend.exe")
                if (Files.isRegularFile(candidate)) return candidate
            }

            // The Rust crates are one workspace, so release binaries land in `target/release`
            // at the repository root; the per-crate path is kept for older checkouts.
            val workspace = Path.of(System.getProperty("user.dir"))
            for (relative in listOf(
                "../target/release/ytd-backend.exe",
                "target/release/ytd-backend.exe",
                "../backend/target/release/ytd-backend.exe",
            )) {
                val candidate = workspace.resolve(relative).normalize()
                if (Files.isRegularFile(candidate)) return candidate
            }

            error("找不到 ytd-backend.exe，请先构建 backend 或设置 YTD_BACKEND")
        }

        private fun devDataDir(backend: Path): Path? {
            System.getenv("YTD_DATA_DIR")?.takeIf { it.isNotBlank() }?.let { return Path.of(it) }
            val text = backend.toString().replace('\\', '/')
            return if (text.contains("/backend/target/") || text.contains("/target/release/")) {
                Path.of(System.getProperty("user.dir")).resolve("../data").normalize()
            } else {
                null
            }
        }

        private fun devAppDir(backend: Path): Path? {
            val text = backend.toString().replace('\\', '/')
            return if (text.contains("/backend/target/")) {
                Path.of(System.getProperty("user.dir")).resolve("..").normalize()
            } else {
                null
            }
        }
    }
}
