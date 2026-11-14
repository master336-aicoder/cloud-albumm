/**
 * Tauri 桌面桥接层：所有原生能力必须通过本模块暴露。
 * 浏览器环境自动降级为 noop / 友好错误，禁止在共享组件里直接访问 window.__TAURI__。
 */
export interface AppInfo {
  version: string
  tauriVersion: string
  platform: string
  arch: string
  dataDir: string
  configDir: string
  logDir: string
  singleInstance: boolean
  startHidden: boolean
}

export interface DesktopSettings {
  minimizeToTray: boolean
  launchAtLogin: boolean
  startHidden: boolean
  notifications: boolean
  uploadConcurrency: number
  updateChannel: 'stable' | 'beta'
  dataDir?: string | null
  connectionMode: 'remote' | 'local'
}

export interface WatchConfig {
  id: string
  path: string
  recursive: boolean
  extensions: string[]
  exclude: string[]
  debounceMs: number
  mode: 'INGEST' | 'UPLOAD'
  libraryId?: number | null
  label?: string | null
}

export interface WatchBatch {
  watchId: string
  mode: 'INGEST' | 'UPLOAD'
  libraryId?: number | null
  files: Array<{ path: string; name: string; size: number; modifiedMs?: number | null }>
  count: number
  at: number
}

export type RuntimeState = 'stopped' | 'starting' | 'ready' | 'stopping' | 'failed'

export interface RuntimeStatus {
  state: RuntimeState
  port?: number | null
  baseUrl?: string | null
  dataDir: string
  logPath?: string | null
  message?: string | null
}

export interface HealthProbe {
  ok: boolean
  status: number
  latencyMs: number
  detail?: string | null
}

export interface UpdateInfo {
  version: string
  currentVersion: string
  date?: string | null
  body?: string | null
}

type InvokeFn = <T>(cmd: string, args?: Record<string, unknown>) => Promise<T>

const nativeWindow = typeof window !== 'undefined' ? (window as unknown as Record<string, unknown>) : {}
export const isDesktop: boolean = Boolean(nativeWindow.__TAURI_INTERNALS__)

let invokeRef: InvokeFn | null = null

async function getInvoke(): Promise<InvokeFn> {
  if (!invokeRef) {
    const module = await import('@tauri-apps/api/core')
    invokeRef = module.invoke as InvokeFn
  }
  return invokeRef
}

/** 调用 Rust 命令；非桌面环境抛出可展示错误。 */
export async function invoke<T>(cmd: string, args?: Record<string, unknown>): Promise<T> {
  if (!isDesktop) {
    throw new Error('该功能仅在桌面客户端可用')
  }
  const fn = await getInvoke()
  return fn<T>(cmd, args)
}

/** 订阅桌面事件；返回取消订阅函数。非桌面环境返回 noop。 */
export async function onEvent<T>(name: string, handler: (payload: T) => void): Promise<() => void> {
  if (!isDesktop) return () => undefined
  const { listen } = await import('@tauri-apps/api/event')
  const unlisten = await listen<T>(name, (event) => handler(event.payload))
  return unlisten
}

/** 动态导入窗口 API（仅桌面）。 */
export async function currentWindow() {
  const module = await import('@tauri-apps/api/window')
  return module.getCurrentWindow()
}

export const native = {
  async info(): Promise<AppInfo | null> {
    if (!isDesktop) return null
    return invoke<AppInfo>('app_info')
  },

  async getSettings(): Promise<DesktopSettings | null> {
    if (!isDesktop) return null
    return invoke<DesktopSettings>('get_settings')
  },

  async saveSettings(settings: DesktopSettings): Promise<DesktopSettings | null> {
    if (!isDesktop) return null
    return invoke<DesktopSettings>('save_settings', { settings })
  },

  async showWindow(): Promise<void> {
    if (!isDesktop) return
    await invoke('show_main_window')
  },

  async openDataDir(): Promise<string> {
    return invoke<string>('open_data_dir')
  },

  async revealPath(path: string): Promise<void> {
    await invoke('reveal_path', { path })
  },

  async openUrl(url: string): Promise<void> {
    await invoke('open_url', { url })
  },

  async notify(title: string, body: string, silent = false): Promise<void> {
    if (!isDesktop) {
      if (typeof Notification !== 'undefined' && Notification.permission === 'granted') {
        new Notification(title, { body })
      }
      return
    }
    await invoke('notify', { title, body, silent })
  },

  async log(level: 'info' | 'warn' | 'error' | 'debug', message: string): Promise<void> {
    if (!isDesktop) return
    await invoke('log_message', { level, message })
  },

  async openAssetWindow(assetId: string | number): Promise<void> {
    if (!isDesktop) return
    await invoke('open_asset_window', { assetId: String(assetId) })
  },

  async probeHealth(baseUrl: string): Promise<HealthProbe> {
    return invoke<HealthProbe>('probe_health', { url: baseUrl })
  },

  async secretSave(key: string, value: string): Promise<void> {
    await invoke('secret_save', { key, value })
  },

  async secretLoad(key: string): Promise<string | null> {
    return invoke<string | null>('secret_load', { key })
  },

  async secretClear(key: string): Promise<void> {
    await invoke('secret_clear', { key })
  },

  async watcherStart(config: WatchConfig): Promise<WatchConfig> {
    return invoke<WatchConfig>('watcher_start', { config })
  },

  async watcherStop(id: string): Promise<void> {
    await invoke('watcher_stop', { id })
  },

  async watcherList(): Promise<WatchConfig[]> {
    return invoke<WatchConfig[]>('watcher_list')
  },

  async watcherTest(path: string, extensions: string[], exclude: string[]): Promise<boolean> {
    return invoke<boolean>('watcher_test_rule', { path, extensions, exclude })
  },

  async runtimeStart(): Promise<void> {
    await invoke('runtime_start')
  },

  async runtimeStop(): Promise<RuntimeStatus> {
    return invoke<RuntimeStatus>('runtime_stop')
  },

  async runtimeStatus(): Promise<RuntimeStatus> {
    return invoke<RuntimeStatus>('runtime_status')
  },

  async updateCheck(): Promise<UpdateInfo | null> {
    return invoke<UpdateInfo | null>('update_check')
  },

  async updateInstall(): Promise<void> {
    await invoke('update_install')
  }
}

/** 浏览器环境下的本地设置镜像（桌面端以 Rust 落盘为准）。 */
const BROWSER_SETTINGS_KEY = 'ca.desktop.settings'

export function readBrowserSettings(): DesktopSettings {
  try {
    const raw = localStorage.getItem(BROWSER_SETTINGS_KEY)
    if (raw) return { ...defaultSettings(), ...JSON.parse(raw) }
  } catch {
    // 忽略损坏数据
  }
  return defaultSettings()
}

export function writeBrowserSettings(settings: DesktopSettings): void {
  try {
    localStorage.setItem(BROWSER_SETTINGS_KEY, JSON.stringify(settings))
  } catch {
    // 存储不可用时忽略
  }
}

export function defaultSettings(): DesktopSettings {
  return {
    minimizeToTray: true,
    launchAtLogin: false,
    startHidden: false,
    notifications: true,
    uploadConcurrency: 3,
    updateChannel: 'stable',
    dataDir: null,
    connectionMode: 'remote'
  }
}