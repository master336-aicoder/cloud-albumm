import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import { isDesktop, native, onEvent, type RuntimeStatus } from '@/desktop/bridge'

export type ConnectionMode = 'remote' | 'local'
export type ConnectionState = 'unknown' | 'checking' | 'online' | 'offline'

export interface ServerProfile {
  id: string
  name: string
  url: string
  lastUsedAt: number
}

const STORAGE_KEY = 'ca.connection.profiles'

function normalizeBaseUrl(input: string): string {
  const value = input.trim().replace(/\/+$/, '')
  if (!value) return ''
  if (/^https?:\/\//i.test(value)) return value
  if (/^(localhost|127\.0\.0\.1|\d+\.\d+\.\d+\.\d+)/.test(value)) {
    return `http://${value}`
  }
  return `https://${value}`
}

function loadProfiles(): ServerProfile[] {
  try {
    const raw = localStorage.getItem(STORAGE_KEY)
    if (!raw) return []
    const parsed = JSON.parse(raw) as ServerProfile[]
    return Array.isArray(parsed) ? parsed.filter((item) => item && item.url) : []
  } catch {
    return []
  }
}

/**
 * 连接管理：远程实例 / 单机模式，多实例切换、健康检查与离线状态。
 * 远程模式使用设备令牌（Bearer + refresh），不依赖 WebView Cookie。
 */
export const useConnectionStore = defineStore('connection', () => {
  const mode = ref<ConnectionMode>((localStorage.getItem('ca.connection.mode') as ConnectionMode) || 'remote')
  const profiles = ref<ServerProfile[]>(loadProfiles())
  const activeProfileId = ref<string>(localStorage.getItem('ca.connection.active') || '')
  const state = ref<ConnectionState>('unknown')
  const latencyMs = ref(0)
  const lastError = ref('')
  const checkedAt = ref(0)
  const runtime = ref<RuntimeStatus | null>(null)
  let pollTimer: number | null = null

  const activeProfile = computed<ServerProfile | null>(
    () => profiles.value.find((item) => item.id === activeProfileId.value) ?? profiles.value[0] ?? null
  )

  const serverBase = computed<string>(() => {
    if (mode.value === 'local') {
      return runtime.value?.baseUrl ?? ''
    }
    return activeProfile.value?.url ?? ''
  })

  /** API 根地址：浏览器同源；桌面端指向所选实例或本地 sidecar。 */
  const apiBase = computed<string>(() => {
    if (!isDesktop) return '/api/v1'
    if (mode.value === 'local') {
      return serverBase.value ? `${serverBase.value}/api/v1` : ''
    }
    return serverBase.value ? `${serverBase.value}/api/v1` : '/api/v1'
  })

  const online = computed(() => state.value === 'online')
  const configured = computed(() => mode.value === 'local' || Boolean(activeProfile.value?.url))

  function persist(): void {
    localStorage.setItem('ca.connection.mode', mode.value)
    localStorage.setItem('ca.connection.active', activeProfileId.value)
    localStorage.setItem(STORAGE_KEY, JSON.stringify(profiles.value))
  }

  function setMode(next: ConnectionMode): void {
    mode.value = next
    state.value = 'unknown'
    persist()
  }

  function upsertProfile(name: string, url: string): ServerProfile {
    const normalized = normalizeBaseUrl(url)
    const existing = profiles.value.find((item) => item.url === normalized)
    if (existing) {
      existing.name = name || existing.name
      existing.lastUsedAt = Date.now()
      activeProfileId.value = existing.id
      persist()
      return existing
    }
    const profile: ServerProfile = {
      id: crypto.randomUUID(),
      name: name || normalized.replace(/^https?:\/\//, ''),
      url: normalized,
      lastUsedAt: Date.now()
    }
    profiles.value.unshift(profile)
    if (profiles.value.length > 8) profiles.value = profiles.value.slice(0, 8)
    activeProfileId.value = profile.id
    persist()
    return profile
  }

  function removeProfile(id: string): void {
    profiles.value = profiles.value.filter((item) => item.id !== id)
    if (activeProfileId.value === id) {
      activeProfileId.value = profiles.value[0]?.id ?? ''
    }
    persist()
  }

  function selectProfile(id: string): void {
    const profile = profiles.value.find((item) => item.id === id)
    if (!profile) return
    activeProfileId.value = id
    profile.lastUsedAt = Date.now()
    persist()
  }

  async function check(): Promise<boolean> {
    if (!isDesktop) {
      state.value = 'online'
      return true
    }
    if (!serverBase.value) {
      state.value = 'offline'
      lastError.value = mode.value === 'local' ? '本地服务尚未启动' : '尚未配置服务器地址'
      return false
    }
    state.value = 'checking'
    try {
      const result = await native.probeHealth(serverBase.value)
      latencyMs.value = result.latencyMs
      checkedAt.value = Date.now()
      if (result.ok) {
        state.value = 'online'
        lastError.value = ''
        return true
      }
      state.value = 'offline'
      lastError.value = result.detail || `健康检查返回 ${result.status}`
      return false
    } catch (error) {
      state.value = 'offline'
      lastError.value = (error as Error).message
      return false
    }
  }

  function startPolling(intervalMs = 30000): void {
    stopPolling()
    if (!isDesktop) return
    pollTimer = window.setInterval(() => {
      void check()
    }, intervalMs)
  }

  function stopPolling(): void {
    if (pollTimer !== null) {
      window.clearInterval(pollTimer)
      pollTimer = null
    }
  }

  /** 单机模式：启动 sidecar 并等待就绪。 */
  async function ensureLocalRuntime(timeoutMs = 60000): Promise<boolean> {
    if (!isDesktop) {
      state.value = 'online'
      return true
    }
    mode.value = 'local'
    persist()
    let status = await native.runtimeStatus()
    runtime.value = status
    if (status.state !== 'ready') {
      await native.runtimeStart()
      const deadline = Date.now() + timeoutMs
      while (Date.now() < deadline) {
        await new Promise((resolve) => setTimeout(resolve, 600))
        status = await native.runtimeStatus()
        runtime.value = status
        if (status.state === 'ready' || status.state === 'failed') break
      }
    }
    if (status.state === 'ready') {
      state.value = 'online'
      lastError.value = ''
      return true
    }
    state.value = 'offline'
    lastError.value = status.message || '本地服务启动失败'
    return false
  }

  async function stopLocalRuntime(): Promise<void> {
    if (!isDesktop) return
    runtime.value = await native.runtimeStop()
    state.value = 'offline'
  }

  function bindRuntimeEvents(): void {
    if (!isDesktop) return
    void onEvent<RuntimeStatus>('runtime://status', (payload) => {
      runtime.value = payload
      if (payload.state === 'ready') {
        state.value = 'online'
        lastError.value = ''
      } else if (payload.state === 'failed') {
        state.value = 'offline'
        lastError.value = payload.message || '本地服务异常'
      }
    })
    void native.runtimeStatus().then((status) => {
      runtime.value = status
    })
  }

  return {
    mode,
    profiles,
    activeProfileId,
    activeProfile,
    serverBase,
    apiBase,
    state,
    latencyMs,
    lastError,
    checkedAt,
    runtime,
    online,
    configured,
    setMode,
    upsertProfile,
    removeProfile,
    selectProfile,
    check,
    startPolling,
    stopPolling,
    ensureLocalRuntime,
    stopLocalRuntime,
    bindRuntimeEvents
  }
})

export function connectionStoreApiBase(): string {
  if (!isDesktop) return '/api/v1'
  const mode = (localStorage.getItem('ca.connection.mode') as ConnectionMode) || 'remote'
  if (mode === 'local') {
    try {
      const raw = localStorage.getItem('ca.connection.runtime')
      if (raw) {
        const status = JSON.parse(raw) as RuntimeStatus
        if (status.baseUrl) return `${status.baseUrl}/api/v1`
      }
    } catch {
      // 忽略
    }
    return ''
  }
  try {
    const profiles = loadProfiles()
    const activeId = localStorage.getItem('ca.connection.active') || ''
    const profile = profiles.find((item) => item.id === activeId) ?? profiles[0]
    return profile?.url ? `${profile.url}/api/v1` : '/api/v1'
  } catch {
    return '/api/v1'
  }
}