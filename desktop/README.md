# CloudAlbum Desktop（Windows · Tauri 2）

CloudAlbum 桌面客户端：复用 `web/` 构建产物，原生能力集中在 `src-tauri/` Rust 侧。

## 快速开始

```powershell
# 仓库根目录执行
.\scripts\dev-desktop.ps1              # Vite + 后端 + Tauri 窗口（开发）
.\scripts\build-sidecar.ps1            # Jar + jlink 运行时 → src-tauri/resources
.\scripts\build-desktop.ps1 -Bundle nsis   # Windows 安装包
```

- 远程模式：连接既有实例；管理员登录后自动绑定本机（重启免登录），也可使用 8 位配对码。
- 单机模式：内置 sidecar（H2 file），数据位于 `%APPDATA%\com.cloudalbum.desktop\local-data`。
- 安装包：`src-tauri/target/release/bundle/nsis/CloudAlbum_0.1.0_x64-setup.exe`。

## 能力

托盘常驻 · 开机自启 · 单实例 · 监视文件夹（5 s 防抖） · 窗口拖拽上传 · 系统通知 · 多窗口查看器 · 文件管理器定位 · 单机 sidecar · 设备令牌加密 · 签名更新。

## 目录

| 路径 | 说明 |
| --- | --- |
| `src-tauri/src/state.rs` | 设置持久化、数据目录 |
| `src-tauri/src/tray.rs` | 托盘菜单、显示主窗口 |
| `src-tauri/src/watcher.rs` | notify + 防抖 + 规则过滤 |
| `src-tauri/src/runtime.rs` | 单机 sidecar 生命周期 |
| `src-tauri/src/secure_store.rs` | 凭据库 + AES-256-GCM 回退 |
| `src-tauri/src/commands/mod.rs` | 通知/定位/更新/多窗口等命令 |
| `src-tauri/capabilities/default.json` | 最小权限集 |

完整说明见 [`../doc/12-桌面端实现说明.md`](../doc/12-桌面端实现说明.md)。

## 注意

- 首次使用 NSIS 安装包会安装到 `Program Files`，需要管理员权限；开发调试请直接运行 `target/release/cloudalbum-desktop.exe`。
- 发布更新需替换 `tauri.conf.json → plugins.updater` 的公钥与端点，并设置 `TAURI_SIGNING_PRIVATE_KEY`。
- 托盘图标不支持系统级拖放；拖拽上传请在主窗口内进行。