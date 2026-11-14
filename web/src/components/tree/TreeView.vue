<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import type { TreeNode } from '@/components/tree/types'

const props = withDefaults(
  defineProps<{
    nodes: TreeNode[]
    selectedId?: string
    height?: number
    loading?: boolean
  }>(),
  { height: 460 }
)

const emit = defineEmits<{
  select: [node: TreeNode]
  expand: [node: TreeNode]
  move: [payload: { sourceId: string; targetId: string }]
}>()

interface FlatRow {
  node: TreeNode
  level: number
}

const expanded = ref(new Set<string>())
const viewport = ref<HTMLElement | null>(null)
const scrollTop = ref(0)
const viewportHeight = ref(props.height)
const activeIndex = ref(-1)
const rowHeight = 34

const flat = computed<FlatRow[]>(() => {
  const rows: FlatRow[] = []
  const walk = (nodes: TreeNode[], level: number) => {
    for (const node of nodes) {
      rows.push({ node, level })
      if (expanded.value.has(node.id) && node.children?.length) {
        walk(node.children, level + 1)
      }
    }
  }
  walk(props.nodes, 0)
  return rows
})

const virtual = computed(() => flat.value.length > 120)
const start = computed(() => (virtual.value ? Math.max(0, Math.floor(scrollTop.value / rowHeight) - 8) : 0))
const end = computed(() =>
  virtual.value ? Math.min(flat.value.length, start.value + Math.ceil(viewportHeight.value / rowHeight) + 16) : flat.value.length
)
const visible = computed(() => flat.value.slice(start.value, end.value))
const topOffset = computed(() => start.value * rowHeight)
const totalHeight = computed(() => flat.value.length * rowHeight)

function isExpanded(node: TreeNode): boolean {
  return expanded.value.has(node.id)
}

function hasChildren(node: TreeNode): boolean {
  return Boolean(node.hasChildren || node.children?.length)
}

function toggle(node: TreeNode): void {
  if (!hasChildren(node)) return
  const next = new Set(expanded.value)
  if (next.has(node.id)) {
    next.delete(node.id)
  } else {
    next.add(node.id)
    if (!node.loaded) emit('expand', node)
  }
  expanded.value = next
}

function select(node: TreeNode): void {
  emit('select', node)
  if (hasChildren(node) && !isExpanded(node)) toggle(node)
}

function onScroll(): void {
  if (!viewport.value) return
  scrollTop.value = viewport.value.scrollTop
  viewportHeight.value = viewport.value.clientHeight
}

function scrollActiveIntoView(): void {
  if (!viewport.value || activeIndex.value < 0) return
  const top = activeIndex.value * rowHeight
  if (top < viewport.value.scrollTop) viewport.value.scrollTop = top
  else if (top + rowHeight > viewport.value.scrollTop + viewport.value.clientHeight) {
    viewport.value.scrollTop = top + rowHeight - viewport.value.clientHeight
  }
}

function onKeydown(event: KeyboardEvent): void {
  if (!flat.value.length) return
  const current = activeIndex.value
  if (event.key === 'ArrowDown') {
    event.preventDefault()
    activeIndex.value = Math.min(flat.value.length - 1, current + 1)
  } else if (event.key === 'ArrowUp') {
    event.preventDefault()
    activeIndex.value = Math.max(0, current - 1)
  } else if (event.key === 'Home') {
    event.preventDefault()
    activeIndex.value = 0
  } else if (event.key === 'End') {
    event.preventDefault()
    activeIndex.value = flat.value.length - 1
  } else if (event.key === 'ArrowRight') {
    event.preventDefault()
    if (current < 0) return
    const row = flat.value[current]
    if (row && hasChildren(row.node) && !isExpanded(row.node)) toggle(row.node)
  } else if (event.key === 'ArrowLeft') {
    event.preventDefault()
    if (current < 0) return
    const row = flat.value[current]
    if (row && isExpanded(row.node)) {
      toggle(row.node)
      return
    }
    const parentIndex = flat.value.findIndex((item) => item.node.id === row?.node.parentId)
    if (parentIndex >= 0) activeIndex.value = parentIndex
  } else if (event.key === 'Enter' || event.key === ' ') {
    event.preventDefault()
    const row = flat.value[current]
    if (row) select(row.node)
  }
  void nextTick(scrollActiveIntoView)
}

function onDragStart(event: DragEvent, node: TreeNode): void {
  if (!node.capabilities?.drag) {
    event.preventDefault()
    return
  }
  event.dataTransfer?.setData('text/plain', node.id)
  event.dataTransfer!.effectAllowed = 'move'
}

function onDrop(event: DragEvent, node: TreeNode): void {
  if (!node.capabilities?.drop) return
  const sourceId = event.dataTransfer?.getData('text/plain')
  if (sourceId && sourceId !== node.id) emit('move', { sourceId, targetId: node.id })
}

watch(
  () => props.selectedId,
  (id) => {
    activeIndex.value = flat.value.findIndex((item) => item.node.id === id)
    void nextTick(scrollActiveIntoView)
  }
)

watch(
  () => props.nodes,
  () => {
    activeIndex.value = -1
    expanded.value = new Set(expanded.value)
  },
  { deep: false }
)
</script>

<template>
  <div
    ref="viewport"
    class="tree-viewport"
    :style="{ height: `${height}px` }"
    role="tree"
    aria-label="导航树"
    tabindex="0"
    @scroll="onScroll"
    @keydown="onKeydown"
  >
    <div v-if="loading" class="tree-loading"><el-skeleton :rows="5" animated /></div>
    <div v-else class="tree-inner" :style="{ height: `${totalHeight}px` }">
      <div :style="{ transform: `translateY(${topOffset}px)` }">
        <div
          v-for="(row, index) in visible"
          :key="row.node.id"
          class="tree-row"
          :class="{
            selected: row.node.id === selectedId,
            active: start + index === activeIndex
          }"
          :style="{ paddingLeft: `${row.level * 16 + 8}px` }"
          role="treeitem"
          :aria-level="row.level + 1"
          :aria-expanded="hasChildren(row.node) ? isExpanded(row.node) : undefined"
          :aria-selected="row.node.id === selectedId"
          :draggable="Boolean(row.node.capabilities?.drag)"
          @click="select(row.node)"
          @dragstart="onDragStart($event, row.node)"
          @dragover.prevent
          @drop="onDrop($event, row.node)"
        >
          <button
            v-if="hasChildren(row.node)"
            type="button"
            class="caret"
            :aria-label="isExpanded(row.node) ? '收起' : '展开'"
            @click.stop="toggle(row.node)"
          >{{ isExpanded(row.node) ? '▾' : '▸' }}</button>
          <span v-else class="caret dot">·</span>
          <span class="icon" aria-hidden="true">{{ row.node.type === 'album' ? '▣' : row.node.type === 'tag' ? '#' : row.node.type === 'person' ? '☺' : row.node.type === 'storage' ? '◫' : '▤' }}</span>
          <span class="label">{{ row.node.label }}</span>
          <span v-if="row.node.count != null" class="count">{{ row.node.count }}</span>
          <span v-else-if="hasChildren(row.node)" class="count">…</span>
          <span v-for="badge in row.node.badges ?? []" :key="badge" class="badge" :title="badge">{{ badge[0].toUpperCase() }}</span>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.tree-viewport {
  overflow-y: auto;
  overflow-x: hidden;
  border: 1px solid var(--ca-border);
  border-radius: 10px;
  background: #fff;
  outline: none;
}
.tree-viewport:focus-visible {
  box-shadow: 0 0 0 2px rgba(79, 70, 229, 0.35);
}
.tree-loading {
  padding: 12px;
}
.tree-row {
  display: flex;
  align-items: center;
  gap: 5px;
  height: 34px;
  font-size: 13px;
  color: #374151;
  cursor: pointer;
  border-radius: 6px;
  margin: 0 6px;
  padding-right: 8px;
  user-select: none;
}
.tree-row:hover {
  background: #f3f4f6;
}
.tree-row.selected {
  background: #eef2ff;
  color: #3730a3;
  font-weight: 600;
}
.tree-row.active {
  box-shadow: 0 0 0 1.5px rgba(79, 70, 229, 0.5) inset;
}
.caret {
  width: 14px;
  border: 0;
  background: transparent;
  color: #9ca3af;
  font-size: 10px;
  cursor: pointer;
  padding: 0;
  flex-shrink: 0;
}
.caret.dot {
  text-align: center;
}
.icon {
  color: #6366f1;
  font-size: 12px;
  width: 14px;
  flex-shrink: 0;
}
.label {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.count {
  font-size: 10px;
  color: #94a3b8;
  font-weight: 500;
  flex-shrink: 0;
}
.badge {
  font-size: 9px;
  padding: 0 4px;
  border-radius: 3px;
  background: #fef3c7;
  color: #92400e;
  flex-shrink: 0;
}
</style>