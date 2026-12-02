# ytd-backend — headless Rust sidecar

The Kotlin/Compose host starts this executable and speaks NDJSON over stdin/stdout.
Business logic is not duplicated: `src/main.rs` includes the modules under
`../src-tauri/src` by path (`core`, `models`, `process`, `runtime`, `services`, `store`,
`downloader`). The Tauri host still compiles those same files for the legacy app.

## Build

```powershell
$env:CARGO_HOME = "E:\DeepSeek Harness Workspace\YTDownloader\release\probe\cargo-home"
$env:CARGO_TARGET_DIR = "E:\DeepSeek Harness Workspace\YTDownloader\backend\target"
cd backend
cargo build --release
```

## Protocol

One JSON object per line.

```text
{"jsonrpc":"2.0","id":1,"method":"hello"}
{"jsonrpc":"2.0","id":2,"method":"get_settings"}
{"jsonrpc":"2.0","id":3,"method":"runtime_status"}
{"jsonrpc":"2.0","id":4,"method":"queue_summary"}
{"jsonrpc":"2.0","id":5,"method":"shutdown"}
```

Responses carry `result` or an `error` object (`kind`, `message`, `hint`, `detail`).
Backend events are emitted as:

```json
{"jsonrpc":"2.0","method":"event","params":{"event":"task:update","payload":{}}}
```

Implemented in Phase 3: `hello`, `ping`, `get_settings`, `update_settings`,
`runtime_status`, `list_tasks`, `get_task`, `queue_summary`, `data_root`, `app_info`,
`shutdown`. The remaining commands are added during page migration.

## Paths

- Release executable at the application root: `data\` and `runtime\` resolve beside it,
  exactly like the Tauri build.
- Development: the Kotlin client sets `YTD_DATA_DIR` and `YTD_APP_DIR` so the sidecar
  uses the repository's `data\` and `runtime\FFMPEG-9.0`.
- `stdin` EOF is the parent-death watchdog; the sidecar cancels every child process
  (yt-dlp/FFmpeg) and exits.
