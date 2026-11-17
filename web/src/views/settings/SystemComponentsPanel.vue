<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Refresh } from '@element-plus/icons-vue'
import type { ComponentStatus, SystemComponentItem, SystemComponents } from '@/api/types'
import { faceApi, type FaceInstallTaskView, type FaceVerifyResult } from '@/api/modules/face'
import { systemApi } from '@/api/modules/system'
import { errorMessage } from '@/utils/error'
import { formatBytes, formatDateTime } from '@/utils/format'
import { FACE_STAGE_TEXT, failureText } from './faceFailure'

const route = useRoute()
const data = ref<SystemComponents | null>(null)
const loading = ref(false)
const error = ref('')
const installing = ref(false)
const reloading = ref(false)
const verifying = ref(false)
const installView = ref<FaceInstallTaskView | null>(null)
const verifyResult = ref<FaceVerifyResult | null>(null)
let pollTimer: number | null = null

const statusMeta: Record<ComponentStatus, { label: string; type: 'success' | 'warning' | 'danger' | 'info' }> = {
  NORMAL: { label: '正常', type: 'success' },
  DEGRADED: { label: '降级', type: 'warning' },
  MISSING: { label: '缺失', type: 'danger' },
  UNKNOWN: { label: '未知', type: 'info' }
}

const faceItem = computed(() => data.value?.components.find((item) => item.id === 'face.model'))
const installEnabled = computed(() => Boolean(faceItem.value?.detail?.installEnabled))
const canInstall = computed(() => installEnabled.value && !installing.value && faceItem.value?.status !== 'UNKNOWN')
const canReinstall = computed(() => canInstall.value && faceItem.value?.status === 'NORMAL')

const toolGroups = computed(() => {
  const groups = new Map<string, SystemComponentItem[]>()
  for (const item of data.value?.toolchain ?? []) {
    const key = item.groupLabel || '工具包'
    if (!groups.has(key)) groups.set(key, [])
    groups.get(key)!.push(item)
  }
  return Array.from(groups.entries())
})

function meta(status: ComponentStatus): { label: string; type: 'success' | 'warning' | 'danger' | 'info' } {
  return statusMeta[status] ?? statusMeta.UNKNOWN
}

function stopPolling(): void {
  if (pollTimer !== null) {
    window.clearInterval(pollTimer)
    pollTimer = null
  }
}

async function load(): Promise<void> {
  if (loading.value) return
  loading.value = true
  error.value = ''
  try {
    data.value = await systemApi.components()
  } catch (e) {
    const status = (e as { status?: number }).status
    error.value = status === 404 ? '状态接口不可用（后端版本过低）' : errorMessage(e, '加载组件状态失败')
  } finally {
    loading.value = false
  }
}

async function startInstall(reinstall: boolean): Promise<void> {
  if (!canInstall.value) return
  try {
    await ElMessageBox.confirm(
      '将下载约 13 MB 模型文件，需要联网。YuNet 为 MIT 许可；buffalo_sc 权重仅限非商业研究用途，不得再分发。是否继续？',
      reinstall ? '重装人脸模型' : '安装人脸模型',
      { type: 'warning', confirmButtonText: '开始下载', cancelButtonText: '取消' }
    )
  } catch {
    return
  }
  installing.value = true
  installView.value = null
  try {
    const accepted = await faceApi.install(reinstall)
    ElMessage.success(`安装任务已提交 #${accepted.taskId}${accepted.existing ? '（复用进行中任务）' : ''}`)
    stopPolling()
    pollTimer = window.setInterval(async () => {
      if (!installView.value && accepted.taskId === null) return
      try {
        const view = await faceApi.installStatus(accepted.taskId)
        installView.value = view
        if (['SUCCEEDED', 'FAILED', 'CANCELLED'].includes(view.status)) {
          stopPolling()
          installing.value = false
          if (view.status === 'SUCCEEDED') ElMessage.success('人脸模型安装完成')
          else if (view.status === 'CANCELLED') ElMessage.info('安装已取消')
          else ElMessage.error(`安装失败：${failureText(view.failureCategory)}`)
          await load()
        }
      } catch {
        stopPolling()
        installing.value = false
      }
    }, 1000)
  } catch (e) {
    installing.value = false
    ElMessage.error(errorMessage(e, '提交安装任务失败'))
  }
}

async function cancelInstall(): Promise<void> {
  if (!installView.value) return
  try {
    await faceApi.cancelInstall(installView.value.taskId)
    ElMessage.info('已请求取消安装')
  } catch (e) {
    ElMessage.error(errorMessage(e, '取消失败'))
  }
}

async function reloadEngine(): Promise<void> {
  if (reloading.value) return
  reloading.value = true
  try {
    await faceApi.reloadEngine()
    stopPolling()
    let attempts = 0
    pollTimer = window.setInterval(async () => {
      attempts += 1
      try {
        const models = await faceApi.models()
        const first = models[0]
        if (first && first.engineState !== 'RELOADING' && first.lastReloadResult) {
          stopPolling()
          reloading.value = false
          if (first.lastReloadResult === 'SUCCEEDED') {
            ElMessage.success(`引擎重载成功（${first.lastReloadElapsedMs ?? 0} ms）`)
          } else if (first.available) {
            ElMessage.warning(`重载失败，仍在使用旧模型（${failureText(first.lastReloadCategory)}）`)
          } else {
            ElMessage.error(`重载失败（${failureText(first.lastReloadCategory)}），请修复模型或重启后端`)
          }
          await load()
        } else if (attempts >= 35) {
          stopPolling()
          reloading.value = false
          ElMessage.warning('重载结果超时，请稍后重新检测')
        }
      } catch {
        stopPolling()
        reloading.value = false
      }
    }, 1000)
  } catch (e) {
    reloading.value = false
    ElMessage.error(errorMessage(e, '重载失败'))
  }
}

async function verifyLocal(): Promise<void> {
  if (verifying.value) return
  verifying.value = true
  try {
    verifyResult.value = await faceApi.verifyLocal()
    if (verifyResult.value.verdict === 'OK') ElMessage.success('本地模型校验通过')
    else if (verifyResult.value.verdict === 'NOT_INSTALLED') ElMessage.info('本地未安装模型')
    else ElMessage.warning('本地模型校验未通过')
  } catch (e) {
    ElMessage.error(errorMessage(e, '校验失败'))
  } finally {
    verifying.value = false
  }
}

function highlightFocus(): void {
  if (route.query.focus !== 'face.model') return
  void nextTick(() => {
    const element = document.querySelector('[data-component-id="face.model"]')
    if (!element) return
    element.scrollIntoView({ block: 'center' })
    element.classList.add('is-highlight')
    window.setTimeout(() => element.classList.remove('is-highlight'), 2500)
  })
}

watch(() => route.query.focus, highlightFocus)
onMounted(async () => {
  await load()
  highlightFocus()
})
onBeforeUnmount(stopPolling)
</script>

<template>
  <div class="components-panel">
    <el-alert v-if="error" class="panel-alert" :title="error" type="warning" :closable="false" show-icon />
    <div class="ca-toolbar">
      <span v-if="data" class="ca-muted">检测时间：{{ formatDateTime(data.checkedAt) }}</span>
      <div class="spacer" />
      <el-button :icon="Refresh" :loading="loading" @click="load">重新检测</el-button>
    </div>
    <el-alert v-if="data" class="panel-alert" :title="data.snapshotNote" type="info" :closable="false" show-icon />

    <section class="ca-card">
      <h3 class="ca-section-title">组件状态（{{ data?.components.length ?? 0 }}）</h3>
      <div
        v-for="item in data?.components ?? []"
        :key="item.id"
        class="component-row"
        :data-status="item.status"
        :data-component-id="item.id"
      >
        <div class="component-head">
          <b>{{ item.name }}</b>
          <el-tag :type="meta(item.status).type" size="small">{{ meta(item.status).label }}</el-tag>
          <span class="ca-muted">{{ item.summary }}</span>
        </div>
        <p v-if="item.hint" class="component-hint">{{ item.hint }}</p>

        <div v-if="item.id === 'face.model'" class="component-actions">
          <el-button
            v-if="item.status !== 'NORMAL'"
            type="primary"
            size="small"
            :loading="installing"
            :disabled="!canInstall"
            data-action="install-face-model"
            @click="startInstall(false)"
          >安装/修复</el-button>
          <el-button
            v-if="item.status === 'NORMAL'"
            size="small"
            :loading="installing"
            :disabled="!canReinstall"
            data-action="reinstall-face-model"
            @click="startInstall(true)"
          >重装</el-button>
          <el-button
            size="small"
            :loading="reloading"
            :disabled="installing || reloading || item.status === 'UNKNOWN'"
            data-action="reload-face-engine"
            @click="reloadEngine"
          >重新加载引擎</el-button>
          <el-button
            size="small"
            :loading="verifying"
            :disabled="installing || item.status === 'UNKNOWN'"
            data-action="verify-face-model"
            @click="verifyLocal"
          >离线校验</el-button>
          <el-button size="small" :icon="Refresh" :loading="loading" data-action="recheck-components" @click="load">重新检测</el-button>
        </div>

        <div
          v-if="item.id === 'face.model' && (installing || installView)"
          class="install-progress"
          data-face-install-progress
          :data-stage="installView?.stage ?? 'DOWNLOAD'"
          :data-progress="installView?.progress ?? ''"
        >
          <span>{{ FACE_STAGE_TEXT[installView?.stage ?? 'DOWNLOAD'] ?? installView?.stage }}</span>
          <el-progress
            v-if="installView?.progress != null"
            :percentage="installView.progress"
            :stroke-width="6"
            style="width: 220px"
          />
          <span v-else-if="installView?.doneBytes" class="ca-muted">已下载 {{ formatBytes(installView.doneBytes) }}</span>
          <el-button v-if="installing" link type="danger" size="small" @click="cancelInstall">取消</el-button>
        </div>
        <p
          v-if="item.id === 'face.model' && installView && !installing"
          class="install-result"
          data-face-install-result
          :data-category="installView.failureCategory ?? ''"
          :data-task-id="installView.taskId"
        >
          任务 #{{ installView.taskId }}：{{ installView.status }}
          <template v-if="installView.failureCategory">（{{ failureText(installView.failureCategory) }}）</template>
        </p>
        <p v-if="item.id === 'face.model' && verifyResult" class="component-hint">
          校验结果：{{ verifyResult.verdict }}；
          <span v-for="file in verifyResult.files" :key="file.fileName">
            {{ file.fileName }}={{ file.result }}({{ file.bytes }}B)
          </span>
        </p>
      </div>
    </section>

    <section v-for="[label, items] in toolGroups" :key="label" class="ca-card">
      <h3 class="ca-section-title">{{ label }}</h3>
      <div v-for="item in items" :key="item.id" class="component-row" :data-status="item.status">
        <div class="component-head">
          <b>{{ item.name }}</b>
          <el-tag :type="meta(item.status).type" size="small">{{ meta(item.status).label }}</el-tag>
          <span class="ca-muted">{{ item.summary }}</span>
        </div>
        <p v-if="item.hint" class="component-hint">{{ item.hint }}</p>
      </div>
    </section>
  </div>
</template>

<style scoped>
.components-panel {
  display: grid;
  gap: 14px;
}
.panel-alert {
  margin-bottom: 0;
}
.component-row {
  padding: 10px 4px;
  border-bottom: 1px solid #f1f5f9;
}
.component-row:last-child {
  border-bottom: none;
}
.component-row.is-highlight {
  background: #eef6ff;
  border-radius: 8px;
  transition: background 0.2s ease;
}
.component-head {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}
.component-head b {
  min-width: 120px;
  font-size: 13px;
}
.component-hint {
  margin: 6px 0 0;
  font-size: 12px;
  color: #b45309;
  user-select: text;
}
.component-actions {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
  margin-top: 8px;
}
.install-progress {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-top: 8px;
  font-size: 12px;
  color: #475569;
}
.install-result {
  margin: 6px 0 0;
  font-size: 12px;
  color: #475569;
}
</style>