package com.ytdownloader.setup

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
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
import kotlinx.coroutines.CompletableDeferred

/**
 * JSON-RPC bridge to `ytd-setup.exe`.
 *
 * Same protocol shape as the application's backend: newline-delimited JSON on stdio,
 * responses matched by id, engine progress arriving as `event` notifications.
 */
class SetupClient private constructor(
    private val process: Process,
    private val writer: BufferedWriter,
) {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }
    private val nextId = AtomicInteger(1)
    private val pending = ConcurrentHashMap<Int, CompletableDeferred<JsonElement>>()

    val events: MutableSharedFlow<Pair<String, JsonElement>> = MutableSharedFlow(extraBufferCapacity = 256)

    fun start() {
        Thread {
            runCatching {
                val reader: BufferedReader = process.inputStream.bufferedReader(Charsets.UTF_8)
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isBlank()) continue
                    val message = runCatching { json.parseToJsonElement(line).jsonObject }.getOrNull() ?: continue
                    val id = message["id"]?.jsonPrimitive?.content?.toIntOrNull()
                    if (id != null && message.containsKey("result")) {
                        pending.remove(id)?.complete(message["result"]!!)
                    } else if (id != null && message.containsKey("error")) {
                        pending.remove(id)?.complete(message["error"]!!)
                    } else {
                        val params = message["params"]?.jsonObject ?: continue
                        val event = params["event"]?.jsonPrimitive?.content ?: continue
                        val payload = params["payload"] ?: continue
                        events.tryEmit(event to payload)
                    }
                }
            }
            pending.values.forEach { it.complete(buildJsonObject { }) }
        }.apply { isDaemon = true }.start()

        Thread {
            process.errorStream.bufferedReader().forEachLine { line -> System.err.println("setup: $line") }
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
        fun create(): SetupClient {
            val engine = locateEngine()
            val builder = ProcessBuilder(engine.absolutePath)
            builder.directory(engine.parentFile)
            builder.redirectErrorStream(false)
            builder.environment()["YTD_PAYLOAD_DIR"] = locatePayload(engine.parentFile).absolutePath
            val process = builder.start()
            val writer = BufferedWriter(OutputStreamWriter(process.outputStream, Charsets.UTF_8))
            return SetupClient(process, writer).also { it.start() }
        }

        private fun locateEngine(): File {
            val here = File(System.getProperty("jpackage.app-path") ?: "").parentFile
                ?: File(System.getProperty("user.dir"))
            val candidates = listOfNotNull(
                here.resolve("ytd-setup.exe"),
                File(System.getProperty("user.dir")).resolve("ytd-setup.exe"),
                File(System.getProperty("user.dir")).resolve("../target/release/ytd-setup.exe"),
                File(System.getProperty("user.dir")).resolve("target/release/ytd-setup.exe"),
                File(System.getProperty("user.dir")).resolve("../setup/target/release/ytd-setup.exe"),
                File(System.getProperty("user.dir")).resolve("setup/target/release/ytd-setup.exe"),
            )
            return candidates.firstOrNull { it.isFile }
                ?: error("找不到安装引擎 ytd-setup.exe")
        }

        private fun locatePayload(engineDir: File): File {
            val override = System.getenv("YTD_PAYLOAD_DIR")
            if (!override.isNullOrBlank()) return File(override)
            val candidates = listOf(
                engineDir.resolve("payload"),
                File(System.getProperty("user.dir")).resolve("payload"),
                File(System.getProperty("user.dir")).resolve("../desktop/build/compose/binaries/main/app/Mistsora"),
                File(System.getProperty("user.dir")).resolve("desktop/build/compose/binaries/main/app/Mistsora"),
            )
            return candidates.firstOrNull { it.isDirectory } ?: candidates.first()
        }
    }
}

/** Mirrors the engine's `setup:progress` payload. */
data class StepInfo(val id: String, val label: String, val state: String)

data class SetupProgress(
    val percent: Double = 0.0,
    val steps: List<StepInfo> = emptyList(),
    val detail: String = "",
)

data class SetupFinished(
    val ok: Boolean = false,
    val mode: String = "install",
    val installDir: String? = null,
    val error: String? = null,
    val detail: String? = null,
    val appDataKept: Boolean = false,
    val downloadsKept: Boolean = false,
    val keptDataPath: String? = null,
)


