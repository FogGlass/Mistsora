package com.ytdownloader.desktop.setup

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Minimal stdio client for `ytd-setup.exe`.
 *
 * The uninstaller runs inside the application, so it reuses the application's JVM and
 * Miuix theme instead of shipping a second 150 MB runtime. The engine binary itself is
 * copied next to the application at install time.
 */
class SetupEngineClient private constructor(
    private val process: Process,
    private val writer: BufferedWriter,
) {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }
    private val nextId = AtomicInteger(1)
    private val pending = ConcurrentHashMap<Int, CompletableDeferred<JsonElement>>()

    val events = MutableSharedFlow<Pair<String, JsonElement>>(extraBufferCapacity = 128)

    private fun start() {
        Thread {
            runCatching {
                val reader: BufferedReader = process.inputStream.bufferedReader(Charsets.UTF_8)
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isBlank()) continue
                    val message = runCatching { json.parseToJsonElement(line).jsonObject }.getOrNull() ?: continue
                    val id = message["id"]?.jsonPrimitive?.content?.toIntOrNull()
                    if (id != null) {
                        val value = message["result"] ?: message["error"] ?: return@runCatching
                        pending.remove(id)?.complete(value)
                        continue
                    }
                    val params = message["params"]?.jsonObject ?: continue
                    val event = params["event"]?.jsonPrimitive?.content ?: continue
                    val payload = params["payload"] ?: continue
                    events.tryEmit(event to payload)
                }
            }
            pending.values.forEach { it.complete(buildJsonObject { }) }
        }.apply { isDaemon = true }.start()
    }

    suspend fun call(method: String, params: JsonObject = buildJsonObject { }): JsonElement =
        withContext(Dispatchers.IO) {
            val id = nextId.getAndIncrement()
            val deferred = CompletableDeferred<JsonElement>()
            pending[id] = deferred
            val request = buildJsonObject {
                put("jsonrpc", "2.0")
                put("id", id)
                put("method", method)
                put("params", params)
            }
            writer.write(json.encodeToString(JsonObject.serializer(), request))
            writer.newLine()
            writer.flush()
            deferred.await()
        }

    fun close() {
        runCatching { writer.close() }
        runCatching { process.destroy() }
    }

    companion object {
        fun locateEngine(): File? {
            val appDir = File(System.getProperty("jpackage.app-path") ?: "").parentFile
            val candidates = listOfNotNull(
                appDir?.resolve("ytd-setup.exe"),
                File(System.getProperty("user.dir")).resolve("ytd-setup.exe"),
                File(System.getProperty("user.dir")).resolve("../setup/target/release/ytd-setup.exe"),
                File(System.getProperty("user.dir")).resolve("setup/target/release/ytd-setup.exe"),
            )
            return candidates.firstOrNull { it.isFile }
        }

        fun create(engine: File): SetupEngineClient {
            val builder = ProcessBuilder(engine.absolutePath)
            builder.directory(engine.parentFile)
            val process = builder.start()
            val writer = BufferedWriter(OutputStreamWriter(process.outputStream, Charsets.UTF_8))
            return SetupEngineClient(process, writer).also { it.start() }
        }
    }
}

data class UninstallStep(val id: String, val label: String, val state: String)

data class UninstallProgress(
    val percent: Double = 0.0,
    val steps: List<UninstallStep> = emptyList(),
    val detail: String = "",
)

data class UninstallResult(
    val ok: Boolean = false,
    val error: String? = null,
    val detail: String? = null,
    val installDir: String? = null,
    val appDataKept: Boolean = false,
    val downloadsKept: Boolean = false,
)
