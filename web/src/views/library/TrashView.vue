<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Delete, Refresh } from '@element-plus/icons-vue'
import type { MissingAsset } from '@/api/types'
import { assetApi } from '@/api/modules/library'
import { withToken } from '@/api/token'
import { useLibraryStore } from '@/stores/library'
import { useAuthStore } from '@/stores/auth'
import EmptyState from '@/components/common/EmptyState.vue'
import { contractHint, errorMessage, isContractPending } from '@/utils/error'
import { formatDate } from '@/utils/format'

const library = useLibraryStore()
const auth = useAuthStore()

const tab = ref<'deleted' | 'missing'>('deleted')
const items = ref<MissingAsset[]>([])
const loading = ref(false)
const pending = ref(false)
const errorText = ref('')
const page = ref(1)
const size = ref(20)
const total = ref(0)
const selected = ref<MissingAsset[]>([])
const libraryFilter = ref<number | null>(null)

const selectedIds = computed(() => selected.value.map((item) => item.id))

async function load(): Promise<void> {
  loading.value = true
  pending.value = false
  errorText.value = ''
  selected.value = []
  try {
    const params = { libraryId: libraryFilter.value ?? undefined, page: page.value, size: size.value }
    const result = tab.value === 'deleted' ? await assetApi.trash(params) : await assetApi.missing(params)
    items.value = result.items as MissingAsset[]
    total.value = result.total
  } catch (error) {
    if (isContractPending(error)) {
      pending.value = true
      errorText.value = contractHint(error, tab.value === 'deleted' ? '§7.3 API-LIB-16' : '§7.3 API-LIB-19') ?? ''
    } else {
      errorText.value = errorMessage(error)
    }
  } finally {
    loading.value = false
  }
}

async function restore(): Promise<void> {
  if (!selectedIds.value.length) return
  try {
    const result = await assetApi.restore(selectedIds.value)
    ElMessage.success(`已恢复 ${result.restored} 项`)
    await load()
  } catch (error) {
    if (isContractPending(error)) ElMessage.warning(contractHint(error, '§7.3 API-LIB-17') ?? '')
    else ElMessage.error(errorMessage(error, '恢复失败'))
  }
}

async function purge(): Promise<void> {
  if (!selectedIds.value.length) return
  try {
    await ElMessageBox.confirm(`彻底删除选中的 ${selectedIds.value.length} 项索引与派生件？原件不会被改写，且不可恢复索引。`, '彻底删除', {
      type: 'warning'
    })
    await assetApi.purge(selectedIds.value)
    ElMessage.success('已彻底删除索引')
    await load()
  } catch (error) {
    if (error === 'cancel' || error === 'close') return
    if (isContractPending(error)) ElMessage.warning(contractHint(error, '§7.3 API-LIB-17') ?? '')
    else ElMessage.error(errorMessage(error, '清除失败'))
  }
}

async function cleanup(action: 'IGNORE' | 'REMOVE_INDEX'): Promise<void> {
  if (!selectedIds.value.length || !libraryFilter.value) {
    ElMessage.warning('请选择媒体库并勾选条目')
    return
  }
  try {
    await assetApi.cleanup({ libraryId: libraryFilter.value, assetIds: selectedIds.value, action })
    ElMessage.success(action === 'IGNORE' ? '已忽略缺失项' : '已移除索引')
    await load()
  } catch (error) {
    if (isContractPending(error)) ElMessage.warning(contractHint(error, '§7.3 API-LIB-20') ?? '')
    else ElMessage.error(errorMessage(error, '操作失败'))
  }
}

function onSelection(rows: MissingAsset[]): void {
  selected.value = rows
}

watch(tab, () => {
  page.value = 1
  void load()
})

watch(libraryFilter, () => {
  page.value = 1
  void load()
})

onMounted(async () => {
  if (!library.libraries.length) await library.load()
  libraryFilter.value = library.currentId
  await load()
})
</script>

<template>
  <div class="ca-page">
    <div class="ca-toolbar">
      <div>
        <h2 class="ca-page-title">回收站与缺失文件</h2>
        <p class="ca-page-subtitle">软删索引、恢复/清除；原件始终保留在存储后端</p>
      </div>
      <div class="spacer" />
      <el-select v-model="libraryFilter" placeholder="全部媒体库" clearable style="width: 170px">
        <el-option v-for="item in library.libraries" :key="item.id" :label="item.name" :value="item.id" />
      </el-select>
      <el-button :icon="Refresh" :loading="loading" @click="load">刷新</el-button>
    </div>

    <el-tabs v-model="tab">
      <el-tab-pane label="回收站" name="deleted" />
      <el-tab-pane label="缺失文件" name="missing" />
    </el-tabs>

    <div class="ca-filter-bar">
      <span class="ca-muted">已选 {{ selectedIds.length }} 项</span>
      <template v-if="tab === 'deleted'">
        <el-button size="small" type="primary" :disabled="!selectedIds.length" @click="restore">恢复</el-button>
        <el-button v-if="auth.isOwner" size="small" type="danger" plain :disabled="!selectedIds.length" :icon="Delete" @click="purge">彻底删除</el-button>
      </template>
      <template v-else>
        <el-button size="small" :disabled="!selectedIds.length" @click="cleanup('IGNORE')">忽略缺失</el-button>
        <el-button size="small" type="danger" plain :disabled="!selectedIds.length" @click="cleanup('REMOVE_INDEX')">移除索引</el-button>
      </template>
    </div>

    <div v-if="pending" class="ca-card">
      <EmptyState
        :title="tab === 'deleted' ? '回收站接口待接入' : '缺失文件接口待接入'"
        :description="errorText"
        icon="🗑️"
        pending
        :error="errorText"
        @retry="load"
      />
    </div>

    <div v-else-if="!items.length && !loading" class="ca-card">
      <EmptyState
        :title="tab === 'deleted' ? '回收站为空' : '没有缺失文件'"
        :description="tab === 'deleted' ? '删除的照片会先进入回收站，可在此恢复。' : '扫描时未找到原件的资产会出现在这里。'"
        icon="🗑️"
      />
    </div>

    <div v-else class="ca-card table-card">
      <el-table :data="items" v-loading="loading" size="small" @selection-change="onSelection">
        <el-table-column type="selection" width="46" />
        <el-table-column label="资产" min-width="220">
          <template #default="{ row }">
            <div class="asset-cell">
              <img :src="withToken(row.th)" :alt="`资产 ${row.id}`" loading="lazy" />
              <div>
                <div class="asset-id">#{{ row.id }} · {{ row.type }}</div>
                <div class="ca-muted small">{{ row.takenAt ? formatDate(row.takenAt, true) : '未知时间' }}</div>
              </div>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="路径" min-width="240" show-overflow-tooltip>
          <template #default="{ row }">{{ row.lastKnownPath || '—' }}</template>
        </el-table-column>
        <el-table-column v-if="tab === 'deleted'" label="删除时间" width="170">
          <template #default="{ row }">{{ row.deletedAt ? formatDate(row.deletedAt, true) : '—' }}</template>
        </el-table-column>
        <el-table-column v-else label="缺失信息" width="190">
          <template #default="{ row }">
            <div>{{ row.missingSince ? formatDate(row.missingSince, true) : '—' }}</div>
            <div class="ca-muted small">连续缺失 {{ row.missCount ?? 1 }} 次</div>
          </template>
        </el-table-column>
      </el-table>
      <div class="pager">
        <el-pagination v-model:current-page="page" :page-size="size" :total="total" layout="prev, pager, next" background @current-change="load" />
      </div>
    </div>
  </div>
</template>

<style scoped>
.spacer {
  flex: 1;
}
.table-card {
  padding: 6px;
}
.asset-cell {
  display: flex;
  align-items: center;
  gap: 8px;
}
.asset-cell img {
  width: 46px;
  height: 36px;
  object-fit: cover;
  border-radius: 5px;
  background: #e5e7eb;
}
.asset-id {
  font-size: 12px;
  font-weight: 600;
}
.small {
  font-size: 10px;
}
.pager {
  display: flex;
  justify-content: flex-end;
  padding: 10px;
}
</style>