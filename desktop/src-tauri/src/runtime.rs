use base64::Engine;
use rand::RngCore;
use serde::Serialize;
use std::fs::File;
use std::path::{Path, PathBuf};
use std::process::{Child, Command, Stdio};
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};
use tauri::{AppHandle, Emitter, Manager};

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize)]
#[serde(rename_all = "camelCase")]
pub enum RuntimeState {
    Stopped,
    Starting,
    Ready,
    Stopping,
    Failed,
}

#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct RuntimeStatus {
    pub state: RuntimeState,
    pub port: Option<u16>,
    pub base_url: Option<String>,
    pub data_dir: String,
    pub log_path: Option<String>,
    pub message: Option<String>,
}

struct Inner {
    child: Option<Child>,
    port: Option<u16>,
    state: RuntimeState,
    message: Option<String>,
    log_path: Option<PathBuf>,
}

pub struct LocalRuntime {
    inner: Arc<Mutex<Inner>>,
}

impl LocalRuntime {
    pub fn new() -> Self {
        Self {
            inner: Arc::new(Mutex::new(Inner {
                child: None,
                port: None,
                state: RuntimeState::Stopped,
                message: None,
                log_path: None,
            })),
        }
    }

    pub fn status(&self) -> RuntimeStatus {
        let data = String::new();
        let (state, port, message, log_path, _) = match self.inner.lock() {
            Ok(mut guard) => {
                if let Some(child) = guard.child.as_mut() {
                    if let Ok(Some(exit)) = child.try_wait() {
                        guard.child = None;
                        if guard.state == RuntimeState::Ready {
                            guard.state = RuntimeState::Failed;
                            guard.message = Some(format!("本地服务已退出（code={exit}）"));
                        }
                    }
                }
                (
                    guard.state,
                    guard.port,
                    guard.message.clone(),
                    guard.log_path.clone(),
                    (),
                )
            }
            Err(_) => (RuntimeState::Failed, None, Some("运行时状态不可用".into()), None, ()),
        };
        let _ = data;
        RuntimeStatus {
            state,
            port,
            base_url: port.map(|p| format!("http://127.0.0.1:{p}")),
            data_dir: String::new(),
            log_path: log_path.map(|p| p.to_string_lossy().to_string()),
            message,
        }
    }

    pub fn start(&self, app: &AppHandle) -> Result<(), String> {
        {
            let guard = self.inner.lock().map_err(|_| "运行时状态不可用".to_string())?;
            if matches!(guard.state, RuntimeState::Starting | RuntimeState::Ready)
                && guard.child.is_some()
            {
                return Ok(());
            }
        }
        let data_dir = crate::state::data_dir(app);
        {
            let mut guard = self.inner.lock().map_err(|_| "运行时状态不可用".to_string())?;
            guard.state = RuntimeState::Starting;
            guard.message = Some("正在启动本地服务…".into());
            guard.port = None;
        }
        emit(app, self.status_with_data(&data_dir));

        let app_handle = app.clone();
        let inner = self.inner.clone();
        let data_for_thread = data_dir.clone();
        std::thread::Builder::new()
            .name("local-runtime".into())
            .spawn(move || match launch(&app_handle, &data_for_thread) {
                Ok((child, port, log_path)) => {
                    if let Ok(mut guard) = inner.lock() {
                        guard.child = Some(child);
                        guard.port = Some(port);
                        guard.log_path = Some(log_path);
                    }
                    if wait_healthy(port, Duration::from_secs(45)) {
                        if let Ok(mut guard) = inner.lock() {
                            guard.state = RuntimeState::Ready;
                            guard.message = None;
                        }
                    } else {
                        if let Ok(mut guard) = inner.lock() {
                            if let Some(mut child) = guard.child.take() {
                                let _ = child.kill();
                                let _ = child.wait();
                            }
                            guard.state = RuntimeState::Failed;
                            guard.message = Some("本地服务健康检查超时（45s），请查看日志".into());
                        }
                    }
                }
                Err(reason) => {
                    if let Ok(mut guard) = inner.lock() {
                        guard.state = RuntimeState::Failed;
                        guard.message = Some(reason);
                    }
                }
            })
            .map_err(|e| format!("启动线程失败: {e}"))?;

        // 状态变化由前端轮询 `runtime_status` 获取，同时异步推送一次初始事件。
        let status = self.status_with_data(&data_dir);
        emit(app, status);
        Ok(())
    }

    pub fn stop(&self, app: &AppHandle) -> RuntimeStatus {
        let port = {
            match self.inner.lock() {
                Ok(mut guard) => {
                    if guard.child.is_none() {
                        guard.state = RuntimeState::Stopped;
                        guard.port = None;
                        None
                    } else {
                        guard.state = RuntimeState::Stopping;
                        guard.message = Some("正在停止本地服务…".into());
                        guard.port
                    }
                }
                Err(_) => None,
            }
        };
        let data_dir = crate::state::data_dir(app);
        emit(app, self.status_with_data(&data_dir));

        if let Some(port) = port {
            let client = reqwest::blocking::Client::builder()
                .timeout(Duration::from_secs(2))
                .build();
            if let Ok(client) = client {
                let _ = client
                    .post(format!("http://127.0.0.1:{port}/actuator/shutdown"))
                    .send();
            }
            let deadline = Instant::now() + Duration::from_secs(8);
            loop {
                let exited = match self.inner.lock() {
                    Ok(mut guard) => match guard.child.as_mut() {
                        Some(child) => matches!(child.try_wait(), Ok(Some(_))),
                        None => true,
                    },
                    Err(_) => true,
                };
                if exited || Instant::now() > deadline {
                    break;
                }
                std::thread::sleep(Duration::from_millis(200));
            }
        }

        if let Ok(mut guard) = self.inner.lock() {
            if let Some(mut child) = guard.child.take() {
                let _ = child.kill();
                let _ = child.wait();
            }
            guard.state = RuntimeState::Stopped;
            guard.port = None;
            guard.message = None;
        }
        let status = self.status_with_data(&data_dir);
        emit(app, status.clone());
        status
    }

    fn status_with_data(&self, data_dir: &Path) -> RuntimeStatus {
        let mut status = self.status();
        status.data_dir = data_dir.to_string_lossy().to_string();
        status
    }
}

fn emit(app: &AppHandle, status: RuntimeStatus) {
    let _ = app.emit("runtime://status", status);
}

fn find_jar(app: &AppHandle) -> Option<PathBuf> {
    if let Ok(custom) = std::env::var("CLOUDALBUM_SERVER_JAR") {
        let path = PathBuf::from(custom);
        if path.is_file() {
            return Some(path);
        }
    }
    if let Ok(resource) = app.path().resource_dir() {
        for relative in [
            "resources/cloudalbum-server.jar",
            "cloudalbum-server.jar",
            "server/cloudalbum-server.jar",
        ] {
            let candidate = resource.join(relative);
            if candidate.is_file() {
                return Some(candidate);
            }
        }
    }
    // 开发态：仓库内 Maven 产物
    let dev = PathBuf::from(env!("CARGO_MANIFEST_DIR")).join("../../server/target");
    if let Ok(entries) = std::fs::read_dir(dev) {
        for entry in entries.flatten() {
            let name = entry.file_name().to_string_lossy().to_string();
            if name.starts_with("cloudalbum-server") && name.ends_with(".jar") && !name.contains("sources") {
                return Some(entry.path());
            }
        }
    }
    None
}

fn find_java(app: &AppHandle) -> Option<PathBuf> {
    if let Ok(resource) = app.path().resource_dir() {
        let bundled = resource
            .join("runtime/bin")
            .join(if cfg!(windows) { "java.exe" } else { "java" });
        if bundled.is_file() {
            return Some(bundled);
        }
    }
    if let Ok(resource) = app.path().resource_dir() {
        let nested = resource.join("resources/runtime/bin").join(if cfg!(windows) {
            "java.exe"
        } else {
            "java"
        });
        if nested.is_file() {
            return Some(nested);
        }
    }
    if let Ok(java_home) = std::env::var("JAVA_HOME") {
        let candidate = PathBuf::from(java_home)
            .join("bin")
            .join(if cfg!(windows) { "java.exe" } else { "java" });
        if candidate.is_file() {
            return Some(candidate);
        }
    }
    Some(PathBuf::from(if cfg!(windows) { "java.exe" } else { "java" }))
}

fn rotate_log(path: &Path) {
    if let Ok(meta) = std::fs::metadata(path) {
        if meta.len() > 10 * 1024 * 1024 {
            let backup = path.with_extension("log.1");
            let _ = std::fs::remove_file(&backup);
            let _ = std::fs::rename(path, backup);
        }
    }
}

fn launch(app: &AppHandle, data_dir: &Path) -> Result<(Child, u16, PathBuf), String> {
    let jar = find_jar(app).ok_or_else(|| {
        "未找到本地服务 Jar。请先执行 scripts/build-sidecar.ps1，或将 cloudalbum-server.jar 放入安装目录 resources/。"
            .to_string()
    })?;
    let java = find_java(app)
        .ok_or_else(|| "未找到 Java 运行时。请安装 JRE 21 或使用含 jlink 运行时的安装包。".to_string())?;

    let db_dir = data_dir.join("db");
    let cache_dir = data_dir.join("cache");
    let upload_dir = data_dir.join("uploads");
    let log_dir = data_dir.join("logs");
    for dir in [&db_dir, &cache_dir, &upload_dir, &log_dir] {
        std::fs::create_dir_all(dir).map_err(|e| format!("创建数据目录失败 {}: {e}", dir.display()))?;
    }

    let port = free_port()?;
    let secret = crate::secure_store::secret_get(app, "local-server-secret")
        .filter(|s| !s.is_empty())
        .unwrap_or_else(|| {
            let mut raw = [0u8; 32];
            rand::thread_rng().fill_bytes(&mut raw);
            let value = base64::engine::general_purpose::STANDARD.encode(raw);
            let _ = crate::secure_store::secret_put(app, "local-server-secret", &value);
            value
        });

    let log_path = log_dir.join("server.log");
    rotate_log(&log_path);
    let stdout = File::create(&log_path).map_err(|e| format!("创建日志失败: {e}"))?;
    let stderr = stdout.try_clone().map_err(|e| format!("创建日志失败: {e}"))?;

    let datasource = format!(
        "jdbc:h2:file:{}/cloudalbum;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;AUTO_SERVER=TRUE",
        db_dir.to_string_lossy().replace('\\', "/")
    );

    let mut command = Command::new(&java);
    command
        .arg("-Xmx1g")
        .arg("-XX:+ExitOnOutOfMemoryError")
        .arg("-jar")
        .arg(&jar)
        .env("SERVER_PORT", port.to_string())
        .env("SERVER_ADDRESS", "127.0.0.1")
        .env("SPRING_PROFILES_ACTIVE", "desktop")
        .env("SPRING_DATASOURCE_URL", datasource)
        .env("APP_CACHE_DIR", cache_dir)
        .env("APP_UPLOAD_DIR", upload_dir)
        .env("APP_DEMO_SEED", "false")
        .env("APP_SECRET_KEY", secret)
        .env("MANAGEMENT_ENDPOINT_HEALTH_SHOWDETAILS", "never")
        .stdout(Stdio::from(stdout))
        .stderr(Stdio::from(stderr))
        .stdin(Stdio::null());
    #[cfg(windows)]
    {
        use std::os::windows::process::CommandExt;
        const CREATE_NO_WINDOW: u32 = 0x0800_0000;
        command.creation_flags(CREATE_NO_WINDOW);
    }
    let child = command
        .spawn()
        .map_err(|e| format!("启动本地服务失败（{}）: {e}", java.display()))?;
    log::info!("local runtime started: port={} jar={}", port, jar.display());
    Ok((child, port, log_path))
}

fn free_port() -> Result<u16, String> {
    let listener = std::net::TcpListener::bind("127.0.0.1:0")
        .map_err(|e| format!("分配端口失败: {e}"))?;
    listener
        .local_addr()
        .map(|addr| addr.port())
        .map_err(|e| format!("读取端口失败: {e}"))
}

fn wait_healthy(port: u16, timeout: Duration) -> bool {
    let client = match reqwest::blocking::Client::builder()
        .timeout(Duration::from_secs(2))
        .build()
    {
        Ok(client) => client,
        Err(_) => return false,
    };
    let url = format!("http://127.0.0.1:{port}/actuator/health");
    let deadline = Instant::now() + timeout;
    while Instant::now() < deadline {
        if let Ok(response) = client.get(&url).send() {
            if response.status().is_success() {
                if let Ok(body) = response.text() {
                    if body.contains("\"UP\"") {
                        return true;
                    }
                }
            }
        }
        std::thread::sleep(Duration::from_millis(500));
    }
    false
}

#[tauri::command]
pub fn runtime_start(app: AppHandle) -> Result<(), String> {
    let state = app.state::<crate::state::AppState>();
    state.runtime.start(&app)
}

#[tauri::command]
pub fn runtime_stop(app: AppHandle) -> RuntimeStatus {
    let state = app.state::<crate::state::AppState>();
    state.runtime.stop(&app)
}

#[tauri::command]
pub fn runtime_status(app: AppHandle) -> RuntimeStatus {
    let state = app.state::<crate::state::AppState>();
    let mut status = state.runtime.status();
    status.data_dir = crate::state::data_dir(&app).to_string_lossy().to_string();
    status
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
pub struct HealthProbe {
    pub ok: bool,
    pub status: u16,
    pub latency_ms: u64,
    pub detail: Option<String>,
}

/// 远程连接健康检查：用于连接管理与离线提示。
#[tauri::command]
pub async fn probe_health(url: String) -> Result<HealthProbe, String> {
    tauri::async_runtime::spawn_blocking(move || {
        let base = url.trim().trim_end_matches('/');
        let endpoint = if base.ends_with("/actuator/health") {
            base.to_string()
        } else {
            format!("{base}/actuator/health")
        };
        let client = reqwest::blocking::Client::builder()
            .timeout(Duration::from_secs(6))
            .build()
            .map_err(|e| format!("初始化 HTTP 客户端失败: {e}"))?;
        let started = Instant::now();
        match client.get(&endpoint).send() {
            Ok(response) => {
                let status = response.status().as_u16();
                let body = response.text().unwrap_or_default();
                Ok(HealthProbe {
                    ok: (200..300).contains(&status),
                    status,
                    latency_ms: started.elapsed().as_millis() as u64,
                    detail: Some(body.chars().take(400).collect()),
                })
            }
            Err(error) => Ok(HealthProbe {
                ok: false,
                status: 0,
                latency_ms: started.elapsed().as_millis() as u64,
                detail: Some(error.to_string()),
            }),
        }
    })
    .await
    .map_err(|e| format!("健康检查失败: {e}"))?
}

pub fn restore_runtime(app: &AppHandle) {
    let state = app.state::<crate::state::AppState>();
    let status = state.runtime.status();
    let _ = app.emit("runtime://status", status);
}

/// 退出前同步关停 sidecar（托盘“退出”与系统退出共用）。
pub fn shutdown_for_exit(app: &AppHandle) {
    let state = app.state::<crate::state::AppState>();
    let _ = state.runtime.stop(app);
    state.watcher.stop_all();
}