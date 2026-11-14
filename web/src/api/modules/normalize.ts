import type { PageResult } from '../types'

/** 后端部分列表接口直接返回数组，部分返回 PageResult；前端统一归一。 */
export function toPage<T>(
  input: PageResult<T> | T[] | { items?: T[]; total?: number; page?: number; size?: number; hasMore?: boolean } | null | undefined
): PageResult<T> {
  if (Array.isArray(input)) {
    return { items: input, total: input.length, page: 1, size: input.length, hasMore: false }
  }
  if (input && Array.isArray(input.items)) {
    return {
      items: input.items,
      total: input.total ?? input.items.length,
      page: input.page ?? 1,
      size: input.size ?? input.items.length,
      hasMore: input.hasMore ?? false
    }
  }
  return { items: [], total: 0, page: 1, size: 0, hasMore: false }
}

export function toArray<T>(input: T[] | { items?: T[] } | null | undefined): T[] {
  if (Array.isArray(input)) return input
  if (input && Array.isArray(input.items)) return input.items
  return []
}