<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { useUploader } from '@/composables/useUploader'
import { useLibraryStore } from '@/stores/library'
import { useTaskStore } from '@/stores/task'
import { storageApi } from '@/api/modules/storage'
import { isDesktop, native } from '@/desktop/bridge'
import { formatBytes } from '@/utils/format'

const library = useLibraryStore()
const taskStore = useTaskStore()
const uploader = useUploader(() => {
  void taskStore.load()
  void native.notify('CloudAlbum 上传完成', '文件已上传并开始索引', true)
})

const dragging = ref(false)
const backendId = ref<number | null>(null)
const localInput = ref<HTMLInputElement | null>(null)
let dragDepth = 0

const activeTasks = computed(() =>
  uploader.tasks.value.filter((item) => ['queued', 'hashing', 'uploading', 'finishing', 'paused'].includes(item.state))
)
const summary = computed(() => {
  const list = uploader.tasks.value
  const done = list.filter((item) => item.state === 'completed').length
  const failed = list.filter((item) => item.state === 'failed').length
  return { done, failed, total: list.length }
})

async function resolveBackend(): Promise<number | null> {
  if (backendId.value) return backendId.value
  try {
    const backends = await storageApi.list()
    backendId.value = backends.find((item) => !item.readOnly)?.id ?? null
  } catch {
    backendId.value = null
  }
  return backendId.value
}

async function enqueue(files: File[]): Promise<void> {
  if (!files.length) return
  if (!library.currentId) {
    ElMessage.warning('请先选择媒体库')
    return
  }
  const target = await resolveBackend()
  if (!target) {
    ElMessage.warning('没有可写存储后端，请先在「存储设置」创建')
    return
  }
  uploader.enqueue(files, {
    libraryId: library.currentId,
    backendId: target,
    targetPath: '',
    conflictPolicy: 'RENAME'
  })
  void native.notify('CloudAlbum 已开始上传', `${files.length} 个文件已加入队列`, true)
}

function onDragEnter(event: DragEvent): void {
  if (!isDesktop || !event.dataTransfer?.types.includes('Files')) return
  dragDepth += 1
  dragging.value = true
}

function onDragLeave(): void {
  dragDepth = Math.max(0, dragDepth - 1)
  if (dragDepth === 0) dragging.value = false
}

function onDrop(event: DragEvent): void {
  if (!isDesktop) return
  event.preventDefault()
  dragDepth = 0
  dragging.value = false
  const files = Array.from(event.dataTransfer?.files ?? []).filter((file) => file.size > 0)
  void enqueue(files)
}

function onDragOver(event: DragEvent): void {
  if (!isDesktop) return
  event.preventDefault()
  if (event.dataTransfer) event.dataTransfer.dropEffect = 'copy'
}

function pickFiles(): void {
  localInput.value?.click()
}

function onPicked(event: Event): void {
  const input = event.target as HTMLInputElement
  const files = Array.from(input.files ?? [])
  input.value = ''
  void enqueue(files)
}

onMounted(() => {
  if (!isDesktop) return
  window.addEventListener('dragenter', onDragEnter)
  window.addEventListener('dragleave', onDragLeave)
  window.addEventListener('dragover', onDragOver)
  window.addEventListener('drop', onDrop)
  void library.load()
})

onBeforeUnmount(() => {
  window.removeEventListener('dragenter', onDragEnter)
  window.removeEventListener('dragleave', onDragLeave)
  window.removeEventListener('dragover', onDragOver)
  window.removeEventListener('drop', onDrop)
})
</script>

<template>
  <div v-if="isDesktop" class="desktop-drop-root">
    <transition name="fade">
      <div v-if="dragging" class="drop-overlay">
        <div class="drop-card">
          <div class="drop-icon">＋</div>
          <h3>松开以上传到当前媒体库</h3>
          <p>{{ library.current?.name || '未选择媒体库' }}</p>
          <small>支持图片 / 视频 · 自动分片与断点续传</small>
        </div>
      </div>
    </transition>

    <div v-if="activeTasks.length || summary.done || summary.failed" class="upload-dock">
      <div class="dock-head">
        <b>上传队列</b>
        <span class="ca-muted">
          {{ activeTasks.length }} 进行中 · {{ summary.done }} 完成
          <template v-if="summary.failed"> · {{ summary.failed }} 失败</template>
        </span>
        <div class="spacer" />
        <el-button link size="small" @click="pickFiles">添加文件</el-button>
        <el-button link size="small" @click="uploader.clearCompleted()">清理</el-button>
      </div>
      <ul class="dock-list">
        <li v-for="item in uploader.tasks.value.slice(0, 6)" :key="item.id">
          <span class="name" :title="item.name">{{ item.name }}</span>
          <span class="size">{{ formatBytes(item.size) }}</span>
          <el-progress
            :percentage="item.progress"
            :stroke-width="5"
            :status="item.state === 'failed' ? 'exception' : item.state === 'completed' ? 'success' : undefined"
            class="bar"
          />
          <span class="state">{{ item.state === 'uploading' ? `${item.progress}%` : item.state }}</span>
          <el-button v-if="item.state === 'failed'" link size="small" type="primary" @click="uploader.retry(item.id)">重试</el-button>
        </li>
      </ul>
    </div>

    <input ref="localInput" type="file" multiple hidden @change="onPicked" />
  </div>
</template>

<style scoped>
.desktop-drop-root {
  display: contents;
}
.drop-overlay {
  position: fixed;
  inset: 0;
  z-index: 2500;
  display: grid;
  place-items: center;
  background: rgba(15, 23, 42, 0.55);
  backdrop-filter: blur(3px);
}
.drop-card {
  width: min(440px, 86vw);
  padding: 34px 26px;
  border-radius: 18px;
  border: 2px dashed rgba(255, 255, 255, 0.65);
  background: rgba(30, 41, 59, 0.86);
  color: #fff;
  text-align: center;
  box-shadow: 0 24px 70px rgba(0, 0, 0, 0.4);
}
.drop-icon {
  font-size: 40px;
  line-height: 1;
  margin-bottom: 8px;
  color: #a5b4fc;
}
.drop-card h3 {
  margin: 0 0 6px;
  font-size: 17px;
}
.drop-card p {
  margin: 0 0 6px;
  font-size: 13px;
  color: #cbd5e1;
}
.drop-card small {
  color: #94a3b8;
  font-size: 11px;
}
.upload-dock {
  position: fixed;
  right: 20px;
  bottom: 20px;
  z-index: 2200;
  width: min(430px, calc(100vw - 40px));
  background: rgba(255, 255, 255, 0.98);
  border: 1px solid var(--ca-border);
  border-radius: 13px;
  box-shadow: 0 18px 46px rgba(15, 23, 42, 0.18);
  padding: 10px 12px;
}
.dock-head {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12px;
}
.spacer {
  flex: 1;
}
.dock-list {
  list-style: none;
  margin: 6px 0 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 5px;
}
.dock-list li {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 11px;
}
.dock-list .name {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.dock-list .size,
.dock-list .state {
  color: var(--ca-muted);
  flex-shrink: 0;
}
.bar {
  width: 92px;
  flex-shrink: 0;
}
.fade-enter-active,
.fade-leave-active {
  transition: opacity 0.15s ease;
}
.fade-enter-from,
.fade-leave-to {
  opacity: 0;
}
</style>