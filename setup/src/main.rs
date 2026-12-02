//! Headless installer engine.
//!
//! The Compose installer UI spawns this binary and speaks NDJSON JSON-RPC over stdio,
//! exactly like `ytd-backend` does for the application. Keeping the work here means the
//! UI never touches the registry, shortcuts or the file system itself, and the same
//! binary doubles as the installed uninstaller engine.

#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]

mod engine;
mod error;

#[path = "../../src-setup/src/platform.rs"]
mod platform;

pub use error::SetupError;

use std::io::{BufRead, Write};
use std::path::PathBuf;
use std::sync::atomic::Ordering;
use std::sync::{Arc, Mutex};

use serde_json::{json, Value};

use engine::{
    run_install, run_uninstall, validate_target, InstallOptions, SetupEmitter, SetupFinished,
    SetupProgress, SetupState, UninstallOptions,
};

/// Progress bridge: serialises [SetupProgress]/[SetupFinished] onto stdout as events.
struct StdioEmitter {
    out: Arc<Mutex<std::io::Stdout>>,
}

impl StdioEmitter {
    fn send(&self, event: &str, payload: Value) {
        let line = json!({
            "jsonrpc": "2.0",
            "method": "event",
            "params": { "event": event, "payload": payload }
        });
        if let Ok(mut out) = self.out.lock() {
            let _ = writeln!(out, "{line}");
            let _ = out.flush();
        }
    }
}

impl SetupEmitter for StdioEmitter {
    fn progress(&self, progress: SetupProgress) {
        if let Ok(value) = serde_json::to_value(progress) {
            self.send("setup:progress", value);
        }
    }

    fn finished(&self, finished: SetupFinished) {
        if let Ok(value) = serde_json::to_value(finished) {
            self.send("setup:finished", value);
        }
    }
}

fn main() -> std::process::ExitCode {
    let state = Arc::new(SetupState::default());
    let out = Arc::new(Mutex::new(std::io::stdout()));
    let emitter: Arc<dyn SetupEmitter> = Arc::new(StdioEmitter { out: out.clone() });

    let exe_dir = std::env::current_exe()
        .ok()
        .and_then(|path| path.parent().map(|parent| parent.to_path_buf()))
        .unwrap_or_else(|| PathBuf::from("."));
    let payload_root = payload_root(&exe_dir);
    let engine_exe = std::env::current_exe().unwrap_or_else(|_| exe_dir.join("ytd-setup.exe"));

    let stdin = std::io::stdin();
    let mut shutdown = false;

    for line in stdin.lock().lines() {
        let Ok(line) = line else { break };
        let trimmed = line.trim();
        if trimmed.is_empty() {
            continue;
        }
        let request: Value = match serde_json::from_str(trimmed) {
            Ok(value) => value,
            Err(error) => {
                write_error(&out, Value::Null, SetupError::Message(format!("请求格式错误：{error}")));
                continue;
            }
        };

        let id = request.get("id").cloned().unwrap_or(Value::Null);
        let method = request.get("method").and_then(Value::as_str).unwrap_or_default();
        let params = request.get("params").cloned().unwrap_or(Value::Null);

        let result = dispatch(
            method,
            &params,
            &state,
            &emitter,
            &payload_root,
            &engine_exe,
            &mut shutdown,
        );

        match result {
            Ok(value) => write_result(&out, id, value),
            Err(error) => write_error(&out, id, error),
        }
        if shutdown {
            break;
        }
    }

    // Closing stdin means the UI is gone; kill anything still running and leave.
    state.cancel.store(true, Ordering::SeqCst);
    std::process::ExitCode::SUCCESS
}

fn payload_root(exe_dir: &std::path::Path) -> PathBuf {
    if let Some(value) = std::env::var_os("YTD_PAYLOAD_DIR") {
        return PathBuf::from(value);
    }
    let candidate = exe_dir.join("payload");
    if candidate.is_dir() {
        return candidate;
    }
    // Development fallback: run from `setup/target/release`, where the payload is the
    // freshly built application image.
    for relative in [
        "../../../desktop/build/compose/binaries/main/app/Mistsora",
        "../../../../desktop/build/compose/binaries/main/app/Mistsora",
    ] {
        let path = exe_dir.join(relative);
        if path.is_dir() {
            return path;
        }
    }
    candidate
}

fn dispatch(
    method: &str,
    params: &Value,
    state: &Arc<SetupState>,
    emitter: &Arc<dyn SetupEmitter>,
    payload_root: &std::path::Path,
    engine_exe: &std::path::Path,
    shutdown: &mut bool,
) -> Result<Value, SetupError> {
    match method {
        "hello" => Ok(json!({
            "name": "ytd-setup",
            "version": env!("CARGO_PKG_VERSION"),
            "payloadDir": payload_root.to_string_lossy(),
        })),
        "ping" => Ok(json!("pong")),
        "installer_info" => serde_json::to_value(engine::installer_info(payload_root)?)
            .map_err(|error| SetupError::Message(error.to_string())),
        "validate_dir" => {
            let dir = params.get("dir").and_then(Value::as_str).unwrap_or_default();
            match validate_target(std::path::Path::new(dir)) {
                Ok(()) => Ok(json!({ "ok": true, "message": Value::Null })),
                Err(error) => Ok(json!({ "ok": false, "message": error.to_string() })),
            }
        }
        "install" => {
            let options: InstallOptions = serde_json::from_value(params.clone())
                .map_err(|error| SetupError::Message(format!("参数错误：{error}")))?;
            state.cancel.store(false, Ordering::SeqCst);
            let outcome = run_install(
                emitter.clone(),
                state.clone(),
                payload_root,
                engine_exe,
                options,
            )?;
            serde_json::to_value(outcome).map_err(|error| SetupError::Message(error.to_string()))
        }
        "uninstall" => {
            let options: UninstallOptions = serde_json::from_value(params.clone()).unwrap_or_default();
            state.cancel.store(false, Ordering::SeqCst);
            let outcome = run_uninstall(emitter.clone(), state.clone(), options)?;
            serde_json::to_value(outcome).map_err(|error| SetupError::Message(error.to_string()))
        }
        "cancel" => {
            state.cancel.store(true, Ordering::SeqCst);
            Ok(json!(true))
        }
        "open_in_explorer" => {
            let path = params.get("path").and_then(Value::as_str).unwrap_or_default();
            platform::open_in_explorer(std::path::Path::new(path))
                .map_err(|error| SetupError::Message(error.to_string()))?;
            Ok(json!(true))
        }
        "launch" => {
            let dir = params.get("dir").and_then(Value::as_str).unwrap_or_default();
            let target = std::path::Path::new(dir).join(platform::APP_EXE_NAME);
            platform::launch_detached(&target, &[], std::path::Path::new(dir))
                .map_err(|error| SetupError::Message(error.to_string()))?;
            Ok(json!(true))
        }
        "shutdown" => {
            *shutdown = true;
            Ok(json!(true))
        }
        other => Err(SetupError::Message(format!("未知方法：{other}"))),
    }
}

fn write_result(out: &Arc<Mutex<std::io::Stdout>>, id: Value, result: Value) {
    let line = json!({ "jsonrpc": "2.0", "id": id, "result": result });
    if let Ok(mut out) = out.lock() {
        let _ = writeln!(out, "{line}");
        let _ = out.flush();
    }
}

fn write_error(out: &Arc<Mutex<std::io::Stdout>>, id: Value, error: SetupError) {
    let line = json!({ "jsonrpc": "2.0", "id": id, "error": error });
    if let Ok(mut out) = out.lock() {
        let _ = writeln!(out, "{line}");
        let _ = out.flush();
    }
}

