# Mistsora 交接文档（1.0.5 / 重构版）

> 给下一个会话或下一位接手的人看。**先读这份，再读 BUILD.md。**

## 1. 这是什么

Mistsora 是原「YT Downloader」的 1.0.5 重构版：UI 从 Tauri + React 换成 **Kotlin + Compose Desktop + Miuix**，
下载能力完全复用原 Rust 后端（通过 `#[path]` 直接 include `src-tauri/src/**`，不复制代码）。

品牌：**Mistsora** — Open-source Media Downloader，开发者署名 **Mistvithra**。
老版本源码（`src/`、`src-tauri/`、`src-setup/`）**全部保留**，两套实现共存，用 tag 区分。

## 2. 仓库结构

```
backend/        Rust JSON-RPC 后端（bin: ytd-backend.exe），include src-tauri 业务模块
setup/          Rust 安装器引擎（bin: ytd-setup.exe），install/uninstall/launch
bootstrapper/   Rust 单文件 SFX stub（bin: MistsoraSetup.exe，GUI 子系统 + 内嵌图标）
desktop/        Kotlin Compose 桌面应用
  src/main/kotlin/com/ytdownloader/desktop/
    Main.kt       窗口、快捷键、页面路由、代理注入、最大化圆角处理
    AppState.kt   后端连接、事件订阅、设置/任务/收藏状态
    ui/           Design.kt(令牌) Shell.kt(侧栏/流光) Pages.kt(六页) FilePicker 已删→NativePicker
    setup/        Uninstaller.kt（应用内卸载界面）
installer/      Kotlin Compose 安装器（模块名 MistsoraSetup，含 SetupPages.kt）
src-tauri/      老 Tauri 后端源码（被 backend include，勿删）
src-setup/     老 Tauri 安装器源码（被 setup include，勿删）
src/            老 React 前端（保留）
release/probe/  构建与验证脚本（见第 4 节）
```

## 3. 关键设计决策

| 决策 | 原因 |
| --- | --- |
| UI 全自绘 + Miuix 组件 | 要求 MIUI X 观感、禁止 Mica/Acrylic/MD3 |
| 数据目录仍在 `<安装目录>\data` | 不迁移用户数据，旧版本数据可手动拷贝 |
| Java 包名/二进制名保留 `ytdownloader`、`ytd-*` | 内部标识，改名会影响路径与兼容性 |
| 安装器根目录安装时多套一层 `app\` | `<盘符>\bin` 如果存在旧 JRE，jpackage 会加载错 JVM |
| 打包断言 `runtime\bin\java.dll` | 曾因 runtime 被 FFmpeg 顶掉导致装完无法启动 |
| 自绘文件选择器 → 系统对话框 | 自绘面板反复调不好，用户明确要求用原生 |

## 4. 构建 / 打包 / 验证

```powershell
$p = 'E:\DeepSeek Harness Workspace\YTDownloader'
$env:JAVA_HOME = "$p\release\probe\jdk21"
$env:GRADLE_USER_HOME = "$p\release\probe\gradle-home"
$env:CARGO_HOME = "$p\release\probe\cargo-home"

# 编译
& "$p\release\probe\gradle-9.9.3\bin\gradle.bat" --no-daemon -p desktop compileKotlin
& "$p\release\probe\gradle-9.9.3\bin\gradle.bat" --no-daemon -p installer compileKotlin

# 后端
cargo build --release -p ytd-backend -p ytd-setup -p ytd-bootstrapper
cargo test  --release -p ytd-backend        # 136 通过

# 打包（会重建 app image → installer image → 单文件）
& "$p\release\probe\package-installer.ps1"
& "$p\release\probe\package-sfx.ps1"
# 产物：installer\build\dist\Mistsora-1.0.5-Setup.exe  (~455 MB)

# 实机验证
& "$p\release\probe\capture-window.ps1" -Title 'Mistsora' -Out "$p\release\probe\evidence\x.png"
```

静默安装/卸载验证用 `/S /D=<dir>`，卸载用 `<dir>\Mistsora.exe --uninstall /S`。

## 5. 当前状态

**已完成并验证**：品牌迁移（名称/图标/元数据/快捷方式/注册表）、六页 UI 重构、窄侧栏 + 流光背景、
36dp 选项卡圆角、玻璃边框材质、安装器六页卡片化 + 过渡、卸载器重做、原生文件对话框、
设置自动保存、强调色注入（含壁纸取色）、缩略图、队列实时事件订阅、完成任务强制 100%。

**待办与结论**（本轮收尾后重排）：

已解决（2026-12-02，未提交）：

1. ~~进度条不实时~~：已实现。`stream_args` 带 `--newline` + `--progress-template`，
   `progress.rs` 解析 `YTPROG|` 行，`manager.rs` 按 200ms 节流发 `task:progress`，
   `AppState.onEvent` 逐帧更新进度。
2. ~~已完成任务行仍显示速度/字节~~：已改。`Pages.kt` 的 `TaskCard` 在 `completed` 时只显示
   `100%`，速度与已下载字节不再追加（文件大小在历史页看）。
3. ~~壁纸取色是最饱和单点~~：已改。新增 `ui/WallpaperSeed.kt`：48×48 采样 → 8 段色相量化
   （每段 45°）→ 按「有色像素面积 × 饱和度和」选主色相 → 段内饱和度加权均值，再夹到
   可读区间（s≥0.45，v∈[0.45,0.80]）。纯灰壁纸返回中性灰，不会因为灰色的 hue=0 变红；
   文件缺失/读不了才退回默认紫罗兰。`Theme.kt` 的 `wallpaperSeed()` 现在只是包装。
4. 重复事件订阅：`AppState.connect()` 里那个额外的 `client.events` 采集器已删（每次
   `retryConnect()` 都会再挂一个，事件被重复处理；`task:finished` 这个事件后端根本不发）。
   订阅只保留 `init` 里的单个采集器。
5. ~~中文路径曾写成 `????`~~：`NativePicker` 已强制 UTF-8；当前
   `data\config\settings.json` 的 `outputDir` 是正常的 `E:\下载`，不需要重选目录。

仍未做：

1. 安装器进度页/完成页、卸载完成页未逐页截图（要跑真实安装/卸载，本轮未做）。
2. 真背景模糊：Haze 2.1.0 与 miuix-blur 都会整层纹理化 → **文字发糊**，已回退为边框玻璃。
   要做只能自写 AGSL `RuntimeShader` 只采样卡片矩形。

**设置页重排（2026-12-02，未提交）**：

- 设置页从「一列八组」改成左侧分类栏 + 右侧只显示当前类目（`SettingsPage` + `SettingsSection` 枚举）。
  类目：通用 / 下载（下载 + 限制两张卡）/ YouTube / Cookies / 网络 / 外观 / 高级。
  切换类目时列表回到顶部（`remember(section) { LazyListState() }`）。
- Cookies 里加了可折叠的「使用教程」：什么时候需要（年龄限制、会员、`Sign in to confirm you're not a bot`）、
  三种方式怎么选、cookies.txt 五步导出、注意事项（别外传 / 会过期 / 无痕窗口）。
- 顺带修了 `TextLine` / `PathLine` 的标签：关掉 `useLabelAsPlaceholder`，字段有值时标签不再消失
  （原来「上次页面」只剩一个裸 `home`，看不出这个框是什么）。
- 实机验证：类目切换、切类目后滚动位置重置、教程展开/收起都截图确认；`gradle compileKotlin` 通过。

**字体与字号（2026-12-02，未提交）**：

- 没有「Nomorel 字体」这回事：本机 599 个已安装字体家族里没有，`C:\Windows\Fonts`、
  用户字体目录和常见磁盘目录也没找到该字体文件；用户要的是「MiSans 里的默认粗细」。
- 之前 `withFont` 把 main/paragraph/body1/body2/footnote1/footnote2 全部强制成 Medium(500)，
  13–15sp 中文在暗色底上又粗又糊、边缘发毛。现在正文回到 Regular(400)，按钮保留 Medium，
  标题保留原有字重（只换 fontFamily）。
- 字号：`BODY_TEXT_SCALE 1.14` / `TITLE_TEXT_SCALE 1.04`，紧凑系数 `0.92 → 0.95`；
  当前默认设置（紧凑开）下正文净增约 17.7%。
- 查过 Skiko 0.156.1：没有可用的文字抗锯齿属性（只有 TextStyle 的 subpixel 开关），
  所以「毛刺」只能从字重与字号解决，没有去改渲染参数。

**本轮验证记录**（实跑，非推断）：

- `gradle -p desktop compileKotlin`、`gradle -p installer compileKotlin` 均通过。
- `cargo test --release -p ytd-backend`：136 通过。
- 壁纸取色的算法验证用裸 JVM 调 `WallpaperSeed.seedFromImage`（classpath 只加
  `desktop\build\classes\kotlin\main` + kotlin-stdlib），合成图结果：
  蓝底 + 0.6% 纯红块 → `#447ECC` 蓝（旧逻辑取到 `#FF0000` 红）；橙底 + 小面积青色 → 橙；
  灰阶渐变 → `#797979` 中性灰；真实壁纸 3840×2400 → `#0F3373`（旧逻辑 `#043DFC`，过艳）。
- UI 改动（第 2 条）**只做了编译验证**，没有实机截图；要截图得先跑通一次真实下载。

## 6. 提交与发布状态

- 2026-12-02 已按 4 个 commit 拆分并推送到 `origin/release/1.0.5`：
  ①`refactor(host)` ②`feat(desktop)` ③`feat(backend)` ④`docs`。
- tag **`1.0.4-MIUIX`**（附注 tag，正文就是 `RELEASE-NOTES-1.0.4-MIUIX.md`）指向 `a6e2142`；
  老 tag `v1.0`–`v1.0.4` 与 `main` 都没动，两套前端靠 tag 区分。
  版本号仍是代码里的 1.0.5，所以产物名是 `Mistsora-1.0.5-Setup.exe`，与 tag 名不同名是有意的。
- 安装包已构建并发布：`installer\build\dist\Mistsora-1.0.5-Setup.exe`（455.1 MB / 477,212,941 字节，
  含 `YTDSFX01` 尾巴，SHA-256 `39677d19dccb563a99aa5bd6c31538b2b043cba22c806e17c9e5ec1ae623cd37`）。
- Release 已发布：<https://github.com/FogGlass/YT-Downloader-by-FogGlass/releases/tag/1.0.4-MIUIX>
  （非草稿、非预发布，附件与本地文件哈希一致）。
- 目标形态：同仓库双前端（Tauri 旧版 + Compose 新版），靠 tag 区分，不删除老源码。

## 7. 环境注意

- 用户机器 `E:\bin` 是 Java 17 JRE，`E:\FFMPEG\bin` 是旧 yt-dlp（2026.10.26）。
  运行时解析会优先命中 `E:\FFMPEG`，导致用旧 yt-dlp；必要时在设置里手动指定运行库目录。
- YouTube 需住宅代理节点；机房 IP 会报 `Sign in to confirm you're not a bot`（与代码无关）。
- GitHub 直连经常被重置（`Recv failure: Connection was reset`），但本机系统代理 `127.0.0.1:7890`
  可用。推送要带代理：`git -c http.proxy=http://127.0.0.1:7890 push`；没有改全局 git 配置。
- GitHub CLI 装在 `E:\Tools\gh`（用户要求不装 C 盘），配置目录 `E:\Tools\gh\config`，
  上传发行版资产时设 `GH_CONFIG_DIR` + `HTTPS_PROXY` 再用 `gh release`。
- 用户对「假装验证通过」极度敏感：任何未经实机验证的改动必须直说。
