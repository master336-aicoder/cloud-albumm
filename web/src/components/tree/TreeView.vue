<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import type { TreeNode } from '@/components/tree/types'

const props = withDefaults(
  defineProps<{
    nodes: TreeNode[]
    selectedId?: string
    selectedIds?: string[]
    height?: number
    loading?: boolean
    highlightText?: string
    multiSelect?: boolean
    persistKey?: string
  }>(),
  { height: 460, multiSelect: false }
)

const emit = defineEmits<{
  select: [node: TreeNode]
  expand: [node: TreeNode]
  move: [payload: { sourceId: string; targetId: string; copy?: boolean }]
  contextmenu: [payload: { node: TreeNode; x: number; y: number }]
  rename: [payload: { node: TreeNode; name: string }]
  selectionChange: [ids: string[]]
  scroll: [top: number]
}>()

interface FlatRow {
  node: TreeNode
  level: number
  parentVisible: boolean
}

const expanded = ref(new Set<string>())
const viewport = ref<HTMLElement | null>(null)
const scrollTop = ref(0)
const viewportHeight = ref(props.height)
const activeIndex = ref(-1)
const editingId = ref<string | null>(null)
const editingValue = ref('')
const selecting = ref(new Set<string>())
const lastSelectedId = ref<string | null>(null)
const rowHeight = 34
const typeBuffer = ref('')
let typeTimer: ReturnType<typeof setTimeout> | null = null
let scrollTimer: ReturnType<typeof setTimeout> | null = null

const flat = computed<FlatRow[]>(() => {
  const rows: FlatRow[] = []
  const walk = (nodes: TreeNode[], level: number) => {
    for (const node of nodes) {
      rows.push({ node, level, parentVisible: true })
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
const highlight = computed(() => (props.highlightText ?? '').trim().toLowerCase())

watch(
  () => props.selectedIds,
  (ids) => {
    selecting.value = new Set(ids ?? [])
  },
  { immediate: true }
)

watch(
  () => props.selectedId,
  (id) => {
    activeIndex.value = flat.value.findIndex((item) => item.node.id === id)
    if (id) expandAncestors(id)
    void nextTick(scrollActiveIntoView)
  }
)

function findNode(nodes: TreeNode[], id: string): TreeNode | null {
  for (const node of nodes) {
    if (node.id === id) return node
    const found = findNode(node.children ?? [], id)
    if (found) return found
  }
  return null
}

function expandAncestors(id: string): void {
  const node = findNode(props.nodes, id)
  if (!node) return
  const next = new Set(expanded.value)
  let parentId = node.parentId
  let guard = 0
  while (parentId && guard++ < 64) {
    next.add(parentId)
    parentId = findNode(props.nodes, parentId)?.parentId ?? null
  }
  if (next.size !== expanded.value.size) {
    expanded.value = next
    persistState()
  }
}

watch(
  () => props.nodes,
  () => {
    activeIndex.value = -1
    expanded.value = new Set(expanded.value)
  },
  { deep: false }
)

watch(
  () => props.persistKey,
  () => restoreState(),
  { immediate: true }
)

function restoreState(): void {
  if (!props.persistKey || typeof localStorage === 'undefined') return
  try {
    const raw = localStorage.getItem(`tree:state:${props.persistKey}`)
    if (!raw) return
    const parsed = JSON.parse(raw) as { expanded?: string[]; selected?: string[]; scrollTop?: number }
    expanded.value = new Set(parsed.expanded ?? [])
    selecting.value = new Set(parsed.selected ?? [])
    scrollTop.value = parsed.scrollTop ?? 0
    void nextTick(() => {
      if (viewport.value) viewport.value.scrollTop = scrollTop.value
    })
  } catch {
    // 本地状态损坏时忽略
  }
}

function persistState(): void {
  if (!props.persistKey || typeof localStorage === 'undefined') return
  try {
    localStorage.setItem(
      `tree:state:${props.persistKey}`,
      JSON.stringify({
        expanded: [...expanded.value],
        selected: [...selecting.value],
        scrollTop: scrollTop.value
      })
    )
  } catch {
    // 存储配额不足时忽略
  }
}

function isExpanded(node: TreeNode): boolean {
  return expanded.value.has(node.id)
}

function hasChildren(node: TreeNode): boolean {
  return Boolean(node.hasChildren || node.children?.length)
}

function toggle(node: TreeNode): void {
  if (!hasChildren(node)) return
  // 持久化恢复的 expanded 可能包含尚未加载子节点的节点：必须先加载，否则点击会误折叠
  if (!node.loaded) {
    const next = new Set(expanded.value)
    next.add(node.id)
    expanded.value = next
    emit('expand', node)
    persistState()
    return
  }
  const next = new Set(expanded.value)
  if (next.has(node.id)) {
    next.delete(node.id)
  } else {
    next.add(node.id)
  }
  expanded.value = next
  persistState()
}

function select(node: TreeNode, event?: MouseEvent): void {
  const modifiers = event ? event.ctrlKey || event.metaKey || event.shiftKey : false
  if (props.multiSelect || modifiers) {
    const next = new Set(selecting.value)
    if (event?.shiftKey && lastSelectedId.value) {
      const from = flat.value.findIndex((row) => row.node.id === lastSelectedId.value)
      const to = flat.value.findIndex((row) => row.node.id === node.id)
      if (from >= 0 && to >= 0) {
        const [a, b] = from < to ? [from, to] : [to, from]
        for (let i = a; i <= b; i++) next.add(flat.value[i].node.id)
        selecting.value = next
        emit('selectionChange', [...next])
        lastSelectedId.value = node.id
        return
      }
    }
    if (event?.ctrlKey || event?.metaKey) {
      next.has(node.id) ? next.delete(node.id) : next.add(node.id)
      selecting.value = next
      emit('selectionChange', [...next])
      lastSelectedId.value = node.id
      return
    }
    next.clear()
    next.add(node.id)
    selecting.value = next
    emit('selectionChange', [...next])
    lastSelectedId.value = node.id
  } else {
    selecting.value = new Set([node.id])
    emit('selectionChange', [node.id])
  }
  emit('select', node)
  if (hasChildren(node) && !isExpanded(node)) toggle(node)
}

function onRowClick(node: TreeNode, event: MouseEvent): void {
  if ((event.target as HTMLElement).closest('.check')) return
  select(node, event)
}

function toggleCheck(node: TreeNode): void {
  const next = new Set(selecting.value)
  next.has(node.id) ? next.delete(node.id) : next.add(node.id)
  selecting.value = next
  emit('selectionChange', [...next])
}

function onScroll(): void {
  if (!viewport.value) return
  scrollTop.value = viewport.value.scrollTop
  viewportHeight.value = viewport.value.clientHeight
  if (scrollTimer) clearTimeout(scrollTimer)
  scrollTimer = setTimeout(() => {
    emit('scroll', scrollTop.value)
    persistState()
  }, 200)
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
  if (editingId.value) return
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
  } else if (event.key === 'F2') {
    event.preventDefault()
    const row = flat.value[current]
    if (row && row.node.capabilities?.rename) startRename(row.node)
  } else if (event.key.length === 1 && /[a-z0-9\u4e00-\u9fa5]/i.test(event.key)) {
    typeBuffer.value += event.key.toLowerCase()
    if (typeTimer) clearTimeout(typeTimer)
    typeTimer = setTimeout(() => (typeBuffer.value = ''), 600)
    const index = flat.value.findIndex((row) => row.node.label.toLowerCase().startsWith(typeBuffer.value))
    if (index >= 0) {
      activeIndex.value = index
      void nextTick(scrollActiveIntoView)
    }
  }
  void nextTick(scrollActiveIntoView)
}

function startRename(node: TreeNode): void {
  if (!node.capabilities?.rename) return
  editingId.value = node.id
  editingValue.value = node.label
  void nextTick(() => {
    const input = document.querySelector<HTMLInputElement>('.tree-inline-edit input')
    input?.focus()
    input?.select()
  })
}

function commitRename(node: TreeNode): void {
  if (editingId.value !== node.id) return
  const name = editingValue.value.trim()
  editingId.value = null
  if (!name || name === node.label) return
  emit('rename', { node, name })
}

function cancelRename(): void {
  editingId.value = null
  editingValue.value = ''
}

defineExpose({ startRename })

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
  if (sourceId && sourceId !== node.id) emit('move', { sourceId, targetId: node.id, copy: event.altKey })
}

function onContextMenu(event: MouseEvent, node: TreeNode): void {
  event.preventDefault()
  select(node, event)
  emit('contextmenu', { node, x: event.clientX, y: event.clientY })
}

function labelParts(label: string): Array<{ text: string; hit: boolean }> {
  if (!highlight.value) return [{ text: label, hit: false }]
  const index = label.toLowerCase().indexOf(highlight.value)
  if (index < 0) return [{ text: label, hit: false }]
  return [
    { text: label.slice(0, index), hit: false },
    { text: label.slice(index, index + highlight.value.length), hit: true },
    { text: label.slice(index + highlight.value.length), hit: false }
  ]
}

function iconOf(node: TreeNode): string {
  if (node.type === 'album') return '▣'
  if (node.type === 'tag') return '#'
  if (node.type === 'person') return '☺'
  if (node.type === 'storage') return '◫'
  if (node.type === 'library') return '▤'
  return '▸'
}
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
    <div v-else-if="!flat.length" class="tree-empty">暂无节点</div>
    <div v-else class="tree-inner" :style="{ height: `${totalHeight}px` }">
      <div :style="{ transform: `translateY(${topOffset}px)` }">
        <div
          v-for="(row, index) in visible"
          :key="row.node.id"
          class="tree-row"
          :class="{
            selected: row.node.id === selectedId,
            checked: selecting.has(row.node.id),
            active: start + index === activeIndex
          }"
          :style="{ paddingLeft: `${row.level * 16 + 8}px` }"
          role="treeitem"
          :aria-level="row.level + 1"
          :aria-expanded="hasChildren(row.node) ? isExpanded(row.node) : undefined"
          :aria-selected="row.node.id === selectedId"
          :aria-setsize="visible.length"
          :aria-posinset="start + index + 1"
          :draggable="Boolean(row.node.capabilities?.drag)"
          @click="onRowClick(row.node, $event)"
          @dblclick.stop="startRename(row.node)"
          @contextmenu="onContextMenu($event, row.node)"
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
          <input
            v-if="multiSelect"
            type="checkbox"
            class="check"
            :checked="selecting.has(row.node.id)"
            :aria-label="`选择 ${row.node.label}`"
            @click.stop="toggleCheck(row.node)"
          />
          <span class="icon" aria-hidden="true">{{ iconOf(row.node) }}</span>
          <span v-if="editingId === row.node.id" class="tree-inline-edit">
            <input
              v-model="editingValue"
              type="text"
              @keyup.enter="commitRename(row.node)"
              @keyup.esc="cancelRename"
              @blur="commitRename(row.node)"
              @click.stop
            />
          </span>
          <span v-else class="label">
            <template v-for="(part, partIndex) in labelParts(row.node.label)" :key="partIndex">
              <mark v-if="part.hit">{{ part.text }}</mark>
              <span v-else>{{ part.text }}</span>
            </template>
          </span>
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
.tree-empty {
  padding: 28px 12px;
  text-align: center;
  color: var(--ca-muted);
  font-size: 12px;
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
.tree-row.checked {
  background: #f5f7ff;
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
.check {
  width: 13px;
  height: 13px;
  margin: 0;
  flex-shrink: 0;
  accent-color: var(--ca-brand);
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
.label mark {
  background: #fde68a;
  color: inherit;
  border-radius: 2px;
  padding: 0 1px;
}
.tree-inline-edit {
  flex: 1;
  min-width: 0;
}
.tree-inline-edit input {
  width: 100%;
  font-size: 12px;
  padding: 2px 4px;
  border: 1px solid var(--ca-brand);
  border-radius: 4px;
  outline: none;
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