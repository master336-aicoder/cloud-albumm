use serde::{Deserialize, Serialize};
use std::path::PathBuf;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Mutex, RwLock};
use tauri::{AppHandle, Manager};

use crate::runtime::LocalRuntime;
use crate::watcher::WatcherManager;

/// 桌面端设置（落盘到 app config 目录的 settings.json）。
#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(default, rename_all = "camelCase")]
pub struct DesktopSettings {
    /// 关闭窗口时最小化到托盘
    pub minimize_to_tray: bool,
    /// 开机自启
    pub launch_at_login: bool,
    /// 启动时隐藏主窗口（自启场景）
    pub start_hidden: bool,
    /// 系统通知
    pub notifications: bool,
    /// 上传并发
    pub upload_concurrency: u32,
    /// 更新通道：stable / beta
    pub update_channel: String,
    /// 单机模式数据目录（为空使用默认）
    pub data_dir: Option<String>,
    /// 默认连接模式：remote / local
    pub connection_mode: String,
}

impl Default for DesktopSettings {
    fn default() -> Self {
        Self {
            minimize_to_tray: true,
            launch_at_login: false,
            start_hidden: false,
            notifications: true,
            upload_concurrency: 3,
            update_channel: "stable".into(),
            data_dir: None,
            connection_mode: "remote".into(),
        }
    }
}

pub struct AppState {
    quitting: AtomicBool,
    settings: RwLock<DesktopSettings>,
    settings_path: Mutex<PathBuf>,
    pub runtime: LocalRuntime,
    pub watcher: WatcherManager,
}

impl AppState {
    pub fn new() -> Self {
        Self {
            quitting: AtomicBool::new(false),
            settings: RwLock::new(DesktopSettings::default()),
            settings_path: Mutex::new(PathBuf::new()),
            runtime: LocalRuntime::new(),
            watcher: WatcherManager::new(),
        }
    }

    pub fn settings(&self) -> DesktopSettings {
        self.settings.read().map(|s| s.clone()).unwrap_or_default()
    }

    pub fn set_settings(&self, value: DesktopSettings) {
        if let Ok(mut guard) = self.settings.write() {
            *guard = value;
        }
    }

    pub fn is_quitting(&self) -> bool {
        self.quitting.load(Ordering::SeqCst)
    }

    pub fn mark_quitting(&self) {
        self.quitting.store(true, Ordering::SeqCst);
    }
}

pub fn settings_file(app: &AppHandle) -> PathBuf {
    app.path()
        .app_config_dir()
        .unwrap_or_else(|_| PathBuf::from("."))
        .join("settings.json")
}

pub fn load_settings(app: &AppHandle) -> DesktopSettings {
    let path = settings_file(app);
    std::fs::read_to_string(&path)
        .ok()
        .and_then(|raw| serde_json::from_str::<DesktopSettings>(&raw).ok())
        .unwrap_or_default()
}

pub fn persist_settings(app: &AppHandle, settings: &DesktopSettings) -> Result<(), String> {
    let path = settings_file(app);
    if let Some(parent) = path.parent() {
        std::fs::create_dir_all(parent).map_err(|e| format!("创建配置目录失败: {e}"))?;
    }
    let json = serde_json::to_string_pretty(settings).map_err(|e| format!("序列化设置失败: {e}"))?;
    std::fs::write(&path, json).map_err(|e| format!("写入设置失败: {e}"))?;
    Ok(())
}

pub fn init_settings(app: &AppHandle) -> Result<(), Box<dyn std::error::Error>> {
    let state = app.state::<AppState>();
    let settings = load_settings(app);
    let start_hidden = std::env::args().any(|a| a == "--hidden") || settings.start_hidden;
    state.set_settings(settings);
    if let Ok(mut p) = state.settings_path.lock() {
        *p = settings_file(app);
    }
    if start_hidden {
        if let Some(window) = app.get_webview_window("main") {
            let _ = window.hide();
        }
    }
    Ok(())
}

pub fn data_dir(app: &AppHandle) -> PathBuf {
    let state = app.state::<AppState>();
    let configured = state.settings().data_dir;
    match configured {
        Some(path) if !path.trim().is_empty() => {
            let home = app.path().home_dir().unwrap_or_else(|_| PathBuf::from("."));
            if path.contains('~') {
                PathBuf::from(path.replace('~', &home.to_string_lossy()))
            } else {
                PathBuf::from(path)
            }
        }
        _ => app
            .path()
            .app_data_dir()
            .unwrap_or_else(|_| PathBuf::from("."))
            .join("local-data"),
    }
}

pub fn app_data_dir(app: &AppHandle) -> PathBuf {
    app.path()
        .app_data_dir()
        .unwrap_or_else(|_| PathBuf::from("."))
}