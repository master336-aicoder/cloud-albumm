<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Delete, Refresh } from '@element-plus/icons-vue'
import type { DuplicateGroup } from '@/api/types'
import { duplicateApi } from '@/api/modules/organize'
import { useAssetStore } from '@/stores/ui'
import { useLibraryStore } from '@/stores/library'
import { withToken } from '@/api/token'
import { errorMessage } from '@/utils/error'
import { formatBytes } from '@/utils/format'
import EmptyState from '@/components/common/EmptyState.vue'

const router = useRouter()
const assets = useAssetStore()
const library = useLibraryStore()

const groups = ref<DuplicateGroup[]>([])
const loading = ref(false)
const resolving = ref(false)
const libraryId = ref<number | undefined>(undefined)
const selected = reactive(new Set<number>())

const selectedSize = computed(() =>
  groups.value.reduce(
    (sum, group) => sum + group.copies.filter((copy) => selected.has(copy.id)).reduce((s, copy) => s + (copy.sizeBytes ?? 0), 0),
    0
  )
)

const identicalCount = computed(() => groups.value.filter((g) => g.reason === 'IDENTICAL').length)
const similarCount = computed(() => groups.value.filter((g) => g.reason === 'SIMILAR').length)
const reclaimTotal = computed(() => groups.value.reduce((sum, g) => sum + (g.reclaimBytes ?? 0), 0))

function thumb(id: number): string {
  return withToken(`/api/v1/assets/${id}/thumb?size=s`)
}

async function load(): Promise<void> {
  loading.value = true
  try {
    groups.value = await duplicateApi.list(libraryId.value)
    selected.clear()
    if (groups.value.length) {
      ElMessage.info(`发现 ${groups.value.length} 组重复/相似照片`)
    }
  } catch (error) {
    ElMessage.error(errorMessage(error, '加载重复照片失败'))
  } finally {
    loading.value = false
  }
}

function allSelected(group: DuplicateGroup): boolean {
  return group.copies.length > 0 && group.copies.every((copy) => selected.has(copy.id))
}

function toggleGroup(group: DuplicateGroup, checked: boolean): void {
  for (const copy of group.copies) {
    if (checked) selected.add(copy.id)
    else selected.delete(copy.id)
  }
}

function toggleCopy(id: number, checked: boolean): void {
  if (checked) selected.add(id)
  else selected.delete(id)
}

function openAsset(id: number): void {
  assets.setViewer([], id)
  void router.push({ name: 'viewer', params: { id } })
}

async function resolveSelected(): Promise<void> {
  if (!selected.size) {
    ElMessage.warning('请先勾选要删除的副本')
    return
  }
  try {
    await ElMessageBox.confirm(
      `将 ${selected.size} 个副本移入回收站（可恢复），每组主文件保留。确认继续？`,
      '删除重复副本',
      { type: 'warning', confirmButtonText: '删除副本' }
    )
  } catch {
    return
  }
  resolving.value = true
  try {
    const result = await duplicateApi.resolve([...selected])
    ElMessage.success(
      `已删除 ${result.deleted} 个副本，释放 ${formatBytes(result.reclaimBytes)}${result.skipped ? `，跳过 ${result.skipped} 个` : ''}`
    )
    await load()
  } catch (error) {
    ElMessage.error(errorMessage(error, '删除副本失败'))
  } finally {
    resolving.value = false
  }
}

onMounted(async () => {
  await library.load()
  await load()
})
</script>

<template>
  <div class="ca-page">
    <div class="ca-toolbar">
      <div>
        <h2 class="ca-page-title">重复照片</h2>
        <p class="ca-page-subtitle">
          按内容哈希与感知哈希（dHash）聚类 · 只建议不自动删除，勾选副本后可一键移入回收站
        </p>
      </div>
      <div class="spacer" />
      <el-select v-model="libraryId" clearable placeholder="全部媒体库" style="width: 180px" @change="load">
        <el-option v-for="item in library.libraries" :key="item.id" :label="item.name" :value="item.id" />
      </el-select>
      <el-button :icon="Refresh" :loading="loading" @click="load">重新聚类</el-button>
      <el-button type="danger" :icon="Delete" :loading="resolving" :disabled="!selected.size" @click="resolveSelected">
        删除所选{{ selected.size ? `（${selected.size} · ${formatBytes(selectedSize)}）` : '' }}
      </el-button>
    </div>

    <div class="ca-stat-grid" v-if="groups.length">
      <div class="ca-stat-card"><span>重复组</span><b>{{ groups.length }}</b></div>
      <div class="ca-stat-card"><span>完全重复</span><b>{{ identicalCount }}</b></div>
      <div class="ca-stat-card"><span>相似照片</span><b>{{ similarCount }}</b></div>
      <div class="ca-stat-card"><span>可回收空间</span><b>{{ formatBytes(reclaimTotal) }}</b></div>
      <div class="ca-stat-card"><span>已选副本</span><b>{{ selected.size }}</b></div>
    </div>

    <div v-loading="loading" class="group-list">
      <div v-for="(group, index) in groups" :key="`${group.reason}-${group.keeper.id}-${index}`" class="ca-card group-card">
        <div class="group-head">
          <el-tag :type="group.reason === 'IDENTICAL' ? 'danger' : 'warning'" size="small">
            {{ group.reason === 'IDENTICAL' ? '完全相同' : '相似照片' }}
          </el-tag>
          <span v-if="group.reason === 'SIMILAR'" class="ca-muted small">dHash 距离 {{ group.distance ?? '—' }}</span>
          <span class="ca-muted small">{{ group.copies.length }} 个副本</span>
          <span class="spacer" />
          <span class="ca-muted small">可回收 {{ formatBytes(group.reclaimBytes ?? 0) }}</span>
          <el-checkbox
            :model-value="allSelected(group)"
            :indeterminate="!allSelected(group) && group.copies.some((copy) => selected.has(copy.id))"
            @change="(value: boolean) => toggleGroup(group, value)"
          >
            全选副本
          </el-checkbox>
        </div>

        <div class="thumbs">
          <div class="thumb keeper" @click="openAsset(group.keeper.id)">
            <img :src="thumb(group.keeper.id)" alt="" loading="lazy" />
            <span class="badge keep">保留</span>
            <div class="path" :title="group.keeper.path">{{ group.keeper.path || `#${group.keeper.id}` }}</div>
          </div>
          <div
            v-for="copy in group.copies"
            :key="copy.id"
            class="thumb copy"
            :class="{ 'is-selected': selected.has(copy.id) }"
          >
            <img :src="thumb(copy.id)" alt="" loading="lazy" @click="openAsset(copy.id)" />
            <el-checkbox
              class="pick"
              :model-value="selected.has(copy.id)"
              @change="(value: boolean) => toggleCopy(copy.id, value)"
            />
            <span class="badge del">副本</span>
            <div class="path" :title="copy.path">{{ copy.path || `#${copy.id}` }}</div>
          </div>
        </div>
      </div>
    </div>

    <EmptyState
      v-if="!loading && !groups.length"
      title="没有发现重复照片"
      description="扫描完成后，相同内容或相似构图（dHash 距离 ≤ 6）的照片会出现在这里。"
      icon="🧹"
    />
  </div>
</template>

<style scoped>
.small {
  font-size: 11px;
}
.group-list {
  display: flex;
  flex-direction: column;
  gap: 14px;
  min-height: 120px;
}
.group-card {
  padding: 14px 16px;
}
.group-head {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  margin-bottom: 12px;
}
.spacer {
  flex: 1;
}
.thumbs {
  display: flex;
  gap: 10px;
  flex-wrap: wrap;
}
.thumb {
  position: relative;
  width: 148px;
  border: 1px solid var(--ca-border);
  border-radius: 10px;
  padding: 6px;
  background: var(--ca-surface);
  cursor: pointer;
  transition: border-color 0.15s ease;
}
.thumb img {
  width: 100%;
  height: 110px;
  object-fit: cover;
  border-radius: 6px;
  background: #eef0f5;
  display: block;
}
.thumb.is-selected {
  border-color: var(--ca-brand);
  box-shadow: 0 0 0 2px color-mix(in srgb, var(--ca-brand) 18%, transparent);
}
.thumb.keeper {
  border-color: var(--ca-success);
}
.badge {
  position: absolute;
  top: 10px;
  left: 10px;
  padding: 1px 7px;
  border-radius: 999px;
  font-size: 10px;
  color: #fff;
}
.badge.keep {
  background: var(--ca-success);
}
.badge.del {
  background: var(--ca-danger);
}
.pick {
  position: absolute;
  top: 8px;
  right: 8px;
  padding: 2px 6px;
  border-radius: 6px;
  background: rgba(255, 255, 255, 0.9);
}
.path {
  margin-top: 6px;
  font-size: 10px;
  color: var(--ca-muted);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
</style>