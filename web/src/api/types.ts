export interface ApiEnvelope<T> {
  code: number | string
  message: string
  data: T
  traceId?: string
}

export interface PageResult<T> {
  items: T[]
  total: number
  page: number
  size: number
  hasMore: boolean
}

export interface CursorPage<T> {
  items: T[]
  nextCursor: string | null
  hasMore: boolean
}

export type Role = 'OWNER' | 'ADMIN' | 'EDITOR' | 'VIEWER' | 'GUEST' | string

export interface User {
  id: number
  username: string
  displayName: string
  email?: string
  role: Role
  permissions: string[]
  timezone?: string
  status?: string
  createdAt?: string
}

export interface LoginResponse {
  accessToken: string
  expiresIn: number
  user: User
}

export interface SessionInfo {
  id: string
  ip: string
  userAgent: string
  createdAt: string
  lastSeenAt: string
  current: boolean
}

export interface GroupInfo {
  id: number
  name: string
  description?: string
  memberCount?: number
  createdAt?: string
}

export interface GroupMember {
  userId: number
  username: string
  displayName: string
  role: string
}

export interface AclGrant {
  id: number
  subjectType: 'USER' | 'GROUP'
  subjectId: number
  subjectName?: string
  resourceType: 'LIBRARY' | 'ALBUM' | 'ASSET'
  resourceId: number
  resourceName?: string
  permission: string
}

export interface QuotaInfo {
  quotaAssets: number | null
  usedAssets: number
  quotaBytes: number | null
  usedBytes: number
}

export interface MountedBackend {
  backendId: number
  name: string
  protocol: string
  rootPath: string
  includeSubdir: boolean
  enabled: boolean
}

export interface Library {
  id: number
  name: string
  ownerId: number
  description?: string
  assetCount: number
  totalBytes: number
  scanState: string
  lastScanAt?: string
  coverUrl?: string
  timezone: string
  dedupMode?: string
  backends?: MountedBackend[]
}

export interface TimelineItem {
  id: number
  takenAt?: string
  w?: number
  h?: number
  type: 'image' | 'video' | 'live' | string
  th: string
  ph?: string
  fav?: boolean
  videoMs?: number
}

export interface CameraInfo {
  make?: string
  model?: string
  lens?: string
  focalLengthMm?: number
  apertureF?: number
  exposureTime?: string
  iso?: number
}

export interface GpsInfo {
  lat?: number
  lon?: number
  city?: string
  country?: string
}

export interface AssetDetail {
  id: number
  libraryId: number
  fileName: string
  mime: string
  sizeBytes: number
  takenAt?: string
  timeInferred: boolean
  width?: number
  height?: number
  orientation?: number
  camera?: CameraInfo
  gps?: GpsInfo
  description?: string
  variants?: Array<{ size: string; width?: number; height?: number; bytes?: number }>
  tags?: string[]
  albums?: string[]
  myState?: { favorite: boolean; rating?: number }
  counts?: { comments: number; likes: number }
  links?: { thumbS?: string; thumbM?: string; content?: string; download?: string }
  version: number
}

export interface Backend {
  id: number
  name: string
  protocol: string
  rootPath: string
  readOnly: boolean
  status: string
  lastCheckedAt?: string
  lastError?: string
  capabilities?: Record<string, unknown>
  config?: Record<string, unknown>
}

export interface ConnectionTest {
  ok: boolean
  latencyMs: number
  code: string
  message: string
}

export interface BrowseItem {
  path: string
  name: string
  directory: boolean
  size: number
  lastModified?: string
}

export interface TaskItem {
  id: number
  type: string
  status: string
  progress: number
  totalUnits: number
  doneUnits: number
  attempt: number
  lastError?: string
  libraryId?: number
  backendId?: number
  createdAt?: string
  startedAt?: string
  finishedAt?: string
}

export interface LibraryStats {
  assetCount: number
  totalBytes: number
  imageCount: number
  videoCount: number
  scanState: string
  lastScanAt?: string
}

export interface AlbumRule {
  camera?: string
  city?: string
  country?: string
  tagId?: number
  personId?: number
  from?: string
  to?: string
  rating?: number
  format?: string
  hasGps?: boolean
}

export interface Album {
  id: number
  name: string
  libraryId: number
  description?: string
  parentId?: number | null
  isSmart?: boolean
  rule?: AlbumRule
  assetCount: number
  coverAssetId?: number
  coverUrl?: string
  createdAt?: string
}

export interface Tag {
  id: number
  name: string
  libraryId: number
  parentId?: number | null
  count: number
  children?: Tag[]
}

export interface Person {
  id: number
  name: string
  libraryId: number
  coverUrl?: string
  assetCount: number
  faceCount?: number
  hidden?: boolean
  excluded?: boolean
  needsReview?: number
}

export interface CommentItem {
  id: number
  assetId: number
  userId: number
  userName: string
  content: string
  createdAt: string
  mine?: boolean
}

export interface ReactionState {
  kind: string
  count: number
  liked: boolean
}

export interface DuplicateGroup {
  reason: 'IDENTICAL' | 'SIMILAR' | string
  keeper: { id: number; path?: string; sizeBytes?: number }
  copies: Array<{ id: number; path?: string; sizeBytes?: number }>
  reclaimBytes?: number
  distance?: number
}

export interface Share {
  id: number
  token: string
  url: string
  scope: 'ALBUM' | 'ASSETS' | 'COLLECT' | string
  targetId?: number
  title?: string
  status: string
  expiresAt?: string
  createdAt?: string
  viewCount: number
  lastAccessAt?: string
  allowDownload: boolean
  allowOriginal: boolean
  hideGps?: boolean
  watermark?: boolean
  maxViews?: number
  passwordProtected?: boolean
}

export interface ShareAccess {
  id: number
  action: string
  ip: string
  userAgent: string
  occurredAt: string
}

export interface ShareMeta {
  title: string
  scope: string
  itemCount: number
  requiresPassword: boolean
  allowDownload: boolean
  allowOriginal: boolean
  watermark: boolean
  ownerName: string
  expiresAt?: string
}

export interface UploadCreated {
  uploadId?: string
  chunkSize?: number
  chunks?: number
  expiresAt?: string
  instant?: boolean
  assetId?: number
}

export interface UploadResume {
  uploadId: string
  received: number[]
  missing: number[]
  chunkSize: number
  expiresAt: string
}

export interface IngestResult {
  accepted: number
  skipped: number
  taskId: number
}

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

export interface TreePage {
  items: TreeNode[]
  nextCursor?: string | null
}

export interface ChangeItem {
  seq: number
  entityType: string
  entityId: number
  op: string
  occurredAt?: string
}

export interface ChangeFeed {
  items: ChangeItem[]
  nextSince: number
  hasMore: boolean
  resyncRequired?: boolean
}

export interface ConfigItem {
  key: string
  value: string
  updatedAt?: string
}

export interface AuditLog {
  id: number
  actorId: number
  actionType: string
  targetType: string
  targetId: number
  detailJson?: string
  ip?: string
  occurredAt: string
}

export interface SystemInfo {
  name: string
  version: string
  runtime: string
  [key: string]: string
}

export type ComponentStatus = 'NORMAL' | 'DEGRADED' | 'MISSING' | 'UNKNOWN'

export interface SystemComponentItem {
  id: string
  group: 'component' | 'toolchain'
  groupLabel: string
  name: string
  status: ComponentStatus
  summary: string
  detail?: Record<string, number | boolean | string>
  hint?: string
  durationMs?: number
}

export interface SystemComponents {
  components: SystemComponentItem[]
  toolchain: SystemComponentItem[]
  checkedAt: string
  snapshotNote: string
}

export interface BatchResult {
  succeeded: number
  failed: Array<{ assetId: number; code: string }>
}

export interface MissingAsset extends TimelineItem {
  missingSince?: string
  missCount?: number
  lastKnownPath?: string
  deletedAt?: string
}

export interface SearchParams {
  q?: string
  libraryId?: number
  libraryIds?: string
  from?: string
  to?: string
  camera?: string
  lens?: string
  city?: string
  country?: string
  tagId?: number[]
  personId?: number
  type?: string
  fav?: boolean
  sort?: string
  page?: number
  size?: number
}

export interface SearchSuggest {
  cameras: string[]
  cities: string[]
  tags: string[]
  people: string[]
}

export interface ShareCreatePayload {
  scope: string
  title?: string
  targetId?: number
  assetIds?: number[]
  password?: string
  ttlDays?: number
  maxViews?: number
  allowDownload?: boolean
  allowOriginal?: boolean
  hideGps?: boolean
  watermark?: boolean
}