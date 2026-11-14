import axios, { type AxiosRequestConfig } from 'axios'
import { ElMessage } from 'element-plus'
import type { LoginResponse } from './types'
import { tokenStore, withToken } from './token'
import { isDesktop } from '@/desktop/bridge'
import { refreshDeviceSession } from '@/desktop/deviceSession'
import { useConnectionStore } from '@/stores/connection'

declare module 'axios' {
  export interface AxiosRequestConfig {
    /** 页面自行处理错误时置 true，拦截器不弹全局提示 */
    silent?: boolean
    /** 跳过 401 自动刷新（登录、刷新、首启等公开接口） */
    skipAuthRefresh?: boolean
  }
}

export class ApiError extends Error {
  code: string
  status?: number
  data?: unknown
  retryAfter?: number
  traceId?: string

  constructor(message: string, code: string, status?: number, data?: unknown, traceId?: string, retryAfter?: number) {
    super(message)
    this.name = 'ApiError'
    this.code = code
    this.status = status
    this.data = data
    this.traceId = traceId
    this.retryAfter = retryAfter
  }
}

export function isApiError(error: unknown): error is ApiError {
  return error instanceof ApiError
}

export function isContractPending(error: unknown): boolean {
  return isApiError(error) && (error.status === 404 || error.code === 'CA-COM-404' || error.status === 405)
}

export const http = axios.create({
  baseURL: '/api/v1',
  timeout: 30000,
  withCredentials: true
})

http.interceptors.request.use((config) => {
  // 桌面端可指向远程实例或本地 sidecar；浏览器保持同源 /api/v1。
  try {
    const base = useConnectionStore().apiBase
    if (base) config.baseURL = base
  } catch {
    // Pinia 尚未初始化（例如极早的公开请求）时沿用默认 baseURL
  }
  const token = tokenStore.get()
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }
  config.headers['X-Request-Id'] = crypto.randomUUID().replace(/-/g, '').slice(0, 16)
  return config
})

let refreshing: Promise<LoginResponse> | null = null

async function doRefresh(): Promise<LoginResponse> {
  if (isDesktop) {
    const base = useConnectionStore().serverBase
    const session = await refreshDeviceSession(base)
    if (!session) {
      throw new Error('设备令牌已失效，请重新配对或登录')
    }
    tokenStore.set(session.accessToken)
    return {
      accessToken: session.accessToken,
      expiresIn: session.expiresIn,
      user: session.user as unknown as LoginResponse['user']
    }
  }
  const response = await axios.post<{ data: LoginResponse }>(
    '/api/v1/auth/refresh',
    {},
    { withCredentials: true, timeout: 15000 }
  )
  return response.data.data
}

/** 单飞刷新：并发 401 只发起一次 refresh */
export function refreshSession(): Promise<LoginResponse> {
  if (!refreshing) {
    refreshing = doRefresh().finally(() => {
      refreshing = null
    })
  }
  return refreshing
}

function notifyUnauthorized(): void {
  tokenStore.clear()
  window.dispatchEvent(new CustomEvent('ca:unauthorized'))
}

function toApiError(error: unknown): ApiError {
  if (error instanceof ApiError) return error
  const axiosError = error as {
    response?: { status?: number; data?: Record<string, unknown>; headers?: Record<string, string> }
    message?: string
    code?: string
  }
  const response = axiosError.response
  const status = response?.status
  const payload = response?.data ?? {}
  const code = typeof payload.code === 'string' || typeof payload.code === 'number'
    ? String(payload.code)
    : `CA-COM-${status ?? 999}`
  const message = typeof payload.message === 'string' && payload.message
    ? payload.message
    : status === 404
      ? '接口不存在或尚未上线'
      : status === 403
        ? '没有执行该操作的权限'
        : status === 401
          ? '登录状态已失效'
          : axiosError.code === 'ECONNABORTED'
            ? '请求超时，请稍后重试'
            : '网络异常，请稍后重试'
  const retryAfter = Number(response?.headers?.['retry-after'] ?? 0) || undefined
  return new ApiError(message, code, status, payload.data ?? payload, payload.traceId as string | undefined, retryAfter)
}

function showError(error: ApiError, config?: AxiosRequestConfig): void {
  if (config?.silent) return
  if (error.status === 401) return
  ElMessage.error(`${error.message}（${error.code}）`)
}

http.interceptors.response.use(
  (response) => {
    const payload = response.data
    if (payload && typeof payload === 'object' && 'data' in payload) {
      return (payload as { data: unknown }).data
    }
    return payload
  },
  async (rawError) => {
    const config = rawError?.config as (AxiosRequestConfig & { __retried?: boolean }) | undefined
    const status = rawError?.response?.status as number | undefined
    const url = config?.url ?? ''

    if (
      status === 401 &&
      config &&
      !config.__retried &&
      !config.skipAuthRefresh &&
      !url.includes('/auth/login') &&
      !url.includes('/auth/refresh')
    ) {
      config.__retried = true
      try {
        const session = await refreshSession()
        tokenStore.set(session.accessToken)
        return await http(config)
      } catch {
        notifyUnauthorized()
        const expired = new ApiError('登录已过期，请重新登录', 'CA-ACC-003', 401)
        showError(expired, config)
        return Promise.reject(expired)
      }
    }

    const error = toApiError(rawError)
    if (error.status === 401 && !url.includes('/auth/login')) {
      notifyUnauthorized()
    }
    showError(error, config)
    return Promise.reject(error)
  }
)

export const request = {
  get: <T>(url: string, config?: AxiosRequestConfig) => http.get<unknown, T>(url, config),
  post: <T>(url: string, data?: unknown, config?: AxiosRequestConfig) => http.post<unknown, T>(url, data, config),
  patch: <T>(url: string, data?: unknown, config?: AxiosRequestConfig) => http.patch<unknown, T>(url, data, config),
  put: <T>(url: string, data?: unknown, config?: AxiosRequestConfig) => http.put<unknown, T>(url, data, config),
  delete: <T>(url: string, config?: AxiosRequestConfig) => http.delete<unknown, T>(url, config)
}

/** 下载附件：媒体端点通过 access_token 查询参数鉴权 */
export function downloadFile(url: string, filename?: string): void {
  const href = withToken(url)
  const anchor = document.createElement('a')
  anchor.href = href
  anchor.download = filename ?? ''
  anchor.rel = 'noopener'
  document.body.appendChild(anchor)
  anchor.click()
  anchor.remove()
}