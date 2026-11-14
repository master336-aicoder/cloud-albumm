import { http, request } from '../http'
import type { IngestResult, UploadCreated, UploadResume } from '../types'

export interface UploadCreatePayload {
  libraryId: number
  backendId: number
  fileName: string
  sizeBytes: number
  sha256: string
  mime?: string
  targetPath?: string
  conflictPolicy?: 'SKIP' | 'OVERWRITE' | 'RENAME' | 'KEEP_BOTH'
}

export const uploadApi = {
  create(payload: UploadCreatePayload): Promise<UploadCreated> {
    return request.post<UploadCreated>('/uploads', payload, { silent: true })
  },
  putChunk(
    uploadId: string,
    index: number,
    blob: Blob,
    onProgress?: (loaded: number, total: number) => void
  ): Promise<void> {
    return http.put<unknown, void>(`/uploads/${encodeURIComponent(uploadId)}/chunks/${index}`, blob, {
      headers: { 'Content-Type': 'application/octet-stream' },
      timeout: 0,
      onUploadProgress: (event) => {
        if (onProgress && event.total) onProgress(event.loaded, event.total)
      }
    })
  },
  resume(uploadId: string): Promise<UploadResume> {
    return request.get<UploadResume>(`/uploads/${encodeURIComponent(uploadId)}:resume`, { silent: true })
  },
  status(uploadId: string): Promise<{
    uploadId: string
    fileName: string
    sizeBytes: number
    received: number
    progress: number
    status: string
    expiresAt: string
  }> {
    return request.get(`/uploads/${encodeURIComponent(uploadId)}`, { silent: true })
  },
  complete(uploadId: string, sha256: string): Promise<{ assetId: number; taskId: number }> {
    return request.post<{ assetId: number; taskId: number }>(
      `/uploads/${encodeURIComponent(uploadId)}:complete`,
      { sha256 },
      { headers: { 'Idempotency-Key': `complete-${uploadId}` }, silent: true }
    )
  },
  cancel(uploadId: string): Promise<void> {
    return request.delete<void>(`/uploads/${encodeURIComponent(uploadId)}`, { silent: true })
  },
  ingestLocal(payload: {
    libraryId: number
    backendId: number
    paths: string[]
    mode?: 'REGISTER_ONLY'
  }): Promise<IngestResult> {
    return request.post<IngestResult>('/ingest/local', payload, { silent: true })
  }
}