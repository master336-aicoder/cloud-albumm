import { request } from '../http'
import type { PageResult, TaskItem } from '../types'

export const taskApi = {
  list(
    params: { status?: string; type?: string; page?: number; size?: number } = {}
  ): Promise<PageResult<TaskItem>> {
    return request.get<PageResult<TaskItem>>('/tasks', { params })
  },
  get(id: number): Promise<TaskItem> {
    return request.get<TaskItem>(`/tasks/${id}`)
  },
  cancel(id: number): Promise<TaskItem> {
    return request.post<TaskItem>(`/tasks/${id}:cancel`)
  },
  retry(id: number): Promise<TaskItem> {
    return request.post<TaskItem>(`/tasks/${id}:retry`)
  },
  logs(id: number, tail = 200): Promise<string[]> {
    return request.get<string[]>(`/tasks/${id}/logs`, { params: { tail } })
  }
}