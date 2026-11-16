<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Download, Refresh, Search } from '@element-plus/icons-vue'
import { useRoute } from 'vue-router'
import type { TreeNode, TreeSource } from './types'
import TreeView from './TreeView.vue'
import { treeApi, type TreeSource as ApiTreeSource } from '@/api/modules/tree'
import { albumApi, tagApi } from '@/api/modules/organize'
import { assetApi } from '@/api/modules/library'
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
const hideEmpty = ref(false)
const dirFirst = ref(false)
const recent = ref<Array<{ id: string; label: string; type: TreeSource }>>([])
const undo = ref<{ label: string; run: () => Promise<void> } | null>(null)
const batchBusy = ref(false)
let searchTimer: ReturnType<typeof setTimeout> | null = null
let undoTimer: ReturnType<typeof setTimeout> | null = null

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
  const ordered = orderNodes(roots.value)
  const q = keyword.value.trim().toLowerCase()
  if (!q) return ordered
  const filterNodes = (nodes: TreeNode[]): TreeNode[] =>
    nodes
      .map((node) => ({ ...node, children: node.children ? filterNodes(node.children) : undefined }))
      .filter((node) => node.label.toLowerCase().includes(q) || (node.children?.length ?? 0) > 0)
  return filterNodes(ordered)
})

function orderNodes(nodes: TreeNode[]): TreeNode[] {
  // 仅排序/过滤当前层，保留节点对象引用（懒加载会回写 children，复制对象会导致展开结果丢失）
  return nodes
    .filter((node) => !hideEmpty.value || node.type === 'dir' || node.type === 'storage'
      || node.type === 'library' || Boolean(node.hasChildren) || (node.count ?? 0) > 0)
    .slice()
    .sort((a, b) => {
      if (dirFirst.value) {
        const rank = (n: TreeNode) => (n.type === 'dir' || n.type === 'storage' || n.type === 'library' ? 0 : 1)
        const diff = rank(a) - rank(b)
        if (diff !== 0) return diff
      }
      return a.label.localeCompare(b.label, 'zh-CN')
    })
}

function selectedNodes(): TreeNode[] {
  return selectedIds.value
    .map((id) => findNode(roots.value, id))
    .filter((node): node is TreeNode => node !== null)
}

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
  remember(node)
  emit('select', node)
}

function remember(node: TreeNode): void {
  const entry = { id: node.id, label: node.label, type: node.type as TreeSource }
  recent.value = [entry, ...recent.value.filter((item) => item.id !== node.id)].slice(0, 5)
  try {
    localStorage.setItem('tree:recent', JSON.stringify(recent.value))
  } catch {
    // 忽略存储失败
  }
}

function setUndo(label: string, run: () => Promise<void>): void {
  undo.value = { label, run }
  if (undoTimer) clearTimeout(undoTimer)
  undoTimer = setTimeout(() => (undo.value = null), 10_000)
}

async function runUndo(): Promise<void> {
  const action = undo.value
  if (!action) return
  undo.value = null
  try {
    await action.run()
    ElMessage.success('已撤销')
    await loadRoots()
  } catch (error) {
    ElMessage.error(errorMessage(error, '撤销失败'))
  }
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

function onMove(payload: { sourceId: string; targetId: string; copy?: boolean }): void {
  const sourceNode = findNode(roots.value, payload.sourceId)
  if (payload.copy) {
    if (!payload.sourceId.startsWith('dir:')) {
      ElMessage.info('仅目录节点支持复制')
      return
    }
    void treeApi
      .copy({ sourceId: payload.sourceId, targetId: payload.targetId })
      .then((node) => {
        ElMessage.success('已复制目录')
        setUndo('已复制', async () => {
          await treeApi.remove(node.id)
        })
        void loadRoots()
      })
      .catch((error) => {
        if (isContractPending(error)) ElMessage.warning(contractHint(error, '§7.8 API-TRE-05') ?? '')
        else ElMessage.error(errorMessage(error, '复制失败'))
      })
    return
  }
  const oldParent = sourceNode?.parentId ?? undefined
  void treeApi
    .move({ sourceId: payload.sourceId, targetId: payload.targetId })
    .then((result) => {
      ElMessage.success('已移动')
      setUndo('已移动', async () => {
        await treeApi.move({ sourceId: result.node.id, targetId: oldParent })
      })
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
  if (node.type === 'dir') {
    try {
      const result = await ElMessageBox.prompt('目录名', '新建子目录', {
        confirmButtonText: '创建',
        cancelButtonText: '取消',
        inputPattern: /\S+/,
        inputErrorMessage: '目录名不能为空'
      })
      const created = await treeApi.mkdir(node.id, result.value.trim())
      ElMessage.success('已创建目录，扫描后才会出现在资产库')
      node.children = [...(node.children ?? []), created]
      node.hasChildren = true
      node.loaded = true
      node.count = (node.count ?? 0) + 1
      roots.value = [...roots.value]
    } catch (error) {
      if (error === 'cancel' || error === 'close') return
      ElMessage.error(errorMessage(error, '创建目录失败'))
    }
    return
  }
  if (node.type !== 'album' && node.type !== 'tag') {
    ElMessage.info('该节点类型不支持新建子节点')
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

async function copyNode(node: TreeNode): Promise<void> {
  closeMenu()
  if (node.type !== 'dir') {
    ElMessage.info('仅目录节点支持复制')
    return
  }
  try {
    const copied = await treeApi.copy({ sourceId: node.id, targetId: node.parentId ?? node.id })
    ElMessage.success('已复制目录')
    const parent = node.parentId ? findNode(roots.value, node.parentId) : null
    if (parent) {
      parent.children = [...(parent.children ?? []), copied]
      parent.count = (parent.count ?? 0) + 1
    }
    roots.value = [...roots.value]
    setUndo('已复制', async () => {
      await treeApi.remove(copied.id)
    })
  } catch (error) {
    ElMessage.error(errorMessage(error, '复制失败'))
  }
}

async function removeNode(node: TreeNode): Promise<void> {
  closeMenu()
  if (node.type === 'dir') {
    try {
      await ElMessageBox.confirm(`确认递归删除「${node.label}」及其全部内容？该操作不可恢复。`, '删除目录', {
        type: 'warning'
      })
      await treeApi.remove(node.id)
      removeLocalNode(node)
      ElMessage.success('已删除目录与索引')
    } catch (error) {
      if (error === 'cancel' || error === 'close') return
      ElMessage.error(errorMessage(error, '删除目录失败'))
    }
    return
  }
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
    removeLocalNode(node)
  } catch (error) {
    if (error === 'cancel' || error === 'close') return
    ElMessage.error(errorMessage(error, '删除失败'))
  }
}

async function collectAssetIds(nodes: TreeNode[]): Promise<number[]> {
  const ids = new Set<number>()
  for (const node of nodes) {
    const id = Number(node.id.split(':')[1])
    let page: { items: Array<{ id: number }> } | null = null
    if (node.type === 'album') page = await assetApi.list({ albumId: id, size: 500 })
    else if (node.type === 'tag') page = await assetApi.list({ tagId: id, size: 500 })
    else if (node.type === 'person') page = await assetApi.list({ personId: id, size: 500 })
    else if (node.type === 'library') page = await assetApi.list({ libraryId: id, size: 500 })
    else if (node.type === 'dir') {
      const path = '/' + (node.id.split(':')[2] ?? '').replace(/^\/+/, '')
      page = await assetApi.list({ libraryId: currentLibraryId(), path, size: 500 })
    }
    for (const item of page?.items ?? []) {
      ids.add(item.id)
    }
  }
  return [...ids]
}

async function batchAction(kind: 'FAVORITE' | 'DELETE' | 'ADD_TO_ALBUM' | 'ADD_TAG'): Promise<void> {
  const nodes = selectedNodes()
  if (!nodes.length) {
    ElMessage.info('请先选择节点')
    return
  }
  batchBusy.value = true
  try {
    const assetIds = await collectAssetIds(nodes)
    if (!assetIds.length) {
      ElMessage.info('选中节点下没有资产')
      return
    }
    if (kind === 'DELETE') {
      await ElMessageBox.confirm(`确认将 ${assetIds.length} 个资产移入回收站？`, '批量删除', { type: 'warning' })
      await assetApi.batch({ action: 'DELETE', assetIds })
    } else if (kind === 'FAVORITE') {
      await assetApi.batch({ action: 'FAVORITE', assetIds })
    } else if (kind === 'ADD_TO_ALBUM') {
      const result = await ElMessageBox.prompt('目标相册名称（不存在将创建）', '加入相册', {
        inputPattern: /\S+/, inputErrorMessage: '名称不能为空'
      })
      const albums = await albumApi.list({ libraryId: currentLibraryId(), size: 500 })
      let album = albums.items.find((item) => item.name === result.value.trim())
      if (!album) album = await albumApi.create({ name: result.value.trim(), libraryId: currentLibraryId() })
      await assetApi.batch({ action: 'ADD_TO_ALBUM', assetIds, albumId: album.id })
    } else if (kind === 'ADD_TAG') {
      const result = await ElMessageBox.prompt('标签名称（不存在将创建）', '批量打标', {
        inputPattern: /\S+/, inputErrorMessage: '名称不能为空'
      })
      const tags = await tagApi.list({ libraryId: currentLibraryId() })
      let tag = tags.find((item) => item.name === result.value.trim())
      if (!tag) tag = await tagApi.create({ name: result.value.trim(), libraryId: currentLibraryId() })
      await assetApi.batch({ action: 'ADD_TAG', assetIds, tagIds: [tag.id] })
    }
    ElMessage.success(`已处理 ${assetIds.length} 个资产`)
  } catch (error) {
    if (error === 'cancel' || error === 'close') return
    ElMessage.error(errorMessage(error, '批量操作失败'))
  } finally {
    batchBusy.value = false
  }
}

function removeLocalNode(node: TreeNode): void {
  const parent = node.parentId ? findNode(roots.value, node.parentId) : null
  if (parent?.children) {
    parent.children = parent.children.filter((child) => child.id !== node.id)
  }
  if (parent) {
    parent.count = Math.max(0, (parent.count ?? 0) - 1)
  }
  roots.value = [...roots.value.filter((item) => item.id !== node.id)]
}

function copyPath(node: TreeNode): void {  closeMenu()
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

async function restoreDeepLink(idArg?: string): Promise<void> {
  const id = idArg ?? (typeof route.query.node === 'string' ? route.query.node : '')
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

async function gotoRecent(entry: { id: string; label: string; type: TreeSource }): Promise<void> {
  if (source.value !== entry.type) {
    source.value = entry.type
    selectedId.value = undefined
    selectedIds.value = []
    await loadRoots()
  }
  await restoreDeepLink(entry.id)
}

onMounted(async () => {
  try {
    const raw = localStorage.getItem('tree:recent')
    if (raw) recent.value = JSON.parse(raw)
  } catch {
    recent.value = []
  }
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
      <el-checkbox v-model="hideEmpty" size="small">隐藏空节点</el-checkbox>
      <el-checkbox v-model="dirFirst" size="small">目录优先</el-checkbox>
      <span v-if="selectedIds.length" class="selection-count">已选 {{ selectedIds.length }} 项</span>
      <div class="spacer" />
      <el-button v-if="undo" link size="small" type="primary" @click="runUndo">撤销{{ undo.label }}</el-button>
      <el-button link size="small" :icon="Download" @click="exportTree()">导出</el-button>
    </div>
    <div v-if="selectedIds.length > 0" class="tree-batch">
      <el-button size="small" :loading="batchBusy" @click="batchAction('FAVORITE')">收藏</el-button>
      <el-button size="small" :loading="batchBusy" @click="batchAction('ADD_TO_ALBUM')">加入相册</el-button>
      <el-button size="small" :loading="batchBusy" @click="batchAction('ADD_TAG')">打标</el-button>
      <el-button size="small" type="danger" plain :loading="batchBusy" @click="batchAction('DELETE')">删除</el-button>
    </div>
    <div v-if="recent.length" class="tree-recent">
      <span class="recent-label">最近：</span>
      <button v-for="item in recent" :key="item.id" type="button" class="recent-chip" @click="gotoRecent(item)">{{ item.label }}</button>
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
      <button v-if="menu.node.type === 'dir' && menu.node.capabilities?.delete" type="button" role="menuitem" @click="createChild(menu.node)">新建子目录</button>
      <button v-if="menu.node.type === 'album' || menu.node.type === 'tag'" type="button" role="menuitem" @click="createChild(menu.node)">新建子节点</button>
      <button v-if="menu.node.type === 'dir' && menu.node.capabilities?.delete" type="button" role="menuitem" @click="removeNode(menu.node)">删除目录</button>
      <button v-if="menu.node.type === 'album' || menu.node.type === 'tag'" type="button" role="menuitem" @click="removeNode(menu.node)">删除</button>
      <button v-if="menu.node.type === 'dir' && menu.node.capabilities?.drag" type="button" role="menuitem" @click="copyNode(menu.node)">复制为副本</button>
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
.tree-batch {
  display: flex;
  gap: 4px;
  flex-wrap: wrap;
}
.tree-recent {
  display: flex;
  align-items: center;
  gap: 4px;
  flex-wrap: wrap;
  font-size: 11px;
  color: var(--ca-muted);
}
.recent-chip {
  border: 1px dashed #c7d2fe;
  background: #f8faff;
  color: #4f46e5;
  border-radius: 999px;
  padding: 2px 8px;
  font-size: 11px;
  cursor: pointer;
}
.recent-chip:hover {
  background: #eef2ff;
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