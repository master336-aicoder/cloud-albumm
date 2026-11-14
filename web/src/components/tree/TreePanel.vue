<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Refresh, Search } from '@element-plus/icons-vue'
import type { TreeNode, TreeSource } from './types'
import TreeView from './TreeView.vue'
import { treeApi, type TreeSource as ApiTreeSource } from '@/api/modules/tree'
import { useLibraryStore } from '@/stores/library'
import { contractHint, errorMessage, isContractPending } from '@/utils/error'

const props = defineProps<{ source?: TreeSource }>()
const emit = defineEmits<{
  select: [node: TreeNode]
  sourceChange: [source: TreeSource]
}>()

const library = useLibraryStore()
const source = ref<TreeSource>(props.source ?? 'library')
const roots = ref<TreeNode[]>([])
const loading = ref(false)
const pending = ref(false)
const errorText = ref('')
const keyword = ref('')
const selectedId = ref<string>()

const sources: Array<{ value: TreeSource; label: string }> = [
  { value: 'library', label: '媒体库' },
  { value: 'dir', label: '目录' },
  { value: 'album', label: '相册' },
  { value: 'tag', label: '标签' },
  { value: 'person', label: '人物' },
  { value: 'storage', label: '存储' }
]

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

async function loadRoots(): Promise<void> {
  loading.value = true
  pending.value = false
  errorText.value = ''
  roots.value = []
  try {
    if (source.value === 'library') {
      const page = await treeApi.children('library')
      roots.value = page.items.map((node) => ({
        ...(node as TreeNode),
        // 库节点本身不展开子层，点击即加载该库时间轴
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
  if (source.value === 'dir' || source.value === 'storage') return
  loading.value = true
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

function select(node: TreeNode): void {
  selectedId.value = node.id
  emit('select', node)
}

function switchSource(value: TreeSource): void {
  source.value = value
  keyword.value = ''
  emit('sourceChange', value)
  void loadRoots()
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

onMounted(loadRoots)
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
        @clear="searchTree"
      />
      <el-button size="small" :icon="Refresh" :loading="loading" aria-label="刷新树" @click="loadRoots" />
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
    <TreeView :nodes="filteredRoots" :selected-id="selectedId" :loading="loading" @select="select" @expand="expand" @move="onMove" />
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
.tree-pending {
  font-size: 11px;
}
</style>