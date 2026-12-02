#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]

//! Headless JSON-RPC backend for the Kotlin/Compose host.
//!
//! The product modules under `src-tauri/src` are included by path so the Tauri host
//! and this binary exercise exactly the same business logic. Only the transport and
//! the event egress differ.
//!
//! Protocol (one JSON object per line):
//!   request   {"jsonrpc":"2.0","id":1,"method":"get_settings","params":{}}
//!   response  {"jsonrpc":"2.0","id":1,"result":{...}}
//!   error     {"jsonrpc":"2.0","id":1,"error":{"kind":"...","message":"..."}}
//!   event     {"jsonrpc":"2.0","method":"event","params":{"event":"task:update","payload":{...}}}

#[path = "../../src-tauri/src/core/mod.rs"]
pub mod core;
#[path = "../../src-tauri/src/models/mod.rs"]
pub mod models;
#[path = "../../src-tauri/src/process/mod.rs"]
pub mod process;
#[path = "../../src-tauri/src/runtime/mod.rs"]
pub mod runtime;
#[path = "../../src-tauri/src/services/mod.rs"]
pub mod services;
#[path = "../../src-tauri/src/store/mod.rs"]
pub mod store;
#[path = "../../src-tauri/src/downloader/mod.rs"]
pub mod downloader;

mod cookies;

use std::io::{BufWriter, Stdout, Write};
use std::sync::{Arc, Mutex};

use serde::Serialize;
use serde_json::{json, Value};
use tokio::io::{AsyncBufReadExt, BufReader};

use crate::core::error::{AppError, AppResult};
use crate::core::events::EventSink;
use crate::core::fs_util;
use crate::core::logging::{self, LogLevel};
use crate::core::paths::{self, DataRoots};
use crate::downloader::DownloadManager;
use crate::models::media::MediaProbe;
use crate::models::settings::AppSettings;
use crate::models::task::{DownloadRequest, DownloadTask, TaskState};
use crate::process::ProcessRegistry;
use crate::runtime::resolve as resolve_tools;
use crate::services::ytdlp;
use crate::store::settings::SettingsPatch;
use crate::store::{FavoritesStore, HistoryStore, SettingsStore};

/// Shared output guarded so responses and asynchronous events never interleave bytes.
struct Output {
    writer: Mutex<BufWriter<Stdout>>,
}

impl Output {
    fn new() -> Self {
        Self {
            writer: Mutex::new(BufWriter::new(std::io::stdout())),
        }
    }

    fn write(&self, value: &Value) {
        let Ok(mut writer) = self.writer.lock() else {
            return;
        };
        if serde_json::to_writer(&mut *writer, value).is_ok() {
            let _ = writer.write_all(b"\n");
            let _ = writer.flush();
        }
    }
}

struct StdioSink {
    output: Arc<Output>,
}

impl EventSink for StdioSink {
    fn emit(&self, event: &str, payload: Value) {
        self.output.write(&json!({
            "jsonrpc": "2.0",
            "method": "event",
            "params": { "event": event, "payload": payload }
        }));
    }
}

struct Backend {
    settings: Arc<SettingsStore>,
    history: Arc<HistoryStore>,
    favorites: Arc<FavoritesStore>,
    manager: Arc<DownloadManager>,
    registry: Arc<ProcessRegistry>,
    roots: DataRoots,
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct QueueSummary {
    total: usize,
    queued: usize,
    active: usize,
    completed: usize,
    failed: usize,
    paused: usize,
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct UrlCheck {
    url: String,
    valid: bool,
    reason: Option<String>,
    playlist: bool,
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct EnqueueResult {
    ids: Vec<String>,
    queued: usize,
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct StorageInfo {
    root: String,
    settings_file: String,
    history_file: String,
    favorites_file: String,
    log_file: String,
    temp_dir: String,
    cache_dir: String,
    download_dir: String,
    log_size_bytes: u64,
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct PathFacts {
    exists: bool,
    is_file: bool,
    is_dir: bool,
    size_bytes: u64,
    modified_at: Option<String>,
    writable: bool,
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct AppInfo {
    name: String,
    version: String,
    build_profile: String,
    target: String,
    identifier: String,
    backend: String,
    data_root: String,
}

fn log_level(settings: &crate::models::settings::AppSettings) -> LogLevel {
    match settings.advanced.log_level.to_ascii_lowercase().as_str() {
        "debug" => LogLevel::Debug,
        "warn" => LogLevel::Warn,
        "error" => LogLevel::Error,
        _ => LogLevel::Info,
    }
}

fn validate_urls(text: &str) -> Vec<UrlCheck> {
    let mut checks: Vec<UrlCheck> = Vec::new();

    for raw in text.lines() {
        let candidate = raw.trim();
        if candidate.is_empty() {
            continue;
        }
        let candidate = candidate
            .split_whitespace()
            .find(|token| token.starts_with("http://") || token.starts_with("https://"))
            .unwrap_or(candidate);

        let check = match url::Url::parse(candidate) {
            Ok(parsed) => {
                let scheme_ok = matches!(parsed.scheme(), "http" | "https");
                let host_ok = parsed.host_str().map(|host| host.contains('.')).unwrap_or(false);
                if !scheme_ok {
                    UrlCheck {
                        url: candidate.to_string(),
                        valid: false,
                        reason: Some("仅支持 http / https 链接".into()),
                        playlist: false,
                    }
                } else if !host_ok {
                    UrlCheck {
                        url: candidate.to_string(),
                        valid: false,
                        reason: Some("链接缺少有效的主机名".into()),
                        playlist: false,
                    }
                } else {
                    UrlCheck {
                        url: parsed.to_string(),
                        valid: true,
                        reason: None,
                        playlist: ytdlp::is_playlist_url(candidate),
                    }
                }
            }
            Err(_) => UrlCheck {
                url: candidate.to_string(),
                valid: false,
                reason: Some("不是有效的链接".into()),
                playlist: false,
            },
        };

        if !checks.iter().any(|existing| existing.url == check.url) {
            checks.push(check);
        }
    }
    checks
}

async fn probe_media(
    state: &Backend,
    url: &str,
    playlist: bool,
    ignore_cookies: bool,
) -> AppResult<MediaProbe> {
    let settings = state.settings.snapshot();
    let tools = resolve_tools(&settings);
    let probe = ytdlp::probe(
        &settings,
        &state.roots,
        &tools,
        state.registry.clone(),
        "probe",
        url,
        playlist,
        ignore_cookies,
    )
    .await?;
    if probe.formats.is_empty() && probe.entries.is_empty() {
        return Err(AppError::runtime("没有从该链接解析到任何可下载内容"));
    }
    Ok(probe)
}

fn writable(path: &std::path::Path) -> bool {
    let probe = if path.is_dir() || !path.exists() {
        path.join(".ytd-write-probe")
    } else {
        path.to_path_buf()
    };
    match std::fs::OpenOptions::new()
        .create(true)
        .append(true)
        .open(&probe)
    {
        Ok(_) => {
            if probe != path {
                let _ = std::fs::remove_file(&probe);
            }
            true
        }
        Err(_) => false,
    }
}

fn storage_info(state: &Backend) -> StorageInfo {
    let settings = state.settings.snapshot();
    let roots = &state.roots;
    StorageInfo {
        root: roots.root.to_string_lossy().to_string(),
        settings_file: roots.settings_file().to_string_lossy().to_string(),
        history_file: roots.history_file().to_string_lossy().to_string(),
        favorites_file: roots.favorites_file().to_string_lossy().to_string(),
        log_file: roots.log_file().to_string_lossy().to_string(),
        temp_dir: roots.temp.to_string_lossy().to_string(),
        cache_dir: roots.cache.to_string_lossy().to_string(),
        download_dir: settings
            .output_dir_or_default(roots)
            .to_string_lossy()
            .to_string(),
        log_size_bytes: fs_util::file_size(&roots.log_file()),
    }
}

fn summary(tasks: &[DownloadTask], active: usize) -> QueueSummary {
    let mut summary = QueueSummary {
        total: tasks.len(),
        queued: 0,
        active,
        completed: 0,
        failed: 0,
        paused: 0,
    };
    for task in tasks {
        match task.state {
            TaskState::Queued => summary.queued += 1,
            TaskState::Completed => summary.completed += 1,
            TaskState::Failed => summary.failed += 1,
            TaskState::Paused => summary.paused += 1,
            _ => {}
        }
    }
    summary
}

async fn handle(state: &Backend, method: &str, params: &Value) -> AppResult<(Value, bool)> {
    let result = match method {
        "hello" => json!({
            "name": "ytd-backend",
            "version": env!("CARGO_PKG_VERSION"),
            "protocol": 1,
            "pid": std::process::id(),
            "dataRoot": state.roots.root.to_string_lossy(),
            "buildProfile": if cfg!(debug_assertions) { "debug" } else { "release" },
        }),
        "ping" => json!("pong"),
        "get_settings" => serde_json::to_value(state.settings.snapshot())?,
        "update_settings" => {
            let patch_value = params
                .get("patch")
                .ok_or_else(|| AppError::message("missing patch"))?;
            let patch: SettingsPatch = serde_json::from_value(patch_value.clone())
                .map_err(|error| AppError::message(format!("invalid settings patch: {error}")))?;
            let updated = state.settings.patch(patch)?;
            logging::set_min_level(log_level(&updated));
            serde_json::to_value(updated)?
        }
        "runtime_status" => {
            let settings = state.settings.snapshot();
            let status = runtime::inspect(&settings, state.registry.clone(), &state.roots).await;
            serde_json::to_value(status)?
        }
        "list_tasks" => serde_json::to_value(state.manager.list())?,
        "get_task" => {
            let id = params.get("id").and_then(Value::as_str).unwrap_or_default();
            serde_json::to_value(state.manager.get(id))?
        }
        "queue_summary" => {
            let tasks = state.manager.list();
            serde_json::to_value(summary(&tasks, state.manager.active_count()))?
        }
        "validate_urls" => {
            let text = params.get("text").and_then(Value::as_str).unwrap_or_default();
            serde_json::to_value(validate_urls(text))?
        }
        "probe_url" => {
            let url = params
                .get("url")
                .and_then(Value::as_str)
                .ok_or_else(|| AppError::message("missing url"))?;
            let playlist = params
                .get("playlist")
                .and_then(Value::as_bool)
                .unwrap_or_else(|| ytdlp::is_playlist_url(url));
            let ignore_cookies = params
                .get("ignoreCookies")
                .and_then(Value::as_bool)
                .unwrap_or(false);
            serde_json::to_value(probe_media(state, url, playlist, ignore_cookies).await?)?
        }
        "probe_playlist" => {
            let url = params
                .get("url")
                .and_then(Value::as_str)
                .ok_or_else(|| AppError::message("missing url"))?;
            let ignore_cookies = params
                .get("ignoreCookies")
                .and_then(Value::as_bool)
                .unwrap_or(false);
            let mut probe = probe_media(state, url, true, ignore_cookies).await?;
            if let Some(limit) = params
                .get("limit")
                .and_then(Value::as_u64)
                .filter(|value| *value > 0)
            {
                probe.entries.truncate(limit as usize);
            }
            serde_json::to_value(probe)?
        }
        "cancel_probe" => Value::Bool(state.registry.cancel("probe")),
        "supported_link_examples" => json!([
            "https://www.youtube.com/watch?v=…",
            "https://youtu.be/…",
            "https://www.youtube.com/shorts/…",
            "https://www.youtube.com/playlist?list=…",
            "https://www.youtube.com/@channel/videos",
        ]),
        "enqueue_downloads" => {
            let requests: Vec<DownloadRequest> = serde_json::from_value(
                params
                    .get("requests")
                    .cloned()
                    .ok_or_else(|| AppError::message("missing requests"))?,
            )?;
            let ids = state.manager.enqueue(requests);
            serde_json::to_value(EnqueueResult {
                queued: ids.len(),
                ids,
            })?
        }
        "pause_task" => {
            let id = params.get("id").and_then(Value::as_str).unwrap_or_default();
            state.manager.pause(id)?;
            Value::Null
        }
        "resume_task" => {
            let id = params.get("id").and_then(Value::as_str).unwrap_or_default();
            state.manager.resume(id)?;
            Value::Null
        }
        "cancel_task" => {
            let id = params.get("id").and_then(Value::as_str).unwrap_or_default();
            state.manager.cancel(id)?;
            Value::Null
        }
        "retry_task" => {
            let id = params.get("id").and_then(Value::as_str).unwrap_or_default();
            let from_scratch = params
                .get("fromScratch")
                .and_then(Value::as_bool)
                .unwrap_or(false);
            state.manager.retry(id, from_scratch)?;
            Value::Null
        }
        "retry_merge" => {
            let id = params.get("id").and_then(Value::as_str).unwrap_or_default();
            state.manager.retry_merge(id)?;
            Value::Null
        }
        "remove_task" => {
            let id = params.get("id").and_then(Value::as_str).unwrap_or_default();
            let delete_files = params
                .get("deleteFiles")
                .and_then(Value::as_bool)
                .unwrap_or(false);
            state.manager.remove(id, delete_files)?;
            Value::Null
        }
        "clear_finished_tasks" => {
            let include_failed = params
                .get("includeFailed")
                .and_then(Value::as_bool)
                .unwrap_or(false);
            json!(state.manager.clear_finished(include_failed))
        }
        "history_list" => {
            let limit = params
                .get("limit")
                .and_then(Value::as_u64)
                .map(|value| value as usize);
            serde_json::to_value(state.history.list(limit))?
        }
        "history_remove" => {
            let id = params.get("id").and_then(Value::as_str).unwrap_or_default();
            Value::Bool(state.history.remove(id)?)
        }
        "history_clear" => {
            let only_failed = params
                .get("onlyFailed")
                .and_then(Value::as_bool)
                .unwrap_or(false);
            json!(state.history.clear(only_failed)?)
        }
        "favorites_list" => serde_json::to_value(state.favorites.list())?,
        "favorites_upsert" => {
            let entry: crate::models::library::FavoriteEntry = serde_json::from_value(
                params
                    .get("entry")
                    .cloned()
                    .ok_or_else(|| AppError::message("missing entry"))?,
            )?;
            serde_json::to_value(state.favorites.upsert(entry)?)?
        }
        "favorites_remove" => {
            let id = params.get("id").and_then(Value::as_str).unwrap_or_default();
            serde_json::to_value(state.favorites.remove(id)?)?
        }
        "favorites_contains" => {
            let url = params.get("url").and_then(Value::as_str).unwrap_or_default();
            Value::Bool(state.favorites.contains(url))
        }
        "cookie_status" => {
            let mut settings = state.settings.snapshot();
            if let Some(value) = params.get("cookies") {
                settings.cookies = serde_json::from_value(value.clone())?;
            }
            serde_json::to_value(cookies::cookie_status(&settings.cookies))?
        }
        "validate_cookie_file" => {
            let path = params.get("path").and_then(Value::as_str).unwrap_or_default();
            serde_json::to_value(cookies::validate_cookie_file(path))?
        }
        "reset_settings" => {
            let defaults = AppSettings::default().with_defaults(&state.roots);
            let restored = state.settings.replace(defaults)?;
            logging::set_min_level(log_level(&restored));
            serde_json::to_value(restored)?
        }
        "recent_logs" => {
            let limit = params
                .get("limit")
                .and_then(Value::as_u64)
                .map(|value| value as usize)
                .unwrap_or(300);
            serde_json::to_value(logging::recent(limit))?
        }
        "clear_logs" => {
            logging::clear();
            Value::Null
        }
        "storage_info" => serde_json::to_value(storage_info(state))?,
        "open_path" => {
            let path = params.get("path").and_then(Value::as_str).unwrap_or_default();
            fs_util::shell_open(std::path::Path::new(path))?;
            Value::Null
        }
        "reveal_path" => {
            let path = params.get("path").and_then(Value::as_str).unwrap_or_default();
            fs_util::shell_reveal(std::path::Path::new(path))?;
            Value::Null
        }
        "open_folder" => {
            let path = params.get("path").and_then(Value::as_str).unwrap_or_default();
            let path = std::path::Path::new(path);
            if !path.exists() {
                fs_util::ensure_dir(path)?;
            }
            fs_util::shell_open(path)?;
            Value::Null
        }
        "open_url" => {
            let url = params.get("url").and_then(Value::as_str).unwrap_or_default();
            fs_util::shell_open_url(url)?;
            Value::Null
        }
        "delete_file" => {
            let path = params.get("path").and_then(Value::as_str).unwrap_or_default();
            let target = std::path::Path::new(path);
            if !target.exists() {
                return Err(AppError::NotFound("文件不存在或已被移动".into()));
            }
            fs_util::remove_file_quietly(target);
            Value::Null
        }
        "path_facts" => {
            let path = params.get("path").and_then(Value::as_str).unwrap_or_default();
            let target = std::path::Path::new(path);
            let metadata = std::fs::metadata(target).ok();
            serde_json::to_value(PathFacts {
                exists: metadata.is_some(),
                is_file: metadata.as_ref().map(|meta| meta.is_file()).unwrap_or(false),
                is_dir: metadata.as_ref().map(|meta| meta.is_dir()).unwrap_or(false),
                size_bytes: metadata.as_ref().map(|meta| meta.len()).unwrap_or(0),
                modified_at: metadata
                    .as_ref()
                    .and_then(|meta| meta.modified().ok())
                    .map(|time| {
                        let datetime: chrono::DateTime<chrono::Local> = time.into();
                        datetime.format("%Y-%m-%d %H:%M:%S").to_string()
                    }),
                writable: writable(target),
            })?
        }
        "data_root" => Value::String(state.roots.root.to_string_lossy().to_string()),
        "app_info" => serde_json::to_value(AppInfo {
            name: "Mistsora".into(),
            version: env!("CARGO_PKG_VERSION").into(),
            build_profile: if cfg!(debug_assertions) {
                "debug".into()
            } else {
                "release".into()
            },
            target: format!("{}-{}", std::env::consts::ARCH, std::env::consts::OS),
            identifier: "com.ytdownloader.desktop".into(),
            backend: "headless-ndjson".into(),
            data_root: state.roots.root.to_string_lossy().to_string(),
        })?,
        "shutdown" => {
            state.registry.cancel_all();
            return Ok((json!({ "ok": true }), true));
        }
        other => {
            return Err(AppError::message(format!("unknown method: {other}")));
        }
    };
    Ok((result, false))
}

fn main() {
    let roots = match paths::resolve_data_roots() {
        Ok(roots) => roots,
        Err(error) => {
            eprintln!("data roots: {error}");
            std::process::exit(2);
        }
    };
    if let Err(error) = roots.ensure() {
        eprintln!("data dirs: {error}");
        std::process::exit(2);
    }

    let settings = match SettingsStore::load(roots.clone()) {
        Ok(store) => Arc::new(store),
        Err(error) => {
            eprintln!("settings: {error}");
            std::process::exit(2);
        }
    };
    let history = match HistoryStore::load(roots.clone()) {
        Ok(store) => Arc::new(store),
        Err(error) => {
            eprintln!("history: {error}");
            std::process::exit(2);
        }
    };
    let favorites = match FavoritesStore::load(roots.clone()) {
        Ok(store) => Arc::new(store),
        Err(error) => {
            eprintln!("favorites: {error}");
            std::process::exit(2);
        }
    };

    let output = Arc::new(Output::new());
    let sink: Arc<dyn EventSink> = Arc::new(StdioSink {
        output: output.clone(),
    });

    logging::init(roots.log_file(), LogLevel::Info);
    logging::set_min_level(log_level(&settings.snapshot()));
    logging::attach_sink(sink.clone());
    log_info!("backend", "ytd-backend {} starting", env!("CARGO_PKG_VERSION"));
    log_info!("backend", "data root: {}", roots.root.display());

    let registry = Arc::new(ProcessRegistry::new());
    let manager = DownloadManager::new(
        settings.clone(),
        history.clone(),
        roots.clone(),
        registry.clone(),
    );
    manager.attach_sink(sink.clone());

    let state = Backend {
        settings,
        history,
        favorites,
        manager,
        registry,
        roots,
    };

    let runtime = tokio::runtime::Builder::new_multi_thread()
        .enable_all()
        .build()
        .expect("tokio runtime");
    runtime.block_on(async move {
        let stdin = tokio::io::stdin();
        let mut lines = BufReader::new(stdin).lines();
        loop {
            let line = match lines.next_line().await {
                Ok(Some(line)) => line,
                Ok(None) => break,
                Err(error) => {
                    eprintln!("stdin: {error}");
                    break;
                }
            };
            if line.trim().is_empty() {
                continue;
            }

            let request: Value = match serde_json::from_str(&line) {
                Ok(value) => value,
                Err(error) => {
                    output.write(&json!({
                        "jsonrpc": "2.0",
                        "id": null,
                        "error": { "kind": "json", "message": format!("bad json: {error}") }
                    }));
                    continue;
                }
            };

            let id = request.get("id").cloned().unwrap_or(Value::Null);
            let method = request
                .get("method")
                .and_then(Value::as_str)
                .unwrap_or_default()
                .to_string();
            let params = request.get("params").cloned().unwrap_or(Value::Null);

            match handle(&state, &method, &params).await {
                Ok((result, shutdown)) => {
                    output.write(&json!({ "jsonrpc": "2.0", "id": id, "result": result }));
                    if shutdown {
                        break;
                    }
                }
                Err(error) => {
                    output.write(&json!({
                        "jsonrpc": "2.0",
                        "id": id,
                        "error": serde_json::to_value(&error).unwrap_or_else(|_| json!({
                            "kind": "unknown",
                            "message": error.to_string()
                        }))
                    }));
                }
            }
        }

        // stdin EOF is the parent-death watchdog: never leave a child process behind.
        state.registry.cancel_all();
        log_info!("backend", "stdin closed, shutting down");
    });
}

