import { request } from '../http'

export interface FaceItem {
  id: number
  assetId: number
  x: number
  y: number
  w: number
  h: number
  score: number
  personId?: number | null
  personName?: string | null
  modelVersion: string
  needsReview: boolean
}

export interface ModelInfo {
  kind: string
  version: string
  available: boolean
  path: string
  bytes: number
  license?: string
}

export interface FaceTask {
  taskId: number
  status: string
}

export const faceApi = {
  index(libraryId: number, assetIds?: number[]): Promise<FaceTask> {
    return request.post<FaceTask>('/ai:face-index', { libraryId, assetIds }, { silent: true })
  },

  cluster(libraryId: number, threshold?: number, full?: boolean): Promise<FaceTask> {
    return request.post<FaceTask>('/ai:face-cluster', { libraryId, threshold, full }, { silent: true })
  },

  models(): Promise<ModelInfo[]> {
    return request.get<ModelInfo[]>('/ai/models', { silent: true })
  },

  assetFaces(assetId: number): Promise<FaceItem[]> {
    return request.get<FaceItem[]>(`/assets/${assetId}/faces`, { silent: true })
  },

  split(personId: number, faceIds: number[]): Promise<unknown> {
    return request.post(`/people/${personId}:split`, { faceIds }, { silent: true })
  },

  reset(personId: number): Promise<void> {
    return request.post<void>(`/people/${personId}:reset`, undefined, { silent: true })
  }
}