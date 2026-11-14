use serde::Serialize;
use std::path::PathBuf;
use tauri::{AppHandle, Emitter, Manager, WebviewUrl, WebviewWindowBuilder};
use tauri_plugin_autostart::ManagerExt;
use tauri_plugin_notification::NotificationExt;
use tauri_plugin_updater::UpdaterExt;

use crate::state::{self, DesktopSettings};

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
pub struct AppInfo {
    pub version: String,
    pub tauri_version: String,
    pub platform: String,
    pub arch: String,
    pub data_dir: String,
    pub config_dir: String,
    pub log_dir: String,
    pub single_instance: bool,
    pub start_hidden: bool,
}

#[tauri::command]
pub fn app_info(app: AppHandle) -> AppInfo {
    let platform = std::env::consts::OS.to_string();
    AppInfo {
        version: app.package_info().version.to_string(),
        tauri_version: tauri::VERSION.to_string(),
        platform,
        arch: std::env::consts::ARCH.to_string(),
        data_dir: state::app_data_dir(&app).to_string_lossy().to_string(),
        config_dir: app
            .path()
            .app_config_dir()
            .map(|p| p.to_string_lossy().to_string())
            .unwrap_or_default(),
        log_dir: app
            .path()
            .app_log_dir()
            .map(|p| p.to_string_lossy().to_string())
            .unwrap_or_default(),
        single_instance: true,
        start_hidden: {
            let state = app.state::<state::AppState>();
            state.settings().start_hidden || std::env::args().any(|a| a == "--hidden")
        },
    }
}

#[tauri::command]
pub fn get_settings(app: AppHandle) -> DesktopSettings {
    let state = app.state::<state::AppState>();
    state.settings()
}

#[tauri::command]
pub fn save_settings(app: AppHandle, settings: DesktopSettings) -> Result<DesktopSettings, String> {
    if !matches!(settings.connection_mode.as_str(), "remote" | "local") {
        return Err("连接模式必须为 remote 或 local".into());
    }
    if !matches!(settings.update_channel.as_str(), "stable" | "beta") {
        return Err("更新通道必须为 stable 或 beta".into());
    }
    if settings.upload_concurrency == 0 || settings.upload_concurrency > 8 {
        return Err("上传并发需在 1–8 之间".into());
    }
    if let Some(dir) = settings.data_dir.as_ref() {
        if !dir.trim().is_empty() {
            std::fs::create_dir_all(dir.trim())
                .map_err(|e| format!("数据目录不可写: {e}"))?;
        }
    }
    state::persist_settings(&app, &settings)?;
    let state = app.state::<state::AppState>();
    state.set_settings(settings.clone());

    let manager = app.autolaunch();
    let applied = if settings.launch_at_login {
        manager.enable()
    } else {
        manager.disable()
    };
    if let Err(error) = applied {
        log::warn!("autostart 设置失败: {error}");
    }
    let _ = app.emit("settings://changed", settings.clone());
    Ok(settings)
}

#[tauri::command]
pub fn open_data_dir(app: AppHandle) -> Result<String, String> {
    open_data_dir_internal(&app)
}

pub fn open_data_dir_internal(app: &AppHandle) -> Result<String, String> {
    let dir = state::data_dir(app);
    std::fs::create_dir_all(&dir).map_err(|e| format!("创建数据目录失败: {e}"))?;
    reveal_path(dir.to_string_lossy().to_string())?;
    Ok(dir.to_string_lossy().to_string())
}

#[tauri::command]
pub fn reveal_path(path: String) -> Result<(), String> {
    let target = PathBuf::from(path.trim());
    if !target.exists() {
        return Err("路径不存在".into());
    }
    #[cfg(windows)]
    {
        use std::os::windows::process::CommandExt;
        const CREATE_NO_WINDOW: u32 = 0x0800_0000;
        let mut command = std::process::Command::new("explorer.exe");
        if target.is_file() {
            command.arg(format!("/select,{}", target.display()));
        } else {
            command.arg(&target);
        }
        command.creation_flags(CREATE_NO_WINDOW);
        command
            .spawn()
            .map_err(|e| format!("打开文件管理器失败: {e}"))?;
        Ok(())
    }
    #[cfg(target_os = "macos")]
    {
        let mut command = std::process::Command::new("open");
        if target.is_file() {
            command.arg("-R");
        }
        command.arg(&target);
        command.spawn().map_err(|e| e.to_string())?;
        Ok(())
    }
    #[cfg(all(unix, not(target_os = "macos")))]
    {
        let mut command = std::process::Command::new("xdg-open");
        command.arg(if target.is_file() {
            target.parent().unwrap_or(&target)
        } else {
            &target
        });
        command.spawn().map_err(|e| e.to_string())?;
        Ok(())
    }
}

#[tauri::command]
pub fn open_url(url: String) -> Result<(), String> {
    let value = url.trim();
    if !(value.starts_with("https://") || value.starts_with("http://")) {
        return Err("仅允许打开 http(s) 链接".into());
    }
    #[cfg(windows)]
    {
        use std::os::windows::process::CommandExt;
        const CREATE_NO_WINDOW: u32 = 0x0800_0000;
        std::process::Command::new("cmd")
            .args(["/C", "start", "", value])
            .creation_flags(CREATE_NO_WINDOW)
            .spawn()
            .map_err(|e| format!("打开链接失败: {e}"))?;
    }
    #[cfg(target_os = "macos")]
    {
        std::process::Command::new("open")
            .arg(value)
            .spawn()
            .map_err(|e| e.to_string())?;
    }
    #[cfg(all(unix, not(target_os = "macos")))]
    {
        std::process::Command::new("xdg-open")
            .arg(value)
            .spawn()
            .map_err(|e| e.to_string())?;
    }
    Ok(())
}

#[tauri::command]
pub fn notify(app: AppHandle, title: String, body: String, _silent: Option<bool>) -> Result<(), String> {
    let settings = {
        let state = app.state::<state::AppState>();
        state.settings()
    };
    if !settings.notifications {
        return Ok(());
    }
    let builder = app
        .notification()
        .builder()
        .title(title.chars().take(120).collect::<String>())
        .body(body.chars().take(400).collect::<String>());
    builder.show().map_err(|e| format!("发送通知失败: {e}"))
}

#[tauri::command]
pub fn log_message(level: String, message: String) {
    match level.as_str() {
        "error" => log::error!(target: "frontend", "{message}"),
        "warn" => log::warn!(target: "frontend", "{message}"),
        "debug" => log::debug!(target: "frontend", "{message}"),
        _ => log::info!(target: "frontend", "{message}"),
    }
}

#[tauri::command]
pub fn show_main_window(app: AppHandle) {
    crate::tray::show_main(&app);
}

/// 新窗口打开资产：桌面多窗口能力（FR-CLT-004）。
#[tauri::command]
pub fn open_asset_window(app: AppHandle, asset_id: String) -> Result<(), String> {
    let safe_id: String = asset_id
        .chars()
        .filter(|c| c.is_ascii_alphanumeric() || *c == '-' || *c == '_')
        .collect();
    if safe_id.is_empty() || safe_id.len() > 40 {
        return Err("资产标识非法".into());
    }
    let label = format!("asset-{safe_id}");
    if let Some(window) = app.get_webview_window(&label) {
        let _ = window.show();
        let _ = window.set_focus();
        return Ok(());
    }
    WebviewWindowBuilder::new(
        &app,
        &label,
        WebviewUrl::App(format!("index.html#/assets/{safe_id}").into()),
    )
    .title("CloudAlbum · 查看器")
    .inner_size(1180.0, 820.0)
    .min_inner_size(860.0, 600.0)
    .build()
    .map_err(|e| format!("创建查看器窗口失败: {e}"))?;
    Ok(())
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
pub struct UpdateInfo {
    pub version: String,
    pub current_version: String,
    pub date: Option<String>,
    pub body: Option<String>,
}

#[tauri::command]
pub async fn update_check(app: AppHandle) -> Result<Option<UpdateInfo>, String> {
    let updater = app
        .updater()
        .map_err(|e| format!("更新器不可用（请检查更新公钥配置）: {e}"))?;
    match updater.check().await {
        Ok(Some(update)) => Ok(Some(UpdateInfo {
            version: update.version.clone(),
            current_version: update.current_version.clone(),
            date: update.date.as_ref().map(|d| d.to_string()),
            body: update.body.clone(),
        })),
        Ok(None) => Ok(None),
        Err(error) => Err(format!("检查更新失败: {error}")),
    }
}

#[tauri::command]
pub async fn update_install(app: AppHandle) -> Result<(), String> {
    let updater = app
        .updater()
        .map_err(|e| format!("更新器不可用: {e}"))?;
    let update = updater
        .check()
        .await
        .map_err(|e| format!("检查更新失败: {e}"))?
        .ok_or_else(|| "当前已是最新版本".to_string())?;
    update
        .download_and_install(
            |chunk, total| {
                let _ = app.emit("update://progress", serde_json::json!({ "chunk": chunk, "total": total }));
            },
            || {
                let _ = app.emit("update://finished", ());
            },
        )
        .await
        .map_err(|e| format!("安装更新失败: {e}"))?;
    Ok(())
}