export interface TreeNodeCapabilities {
  drag: boolean
  drop: boolean
  rename: boolean
  delete: boolean
}

export interface TreeNode {
  id: string
  parentId: string | null
  type: 'dir' | 'album' | 'tag' | 'person' | 'storage' | 'library' | 'root'
  label: string
  hasChildren: boolean
  count?: number | null
  badges?: Array<'offline' | 'readonly' | 'missing'>
  capabilities: TreeNodeCapabilities
  children?: TreeNode[]
  loaded?: boolean
}

export type TreeSource = 'dir' | 'album' | 'tag' | 'person' | 'storage' | 'library'