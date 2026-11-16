import { request } from '../http'
import type {
  Album,
  AlbumRule,
  CommentItem,
  DuplicateGroup,
  PageResult,
  Person,
  Tag,
  TimelineItem
} from '../types'
import { toArray, toPage } from './normalize'
import { searchApi } from './search'

type RawAlbum = Album & { smart?: boolean; coverAssetId?: number }

function normalizeAlbum(raw: RawAlbum): Album {
  return {
    ...raw,
    isSmart: raw.isSmart ?? raw.smart ?? false,
    coverUrl:
      raw.coverUrl ??
      (raw.coverAssetId ? `/api/v1/assets/${raw.coverAssetId}/thumb?size=s` : undefined)
  }
}

export const albumApi = {
  async list(params: { libraryId?: number; page?: number; size?: number } = {}): Promise<PageResult<Album>> {
    const data = await request.get<RawAlbum[] | PageResult<RawAlbum>>('/albums', {
      params: { libraryId: params.libraryId },
      silent: true
    })
    const page = toPage(data)
    return { ...page, items: page.items.map(normalizeAlbum) }
  },
  async get(id: number): Promise<Album> {
    const data = await request.get<RawAlbum>(`/albums/${id}`, { silent: true })
    return normalizeAlbum(data)
  },
  async create(payload: {
    name: string
    libraryId: number
    description?: string
    parentId?: number
    isSmart?: boolean
    rule?: AlbumRule
  }): Promise<Album> {
    const data = await request.post<RawAlbum>('/albums', payload, { silent: true })
    return normalizeAlbum(data)
  },
  async update(
    id: number,
    payload: Partial<{
      name: string
      description: string
      coverAssetId: number
      parentId: number | null
      rule: AlbumRule
    }>
  ): Promise<Album> {
    const data = await request.patch<RawAlbum>(`/albums/${id}`, payload, { silent: true })
    return normalizeAlbum(data)
  },
  remove(id: number): Promise<void> {
    return request.delete<void>(`/albums/${id}`, { silent: true })
  },
  async assets(
    id: number,
    params: { page?: number; size?: number; sort?: string } = {}
  ): Promise<PageResult<TimelineItem>> {
    const data = await request.get<TimelineItem[] | PageResult<TimelineItem>>(`/albums/${id}/assets`, {
      params,
      silent: true
    })
    return toPage(data)
  },
  addAssets(id: number, assetIds: number[]): Promise<{ added: number; skipped: number }> {
    return request.post<{ added: number; skipped: number }>(`/albums/${id}/assets`, { assetIds }, { silent: true })
  },
  removeAsset(id: number, assetId: number): Promise<void> {
    return request.delete<void>(`/albums/${id}/assets/${assetId}`, { silent: true })
  }
}

export const tagApi = {
  async list(params: { libraryId?: number; parentId?: number } = {}): Promise<Tag[]> {
    const data = await request.get<Tag[] | { items?: Tag[] }>('/tags', { params, silent: true })
    return toArray(data)
  },
  create(payload: { name: string; libraryId: number; parentId?: number }): Promise<Tag> {
    return request.post<Tag>('/tags', payload, { silent: true })
  },
  remove(id: number): Promise<void> {
    return request.delete<void>(`/tags/${id}`, { silent: true })
  },
  addToAsset(assetId: number, payload: { tagIds?: number[]; names?: string[] }): Promise<Tag[]> {
    return request.post<Tag[]>(`/assets/${assetId}/tags`, payload, { silent: true })
  },
  removeFromAsset(assetId: number, tagId: number): Promise<void> {
    return request.delete<void>(`/assets/${assetId}/tags/${tagId}`, { silent: true })
  }
}

export const peopleApi = {
  async list(params: { libraryId?: number; page?: number; size?: number } = {}): Promise<PageResult<Person>> {
    const data = await request.get<Person[] | PageResult<Person>>('/people', {
      params: { libraryId: params.libraryId },
      silent: true
    })
    return toPage(data)
  },
  async get(id: number): Promise<Person> {
    const page = await this.list({ size: 500 })
    const found = page.items.find((item) => item.id === id)
    if (!found) throw new Error('人物不存在')
    return found
  },
  rename(id: number, name: string): Promise<Person> {
    return request.patch<Person>(`/people/${id}`, { name }, { silent: true })
  },
  merge(sourceId: number, targetId: number): Promise<Person> {
    return request.post<Person>('/people/merge', { sourceId, targetId }, { silent: true })
  },
  assets(id: number, params: { page?: number; size?: number } = {}): Promise<PageResult<TimelineItem>> {
    return searchApi.search({ personId: id, page: params.page ?? 1, size: params.size ?? 200, sort: 'taken_desc' })
  }
}

export const duplicateApi = {
  async list(libraryId?: number): Promise<DuplicateGroup[]> {
    const data = await request.get<DuplicateGroup[] | { items?: DuplicateGroup[] }>('/duplicates', {
      params: { libraryId },
      silent: true
    })
    return toArray(data)
  },

  /** 一键确认删除副本（软删，进入回收站）。 */
  resolve(assetIds: number[]): Promise<{ deleted: number; skipped: number; reclaimBytes: number }> {
    return request.post<{ deleted: number; skipped: number; reclaimBytes: number }>(
      '/duplicates:resolve',
      { assetIds }
    )
  }
}

export type { CommentItem }