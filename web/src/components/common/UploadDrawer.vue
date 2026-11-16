<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { UploadFilled } from '@element-plus/icons-vue'
import type { Backend } from '@/api/types'
import { storageApi } from '@/api/modules/storage'
import { useUploader } from '@/composables/useUploader'
import { useLibraryStore } from '@/stores/library'
import { useTaskStore } from '@/stores/task'
import { useUiStore } from '@/stores/ui'
import { formatBytes } from '@/utils/format'

const ui = useUiStore()
const library = useLibraryStore()
const taskStore = useTaskStore()

const uploader = useUploader(() => {
  void taskStore.load()
})

const backends = ref<Backend[]>([])
const loadingBackends = ref(false)
const selectedLibrary = ref<number | null>(null)
const selectedBackend = ref<number | null>(null)
const targetPath = ref('')
const conflictPolicy = ref<'SKIP' | 'OVERWRITE' | 'RENAME' | 'KEEP_BOTH'>('RENAME')
const dragActive = ref(false)
const fileInput = ref<HTMLInputElement | null>(null)

const writableBackends = computed(() => backends.value.filter((item) => !item.readOnly))

const stateLabel: Record<string, string> = {
  queued: '排队中',
  hashing: '计算校验值',
  uploading: '上传中',
  paused: '已暂停',
  finishing: '提交入库',
  completed: '已完成',
  failed: '失败',
  cancelled: '已取消'
}

async function loadBackends(): Promise<void> {
  loadingBackends.value = true
  try {
    backends.value = await storageApi.list()
    if (!selectedBackend.value || !writableBackends.value.some((item) => item.id === selectedBackend.value)) {
      selectedBackend.value = writableBackends.value[0]?.id ?? null
    }
  } catch {
    // 全局提示
  } finally {
    loadingBackends.value = false
  }
}

function onOpen(): void {
  void loadBackends()
  if (!library.libraries.length) void library.load()
  if (!selectedLibrary.value) selectedLibrary.value = library.currentId
}

watch(() => ui.uploadDrawer, (open) => {
  if (open) onOpen()
})

watch(() => library.currentId, (id) => {
  if (!selectedLibrary.value) selectedLibrary.value = id
})

function pickFiles(): void {
  fileInput.value?.click()
}

function onFiles(files: FileList | null): void {
  if (!files || !files.length) return
  if (!selectedLibrary.value) {
    ElMessage.warning('请先选择目标媒体库')
    return
  }
  if (!selectedBackend.value) {
    ElMessage.warning('请先选择可写存储后端')
    return
  }
  uploader.enqueue(Array.from(files), {
    libraryId: selectedLibrary.value,
    backendId: selectedBackend.value,
    targetPath: targetPath.value.trim(),
    conflictPolicy: conflictPolicy.value
  })
  if (fileInput.value) fileInput.value.value = ''
}

function onDrop(event: DragEvent): void {
  dragActive.value = false
  onFiles(event.dataTransfer?.files ?? null)
}

function onFileInput(event: Event): void {
  const input = event.target as HTMLInputElement
  onFiles(input.files)
  input.value = ''
}

function openTaskDrawer(): void {
  ui.taskDrawer = true
}
</script>

<template>
  <el-drawer v-model="ui.uploadDrawer" title="上传到媒体库" size="580px" @open="onOpen">
    <div class="upload-config">
      <el-form label-width="92px" label-position="left">
        <el-form-item label="目标媒体库">
          <el-select v-model="selectedLibrary" placeholder="选择媒体库" style="width: 100%">
            <el-option v-for="item in library.libraries" :key="item.id" :label="item.name" :value="item.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="存储后端">
          <el-select
            v-model="selectedBackend"
            placeholder="选择可写后端"
            style="width: 100%"
            :loading="loadingBackends"
          >
            <el-option
              v-for="item in writableBackends"
              :key="item.id"
              :label="`${item.name}（${item.protocol}）`"
              :value="item.id"
            />
          </el-select>
          <div v-if="!loadingBackends && !writableBackends.length" class="form-tip">
            没有可写后端。请先在「存储设置」创建，或关闭只读开关。
          </div>
        </el-form-item>
        <el-form-item label="落位目录">
          <el-input v-model="targetPath" placeholder="留空使用库默认，如 2026/11/" />
        </el-form-item>
        <el-form-item label="同名策略">
          <el-select v-model="conflictPolicy" style="width: 100%">
            <el-option label="重命名（保留两者）" value="RENAME" />
            <el-option label="跳过" value="SKIP" />
            <el-option label="覆盖" value="OVERWRITE" />
            <el-option label="保留两者" value="KEEP_BOTH" />
          </el-select>
        </el-form-item>
      </el-form>
    </div>

    <div
      class="dropzone"
      :class="{ active: dragActive, disabled: !selectedLibrary || !selectedBackend }"
      role="button"
      tabindex="0"
      @click="pickFiles"
      @keydown.enter.prevent="pickFiles"
      @dragover.prevent="dragActive = true"
      @dragleave.prevent="dragActive = false"
      @drop.prevent="onDrop"
    >
      <el-icon :size="34"><UploadFilled /></el-icon>
      <p><b>拖拽文件到这里</b>，或点击选择</p>
      <span class="ca-muted">支持图片 / 视频；单文件 ≤ 20 GB，自动分片、断点续传与秒传</span>
      <input ref="fileInput" type="file" multiple hidden @change="onFileInput" />
    </div>

    <div class="queue-head">
      <span>上传队列（{{ uploader.tasks.value.length }}）</span>
      <div class="spacer" />
      <span class="ca-muted">上传中 {{ uploader.uploading.value }} · 暂停 {{ uploader.paused.value }}</span>
      <el-button link size="small" @click="uploader.clearCompleted()">清理已结束</el-button>
    </div>

    <div v-if="!uploader.tasks.value.length" class="queue-empty ca-muted">
      选择文件后开始分片上传；完成后会自动触发索引并出现在时间轴。
    </div>
    <ul v-else class="queue">
      <li v-for="item in uploader.tasks.value" :key="item.id" class="queue-item">
        <div class="queue-main">
          <div class="queue-name" :title="item.name">{{ item.name }}</div>
          <div class="queue-meta">
            <span>{{ formatBytes(item.size) }}</span>
            <span>{{ stateLabel[item.state] ?? item.state }}</span>
            <span v-if="item.state === 'uploading'">{{ item.progress }}%</span>
          </div>
          <el-progress
            :percentage="item.progress"
            :stroke-width="6"
            :status="item.state === 'failed' ? 'exception' : item.state === 'completed' ? 'success' : undefined"
          />
          <div v-if="item.error" class="queue-error">{{ item.error }}</div>
        </div>
        <div class="queue-actions">
          <el-button
            v-if="['hashing', 'uploading', 'finishing', 'queued'].includes(item.state)"
            link
            size="small"
            @click="uploader.pause(item.id)"
          >暂停</el-button>
          <el-button v-if="item.state === 'paused'" link size="small" type="primary" @click="uploader.resume(item.id)">继续</el-button>
          <el-button v-if="item.state === 'failed'" link size="small" type="primary" @click="uploader.retry(item.id)">重试</el-button>
          <el-button v-if="['completed', 'cancelled', 'failed'].includes(item.state)" link size="small" @click="uploader.remove(item.id)">移除</el-button>
          <el-button v-if="!['completed', 'cancelled'].includes(item.state)" link size="small" type="danger" @click="uploader.cancel(item.id)">取消</el-button>
        </div>
      </li>
    </ul>

    <template #footer>
      <div class="upload-footer">
        <el-button @click="openTaskDrawer">查看任务</el-button>
        <el-button @click="ui.uploadDrawer = false">关闭</el-button>
      </div>
    </template>
  </el-drawer>
</template>

<style scoped>
.upload-config {
  margin-bottom: 12px;
}
.form-tip {
  font-size: 11px;
  color: var(--ca-muted);
  margin-top: 4px;
  line-height: 1.5;
}
.dropzone {
  border: 1.5px dashed #c7d2fe;
  background: #f8faff;
  border-radius: 12px;
  padding: 26px 18px;
  text-align: center;
  cursor: pointer;
  transition: all 0.16s ease;
  outline: none;
}
.dropzone:hover,
.dropzone:focus-visible,
.dropzone.active {
  border-color: var(--ca-brand);
  background: #eef2ff;
}
.dropzone.disabled {
  opacity: 0.6;
}
.dropzone p {
  margin: 8px 0 4px;
  font-size: 14px;
}
.dropzone span {
  font-size: 11px;
}
.queue-head {
  display: flex;
  align-items: center;
  gap: 8px;
  margin: 18px 0 8px;
  font-size: 13px;
  font-weight: 600;
}
.spacer {
  flex: 1;
}
.queue-empty {
  font-size: 12px;
  padding: 14px 0;
}
.queue {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.queue-item {
  display: flex;
  gap: 10px;
  align-items: flex-start;
  padding: 10px;
  border: 1px solid var(--ca-border);
  border-radius: 10px;
}
.queue-main {
  flex: 1;
  min-width: 0;
}
.queue-name {
  font-size: 13px;
  font-weight: 600;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.queue-meta {
  display: flex;
  gap: 12px;
  font-size: 11px;
  color: var(--ca-muted);
  margin: 3px 0 6px;
}
.queue-error {
  color: #dc2626;
  font-size: 11px;
  margin-top: 4px;
  word-break: break-all;
}
.queue-actions {
  display: flex;
  gap: 2px;
  flex-wrap: wrap;
  justify-content: flex-end;
  max-width: 120px;
}
.upload-footer {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
}
</style>