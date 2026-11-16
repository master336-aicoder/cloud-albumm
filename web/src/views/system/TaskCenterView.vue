<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Refresh } from '@element-plus/icons-vue'
import type { TaskItem } from '@/api/types'
import { useTaskStore } from '@/stores/task'
import EmptyState from '@/components/common/EmptyState.vue'
import { errorMessage } from '@/utils/error'
import { formatDateTime, formatDuration } from '@/utils/format'

const store = useTaskStore()
const logsVisible = ref(false)
const logsTaskId = ref<number | null>(null)
const logsLoading = ref(false)
const autoRefresh = ref(true)
let timer: number | undefined

const stats = computed(() => {
  const running = store.tasks.filter((task) => ['RUNNING', 'QUEUED'].includes(task.status)).length
  const succeeded = store.tasks.filter((task) => task.status === 'SUCCEEDED').length
  const failed = store.tasks.filter((task) => task.status === 'FAILED').length
  return { running, succeeded, failed }
})

function statusType(status: string): 'success' | 'warning' | 'danger' | 'info' | 'primary' {
  if (status === 'SUCCEEDED') return 'success'
  if (status === 'RUNNING' || status === 'QUEUED') return 'primary'
  if (status === 'FAILED' || status === 'REJECTED') return 'danger'
  if (status === 'CANCELLED') return 'info'
  return 'warning'
}

function duration(task: TaskItem): string {
  if (!task.startedAt) return '—'
  const end = task.finishedAt ? new Date(task.finishedAt).getTime() : Date.now()
  return formatDuration(end - new Date(task.startedAt).getTime())
}

async function cancel(id: number): Promise<void> {
  try {
    await store.cancel(id)
    ElMessage.success('已请求取消')
  } catch (error) {
    ElMessage.error(errorMessage(error, '取消失败'))
  }
}

async function retry(id: number): Promise<void> {
  try {
    await store.retry(id)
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
    await store.loadLogs(task.id)
  } catch (error) {
    ElMessage.error(errorMessage(error, '加载日志失败'))
  } finally {
    logsLoading.value = false
  }
}

function applyFilters(): void {
  void store.load({ page: 1 })
}

function startAuto(): void {
  if (timer) window.clearInterval(timer)
  if (autoRefresh.value) timer = window.setInterval(() => void store.load(), 3000)
}

onMounted(async () => {
  await store.load({ page: 1 })
  startAuto()
})

onBeforeUnmount(() => {
  if (timer) window.clearInterval(timer)
})
</script>

<template>
  <div class="ca-page">
    <div class="ca-toolbar">
      <div>
        <h2 class="ca-page-title">任务中心</h2>
        <p class="ca-page-subtitle">扫描、缩略图、维护、导入与备份任务 · 共 {{ store.total }} 条</p>
      </div>
      <div class="spacer" />
      <el-switch v-model="autoRefresh" active-text="自动刷新" @change="startAuto" />
      <el-button :icon="Refresh" :loading="store.loading" @click="store.load()">刷新</el-button>
    </div>

    <div class="ca-stat-grid">
      <div class="ca-stat-card"><span>进行中</span><b>{{ stats.running }}</b></div>
      <div class="ca-stat-card"><span>本页成功</span><b>{{ stats.succeeded }}</b></div>
      <div class="ca-stat-card"><span>本页失败</span><b>{{ stats.failed }}</b></div>
      <div class="ca-stat-card"><span>总任务数</span><b>{{ store.total }}</b></div>
    </div>

    <div class="ca-filter-bar">
      <el-select v-model="store.status" placeholder="全部状态" clearable style="width: 140px" @change="applyFilters">
        <el-option label="排队中" value="QUEUED" />
        <el-option label="运行中" value="RUNNING" />
        <el-option label="成功" value="SUCCEEDED" />
        <el-option label="失败" value="FAILED" />
        <el-option label="已取消" value="CANCELLED" />
      </el-select>
      <el-select v-model="store.type" placeholder="全部类型" clearable style="width: 150px" @change="applyFilters">
        <el-option label="扫描" value="SCAN" />
        <el-option label="缩略图" value="THUMBNAIL" />
        <el-option label="重建索引" value="REINDEX" />
        <el-option label="重建缩略图" value="REBUILD_THUMBS" />
        <el-option label="校验哈希" value="VERIFY_HASH" />
        <el-option label="AI 分析" value="AI_ANALYZE" />
        <el-option label="备份" value="BACKUP" />
      </el-select>
      <span class="ca-muted">每 3 秒自动刷新</span>
    </div>

    <div v-if="!store.tasks.length && !store.loading" class="ca-card">
      <EmptyState title="暂无任务" description="触发扫描、维护或上传后，任务会出现在这里。" icon="📋" />
    </div>

    <div v-else class="ca-card table-card">
      <el-table :data="store.tasks" v-loading="store.loading" size="small">
        <el-table-column prop="id" label="#" width="64" />
        <el-table-column label="类型" width="130">
          <template #default="{ row }">
            <div class="task-type">{{ row.type }}</div>
            <div class="ca-muted small">
              <span v-if="row.libraryId">库 #{{ row.libraryId }}</span>
              <span v-if="row.backendId"> · 后端 #{{ row.backendId }}</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="进度" min-width="220">
          <template #default="{ row }">
            <el-progress
              :percentage="Math.max(row.progress, 0)"
              :stroke-width="8"
              :status="row.status === 'FAILED' ? 'exception' : row.status === 'SUCCEEDED' ? 'success' : undefined"
            />
            <div class="ca-muted small">{{ row.doneUnits }} / {{ row.totalUnits || '—' }} · {{ duration(row) }}</div>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="110">
          <template #default="{ row }"><el-tag :type="statusType(row.status)" size="small">{{ row.status }}</el-tag></template>
        </el-table-column>
        <el-table-column prop="attempt" label="重试" width="70" />
        <el-table-column label="开始时间" width="160">
          <template #default="{ row }">{{ row.startedAt ? formatDateTime(row.startedAt) : '—' }}</template>
        </el-table-column>
        <el-table-column prop="lastError" label="错误" min-width="180" show-overflow-tooltip>
          <template #default="{ row }"><span :class="{ 'error-text': row.lastError }">{{ row.lastError || '—' }}</span></template>
        </el-table-column>
        <el-table-column label="操作" width="160" fixed="right" class-name="ca-op-col">
          <template #default="{ row }">
            <el-button v-if="row.status === 'RUNNING' || row.status === 'QUEUED'" link type="danger" size="small" @click="cancel(row.id)">取消</el-button>
            <el-button v-else-if="row.status === 'FAILED' || row.status === 'RESUMABLE'" link type="primary" size="small" @click="retry(row.id)">重试</el-button>
            <el-button link size="small" @click="openLogs(row)">日志</el-button>
          </template>
        </el-table-column>
      </el-table>
      <div class="pager">
        <el-pagination
          v-model:current-page="store.page"
          :page-size="store.size"
          :total="store.total"
          layout="prev, pager, next"
          background
          @current-change="store.load()"
        />
      </div>
    </div>

    <el-drawer v-model="logsVisible" :title="`任务 #${logsTaskId} 日志`" size="680px">
      <div class="log-box" v-loading="logsLoading">
        <pre v-if="store.logs.length">{{ store.logs.join('\n') }}</pre>
        <EmptyState v-else title="暂无日志" description="任务开始后会输出进度与错误。" icon="📄" />
      </div>
      <template #footer>
        <el-button @click="logsVisible = false">关闭</el-button>
        <el-button :loading="logsLoading" @click="logsTaskId && store.loadLogs(logsTaskId)">刷新</el-button>
      </template>
    </el-drawer>
  </div>
</template>

<style scoped>
.spacer {
  flex: 1;
}
.table-card {
  padding: 6px;
}
.task-type {
  font-weight: 600;
  font-size: 12px;
}
.small {
  font-size: 10px;
}
.error-text {
  color: #dc2626;
}
.pager {
  display: flex;
  justify-content: flex-end;
  padding: 10px;
}
.log-box {
  min-height: 260px;
  max-height: 70vh;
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