import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import type { TaskItem } from '@/api/types'
import { taskApi } from '@/api/modules/task'

export const useTaskStore = defineStore('task', () => {
  const tasks = ref<TaskItem[]>([])
  const total = ref(0)
  const page = ref(1)
  const size = ref(20)
  const status = ref('')
  const type = ref('')
  const loading = ref(false)
  const logs = ref<string[]>([])
  let timer: number | undefined

  const running = computed(
    () => tasks.value.filter((task) => task.status === 'RUNNING' || task.status === 'QUEUED').length
  )

  async function load(override: { status?: string; type?: string; page?: number; size?: number } = {}): Promise<void> {
    loading.value = true
    try {
      const result = await taskApi.list({
        status: status.value || undefined,
        type: type.value || undefined,
        page: override.page ?? page.value,
        size: override.size ?? size.value
      })
      tasks.value = result.items
      total.value = result.total
      page.value = result.page
      size.value = result.size
    } finally {
      loading.value = false
    }
  }

  function startPolling(interval = 5000): void {
    stopPolling()
    void load()
    timer = window.setInterval(() => {
      if (!document.hidden) void load()
    }, interval)
  }

  function stopPolling(): void {
    if (timer) {
      window.clearInterval(timer)
      timer = undefined
    }
  }

  async function cancel(id: number): Promise<void> {
    await taskApi.cancel(id)
    await load()
  }

  async function retry(id: number): Promise<void> {
    await taskApi.retry(id)
    await load()
  }

  async function loadLogs(id: number, tail = 300): Promise<void> {
    logs.value = await taskApi.logs(id, tail)
  }

  function setFilters(nextStatus: string, nextType: string): void {
    status.value = nextStatus
    type.value = nextType
    page.value = 1
    void load({ page: 1 })
  }

  return {
    tasks,
    total,
    page,
    size,
    status,
    type,
    loading,
    logs,
    running,
    load,
    startPolling,
    stopPolling,
    cancel,
    retry,
    loadLogs,
    setFilters
  }
})