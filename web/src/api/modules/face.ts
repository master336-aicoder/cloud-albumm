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

export type ModelReason =
  | 'OK'
  | 'DISABLED'
  | 'DIR_MISSING'
  | 'FILE_MISSING'
  | 'FILE_TOO_SMALL'
  | 'UNREADABLE'
  | 'ENGINE_FAILED'

export interface ModelStatus {
  kind: string
  version: string
  available: boolean
  reason: ModelReason
  fileName: string
  dirAlias: string
  bytes: number
  license?: string
  engineState?: string
  failureCategory?: string
  lastAttemptAt?: string
  lastSucceededAt?: string
  lastReloadResult?: string
  lastReloadCategory?: string
  lastReloadElapsedMs?: number
}

export interface FaceTask {
  taskId: number
  status: string
  existing?: boolean | null
}

export interface FaceInstallAccepted {
  taskId: number
  status: string
  existing: boolean
}

export interface FaceInstallFileResult {
  fileName: string
  result: string
  bytes: number
}

export interface FaceInstallTaskView {
  taskId: number
  status: string
  stage: string
  progress?: number | null
  doneBytes?: number | null
  totalBytes?: number | null
  files: FaceInstallFileResult[]
  reloadResult?: string | null
  failureCategory?: string | null
  cancelled: boolean
}

export interface FaceReloadAccepted {
  status: string
  startedAt: string
}

export interface FaceVerifyFile {
  fileName: string
  present: boolean
  bytes: number
  result: string
}

export interface FaceVerifyResult {
  verdict: string
  files: FaceVerifyFile[]
}

export const faceApi = {
  index(libraryId: number, assetIds?: number[]): Promise<FaceTask> {
    return request.post<FaceTask>('/ai:face-index', { libraryId, assetIds }, { silent: true })
  },

  cluster(libraryId: number, threshold?: number, full?: boolean, force?: boolean): Promise<FaceTask> {
    return request.post<FaceTask>('/ai:face-cluster', { libraryId, threshold, full, force }, { silent: true })
  },

  models(options: { signal?: AbortSignal } = {}): Promise<ModelStatus[]> {
    return request.get<ModelStatus[]>('/ai/models', { silent: true, signal: options.signal })
  },

  install(reinstall = false): Promise<FaceInstallAccepted> {
    return request.post<FaceInstallAccepted>('/ai/models:install', { reinstall }, { silent: true })
  },

  installStatus(taskId: number): Promise<FaceInstallTaskView> {
    return request.get<FaceInstallTaskView>(`/ai/models/install/${taskId}`, { silent: true })
  },

  cancelInstall(taskId: number): Promise<void> {
    return request.post<void>(`/ai/models/install/${taskId}:cancel`, undefined, { silent: true })
  },

  reloadEngine(): Promise<FaceReloadAccepted> {
    return request.post<FaceReloadAccepted>('/ai/models:reload', undefined, { silent: true, timeout: 60000 })
  },

  verifyLocal(): Promise<FaceVerifyResult> {
    return request.post<FaceVerifyResult>('/ai/models:verify', undefined, { silent: true, timeout: 15000 })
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