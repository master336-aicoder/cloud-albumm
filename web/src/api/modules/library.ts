import { request } from '../http'
import type {
  AssetDetail,
  BatchResult,
  CommentItem,
  CursorPage,
  Library,
  LibraryStats,
  MissingAsset,
  PageResult,
  TimelineItem
} from '../types'
import { toPage } from './normalize'

export const libraryApi = {
  list(): Promise<Library[]> {
    return request.get<Library[]>('/libraries')
  },
  get(id: number): Promise<Library> {
    return request.get<Library>(`/libraries/${id}`)
  },
  create(payload: {
    name: string
    description?: string
    timezone?: string
    backendIds?: number[]
    includeRules?: string[]
    excludeRules?: string[]
  }): Promise<Library> {
    return request.post<Library>('/libraries', payload)
  },
  update(
    id: number,
    payload: {
      name?: string
      description?: string
      coverAssetId?: number
      timezone?: string
      includeRules?: string[]
      excludeRules?: string[]
    }
  ): Promise<Library> {
    return request.patch<Library>(`/libraries/${id}`, payload)
  },
  remove(id: number): Promise<void> {
    return request.delete<void>(`/libraries/${id}`)
  },
  timeline(id: number, cursor?: string | null, limit = 60): Promise<CursorPage<TimelineItem>> {
    return request.get<CursorPage<TimelineItem>>(`/libraries/${id}/timeline`, {
      params: { cursor: cursor || undefined, limit }
    })
  },
  unknownTimeline(id: number, limit = 60): Promise<TimelineItem[]> {
    return request.get<TimelineItem[]>(`/libraries/${id}/timeline/unknown`, { params: { limit } })
  },
  stats(id: number): Promise<LibraryStats> {
    return request.get<LibraryStats>(`/libraries/${id}/stats`)
  },
  scan(id: number, mode = 'INCREMENTAL'): Promise<{ taskId: number; status: string }> {
    return request.post<{ taskId: number; status: string }>(`/libraries/${id}:scan`, undefined, {
      params: { mode }
    })
  },
  mount(id: number, backendId: number): Promise<Library> {
    return request.post<Library>(`/libraries/${id}/backends`, { backendId })
  },
  unmount(id: number, backendId: number): Promise<void> {
    return request.delete<void>(`/libraries/${id}/backends/${backendId}`)
  },
  /** 整体设置挂载集合（保存语义）：服务端按差量挂载/卸载。 */
  setMounts(id: number, backendIds: number[]): Promise<Library> {
    return request.put<Library>(`/libraries/${id}/backends`, { backendIds })
  },
  maintain(id: number, mode: 'RESCAN' | 'REINDEX' | 'REBUILD_THUMBS' | 'VERIFY_HASH'): Promise<{ taskId: number }> {
    return request.post<{ taskId: number }>(`/libraries/${id}:maintain`, { kind: mode })
  }
}

export interface AssetListQuery {
  libraryId?: number
  path?: string
  albumId?: number
  tagId?: number
  personId?: number
  sort?: string
  page?: number
  size?: number
}

export const assetApi = {
  list(params: AssetListQuery = {}): Promise<PageResult<TimelineItem>> {
    return request.get<PageResult<TimelineItem>>('/assets', { params, silent: true })
  },
  detail(id: number): Promise<AssetDetail> {
    return request.get<AssetDetail>(`/assets/${id}`)
  },
  update(id: number, payload: { description?: string; takenAt?: string }): Promise<AssetDetail> {
    return request.patch<AssetDetail>(`/assets/${id}`, payload)
  },
  remove(id: number): Promise<void> {
    return request.delete<void>(`/assets/${id}`)
  },
  batch(payload: {
    action: string
    assetIds: number[]
    albumId?: number
    tagId?: number
    tagIds?: number[]
  }): Promise<BatchResult> {
    return request.post<BatchResult>('/assets:batch', payload, { silent: true })
  },
  trash(params: { libraryId?: number; page?: number; size?: number } = {}): Promise<PageResult<TimelineItem>> {
    return request.get<PageResult<TimelineItem>>('/trash', { params, silent: true })
  },
  restore(assetIds: number[]): Promise<{ restored: number }> {
    return request.post<{ restored: number }>('/trash:restore', { assetIds }, { silent: true })
  },
  purge(assetIds: number[]): Promise<{ purged: number }> {
    return request.delete<{ purged: number }>('/trash:purge', { data: { assetIds }, silent: true })
  },
  missing(params: { libraryId?: number; page?: number; size?: number } = {}): Promise<PageResult<MissingAsset>> {
    return request.get<PageResult<MissingAsset>>('/assets/missing', { params, silent: true })
  },
  cleanup(payload: {
    libraryId: number
    assetIds: number[]
    action: 'IGNORE' | 'REMOVE_INDEX'
  }): Promise<BatchResult> {
    return request.post<BatchResult>('/assets:cleanup', payload, { silent: true })
  },
  favorite(id: number, favorite: boolean): Promise<{ favorite: boolean }> {
    return favorite
      ? request.put<{ favorite: boolean }>(`/assets/${id}/favorite`)
      : request.delete<{ favorite: boolean }>(`/assets/${id}/favorite`)
  },
  tags(id: number): Promise<{ tags: Array<{ id: number; name: string }> }> {
    return request.get<{ tags: Array<{ id: number; name: string }> }>(`/assets/${id}/tags`, { silent: true })
  },
  addTags(id: number, payload: { tagIds?: number[]; names?: string[] }): Promise<void> {
    return request.post<void>(`/assets/${id}/tags`, payload, { silent: true })
  },
  removeTag(id: number, tagId: number): Promise<void> {
    return request.delete<void>(`/assets/${id}/tags/${tagId}`, { silent: true })
  }
}

export const commentApi = {
  async list(assetId: number, params: { page?: number; size?: number } = {}): Promise<PageResult<CommentItem>> {
    const data = await request.get<CommentItem[] | PageResult<CommentItem>>(`/assets/${assetId}/comments`, {
      params,
      silent: true
    })
    return toPage(data)
  },
  create(assetId: number, content: string): Promise<CommentItem> {
    return request.post<CommentItem>(`/assets/${assetId}/comments`, { content }, { silent: true })
  },
  remove(id: number): Promise<void> {
    return request.delete<void>(`/comments/${id}`, { silent: true })
  }
}

export const reactionApi = {
  like(assetId: number, liked: boolean): Promise<import('../types').ReactionState> {
    return liked
      ? request.put<import('../types').ReactionState>(`/assets/${assetId}/reactions/LIKE`, undefined, { silent: true })
      : request.delete<import('../types').ReactionState>(`/assets/${assetId}/reactions/LIKE`, { silent: true })
  }
}