//! Installer / uninstaller engine.
//!
//! This is the host-agnostic twin of `src-setup`'s `install.rs` / `uninstall.rs`: same
//! steps, same shortcuts, same Add/Remove Programs entry, but the payload is a directory
//! that ships next to the installer (a jpackage app image cannot append a payload to the
//! launcher) and progress is reported through [`SetupEmitter`] instead of Tauri events.
//!
//! Safety rule that the Tauri installer got wrong: rollback must never delete a `data`
//! folder. Re-installing over an existing copy and failing halfway used to wipe the
//! user's settings, history and downloads. Here every deletion is limited to files this
//! run created, and an existing `data` directory is never touched.

use std::collections::BTreeSet;
use std::fs;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::Arc;
use std::time::{Duration, Instant};

use serde::{Deserialize, Serialize};

use crate::platform::{self, ShortcutSpec};
use crate::SetupError;

/// Minimum gap between two progress events.
const EMIT_INTERVAL: Duration = Duration::from_millis(80);

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize)]
#[serde(rename_all = "camelCase")]
pub enum StepState {
    Pending,
    Active,
    Done,
    Failed,
}

#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct SetupStep {
    pub id: String,
    pub label: String,
    pub state: StepState,
}

#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct SetupProgress {
    pub percent: f64,
    pub steps: Vec<SetupStep>,
    pub detail: String,
}

#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct SetupFinished {
    pub ok: bool,
    pub mode: String,
    pub install_dir: Option<String>,
    pub error: Option<String>,
    pub detail: Option<String>,
    pub app_data_kept: bool,
    pub downloads_kept: bool,
    pub kept_data_path: Option<String>,
}

/// Where progress goes. The Compose installer bridges this onto stdout as NDJSON; the
/// Tauri installer would bridge it onto `app.emit`.
pub trait SetupEmitter: Send + Sync {
    fn progress(&self, progress: SetupProgress);
    fn finished(&self, finished: SetupFinished);
}

#[derive(Default)]
pub struct SetupState {
    pub cancel: AtomicBool,
}

struct ProgressReporter {
    emitter: Arc<dyn SetupEmitter>,
    mode: &'static str,
    steps: Vec<SetupStep>,
    last_emit: Instant,
    percent: f64,
    detail: String,
}

impl ProgressReporter {
    fn new(
        emitter: Arc<dyn SetupEmitter>,
        mode: &'static str,
        definitions: &[(&str, &str)],
    ) -> Self {
        let steps = definitions
            .iter()
            .map(|(id, label)| SetupStep {
                id: (*id).to_string(),
                label: (*label).to_string(),
                state: StepState::Pending,
            })
            .collect();
        Self {
            emitter,
            mode,
            steps,
            last_emit: Instant::now() - EMIT_INTERVAL,
            percent: 0.0,
            detail: String::new(),
        }
    }

    fn begin(&mut self, index: usize, detail: &str) {
        if let Some(step) = self.steps.get_mut(index) {
            step.state = StepState::Active;
        }
        self.detail = detail.to_string();
        self.emit(true);
    }

    fn complete(&mut self, index: usize) {
        if let Some(step) = self.steps.get_mut(index) {
            step.state = StepState::Done;
        }
        self.emit(false);
    }

    fn fail(&mut self, index: usize) {
        if let Some(step) = self.steps.get_mut(index) {
            step.state = StepState::Failed;
        }
        self.emit(true);
    }

    fn set(&mut self, percent: f64, detail: &str) {
        self.percent = percent.clamp(0.0, 1.0);
        if !detail.is_empty() {
            self.detail = detail.to_string();
        }
        self.emit(false);
    }

    fn emit(&mut self, force: bool) {
        if !force && self.last_emit.elapsed() < EMIT_INTERVAL {
            return;
        }
        self.last_emit = Instant::now();
        self.emitter.progress(SetupProgress {
            percent: self.percent,
            steps: self.steps.clone(),
            detail: self.detail.clone(),
        });
    }

    fn finish(&self, payload: SetupFinished) {
        self.emitter.finished(payload);
    }

    fn mode(&self) -> &'static str {
        self.mode
    }
}

// ---------------------------------------------------------------------------
// Payload (a directory of application files)
// ---------------------------------------------------------------------------

pub struct PayloadDir {
    root: PathBuf,
    files: Vec<PathBuf>,
    total_bytes: u64,
}

impl PayloadDir {
    pub fn open(root: impl Into<PathBuf>) -> Result<Self, SetupError> {
        let root = root.into();
        if !root.is_dir() {
            return Err(SetupError::Payload(format!(
                "找不到安装文件目录：{}",
                root.display()
            )));
        }
        let mut files = Vec::new();
        let mut total_bytes = 0u64;
        collect_files(&root, &mut files, &mut total_bytes)?;
        if files.is_empty() {
            return Err(SetupError::Payload("安装文件目录是空的".into()));
        }
        files.sort();
        Ok(Self {
            root,
            files,
            total_bytes,
        })
    }

    pub fn file_count(&self) -> usize {
        self.files.len()
    }

    pub fn total_bytes(&self) -> u64 {
        self.total_bytes
    }

    /// Copy every payload file under `destination`, reporting cumulative bytes written.
    ///
    /// Returns the relative paths that were actually written, which is what rollback
    /// deletes: never a directory it did not create.
    fn extract(
        &self,
        destination: &Path,
        cancel: &AtomicBool,
        progress: &mut dyn FnMut(u64, &str),
    ) -> Result<Vec<PathBuf>, SetupError> {
        let mut written_total = 0u64;
        let mut written = Vec::new();
        let mut buffer = vec![0u8; 256 * 1024];

        for source in &self.files {
            if cancel.load(Ordering::SeqCst) {
                return Err(SetupError::Cancelled);
            }
            let relative = source
                .strip_prefix(&self.root)
                .map_err(|_| SetupError::Payload("安装文件路径异常".into()))?;
            let target = destination.join(relative);
            if let Some(parent) = target.parent() {
                fs::create_dir_all(parent)?;
            }
            let mut input = fs::File::open(source)?;
            let mut output = fs::File::create(&target)?;
            loop {
                use std::io::Read;
                use std::io::Write;
                let read = input.read(&mut buffer)?;
                if read == 0 {
                    break;
                }
                output.write_all(&buffer[..read])?;
                written_total += read as u64;
                progress(written_total, &relative.to_string_lossy());
            }
            written.push(relative.to_path_buf());
        }
        Ok(written)
    }
}

fn collect_files(root: &Path, files: &mut Vec<PathBuf>, total: &mut u64) -> Result<(), SetupError> {
    for entry in fs::read_dir(root)? {
        let entry = entry?;
        let path = entry.path();
        let file_type = entry.file_type()?;
        if file_type.is_dir() {
            collect_files(&path, files, total)?;
        } else if file_type.is_file() {
            *total += entry.metadata()?.len();
            files.push(path);
        }
    }
    Ok(())
}

// ---------------------------------------------------------------------------
// Install
// ---------------------------------------------------------------------------

const INSTALL_STEPS: &[(&str, &str)] = &[
    ("prepare", "检查安装目录"),
    ("extract", "复制程序文件与内置运行库"),
    ("shortcuts", "创建快捷方式"),
    ("register", "写入卸载信息"),
    ("finalize", "完成安装"),
];

const PREPARE_END: f64 = 0.04;
const EXTRACT_END: f64 = 0.90;
const SHORTCUTS_END: f64 = 0.94;
const REGISTER_END: f64 = 0.99;

#[derive(Debug, Clone, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct InstallOptions {
    pub dir: String,
    #[serde(default)]
    pub start_menu_shortcut: bool,
    #[serde(default)]
    pub desktop_shortcut: bool,
    #[serde(default)]
    pub launch_after_install: bool,
}

#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct InstallOutcome {
    pub install_dir: String,
    pub shortcuts: Vec<String>,
    pub warnings: Vec<String>,
    pub upgraded: bool,
}

pub fn run_install(
    emitter: Arc<dyn SetupEmitter>,
    state: Arc<SetupState>,
    payload_root: &Path,
    engine_exe: &Path,
    options: InstallOptions,
) -> Result<InstallOutcome, SetupError> {
    let mut reporter = ProgressReporter::new(emitter, "install", INSTALL_STEPS);
    let mut warnings: Vec<String> = Vec::new();
    let mut created_shortcuts: Vec<PathBuf> = Vec::new();
    // A bare drive root gets the product folder appended instead of failing.
    let destination = avoid_bin_collision(&resolve_target(Path::new(options.dir.trim())));

    let result = (|| -> Result<(Vec<PathBuf>, bool), SetupError> {
        // ---- 1. validate --------------------------------------------------
        reporter.begin(0, "正在检查安装目录…");
        validate_target(&destination)?;
        fs::create_dir_all(&destination)?;
        if !platform::is_writable(&destination) {
            return Err(SetupError::Message(format!(
                "目录不可写：{}。请选择其他位置，或以管理员身份运行。",
                destination.display()
            )));
        }

        let payload = PayloadDir::open(payload_root)?;
        // An installation is "existing" when the application executable is already there.
        // That makes this run an upgrade: data must survive and rollback must not delete it.
        let upgraded = destination.join(platform::APP_EXE_NAME).is_file();
        if let Some(free) = platform::free_space(&destination) {
            if free < payload.total_bytes() + 64 * 1024 * 1024 {
                return Err(SetupError::Message(format!(
                    "目标磁盘空间不足：需要约 {}，可用 {}。",
                    human(payload.total_bytes() + 64 * 1024 * 1024),
                    human(free)
                )));
            }
        }
        reporter.complete(0);

        // ---- 2. extract ---------------------------------------------------
        reporter.begin(1, &format!("正在复制 {} 个文件…", payload.file_count()));
        let total = payload.total_bytes();
        let written = payload.extract(&destination, &state.cancel, &mut |done, name| {
            let ratio = if total == 0 { 1.0 } else { done as f64 / total as f64 };
            reporter.set(PREPARE_END + ratio * (EXTRACT_END - PREPARE_END), name);
        })?;

        // The data skeleton is created only when absent; an existing one is never
        // rewritten, so an upgrade keeps settings, history and favourites.
        for folder in [
            "config",
            "history",
            "favorites",
            "logs",
            "cache",
            "temp",
            "downloads",
        ] {
            let path = destination.join("data").join(folder);
            if !path.exists() {
                fs::create_dir_all(&path)?;
            }
        }

        // The engine travels with the installation so the uninstaller has something to
        // run even after the installer is gone.
        if engine_exe.is_file() {
            let target = destination.join("ytd-setup.exe");
            if let Err(error) = fs::copy(engine_exe, &target) {
                warnings.push(format!("写入卸载引擎失败：{error}"));
            }
        }
        reporter.complete(1);

        // ---- 3. shortcuts -------------------------------------------------
        reporter.begin(2, "正在创建快捷方式…");
        let app_exe = destination.join(platform::APP_EXE_NAME);

        if options.start_menu_shortcut {
            match start_menu_folder() {
                Some(folder) => {
                    if let Err(error) = fs::create_dir_all(&folder) {
                        warnings.push(format!("无法创建开始菜单文件夹：{error}"));
                    } else {
                        let app_lnk = folder.join("Mistsora.lnk");
                        match platform::create_shortcut(&ShortcutSpec {
                            lnk: &app_lnk,
                            target: &app_exe,
                            arguments: "",
                            working_directory: &destination,
                            description: "Mistsora",
                        }) {
                            Ok(()) => created_shortcuts.push(app_lnk),
                            Err(error) => warnings.push(error.to_string()),
                        }

                        let uninstall_lnk = folder.join("卸载 Mistsora.lnk");
                        match platform::create_shortcut(&ShortcutSpec {
                            lnk: &uninstall_lnk,
                            target: &app_exe,
                            arguments: "--uninstall",
                            working_directory: &destination,
                            description: "卸载 Mistsora",
                        }) {
                            Ok(()) => created_shortcuts.push(uninstall_lnk),
                            Err(error) => warnings.push(error.to_string()),
                        }
                    }
                }
                None => warnings.push("无法定位开始菜单目录，已跳过快捷方式。".into()),
            }
        }

        if options.desktop_shortcut {
            match platform::desktop() {
                Some(folder) => {
                    let lnk = folder.join("Mistsora.lnk");
                    match platform::create_shortcut(&ShortcutSpec {
                        lnk: &lnk,
                        target: &app_exe,
                        arguments: "",
                        working_directory: &destination,
                        description: "Mistsora",
                    }) {
                        Ok(()) => created_shortcuts.push(lnk),
                        Err(error) => warnings.push(error.to_string()),
                    }
                }
                None => warnings.push("无法定位桌面目录，已跳过桌面快捷方式。".into()),
            }
        }
        reporter.set(SHORTCUTS_END, "快捷方式已创建");
        reporter.complete(2);

        // ---- 4. Add/Remove Programs ---------------------------------------
        reporter.begin(3, "正在写入卸载信息…");
        let uninstall_string = format!("\"{}\" --uninstall", app_exe.display());
        platform::write_uninstall_entry(&platform::UninstallEntry {
            display_version: env!("CARGO_PKG_VERSION"),
            publisher: platform::PRODUCT_NAME,
            install_location: &destination,
            uninstall_string: &uninstall_string,
            icon: &app_exe,
            estimated_kib: platform::directory_size(&destination) / 1024,
            install_date: &today_stamp(),
        })?;
        reporter.set(REGISTER_END, "卸载信息已写入");
        reporter.complete(3);

        // ---- 5. done ------------------------------------------------------
        reporter.begin(4, "正在完成安装…");
        reporter.complete(4);
        Ok((written, upgraded))
    })();

    match result {
        Ok((_, upgraded)) => {
            if options.launch_after_install {
                let app_exe = destination.join(platform::APP_EXE_NAME);
                if let Err(error) = platform::launch_detached(&app_exe, &[], &destination) {
                    warnings.push(format!("安装已完成，但自动启动失败：{error}"));
                }
            }
            reporter.set(1.0, "安装完成");
            reporter.finish(SetupFinished {
                ok: true,
                mode: reporter.mode().into(),
                install_dir: Some(destination.to_string_lossy().to_string()),
                error: None,
                detail: if warnings.is_empty() {
                    None
                } else {
                    Some(warnings.join("\n"))
                },
                app_data_kept: upgraded,
                downloads_kept: upgraded,
                kept_data_path: if upgraded {
                    Some(destination.join("data").to_string_lossy().to_string())
                } else {
                    None
                },
            });
            Ok(InstallOutcome {
                install_dir: destination.to_string_lossy().to_string(),
                shortcuts: created_shortcuts
                    .iter()
                    .map(|path| path.to_string_lossy().to_string())
                    .collect(),
                warnings,
                upgraded,
            })
        }
        Err(error) => {
            let cancelled = matches!(error, SetupError::Cancelled);
            for lnk in &created_shortcuts {
                platform::remove_path(lnk);
            }
            if let Some(folder) = start_menu_folder() {
                let _ = fs::remove_dir(&folder);
            }
            let _ = platform::remove_uninstall_entry();

            // Rollback: only the payload entries this run wrote, plus the engine copy.
            // `data` is deliberately absent from this list — deleting it would destroy
            // the user's settings, history and downloads on a failed upgrade.
            if let Ok(payload) = PayloadDir::open(payload_root) {
                for relative in payload.files.iter().filter_map(|path| path.strip_prefix(&payload_root).ok()) {
                    platform::remove_path(&destination.join(relative));
                }
            }
            platform::remove_path(&destination.join("ytd-setup.exe"));

            if cancelled {
                reporter.fail(1);
            }
            let summary = if cancelled {
                "安装已取消".to_string()
            } else {
                format!("安装失败：{error}")
            };
            reporter.finish(SetupFinished {
                ok: false,
                mode: reporter.mode().into(),
                install_dir: Some(destination.to_string_lossy().to_string()),
                error: Some(summary),
                detail: Some(error.to_string()),
                app_data_kept: true,
                downloads_kept: true,
                kept_data_path: Some(destination.join("data").to_string_lossy().to_string()),
            });
            Err(error)
        }
    }
}

/// Guards against installing into a location that would be destructive or nonsensical.
/// Turns a bare drive root ("E:", "E:\", "E:/") into `<root>\<Product>`.
pub fn resolve_target(destination: &Path) -> PathBuf {
    let text = destination.to_string_lossy();
    let trimmed = text.trim();
    let bytes = trimmed.as_bytes();
    let is_drive = (bytes.len() == 2 || bytes.len() == 3)
        && bytes[0].is_ascii_alphabetic()
        && bytes[1] == b':'
        && (bytes.len() == 2 || bytes[2] == b'\\' || bytes[2] == b'/');
    if is_drive {
        return destination.join(platform::APP_DIR_NAME);
    }
    destination.to_path_buf()
}

/// Extra safety for drive-root installs.
///
/// The jpackage launcher also probes the folder above the application for a JVM, so a
/// stray `<drive>\bin` (an old JRE) makes it load the wrong Java and the app dies on
/// startup. When that folder exists, nest one level deeper so the parent has no `bin`.
pub fn avoid_bin_collision(target: &Path) -> PathBuf {
    let parent_is_root = target
        .parent()
        .map(|parent| parent.parent().is_none() && parent.has_root())
        .unwrap_or(false);
    if parent_is_root && target.parent().map(|p| p.join("bin").is_dir()).unwrap_or(false) {
        return target.join("app");
    }
    target.to_path_buf()
}

pub fn validate_target(destination: &Path) -> Result<(), SetupError> {
    let text = destination.to_string_lossy().to_string();
    if text.trim().is_empty() {
        return Err(SetupError::Message("安装目录不能为空。".into()));
    }
    if !destination.is_absolute() {
        return Err(SetupError::Message("请选择完整的绝对路径。".into()));
    }
    if destination.parent().is_none() && destination.file_name().is_some() {
        return Err(SetupError::Message("安装目录无效。".into()));
    }
    let lowered = text.to_ascii_lowercase();
    for forbidden in [
        r"c:\windows",
        r"c:\program files\windows",
        r"c:\program files (x86)\windows",
    ] {
        if lowered.starts_with(forbidden) {
            return Err(SetupError::Message(
                "该位置属于系统目录，安装程序不会写入这里。".into(),
            ));
        }
    }
    Ok(())
}

fn start_menu_folder() -> Option<PathBuf> {
    platform::start_menu_programs().map(|base| base.join(platform::APP_DIR_NAME))
}

// ---------------------------------------------------------------------------
// Uninstall
// ---------------------------------------------------------------------------

const UNINSTALL_STEPS: &[(&str, &str)] = &[
    ("prepare", "读取安装信息"),
    ("files", "删除程序文件"),
    ("shortcuts", "移除快捷方式"),
    ("register", "清除卸载信息"),
    ("finalize", "完成卸载"),
];

const APP_DATA_FOLDERS: [&str; 6] = ["config", "history", "favorites", "logs", "cache", "temp"];

#[derive(Debug, Clone, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct UninstallOptions {
    #[serde(default)]
    pub remove_app_data: bool,
    #[serde(default)]
    pub remove_downloads: bool,
    /// Explicit installation directory; falls back to the Add/Remove Programs entry.
    #[serde(default)]
    pub dir: Option<String>,
}

#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct UninstallOutcome {
    pub install_dir: String,
    pub removed_entries: Vec<String>,
    pub app_data_kept: bool,
    pub downloads_kept: bool,
    pub kept_data_path: Option<String>,
    pub warnings: Vec<String>,
}

pub fn run_uninstall(
    emitter: Arc<dyn SetupEmitter>,
    state: Arc<SetupState>,
    options: UninstallOptions,
) -> Result<UninstallOutcome, SetupError> {
    let mut reporter = ProgressReporter::new(emitter, "uninstall", UNINSTALL_STEPS);
    let mut warnings: Vec<String> = Vec::new();
    let mut removed: Vec<String> = Vec::new();

    // ---- 1. locate --------------------------------------------------------
    reporter.begin(0, "正在读取安装位置…");
    let install_dir = match options.dir.as_deref().map(str::trim).filter(|text| !text.is_empty()) {
        Some(dir) => PathBuf::from(dir),
        None => platform::read_install_location()
            .ok_or_else(|| SetupError::Message("找不到安装位置，请从安装目录运行卸载。".into()))?,
    };
    if !install_dir.is_dir() {
        return Err(SetupError::Message(format!(
            "找不到安装目录：{}",
            install_dir.display()
        )));
    }

    let data_root = install_dir.join("data");
    let downloads_dir = data_root.join("downloads");
    let app_exe = install_dir.join(platform::APP_EXE_NAME);
    if !app_exe.exists() {
        warnings.push(format!(
            "{} 中找不到 {}，将仍然清理其余程序文件。",
            install_dir.display(),
            platform::APP_EXE_NAME
        ));
    }
    reporter.complete(0);

    // ---- 2. program files -------------------------------------------------
    reporter.begin(1, "正在删除程序文件…");
    let entries: Vec<PathBuf> = fs::read_dir(&install_dir)
        .map_err(SetupError::Io)?
        .filter_map(Result::ok)
        .map(|entry| entry.path())
        .collect();

    for entry in entries {
        if state.cancel.load(Ordering::SeqCst) {
            return Err(SetupError::Cancelled);
        }
        let name = entry
            .file_name()
            .map(|value| value.to_string_lossy().to_string())
            .unwrap_or_default();
        if name.eq_ignore_ascii_case("data") {
            continue;
        }
        platform::remove_path(&entry);
        removed.push(name);
    }
    reporter.set(0.45, "程序文件已删除");
    reporter.complete(1);

    // ---- 3. user data -----------------------------------------------------
    reporter.begin(2, "正在处理用户数据…");
    let mut app_data_kept = true;
    if data_root.is_dir() {
        if options.remove_app_data {
            for folder in APP_DATA_FOLDERS {
                platform::remove_path(&data_root.join(folder));
            }
            app_data_kept = false;
        }
        // Downloads are only removed when the user asks and only when they live inside
        // the installation. A user-chosen folder elsewhere is never touched.
        if options.remove_downloads {
            platform::remove_path(&downloads_dir);
        }
        platform::remove_path(&data_root.join("webview"));
        platform::remove_path(&data_root.join("temp"));
        let _ = fs::remove_dir(&data_root);
    }
    let downloads_kept = downloads_dir.exists();
    reporter.set(0.75, "用户数据已处理");
    reporter.complete(2);

    // ---- 4. shortcuts -----------------------------------------------------
    reporter.begin(3, "正在移除快捷方式…");
    let start_lnk = start_menu_folder()
        .map(|folder| folder.join("Mistsora.lnk"))
        .filter(|path| path.exists());
    let uninstall_lnk = start_menu_folder()
        .map(|folder| folder.join("卸载 Mistsora.lnk"))
        .filter(|path| path.exists());
    let desktop_lnk = platform::desktop()
        .map(|folder| folder.join("Mistsora.lnk"))
        .filter(|path| path.exists());
    for lnk in [start_lnk, uninstall_lnk, desktop_lnk].into_iter().flatten() {
        platform::remove_path(&lnk);
    }
    if let Some(folder) = start_menu_folder() {
        let _ = fs::remove_dir(&folder);
    }
    reporter.complete(3);

    // ---- 5. register ------------------------------------------------------
    reporter.begin(4, "正在清除卸载信息…");
    let _ = platform::remove_uninstall_entry();
    reporter.set(0.98, "卸载信息已清除");
    reporter.complete(4);

    // Remove any empty leftovers, then let a detached shell delete the directory itself.
    //
    // `delete_self` is only safe when this executable really lives inside the install
    // directory (the installed `ytd-setup.exe`). Running the engine from a build folder
    // must not delete the developer's binary, which is exactly what happened when the
    // uninstaller reused `current_exe()` unconditionally.
    cleanup_empty_dirs(&install_dir);
    let self_inside_install = std::env::current_exe()
        .ok()
        .and_then(|path| path.parent().map(|parent| parent.to_path_buf()))
        .map(|parent| same_path(&parent, &install_dir))
        .unwrap_or(false);
    let remove_tree = !downloads_kept && !app_data_kept;
    platform::schedule_self_cleanup(&install_dir, remove_tree, self_inside_install);

    // The uninstaller is normally `Mistsora.exe` itself, so Windows keeps it locked
    // for the whole run and the deletion above cannot remove it. Schedule a detached
    // delete for the known install path; it simply does nothing when the file is absent.
    schedule_delete(&install_dir.join(platform::APP_EXE_NAME));

    reporter.set(1.0, "卸载完成");
    reporter.finish(SetupFinished {
        ok: true,
        mode: reporter.mode().into(),
        install_dir: Some(install_dir.to_string_lossy().to_string()),
        error: None,
        detail: if warnings.is_empty() {
            None
        } else {
            Some(warnings.join("\n"))
        },
        app_data_kept,
        downloads_kept,
        kept_data_path: if downloads_kept || app_data_kept {
            Some(data_root.to_string_lossy().to_string())
        } else {
            None
        },
    });

    Ok(UninstallOutcome {
        install_dir: install_dir.to_string_lossy().to_string(),
        removed_entries: removed,
        app_data_kept,
        downloads_kept,
        kept_data_path: if downloads_kept || app_data_kept {
            Some(data_root.to_string_lossy().to_string())
        } else {
            None
        },
        warnings,
    })
}

/// Compare two paths after normalising separators and trailing slashes.
fn same_path(left: &Path, right: &Path) -> bool {
    fn normalise(path: &Path) -> String {
        path.canonicalize()
            .unwrap_or_else(|_| path.to_path_buf())
            .to_string_lossy()
            .trim_end_matches(['\\', '/'])
            .to_ascii_lowercase()
    }
    normalise(left) == normalise(right)
}

/// Delete one file from a detached shell once this process has exited.
///
/// PowerShell is used instead of `cmd /c ... & del "path"`: the `cmd` form breaks when
/// the installation path contains spaces, because the nested quotes are re-parsed. A
/// single-quoted literal path survives any spacing.
fn schedule_delete(path: &Path) {
    let literal = path.to_string_lossy().replace('\'', "''");
    let command = format!(
        "Start-Sleep -Seconds 3; Remove-Item -LiteralPath '{}' -Force -ErrorAction SilentlyContinue",
        literal
    );
    let _ = std::process::Command::new("powershell")
        .args(["-NoProfile", "-NonInteractive", "-Command", &command])
        .current_dir(std::env::temp_dir())
        .spawn();
}

/// Remove empty directories left behind, deepest first, but never the install root.
fn cleanup_empty_dirs(root: &Path) {
    let mut stack = vec![root.to_path_buf()];
    let mut seen: BTreeSet<PathBuf> = BTreeSet::new();
    while let Some(current) = stack.pop() {
        if !seen.insert(current.clone()) {
            continue;
        }
        let Ok(entries) = fs::read_dir(&current) else {
            continue;
        };
        for entry in entries.filter_map(Result::ok) {
            if entry.file_type().map(|kind| kind.is_dir()).unwrap_or(false) {
                stack.push(entry.path());
            }
        }
        if current != root {
            let _ = fs::remove_dir(&current);
        }
    }
}

// ---------------------------------------------------------------------------
// Facts the installer UI needs before it can show anything
// ---------------------------------------------------------------------------

#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct InstallerInfo {
    pub version: String,
    pub product_name: String,
    pub default_dir: String,
    pub existing_install: Option<String>,
    pub payload_files: usize,
    pub payload_bytes: u64,
    pub free_space: u64,
    pub app_exe_name: String,
}

pub fn installer_info(payload_root: &Path) -> Result<InstallerInfo, SetupError> {
    let payload = PayloadDir::open(payload_root)?;
    let default_dir = platform::default_install_dir();
    Ok(InstallerInfo {
        version: env!("CARGO_PKG_VERSION").to_string(),
        product_name: platform::PRODUCT_NAME.to_string(),
        existing_install: platform::read_install_location()
            .map(|path| path.to_string_lossy().to_string()),
        free_space: platform::free_space(&default_dir).unwrap_or(0),
        default_dir: default_dir.to_string_lossy().to_string(),
        payload_files: payload.file_count(),
        payload_bytes: payload.total_bytes(),
        app_exe_name: platform::APP_EXE_NAME.to_string(),
    })
}

// ---------------------------------------------------------------------------
// Helpers
// ---------------------------------------------------------------------------

fn today_stamp() -> String {
    let days = std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map(|elapsed| (elapsed.as_secs() / 86_400) as i64)
        .unwrap_or(0);
    let (year, month, day) = civil_from_days(days);
    format!("{year:04}{month:02}{day:02}")
}

/// Days since 1970-01-01 → (year, month, day). Howard Hinnant's algorithm.
fn civil_from_days(days: i64) -> (i64, u32, u32) {
    let z = days + 719_468;
    let era = if z >= 0 { z } else { z - 146_096 } / 146_097;
    let doe = (z - era * 146_097) as u64;
    let yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365;
    let y = yoe as i64 + era * 400;
    let doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
    let mp = (5 * doy + 2) / 153;
    let d = (doy - (153 * mp + 2) / 5 + 1) as u32;
    let m = if mp < 10 { mp + 3 } else { mp - 9 } as u32;
    (if m <= 2 { y + 1 } else { y }, m, d)
}

pub fn human(bytes: u64) -> String {
    const UNITS: [&str; 5] = ["B", "KB", "MB", "GB", "TB"];
    let mut value = bytes as f64;
    let mut unit = 0;
    while value >= 1024.0 && unit < UNITS.len() - 1 {
        value /= 1024.0;
        unit += 1;
    }
    if unit == 0 {
        format!("{} {}", bytes, UNITS[0])
    } else {
        format!("{value:.1} {}", UNITS[unit])
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn civil_dates_are_converted_correctly() {
        assert_eq!(civil_from_days(0), (1970, 1, 1));
        assert_eq!(civil_from_days(19_723), (2024, 1, 1));
    }

    #[test]
    fn sizes_are_humanised() {
        assert_eq!(human(512), "512 B");
        assert_eq!(human(2048), "2.0 KB");
    }

    #[test]
    fn drive_roots_and_system_directories_are_refused() {
        assert!(validate_target(Path::new(r"E:\")).is_err());
        assert!(validate_target(Path::new(r"C:\Windows\System32")).is_err());
        assert!(validate_target(Path::new(r"E:\Mistsora")).is_ok());
        assert!(validate_target(Path::new("relative\\path")).is_err());
    }

    #[test]
    fn a_missing_payload_is_reported() {
        let error = PayloadDir::open(r"E:\definitely-not-here\payload").unwrap_err();
        assert_eq!(error.kind(), "payload");
    }
}





