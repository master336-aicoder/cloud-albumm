<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Download, Refresh, Search } from '@element-plus/icons-vue'
import { useRoute } from 'vue-router'
import type { TreeNode, TreeSource } from './types'
import TreeView from './TreeView.vue'
import { treeApi, type TreeSource as ApiTreeSource } from '@/api/modules/tree'
import { albumApi, tagApi } from '@/api/modules/organize'
import { useLibraryStore } from '@/stores/library'
import { contractHint, errorMessage, isContractPending } from '@/utils/error'

const props = defineProps<{ source?: TreeSource }>()
const emit = defineEmits<{
  select: [node: TreeNode]
  sourceChange: [source: TreeSource]
}>()

const route = useRoute()
const library = useLibraryStore()
const source = ref<TreeSource>(props.source ?? 'library')
const roots = ref<TreeNode[]>([])
const loading = ref(false)
const pending = ref(false)
const errorText = ref('')
const keyword = ref('')
const searchKeyword = ref('')
const selectedId = ref<string>()
const selectedIds = ref<string[]>([])
const multiSelect = ref(false)
const menu = ref<{ node: TreeNode; x: number; y: number } | null>(null)
const treeRef = ref<InstanceType<typeof TreeView> | null>(null)
let searchTimer: ReturnType<typeof setTimeout> | null = null

const sources: Array<{ value: TreeSource; label: string }> = [
  { value: 'library', label: '媒体库' },
  { value: 'dir', label: '目录' },
  { value: 'album', label: '相册' },
  { value: 'tag', label: '标签' },
  { value: 'person', label: '人物' },
  { value: 'storage', label: '存储' }
]

const persistKey = computed(() => `${source.value}:${library.currentId ?? 'all'}`)

const filteredRoots = computed(() => {
  const q = keyword.value.trim().toLowerCase()
  if (!q) return roots.value
  const filterNodes = (nodes: TreeNode[]): TreeNode[] =>
    nodes
      .map((node) => ({ ...node, children: node.children ? filterNodes(node.children) : undefined }))
      .filter((node) => node.label.toLowerCase().includes(q) || (node.children?.length ?? 0) > 0)
  return filterNodes(roots.value)
})

function apiSourceFor(value: TreeSource): ApiTreeSource {
  return value === 'storage' ? 'dir' : value
}

function currentLibraryId(): number {
  return library.currentId ?? library.libraries[0]?.id ?? 1
}

function findNode(nodes: TreeNode[], id: string): TreeNode | null {
  for (const node of nodes) {
    if (node.id === id) return node
    const found = findNode(node.children ?? [], id)
    if (found) return found
  }
  return null
}

async function loadRoots(): Promise<void> {
  loading.value = true
  pending.value = false
  errorText.value = ''
  roots.value = []
  searchKeyword.value = ''
  try {
    if (source.value === 'library') {
      const page = await treeApi.children('library')
      roots.value = page.items.map((node) => ({
        ...(node as TreeNode),
        hasChildren: false,
        capabilities: { drag: false, drop: false, rename: false, delete: false }
      }))
    } else if (source.value === 'dir' || source.value === 'storage') {
      const page = await treeApi.children('dir')
      roots.value = page.items as TreeNode[]
    } else {
      const page = await treeApi.children(source.value)
      roots.value = page.items as TreeNode[]
    }
  } catch (error) {
    if (isContractPending(error)) {
      pending.value = true
      errorText.value = contractHint(error, '§7.8 API-TRE-01') ?? ''
    } else {
      errorText.value = errorMessage(error)
    }
    if (source.value === 'library' && library.libraries.length) {
      roots.value = library.libraries.map((item) => ({
        id: `library:${item.id}`,
        parentId: null,
        type: 'library',
        label: item.name,
        hasChildren: false,
        count: item.assetCount,
        capabilities: { drag: false, drop: false, rename: false, delete: false }
      }))
    }
  } finally {
    loading.value = false
  }
}

async function expand(node: TreeNode): Promise<void> {
  if (node.loaded || node.type === 'library') return
  let targetSource: ApiTreeSource = apiSourceFor(source.value)
  let parent = node.id
  if (node.type === 'storage') {
    const backendId = node.id.split(':')[1]
    targetSource = 'dir'
    parent = `dir:${backendId}:`
  } else if (node.type === 'dir') {
    targetSource = 'dir'
  } else if (node.type === 'album' || node.type === 'tag' || node.type === 'person') {
    targetSource = node.type
  }
  try {
    const page = await treeApi.children(targetSource, parent)
    node.children = page.items as TreeNode[]
    node.loaded = true
    node.hasChildren = Boolean(node.children.length)
    roots.value = [...roots.value]
  } catch (error) {
    if (isContractPending(error)) {
      ElMessage.warning(contractHint(error, '§7.8 API-TRE-01') ?? '')
    } else {
      ElMessage.error(errorMessage(error))
    }
  }
}

async function searchTree(): Promise<void> {
  const q = keyword.value.trim()
  if (!q) {
    await loadRoots()
    return
  }
  if (source.value === 'dir' || source.value === 'storage') {
    // 目录树不做全树搜索，保持本地过滤
    searchKeyword.value = q
    return
  }
  loading.value = true
  searchKeyword.value = q
  try {
    const result = await treeApi.search(apiSourceFor(source.value), q)
    roots.value = result.matches.map((match) => ({
      ...(match.node as TreeNode),
      label: match.path.map((item) => item.label).join(' / '),
      hasChildren: false,
      loaded: true
    }))
  } catch (error) {
    if (isContractPending(error)) ElMessage.warning(contractHint(error, '§7.8 API-TRE-03') ?? '')
    else ElMessage.error(errorMessage(error))
  } finally {
    loading.value = false
  }
}

function clearSearch(): void {
  keyword.value = ''
  searchKeyword.value = ''
  void loadRoots()
}

watch(keyword, () => {
  if (searchTimer) clearTimeout(searchTimer)
  searchTimer = setTimeout(() => {
    if (keyword.value.trim()) void searchTree()
  }, 250)
})

function select(node: TreeNode): void {
  selectedId.value = node.id
  selectedIds.value = [node.id]
  emit('select', node)
}

function onSelectionChange(ids: string[]): void {
  selectedIds.value = ids
}

async function switchSource(value: TreeSource): Promise<void> {
  source.value = value
  keyword.value = ''
  selectedId.value = undefined
  selectedIds.value = []
  emit('sourceChange', value)
  await loadRoots()
}

function onMove(payload: { sourceId: string; targetId: string }): void {
  void treeApi
    .move(payload)
    .then(() => {
      ElMessage.success('已移动')
      void loadRoots()
    })
    .catch((error) => {
      if (isContractPending(error)) ElMessage.warning(contractHint(error, '§7.8 API-TRE-04') ?? '')
      else ElMessage.error(errorMessage(error))
    })
}

async function rename(payload: { node: TreeNode; name: string }): Promise<void> {
  try {
    await treeApi.move({
      sourceId: payload.node.id,
      targetId: payload.node.parentId ?? undefined,
      newName: payload.name
    })
    payload.node.label = payload.name
    roots.value = [...roots.value]
    ElMessage.success('已重命名')
  } catch (error) {
    ElMessage.error(errorMessage(error, '重命名失败'))
  }
}

function openMenu(payload: { node: TreeNode; x: number; y: number }): void {
  menu.value = payload
}

function renameFromMenu(node: TreeNode): void {
  closeMenu()
  treeRef.value?.startRename(node)
}

function closeMenu(): void {
  menu.value = null
}

async function createChild(node: TreeNode): Promise<void> {
  closeMenu()
  if (node.type !== 'album' && node.type !== 'tag') {
    ElMessage.info('目录新建暂未开放，可使用存储浏览页创建')
    return
  }
  try {
    const result = await ElMessageBox.prompt('名称', node.type === 'album' ? '新建子相册' : '新建子标签', {
      confirmButtonText: '创建',
      cancelButtonText: '取消',
      inputPattern: /\S+/,
      inputErrorMessage: '名称不能为空'
    })
    const parentId = Number(node.id.split(':')[1])
    if (node.type === 'album') {
      await albumApi.create({ name: result.value.trim(), libraryId: currentLibraryId(), parentId })
    } else {
      await tagApi.create({ name: result.value.trim(), libraryId: currentLibraryId(), parentId })
    }
    ElMessage.success('已创建')
    await loadRoots()
  } catch (error) {
    if (error === 'cancel' || error === 'close') return
    ElMessage.error(errorMessage(error, '创建失败'))
  }
}

async function removeNode(node: TreeNode): Promise<void> {
  closeMenu()
  if (node.type !== 'album' && node.type !== 'tag') {
    ElMessage.info('该节点类型暂不支持删除')
    return
  }
  try {
    await ElMessageBox.confirm(`确认删除「${node.label}」？子节点将上移。`, '删除确认', { type: 'warning' })
    const id = Number(node.id.split(':')[1])
    if (node.type === 'album') await albumApi.remove(id)
    else await tagApi.remove(id)
    ElMessage.success('已删除')
    await loadRoots()
  } catch (error) {
    if (error === 'cancel' || error === 'close') return
    ElMessage.error(errorMessage(error, '删除失败'))
  }
}

function copyPath(node: TreeNode): void {
  closeMenu()
  const text = node.id.startsWith('dir:')
    ? '/' + (node.id.split(':')[2] ?? '').replace(/^\//, '')
    : node.type === 'album' || node.type === 'tag'
      ? `${node.type}/${node.label}`
      : node.id
  void navigator.clipboard
    .writeText(text)
    .then(() => ElMessage.success('路径已复制'))
    .catch(() => ElMessage.warning(`复制失败：${text}`))
}

function exportTree(nodes?: TreeNode[]): void {
  closeMenu()
  const payload = JSON.stringify(nodes ?? roots.value, null, 2)
  const blob = new Blob([payload], { type: 'application/json;charset=utf-8' })
  const url = URL.createObjectURL(blob)
  const anchor = document.createElement('a')
  anchor.href = url
  anchor.download = `tree-${source.value}-${Date.now()}.json`
  anchor.click()
  URL.revokeObjectURL(url)
  ElMessage.success('已导出当前树 JSON')
}

async function restoreDeepLink(): Promise<void> {
  const id = typeof route.query.node === 'string' ? route.query.node : ''
  if (!id) return
  const type = id.split(':')[0]
  const allowed: TreeSource[] = ['library', 'dir', 'album', 'tag', 'person', 'storage']
  if (allowed.includes(type as TreeSource) && source.value !== type) {
    source.value = type as TreeSource
    await loadRoots()
  }
  try {
    const chain = await treeApi.path(id)
    if (!chain.length) return
    for (let i = 0; i < chain.length; i++) {
      let node = findNode(roots.value, chain[i].id)
      if (!node && i === 0) {
        roots.value = [chain[i], ...roots.value]
        node = chain[i]
      }
      if (!node) break
      if (i < chain.length - 1) await expand(node)
    }
    const target = findNode(roots.value, id)
    if (target) {
      select(target)
    }
  } catch {
    // 深链目标不存在时静默
  }
}

function onGlobalClick(): void {
  if (menu.value) closeMenu()
}

function onGlobalKey(event: KeyboardEvent): void {
  if (event.key === 'Escape' && menu.value) closeMenu()
}

onMounted(async () => {
  document.addEventListener('click', onGlobalClick)
  document.addEventListener('keydown', onGlobalKey)
  await loadRoots()
  await restoreDeepLink()
})

onBeforeUnmount(() => {
  document.removeEventListener('click', onGlobalClick)
  document.removeEventListener('keydown', onGlobalKey)
  if (searchTimer) clearTimeout(searchTimer)
})
</script>

<template>
  <div class="tree-panel">
    <div class="source-tabs" role="tablist" aria-label="树数据源">
      <button
        v-for="item in sources"
        :key="item.value"
        type="button"
        role="tab"
        :aria-selected="source === item.value"
        :class="{ active: source === item.value }"
        @click="switchSource(item.value)"
      >{{ item.label }}</button>
    </div>
    <div class="tree-search">
      <el-input
        v-model="keyword"
        size="small"
        placeholder="树内筛选 / 搜索"
        clearable
        :prefix-icon="Search"
        @keyup.enter="searchTree"
        @clear="clearSearch"
      />
      <el-button size="small" :icon="Refresh" :loading="loading" aria-label="刷新树" @click="loadRoots" />
    </div>
    <div class="tree-tools">
      <el-checkbox v-model="multiSelect" size="small">多选</el-checkbox>
      <span v-if="selectedIds.length" class="selection-count">已选 {{ selectedIds.length }} 项</span>
      <div class="spacer" />
      <el-button link size="small" :icon="Download" @click="exportTree()">导出</el-button>
    </div>
    <el-alert
      v-if="pending"
      class="tree-pending"
      type="warning"
      :closable="false"
      show-icon
      title="树接口待接入"
      :description="errorText"
    />
    <TreeView
      ref="treeRef"
      :nodes="filteredRoots"
      :selected-id="selectedId"
      :selected-ids="selectedIds"
      :loading="loading"
      :highlight-text="searchKeyword || keyword"
      :multi-select="multiSelect"
      :persist-key="persistKey"
      @select="select"
      @expand="expand"
      @move="onMove"
      @contextmenu="openMenu"
      @rename="rename"
      @selection-change="onSelectionChange"
    />
    <div
      v-if="menu"
      class="tree-context-menu"
      :style="{ left: `${menu.x}px`, top: `${menu.y}px` }"
      role="menu"
      @click.stop
    >
      <button v-if="menu.node.capabilities?.rename" type="button" role="menuitem" @click="renameFromMenu(menu.node)">重命名</button>
      <button v-if="menu.node.type === 'album' || menu.node.type === 'tag'" type="button" role="menuitem" @click="createChild(menu.node)">新建子节点</button>
      <button v-if="menu.node.type === 'album' || menu.node.type === 'tag'" type="button" role="menuitem" @click="removeNode(menu.node)">删除</button>
      <button type="button" role="menuitem" @click="copyPath(menu.node)">复制路径</button>
      <button type="button" role="menuitem" @click="exportTree([menu.node])">导出该节点</button>
      <button type="button" role="menuitem" @click="exportTree()">导出整棵树</button>
    </div>
  </div>
</template>

<style scoped>
.tree-panel {
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.source-tabs {
  display: flex;
  gap: 4px;
  overflow-x: auto;
  padding-bottom: 2px;
}
.source-tabs button {
  border: 1px solid var(--ca-border);
  background: #fff;
  border-radius: 999px;
  padding: 4px 10px;
  font-size: 12px;
  color: #4b5563;
  cursor: pointer;
  white-space: nowrap;
}
.source-tabs button.active {
  background: var(--ca-brand);
  border-color: var(--ca-brand);
  color: #fff;
}
.tree-search {
  display: flex;
  gap: 6px;
}
.tree-tools {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 11px;
  color: var(--ca-muted);
}
.selection-count {
  color: var(--ca-brand);
}
.spacer {
  flex: 1;
}
.tree-pending {
  font-size: 11px;
}
.tree-context-menu {
  position: fixed;
  z-index: 3000;
  min-width: 150px;
  padding: 4px;
  background: #fff;
  border: 1px solid var(--ca-border);
  border-radius: 8px;
  box-shadow: 0 12px 30px rgba(15, 23, 42, 0.18);
  display: flex;
  flex-direction: column;
}
.tree-context-menu button {
  border: 0;
  background: transparent;
  text-align: left;
  padding: 7px 10px;
  font-size: 12px;
  color: #374151;
  border-radius: 5px;
  cursor: pointer;
}
.tree-context-menu button:hover {
  background: #eef2ff;
  color: #3730a3;
}
</style>