<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Delete, Download, Picture, Refresh, Select, Star, UploadFilled, Collection, PriceTag } from '@element-plus/icons-vue'
import type { TimelineItem } from '@/api/types'
import { assetApi, libraryApi } from '@/api/modules/library'
import { downloadFile } from '@/api/http'
import { contractHint, errorMessage, isContractPending } from '@/utils/error'
import { useAuthStore } from '@/stores/auth'
import { useLibraryStore } from '@/stores/library'
import { useAssetStore, useUiStore } from '@/stores/ui'
import { useTaskStore } from '@/stores/task'
import PhotoGrid from '@/components/media/PhotoGrid.vue'
import EmptyState from '@/components/common/EmptyState.vue'
import SkeletonGrid from '@/components/common/SkeletonGrid.vue'
import AlbumPickerDialog from '@/components/organize/AlbumPickerDialog.vue'
import TagPickerDialog from '@/components/organize/TagPickerDialog.vue'
import { formatBytes, groupByMonth } from '@/utils/format'

const router = useRouter()
const auth = useAuthStore()
const library = useLibraryStore()
const task = useTaskStore()
const ui = useUiStore()
const assets = useAssetStore()

const items = ref<TimelineItem[]>([])
const cursor = ref<string | null>(null)
const hasMore = ref(true)
const loading = ref(false)
const initialized = ref(false)
const mode = ref<'timeline' | 'unknown'>('timeline')
const selectMode = ref(false)
const batchBusy = ref(false)
const sentinel = ref<HTMLElement | null>(null)
const albumDialog = ref(false)
const tagDialog = ref(false)
let observer: IntersectionObserver | null = null

const groups = computed(() => groupByMonth(items.value))
const selectedIds = computed(() => assets.selection)
const selectedCount = computed(() => selectedIds.value.length)
const allSelected = computed(() => items.value.length > 0 && selectedIds.value.length === items.value.length)

function scrollKey(): string {
  return `ca.timeline.scroll.${library.currentId ?? 0}.${mode.value}`
}

function mainScroller(): HTMLElement | null {
  return document.querySelector('.app-main') as HTMLElement | null
}

async function loadMore(): Promise<void> {
  if (loading.value || !hasMore.value || !library.currentId) return
  loading.value = true
  try {
    if (mode.value === 'unknown') {
      if (items.value.length === 0) items.value = await libraryApi.unknownTimeline(library.currentId, 200)
      hasMore.value = false
      return
    }
    const page = await libraryApi.timeline(library.currentId, cursor.value, 60)
    items.value = [...items.value, ...page.items]
    cursor.value = page.nextCursor
    hasMore.value = page.hasMore
  } catch (error) {
    ElMessage.error(errorMessage(error, '加载时间轴失败'))
    hasMore.value = false
  } finally {
    loading.value = false
    initialized.value = true
    await nextTick()
    if (observer && sentinel.value) {
      observer.disconnect()
      observer.observe(sentinel.value)
    }
  }
}

async function reload(): Promise<void> {
  items.value = []
  cursor.value = null
  hasMore.value = true
  initialized.value = false
  assets.clear()
  await loadMore()
  const saved = Number(sessionStorage.getItem(scrollKey()) ?? 0)
  if (saved > 0) {
    await nextTick()
    const scroller = mainScroller()
    if (scroller) scroller.scrollTop = saved
  }
}

async function scan(): Promise<void> {
  if (!library.currentId) return
  try {
    const result = await libraryApi.scan(library.currentId)
    ElMessage.success(`扫描任务已提交 #${result.taskId}`)
    await task.load()
    window.setTimeout(async () => {
      await library.load()
      await reload()
    }, 4000)
  } catch (error) {
    ElMessage.error(errorMessage(error, '提交扫描失败'))
  }
}

function open(item: TimelineItem): void {
  if (selectMode.value) {
    assets.toggle(item.id)
    return
  }
  const scroller = mainScroller()
  if (scroller) sessionStorage.setItem(scrollKey(), String(scroller.scrollTop))
  assets.setViewer(items.value, item.id)
  void router.push({ name: 'viewer', params: { id: item.id } })
}

function toggle(id: number): void {
  assets.toggle(id)
}

function toggleSelectMode(): void {
  selectMode.value = !selectMode.value
  if (!selectMode.value) assets.clear()
}

function selectAll(): void {
  if (allSelected.value) assets.clear()
  else assets.selectMany(items.value.map((item) => item.id))
}

function openUpload(): void {
  ui.openUploadDrawer()
}

async function runBatch(
  action: string,
  extra: Record<string, unknown> = {},
  fallback?: (ids: number[]) => Promise<void>
): Promise<void> {
  if (!selectedIds.value.length) return
  batchBusy.value = true
  const ids = [...selectedIds.value]
  try {
    await assetApi.batch({ action, assetIds: ids, ...extra })
    ElMessage.success('批量操作已完成')
    applyLocal(action, ids)
    assets.clear()
  } catch (error) {
    if (isContractPending(error)) {
      ElMessage.warning(contractHint(error, '§7.3 API-LIB-15') ?? '批量接口尚未上线')
      if (fallback) await fallback(ids)
    } else {
      ElMessage.error(errorMessage(error, '批量操作失败'))
    }
  } finally {
    batchBusy.value = false
  }
}

function applyLocal(action: string, ids: number[]): void {
  if (action === 'FAVORITE' || action === 'UNFAVORITE') {
    items.value = items.value.map((item) =>
      ids.includes(item.id) ? { ...item, fav: action === 'FAVORITE' } : item
    )
  }
  if (action === 'DELETE') {
    items.value = items.value.filter((item) => !ids.includes(item.id))
  }
}

async function removeSelected(): Promise<void> {
  await ElMessageBox.confirm(`确认删除选中的 ${selectedCount.value} 张照片？索引将进入回收站，原件不会被改写。`, '删除确认', {
    type: 'warning',
    confirmButtonText: '删除',
    cancelButtonText: '取消'
  })
  await runBatch('DELETE', {}, async (ids) => {
    for (const id of ids) {
      try {
        await assetApi.remove(id)
      } catch {
        // 逐条删除，失败项保留
      }
    }
    applyLocal('DELETE', ids)
    assets.clear()
    ElMessage.success('已删除索引记录')
  })
}

function downloadSelected(): void {
  if (!selectedIds.value.length) return
  downloadFile(`/api/v1/assets:zip?ids=${selectedIds.value.join(',')}`)
  ElMessage.info('已请求 ZIP 导出；若后端契约未上线会返回错误。')
}

function albumDone(): void {
  albumDialog.value = false
  assets.clear()
}

function tagDone(): void {
  tagDialog.value = false
  assets.clear()
}

function onLibraryChange(value: number): void {
  library.select(value)
  void library.loadStats(value)
}

watch(() => library.currentId, async (id) => {
  if (id) {
    await library.loadStats(id)
    await reload()
  }
})

watch(mode, async () => {
  assets.clear()
  await reload()
})

onMounted(async () => {
  if (!library.libraries.length) await library.load()
  if (library.currentId) {
    await library.loadStats(library.currentId)
    await reload()
  } else {
    initialized.value = true
  }
  observer = new IntersectionObserver(
    (entries) => {
      if (entries.some((entry) => entry.isIntersecting)) void loadMore()
    },
    { rootMargin: '1200px' }
  )
  if (sentinel.value) observer.observe(sentinel.value)
})

onBeforeUnmount(() => {
  observer?.disconnect()
  const scroller = mainScroller()
  if (scroller && library.currentId) sessionStorage.setItem(scrollKey(), String(scroller.scrollTop))
})
</script>

<template>
  <div class="ca-page timeline-page">
    <div class="ca-toolbar">
      <div class="title-block">
        <h2 class="ca-page-title">时间轴</h2>
        <p class="ca-page-subtitle">
          {{ library.current ? `${library.current.name} · ${library.current.assetCount.toLocaleString()} 项 · ${formatBytes(library.current.totalBytes)}` : '尚未创建媒体库' }}
        </p>
      </div>
      <div class="spacer" />
      <el-select
        :model-value="library.currentId ?? undefined"
        placeholder="选择媒体库"
        style="width: 180px"
        size="default"
        @change="onLibraryChange"
      >
        <el-option v-for="item in library.libraries" :key="item.id" :label="item.name" :value="item.id" />
      </el-select>
      <el-radio-group :model-value="mode" size="small" @change="mode = $event as 'timeline' | 'unknown'">
        <el-radio-button value="timeline">按时间</el-radio-button>
        <el-radio-button value="unknown">未知时间</el-radio-button>
      </el-radio-group>
      <el-radio-group :model-value="ui.density" size="small" @change="ui.setDensity($event as 'comfortable' | 'compact')">
        <el-radio-button value="comfortable">舒适</el-radio-button>
        <el-radio-button value="compact">紧凑</el-radio-button>
      </el-radio-group>
      <el-button :icon="Select" size="small" :type="selectMode ? 'primary' : 'default'" @click="toggleSelectMode">
        {{ selectMode ? '退出多选' : '多选' }}
      </el-button>
      <el-button :icon="Refresh" :loading="loading" size="small" @click="reload">刷新</el-button>
      <el-button v-if="auth.can('UPLOAD')" :icon="UploadFilled" type="primary" size="small" @click="openUpload">上传</el-button>
      <el-button v-if="auth.can('UPLOAD')" size="small" @click="scan">扫描</el-button>
    </div>

    <div v-if="selectMode" class="select-hint ca-muted">
      多选模式：点击照片勾选；已选 {{ selectedCount }} 项
      <el-button link type="primary" size="small" @click="selectAll">{{ allSelected ? '取消全选' : '全选本页' }}</el-button>
    </div>

    <div v-if="!initialized" class="ca-card">
      <SkeletonGrid :rows="12" />
    </div>

    <div v-else-if="!library.libraries.length" class="ca-card">
      <EmptyState
        title="还没有媒体库"
        description="先创建媒体库并挂载存储后端，再触发扫描。"
        icon="🗂️"
      >
        <el-button type="primary" @click="router.push('/settings/libraries')">去创建媒体库</el-button>
        <el-button @click="router.push('/settings/storage')">添加存储后端</el-button>
      </EmptyState>
    </div>

    <div v-else-if="items.length === 0" class="ca-card">
      <EmptyState
        :title="mode === 'unknown' ? '没有未知时间的资产' : '还没有可浏览的照片'"
        :description="mode === 'unknown' ? '所有资产都已识别拍摄时间。' : '挂载目录后触发扫描，缩略图与时间轴会自动生成。'"
        icon="📷"
      >
        <el-button v-if="auth.can('UPLOAD')" type="primary" @click="scan">立即扫描</el-button>
      </EmptyState>
    </div>

    <template v-else>
      <section v-for="group in groups" :key="group.key" class="month-block">
        <div class="ca-sticky-month">
          {{ group.label }}
          <small>{{ group.items.length }} 项</small>
        </div>
        <PhotoGrid
          :items="group.items"
          :selectable="selectMode"
          :selected-ids="selectedIds"
          @open="open"
          @toggle="toggle"
        />
      </section>
      <div ref="sentinel" class="load-more">
        <el-button v-if="loading" text loading>加载中…</el-button>
        <span v-else-if="!hasMore" class="ca-muted">已经到底了</span>
        <el-button v-else text @click="loadMore">加载更多</el-button>
      </div>
    </template>

    <div v-if="selectedCount > 0" class="ca-selection-bar" role="toolbar" aria-label="批量操作">
      <span class="count">已选 {{ selectedCount }} 项</span>
      <el-button text size="small" :icon="Star" :loading="batchBusy" @click="runBatch('FAVORITE')">收藏</el-button>
      <el-button text size="small" :loading="batchBusy" @click="runBatch('UNFAVORITE')">取消收藏</el-button>
      <el-button text size="small" :icon="Collection" :loading="batchBusy" @click="albumDialog = true">加入相册</el-button>
      <el-button text size="small" :icon="PriceTag" :loading="batchBusy" @click="tagDialog = true">打标签</el-button>
      <el-button text size="small" :icon="Download" @click="downloadSelected">ZIP 导出</el-button>
      <el-button v-if="auth.can('DELETE_ASSET')" text size="small" :icon="Delete" :loading="batchBusy" @click="removeSelected">删除</el-button>
      <el-button text size="small" @click="assets.clear()">取消</el-button>
    </div>

    <AlbumPickerDialog v-model="albumDialog" :asset-ids="selectedIds" @done="albumDone" />
    <TagPickerDialog v-model="tagDialog" :asset-ids="selectedIds" @done="tagDone" />
  </div>
</template>

<style scoped>
.timeline-page {
  padding-bottom: 84px;
}
.title-block {
  min-width: 200px;
}
.title-block .ca-page-subtitle {
  margin-bottom: 0;
}
.select-hint {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12px;
  margin: -6px 0 12px;
}
.month-block {
  margin-bottom: 24px;
}
.load-more {
  display: grid;
  place-items: center;
  padding: 18px 0 40px;
  color: var(--ca-muted);
}
@media (max-width: 767px) {
  .title-block {
    width: 100%;
  }
  .ca-toolbar :deep(.el-select) {
    width: 100% !important;
  }
}
</style>