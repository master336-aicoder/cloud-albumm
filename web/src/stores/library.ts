import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import type { Library, LibraryStats } from '@/api/types'
import { libraryApi } from '@/api/modules/library'

export const useLibraryStore = defineStore('library', () => {
  const libraries = ref<Library[]>([])
  const currentId = ref<number | null>(null)
  const stats = ref<LibraryStats | null>(null)
  const loading = ref(false)

  const current = computed(() => libraries.value.find((item) => item.id === currentId.value) ?? null)

  async function load(): Promise<void> {
    loading.value = true
    try {
      libraries.value = await libraryApi.list()
      if (!currentId.value || !libraries.value.some((item) => item.id === currentId.value)) {
        currentId.value = libraries.value[0]?.id ?? null
      }
    } finally {
      loading.value = false
    }
  }

  async function loadStats(id = currentId.value): Promise<LibraryStats | null> {
    if (!id) {
      stats.value = null
      return null
    }
    stats.value = await libraryApi.stats(id)
    return stats.value
  }

  function select(id: number): void {
    currentId.value = id
    stats.value = null
  }

  function upsert(library: Library): void {
    const index = libraries.value.findIndex((item) => item.id === library.id)
    if (index >= 0) libraries.value.splice(index, 1, library)
    else libraries.value.push(library)
    if (!currentId.value) currentId.value = library.id
  }

  function remove(id: number): void {
    libraries.value = libraries.value.filter((item) => item.id !== id)
    if (currentId.value === id) currentId.value = libraries.value[0]?.id ?? null
    if (currentId.value !== id) stats.value = null
  }

  return { libraries, currentId, current, stats, loading, load, loadStats, select, upsert, remove }
})