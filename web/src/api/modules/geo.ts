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
  }
}