import { request } from '../http'
import type { TreeNode, TreePage } from '../types'

export type TreeSource = 'dir' | 'album' | 'tag' | 'person' | 'storage' | 'library'

export const treeApi = {
  children(
    source: TreeSource,
    parent?: string,
    params: { limit?: number; cursor?: string; includeStat?: boolean } = {}
  ): Promise<TreePage> {
    return request.get<TreePage>(`/tree/${source}`, {
      params: { parent: parent || undefined, ...params },
      silent: true
    })
  },
  path(id: string): Promise<TreeNode[]> {
    return request.get<TreeNode[]>('/tree/path', { params: { id }, silent: true })
  },
  search(source: TreeSource, q: string, limit = 50): Promise<{ matches: Array<{ node: TreeNode; path: TreeNode[] }> }> {
    return request.get<{ matches: Array<{ node: TreeNode; path: TreeNode[] }> }>('/tree/search', {
      params: { source, q, limit },
      silent: true
    })
  },
  move(payload: { sourceId: string; targetId?: string; newName?: string }): Promise<{ ok: boolean; node: TreeNode }> {
    return request.post<{ ok: boolean; node: TreeNode }>('/tree/move', payload, { silent: true })
  },
  mkdir(parentId: string, name: string): Promise<TreeNode> {
    return request.post<TreeNode>('/tree/mkdir', { parentId, name }, { silent: true })
  },
  remove(id: string): Promise<void> {
    return request.post<void>('/tree/delete', { id }, { silent: true })
  },
  copy(payload: { sourceId: string; targetId: string; newName?: string }): Promise<TreeNode> {
    return request.post<TreeNode>('/tree/copy', payload, { silent: true })
  }
}