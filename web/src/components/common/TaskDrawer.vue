<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Refresh } from '@element-plus/icons-vue'
import { useUiStore } from '@/stores/ui'
import { useTaskStore } from '@/stores/task'
import type { TaskItem } from '@/api/types'
import { formatDateTime, relativeTime } from '@/utils/format'

const ui = useUiStore()
const task = useTaskStore()
const router = useRouter()

const logsVisible = ref(false)
const logsTaskId = ref<number | null>(null)
const logsLoading = ref(false)
let logsTimer: number | undefined

const filters = ref({ status: '', type: '' })

const filtered = computed(() => task.tasks)

function statusType(status: string): 'success' | 'warning' | 'danger' | 'info' | 'primary' {
  if (status === 'SUCCEEDED') return 'success'
  if (status === 'RUNNING' || status === 'QUEUED') return 'primary'
  if (status === 'FAILED' || status === 'REJECTED') return 'danger'
  if (status === 'CANCELLED') return 'info'
  return 'warning'
}

async function openLogs(id: number): Promise<void> {
  logsTaskId.value = id
  logsVisible.value = true
  logsLoading.value = true
  try {
    await task.loadLogs(id)
  } finally {
    logsLoading.value = false
  }
  if (logsTimer) window.clearInterval(logsTimer)
  logsTimer = window.setInterval(async () => {
    if (!logsVisible.value || !logsTaskId.value) return
    try {
      await task.loadLogs(logsTaskId.value)
    } catch {
      // ignore
    }
  }, 2500)
}

function closeLogs(): void {
  if (logsTimer) window.clearInterval(logsTimer)
  logsTimer = undefined
}

async function cancel(id: number): Promise<void> {
  try {
    await task.cancel(id)
    ElMessage.success('已请求取消任务')
  } catch {
    // 全局提示
  }
}

async function retry(id: number): Promise<void> {
  try {
    await task.retry(id)
    ElMessage.success('已重新提交任务')
  } catch {
    // 全局提示
  }
}

function goTaskCenter(): void {
  ui.taskDrawer = false
  void router.push('/tasks')
}

function applyFilter(): void {
  task.setFilters(filters.value.status, filters.value.type)
}

function onRowClick(row: TaskItem): void {
  void openLogs(row.id)
}
</script>

<template>
  <el-drawer
    v-model="ui.taskDrawer"
    title="任务中心"
    size="560px"
    @open="task.startPolling(2500)"
    @close="task.stopPolling(); closeLogs()"
  >
    <div class="task-toolbar">
      <el-select v-model="filters.status" placeholder="全部状态" clearable size="small" style="width: 130px" @change="applyFilter">
        <el-option label="排队中" value="QUEUED" />
        <el-option label="运行中" value="RUNNING" />
        <el-option label="成功" value="SUCCEEDED" />
        <el-option label="失败" value="FAILED" />
        <el-option label="已取消" value="CANCELLED" />
      </el-select>
      <el-select v-model="filters.type" placeholder="全部类型" clearable size="small" style="width: 130px" @change="applyFilter">
        <el-option label="扫描" value="SCAN" />
        <el-option label="缩略图" value="THUMBNAIL" />
        <el-option label="重建索引" value="REINDEX" />
        <el-option label="重建缩略图" value="REBUILD_THUMBS" />
        <el-option label="备份" value="BACKUP" />
      </el-select>
      <div class="spacer" />
      <el-button size="small" :icon="Refresh" :loading="task.loading" @click="task.load()">刷新</el-button>
    </div>

    <el-table :data="filtered" size="small" empty-text="暂无任务" @row-click="onRowClick">
      <el-table-column prop="id" label="#" width="56" />
      <el-table-column prop="type" label="类型" width="92" />
      <el-table-column label="进度" min-width="150">
        <template #default="{ row }">
          <el-progress
            :percentage="Math.max(row.progress, 0)"
            :stroke-width="8"
            :status="row.status === 'FAILED' ? 'exception' : row.status === 'SUCCEEDED' ? 'success' : undefined"
          />
          <span class="progress-text">{{ row.doneUnits }} / {{ row.totalUnits || '—' }}</span>
        </template>
      </el-table-column>
      <el-table-column label="状态" width="104">
        <template #default="{ row }">
          <el-tag :type="statusType(row.status)" size="small">{{ row.status }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="92" fixed="right">
        <template #default="{ row }">
          <el-button
            v-if="row.status === 'RUNNING' || row.status === 'QUEUED'"
            link
            type="danger"
            size="small"
            @click.stop="cancel(row.id)"
          >取消</el-button>
          <el-button
            v-else-if="row.status === 'FAILED' || row.status === 'RESUMABLE'"
            link
            type="primary"
            size="small"
            @click.stop="retry(row.id)"
          >重试</el-button>
          <el-button v-else link size="small" @click.stop="openLogs(row.id)">日志</el-button>
        </template>
      </el-table-column>
    </el-table>

    <div class="drawer-footer">
      <span class="ca-muted">共 {{ task.total }} 条 · {{ task.running }} 个进行中</span>
      <el-button link type="primary" @click="goTaskCenter">打开任务中心 →</el-button>
    </div>

    <el-dialog v-model="logsVisible" :title="`任务 #${logsTaskId} 日志`" width="680px" @closed="closeLogs">
      <div v-loading="logsLoading" class="log-box">
        <pre v-if="task.logs.length">{{ task.logs.join('\n') }}</pre>
        <EmptyState v-else title="暂无日志" description="任务开始后将输出扫描/派生进度。" icon="📄" />
      </div>
      <template #footer>
        <el-button @click="logsVisible = false">关闭</el-button>
        <el-button :loading="logsLoading" @click="logsTaskId && task.loadLogs(logsTaskId)">刷新</el-button>
      </template>
    </el-dialog>
  </el-drawer>
</template>

<style scoped>
.task-toolbar {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 12px;
}
.spacer {
  flex: 1;
}
.progress-text {
  display: block;
  font-size: 11px;
  color: var(--ca-muted);
  margin-top: 2px;
}
.drawer-footer {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-top: 14px;
  font-size: 12px;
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