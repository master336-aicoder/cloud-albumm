import axios from 'axios'
import { ApiError, request } from '../http'
import type {
  PageResult,
  Share,
  ShareAccess,
  ShareCreatePayload,
  ShareMeta,
  TimelineItem
} from '../types'

const SESSION_KEY = 'ca.share.session'
let activeToken = ''

export function setActiveShareToken(token: string): void {
  activeToken = token
}

export const shareSession = {
  get(token: string): string | null {
    try {
      const raw = sessionStorage.getItem(SESSION_KEY)
      if (!raw) return null
      const parsed = JSON.parse(raw) as { token: string; value: string }
      return parsed.token === token ? parsed.value : null
    } catch {
      return null
    }
  },
  set(token: string, value: string): void {
    sessionStorage.setItem(SESSION_KEY, JSON.stringify({ token, value }))
  },
  clear(token?: string): void {
    if (!token) {
      sessionStorage.removeItem(SESSION_KEY)
      return
    }
    const current = this.get(token)
    if (current) sessionStorage.removeItem(SESSION_KEY)
  }
}

const shareHttp = axios.create({ baseURL: '/api/v1', timeout: 30000 })

shareHttp.interceptors.request.use((config) => {
  const session = activeToken ? shareSession.get(activeToken) : null
  if (session) config.headers['X-Share-Session'] = session
  config.headers['X-Request-Id'] = crypto.randomUUID().replace(/-/g, '').slice(0, 16)
  return config
})

shareHttp.interceptors.response.use(
  (response) => {
    const payload = response.data
    if (payload && typeof payload === 'object' && 'data' in payload) {
      return (payload as { data: unknown }).data
    }
    return payload
  },
  (raw: unknown) => {
    const error = raw as {
      response?: { status?: number; data?: Record<string, unknown> }
      message?: string
      code?: string
    }
    const status = error.response?.status
    const payload = error.response?.data ?? {}
    const code = payload.code ? String(payload.code) : `CA-COM-${status ?? 999}`
    const message = typeof payload.message === 'string' && payload.message
      ? payload.message
      : status === 410
        ? '分享已失效'
        : status === 404
          ? '分享不存在'
          : status === 401
            ? '需要密码或会话已过期'
            : '网络异常，请稍后重试'
    return Promise.reject(new ApiError(message, code, status, payload.data ?? payload))
  }
)

export const shareApi = {
  list(params: { page?: number; size?: number; status?: string } = {}): Promise<PageResult<Share>> {
    return request.get<PageResult<Share>>('/shares', { params, silent: true })
  },
  create(payload: ShareCreatePayload): Promise<Share> {
    return request.post<Share>('/shares', payload, { silent: true })
  },
  update(
    id: number,
    payload: Partial<{
      status: string
      ttlDays: number
      expiresAt: string
      allowDownload: boolean
      allowOriginal: boolean
      watermark: boolean
      maxViews: number
      password: string | null
    }>
  ): Promise<Share> {
    return request.patch<Share>(`/shares/${id}`, payload, { silent: true })
  },
  remove(id: number): Promise<void> {
    return request.delete<void>(`/shares/${id}`, { silent: true })
  },
  accesses(id: number, params: { page?: number; size?: number } = {}): Promise<PageResult<ShareAccess>> {
    return request.get<PageResult<ShareAccess>>(`/shares/${id}/accesses`, { params, silent: true })
  }
}

export const visitorApi = {
  meta(token: string): Promise<ShareMeta> {
    setActiveShareToken(token)
    return shareHttp.get<unknown, ShareMeta>(`/s/${encodeURIComponent(token)}`)
  },
  unlock(token: string, password: string): Promise<{ shareSession: string; expiresIn: number }> {
    setActiveShareToken(token)
    return shareHttp.post<unknown, { shareSession: string; expiresIn: number }>(
      `/s/${encodeURIComponent(token)}:unlock`,
      { password }
    )
  },
  items(
    token: string,
    params: { cursor?: string; limit?: number } = {}
  ): Promise<{ items: TimelineItem[]; nextCursor: string | null; hasMore: boolean }> {
    setActiveShareToken(token)
    return shareHttp.get<unknown, { items: TimelineItem[]; nextCursor: string | null; hasMore: boolean }>(
      `/s/${encodeURIComponent(token)}/items`,
      { params }
    )
  },
  thumbUrl(token: string, assetId: number, size: 's' | 'm' | 'l' = 'm'): string {
    return `/api/v1/s/${encodeURIComponent(token)}/assets/${assetId}/thumb?size=${size}`
  },
  contentUrl(token: string, assetId: number): string {
    return `/api/v1/s/${encodeURIComponent(token)}/assets/${assetId}/content`
  },
  downloadUrl(token: string, assetId: number): string {
    return `/api/v1/s/${encodeURIComponent(token)}/assets/${assetId}/download`
  }
}

export function applyShareSession(token: string, value: string): void {
  shareSession.set(token, value)
  setActiveShareToken(token)
}

/** 访客页的 <img> 无法设置请求头，追加 share_session 查询参数兜底 */
export function withShareSession(url: string): string {
  const session = activeToken ? shareSession.get(activeToken) : null
  if (!session) return url
  return url + (url.includes('?') ? '&' : '?') + 'share_session=' + encodeURIComponent(session)
}