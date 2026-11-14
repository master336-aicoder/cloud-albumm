import { computed, ref } from 'vue'
import { ApiError } from '@/api/http'
import { uploadApi, type UploadCreatePayload } from '@/api/modules/upload'
import { sha256File } from '@/utils/sha256'

export type UploadState = 'queued' | 'hashing' | 'uploading' | 'paused' | 'finishing' | 'completed' | 'failed' | 'cancelled'

export interface UploadOptions {
  libraryId: number
  backendId: number
  targetPath: string
  conflictPolicy: NonNullable<UploadCreatePayload['conflictPolicy']>
}

export interface UploadTask {
  id: string
  file: File
  name: string
  size: number
  state: UploadState
  progress: number
  error?: string
  sha256?: string
  uploadId?: string
  chunkSize?: number
  chunks?: number
  assetId?: number
  taskId?: number
  paused: boolean
  cancelled: boolean
  options: UploadOptions
}

const MAX_FILES = 2
const MAX_CHUNKS = 3
const MAX_BYTES = 20 * 1024 * 1024 * 1024
const RESUME_PREFIX = 'ca.upload.'

function sleep(ms: number): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve, ms))
}

export function useUploader(onCompleted?: () => void) {
  const tasks = ref<UploadTask[]>([])
  const active = new Set<string>()

  const pending = computed(() => tasks.value.filter((task) => task.state === 'queued'))
  const uploading = computed(() =>
    tasks.value.filter((task) => ['hashing', 'uploading', 'finishing'].includes(task.state)).length
  )
  const paused = computed(() => tasks.value.filter((task) => task.state === 'paused').length)

  function enqueue(files: File[], options: UploadOptions): void {
    for (const file of files) {
      const task: UploadTask = {
        id: crypto.randomUUID(),
        file,
        name: file.name,
        size: file.size,
        state: file.size > MAX_BYTES ? 'failed' : 'queued',
        progress: 0,
        error: file.size > MAX_BYTES ? '单文件超过 20 GB' : undefined,
        paused: false,
        cancelled: false,
        options: { ...options }
      }
      tasks.value.push(task)
    }
    void pump()
  }

  async function pump(): Promise<void> {
    const queued = tasks.value.filter((task) => task.state === 'queued' && !active.has(task.id))
    while (active.size < MAX_FILES && queued.length) {
      const task = queued.shift()
      if (!task) break
      void run(task)
    }
  }

  async function waitIfPaused(task: UploadTask): Promise<void> {
    while (task.paused && !task.cancelled) {
      task.state = 'paused'
      await sleep(200)
    }
    if (task.cancelled) throw new Error('__cancelled__')
    task.state = 'uploading'
  }

  async function run(task: UploadTask): Promise<void> {
    if (active.has(task.id)) return
    active.add(task.id)
    try {
      if (!task.sha256) {
        task.state = 'hashing'
        task.sha256 = await sha256File(task.file, (percent) => {
          task.progress = Math.round(percent * 0.12)
        })
        if (task.cancelled) throw new Error('__cancelled__')
        await waitIfPaused(task)
        localStorage.setItem(RESUME_PREFIX + task.sha256, task.options.libraryId + '|' + task.name)
      }

      let chunkSize = 0
      let chunks = 0
      let uploadId = task.uploadId
      let alreadyReceived = new Set<number>()

      if (uploadId) {
        try {
          const resume = await uploadApi.resume(uploadId)
          chunkSize = resume.chunkSize
          chunks = Math.ceil(task.file.size / chunkSize)
          alreadyReceived = new Set(resume.received)
          task.chunkSize = chunkSize
          task.chunks = chunks
        } catch {
          uploadId = undefined
          task.uploadId = undefined
        }
      }

      if (!uploadId) {
        const created = await uploadApi.create({
          libraryId: task.options.libraryId,
          backendId: task.options.backendId,
          fileName: task.file.name,
          sizeBytes: task.file.size,
          sha256: task.sha256,
          mime: task.file.type || undefined,
          targetPath: task.options.targetPath || undefined,
          conflictPolicy: task.options.conflictPolicy
        })
        if (created.instant && created.assetId) {
          task.assetId = created.assetId
          task.progress = 100
          task.state = 'completed'
          if (task.sha256) localStorage.removeItem(RESUME_PREFIX + task.sha256)
          onCompleted?.()
          return
        }
        uploadId = created.uploadId
        if (!uploadId) throw new Error('上传会话创建失败')
        task.uploadId = uploadId
        task.chunkSize = created.chunkSize
        task.chunks = created.chunks
        chunkSize = created.chunkSize ?? 8 * 1024 * 1024
        chunks = created.chunks ?? Math.ceil(task.file.size / chunkSize)
        if (task.sha256) localStorage.setItem(RESUME_PREFIX + task.sha256, uploadId)
      }

      let doneChunks = alreadyReceived.size
      let next = 0
      const total = Math.max(chunks, 1)
      const worker = async (): Promise<void> => {
        while (next < total) {
          await waitIfPaused(task)
          const index = next++
          if (alreadyReceived.has(index)) continue
          const blob = task.file.slice(index * chunkSize, Math.min((index + 1) * chunkSize, task.file.size))
          await uploadApi.putChunk(uploadId!, index, blob)
          doneChunks += 1
          task.progress = Math.min(97, Math.round(12 + (doneChunks / total) * 85))
        }
      }
      await Promise.all(Array.from({ length: Math.min(MAX_CHUNKS, total) }, worker))
      if (task.cancelled) throw new Error('__cancelled__')
      await waitIfPaused(task)

      task.state = 'finishing'
      const completed = await uploadApi.complete(uploadId, task.sha256!)
      task.assetId = completed.assetId
      task.taskId = completed.taskId
      task.progress = 100
      task.state = 'completed'
      if (task.sha256) localStorage.removeItem(RESUME_PREFIX + task.sha256)
      onCompleted?.()
    } catch (error) {
      if (task.cancelled || (error instanceof Error && error.message === '__cancelled__')) {
        task.state = 'cancelled'
      } else {
        task.state = 'failed'
        task.error = error instanceof ApiError ? `${error.message}（${error.code}）` : (error as Error).message
      }
    } finally {
      active.delete(task.id)
      void pump()
    }
  }

  function pause(id: string): void {
    const task = tasks.value.find((item) => item.id === id)
    if (!task) return
    task.paused = true
    task.state = 'paused'
  }

  function resume(id: string): void {
    const task = tasks.value.find((item) => item.id === id)
    if (!task) return
    task.paused = false
    task.cancelled = false
    task.error = undefined
    if (task.state === 'paused' && task.uploadId) {
      task.state = 'uploading'
      return
    }
    task.state = 'queued'
    void pump()
  }

  async function cancel(id: string): Promise<void> {
    const task = tasks.value.find((item) => item.id === id)
    if (!task) return
    task.cancelled = true
    task.paused = false
    task.state = 'cancelled'
    if (task.uploadId) {
      try {
        await uploadApi.cancel(task.uploadId)
      } catch {
        // 会话可能已过期，忽略
      }
    }
  }

  function retry(id: string): void {
    const task = tasks.value.find((item) => item.id === id)
    if (!task) return
    task.error = undefined
    task.cancelled = false
    task.paused = false
    task.state = 'queued'
    task.progress = 0
    void pump()
  }

  function remove(id: string): void {
    const task = tasks.value.find((item) => item.id === id)
    if (task && ['uploading', 'hashing', 'finishing', 'queued'].includes(task.state)) return
    tasks.value = tasks.value.filter((item) => item.id !== id)
  }

  function clearCompleted(): void {
    tasks.value = tasks.value.filter((task) => !['completed', 'cancelled', 'failed'].includes(task.state))
  }

  return { tasks, pending, uploading, paused, enqueue, pause, resume, cancel, retry, remove, clearCompleted }
}