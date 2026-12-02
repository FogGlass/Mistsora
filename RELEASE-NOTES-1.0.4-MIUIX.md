# Mistsora `1.0.4-MIUIX`

同一仓库的第二套前端：**Tauri + React 版原样保留**（`v1.0`–`v1.0.4`，`src/`、`src-tauri/`、`src-setup/` 一行没删），
这个 tag 是 **Kotlin + Compose Desktop + Miuix** 重做的界面。两套实现共用同一份下载逻辑。

> 版本号说明：仓库内版本号仍是 `1.0.5`，所以安装包文件名是 `Mistsora-1.0.5-Setup.exe`；
> 这个 tag 叫 `1.0.4-MIUIX`，只用来和原来的 `v1.0.4` 区分，不代表 1.0.5 的语义版本。

## 这一版做了什么

**界面**

- Compose Desktop 自绘窗口，Miuix 组件，MiSans 字体，窄图标侧栏 + 流光背景，六个页面：
  新建下载 / 队列 / 历史 / 收藏 / 设置 / 关于。
- 设置页改为左侧分类栏 + 右侧单类目：通用、下载（含数量限制）、YouTube、Cookies、网络、外观、高级。
- Cookies 增加可折叠使用教程：什么时候需要、三种取用方式怎么选、cookies.txt 五步导出、注意事项。
- 手机式的选项卡圆角、玻璃边框、强调色注入、壁纸主色相取色。

**下载**

- 进度实时推送：yt-dlp `--newline` + `--progress-template`，后端按 200ms 节流发事件，界面逐帧更新。
- 已完成任务只显示 `100%`，不再追加速度与字节。
- 队列事件订阅、暂停 / 继续 / 取消 / 重试 / 只重试合并、完成后强制 100%。
- 缩略图、历史、收藏、Cookie 检测、运行库检测。

**后端与安装**

- `ytd-backend.exe`：NDJSON JSON-RPC 后端，通过 `#[path]` 复用 `src-tauri/src/**`，只有一份下载逻辑。
- `ytd-setup.exe`：安装 / 卸载引擎；六页 Kotlin 安装器；`MistsoraSetup.exe` 单文件引导器。
- 安装布局不变：`<安装目录>\data` 保存设置与历史，升级不覆盖、卸载默认保留。

## 重打包说明（2026-12-02）

首次发布的附件在「关于」页与安装器里写了「小米官方授权」——项目并没有拿到这样的授权，
措辞已改为：**使用了 MiSans 字体、字体文件未做修改、使用须遵守 MiSans 字体知识产权许可协议**
（协议本身只要求注明使用了 MiSans，并禁止改编与单独再分发字体）。
附件已用修正后的代码重新构建并覆盖，仓库同时更名为 **Mistsora**。

## 兼容性

- 仅 Windows 11 x64。
- 数据目录、`ytd-*` 二进制名、`com.ytdownloader` 包名与标识符全部保留，旧版本数据可手动拷进新安装目录。
- 旧的 Tauri 版本仍可检出 tag `v1.0.4` 独立构建，与本版互不影响。

## 安装

```text
单文件安装：Mistsora-1.0.5-Setup.exe            （约 477 MB）
静默安装：  Mistsora-1.0.5-Setup.exe /S /D="D:\目标目录"
卸载：      "<安装目录>\Mistsora.exe" --uninstall /S
```

## 已知问题

- 安装器进度页 / 完成页、卸载完成页还没有逐页截图验证。
- 真背景模糊（backdrop blur）未做：Haze 与 miuix-blur 都会整层纹理化导致文字发糊，
  要做只能自写 AGSL `RuntimeShader` 只采样卡片矩形，目前回退为边框玻璃。
- 壁纸取色按 8 段色相量化取主色相，纯灰壁纸会给中性灰强调色（这是有意为之）。
- YouTube 需要住宅代理节点，机房 IP 会报 `Sign in to confirm you're not a bot`。

## 构建

见 `BUILD.md`。三个无头 Rust 二进制 + 两个 Kotlin 模块：

```powershell
cargo build --release -p ytd-backend -p ytd-setup -p ytd-bootstrapper
gradle --no-daemon -p desktop createDistributable
gradle --no-daemon -p installer createDistributable
```

## 致谢与许可

- 界面字体 MiSans，版权归小米科技，随应用分发且未修改。
- 第三方依赖各自遵循其许可；本项目不绕过 DRM、不下载付费内容。
