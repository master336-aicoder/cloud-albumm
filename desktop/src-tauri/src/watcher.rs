use notify::{Event, EventKind, RecommendedWatcher, RecursiveMode, Watcher};
use serde::{Deserialize, Serialize};
use std::collections::HashMap;
use std::path::{Path, PathBuf};
use std::sync::mpsc::{channel, Sender};
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant, SystemTime, UNIX_EPOCH};
use tauri::{AppHandle, Emitter, Manager};

fn default_true() -> bool {
    true
}

fn default_debounce() -> u64 {
    5000
}

fn default_mode() -> String {
    "INGEST".into()
}

/// 监视文件夹配置（持久化在前端设置中，随 watcher_start 下发）。
#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct WatchConfig {
    #[serde(default)]
    pub id: String,
    pub path: String,
    #[serde(default = "default_true")]
    pub recursive: bool,
    #[serde(default)]
    pub extensions: Vec<String>,
    #[serde(default)]
    pub exclude: Vec<String>,
    #[serde(default = "default_debounce")]
    pub debounce_ms: u64,
    #[serde(default = "default_mode")]
    pub mode: String,
    pub library_id: Option<i64>,
    pub label: Option<String>,
}

struct WatchHandle {
    config: WatchConfig,
    #[allow(dead_code)]
    root: PathBuf,
    #[allow(dead_code)]
    watcher: RecommendedWatcher,
}

#[derive(Clone)]
struct PendingFile {
    first_seen: Instant,
    size: u64,
    modified_ms: Option<i64>,
}

#[derive(Serialize, Clone)]
#[serde(rename_all = "camelCase")]
struct FileEntry {
    path: String,
    name: String,
    size: u64,
    modified_ms: Option<i64>,
}

#[derive(Serialize, Clone)]
#[serde(rename_all = "camelCase")]
struct BatchPayload {
    watch_id: String,
    mode: String,
    library_id: Option<i64>,
    files: Vec<FileEntry>,
    count: usize,
    at: i64,
}

/// 递归监听本地目录：5 s 防抖后按批推送 `watcher://batch`。
/// 仅承诺本地磁盘；网络盘由服务端扫描承担（doc/10 §6.7）。
pub struct WatcherManager {
    app: Mutex<Option<AppHandle>>,
    handles: Arc<Mutex<HashMap<String, WatchHandle>>>,
    pending: Arc<Mutex<HashMap<(String, PathBuf), PendingFile>>>,
    sender: Mutex<Option<Sender<(String, PathBuf)>>>,
}

impl WatcherManager {
    pub fn new() -> Self {
        Self {
            app: Mutex::new(None),
            handles: Arc::new(Mutex::new(HashMap::new())),
            pending: Arc::new(Mutex::new(HashMap::new())),
            sender: Mutex::new(None),
        }
    }

    pub fn attach(&self, app: AppHandle, sender: Sender<(String, PathBuf)>) {
        if let Ok(mut guard) = self.app.lock() {
            *guard = Some(app);
        }
        if let Ok(mut guard) = self.sender.lock() {
            *guard = Some(sender);
        }
    }

pub fn stop_all(&self) {
        if let Ok(mut handles) = self.handles.lock() {
            handles.clear();
        }
        if let Ok(mut pending) = self.pending.lock() {
            pending.clear();
        }
    }
}

/// 启动去抖聚合线程（仅一次）。
pub fn init_manager(app: &AppHandle) {
    let state = app.state::<crate::state::AppState>();
    let (tx, rx) = channel::<(String, PathBuf)>();

    {
        let handles = state.watcher.handles.clone();
        let pending = state.watcher.pending.clone();
        let app_handle = app.clone();
        std::thread::Builder::new()
            .name("watch-ingest".into())
            .spawn(move || loop {
                match rx.recv_timeout(Duration::from_millis(400)) {
                    Ok((watch_id, path)) => {
                        let mut map = match pending.lock() {
                            Ok(m) => m,
                            Err(_) => continue,
                        };
                        let now = Instant::now();
                        let meta = std::fs::metadata(&path).ok();
                        if meta.as_ref().map(|m| !m.is_file()).unwrap_or(true) {
                            continue;
                        }
                        let config = {
                            let guard = match handles.lock() {
                                Ok(g) => g,
                                Err(_) => continue,
                            };
                            guard.get(&watch_id).map(|h| h.config.clone())
                        };
                        let Some(config) = config else { continue };
                        if !accept(&path, &config) {
                            continue;
                        }
                        let size = meta.as_ref().map(|m| m.len()).unwrap_or(0);
                        let modified_ms = meta
                            .as_ref()
                            .and_then(|m| m.modified().ok())
                            .and_then(|t| t.duration_since(UNIX_EPOCH).ok())
                            .map(|d| d.as_millis() as i64);
                        map.entry((watch_id, path))
                            .and_modify(|entry| {
                                entry.size = size;
                                entry.modified_ms = modified_ms;
                            })
                            .or_insert(PendingFile {
                                first_seen: now,
                                size,
                                modified_ms,
                            });
                    }
                    Err(std::sync::mpsc::RecvTimeoutError::Timeout) => {}
                    Err(std::sync::mpsc::RecvTimeoutError::Disconnected) => break,
                }
                flush_batches(&app_handle);
            })
            .ok();
    }

    state.watcher.attach(app.clone(), tx);
}

/// 将超过各自防抖窗口的文件按监视项聚合成批并推送。
fn flush_batches(app: &AppHandle) {
    let state = app.state::<crate::state::AppState>();
    let now = Instant::now();
    let mut ready: HashMap<String, Vec<(PathBuf, PendingFile)>> = HashMap::new();

    let debounces: HashMap<String, u64> = match state.watcher.handles.lock() {
        Ok(guard) => guard
            .iter()
            .map(|(id, h)| (id.clone(), h.config.debounce_ms.max(1000)))
            .collect(),
        Err(_) => return,
    };

    if let Ok(mut pending) = state.watcher.pending.lock() {
        let keys: Vec<(String, PathBuf)> = pending.keys().cloned().collect();
        for key in keys {
            let Some(entry) = pending.get(&key) else { continue };
            let debounce = debounces.get(&key.0).copied().unwrap_or(5000);
if now.duration_since(entry.first_seen) >= Duration::from_millis(debounce) {
                if let Some(value) = pending.remove(&key) {
                    ready.entry(key.0.clone()).or_default().push((key.1.clone(), value));
                }
            }
        }
    }

    for (watch_id, entries) in ready {
        let (mode, library_id) = match state.watcher.handles.lock() {
            Ok(guard) => guard
                .get(&watch_id)
                .map(|h| (h.config.mode.clone(), h.config.library_id))
                .unwrap_or((default_mode(), None)),
            Err(_) => continue,
        };
        let files: Vec<FileEntry> = entries
            .into_iter()
            .map(|(path, entry)| FileEntry {
                name: path
                    .file_name()
                    .map(|n| n.to_string_lossy().to_string())
                    .unwrap_or_default(),
                path: path.to_string_lossy().to_string(),
                size: entry.size,
                modified_ms: entry.modified_ms,
            })
            .collect();
        if files.is_empty() {
            continue;
        }
        let payload = BatchPayload {
            watch_id,
            mode,
            library_id,
            count: files.len(),
            files,
            at: SystemTime::now()
                .duration_since(UNIX_EPOCH)
                .map(|d| d.as_millis() as i64)
                .unwrap_or(0),
        };
        let _ = app.emit("watcher://batch", payload);
    }
}

/// 扩展名与排除规则校验（规则为空表示全部接受）。
pub fn accept(path: &Path, config: &WatchConfig) -> bool {
    let name = path
        .file_name()
        .map(|n| n.to_string_lossy().to_lowercase())
        .unwrap_or_default();
    if name.starts_with('.') || name.ends_with(".tmp") || name.ends_with(".part") {
        return false;
    }
    let excluded = config.exclude.iter().any(|pattern| {
        let pattern = pattern.trim().to_lowercase();
        !pattern.is_empty()
            && (name.contains(&pattern)
                || path
                    .to_string_lossy()
                    .to_lowercase()
                    .contains(&pattern))
    });
    if excluded {
        return false;
    }
    if config.extensions.is_empty() {
        return true;
    }
    let ext = path
        .extension()
        .map(|e| e.to_string_lossy().to_lowercase())
        .unwrap_or_default();
    config
        .extensions
        .iter()
        .map(|e| e.trim().trim_start_matches('.').to_lowercase())
        .any(|e| !e.is_empty() && e == ext)
}

#[tauri::command]
pub fn watcher_start(app: AppHandle, mut config: WatchConfig) -> Result<WatchConfig, String> {
    if config.path.trim().is_empty() {
        return Err("监视目录不能为空".into());
    }
    let root = PathBuf::from(config.path.trim());
    if !root.is_dir() {
        return Err(format!("目录不存在或不可访问: {}", root.display()));
    }
    if config.id.trim().is_empty() {
        config.id = format!("watch-{}", uuid::Uuid::new_v4().simple());
    }
    config.path = root.to_string_lossy().to_string();
    if config.debounce_ms < 1000 {
        config.debounce_ms = 5000;
    }
    if config.mode.is_empty() {
        config.mode = "INGEST".into();
    }

    let state = app.state::<crate::state::AppState>();
    let sender = state
        .watcher
        .sender
        .lock()
        .ok()
        .and_then(|g| g.clone())
        .ok_or_else(|| "监视服务尚未初始化".to_string())?;
    let watch_id = config.id.clone();
    let tx = sender;
    let mut watcher = notify::recommended_watcher(move |res: notify::Result<Event>| {
        if let Ok(event) = res {
            if matches!(event.kind, EventKind::Access(_)) {
                return;
            }
            for path in event.paths {
                let _ = tx.send((watch_id.clone(), path));
            }
        }
    })
    .map_err(|e| format!("创建监视器失败: {e}"))?;

    let mode = if config.recursive {
        RecursiveMode::Recursive
    } else {
        RecursiveMode::NonRecursive
    };
    watcher
        .watch(&root, mode)
        .map_err(|e| format!("监视目录失败: {e}"))?;

    if let Ok(mut handles) = state.watcher.handles.lock() {
        if let Some(old) = handles.remove(&config.id) {
            drop(old);
        }
        handles.insert(
            config.id.clone(),
            WatchHandle {
                config: config.clone(),
                root,
                watcher,
            },
        );
    }
    Ok(config)
}

#[tauri::command]
pub fn watcher_stop(app: AppHandle, id: String) -> Result<(), String> {
    let state = app.state::<crate::state::AppState>();
    if let Ok(mut handles) = state.watcher.handles.lock() {
        handles.remove(&id);
    }
    if let Ok(mut pending) = state.watcher.pending.lock() {
        pending.retain(|(watch_id, _), _| watch_id != &id);
    }
    Ok(())
}

#[tauri::command]
pub fn watcher_list(app: AppHandle) -> Vec<WatchConfig> {
    let state = app.state::<crate::state::AppState>();
    let mut list: Vec<WatchConfig> = state
        .watcher
        .handles
        .lock()
        .map(|guard| guard.values().map(|h| h.config.clone()).collect())
        .unwrap_or_default();
    list.sort_by(|a, b| a.path.cmp(&b.path));
    list
}

#[tauri::command]
pub fn watcher_test_rule(path: String, extensions: Vec<String>, exclude: Vec<String>) -> bool {
    let config = WatchConfig {
        id: "test".into(),
        path: String::new(),
        recursive: true,
        extensions,
        exclude,
        debounce_ms: 5000,
        mode: "INGEST".into(),
        library_id: None,
        label: None,
    };
    let candidate = PathBuf::from(path);
    accept(&candidate, &config) && candidate.is_file()
}