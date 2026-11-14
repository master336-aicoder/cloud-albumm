import { onBeforeUnmount, onMounted } from 'vue'
import { syncApi } from '@/api/modules/sync'

export interface StreamEvent {
  type: string
  data: Record<string, unknown>
}

export interface StreamHandlers {
  onTask?: (data: { taskId: number; type: string; progress: number; status: string }) => void
  onAsset?: (event: StreamEvent) => void
  onLibrary?: (event: StreamEvent) => void
  onAny?: (event: StreamEvent) => void
}

export function useEventStream(handlers: StreamHandlers) {
  let source: EventSource | null = null
  let retryTimer: number | undefined
  let retryCount = 0
  let closed = false

  function connect(): void {
    if (closed) return
    try {
      source = new EventSource(syncApi.eventsUrl())
    } catch {
      scheduleReconnect()
      return
    }
    source.onopen = () => {
      retryCount = 0
    }
    source.onerror = () => {
      source?.close()
      scheduleReconnect()
    }
    const emit = (name: string, raw: string) => {
      let data: Record<string, unknown> = {}
      try {
        data = JSON.parse(raw) as Record<string, unknown>
      } catch {
        data = { value: raw }
      }
      handlers.onAny?.({ type: name, data })
      if (name === 'task') {
        handlers.onTask?.(data as unknown as { taskId: number; type: string; progress: number; status: string })
      } else if (name === 'asset') {
        handlers.onAsset?.({ type: name, data })
      } else if (name === 'library') {
        handlers.onLibrary?.({ type: name, data })
      }
    }
    source.addEventListener('task', (event) => emit('task', (event as MessageEvent).data))
    source.addEventListener('asset', (event) => emit('asset', (event as MessageEvent).data))
    source.addEventListener('library', (event) => emit('library', (event as MessageEvent).data))
    source.onmessage = (event) => emit('message', event.data)
  }

  function scheduleReconnect(): void {
    if (closed) return
    retryCount += 1
    const delay = Math.min(30_000, 1000 * 2 ** Math.min(retryCount, 5))
    retryTimer = window.setTimeout(connect, delay)
  }

  onMounted(connect)
  onBeforeUnmount(() => {
    closed = true
    source?.close()
    if (retryTimer) window.clearTimeout(retryTimer)
  })

  return {
    disconnect(): void {
      closed = true
      source?.close()
      if (retryTimer) window.clearTimeout(retryTimer)
    }
  }
}