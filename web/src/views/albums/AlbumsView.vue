<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Collection, Plus, Refresh, Search } from '@element-plus/icons-vue'
import type { Album } from '@/api/types'
import { albumApi } from '@/api/modules/organize'
import { withToken } from '@/api/token'
import { useLibraryStore } from '@/stores/library'
import { useAuthStore } from '@/stores/auth'
import AlbumDialog from '@/components/album/AlbumDialog.vue'
import EmptyState from '@/components/common/EmptyState.vue'
import { contractHint, errorMessage, isContractPending } from '@/utils/error'
import { formatDate } from '@/utils/format'

const router = useRouter()
const library = useLibraryStore()
const auth = useAuthStore()

const albums = ref<Album[]>([])
const loading = ref(false)
const pending = ref(false)
const errorText = ref('')
const keyword = ref('')
const dialog = ref(false)
const editing = ref<Album | null>(null)
const libraryFilter = ref<number | null>(null)

const filtered = computed(() => {
  const q = keyword.value.trim().toLowerCase()
  return albums.value.filter((item) => (!q || item.name.toLowerCase().includes(q)) && (!libraryFilter.value || item.libraryId === libraryFilter.value))
})

const roots = computed(() => filtered.value.filter((item) => !item.parentId))
const childrenOf = (id: number) => filtered.value.filter((item) => item.parentId === id)

async function load(): Promise<void> {
  loading.value = true
  pending.value = false
  errorText.value = ''
  try {
    const page = await albumApi.list({ libraryId: library.currentId ?? undefined, size: 200 })
    albums.value = page.items
  } catch (error) {
    if (isContractPending(error)) {
      pending.value = true
      errorText.value = contractHint(error, '§7.4 API-ORG-01/02') ?? ''
    } else {
      errorText.value = errorMessage(error)
    }
  } finally {
    loading.value = false
  }
}

function openCreate(): void {
  editing.value = null
  dialog.value = true
}

function openEdit(album: Album): void {
  editing.value = album
  dialog.value = true
}

function onSaved(album: Album): void {
  const index = albums.value.findIndex((item) => item.id === album.id)
  if (index >= 0) albums.value.splice(index, 1, album)
  else albums.value.unshift(album)
}

async function remove(album: Album): Promise<void> {
  try {
    await ElMessageBox.confirm(`删除相册「${album.name}」？仅解除相册条目，不会删除资产。`, '删除相册', { type: 'warning' })
    await albumApi.remove(album.id)
    albums.value = albums.value.filter((item) => item.id !== album.id)
    ElMessage.success('相册已删除')
  } catch (error) {
    if (error === 'cancel' || error === 'close') return
    if (isContractPending(error)) ElMessage.warning(contractHint(error, '§7.4 API-ORG-01/02') ?? '')
    else ElMessage.error(errorMessage(error))
  }
}

function openAlbum(album: Album): void {
  void router.push({ name: 'album-detail', params: { id: album.id } })
}

onMounted(async () => {
  if (!library.libraries.length) await library.load()
  await load()
})

watch(() => library.currentId, () => void load())
</script>

<template>
  <div class="ca-page">
    <div class="ca-toolbar">
      <div>
        <h2 class="ca-page-title">相册</h2>
        <p class="ca-page-subtitle">手动相册、智能相册与嵌套相册集 · 共 {{ albums.length }} 个</p>
      </div>
      <div class="spacer" />
      <el-input v-model="keyword" placeholder="搜索相册名称" clearable :prefix-icon="Search" style="width: 200px" />
      <el-select v-model="libraryFilter" placeholder="全部媒体库" clearable style="width: 160px">
        <el-option v-for="item in library.libraries" :key="item.id" :label="item.name" :value="item.id" />
      </el-select>
      <el-button :icon="Refresh" :loading="loading" @click="load">刷新</el-button>
      <el-button v-if="auth.can('MANAGE_ALBUM')" type="primary" :icon="Plus" @click="openCreate">新建相册</el-button>
    </div>

    <div v-if="loading" class="ca-card">
      <el-skeleton :rows="6" animated />
    </div>

    <div v-else-if="pending" class="ca-card">
      <EmptyState
        title="相册接口待接入"
        :description="errorText"
        icon="🗂️"
        pending
        :error="errorText"
        @retry="load"
      />
    </div>

    <div v-else-if="!filtered.length" class="ca-card">
      <EmptyState title="还没有相册" description="创建手动相册收藏照片，或用规则生成智能相册。" icon="🗂️">
        <el-button v-if="auth.can('MANAGE_ALBUM')" type="primary" @click="openCreate">新建相册</el-button>
      </EmptyState>
    </div>

    <div v-else class="album-grid">
      <template v-for="album in roots" :key="album.id">
        <article class="album-card ca-card" tabindex="0" @click="openAlbum(album)" @keydown.enter="openAlbum(album)">
          <div class="album-cover">
            <img v-if="album.coverUrl" :src="withToken(album.coverUrl)" :alt="album.name" loading="lazy" />
            <div v-else class="cover-placeholder"><el-icon :size="30"><Collection /></el-icon></div>
            <span v-if="album.isSmart" class="album-badge">智能</span>
          </div>
          <div class="album-body">
            <div class="album-title-row">
              <h3>{{ album.name }}</h3>
              <el-dropdown trigger="click" @click.stop>
                <el-button text size="small">⋯</el-button>
                <template #dropdown>
                  <el-dropdown-menu>
                    <el-dropdown-item @click="openEdit(album)">编辑</el-dropdown-item>
                    <el-dropdown-item divided @click="remove(album)">删除</el-dropdown-item>
                  </el-dropdown-menu>
                </template>
              </el-dropdown>
            </div>
            <p class="album-desc">{{ album.description || '暂无描述' }}</p>
            <div class="album-meta">
              <span>{{ album.assetCount }} 项</span>
              <span v-if="album.createdAt">{{ formatDate(album.createdAt) }}</span>
            </div>
          </div>
        </article>

        <article
          v-for="child in childrenOf(album.id)"
          :key="child.id"
          class="album-card ca-card child"
          tabindex="0"
          @click="openAlbum(child)"
          @keydown.enter="openAlbum(child)"
        >
          <div class="album-cover">
            <img v-if="child.coverUrl" :src="withToken(child.coverUrl)" :alt="child.name" loading="lazy" />
            <div v-else class="cover-placeholder"><el-icon :size="28"><Collection /></el-icon></div>
            <span class="album-badge parent">子相册</span>
          </div>
          <div class="album-body">
            <h3>{{ child.name }}</h3>
            <p class="album-desc">{{ child.description || '暂无描述' }}</p>
            <div class="album-meta"><span>{{ child.assetCount }} 项</span></div>
          </div>
        </article>
      </template>
    </div>

    <AlbumDialog v-model="dialog" :album="editing" :library-id="library.currentId" @saved="onSaved" />
  </div>
</template>

<style scoped>
.album-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(240px, 1fr));
  gap: 14px;
}
.album-card {
  padding: 0;
  overflow: hidden;
  cursor: pointer;
  transition: transform 0.16s ease, box-shadow 0.16s ease;
}
.album-card:hover,
.album-card:focus-visible {
  transform: translateY(-2px);
  box-shadow: var(--ca-shadow);
}
.album-card.child {
  margin-left: 16px;
  border-style: dashed;
}
.album-cover {
  position: relative;
  aspect-ratio: 16 / 10;
  background: #eef2ff;
  display: grid;
  place-items: center;
}
.album-cover img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}
.cover-placeholder {
  color: #a5b4fc;
}
.album-badge {
  position: absolute;
  top: 8px;
  left: 8px;
  padding: 2px 8px;
  border-radius: 999px;
  background: rgba(79, 70, 229, 0.9);
  color: #fff;
  font-size: 10px;
}
.album-badge.parent {
  background: rgba(15, 23, 42, 0.7);
}
.album-body {
  padding: 12px 14px 14px;
}
.album-title-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 6px;
}
h3 {
  margin: 0;
  font-size: 14px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.album-desc {
  margin: 5px 0 8px;
  font-size: 12px;
  color: var(--ca-muted);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.album-meta {
  display: flex;
  gap: 12px;
  font-size: 11px;
  color: #94a3b8;
}
</style>