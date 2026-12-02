//! Cookie diagnostics shared by the headless backend.
//!
//! This is a temporary copy of the read-only diagnostics from
//! `src-tauri/src/commands/cookies.rs` so the Kotlin host can show the same browser /
//! profile / app-bound-encryption information before the two copies are unified in the
//! final backend extraction. No cookie value is ever read, copied or logged.

use std::path::{Path, PathBuf};

use serde::Serialize;

use crate::models::settings::{CookieMode, CookieSettings};

struct BrowserSpec {
    key: &'static str,
    name: &'static str,
    relative: &'static str,
    base: Base,
}

#[derive(Clone, Copy)]
enum Base {
    LocalAppData,
    RoamingAppData,
}

const BROWSERS: &[BrowserSpec] = &[
    BrowserSpec {
        key: "edge",
        name: "Microsoft Edge",
        relative: r"Microsoft\Edge\User Data",
        base: Base::LocalAppData,
    },
    BrowserSpec {
        key: "chrome",
        name: "Google Chrome",
        relative: r"Google\Chrome\User Data",
        base: Base::LocalAppData,
    },
    BrowserSpec {
        key: "brave",
        name: "Brave",
        relative: r"BraveSoftware\Brave-Browser\User Data",
        base: Base::LocalAppData,
    },
    BrowserSpec {
        key: "vivaldi",
        name: "Vivaldi",
        relative: r"Vivaldi\User Data",
        base: Base::LocalAppData,
    },
    BrowserSpec {
        key: "chromium",
        name: "Chromium",
        relative: r"Chromium\User Data",
        base: Base::LocalAppData,
    },
    BrowserSpec {
        key: "firefox",
        name: "Mozilla Firefox",
        relative: r"Mozilla\Firefox",
        base: Base::RoamingAppData,
    },
];

#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct BrowserInfo {
    pub key: String,
    pub name: String,
    pub installed: bool,
    pub user_data_dir: Option<String>,
    pub profiles: Vec<String>,
    pub app_bound_encryption: bool,
}

#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct CookieStatus {
    pub configured_mode: String,
    pub browser_key: String,
    pub browser_name: String,
    pub profile: String,
    pub database_path: Option<String>,
    pub database_exists: bool,
    pub database_size_bytes: u64,
    pub locked: bool,
    pub browser_running: bool,
    pub app_bound_encryption: bool,
    pub installed_browsers: Vec<BrowserInfo>,
    pub message: String,
    pub hint: Option<String>,
}

#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct CookieFileCheck {
    pub path: String,
    pub exists: bool,
    pub readable: bool,
    pub looks_like_cookiejar: bool,
    pub size_bytes: u64,
    pub message: String,
}

pub fn cookie_status(cookies: &CookieSettings) -> CookieStatus {
    let cookies = cookies.clone();

    let installed: Vec<BrowserInfo> = BROWSERS
        .iter()
        .map(|spec| {
            let dir = user_data_dir(spec);
            BrowserInfo {
                key: spec.key.to_string(),
                name: spec.name.to_string(),
                installed: dir.as_ref().map(|dir| dir.is_dir()).unwrap_or(false),
                user_data_dir: dir.as_ref().map(|dir| dir.to_string_lossy().to_string()),
                profiles: dir.as_deref().map(profiles_of).unwrap_or_default(),
                app_bound_encryption: dir
                    .as_deref()
                    .map(has_app_bound_encryption)
                    .unwrap_or(false),
            }
        })
        .collect();

    let configured = if cookies.mode == CookieMode::None {
        String::new()
    } else {
        cookies.browser.trim().to_ascii_lowercase()
    };

    let effective_key = if configured.is_empty() {
        installed
            .iter()
            .find(|browser| browser.key == "edge" && browser.installed)
            .or_else(|| installed.iter().find(|browser| browser.key == "firefox" && browser.installed))
            .or_else(|| installed.iter().find(|browser| browser.installed))
            .map(|browser| browser.key.clone())
            .unwrap_or_else(|| "edge".into())
    } else {
        configured.clone()
    };

    let spec = BROWSERS.iter().find(|spec| spec.key == effective_key);
    let database = spec.and_then(|spec| cookie_database_path(spec, &cookies.profile));

    let (exists, size) = match &database {
        Some(path) => match std::fs::metadata(path) {
            Ok(meta) => (true, meta.len()),
            Err(_) => (false, 0),
        },
        None => (false, 0),
    };

    let locked = database
        .as_ref()
        .map(|path| {
            std::fs::OpenOptions::new()
                .append(true)
                .open(path)
                .map(|_| false)
                .unwrap_or(true)
        })
        .unwrap_or(false);

    let browser_running = process_running(spec.map(|spec| spec.key).unwrap_or("edge"));
    let app_bound = spec
        .and_then(user_data_dir)
        .as_deref()
        .map(has_app_bound_encryption)
        .unwrap_or(false);

    let name = spec
        .map(|spec| spec.name.to_string())
        .unwrap_or_else(|| effective_key.clone());

    let (message, hint) = if cookies.mode == CookieMode::None {
        (
            "当前未启用浏览器 Cookie。".to_string(),
            Some("若视频需要登录才可访问，可在上方切换为「浏览器」。".to_string()),
        )
    } else if database.is_none() {
        (
            format!("未找到 {name} 的 Cookie 数据库。"),
            Some("请确认浏览器已安装并至少启动过一次；也可以改用 cookies.txt。".to_string()),
        )
    } else if !exists {
        (
            format!(
                "未找到 {name} 的 Cookie 数据库（配置文件「{}」）。",
                if cookies.profile.trim().is_empty() {
                    "默认"
                } else {
                    cookies.profile.trim()
                }
            ),
            Some("请在「配置文件」中填写正确的配置文件名（如 Default、Profile 1）。".to_string()),
        )
    } else if app_bound {
        (
            format!("{name} 启用了应用绑定加密，yt-dlp 无法解密其 Cookie。"),
            Some("这是 Edge 127 及以后版本的默认保护方式。请改用导出的 cookies.txt，或选择「不使用 Cookie」继续下载。".to_string()),
        )
    } else if locked {
        (
            format!("{name} 正在运行，Cookie 数据库被占用。"),
            Some("请完全退出浏览器（含后台进程）后重试；也可以改用 cookies.txt 或「不使用 Cookie」。".to_string()),
        )
    } else {
        (
            format!("{name} 的 Cookie 数据库可读（{}）。", human(size)),
            None,
        )
    };

    CookieStatus {
        configured_mode: match cookies.mode {
            CookieMode::None => "none",
            CookieMode::Browser => "browser",
            CookieMode::File => "file",
        }
        .into(),
        browser_key: effective_key,
        browser_name: name,
        profile: cookies.profile.clone(),
        database_path: database.map(|path| path.to_string_lossy().to_string()),
        database_exists: exists,
        database_size_bytes: size,
        locked,
        browser_running,
        app_bound_encryption: app_bound,
        installed_browsers: installed,
        message,
        hint,
    }
}

const COOKIE_SNIFF_BYTES: u64 = 64 * 1024;

pub fn validate_cookie_file(path: &str) -> CookieFileCheck {
    let trimmed = path.trim().to_string();
    if trimmed.is_empty() {
        return CookieFileCheck {
            path: trimmed,
            exists: false,
            readable: false,
            looks_like_cookiejar: false,
            size_bytes: 0,
            message: "尚未选择 cookies.txt。".into(),
        };
    }

    let file = PathBuf::from(&trimmed);
    let metadata = match std::fs::metadata(&file) {
        Ok(metadata) if metadata.is_file() => metadata,
        _ => {
            return CookieFileCheck {
                path: trimmed,
                exists: false,
                readable: false,
                looks_like_cookiejar: false,
                size_bytes: 0,
                message: "文件不存在。".into(),
            }
        }
    };

    let size_bytes = metadata.len();
    if size_bytes == 0 {
        return CookieFileCheck {
            path: trimmed,
            exists: true,
            readable: true,
            looks_like_cookiejar: false,
            size_bytes,
            message: "文件为空（0 字节），请重新从浏览器导出 cookies.txt。".into(),
        };
    }

    let Some(head) = read_head(&file) else {
        return CookieFileCheck {
            path: trimmed,
            exists: true,
            readable: false,
            looks_like_cookiejar: false,
            size_bytes,
            message: "文件存在，但无法读取（可能正被其他程序占用，或没有读取权限）。".into(),
        };
    };

    let looks_like_cookiejar = looks_like_netscape_cookiejar(&head);
    CookieFileCheck {
        path: trimmed,
        exists: true,
        readable: true,
        looks_like_cookiejar,
        size_bytes,
        message: if looks_like_cookiejar {
            "已识别为 Netscape 格式的 cookies.txt。".into()
        } else {
            "文件存在，但不像 Netscape 格式的 cookies.txt（请使用浏览器扩展导出的格式）。".into()
        },
    }
}

fn read_head(path: &Path) -> Option<Vec<u8>> {
    use std::io::Read;
    let file = std::fs::File::open(path).ok()?;
    let mut buffer = Vec::new();
    file.take(COOKIE_SNIFF_BYTES).read_to_end(&mut buffer).ok()?;
    Some(buffer)
}

fn looks_like_netscape_cookiejar(head: &[u8]) -> bool {
    let text = String::from_utf8_lossy(head);
    let mut rows = 0usize;
    for line in text.lines().take(64) {
        let line = line.trim_start_matches('\u{feff}').trim_end_matches('\r').trim();
        if line.is_empty() {
            continue;
        }
        if line.starts_with("# Netscape HTTP Cookie File")
            || line.starts_with("# HTTP Cookie File")
            || line.starts_with("#HttpOnly_")
        {
            return true;
        }
        if !line.starts_with('#') && line.split('\t').count() == 7 {
            rows += 1;
        }
    }
    rows > 0
}

fn user_data_dir(spec: &BrowserSpec) -> Option<PathBuf> {
    let base = match spec.base {
        Base::LocalAppData => std::env::var_os("LOCALAPPDATA")?,
        Base::RoamingAppData => std::env::var_os("APPDATA")?,
    };
    Some(PathBuf::from(base).join(spec.relative))
}

fn profiles_of(user_data: &Path) -> Vec<String> {
    let mut profiles: Vec<String> = Vec::new();
    if let Ok(entries) = std::fs::read_dir(user_data) {
        for entry in entries.filter_map(Result::ok) {
            if !entry.file_type().map(|kind| kind.is_dir()).unwrap_or(false) {
                continue;
            }
            let name = entry.file_name().to_string_lossy().to_string();
            if name == "Default" || name.starts_with("Profile ") {
                profiles.push(name);
            }
        }
    }
    profiles.sort();
    profiles
}

fn cookie_database_path(spec: &BrowserSpec, profile: &str) -> Option<PathBuf> {
    let user_data = user_data_dir(spec)?;
    let profile_name = if profile.trim().is_empty() {
        "Default".to_string()
    } else {
        profile.trim().to_string()
    };

    if spec.key == "firefox" {
        let candidate = user_data
            .join("Profiles")
            .join(&profile_name)
            .join("cookies.sqlite");
        if candidate.is_file() {
            return Some(candidate);
        }
        if let Ok(entries) = std::fs::read_dir(user_data.join("Profiles")) {
            for entry in entries.filter_map(Result::ok) {
                let candidate = entry.path().join("cookies.sqlite");
                if candidate.is_file() {
                    return Some(candidate);
                }
            }
        }
        return None;
    }

    let profile_dir = user_data.join(&profile_name);
    let modern = profile_dir.join("Network").join("Cookies");
    if modern.is_file() {
        return Some(modern);
    }
    let legacy = profile_dir.join("Cookies");
    if legacy.is_file() {
        return Some(legacy);
    }
    Some(modern)
}

fn has_app_bound_encryption(user_data: &Path) -> bool {
    let state = user_data.join("Local State");
    let Ok(text) = std::fs::read_to_string(&state) else {
        return false;
    };
    text.contains("app_bound_encrypted_key")
}

fn process_running(browser_key: &str) -> bool {
    let image = match browser_key {
        "edge" => "msedge.exe",
        "chrome" => "chrome.exe",
        "brave" => "brave.exe",
        "vivaldi" => "vivaldi.exe",
        "firefox" => "firefox.exe",
        _ => return false,
    };

    #[cfg(windows)]
    {
        use std::os::windows::process::CommandExt;
        const CREATE_NO_WINDOW: u32 = 0x0800_0000;
        let output = std::process::Command::new("tasklist")
            .args(["/FI", &format!("IMAGENAME eq {image}"), "/NH"])
            .creation_flags(CREATE_NO_WINDOW)
            .output();
        if let Ok(output) = output {
            let text = String::from_utf8_lossy(&output.stdout).to_ascii_lowercase();
            return text.contains(&image.to_ascii_lowercase());
        }
        false
    }

    #[cfg(not(windows))]
    {
        let _ = image;
        false
    }
}

fn human(bytes: u64) -> String {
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
