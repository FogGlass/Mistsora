package com.ytdownloader.desktop.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
data class GeneralSettings(
    val confirmBeforeExit: Boolean = false,
    val watchClipboard: Boolean = false,
    val notifyOnComplete: Boolean = true,
    val restoreLastPage: Boolean = true,
    val lastPage: String = "home",
)

@Serializable
data class DownloadSettings(
    val outputDir: String = "",
    val filenameTemplate: String = "%(title)s.%(ext)s",
    val playlistSubfolder: Boolean = true,
    val concurrency: Int = 2,
    val mergeContainer: String = "auto",
    val keepStreams: Boolean = false,
    val writeThumbnail: Boolean = false,
    val embedThumbnail: Boolean = true,
    val embedMetadata: Boolean = true,
    val embedChapters: Boolean = true,
    val writeSubtitles: Boolean = false,
    val subtitleLanguages: String = "zh-Hans,zh-Hant,en",
    val writeAutoSubtitles: Boolean = false,
    val writeDescription: Boolean = false,
)

@Serializable
data class YoutubeSettings(
    val videoCodecPreference: String = "auto",
    val audioCodecPreference: String = "auto",
    val maxHeight: String = "",
    val preferHdr: Boolean = false,
    val prefer60fps: Boolean = true,
    val jsRuntime: String = "",
    val extractorArgs: String = "",
)

@Serializable
data class CookieSettings(
    val mode: String = "none",
    val browser: String = "edge",
    val profile: String = "",
    val file: String = "",
)

@Serializable
data class NetworkSettings(
    val proxyMode: String = "none",
    val proxyUrl: String = "",
    val rateLimitKib: Long = 0,
    val retries: Int = 10,
    val fragmentRetries: Int = 10,
    val concurrentFragments: Int = 4,
    val socketTimeoutSeconds: Int = 30,
    val forceIpv4: Boolean = false,
    val noCheckCertificates: Boolean = false,
)

@Serializable
data class AppearanceSettings(
    val theme: String = "system",
    val accent: String = "violet",
    val compact: Boolean = false,
    val motion: String = "system",
    val ambientBackground: Boolean = true,
    val nativeDecorations: Boolean = false,
    val showSidebarLabels: Boolean = true,
)

@Serializable
data class AdvancedSettings(
    val toolsDir: String = "",
    val ytdlpMode: String = "auto",
    val pythonPath: String = "",
    val pythonModuleDir: String = "",
    val ytdlpExtraArgs: String = "",
    val ffmpegExtraArgs: String = "",
    val expertMode: Boolean = false,
    val logLevel: String = "info",
    val keepRawOutput: Boolean = false,
)

@Serializable
data class LimitSettings(
    val maxPlaylistItems: Int = 0,
    val playlistStart: Int = 1,
    val maxFilesizeMib: Long = 0,
    val skipExisting: Boolean = false,
    val downloadSections: String = "",
)

@Serializable
data class AppSettings(
    val general: GeneralSettings = GeneralSettings(),
    val downloads: DownloadSettings = DownloadSettings(),
    val youtube: YoutubeSettings = YoutubeSettings(),
    val cookies: CookieSettings = CookieSettings(),
    val network: NetworkSettings = NetworkSettings(),
    val appearance: AppearanceSettings = AppearanceSettings(),
    val advanced: AdvancedSettings = AdvancedSettings(),
    val limits: LimitSettings = LimitSettings(),
)

@Serializable
data class ToolStatus(
    val name: String = "",
    val path: String? = null,
    val version: String? = null,
    val available: Boolean = false,
    val error: String? = null,
)

@Serializable
data class RuntimeStatus(
    val binDir: String = "",
    val source: String = "",
    val ytDlpMode: String = "",
    val jsRuntime: String? = null,
    val ytDlp: ToolStatus = ToolStatus(),
    val ffmpeg: ToolStatus = ToolStatus(),
    val ffprobe: ToolStatus = ToolStatus(),
    val complete: Boolean = false,
    val warnings: List<String> = emptyList(),
    val checkedAt: String = "",
)

@Serializable
data class DownloadProgress(
    val percent: Double = 0.0,
    val downloadedBytes: Long = 0,
    val totalBytes: Long? = null,
    val speed: Double? = null,
    val eta: Int? = null,
    val stage: String = "",
    val stagePercent: Double? = null,
)

@Serializable
data class TaskError(
    val summary: String = "",
    val detail: String? = null,
    val hint: String? = null,
    val kind: String = "",
    val exitCode: Int? = null,
    val command: String? = null,
)

@Serializable
data class DownloadTask(
    val id: String = "",
    val url: String = "",
    val title: String = "",
    val thumbnail: String? = null,
    val uploader: String? = null,
    val duration: Double? = null,
    val kind: String = "video",
    val state: String = "queued",
    val progress: DownloadProgress = DownloadProgress(),
    val error: TaskError? = null,
    val createdAt: String = "",
    val playlistIndex: Int? = null,
    val playlistCount: Int? = null,
    val notices: List<String> = emptyList(),
    val mergeReady: Boolean = false,
    val commandPreview: String? = null,
)

@Serializable
data class QueueSummary(
    val total: Int = 0,
    val queued: Int = 0,
    val active: Int = 0,
    val completed: Int = 0,
    val failed: Int = 0,
    val paused: Int = 0,
)

@Serializable
data class AppInfo(
    val name: String = "",
    val version: String = "",
    val buildProfile: String = "",
    val target: String = "",
    val identifier: String = "",
    val backend: String = "",
    val dataRoot: String = "",
)

@Serializable
data class UrlCheck(
    val url: String = "",
    val valid: Boolean = false,
    val reason: String? = null,
    val playlist: Boolean = false,
)

@Serializable
data class FormatInfo(
    val formatId: String = "",
    val ext: String = "",
    val vcodec: String? = null,
    val acodec: String? = null,
    val width: Int? = null,
    val height: Int? = null,
    val fps: Double? = null,
    val tbr: Double? = null,
    val filesize: Long? = null,
    val filesizeApprox: Long? = null,
    val protocol: String? = null,
    val formatNote: String? = null,
)

@Serializable
data class FormatOption(
    val id: String = "",
    val kind: String = "",
    val label: String = "",
    val detail: String = "",
    val height: Int? = null,
    val width: Int? = null,
    val fps: Double? = null,
    val videoCodec: String? = null,
    val audioCodec: String? = null,
    val container: String = "",
    val hdr: Boolean = false,
    val dynamicRange: String? = null,
    val videoFormatId: String? = null,
    val audioFormatId: String? = null,
    val singleFormatId: String? = null,
    val bitrateMbps: Double? = null,
    val sizeBytes: Long? = null,
    val audioBitrate: Double? = null,
    val recommended: Boolean = false,
    val available: Boolean = true,
    val note: String? = null,
)

@Serializable
data class PlaylistEntry(
    val id: String = "",
    val title: String = "",
    val url: String = "",
    val duration: Double? = null,
    val thumbnail: String? = null,
    val uploader: String? = null,
)

@Serializable
data class MediaProbe(
    val kind: String = "video",
    val id: String = "",
    val title: String = "",
    val webpageUrl: String = "",
    val uploader: String? = null,
    val channelUrl: String? = null,
    val duration: Double? = null,
    val description: String? = null,
    val uploadDate: String? = null,
    val viewCount: Long? = null,
    val isLive: Boolean = false,
    val wasLive: Boolean = false,
    val extractor: String? = null,
    val thumbnail: String? = null,
    val formats: List<FormatInfo> = emptyList(),
    val entries: List<PlaylistEntry> = emptyList(),
    val playlistCount: Int? = null,
    val options: List<FormatOption> = emptyList(),
)

@Serializable
data class FormatSelection(
    val kind: String = "",
    val label: String = "",
    val container: String = "",
    val videoFormatId: String? = null,
    val audioFormatId: String? = null,
    val singleFormatId: String? = null,
    val height: Int? = null,
    val fps: Double? = null,
    val videoCodec: String? = null,
    val audioCodec: String? = null,
    val hdr: Boolean = false,
    val sizeBytes: Long? = null,
    val mode: String = "",
)

@Serializable
data class DownloadRequest(
    val url: String,
    val selection: FormatSelection? = null,
    val playlistIndices: List<Int>? = null,
    val outputDir: String? = null,
    val titleHint: String? = null,
    val thumbnailHint: String? = null,
    val uploaderHint: String? = null,
    val durationHint: Double? = null,
    val ignoreCookies: Boolean? = null,
)

@Serializable
data class EnqueueResult(
    val ids: List<String> = emptyList(),
    val queued: Int = 0,
)

@Serializable
data class HistoryEntry(
    val id: String = "",
    val taskId: String = "",
    val url: String = "",
    val title: String = "",
    val thumbnail: String? = null,
    val uploader: String? = null,
    val duration: Double? = null,
    val filePath: String? = null,
    val directory: String? = null,
    val sizeBytes: Long = 0,
    val container: String? = null,
    val status: String = "",
    val selectionLabel: String? = null,
    val error: String? = null,
    val finishedAt: String = "",
    val subtitlePaths: List<String> = emptyList(),
    val mergedFrom: List<String> = emptyList(),
)

@Serializable
data class FavoriteEntry(
    val id: String = "",
    val url: String = "",
    val title: String = "",
    val thumbnail: String? = null,
    val uploader: String? = null,
    val duration: Double? = null,
    val createdAt: String = "",
    val note: String? = null,
)

@Serializable
data class BrowserInfo(
    val key: String = "",
    val name: String = "",
    val installed: Boolean = false,
    val userDataDir: String? = null,
    val profiles: List<String> = emptyList(),
    val appBoundEncryption: Boolean = false,
)

@Serializable
data class CookieStatus(
    val configuredMode: String = "none",
    val browserKey: String = "",
    val browserName: String = "",
    val profile: String = "",
    val databasePath: String? = null,
    val databaseExists: Boolean = false,
    val databaseSizeBytes: Long = 0,
    val locked: Boolean = false,
    val browserRunning: Boolean = false,
    val appBoundEncryption: Boolean = false,
    val installedBrowsers: List<BrowserInfo> = emptyList(),
    val message: String = "",
    val hint: String? = null,
)

@Serializable
data class CookieFileCheck(
    val path: String = "",
    val exists: Boolean = false,
    val readable: Boolean = false,
    val looksLikeCookiejar: Boolean = false,
    val sizeBytes: Long = 0,
    val message: String = "",
)

@Serializable
data class StorageInfo(
    val root: String = "",
    val settingsFile: String = "",
    val historyFile: String = "",
    val favoritesFile: String = "",
    val logFile: String = "",
    val tempDir: String = "",
    val cacheDir: String = "",
    val downloadDir: String = "",
    val logSizeBytes: Long = 0,
)

@Serializable
data class LogEntry(
    val at: String = "",
    val level: String = "info",
    val scope: String = "",
    val message: String = "",
)

@Serializable
data class BackendEvent(
    val name: String,
    val payload: JsonElement,
)

data class BackendError(
    val kind: String,
    override val message: String,
    val detail: String? = null,
    val hint: String? = null,
) : Exception(message)


