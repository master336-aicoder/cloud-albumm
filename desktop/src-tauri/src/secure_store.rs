use aes_gcm::aead::{Aead, KeyInit};
use aes_gcm::{Aes256Gcm, Nonce};
use rand::RngCore;
use sha2::{Digest, Sha256};
use std::path::PathBuf;
use tauri::{AppHandle, Manager};

const SERVICE: &str = "com.cloudalbum.desktop";
const MAGIC: &[u8; 4] = b"CAV1";

/// 保存令牌/密钥：优先系统凭据库（Windows Credential Manager），
/// 不可用时退回 AES-256-GCM 加密文件，任何情况下都不落明文。
#[tauri::command]
pub fn secret_save(app: AppHandle, key: String, value: String) -> Result<(), String> {
    validate_key(&key)?;
    if let Ok(entry) = keyring::Entry::new(SERVICE, &key) {
        if entry.set_password(&value).is_ok() {
            return Ok(());
        }
    }
    save_fallback(&app, &key, &value)
}

#[tauri::command]
pub fn secret_load(app: AppHandle, key: String) -> Result<Option<String>, String> {
    validate_key(&key)?;
    if let Ok(entry) = keyring::Entry::new(SERVICE, &key) {
        match entry.get_password() {
            Ok(value) => return Ok(Some(value)),
            Err(keyring::Error::NoEntry) => {}
            Err(_) => {}
        }
    }
    load_fallback(&app, &key)
}

#[tauri::command]
pub fn secret_clear(app: AppHandle, key: String) -> Result<(), String> {
    validate_key(&key)?;
    if let Ok(entry) = keyring::Entry::new(SERVICE, &key) {
        let _ = entry.delete_credential();
    }
    let path = secret_path(&app, &key)?;
    if path.exists() {
        std::fs::remove_file(path).map_err(|e| format!("删除密钥失败: {e}"))?;
    }
    Ok(())
}

fn validate_key(key: &str) -> Result<(), String> {
    if key.trim().is_empty() || key.len() > 128 {
        return Err("密钥名称非法".into());
    }
    if !key
        .chars()
        .all(|c| c.is_ascii_alphanumeric() || matches!(c, '_' | '-' | '.' | ':'))
    {
        return Err("密钥名称包含非法字符".into());
    }
    Ok(())
}

fn secret_dir(app: &AppHandle) -> PathBuf {
    app.path()
        .app_data_dir()
        .unwrap_or_else(|_| PathBuf::from("."))
        .join("secrets")
}

fn secret_path(app: &AppHandle, key: &str) -> Result<PathBuf, String> {
    let digest = Sha256::digest(key.as_bytes());
    let name = digest.iter().take(16).map(|b| format!("{b:02x}")).collect::<String>();
    let dir = secret_dir(app);
    std::fs::create_dir_all(&dir).map_err(|e| format!("创建密钥目录失败: {e}"))?;
    Ok(dir.join(format!("{name}.bin")))
}

fn fallback_key(app: &AppHandle) -> Result<[u8; 32], String> {
    let dir = secret_dir(app);
    std::fs::create_dir_all(&dir).map_err(|e| format!("创建密钥目录失败: {e}"))?;
    let salt_path = dir.join("vault.salt");
    let salt = if salt_path.exists() {
        std::fs::read(&salt_path).map_err(|e| format!("读取盐失败: {e}"))?
    } else {
        let mut salt = vec![0u8; 16];
        rand::thread_rng().fill_bytes(&mut salt);
        std::fs::write(&salt_path, &salt).map_err(|e| format!("写入盐失败: {e}"))?;
        salt
    };
    let machine = std::env::var("COMPUTERNAME").unwrap_or_else(|_| "cloudalbum".into());
    let user = std::env::var("USERNAME").unwrap_or_else(|_| "user".into());
    let mut hasher = Sha256::new();
    hasher.update(b"cloudalbum-desktop-vault-v1");
    hasher.update(machine.as_bytes());
    hasher.update(user.as_bytes());
    hasher.update(&salt);
    let digest = hasher.finalize();
    let mut key = [0u8; 32];
    key.copy_from_slice(&digest[..32]);
    Ok(key)
}

fn save_fallback(app: &AppHandle, key: &str, value: &str) -> Result<(), String> {
    let file_key = fallback_key(app)?;
    let cipher = Aes256Gcm::new_from_slice(&file_key).map_err(|e| format!("初始化加密器失败: {e}"))?;
    let mut nonce_bytes = [0u8; 12];
    rand::thread_rng().fill_bytes(&mut nonce_bytes);
    let ciphertext = cipher
        .encrypt(Nonce::from_slice(&nonce_bytes), value.as_bytes())
        .map_err(|e| format!("加密失败: {e}"))?;
    let mut blob = Vec::with_capacity(4 + 12 + ciphertext.len());
    blob.extend_from_slice(MAGIC);
    blob.extend_from_slice(&nonce_bytes);
    blob.extend_from_slice(&ciphertext);
    std::fs::write(secret_path(app, key)?, blob).map_err(|e| format!("写入密钥失败: {e}"))?;
    Ok(())
}

fn load_fallback(app: &AppHandle, key: &str) -> Result<Option<String>, String> {
    let path = secret_path(app, key)?;
    if !path.exists() {
        return Ok(None);
    }
    let blob = std::fs::read(&path).map_err(|e| format!("读取密钥失败: {e}"))?;
    if blob.len() < 4 + 12 + 16 || &blob[..4] != MAGIC {
        return Ok(None);
    }
    let file_key = fallback_key(app)?;
    let cipher = Aes256Gcm::new_from_slice(&file_key).map_err(|e| format!("初始化加密器失败: {e}"))?;
    let nonce = Nonce::from_slice(&blob[4..16]);
    let plaintext = cipher
        .decrypt(nonce, &blob[16..])
        .map_err(|_| "密钥解密失败（可能来自其他设备）".to_string())?;
    String::from_utf8(plaintext)
        .map(Some)
        .map_err(|e| format!("密钥内容非法: {e}"))
}
/// 供 Rust 内部读取密钥（非命令）。
pub fn secret_get(app: &AppHandle, key: &str) -> Option<String> {
    if validate_key(key).is_err() {
        return None;
    }
    if let Ok(entry) = keyring::Entry::new(SERVICE, key) {
        if let Ok(value) = entry.get_password() {
            return Some(value);
        }
    }
    load_fallback(app, key).ok().flatten()
}

/// 供 Rust 内部写入密钥（非命令）。
pub fn secret_put(app: &AppHandle, key: &str, value: &str) -> Result<(), String> {
    validate_key(key)?;
    if let Ok(entry) = keyring::Entry::new(SERVICE, key) {
        if entry.set_password(value).is_ok() {
            return Ok(());
        }
    }
    save_fallback(app, key, value)
}
