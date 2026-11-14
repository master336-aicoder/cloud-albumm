<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { ArrowLeft, Delete, Edit, Refresh, Share, Star } from '@element-plus/icons-vue'
import type { Album, TimelineItem } from '@/api/types'
import { albumApi } from '@/api/modules/organize'
import { useAssetStore } from '@/stores/ui'
import { useAuthStore } from '@/stores/auth'
import PhotoGrid from '@/components/media/PhotoGrid.vue'
import EmptyState from '@/components/common/EmptyState.vue'
import SkeletonGrid from '@/components/common/SkeletonGrid.vue'
import AlbumDialog from '@/components/album/AlbumDialog.vue'
import { contractHint, errorMessage, isContractPending } from '@/utils/error'
import { formatDate } from '@/utils/format'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const assets = useAssetStore()

const album = ref<Album | null>(null)
const items = ref<TimelineItem[]>([])
const page = ref(1)
const size = ref(60)
const total = ref(0)
const hasMore = ref(false)
const loading = ref(true)
const loadingMore = ref(false)
const pending = ref(false)
const errorText = ref('')
const dialog = ref(false)
const manageMode = ref(false)
const removing = ref(false)

const albumId = computed(() => Number(route.params.id))
const selectedIds = computed(() => assets.selection)
const selectedCount = computed(() => selectedIds.value.length)

async function loadAlbum(): Promise<void> {
  try {
    album.value = await albumApi.get(albumId.value)
  } catch (error) {
    if (isContractPending(error)) {
      pending.value = true
      errorText.value = contractHint(error, '§7.4 API-ORG-01/02') ?? ''
    } else {
      errorText.value = errorMessage(error)
    }
  }
}

async function loadAssets(reset = false): Promise<void> {
  if (reset) {
    page.value = 1
    items.value = []
    loading.value = true
  } else {
    loadingMore.value = true
  }
  try {
    const result = await albumApi.assets(albumId.value, { page: page.value, size: size.value, sort: 'taken_desc' })
    items.value = reset ? result.items : [...items.value, ...result.items]
    total.value = result.total
    hasMore.value = result.hasMore
  } catch (error) {
    if (isContractPending(error)) {
      pending.value = true
      errorText.value = contractHint(error, '§7.4 API-ORG-03') ?? ''
    } else if (!items.value.length) {
      errorText.value = errorMessage(error)
    }
  } finally {
    loading.value = false
    loadingMore.value = false
  }
}

async function loadMore(): Promise<void> {
  if (!hasMore.value || loadingMore.value) return
  page.value += 1
  await loadAssets(false)
}

function open(item: TimelineItem): void {
  if (manageMode.value) {
    assets.toggle(item.id)
    return
  }
  assets.setViewer(items.value, item.id)
  void router.push({ name: 'viewer', params: { id: item.id } })
}

function toggle(id: number): void {
  assets.toggle(id)
}

function onSaved(updated: Album): void {
  album.value = updated
}

function createShare(): void {
  void router.push({ name: 'shares', query: { create: '1', scope: 'ALBUM', targetId: String(albumId.value) } })
}

async function removeSelected(): Promise<void> {
  if (!selectedCount.value) return
  await ElMessageBox.confirm(`确认将选中的 ${selectedCount.value} 项移出相册？资产本身不会被删除。`, '移出相册', {
    type: 'warning'
  })
  removing.value = true
  let success = 0
  for (const id of selectedIds.value) {
    try {
      await albumApi.removeAsset(albumId.value, id)
      success += 1
    } catch {
      // 单条失败不影响其他
    }
  }
  removing.value = false
  if (success) {
    items.value = items.value.filter((item) => !selectedIds.value.includes(item.id))
    total.value = Math.max(0, total.value - success)
    assets.clear()
    ElMessage.success(`已移出 ${success} 项`)
  } else {
    ElMessage.error('移出失败，后端接口可能尚未上线')
  }
}

watch(albumId, async () => {
  assets.clear()
  await loadAlbum()
  await loadAssets(true)
})

onMounted(async () => {
  await Promise.all([loadAlbum(), loadAssets(true)])
})
</script>

<template>
  <div class="ca-page">
    <div class="ca-toolbar">
      <el-button text :icon="ArrowLeft" @click="router.back()">返回</el-button>
      <div class="title-block">
        <h2 class="ca-page-title">{{ album?.name ?? '相册详情' }}</h2>
        <p class="ca-page-subtitle">
          {{ album?.isSmart ? '智能相册 · 动态查询' : '手动相册' }} · {{ total }} 项
          <span v-if="album?.createdAt"> · 创建于 {{ formatDate(album.createdAt) }}</span>
        </p>
      </div>
      <div class="spacer" />
      <el-button :icon="Refresh" :loading="loading" @click="loadAssets(true)">刷新</el-button>
      <el-button v-if="auth.can('MANAGE_ALBUM')" :icon="Edit" @click="dialog = true">编辑</el-button>
      <el-button v-if="auth.can('CREATE_SHARE')" :icon="Share" type="primary" @click="createShare">分享相册</el-button>
      <el-button v-if="!album?.isSmart && auth.can('MANAGE_ALBUM')" :type="manageMode ? 'primary' : 'default'" @click="manageMode = !manageMode; assets.clear()">
        {{ manageMode ? '退出管理' : '管理条目' }}
      </el-button>
    </div>

    <div v-if="album?.description" class="album-desc ca-card">{{ album.description }}</div>

    <div v-if="loading" class="ca-card">
      <SkeletonGrid :rows="12" />
    </div>

    <div v-else-if="!items.length" class="ca-card">
      <EmptyState
        :title="pending ? '相册条目接口待接入' : '相册还是空的'"
        :description="pending ? errorText : '在时间轴中多选照片，使用「加入相册」批量添加。'"
        icon="🖼️"
        :pending="pending"
        :error="pending ? errorText : ''"
        @retry="loadAssets(true)"
      >
        <el-button v-if="!pending" type="primary" @click="router.push('/')">去时间轴挑选</el-button>
      </EmptyState>
    </div>

    <template v-else>
      <PhotoGrid :items="items" :selectable="manageMode" :selected-ids="selectedIds" @open="open" @toggle="toggle" />
      <div class="load-more">
        <el-button v-if="hasMore" text :loading="loadingMore" @click="loadMore">加载更多</el-button>
        <span v-else class="ca-muted">已加载全部 {{ total }} 项</span>
      </div>
    </template>

    <div v-if="selectedCount > 0" class="ca-selection-bar">
      <span class="count">已选 {{ selectedCount }} 项</span>
      <el-button text size="small" :icon="Delete" :loading="removing" @click="removeSelected">移出相册</el-button>
      <el-button text size="small" @click="assets.clear()">取消</el-button>
    </div>

    <AlbumDialog v-model="dialog" :album="album" @saved="onSaved" />
  </div>
</template>

<style scoped>
.title-block {
  min-width: 220px;
}
.title-block .ca-page-subtitle {
  margin-bottom: 0;
}
.spacer {
  flex: 1;
}
.album-desc {
  margin-bottom: 16px;
  font-size: 13px;
  color: #475569;
  line-height: 1.7;
  white-space: pre-wrap;
}
.load-more {
  display: grid;
  place-items: center;
  padding: 18px 0 40px;
  color: var(--ca-muted);
}
</style>