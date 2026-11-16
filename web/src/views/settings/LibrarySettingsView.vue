<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Refresh, Setting, FolderOpened, Delete } from '@element-plus/icons-vue'
import type { Backend, Library, LibraryStats } from '@/api/types'
import { libraryApi } from '@/api/modules/library'
import { storageApi } from '@/api/modules/storage'
import { useLibraryStore } from '@/stores/library'
import { useTaskStore } from '@/stores/task'
import { useAuthStore } from '@/stores/auth'
import { contractHint, errorMessage, isContractPending } from '@/utils/error'
import { formatBytes, formatDate } from '@/utils/format'

const router = useRouter()
const library = useLibraryStore()
const task = useTaskStore()
const auth = useAuthStore()

const backends = ref<Backend[]>([])
const loading = ref(false)
const dialog = ref(false)
const editing = ref<Library | null>(null)
const submitting = ref(false)

const form = reactive({
  name: '',
  description: '',
  timezone: 'Asia/Shanghai',
  backendIds: [] as number[],
  includeRules: '',
  excludeRules: ''
})

const mountVisible = ref(false)
const mountLibrary = ref<Library | null>(null)
const mountSelection = ref<number[]>([])
const mountSaving = ref(false)

const mountedIds = computed(() => new Set((mountLibrary.value?.backends ?? []).map((item) => item.backendId)))

const statsVisible = ref(false)
const stats = ref<LibraryStats | null>(null)
const statsLoading = ref(false)

let scanTimer: number | undefined

/** 库处于 SCANNING 时轮询刷新，任务结束即自动回到 IDLE，保持与任务中心一致。 */
function syncScanPolling(): void {
  const scanning = () => library.libraries.some((item) => item.scanState === 'SCANNING')
  if (scanning() && scanTimer === undefined) {
    scanTimer = window.setInterval(async () => {
      try {
        await library.load()
      } catch {
        // 轮询失败保留定时器，下次继续
      }
      if (!scanning()) stopScanPolling()
    }, 3000)
  }
  if (!scanning()) stopScanPolling()
}

function stopScanPolling(): void {
  if (scanTimer !== undefined) {
    window.clearInterval(scanTimer)
    scanTimer = undefined
  }
}

onBeforeUnmount(stopScanPolling)

function scanStateType(state: string): 'success' | 'warning' | 'info' | 'danger' | 'primary' {
  if (state === 'READY' || state === 'IDLE') return 'success'
  if (state === 'RUNNING') return 'primary'
  if (state === 'FAILED') return 'danger'
  return 'info'
}

async function load(): Promise<void> {
  loading.value = true
  try {
    await library.load()
    backends.value = await storageApi.list()
    syncScanPolling()
  } catch (error) {
    ElMessage.error(errorMessage(error, '加载媒体库失败'))
  } finally {
    loading.value = false
  }
}

function openCreate(): void {
  editing.value = null
  form.name = ''
  form.description = ''
  form.timezone = 'Asia/Shanghai'
  form.backendIds = []
  form.includeRules = ''
  form.excludeRules = ''
  dialog.value = true
}

function openEdit(item: Library): void {
  editing.value = item
  form.name = item.name
  form.description = item.description ?? ''
  form.timezone = item.timezone || 'Asia/Shanghai'
  form.backendIds = []
  form.includeRules = ''
  form.excludeRules = ''
  dialog.value = true
}

function parseRules(value: string): string[] {
  return value.split(/\n+/).map((item) => item.trim()).filter(Boolean)
}

async function submit(): Promise<void> {
  if (!form.name.trim()) {
    ElMessage.warning('请输入媒体库名称')
    return
  }
  submitting.value = true
  try {
    if (editing.value) {
      const updated = await libraryApi.update(editing.value.id, {
        name: form.name.trim(),
        description: form.description,
        timezone: form.timezone,
        includeRules: parseRules(form.includeRules),
        excludeRules: parseRules(form.excludeRules)
      })
      library.upsert(updated)
      ElMessage.success('媒体库已更新')
    } else {
      const created = await libraryApi.create({
        name: form.name.trim(),
        description: form.description || undefined,
        timezone: form.timezone,
        backendIds: form.backendIds,
        includeRules: parseRules(form.includeRules),
        excludeRules: parseRules(form.excludeRules)
      })
      library.upsert(created)
      ElMessage.success('媒体库已创建')
    }
    dialog.value = false
  } catch (error) {
    ElMessage.error(errorMessage(error, '保存媒体库失败'))
  } finally {
    submitting.value = false
  }
}

async function scan(item: Library): Promise<void> {
  try {
    const result = await libraryApi.scan(item.id)
    ElMessage.success(`扫描任务已提交 #${result.taskId}`)
    await task.load()
    await library.load()
  } catch (error) {
    ElMessage.error(errorMessage(error, '提交扫描失败'))
  }
}

async function maintain(item: Library, mode: string): Promise<void> {
  try {
    await libraryApi.maintain(item.id, mode as 'RESCAN' | 'REINDEX' | 'REBUILD_THUMBS' | 'VERIFY_HASH')
    ElMessage.success('维护任务已提交')
    await task.load()
  } catch (error) {
    if (isContractPending(error)) ElMessage.warning(contractHint(error, '§7.3 API-LIB-21') ?? '')
    else ElMessage.error(errorMessage(error))
  }
}

function openMount(item: Library): void {
  mountLibrary.value = item
  mountSelection.value = (item.backends ?? []).map((mount) => mount.backendId)
  mountVisible.value = true
}

function isMounted(backendId: number): boolean {
  return mountedIds.value.has(backendId)
}

function toggleMount(backendId: number, checked: boolean): void {
  const selected = new Set(mountSelection.value)
  if (checked) selected.add(backendId)
  else selected.delete(backendId)
  mountSelection.value = [...selected]
}

/** 保存勾选结果：新增的挂载、取消的卸载，由后端一次差量处理。 */
async function submitMounts(): Promise<void> {
  if (!mountLibrary.value) return
  const before = new Set(mountedIds.value)
  const after = new Set(mountSelection.value)
  const added = [...after].filter((id) => !before.has(id))
  const removed = [...before].filter((id) => !after.has(id))
  if (!added.length && !removed.length) {
    mountVisible.value = false
    return
  }
  mountSaving.value = true
  try {
    const updated = await libraryApi.setMounts(mountLibrary.value.id, [...after])
    library.upsert(updated)
    ElMessage.success(`已保存：挂载 ${added.length} 个，卸载 ${removed.length} 个`)
    mountVisible.value = false
    await library.load()
  } catch (error) {
    ElMessage.error(errorMessage(error, '保存挂载失败'))
  } finally {
    mountSaving.value = false
  }
}

async function openStats(item: Library): Promise<void> {
  statsVisible.value = true
  statsLoading.value = true
  stats.value = null
  try {
    stats.value = await libraryApi.stats(item.id)
  } catch (error) {
    ElMessage.error(errorMessage(error, '加载统计失败'))
  } finally {
    statsLoading.value = false
  }
}

async function remove(item: Library): Promise<void> {
  try {
    await ElMessageBox.confirm(`删除媒体库「${item.name}」？仅删除索引，不改写原件。`, '删除媒体库', { type: 'warning' })
    await libraryApi.remove(item.id)
    library.remove(item.id)
    ElMessage.success('已删除')
  } catch (error) {
    if (error === 'cancel' || error === 'close') return
    ElMessage.error(errorMessage(error, '删除失败'))
  }
}

onMounted(load)
</script>

<template>
  <div class="ca-page">
    <div class="ca-toolbar">
      <div>
        <h2 class="ca-page-title">媒体库设置</h2>
        <p class="ca-page-subtitle">创建库、挂载存储、包含规则与扫描维护 · 共 {{ library.libraries.length }} 个库</p>
      </div>
      <div class="spacer" />
      <el-button :icon="FolderOpened" @click="router.push('/')">打开时间轴</el-button>
      <el-button :icon="Delete" @click="router.push('/trash')">回收站</el-button>
      <el-button :icon="Refresh" :loading="loading" @click="load">刷新</el-button>
      <el-button v-if="auth.canAny('MANAGE_ALBUM', 'MANAGE_STORAGE')" type="primary" :icon="Plus" @click="openCreate">新建媒体库</el-button>
    </div>

    <div class="ca-card table-card">
      <el-table :data="library.libraries" v-loading="loading" empty-text="还没有媒体库">
        <el-table-column label="名称" min-width="180">
          <template #default="{ row }">
            <div class="lib-name">{{ row.name }}</div>
            <div class="ca-muted lib-desc">{{ row.description || '无描述' }}</div>
          </template>
        </el-table-column>
        <el-table-column label="资产 / 容量" width="150">
          <template #default="{ row }">
            <div>{{ row.assetCount.toLocaleString() }} 项</div>
            <div class="ca-muted small">{{ formatBytes(row.totalBytes) }}</div>
          </template>
        </el-table-column>
        <el-table-column label="挂载目录" min-width="260">
          <template #default="{ row }">
            <div v-if="row.backends?.length" class="mount-list">
              <div
                v-for="mount in row.backends"
                :key="mount.backendId"
                class="mount-row"
                :title="`${mount.name}（${mount.protocol}） · ${mount.rootPath || '/'}`"
              >
                <span class="mount-name">{{ mount.name }}</span>
                <el-tag size="small" :type="mount.enabled ? 'info' : 'danger'">{{ mount.protocol }}</el-tag>
                <span class="mount-path">{{ mount.rootPath || '/' }}</span>
                <el-tag v-if="!mount.enabled" size="small" type="danger">停用</el-tag>
              </div>
            </div>
            <span v-else class="ca-muted small">未挂载</span>
          </template>
        </el-table-column>
        <el-table-column label="扫描状态" width="120">
          <template #default="{ row }">
            <el-tag :type="scanStateType(row.scanState)" size="small">{{ row.scanState }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="最近扫描" width="150">
          <template #default="{ row }">{{ row.lastScanAt ? formatDate(row.lastScanAt, true) : '尚未扫描' }}</template>
        </el-table-column>
        <el-table-column prop="timezone" label="时区" width="130" />
        <el-table-column label="操作" width="380" fixed="right" class-name="ca-op-col">
          <template #default="{ row }">
            <el-button link size="small" @click="router.push(`/libraries/${row.id}/explorer`)">浏览</el-button>
            <el-button link type="primary" size="small" @click="scan(row)">扫描</el-button>
            <el-button link size="small" @click="openStats(row)">统计</el-button>
            <el-button link size="small" @click="openMount(row)">挂载管理</el-button>
            <el-dropdown trigger="click">
              <el-button link size="small">更多</el-button>
              <template #dropdown>
                <el-dropdown-menu>
                  <el-dropdown-item @click="openEdit(row)">编辑</el-dropdown-item>
                  <el-dropdown-item @click="maintain(row, 'RESCAN')">重扫描</el-dropdown-item>
                  <el-dropdown-item @click="maintain(row, 'REINDEX')">重建索引</el-dropdown-item>
                  <el-dropdown-item @click="maintain(row, 'REBUILD_THUMBS')">重建缩略图</el-dropdown-item>
                  <el-dropdown-item @click="maintain(row, 'VERIFY_HASH')">校验哈希</el-dropdown-item>
                  <el-dropdown-item divided @click="remove(row)">删除库</el-dropdown-item>
                </el-dropdown-menu>
              </template>
            </el-dropdown>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <el-dialog v-model="dialog" :title="editing ? '编辑媒体库' : '新建媒体库'" width="600px">
      <el-form label-width="96px" label-position="left">
        <el-form-item label="名称" required>
          <el-input v-model="form.name" maxlength="64" />
        </el-form-item>
        <el-form-item label="挂载目录">
          <div v-if="editing?.backends?.length" class="mount-list">
            <div v-for="mount in (editing?.backends ?? [])" :key="mount.backendId" class="mount-row">
              <el-tag size="small" :type="mount.enabled ? 'info' : 'danger'">{{ mount.protocol }}</el-tag>
              <span class="mount-path" :title="mount.rootPath">{{ mount.name }} · {{ mount.rootPath || '/' }}</span>
              <el-tag v-if="!mount.enabled" size="small" type="danger">已停用</el-tag>
            </div>
          </div>
          <span v-else class="ca-muted">{{ editing ? '未挂载，可在列表点击“挂载”选择存储后端' : '创建后可在列表挂载存储后端' }}</span>
        </el-form-item>
        <el-form-item label="描述">
          <el-input v-model="form.description" type="textarea" :rows="2" maxlength="512" />
        </el-form-item>
        <el-form-item label="时区">
          <el-input v-model="form.timezone" placeholder="Asia/Shanghai" />
        </el-form-item>
        <el-form-item v-if="!editing" label="挂载后端">
          <el-select v-model="form.backendIds" multiple placeholder="选择存储后端" style="width: 100%">
            <el-option v-for="item in backends" :key="item.id" :label="`${item.name}（${item.protocol}）`" :value="item.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="包含规则">
          <el-input v-model="form.includeRules" type="textarea" :rows="2" placeholder="每行一条 glob 或正则，例如 **/*.jpg" />
        </el-form-item>
        <el-form-item label="排除规则">
          <el-input v-model="form.excludeRules" type="textarea" :rows="2" placeholder="每行一条，例如 **/thumbnails/**" />
        </el-form-item>
        <el-alert type="info" :closable="false" show-icon title="包含/排除规则与挂载校验由后端执行；前端按契约提交。" />
      </el-form>
      <template #footer>
        <el-button @click="dialog = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submit">{{ editing ? '保存' : '创建' }}</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="mountVisible" title="挂载管理" width="560px">
      <p class="ca-muted mount-tip">
        媒体库：<b>{{ mountLibrary?.name }}</b> · 勾选即挂载，取消勾选即卸载，点击“保存”后统一生效
      </p>
      <div class="backend-pick">
        <div v-for="item in backends" :key="item.id" class="backend-option" :class="{ 'is-active': mountSelection.includes(item.id) }">
          <el-checkbox
            :model-value="mountSelection.includes(item.id)"
            :disabled="item.readOnly && !isMounted(item.id)"
            @change="(checked: boolean | string | number) => toggleMount(item.id, !!checked)"
          >
            <span class="backend-name">{{ item.name }}</span>
            <el-tag size="small" type="info" class="backend-tag">{{ item.protocol }}</el-tag>
            <el-tag v-if="item.readOnly" size="small" type="warning" class="backend-tag">只读</el-tag>
            <el-tag v-if="isMounted(item.id)" size="small" type="success" class="backend-tag">已挂载</el-tag>
          </el-checkbox>
          <div class="backend-path" :title="item.rootPath">{{ item.rootPath || '/' }}</div>
        </div>
        <p v-if="!backends.length" class="ca-muted small">尚未创建存储库，请先在“存储设置”中添加。</p>
      </div>
      <p class="ca-muted mount-tip">卸载后，该存储库在当前媒体库中的资产会被标记为缺失，原件不受影响。</p>
      <template #footer>
        <el-button @click="mountVisible = false">取消</el-button>
        <el-button type="primary" :loading="mountSaving" @click="submitMounts">保存</el-button>
      </template>
    </el-dialog>

    <el-drawer v-model="statsVisible" title="媒体库统计" size="420px">
      <div v-loading="statsLoading">
        <div v-if="stats" class="stat-list">
          <div class="stat-item"><span>资产总数</span><b>{{ stats.assetCount.toLocaleString() }}</b></div>
          <div class="stat-item"><span>索引容量</span><b>{{ formatBytes(stats.totalBytes) }}</b></div>
          <div class="stat-item"><span>图片</span><b>{{ stats.imageCount.toLocaleString() }}</b></div>
          <div class="stat-item"><span>视频</span><b>{{ stats.videoCount.toLocaleString() }}</b></div>
          <div class="stat-item"><span>扫描状态</span><b>{{ stats.scanState }}</b></div>
          <div class="stat-item"><span>最近扫描</span><b>{{ stats.lastScanAt ? formatDate(stats.lastScanAt, true) : '—' }}</b></div>
        </div>
        <EmptyState v-else-if="!statsLoading" title="暂无统计" description="服务端未返回统计数据。" icon="📊" />
      </div>
    </el-drawer>
  </div>
</template>

<style scoped>
.table-card {
  padding: 6px;
}
.lib-name {
  font-weight: 600;
  font-size: 13px;
}
.lib-desc {
  font-size: 11px;
  margin-top: 2px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  max-width: 240px;
}
.mount-list {
  display: flex;
  flex-direction: column;
  gap: 4px;
}
.mount-row {
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
}
.mount-path {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  max-width: 220px;
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 11px;
}
.mount-name {
  flex: 0 0 auto;
  max-width: 130px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: 12px;
  font-weight: 600;
}
.mount-tip {
  margin: 0 0 10px;
  font-size: 12px;
}
.backend-pick {
  display: flex;
  flex-direction: column;
  gap: 8px;
  max-height: 360px;
  overflow: auto;
}
.backend-option {
  padding: 8px 10px;
  border: 1px solid var(--ca-border);
  border-radius: 8px;
}
.backend-option.is-active {
  border-color: var(--el-color-primary-light-5);
  background: var(--el-color-primary-light-9);
}
.backend-name {
  font-size: 13px;
  font-weight: 600;
}
.backend-tag {
  margin-left: 6px;
}
.backend-path {
  margin-left: 24px;
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 11px;
  color: var(--ca-muted);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.small {
  font-size: 11px;
}
.stat-list {
  display: flex;
  flex-direction: column;
}
.stat-item {
  display: flex;
  justify-content: space-between;
  padding: 12px 4px;
  border-bottom: 1px dashed var(--ca-border);
  font-size: 13px;
  color: var(--ca-muted);
}
.stat-item b {
  color: var(--ca-text);
  font-size: 15px;
}
</style>