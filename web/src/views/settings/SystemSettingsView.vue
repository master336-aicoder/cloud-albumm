<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Download, Refresh, Upload } from '@element-plus/icons-vue'
import type { AuditLog, ConfigItem, SystemInfo, TaskItem } from '@/api/types'
import { systemApi } from '@/api/modules/system'
import { useTaskStore } from '@/stores/task'
import { useAuthStore } from '@/stores/auth'
import EmptyState from '@/components/common/EmptyState.vue'
import SystemComponentsPanel from './SystemComponentsPanel.vue'
import { contractHint, errorMessage, isContractPending } from '@/utils/error'
import { formatBytes, formatDateTime } from '@/utils/format'
import { downloadFile } from '@/api/http'

const route = useRoute()
const taskStore = useTaskStore()
const auth = useAuthStore()

const TAB_NAMES = ['overview', 'tasks', 'config', 'audit', 'components', 'backup']

function normalizeTab(value: unknown): string {
  return typeof value === 'string' && TAB_NAMES.includes(value) ? value : 'overview'
}

const activeTab = ref(normalizeTab(route.query.tab))
watch(() => route.query.tab, (value) => {
  activeTab.value = normalizeTab(value)
})
const summary = ref<Record<string, number | string>>({})
const info = ref<SystemInfo | null>(null)
const metricsLoading = ref(false)

const configs = ref<ConfigItem[]>([])
const configDraft = reactive<Record<string, string>>({})
const configDirty = ref<Record<string, boolean>>({})
const configLoading = ref(false)
const configSaving = ref(false)
const configPending = ref(false)

const audits = ref<AuditLog[]>([])
const auditLoading = ref(false)
const auditPage = ref(1)
const auditSize = ref(20)
const auditTotal = ref(0)
const auditFilter = reactive({ actorId: undefined as number | undefined, action: '', targetType: '', from: '', to: '' })

const logsVisible = ref(false)
const logsTaskId = ref<number | null>(null)
const logsLoading = ref(false)

const backupLoading = ref(false)
const restoreLoading = ref(false)
const restoreProgress = ref(0)
const restoreFile = ref<File | null>(null)
const fileInput = ref<HTMLInputElement | null>(null)

const metricCards = computed(() => [
  { key: 'assets', label: '资产总数', value: Number(summary.value.assets ?? 0).toLocaleString() },
  { key: 'libraries', label: '媒体库', value: Number(summary.value.libraries ?? 0).toLocaleString() },
  { key: 'storageBytes', label: '索引容量', value: formatBytes(Number(summary.value.storageBytes ?? 0)) },
  { key: 'backends', label: '存储后端', value: Number(summary.value.backends ?? 0).toLocaleString() },
  { key: 'tasksSucceeded', label: '成功任务', value: Number(summary.value.tasksSucceeded ?? 0).toLocaleString() },
  { key: 'activeSessions', label: '活跃会话', value: Number(summary.value.activeSessions ?? 0).toLocaleString() }
])

const configGroups = computed(() => {
  const groups = new Map<string, ConfigItem[]>()
  for (const item of configs.value) {
    const prefix = item.key.split('.')[0] ?? 'other'
    if (!groups.has(prefix)) groups.set(prefix, [])
    groups.get(prefix)!.push(item)
  }
  return Array.from(groups.entries())
})

function statusType(status: string): 'success' | 'warning' | 'danger' | 'info' | 'primary' {
  if (status === 'SUCCEEDED') return 'success'
  if (status === 'RUNNING' || status === 'QUEUED') return 'primary'
  if (status === 'FAILED' || status === 'REJECTED') return 'danger'
  if (status === 'CANCELLED') return 'info'
  return 'warning'
}

async function loadMetrics(): Promise<void> {
  metricsLoading.value = true
  try {
    const [metrics, instance] = await Promise.all([systemApi.summary(), systemApi.info()])
    summary.value = metrics
    info.value = instance
  } catch (error) {
    ElMessage.error(errorMessage(error, '加载指标失败'))
  } finally {
    metricsLoading.value = false
  }
}

async function loadConfigs(): Promise<void> {
  configLoading.value = true
  configPending.value = false
  try {
    configs.value = await systemApi.configs()
    for (const key of Object.keys(configDraft)) delete configDraft[key]
    for (const item of configs.value) configDraft[item.key] = item.value
    configDirty.value = {}
  } catch (error) {
    if (isContractPending(error)) configPending.value = true
    else ElMessage.error(errorMessage(error, '加载配置失败'))
  } finally {
    configLoading.value = false
  }
}

function markDirty(key: string): void {
  configDirty.value = { ...configDirty.value, [key]: true }
}

async function saveConfigs(): Promise<void> {
  const values: Record<string, string> = {}
  for (const key of Object.keys(configDirty.value)) {
    if (configDirty.value[key]) values[key] = configDraft[key]
  }
  if (!Object.keys(values).length) {
    ElMessage.info('没有需要保存的配置')
    return
  }
  configSaving.value = true
  try {
    configs.value = await systemApi.updateConfigs(values)
    configDirty.value = {}
    ElMessage.success(`已保存 ${Object.keys(values).length} 个配置项`)
  } catch (error) {
    if (isContractPending(error)) ElMessage.warning(contractHint(error, '§7.7') ?? '')
    else ElMessage.error(errorMessage(error, '保存配置失败'))
  } finally {
    configSaving.value = false
  }
}

async function loadAudits(): Promise<void> {
  auditLoading.value = true
  try {
    const result = await systemApi.auditLogs({
      actorId: auditFilter.actorId,
      action: auditFilter.action || undefined,
      targetType: auditFilter.targetType || undefined,
      from: auditFilter.from || undefined,
      to: auditFilter.to || undefined,
      page: auditPage.value,
      size: auditSize.value
    })
    audits.value = result.items
    auditTotal.value = result.total
  } catch (error) {
    if (isContractPending(error)) ElMessage.warning(contractHint(error, '§7.7 API-SYS-13') ?? '')
    else ElMessage.error(errorMessage(error, '加载审计日志失败'))
  } finally {
    auditLoading.value = false
  }
}

async function cancelTask(id: number): Promise<void> {
  try {
    await taskStore.cancel(id)
    ElMessage.success('已请求取消')
  } catch (error) {
    ElMessage.error(errorMessage(error, '取消失败'))
  }
}

async function retryTask(id: number): Promise<void> {
  try {
    await taskStore.retry(id)
    ElMessage.success('已重新提交')
  } catch (error) {
    ElMessage.error(errorMessage(error, '重试失败'))
  }
}

async function openLogs(task: TaskItem): Promise<void> {
  logsTaskId.value = task.id
  logsVisible.value = true
  logsLoading.value = true
  try {
    await taskStore.loadLogs(task.id)
  } finally {
    logsLoading.value = false
  }
}

async function exportBackup(): Promise<void> {
  backupLoading.value = true
  try {
    const task = await systemApi.exportBackup({ includeThumbs: false })
    ElMessage.success(`备份任务已提交 #${task.taskId}`)
    await taskStore.load()
  } catch (error) {
    if (isContractPending(error)) ElMessage.warning(contractHint(error, '§7.7 API-SYS-11') ?? '')
    else ElMessage.error(errorMessage(error, '导出备份失败'))
  } finally {
    backupLoading.value = false
  }
}

function pickRestore(): void {
  fileInput.value?.click()
}

function onRestoreFile(event: Event): void {
  const input = event.target as HTMLInputElement
  restoreFile.value = input.files?.[0] ?? null
  if (restoreFile.value) void restore()
}

async function restore(): Promise<void> {
  if (!restoreFile.value) return
  restoreLoading.value = true
  restoreProgress.value = 0
  try {
    const task = await systemApi.restoreBackup(restoreFile.value, (percent) => {
      restoreProgress.value = percent
    })
    ElMessage.success(`恢复任务已提交 #${task.taskId}`)
    restoreFile.value = null
    if (fileInput.value) fileInput.value.value = ''
    await taskStore.load()
  } catch (error) {
    if (isContractPending(error)) ElMessage.warning(contractHint(error, '§7.7 API-SYS-12') ?? '')
    else ElMessage.error(errorMessage(error, '恢复备份失败'))
  } finally {
    restoreLoading.value = false
  }
}

function onTabChange(tab: string): void {
  if (tab === 'config' && !configs.value.length) void loadConfigs()
  if (tab === 'audit' && !audits.value.length) void loadAudits()
  if (tab === 'tasks') void taskStore.load()
}

onMounted(async () => {
  await Promise.all([loadMetrics(), taskStore.load()])
  taskStore.startPolling(5000)
})

onBeforeUnmount(() => taskStore.stopPolling())
</script>

<template>
  <div class="ca-page">
    <div class="ca-toolbar">
      <div>
        <h2 class="ca-page-title">系统设置</h2>
        <p class="ca-page-subtitle">指标、任务、配置白名单、审计日志、备份恢复与实例信息</p>
      </div>
      <div class="spacer" />
      <el-button :icon="Refresh" :loading="metricsLoading" @click="loadMetrics">刷新指标</el-button>
    </div>

    <div class="ca-stat-grid">
      <div v-for="card in metricCards" :key="card.key" class="ca-stat-card">
        <span>{{ card.label }}</span>
        <b>{{ card.value }}</b>
      </div>
    </div>

    <el-tabs v-model="activeTab" @tab-change="onTabChange">
      <el-tab-pane label="概览" name="overview">
        <div class="overview-grid">
          <section class="ca-card">
            <h3 class="ca-section-title">实例信息</h3>
            <el-descriptions :column="1" border>
              <el-descriptions-item v-for="(value, key) in info ?? {}" :key="key" :label="String(key)">{{ value }}</el-descriptions-item>
            </el-descriptions>
          </section>
          <section class="ca-card">
            <h3 class="ca-section-title">运行提示</h3>
            <ul class="hint-list">
              <li>H2 为内存库：进程重启后索引需重扫，原件不受影响。</li>
              <li>单实例、单租户；任务队列与 SSE 均为进程内实现。</li>
              <li>前端 Token 仅存内存；刷新依赖 HttpOnly Cookie。</li>
              <li>配置项为白名单键，非白名单提交会被拒绝。</li>
            </ul>
          </section>
        </div>
      </el-tab-pane>

      <el-tab-pane label="任务" name="tasks">
        <div class="ca-toolbar">
          <el-select v-model="taskStore.status" placeholder="全部状态" clearable style="width: 140px" @change="taskStore.setFilters(taskStore.status, taskStore.type)">
            <el-option label="排队中" value="QUEUED" />
            <el-option label="运行中" value="RUNNING" />
            <el-option label="成功" value="SUCCEEDED" />
            <el-option label="失败" value="FAILED" />
          </el-select>
          <el-button :icon="Refresh" :loading="taskStore.loading" @click="taskStore.load()">刷新</el-button>
        </div>
        <div class="ca-card table-card">
          <el-table :data="taskStore.tasks" size="small" empty-text="暂无任务">
            <el-table-column prop="id" label="#" width="60" />
            <el-table-column prop="type" label="类型" width="110" />
            <el-table-column label="进度" min-width="200">
              <template #default="{ row }">
                <el-progress :percentage="Math.max(row.progress, 0)" :stroke-width="7" :status="row.status === 'FAILED' ? 'exception' : row.status === 'SUCCEEDED' ? 'success' : undefined" />
              </template>
            </el-table-column>
            <el-table-column label="状态" width="110">
              <template #default="{ row }"><el-tag :type="statusType(row.status)" size="small">{{ row.status }}</el-tag></template>
            </el-table-column>
            <el-table-column label="完成/总数" width="110">
              <template #default="{ row }">{{ row.doneUnits }} / {{ row.totalUnits || '—' }}</template>
            </el-table-column>
            <el-table-column label="开始" width="150">
              <template #default="{ row }">{{ row.startedAt ? formatDateTime(row.startedAt) : '—' }}</template>
            </el-table-column>
            <el-table-column prop="lastError" label="错误" min-width="160" show-overflow-tooltip />
            <el-table-column label="操作" width="160" fixed="right" class-name="ca-op-col">
              <template #default="{ row }">
                <el-button v-if="row.status === 'RUNNING' || row.status === 'QUEUED'" link type="danger" size="small" @click="cancelTask(row.id)">取消</el-button>
                <el-button v-else-if="row.status === 'FAILED'" link type="primary" size="small" @click="retryTask(row.id)">重试</el-button>
                <el-button link size="small" @click="openLogs(row)">日志</el-button>
              </template>
            </el-table-column>
          </el-table>
        </div>
      </el-tab-pane>

      <el-tab-pane label="配置" name="config">
        <el-alert v-if="configPending" class="tab-alert" type="warning" :closable="false" show-icon title="配置接口待接入" />
        <div class="ca-toolbar">
          <el-button :icon="Refresh" :loading="configLoading" @click="loadConfigs">重新加载</el-button>
          <el-button type="primary" :loading="configSaving" :disabled="!Object.values(configDirty).some(Boolean)" @click="saveConfigs">保存修改</el-button>
        </div>
        <div v-loading="configLoading" class="config-groups">
          <section v-for="[prefix, items] in configGroups" :key="prefix" class="ca-card">
            <h3 class="ca-section-title">{{ prefix }}</h3>
            <el-form label-width="220px" label-position="left">
              <el-form-item v-for="item in items" :key="item.key" :label="item.key">
                <el-input v-model="configDraft[item.key]" @input="markDirty(item.key)">
                  <template #append>
                    <span v-if="configDirty[item.key]" class="dirty-dot" title="未保存">●</span>
                  </template>
                </el-input>
              </el-form-item>
            </el-form>
          </section>
        </div>
      </el-tab-pane>

      <el-tab-pane label="审计" name="audit">
        <div class="ca-filter-bar">
          <el-input-number v-model="auditFilter.actorId" :min="1" placeholder="操作者 ID" controls-position="right" style="width: 140px" />
          <el-input v-model="auditFilter.action" placeholder="动作" clearable style="width: 160px" />
          <el-input v-model="auditFilter.targetType" placeholder="目标类型" clearable style="width: 140px" />
          <el-button type="primary" @click="auditPage = 1; loadAudits()">查询</el-button>
          <el-button :icon="Refresh" :loading="auditLoading" @click="loadAudits">刷新</el-button>
        </div>
        <div class="ca-card table-card">
          <el-table :data="audits" v-loading="auditLoading" size="small" empty-text="暂无审计记录">
            <el-table-column prop="id" label="#" width="70" />
            <el-table-column prop="actorId" label="操作者" width="90" />
            <el-table-column prop="actionType" label="动作" min-width="160" />
            <el-table-column label="目标" min-width="160">
              <template #default="{ row }">{{ row.targetType }} #{{ row.targetId }}</template>
            </el-table-column>
            <el-table-column prop="ip" label="IP" width="140" />
            <el-table-column label="时间" width="170">
              <template #default="{ row }">{{ formatDateTime(row.occurredAt) }}</template>
            </el-table-column>
            <el-table-column prop="detailJson" label="详情" min-width="200" show-overflow-tooltip />
          </el-table>
          <div class="pager">
            <el-pagination v-model:current-page="auditPage" :page-size="auditSize" :total="auditTotal" layout="prev, pager, next" background @current-change="loadAudits" />
          </div>
        </div>
      </el-tab-pane>

      <el-tab-pane label="组件与工具包" name="components" lazy>
        <SystemComponentsPanel />
      </el-tab-pane>

      <el-tab-pane v-if="auth.isOwner" label="备份与恢复" name="backup">
        <div class="backup-grid">
          <section class="ca-card">
            <h3 class="ca-section-title">导出备份</h3>
            <p class="ca-muted">异步生成 zip（manifest.json、db/snapshot.sql、config/instance.json），完成后可在任务中心下载。</p>
            <el-button type="primary" :icon="Download" :loading="backupLoading" @click="exportBackup">创建备份任务</el-button>
            <el-alert class="backup-note" type="info" :closable="false" show-icon title="仅 OWNER 可导出；同类任务运行中会返回 409。" />
          </section>
          <section class="ca-card">
            <h3 class="ca-section-title">恢复备份</h3>
            <p class="ca-muted">上传备份 zip；服务端校验 schemaVersion、sha256 与资产路径后逐表导入。</p>
            <input ref="fileInput" type="file" accept=".zip" hidden @change="onRestoreFile" />
            <el-button :icon="Upload" :loading="restoreLoading" @click="pickRestore">选择 zip 并恢复</el-button>
            <el-progress v-if="restoreLoading || restoreProgress" :percentage="restoreProgress" :stroke-width="8" class="restore-progress" />
            <el-alert class="backup-note" type="warning" :closable="false" show-icon title="恢复为破坏性操作，请先导出当前实例备份。" />
          </section>
        </div>
        <div v-if="taskStore.tasks.length" class="ca-card recent-tasks">
          <h3 class="ca-section-title">最近任务</h3>
          <el-table :data="taskStore.tasks.slice(0, 5)" size="small">
            <el-table-column prop="id" label="#" width="60" />
            <el-table-column prop="type" label="类型" width="100" />
            <el-table-column prop="status" label="状态" width="110" />
            <el-table-column label="进度" min-width="160">
              <template #default="{ row }"><el-progress :percentage="row.progress" :stroke-width="6" /></template>
            </el-table-column>
            <el-table-column label="下载" width="100">
              <template #default="{ row }">
                <el-button v-if="row.type === 'BACKUP' && row.status === 'SUCCEEDED'" link type="primary" size="small" @click="downloadFile(systemApi.backupDownloadUrl(row.id))">下载</el-button>
              </template>
            </el-table-column>
          </el-table>
        </div>
      </el-tab-pane>
    </el-tabs>

    <el-dialog v-model="logsVisible" :title="`任务 #${logsTaskId} 日志`" width="720px">
      <div v-loading="logsLoading" class="log-box">
        <pre v-if="taskStore.logs.length">{{ taskStore.logs.join('\n') }}</pre>
        <EmptyState v-else title="暂无日志" icon="📄" />
      </div>
      <template #footer>
        <el-button @click="logsVisible = false">关闭</el-button>
        <el-button :loading="logsLoading" @click="logsTaskId && taskStore.loadLogs(logsTaskId)">刷新</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.spacer {
  flex: 1;
}
.tab-alert {
  margin-bottom: 12px;
}
.table-card {
  padding: 6px;
}
.overview-grid,
.backup-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(320px, 1fr));
  gap: 16px;
}
.hint-list {
  margin: 0;
  padding-left: 18px;
  font-size: 12px;
  color: #475569;
  line-height: 2;
}
.config-groups {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(360px, 1fr));
  gap: 14px;
}
.dirty-dot {
  color: #f59e0b;
  font-size: 10px;
}
.pager {
  display: flex;
  justify-content: flex-end;
  padding: 10px;
}
.backup-note {
  margin-top: 12px;
}
.restore-progress {
  margin-top: 12px;
}
.recent-tasks {
  margin-top: 16px;
}
.log-box {
  min-height: 220px;
  max-height: 55vh;
  overflow: auto;
  background: #0b1020;
  border-radius: 10px;
  padding: 12px;
}
pre {
  margin: 0;
  color: #d1d5db;
  font-size: 11px;
  line-height: 1.7;
  white-space: pre-wrap;
  word-break: break-all;
}
</style>