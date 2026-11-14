import { request } from '../http'
import type { Backend, BrowseItem, ConnectionTest } from '../types'

export const storageApi = {
  list(): Promise<Backend[]> {
    return request.get<Backend[]>('/storage/backends')
  },
  create(payload: {
    name: string
    protocol: string
    rootPath: string
    readOnly?: boolean
    config?: Record<string, unknown>
  }): Promise<Backend> {
    return request.post<Backend>('/storage/backends', payload)
  },
  update(
    id: number,
    payload: Partial<{
      name: string
      protocol: string
      rootPath: string
      readOnly: boolean
      config: Record<string, unknown>
    }>
  ): Promise<Backend> {
    return request.patch<Backend>(`/storage/backends/${id}`, payload)
  },
  test(id: number): Promise<ConnectionTest> {
    return request.post<ConnectionTest>(`/storage/backends/${id}:test`)
  },
  probe(id: number): Promise<Record<string, unknown>> {
    return request.post<Record<string, unknown>>(`/storage/backends/${id}:probe`)
  },
  remove(id: number): Promise<void> {
    return request.delete<void>(`/storage/backends/${id}`)
  },
  browse(id: number, path = ''): Promise<BrowseItem[]> {
    return request.get<BrowseItem[]>(`/storage/backends/${id}/browse`, { params: { path } })
  }
}