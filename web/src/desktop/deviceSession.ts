import axios from 'axios'
import { isDesktop, native } from './bridge'

/**
 * 设备会话：桌面端使用设备绑定 refresh（Authorization: Bearer），
 * 不使用 WebView Cookie。refresh 令牌经系统凭据库/AES-GCM 加密落盘，不存明文。
 */
export interface DeviceSession {
  deviceId: string
  refreshToken: string
  serverUrl: string
  userLabel?: string
  createdAt: number
}

export interface DeviceUser {
  id: number
  username: string
  displayName: string
  email?: string
  role: string
  permissions: string[]
  timezone?: string
}

export interface PairResult {
  accessToken: string
  refreshToken: string
  expiresIn: number
  deviceId: string
  user: DeviceUser
}

const SECRET_KEY = 'device-session'
const LOCAL_KEY = 'ca.device.session'

let cache: DeviceSession | null | undefined

function normalize(base: string): string {
  return base.trim().replace(/\/+$/, '')
}

function platformName(): string {
  const ua = navigator.userAgent.toLowerCase()
  if (ua.includes('windows')) return 'WINDOWS'
  if (ua.includes('mac')) return 'MACOS'
  return 'LINUX'
}

async function readStored(): Promise<DeviceSession | null> {
  if (cache !== undefined) return cache
  if (isDesktop) {
    try {
      const raw = await native.secretLoad(SECRET_KEY)
      cache = raw ? (JSON.parse(raw) as DeviceSession) : null
    } catch {
      cache = null
    }
  } else {
    try {
      const raw = localStorage.getItem(LOCAL_KEY)
      cache = raw ? (JSON.parse(raw) as DeviceSession) : null
    } catch {
      cache = null
    }
  }
  return cache
}

async function writeStored(session: DeviceSession | null): Promise<void> {
  cache = session
  if (isDesktop) {
    if (session) {
      await native.secretSave(SECRET_KEY, JSON.stringify(session))
    } else {
      await native.secretClear(SECRET_KEY)
    }
  } else if (session) {
    localStorage.setItem(LOCAL_KEY, JSON.stringify(session))
  } else {
    localStorage.removeItem(LOCAL_KEY)
  }
}

/** 读取与指定服务器匹配的设备会话。 */
export async function loadDeviceSession(serverUrl?: string): Promise<DeviceSession | null> {
  const session = await readStored()
  if (!session) return null
  if (serverUrl && normalize(session.serverUrl) !== normalize(serverUrl)) return null
  return session
}

export async function saveDeviceSession(session: DeviceSession): Promise<void> {
  await writeStored(session)
}

export async function clearDeviceSession(): Promise<void> {
  await writeStored(null)
}

/** 配对码换设备令牌（公开接口）。 */
export async function pairDevice(
  serverUrl: string,
  code: string,
  deviceName: string
): Promise<PairResult> {
  const base = normalize(serverUrl)
  if (!base) throw new Error('请先填写服务器地址')
  const response = await axios.post<{ code: number; message: string; data: PairResult }>(
    `${base}/api/v1/client:pair`,
    {
      code: code.trim().toUpperCase(),
      deviceName: deviceName.trim() || 'CloudAlbum 桌面客户端',
      platform: platformName(),
      version: '0.1.0'
    },
    { timeout: 15000 }
  )
  const data = response.data?.data
  if (!data?.accessToken) {
    throw new Error('配对失败：服务器未返回有效令牌')
  }
  await writeStored({
    deviceId: data.deviceId,
    refreshToken: data.refreshToken,
    serverUrl: base,
    userLabel: data.user?.displayName || data.user?.username,
    createdAt: Date.now()
  })
  return data
}

/** 使用设备 refresh 轮换 access token；撤销后返回 null。 */
export async function refreshDeviceSession(serverUrl: string): Promise<PairResult | null> {
  const session = await loadDeviceSession(serverUrl)
  if (!session) return null
  try {
    const response = await axios.post<{ data: PairResult }>(
      `${normalize(serverUrl)}/api/v1/client/refresh`,
      { refreshToken: session.refreshToken },
      { timeout: 15000 }
    )
    const data = response.data?.data
    if (!data?.accessToken) {
      await clearDeviceSession()
      return null
    }
    await writeStored({
      ...session,
      deviceId: data.deviceId ?? session.deviceId,
      refreshToken: data.refreshToken ?? session.refreshToken,
      userLabel: data.user?.displayName || data.user?.username || session.userLabel
    })
    return data
  } catch {
    return null
  }
}

/**
 * 登录成功后为当前设备建立长期绑定：
 * 仅管理员可生成配对码；失败不阻断当前会话（下次启动需重新登录）。
 */
export async function bindCurrentDevice(
  serverUrl: string,
  accessToken: string,
  deviceName: string
): Promise<boolean> {
  const base = normalize(serverUrl)
  try {
    const created = await axios.post<{ data: { code: string } }>(
      `${base}/api/v1/device-pairings`,
      { deviceName: deviceName || 'CloudAlbum 桌面客户端', platform: platformName() },
      { headers: { Authorization: `Bearer ${accessToken}` }, timeout: 10000 }
    )
    const code = created.data?.data?.code
    if (!code) return false
    await pairDevice(base, code, deviceName)
    return true
  } catch {
    return false
  }
}

export function deviceName(): string {
  const platform = platformName()
  return `CloudAlbum 桌面（${platform === 'WINDOWS' ? 'Windows' : platform}）`
}