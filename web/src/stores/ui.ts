import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import type { TimelineItem } from '@/api/types'

function readBoolean(key: string, fallback = false): boolean {
  const raw = localStorage.getItem(key)
  return raw === null ? fallback : raw === '1'
}

export const useUiStore = defineStore('ui', () => {
  const sidebarCollapsed = ref(readBoolean('ca.sidebar.collapsed'))
  const taskDrawer = ref(false)
  const uploadDrawer = ref(false)
  const mobileNav = ref(false)
  const density = ref<'comfortable' | 'compact'>(localStorage.getItem('ca.density') === 'compact' ? 'compact' : 'comfortable')

  const gridClass = computed(() => (density.value === 'compact' ? 'ca-grid ca-grid--compact' : 'ca-grid'))

  function toggleSidebar(): void {
    sidebarCollapsed.value = !sidebarCollapsed.value
    localStorage.setItem('ca.sidebar.collapsed', sidebarCollapsed.value ? '1' : '0')
  }

  function openTaskDrawer(): void {
    taskDrawer.value = true
  }

  function openUploadDrawer(): void {
    uploadDrawer.value = true
  }

  function setDensity(value: 'comfortable' | 'compact'): void {
    density.value = value
    localStorage.setItem('ca.density', value)
  }

  return {
    sidebarCollapsed,
    taskDrawer,
    uploadDrawer,
    mobileNav,
    density,
    gridClass,
    toggleSidebar,
    openTaskDrawer,
    openUploadDrawer,
    setDensity
  }
})

export interface ViewerContext {
  items: TimelineItem[]
  index: number
}

export const useAssetStore = defineStore('asset', () => {
  const selection = ref<number[]>([])
  const viewerItems = ref<TimelineItem[]>([])
  const viewerIndex = ref(0)

  function toggle(id: number): void {
    selection.value = selection.value.includes(id)
      ? selection.value.filter((item) => item !== id)
      : [...selection.value, id]
  }

  function selectMany(ids: number[]): void {
    selection.value = Array.from(new Set(ids))
  }

  function clear(): void {
    selection.value = []
  }

  function setViewer(items: TimelineItem[], id: number): void {
    viewerItems.value = items
    const index = items.findIndex((item) => item.id === id)
    viewerIndex.value = index >= 0 ? index : 0
  }

  return { selection, viewerItems, viewerIndex, toggle, selectMany, clear, setViewer }
})