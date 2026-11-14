import { ElNotification } from 'element-plus'
import { onEvent, type WatchBatch, type WatchConfig } from './bridge'
import { isDesktop, native } from './bridge'
import { uploadApi } from '@/api/modules/upload'
import { storageApi } from '@/api/modules/storage'

const STORAGE_KEY = 'ca.desktop.watchers'

export interface WatcherRule extends WatchConfig {
  enabled: boolean
  lastRunAt?: number
  lastAccepted?: number
  lastSkipped?: number
}

export function loadWatchers(): WatcherRule[] {
  try {
    const raw = localStorage.getItem(STORAGE_KEY)
    if (!raw) return []
    const parsed = JSON.parse(raw) as WatcherRule[]
    return Array.isArray(parsed) ? parsed.filter((item) => item && item.path) : []
  } catch {
    return []
  }
}

export function saveWatchers(list: WatcherRule[]): void {
  localStorage.setItem(STORAGE_KEY, JSON.stringify(list))
}

export async function startWatcher(rule: WatcherRule): Promise<WatchConfig> {
  if (!isDesktop) throw new Error('监视文件夹仅在桌面端可用')
  const started = await native.watcherStart({
    id: rule.id,
    path: rule.path,
    recursive: rule.recursive,
    extensions: rule.extensions,
    exclude: rule.exclude,
    debounceMs: rule.debounceMs || 5000,
    mode: 'INGEST',
    libraryId: rule.libraryId ?? null,
    label: rule.label ?? null
  })
  return started
}

export async function stopWatcher(id: string): Promise<void> {
  if (!isDesktop) return
  await native.watcherStop(id)
}

/** 启动全部已启用规则（应用启动/登录后调用）。 */
export async function applyWatchers(): Promise<void> {
  if (!isDesktop) return
  for (const rule of loadWatchers().filter((item) => item.enabled)) {
    try {
      await startWatcher(rule)
    } catch (error) {
      console.warn('watcher start failed', rule.path, error)
    }
  }
}

let cachedBackendId: number | null = null

async function resolveBackendId(): Promise<number | null> {
  if (cachedBackendId) return cachedBackendId
  try {
    const backends = await storageApi.list()
    const writable = backends.find((item) => !item.readOnly)
    cachedBackendId = writable?.id ?? null
    return cachedBackendId
  } catch {
    return null
  }
}

function patchRule(id: string, patch: Partial<WatcherRule>): void {
  const list = loadWatchers()
  const index = list.findIndex((item) => item.id === id)
  if (index >= 0) {
    list[index] = { ...list[index], ...patch }
    saveWatchers(list)
  }
}

/** 处理平台推送的监视批次：登记路径 → 服务端索引，并回写导入报告。 */
async function ingestBatch(batch: WatchBatch): Promise<void> {
  if (!batch.libraryId) {
    ElNotification.warning({
      title: '监视文件夹未配置媒体库',
      message: '请在「桌面设置 → 监视文件夹」中为规则选择目标媒体库',
      duration: 6000
    })
    return
  }
  const backendId = await resolveBackendId()
  if (!backendId) {
    ElNotification.error({
      title: '没有可写存储后端',
      message: '请先在「存储设置」创建可写后端，再启用自动导入',
      duration: 6000
    })
    return
  }
  const paths = batch.files.map((file) => file.path)
  try {
    const result = await uploadApi.ingestLocal({
      libraryId: batch.libraryId,
      backendId,
      paths,
      mode: 'REGISTER_ONLY'
    })
    patchRule(batch.watchId, {
      lastRunAt: Date.now(),
      lastAccepted: result.accepted,
      lastSkipped: result.skipped
    })
    const rejected = ''
    ElNotification({
      title: '监视文件夹已导入',
      message: `接收 ${result.accepted} 个，跳过 ${result.skipped} 个${rejected}`,
      type: result.accepted > 0 ? 'success' : 'info',
      duration: 5000
    })
    void native.notify(
      'CloudAlbum 自动导入',
      `接收 ${result.accepted} 个，跳过 ${result.skipped} 个${rejected}`,
      true
    )
    window.dispatchEvent(new CustomEvent('ca:assets-changed'))
  } catch (error) {
    ElNotification.error({
      title: '自动导入失败',
      message: (error as Error).message,
      duration: 7000
    })
  }
}

/** 订阅 watcher 批次事件；返回取消订阅函数。 */
export async function bindWatcherEvents(): Promise<() => void> {
  if (!isDesktop) return () => undefined
  return onEvent<WatchBatch>('watcher://batch', (batch) => {
    void ingestBatch(batch)
  })
}