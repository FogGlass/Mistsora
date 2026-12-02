# 构建说明

本仓库现在有两套宿主：旧的 Tauri 版本（`src-tauri/` + `src-setup/`）与新的 Kotlin/Compose 版本
（`desktop/` + `installer/` + 三个无头 Rust 二进制）。日常构建只需要新的这套；旧的保留用于对照与回归。

## 目录

```text
backend/        ytd-backend.exe     下载/设置/历史/收藏等 JSON-RPC 后端
setup/          ytd-setup.exe       安装与卸载引擎（无 UI）
bootstrapper/   MistsoraSetup.exe  单文件安装包的引导器
desktop/        Kotlin + Compose + Miuix 应用
installer/      Kotlin + Compose + Miuix 安装器界面
Cargo.toml      workspace：backend / setup / bootstrapper
src-tauri/      旧 Tauri 宿主（独立构建，不在此 workspace 内）
src-setup/      旧 Tauri 安装器宿主
```

三个无头 crate 通过 `#[path]` 复用 `src-tauri/src/**` 与 `src-setup/src/platform.rs` 的业务代码，
因此**只有一份**下载逻辑与 Win32 调用。这是迁移期的过渡结构：合并 `src-tauri` 之后可以彻底去掉 `#[path]`。

## 工具链

| 组件 | 版本 | 位置（本机） |
| --- | --- | --- |
| JDK | 21 | `release/probe/jdk21` |
| Gradle | 9.9.3 | `release/probe/gradle-9.9.3` |
| Kotlin | 2.4.21 | Gradle 插件 |
| Compose Desktop | 1.13.0-rc01 | Gradle 插件 |
| Miuix | 0.9.5-rc02 | Maven |
| Rust | 1.77+ | `release/probe/cargo-home`（CARGO_HOME） |

```powershell
$p = 'E:\DeepSeek Harness Workspace\YTDownloader'
$env:JAVA_HOME          = "$p\release\probe\jdk21"
$env:GRADLE_USER_HOME   = "$p\release\probe\gradle-home"
$env:CARGO_HOME         = "$p\release\probe\cargo-home"
```

## 一、Rust（一次构建三个二进制）

```powershell
cd $p
cargo build --release -p ytd-backend -p ytd-setup -p ytd-bootstrapper
```

产物统一在 `target\release\`：

```text
ytd-backend.exe          约 1.0 MB
ytd-setup.exe            约 350 KB
MistsoraSetup.exe    约 220 KB   （引导器 stub）
```

三者共用根 `Cargo.toml` 的 release profile（`opt-level="z"`、LTO、strip、`panic=abort`）。

## 二、应用

```powershell
# 开发运行
& "$p\release\probe\gradle-9.9.3\bin\gradle.bat" --no-daemon -p desktop run

# 生成 app image（desktop\build\compose\binaries\main\app\Mistsora）
& "$p\release\probe\gradle-9.9.3\bin\gradle.bat" --no-daemon -p desktop createDistributable
```

app image 需要等 `ytd-backend.exe` 落到同目录才能真正下载；打包脚本会自动复制。

## 三、安装器

```powershell
& "$p\release\probe\package-installer.ps1"
```

脚本依次：

1. 构建三个 Rust 二进制（workspace）；
2. 构建应用 app image，并把 `ytd-backend.exe` 放进去；
3. 构建安装器 app image；
4. **staging payload**：`robocopy /XJ` 复制 app image（跳过 `runtime` junction，避免把 FFmpeg
   复制两份），再把真实的 `runtime\`（含 FFmpeg）复制进去；
5. 把 `ytd-setup.exe` 放到安装器 launcher 旁边。

产物：`installer\build\compose\binaries\main\app\MistsoraSetup\`（约 975 MB）。

## 四、单文件安装包

```powershell
& "$p\release\probe\package-sfx.ps1"
```

用 `tar.exe -a` 把安装器目录压成 zip（约 449 MB），再与引导器拼接：

```text
[ stub ][ zip ][ u64 zip 长度 ][ "YTDSFX01" ]
```

产物：`installer\build\dist\Mistsora-1.0.5-Setup.exe`（约 477 MB）。

## 五、验证脚本

| 脚本 | 作用 |
| --- | --- |
| `release/probe/installer-e2e.ps1` | 静默安装 → 校验文件 → 卸载 → 校验数据保留与注册表清理 |
| `release/probe/setup-test.ps1` | 安装引擎单测（安装 / 覆盖升级 / 卸载，假 payload） |
| `release/probe/task-lifecycle.ps1` | 任务暂停 / 继续 / 移除 |
| `release/probe/task-diag.ps1` | 解析阶段取消 |
| `release/probe/package-installer.ps1` | 安装器打包 |
| `release/probe/package-sfx.ps1` | 单文件打包 |

静默参数：`Mistsora-1.0.5-Setup.exe /S /D="D:\目标目录"`；卸载：`Mistsora.exe --uninstall /S`。

## 六、安装布局

```text
<安装目录>\
  Mistsora.exe        启动器 + JVM 配置
  ytd-backend.exe         后端
  ytd-setup.exe           卸载引擎（卸载项指向 Mistsora.exe --uninstall）
  app\                    应用 jar
  runtime\                JRE + FFMPEG-9.0
  data\config|history|favorites|logs|cache|temp|downloads
```

`data\` 在升级安装时**不会被覆盖或删除**；卸载默认也只删程序文件。

## 七、已知约束

- 仅 Windows 11 x64；没有跨平台分支。
- 单文件安装包的引导器是控制台程序，解包时显示百分比（约 14 秒）。
- 无边框窗口无法触发系统 Snap Layouts，应用在标题栏提供「贴靠」按钮，
  并支持 `Ctrl+Alt+←/→/↑/↓`。
- `theme=system` 每 3 秒轮询一次系统主题，切换深浅色无需重启。

