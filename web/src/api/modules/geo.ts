import { request } from '../http'

export interface ClusterCell {
  cell: string
  lat: number
  lon: number
  count: number
  coverAssetId: number
  city?: string | null
}

export interface MapAsset {
  id: number
  lat: number
  lon: number
  thumb: string
}

export interface MapPack {
  name: string
  version: string
  installed: boolean
  attribution?: string
  path?: string
  sizeBytes?: number
  minZoom?: number
  maxZoom?: number
  bbox?: number[]
  sha256?: string
  tileType?: number
}

export interface InstallTask {
  taskId: number
  status: string
}

export const geoApi = {
  clusters(params: { libraryId: number; zoom: number; bbox: string; limit?: number }): Promise<ClusterCell[]> {
    return request.get<ClusterCell[]>('/map/clusters', { params, silent: true })
  },

  assets(params: { libraryId: number; cell: string; limit?: number }): Promise<{ items: MapAsset[]; total: number }> {
    return request.get<{ items: MapAsset[]; total: number }>('/map/assets', { params, silent: true })
  },

  packs(): Promise<MapPack[]> {
    return request.get<MapPack[]>('/map/packs', { silent: true })
  },

  install(name: string, url: string, sha256?: string): Promise<InstallTask> {
    return request.post<InstallTask>('/map/packs:install', { name, url, sha256 })
  },

  upload(name: string, file: File): Promise<MapPack> {
    const form = new FormData()
    form.append('name', name)
    form.append('file', file)
    return request.post<MapPack>('/map/packs/upload', form, { headers: { 'Content-Type': 'multipart/form-data' } })
  },

  remove(name: string): Promise<void> {
    return request.delete<void>(`/map/packs/${encodeURIComponent(name)}`)
  },

  /** 手动触发照片地点索引（EXIF GPS 重解析任务）。 */
  geoIndex(libraryId: number): Promise<InstallTask> {
    return request.post<InstallTask>('/ai:geo-index', { libraryId })
  }
}