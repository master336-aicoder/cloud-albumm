import { request } from '../http'
import type { AuditLog, ConfigItem, PageResult, SystemComponents, SystemInfo, TaskItem } from '../types'

export const systemApi = {
  summary(): Promise<Record<string, number | string>> {
    return request.get<Record<string, number | string>>('/system/metrics/summary')
  },
  info(): Promise<SystemInfo> {
    return request.get<SystemInfo>('/system/info')
  },
  components(): Promise<SystemComponents> {
    return request.get<SystemComponents>('/system/components', { silent: true })
  },
  configs(): Promise<ConfigItem[]> {
    return request.get<ConfigItem[]>('/configs')
  },
  updateConfigs(values: Record<string, string>): Promise<ConfigItem[]> {
    return request.put<ConfigItem[]>('/configs', values)
  },
  auditLogs(
    params: {
      actorId?: number
      action?: string
      targetType?: string
      from?: string
      to?: string
      page?: number
      size?: number
    } = {}
  ): Promise<PageResult<AuditLog>> {
    return request.get<PageResult<AuditLog>>('/audit-logs', { params })
  },
  exportBackup(payload: { includeThumbs?: boolean } = {}): Promise<{ taskId: number; status: string }> {
    return request.post<{ taskId: number; status: string }>('/backup:export', payload, { silent: true })
  },
  restoreBackup(file: File, onProgress?: (percent: number) => void): Promise<{ taskId: number; status: string }> {
    const form = new FormData()
    form.append('file', file)
    return request.post<{ taskId: number; status: string }>('/backup:restore', form, {
      headers: { 'Content-Type': 'multipart/form-data' },
      timeout: 0,
      silent: true,
      onUploadProgress: (event) => {
        if (onProgress && event.total) onProgress(Math.round((event.loaded / event.total) * 100))
      }
    })
  },
  backupDownloadUrl(taskId: number): string {
    return `/api/v1/backup/${taskId}/download`
  }
}