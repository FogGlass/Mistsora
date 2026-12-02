# Mistsora — Kotlin/Compose Desktop host

Phase 3 skeleton. This module is the new Windows desktop UI (Kotlin 2.4.21 + Compose
Desktop 1.13.0-rc01 + Miuix 0.9.5-rc02). It talks to the Rust headless backend in
`../backend` over NDJSON on stdio.

## Requirements

- JDK 21 (Miuix desktop jars are Java 21 bytecode; the machine's default JDK 17 is not enough)
- Gradle 9.9.3
- The Rust backend built at `../backend/target/release/ytd-backend.exe`
- `../runtime/FFMPEG-9.0` (dev) or the runtime beside the packaged executable

The local verification toolchain lives in the git-ignored `../release/probe` directory:
`jdk21/`, `gradle-9.9.3/`, `gradle-home/`. No C-drive install is required.

## Build the backend

```powershell
$env:CARGO_HOME = "E:\DeepSeek Harness Workspace\Mistsora\release\probe\cargo-home"
$env:CARGO_TARGET_DIR = "E:\DeepSeek Harness Workspace\Mistsora\backend\target"
cd ..\backend
cargo build --release
```

## Run the desktop host

```powershell
$env:JAVA_HOME = "E:\DeepSeek Harness Workspace\Mistsora\release\probe\jdk21"
$env:GRADLE_USER_HOME = "E:\DeepSeek Harness Workspace\Mistsora\release\probe\gradle-home"
cd E:\DeepSeek Harness Workspace\Mistsora
& .\release\probe\gradle-9.9.3\bin\gradle.bat --no-daemon -p desktop run
```

In development the client sets `YTD_DATA_DIR=../data` and `YTD_APP_DIR=..`; the backend
therefore uses the project's `data\` and `runtime\FFMPEG-9.0` instead of the build folder.

## Package a local app image

```powershell
& .\release\probe\gradle-9.9.3\bin\gradle.bat --no-daemon -p desktop createDistributable
```

Then copy the backend next to the launcher and add the runtime:

```powershell
$app = "desktop\build\compose\binaries\main\app\Mistsora"
Copy-Item "backend\target\release\ytd-backend.exe" "$app\ytd-backend.exe"
# final packaging copies runtime\FFMPEG-9.0; a junction is enough for a local smoke test
New-Item -ItemType Junction -Path "$app\runtime\FFMPEG-9.0" -Target "runtime\FFMPEG-9.0"
```

The launcher is a jpackage parent/child pair: the parent has no window, the child owns
the JVM and window. Closing the window exits both.

## Current scope (Phase 3)

- MiuixWindow with Mica, custom caption bar, NavigationRail, 6 page shells.
- Backend connection: `hello`, `get_settings`, `runtime_status`, `list_tasks`,
  `queue_summary`, `update_settings`; `task:*` / `runtime:status` event stream.
- Theme and accent are applied through `MiuixTheme` and persisted through the backend.
- MiSans is bundled unmodified; see `src/main/resources/fonts/LICENSE-MiSans.txt`.
- URL parsing, format selection, download controls, history/favorites/settings details,
  installer and full regression are later phases.

## Architecture notes

- The UI never reads settings JSON directly; the backend is the source of truth.
- The backend executable sits at the application root, so its existing `data\` and
  `runtime\` path rules keep working without environment overrides.
- `backend:disconnected` is emitted when the child exits; the shell shows a recovery page.
- The window is `transparent = true` + `WindowDecoration.Undecorated()`; without both,
  Mica is covered by an opaque black client area.

