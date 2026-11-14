<script setup lang="ts">
import { onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Delete, FolderOpened, Refresh, Search, Star } from '@element-plus/icons-vue'
import type { SearchParams, SearchSuggest, TimelineItem } from '@/api/types'
import { searchApi } from '@/api/modules/search'
import { useLibraryStore } from '@/stores/library'
import { useAssetStore } from '@/stores/ui'
import PhotoGrid from '@/components/media/PhotoGrid.vue'
import EmptyState from '@/components/common/EmptyState.vue'
import SkeletonGrid from '@/components/common/SkeletonGrid.vue'
import { errorMessage } from '@/utils/error'

interface SavedSearch {
  name: string
  filters: Record<string, string>
}

const HISTORY_KEY = 'ca.search.history'
const SAVED_KEY = 'ca.search.saved'

const route = useRoute()
const router = useRouter()
const library = useLibraryStore()
const assets = useAssetStore()

const filters = reactive({
  libraryId: null as number | null,
  camera: '',
  lens: '',
  city: '',
  country: '',
  type: '',
  fav: false,
  personId: undefined as number | undefined,
  tagIds: '',
  range: [] as string[]
})
const keyword = ref(typeof route.query.q === 'string' ? route.query.q : '')
const sort = ref('taken_desc')
const showFilters = ref(false)
const items = ref<TimelineItem[]>([])
const total = ref(0)
const page = ref(1)
const size = ref(60)
const hasMore = ref(false)
const loading = ref(false)
const searched = ref(false)
const errorText = ref('')
const suggest = ref<SearchSuggest>({ cameras: [], cities: [], tags: [], people: [] })
const history = ref<string[]>(readJson<string[]>(HISTORY_KEY, []))
const saved = ref<SavedSearch[]>(readJson<SavedSearch[]>(SAVED_KEY, []))
const suggestVisible = ref(false)
let suggestTimer: number | undefined

function readJson<T>(key: string, fallback: T): T {
  try {
    const raw = localStorage.getItem(key)
    return raw ? (JSON.parse(raw) as T) : fallback
  } catch {
    return fallback
  }
}

function buildParams(): SearchParams {
  const params: SearchParams = {
    q: keyword.value.trim() || undefined,
    libraryId: filters.libraryId ?? undefined,
    camera: filters.camera || undefined,
    lens: filters.lens || undefined,
    city: filters.city || undefined,
    country: filters.country || undefined,
    type: filters.type || undefined,
    fav: filters.fav || undefined,
    personId: filters.personId || undefined,
    sort: sort.value,
    page: page.value,
    size: size.value
  }
  if (filters.range?.length === 2) {
    params.from = filters.range[0]
    params.to = filters.range[1]
  }
  const tagIds = filters.tagIds
    .split(/[,，\s]+/)
    .map((item) => Number(item.trim()))
    .filter((item) => Number.isFinite(item) && item > 0)
  if (tagIds.length) params.tagId = tagIds
  return params
}

async function run(reset = true): Promise<void> {
  if (reset) {
    page.value = 1
    items.value = []
    searched.value = true
    errorText.value = ''
    suggestVisible.value = false
  }
  loading.value = true
  try {
    const result = await searchApi.search(buildParams())
    items.value = reset ? result.items : [...items.value, ...result.items]
    total.value = result.total
    hasMore.value = result.hasMore
    if (reset) {
      recordHistory()
      void router.replace({ query: keyword.value.trim() ? { q: keyword.value.trim() } : {} })
    }
  } catch (error) {
    errorText.value = errorMessage(error, '检索失败')
    hasMore.value = false
  } finally {
    loading.value = false
  }
}

function recordHistory(): void {
  const q = keyword.value.trim()
  if (!q) return
  history.value = [q, ...history.value.filter((item) => item !== q)].slice(0, 10)
  localStorage.setItem(HISTORY_KEY, JSON.stringify(history.value))
}

function loadMore(): void {
  if (!hasMore.value || loading.value) return
  page.value += 1
  void run(false)
}

function open(item: TimelineItem): void {
  assets.setViewer(items.value, item.id)
  void router.push({ name: 'viewer', params: { id: item.id } })
}

function applyHistory(value: string): void {
  keyword.value = value
  void run(true)
}

function clearHistory(): void {
  history.value = []
  localStorage.removeItem(HISTORY_KEY)
}

async function saveSearch(): Promise<void> {
  try {
    const { value } = await ElMessageBox.prompt('给这组搜索条件命名', '保存搜索', {
      confirmButtonText: '保存',
      cancelButtonText: '取消',
      inputPattern: /^.{1,40}$/,
      inputErrorMessage: '名称长度需为 1–40'
    })
    const entry: SavedSearch = {
      name: value.trim(),
      filters: {
        q: keyword.value,
        libraryId: filters.libraryId ? String(filters.libraryId) : '',
        camera: filters.camera,
        lens: filters.lens,
        city: filters.city,
        country: filters.country,
        type: filters.type,
        fav: filters.fav ? '1' : '',
        personId: filters.personId ? String(filters.personId) : '',
        tagIds: filters.tagIds,
        range: (filters.range ?? []).join('|'),
        sort: sort.value
      }
    }
    saved.value = [entry, ...saved.value.filter((item) => item.name !== entry.name)].slice(0, 20)
    localStorage.setItem(SAVED_KEY, JSON.stringify(saved.value))
    ElMessage.success('已保存搜索')
  } catch {
    // 取消
  }
}

function applySaved(entry: SavedSearch): void {
  const f = entry.filters
  keyword.value = f.q ?? ''
  filters.libraryId = f.libraryId ? Number(f.libraryId) : null
  filters.camera = f.camera ?? ''
  filters.lens = f.lens ?? ''
  filters.city = f.city ?? ''
  filters.country = f.country ?? ''
  filters.type = f.type ?? ''
  filters.fav = f.fav === '1'
  filters.personId = f.personId ? Number(f.personId) : undefined
  filters.tagIds = f.tagIds ?? ''
  filters.range = f.range ? f.range.split('|').filter(Boolean) : []
  sort.value = f.sort || 'taken_desc'
  void run(true)
}

function removeSaved(index: number): void {
  saved.value.splice(index, 1)
  localStorage.setItem(SAVED_KEY, JSON.stringify(saved.value))
}

function resetFilters(): void {
  filters.libraryId = null
  filters.camera = ''
  filters.lens = ''
  filters.city = ''
  filters.country = ''
  filters.type = ''
  filters.fav = false
  filters.personId = undefined
  filters.tagIds = ''
  filters.range = []
  sort.value = 'taken_desc'
}

function onQueryInput(): void {
  suggestVisible.value = Boolean(keyword.value.trim())
  if (suggestTimer) window.clearTimeout(suggestTimer)
  suggestTimer = window.setTimeout(async () => {
    if (!keyword.value.trim()) {
      suggest.value = { cameras: [], cities: [], tags: [], people: [] }
      return
    }
    try {
      suggest.value = await searchApi.suggest(keyword.value.trim())
    } catch {
      suggest.value = { cameras: [], cities: [], tags: [], people: [] }
    }
  }, 300)
}

function pickCamera(value: string): void {
  filters.camera = value
  suggestVisible.value = false
  void run(true)
}

function pickCity(value: string): void {
  filters.city = value
  suggestVisible.value = false
  void run(true)
}

function appendKeyword(value: string): void {
  keyword.value = `${keyword.value} ${value}`.trim()
  suggestVisible.value = false
}

const cameraSuggest = (_query: string, callback: (items: Array<{ value: string }>) => void) => {
  callback(suggest.value.cameras.map((value) => ({ value })))
}
const citySuggest = (_query: string, callback: (items: Array<{ value: string }>) => void) => {
  callback(suggest.value.cities.map((value) => ({ value })))
}

onMounted(async () => {
  if (!library.libraries.length) await library.load()
  if (keyword.value) await run(true)
})
</script>

<template>
  <div class="ca-page">
    <div class="search-hero">
      <h2 class="ca-page-title">搜索</h2>
      <p class="ca-page-subtitle">文件名、描述、相机、镜头、城市、标签与人物；支持结构化语法。</p>
      <div class="search-input-wrap">
        <el-input
          v-model="keyword"
          size="large"
          placeholder="例如：京都 2024-10 ext:jpg camera:sony"
          clearable
          :prefix-icon="Search"
          @input="onQueryInput"
          @focus="suggestVisible = Boolean(keyword)"
          @keyup.enter="run(true)"
        >
          <template #append>
            <el-button :icon="Search" :loading="loading" @click="run(true)">搜索</el-button>
          </template>
        </el-input>

        <div v-if="suggestVisible" class="suggest-panel">
          <div v-if="suggest.cameras.length" class="suggest-group">
            <span class="suggest-title">相机</span>
            <button v-for="value in suggest.cameras" :key="value" type="button" @click="pickCamera(value)">{{ value }}</button>
          </div>
          <div v-if="suggest.cities.length" class="suggest-group">
            <span class="suggest-title">城市</span>
            <button v-for="value in suggest.cities" :key="value" type="button" @click="pickCity(value)">{{ value }}</button>
          </div>
          <div v-if="suggest.tags.length" class="suggest-group">
            <span class="suggest-title">标签</span>
            <button v-for="value in suggest.tags" :key="value" type="button" @click="appendKeyword(value)">{{ value }}</button>
          </div>
          <div v-if="suggest.people.length" class="suggest-group">
            <span class="suggest-title">人物</span>
            <button v-for="value in suggest.people" :key="value" type="button" @click="appendKeyword(value)">{{ value }}</button>
          </div>
          <p v-if="!suggest.cameras.length && !suggest.cities.length && !suggest.tags.length && !suggest.people.length" class="ca-muted suggest-empty">
            暂无建议；服务端建议接口可能尚未上线（doc/11 §7.6）。
          </p>
        </div>
      </div>

      <div class="search-quick">
        <el-popover placement="bottom-start" width="360" trigger="click">
          <template #reference>
            <el-button link type="primary" size="small">查询语法</el-button>
          </template>
          <div class="syntax">
            <p><code>2024-10</code> 拍摄月份</p>
            <p><code>ext:jpg</code> 扩展名 / MIME</p>
            <p><code>camera:sony</code> 相机型号</p>
            <p><code>rating:&gt;=3</code> 评分下限</p>
            <p>其余词按文件名、描述、城市、标签等关键词匹配。</p>
          </div>
        </el-popover>
        <el-button link size="small" :type="showFilters ? 'primary' : 'default'" @click="showFilters = !showFilters">
          {{ showFilters ? '收起筛选' : '展开筛选' }}
        </el-button>
        <el-button link size="small" @click="saveSearch">保存当前搜索</el-button>
      </div>

      <div v-if="history.length" class="chip-row">
        <span class="chip-label">最近：</span>
        <el-button v-for="value in history" :key="value" size="small" round @click="applyHistory(value)">{{ value }}</el-button>
        <el-button link size="small" :icon="Delete" @click="clearHistory">清空</el-button>
      </div>
      <div v-if="saved.length" class="chip-row">
        <span class="chip-label">已保存：</span>
        <span v-for="(entry, index) in saved" :key="entry.name" class="saved-chip">
          <el-button size="small" round @click="applySaved(entry)">{{ entry.name }}</el-button>
          <button type="button" class="saved-remove" aria-label="删除保存的搜索" @click="removeSaved(index)">×</button>
        </span>
      </div>
    </div>

    <div v-if="showFilters" class="ca-filter-bar">
      <el-select v-model="filters.libraryId" placeholder="全部媒体库" clearable style="width: 150px">
        <el-option v-for="item in library.libraries" :key="item.id" :label="item.name" :value="item.id" />
      </el-select>
      <el-date-picker
        v-model="filters.range"
        type="datetimerange"
        start-placeholder="开始时间"
        end-placeholder="结束时间"
        value-format="YYYY-MM-DDTHH:mm:ssZ"
        style="width: 300px"
      />
      <el-autocomplete
        v-model="filters.camera"
        :fetch-suggestions="cameraSuggest"
        placeholder="相机型号"
        clearable
        style="width: 150px"
      />
      <el-autocomplete
        v-model="filters.city"
        :fetch-suggestions="citySuggest"
        placeholder="城市"
        clearable
        style="width: 130px"
      />
      <el-input v-model="filters.lens" placeholder="镜头" clearable style="width: 130px" />
      <el-input v-model="filters.country" placeholder="国家" clearable style="width: 110px" />
      <el-select v-model="filters.type" placeholder="类型" clearable style="width: 120px">
        <el-option label="图片" value="image" />
        <el-option label="视频" value="video" />
        <el-option label="实况" value="live" />
      </el-select>
      <el-input v-model="filters.tagIds" placeholder="标签 ID（逗号）" clearable style="width: 150px" />
      <el-input-number v-model="filters.personId" :min="1" placeholder="人物 ID" controls-position="right" style="width: 130px" />
      <el-checkbox v-model="filters.fav" label="仅收藏" border />
      <el-select v-model="sort" style="width: 130px">
        <el-option label="拍摄时间 ↓" value="taken_desc" />
        <el-option label="拍摄时间 ↑" value="taken_asc" />
        <el-option label="大小 ↓" value="size_desc" />
        <el-option label="相关度" value="relevance" />
      </el-select>
      <el-button :icon="Refresh" @click="resetFilters">重置</el-button>
      <el-button type="primary" @click="run(true)">应用筛选</el-button>
    </div>

    <div v-if="loading && !items.length" class="ca-card">
      <SkeletonGrid :rows="12" />
    </div>

    <template v-else-if="items.length">
      <div class="result-head">
        <span>共 {{ total }} 条结果</span>
        <div class="spacer" />
        <span class="ca-muted">排序：{{ sort }}</span>
      </div>
      <PhotoGrid :items="items" @open="open" />
      <div class="load-more">
        <el-button v-if="hasMore" text :loading="loading" @click="loadMore">加载更多</el-button>
        <span v-else class="ca-muted">已加载全部结果</span>
      </div>
    </template>

    <div v-else-if="searched" class="ca-card">
      <EmptyState
        title="没有匹配结果"
        :description="errorText || '尝试减少筛选条件、更换关键词，或检查标签/人物 ID。'"
        icon="🔎"
        :error="errorText"
        @retry="run(true)"
      >
        <el-button @click="showFilters = true">调整筛选</el-button>
      </EmptyState>
    </div>

    <div v-else class="ca-card">
      <EmptyState title="输入关键词或选择筛选条件" description="索引完成后可按文件名、描述、相机、地点、标签与人物检索。" icon="🔎">
        <el-button :icon="FolderOpened" @click="showFilters = true">打开筛选面板</el-button>
      </EmptyState>
    </div>
  </div>
</template>

<style scoped>
.search-hero {
  margin-bottom: 16px;
  position: relative;
}
.search-hero .ca-page-subtitle {
  margin-bottom: 14px;
}
.search-input-wrap {
  position: relative;
  max-width: 900px;
}
.suggest-panel {
  position: absolute;
  z-index: 12;
  top: calc(100% + 6px);
  left: 0;
  right: 0;
  background: #fff;
  border: 1px solid var(--ca-border);
  border-radius: 10px;
  box-shadow: var(--ca-shadow);
  padding: 10px 12px;
}
.suggest-group {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
  margin-bottom: 6px;
  font-size: 12px;
}
.suggest-title {
  color: var(--ca-muted);
  width: 40px;
  flex-shrink: 0;
}
.suggest-group button {
  border: 1px solid var(--ca-border);
  background: #f9fafb;
  border-radius: 999px;
  padding: 2px 9px;
  font-size: 12px;
  cursor: pointer;
}
.suggest-group button:hover {
  border-color: var(--ca-brand);
  color: var(--ca-brand);
}
.suggest-empty {
  font-size: 12px;
  margin: 0;
  padding: 4px;
}
.search-quick {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-top: 8px;
}
.syntax p {
  margin: 4px 0;
  font-size: 12px;
}
.syntax code {
  background: #f3f4f6;
  padding: 1px 5px;
  border-radius: 4px;
}
.chip-row {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
  margin-top: 10px;
}
.chip-label {
  font-size: 11px;
  color: var(--ca-muted);
}
.saved-chip {
  display: inline-flex;
  align-items: center;
  gap: 2px;
}
.saved-remove {
  border: 0;
  background: transparent;
  color: #9ca3af;
  cursor: pointer;
  font-size: 14px;
  padding: 0 2px;
}
.result-head {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 12px;
  color: var(--ca-muted);
  margin-bottom: 10px;
}
.spacer {
  flex: 1;
}
.load-more {
  display: grid;
  place-items: center;
  padding: 18px 0 40px;
  color: var(--ca-muted);
}
@media (max-width: 767px) {
  .search-input-wrap {
    width: 100%;
  }
}
</style>