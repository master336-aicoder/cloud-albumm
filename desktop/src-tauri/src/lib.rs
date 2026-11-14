// CloudAlbum 桌面客户端（Tauri 2）
// 原生能力集中在 Rust 侧：托盘、自启、单实例、监视文件夹、单机模式、安全存储、更新。
#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]

mod commands;
mod runtime;
mod secure_store;
mod state;
mod tray;
mod watcher;

use tauri::{Manager, WindowEvent};

pub fn run() {
    tauri::Builder::default()
        .plugin(
            tauri_plugin_log::Builder::new()
                .level(log::LevelFilter::Info)
                .build(),
        )
        .plugin(tauri_plugin_single_instance::init(|app, _argv, _cwd| {
            tray::show_main(app);
        }))
        .plugin(tauri_plugin_opener::init())
        .plugin(tauri_plugin_dialog::init())
        .plugin(tauri_plugin_notification::init())
        .plugin(tauri_plugin_window_state::Builder::default().build())
        .plugin(tauri_plugin_autostart::init(
            tauri_plugin_autostart::MacosLauncher::LaunchAgent,
            Some(vec!["--hidden"]),
        ))
        .plugin(tauri_plugin_updater::Builder::new().build())
        .manage(state::AppState::new())
        .setup(|app| {
            let handle = app.handle().clone();
            state::init_settings(&handle)?;
            tray::setup(&handle)?;
            watcher::init_manager(&handle);
            runtime::restore_runtime(&handle);
            Ok(())
        })
        .on_window_event(|window, event| {
            if let WindowEvent::CloseRequested { api, .. } = event {
                let state = window.state::<state::AppState>();
                let settings = state.settings();
                if settings.minimize_to_tray && !state.is_quitting() {
                    api.prevent_close();
                    let _ = window.hide();
                }
            }
        })
        .invoke_handler(tauri::generate_handler![
            commands::app_info,
            commands::get_settings,
            commands::save_settings,
            commands::open_data_dir,
            commands::reveal_path,
            commands::open_url,
            commands::notify,
            commands::log_message,
            commands::show_main_window,
            commands::open_asset_window,
            secure_store::secret_save,
            secure_store::secret_load,
            secure_store::secret_clear,
            watcher::watcher_start,
            watcher::watcher_stop,
            watcher::watcher_list,
            watcher::watcher_test_rule,
            runtime::runtime_start,
            runtime::runtime_stop,
            runtime::runtime_status,
            runtime::probe_health,
            commands::update_check,
            commands::update_install,
        ])
        .run(tauri::generate_context!())
        .expect("CloudAlbum desktop failed to start");
}