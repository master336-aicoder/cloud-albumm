<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Refresh } from '@element-plus/icons-vue'
import type { TimelineItem } from '@/api/types'
import type { TreeNode, TreeSource } from '@/components/tree/types'
import TreePanel from '@/components/tree/TreePanel.vue'
import PhotoGrid from '@/components/media/PhotoGrid.vue'
import EmptyState from '@/components/common/EmptyState.vue'
import SkeletonGrid from '@/components/common/SkeletonGrid.vue'
import { assetApi, libraryApi } from '@/api/modules/library'
import { albumApi } from '@/api/modules/organize'
import { searchApi } from '@/api/modules/search'
import { useLibraryStore } from '@/stores/library'
import { useAssetStore } from '@/stores/ui'
import { contractHint, errorMessage, isContractPending } from '@/utils/error'

const route = useRoute()
const router = useRouter()
const library = useLibraryStore()
const assets = useAssetStore()

const current = ref<{ node: TreeNode; source: TreeSource } | null>(null)
const treeOpen = ref(false)
const items = ref<TimelineItem[]>([])
const loading = ref(false)
const pending = ref(false)
const errorText = ref('')
const sort = ref('taken_desc')
const page = ref(1)
const size = ref(60)
const total = ref(0)
const hasMore = ref(false)
const cursor = ref<string | null>(null)

const title = computed(() => current.value?.node.label ?? '目录浏览')
const subtitle = computed(() => {
  if (!current.value) return '从左侧树选择媒体库、目录、相册、标签或人物'
  const typeLabel: Record<string, string> = {
    library: '媒体库',
    dir: '目录',
    album: '相册',
    tag: '标签',
    person: '人物',
    storage: '存储后端'
  }
  return `${typeLabel[current.value.node.type] ?? current.value.node.type} · ${total.value || current.value.node.count || 0} 项`
})
const currentPath = computed(() => {
  const node = current.value?.node
  if (!node) return ''
  if (node.type !== 'dir') return ''
  const match = /^dir:(\d+):(.*)$/.exec(node.id)
  return match ? match[1] + ':' + match[2] : node.label
})

const crumbs = computed<Array<{ label: string; node: TreeNode }>>(() => {
  const node = current.value?.node
  if (!node) return []
  if (node.type !== 'dir') return [{ label: node.label, node }]
  const match = /^dir:(\d+):(.*)$/.exec(node.id)
  if (!match) return [{ label: node.label, node }]
  const backendId = match[1]
  const path = match[2].replace(/^\/+/, '')
  const segments = path.split('/').filter(Boolean)
  const list: Array<{ label: string; node: TreeNode }> = []
  let prefix = ''
  for (const segment of segments) {
    prefix += '/' + segment
    list.push({
      label: segment,
      node: {
        id: `dir:${backendId}:${prefix}`,
        parentId: null,
        type: 'dir',
        label: segment,
        hasChildren: true,
        capabilities: { drag: false, drop: false, rename: false, delete: false }
      }
    })
  }
  return list.length ? list : [{ label: node.label, node }]
})

function nodeType(source: TreeSource): TreeNode['type'] {
  return source === 'storage' ? 'storage' : source
}

function applyQuery(node: TreeNode, source: TreeSource): void {
  void router.replace({
    query: {
      ...route.query,
      node: node.id,
      label: node.label,
      type: node.type,
      source,
      sort: sort.value
    }
  })
}

function select(node: TreeNode, source: TreeSource): void {
  assets.clear()
  const inferred: TreeSource =
    node.type === 'library' ? 'library'
      : node.type === 'album' ? 'album'
        : node.type === 'tag' ? 'tag'
          : node.type === 'person' ? 'person'
            : node.type === 'storage' ? 'storage'
              : 'dir'
  current.value = { node, source: source ?? inferred }
  page.value = 1
  items.value = []
  cursor.value = null
  hasMore.value = true
  applyQuery(node, current.value.source)
  void load(true)
}

function onTreeSelect(node: TreeNode): void {
  select(node, node.type === 'library' ? 'library' : node.type === 'storage' ? 'storage' : node.type === 'dir' ? 'dir' : node.type as TreeSource)
}

function parseDir(node: TreeNode): { backendId: number; path: string } | null {
  const match = /^dir:(\d+):(.*)$/.exec(node.id)
  if (!match) return null
  return { backendId: Number(match[1]), path: match[2] }
}

async function load(reset = false): Promise<void> {
  if (!current.value) return
  loading.value = true
  if (reset) {
    page.value = 1
    cursor.value = null
    pending.value = false
    errorText.value = ''
  }
  const { node } = current.value
  try {
    if (node.type === 'library') {
      const id = Number(node.id.split(':')[1])
      const result = await libraryApi.timeline(id, cursor.value, size.value)
      items.value = reset ? result.items : [...items.value, ...result.items]
      cursor.value = result.nextCursor
      hasMore.value = result.hasMore
      const lib = library.libraries.find((item) => item.id === id)
      total.value = lib?.assetCount ?? items.value.length
    } else if (node.type === 'storage') {
      items.value = []
      hasMore.value = false
      total.value = 0
    } else if (node.type === 'dir') {
      const parsed = parseDir(node)
      const result = await assetApi.list({
        path: parsed?.path,
        sort: sort.value,
        page: page.value,
        size: size.value
      })
      items.value = reset ? result.items : [...items.value, ...result.items]
      total.value = result.total
      hasMore.value = result.hasMore
    } else if (node.type === 'album') {
      const id = Number(node.id.split(':')[1])
      const result = await albumApi.assets(id, { page: page.value, size: size.value, sort: sort.value })
      items.value = reset ? result.items : [...items.value, ...result.items]
      total.value = result.total
      hasMore.value = result.hasMore
    } else if (node.type === 'tag') {
      const id = Number(node.id.split(':')[1])
      const result = await searchApi.search({ tagId: [id], page: page.value, size: size.value, sort: sort.value })
      items.value = reset ? result.items : [...items.value, ...result.items]
      total.value = result.total
      hasMore.value = result.hasMore
    } else if (node.type === 'person') {
      const id = Number(node.id.split(':')[1])
      const result = await searchApi.search({ personId: id, page: page.value, size: size.value, sort: sort.value })
      items.value = reset ? result.items : [...items.value, ...result.items]
      total.value = result.total
      hasMore.value = result.hasMore
    }
  } catch (error) {
    if (isContractPending(error)) {
      pending.value = true
      errorText.value = contractHint(error, '§7.6 / §7.8') ?? ''
      hasMore.value = false
    } else {
      errorText.value = errorMessage(error)
      ElMessage.error(errorText.value)
      hasMore.value = false
    }
  } finally {
    loading.value = false
  }
}

async function loadMore(): Promise<void> {
  if (!hasMore.value || loading.value) return
  if (current.value?.node.type === 'library') {
    await load(false)
  } else {
    page.value += 1
    await load(false)
  }
}

function open(item: TimelineItem): void {
  assets.setViewer(items.value, item.id)
  void router.push({ name: 'viewer', params: { id: item.id } })
}

function changeSort(): void {
  page.value = 1
  items.value = []
  hasMore.value = true
  void load(true)
  if (current.value) applyQuery(current.value.node, current.value.source)
}

function openCrumbs(node: TreeNode): void {
  select(node, 'dir')
}

async function restore(): Promise<void> {
  if (!library.libraries.length) await library.load()
  const nodeId = typeof route.query.node === 'string' ? route.query.node : ''
  const label = typeof route.query.label === 'string' ? route.query.label : ''
  const type = typeof route.query.type === 'string' ? route.query.type : ''
  if (nodeId) {
    const node: TreeNode = {
      id: nodeId,
      parentId: null,
      type: (type || 'library') as TreeNode['type'],
      label: label || nodeId,
      hasChildren: type === 'dir' || type === 'storage',
      capabilities: { drag: false, drop: false, rename: false, delete: false }
    }
    select(node, (typeof route.query.source === 'string' ? route.query.source : node.type) as TreeSource)
    return
  }
  if (library.currentId) {
    const lib = library.current
    const node: TreeNode = {
      id: `library:${library.currentId}`,
      parentId: null,
      type: 'library',
      label: lib?.name ?? '媒体库',
      hasChildren: false,
      count: lib?.assetCount ?? 0,
      capabilities: { drag: false, drop: false, rename: false, delete: false }
    }
    select(node, 'library')
  }
}

onMounted(restore)
</script>

<template>
  <div class="ca-page">
    <div class="ca-toolbar">
      <div>
        <h2 class="ca-page-title">{{ title }}</h2>
        <p class="ca-page-subtitle">{{ subtitle }}</p>
      </div>
      <div class="spacer" />
      <el-select v-model="sort" style="width: 150px" size="default" @change="changeSort">
        <el-option label="拍摄时间 ↓" value="taken_desc" />
        <el-option label="拍摄时间 ↑" value="taken_asc" />
        <el-option label="文件大小 ↓" value="size_desc" />
      </el-select>
      <el-button :icon="Refresh" :loading="loading" @click="load(true)">刷新</el-button>
    </div>

    <div class="explorer-layout">
      <aside class="ca-card tree-panel" :class="{ open: treeOpen }">
        <div class="panel-title">导航</div>
        <TreePanel @select="onTreeSelect" />
      </aside>

      <section class="ca-card content-panel">
        <el-button class="tree-toggle" size="small" @click="treeOpen = !treeOpen">{{ treeOpen ? '收起导航' : '导航树' }}</el-button>
        <nav v-if="current && crumbs.length" class="breadcrumb" aria-label="面包屑">
          <button
            v-for="(crumb, index) in crumbs"
            :key="crumb.node.id"
            type="button"
            class="crumb"
            :class="{ current: index === crumbs.length - 1 }"
            @click="openCrumbs(crumb.node)"
          >{{ crumb.label }}</button>
        </nav>

        <p v-if="currentPath" class="path-line">{{ currentPath }}</p>

        <div v-if="!current" class="ca-empty">
          <EmptyState title="选择左侧节点浏览" description="目录、相册、标签、人物与存储后端共用同一棵树。" icon="🗂️" />
        </div>

        <div v-else-if="loading && !items.length" class="content-loading">
          <SkeletonGrid :rows="12" />
        </div>

        <div v-else-if="pending" class="content-state">
          <EmptyState
            title="当前节点的列表接口待接入"
            :description="errorText"
            icon="🗂️"
            pending
            :error="errorText"
            @retry="load(true)"
          />
        </div>

        <div v-else-if="current.node.type === 'storage'" class="content-state">
          <EmptyState
            title="存储后端节点"
            :description="`此节点用于浏览原始目录结构。请切换到「目录」数据源并展开，或在存储设置中检查连接状态。`"
            icon="◫"
          />
          <el-button @click="router.push('/settings/storage')">打开存储设置</el-button>
        </div>

        <div v-else-if="!items.length" class="content-state">
          <EmptyState
            title="该节点下没有资产"
            :description="errorText || '尝试刷新，或确认扫描已完成。'"
            icon="🖼️"
            @retry="load(true)"
          />
        </div>

        <template v-else>
          <PhotoGrid :items="items" @open="open" />
          <div class="load-more">
            <el-button v-if="hasMore" text :loading="loading" @click="loadMore">加载更多</el-button>
            <span v-else class="ca-muted">已加载全部 {{ total }} 项</span>
          </div>
        </template>
      </section>
    </div>
  </div>
</template>

<style scoped>
.explorer-layout {
  display: grid;
  grid-template-columns: 310px minmax(0, 1fr);
  gap: 16px;
}
.panel-title {
  font-weight: 700;
  font-size: 13px;
  margin-bottom: 10px;
}
.tree-panel {
  height: fit-content;
  position: sticky;
  top: 0;
}
.content-panel {
  min-height: 520px;
  min-width: 0;
}
.breadcrumb {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
  margin-bottom: 6px;
  font-size: 12px;
}
.crumb {
  border: 0;
  background: transparent;
  color: #4b5563;
  cursor: pointer;
  padding: 2px 4px;
  border-radius: 4px;
}
.crumb::after {
  content: '/';
  margin-left: 6px;
  color: #cbd5e1;
}
.crumb:last-child::after {
  content: '';
}
.crumb:hover {
  background: #f3f4f6;
}
.crumb.current {
  color: var(--ca-brand);
  font-weight: 700;
}
.path-line {
  font-size: 11px;
  color: #94a3b8;
  margin: 0 0 12px;
  font-family: ui-monospace, monospace;
  word-break: break-all;
}
.content-state {
  display: flex;
  flex-direction: column;
  align-items: center;
}
.content-loading {
  padding: 10px;
}
.load-more {
  display: grid;
  place-items: center;
  padding: 18px 0 12px;
  color: var(--ca-muted);
}
.tree-toggle {
  display: none;
  margin-bottom: 8px;
}
@media (max-width: 900px) {
  .explorer-layout {
    grid-template-columns: 1fr;
  }
  .tree-toggle {
    display: inline-flex;
  }
  .tree-panel {
    position: fixed;
    left: 0;
    top: 0;
    bottom: 0;
    width: min(320px, 86vw);
    z-index: 2500;
    overflow-y: auto;
    border-radius: 0 12px 12px 0;
    transform: translateX(-105%);
    transition: transform 0.2s ease;
    box-shadow: 0 18px 40px rgba(15, 23, 42, 0.25);
  }
  .tree-panel.open {
    transform: translateX(0);
  }
}
</style>