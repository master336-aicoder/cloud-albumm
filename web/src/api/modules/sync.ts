import { request } from '../http'
import type { ChangeFeed } from '../types'
import { tokenStore } from '../token'

export const syncApi = {
  changes(since = 0, limit = 200): Promise<ChangeFeed> {
    return request.get<ChangeFeed>('/sync/changes', { params: { since, limit } })
  },
  push(items: Array<{ entityType: string; entityId: number; op: string; payload?: unknown }>): Promise<{
    applied: number
    results: unknown[]
  }> {
    return request.post('/sync/push', { items }, { silent: true })
  },
  eventsUrl(): string {
    const token = tokenStore.get()
    return `/api/v1/events${token ? `?access_token=${encodeURIComponent(token)}` : ''}`
  }
}