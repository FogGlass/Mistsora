#![windows_subsystem = "windows"]
//! Single-file installer launcher.
//!
//! The Compose installer ships as a folder (launcher + JVM runtime + app jars + payload),
//! which cannot be attached to a jpackage launcher. This stub turns that folder into one
//! executable:
//!
//! ```text
//! [ this stub ][ zip of the installer folder ][ u64 zip length ][ "YTDSFX01" ]
//! ```
//!
//! At start it copies the appended zip to a temporary file, extracts it with the
//! `tar.exe` that ships with Windows 10 1803+ (bsdtar reads zip), runs the real installer
//! from there, waits for it, and removes the temporary folder. Everything stays in std, so
//! the stub is a few tens of kilobytes.

use std::fs::{self, File, OpenOptions};
use std::io::{Read, Seek, SeekFrom, Write};
use std::path::{Path, PathBuf};
use std::process::Command;
use std::time::{SystemTime, UNIX_EPOCH};

const MAGIC: &[u8; 8] = b"YTDSFX01";
const FOOTER_LEN: u64 = 16;
const INSTALLER_EXE: &str = "MistsoraSetup.exe";

fn main() {
    let code = run();
    std::process::exit(code);
}

fn run() -> i32 {
    println!("Mistsora 安装程序");
    println!("正在准备安装文件，请稍候…");

    let self_path = match std::env::current_exe() {
        Ok(path) => path,
        Err(error) => {
            eprintln!("无法定位自身：{error}");
            return 2;
        }
    };

    let (zip_offset, zip_len) = match read_footer(&self_path) {
        Ok(value) => value,
        Err(error) => {
            eprintln!("安装包损坏：{error}");
            return 3;
        }
    };

    let work = match temp_dir() {
        Some(dir) => dir,
        None => {
            eprintln!("无法创建临时目录");
            return 4;
        }
    };
    let zip_path = work.join("installer.zip");

    if let Err(error) = copy_payload(&self_path, zip_offset, zip_len, &zip_path) {
        eprintln!("写入临时文件失败：{error}");
        let _ = fs::remove_dir_all(&work);
        return 5;
    }

    let target = work.join("app");
    if let Err(error) = extract(&zip_path, &target) {
        eprintln!("解压失败：{error}");
        let _ = fs::remove_dir_all(&work);
        return 6;
    }
    let _ = fs::remove_file(&zip_path);

    let installer = target.join(INSTALLER_EXE);
    if !installer.is_file() {
        eprintln!("安装包内容不完整：缺少 {INSTALLER_EXE}");
        let _ = fs::remove_dir_all(&work);
        return 7;
    }

    // Installer arguments (`/S`, `/D=…`) belong to the real installer, not to the stub.
    let forwarded: Vec<String> = std::env::args().skip(1).collect();
    let mut command = Command::new(&installer);
    #[cfg(windows)]
    {
        use std::os::windows::process::CommandExt;
        const CREATE_NO_WINDOW: u32 = 0x0800_0000;
        command.creation_flags(CREATE_NO_WINDOW);
    }
    let status = command
        .args(&forwarded)
        .current_dir(&target)
        .status();
    // The installer may have started the application, which keeps its own copies; the
    // extraction folder is only needed while the setup UI runs.
    let _ = fs::remove_dir_all(&work);

    match status {
        Ok(status) if status.success() => 0,
        Ok(_) => 1,
        Err(error) => {
            eprintln!("无法启动安装程序：{error}");
            8
        }
    }
}

/// Read the trailing `[length][magic]` pair and derive where the zip starts.
fn read_footer(path: &Path) -> Result<(u64, u64), String> {
    let mut file = File::open(path).map_err(|error| error.to_string())?;
    let total = file.metadata().map_err(|error| error.to_string())?.len();
    if total <= FOOTER_LEN {
        return Err("文件长度异常".into());
    }
    file.seek(SeekFrom::End(-(FOOTER_LEN as i64)))
        .map_err(|error| error.to_string())?;
    let mut footer = [0u8; FOOTER_LEN as usize];
    file.read_exact(&mut footer)
        .map_err(|error| error.to_string())?;
    if &footer[8..16] != MAGIC {
        return Err("未找到安装数据（该文件可能是不完整的下载）".into());
    }
    let zip_len = u64::from_le_bytes(footer[0..8].try_into().unwrap());
    if zip_len == 0 || zip_len + FOOTER_LEN > total {
        return Err("安装数据长度异常".into());
    }
    Ok((total - FOOTER_LEN - zip_len, zip_len))
}

fn copy_payload(path: &Path, offset: u64, len: u64, target: &Path) -> std::io::Result<()> {
    let mut source = File::open(path)?;
    source.seek(SeekFrom::Start(offset))?;
    let mut output = OpenOptions::new()
        .create(true)
        .write(true)
        .truncate(true)
        .open(target)?;

    let mut remaining = len;
    let mut buffer = vec![0u8; 1024 * 1024];
    let mut written = 0u64;
    let mut step = 0u64;
    while remaining > 0 {
        let want = buffer.len().min(remaining as usize);
        let read = source.read(&mut buffer[..want])?;
        if read == 0 {
            break;
        }
        output.write_all(&buffer[..read])?;
        remaining -= read as u64;
        written += read as u64;
        let percent = (written * 100 / len.max(1)) as u64;
        if percent >= step + 10 {
            step = percent;
            println!("正在准备安装文件… {step}%");
        }
    }
    output.flush()?;
    Ok(())
}

fn extract(zip: &Path, target: &Path) -> Result<(), String> {
    fs::create_dir_all(target).map_err(|error| error.to_string())?;
    let mut command = Command::new("tar.exe");
    command.arg("-xf").arg(zip).arg("-C").arg(target);
    // tar.exe is a console program; without this flag Windows opens a black console
    // window for it even though this launcher is a GUI executable.
    #[cfg(windows)]
    {
        use std::os::windows::process::CommandExt;
        const CREATE_NO_WINDOW: u32 = 0x0800_0000;
        command.creation_flags(CREATE_NO_WINDOW);
    }
    let status = command
        .status()
        .map_err(|error| format!("无法调用 tar.exe：{error}"))?;
    if !status.success() {
        return Err(format!("tar.exe 返回 {}", status.code().unwrap_or(-1)));
    }
    Ok(())
}

fn temp_dir() -> Option<PathBuf> {
    let base = std::env::var_os("TEMP")
        .or_else(|| std::env::var_os("TMP"))
        .map(PathBuf::from)
        .unwrap_or_else(std::env::temp_dir);
    let stamp = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|value| value.as_millis())
        .unwrap_or(0);
    let dir = base.join(format!("ytd-setup-{stamp}"));
    fs::create_dir_all(&dir).ok()?;
    Some(dir)
}



