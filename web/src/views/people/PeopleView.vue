<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Aim, Camera, Refresh, Search, User } from '@element-plus/icons-vue'
import type { Person } from '@/api/types'
import { peopleApi } from '@/api/modules/organize'
import { faceApi, type ModelInfo } from '@/api/modules/face'
import { taskApi } from '@/api/modules/task'
import { withToken } from '@/api/token'
import { useLibraryStore } from '@/stores/library'
import { useAuthStore } from '@/stores/auth'
import EmptyState from '@/components/common/EmptyState.vue'
import { contractHint, errorMessage, isContractPending } from '@/utils/error'

const router = useRouter()
const library = useLibraryStore()
const auth = useAuthStore()

const people = ref<Person[]>([])
const loading = ref(false)
const pending = ref(false)
const errorText = ref('')
const keyword = ref('')
const libraryFilter = ref<number | null>(null)
const mergeSource = ref<Person | null>(null)
const mergeTarget = ref<number | null>(null)
const mergeVisible = ref(false)
const models = ref<ModelInfo[]>([])
const threshold = ref(0.45)
const faceRunning = ref(false)

const modelsReady = computed(() =>
  models.value.some((model) => model.kind === 'FACE_DETECT' && model.available) &&
  models.value.some((model) => model.kind === 'FACE_EMBED' && model.available)
)

function currentLibraryId(): number | null {
  return libraryFilter.value ?? library.currentId ?? null
}

async function loadModels(): Promise<void> {
  models.value = await faceApi.models().catch(() => [])
}

async function indexFaces(): Promise<void> {
  const id = currentLibraryId()
  if (!id) {
    ElMessage.warning('请先选择媒体库')
    return
  }
  faceRunning.value = true
  try {
    const task = await faceApi.index(id)
    ElMessage.success(`人脸索引任务已提交 #${task.taskId}`)
  } catch (error) {
    ElMessage.error(errorMessage(error, '提交人脸索引失败'))
  } finally {
    faceRunning.value = false
  }
}

async function clusterFaces(): Promise<void> {
  const id = currentLibraryId()
  if (!id) {
    ElMessage.warning('请先选择媒体库')
    return
  }
  faceRunning.value = true
  try {
    const task = await faceApi.cluster(id, threshold.value)
    ElMessage.success(`聚类任务已提交 #${task.taskId}（阈值 ${threshold.value}）`)
  } catch (error) {
    ElMessage.error(errorMessage(error, '提交聚类失败'))
  } finally {
    faceRunning.value = false
  }
}

async function resetPerson(person: Person): Promise<void> {
  try {
    await ElMessageBox.confirm('重置后该人物的人脸关联会被解除，可用“聚类”重新生成，确认继续？', '重置人物聚类', {
      type: 'warning'
    })
    await faceApi.reset(person.id)
    ElMessage.success('已重置人物聚类')
    await load()
  } catch (error) {
    if (error === 'cancel' || error === 'close') return
    ElMessage.error(errorMessage(error, '重置失败'))
  }
}

async function waitTask(taskId: number, timeoutMs = 180000): Promise<boolean> {
  const started = Date.now()
  while (Date.now() - started < timeoutMs) {
    await new Promise((resolve) => setTimeout(resolve, 1500))
    const task = await taskApi.get(taskId).catch(() => null)
    if (!task) continue
    if (task.status === 'SUCCEEDED') return true
    if (task.status === 'FAILED' || task.status === 'CANCELLED') return false
  }
  return false
}

/** 手动触发“人物识别”：人脸索引 → 等待完成 → 自动聚类。 */
async function recognizePeople(): Promise<void> {
  const id = currentLibraryId()
  if (!id) {
    ElMessage.warning('请先选择媒体库')
    return
  }
  faceRunning.value = true
  try {
    const index = await faceApi.index(id)
    ElMessage.info(`人物识别：人脸索引 #${index.taskId} 已提交，完成后自动聚类`)
    const ok = await waitTask(index.taskId)
    if (!ok) {
      ElMessage.warning('人脸索引未成功或超时，已跳过聚类')
      return
    }
    const cluster = await faceApi.cluster(id, threshold.value)
    const clustered = await waitTask(cluster.taskId)
    if (!clustered) {
      ElMessage.warning(`人脸索引 #${index.taskId} 完成，但聚类 #${cluster.taskId} 未成功或超时`)
      await load()
      return
    }
    ElMessage.success(`人物识别完成：索引 #${index.taskId} → 聚类 #${cluster.taskId}`)
    await load()
  } catch (error) {
    ElMessage.error(errorMessage(error, '提交人物识别失败'))
  } finally {
    faceRunning.value = false
  }
}

const filtered = computed(() => {
  const q = keyword.value.trim().toLowerCase()
  return people.value.filter((item) => !q || item.name.toLowerCase().includes(q))
})

async function load(): Promise<void> {
  loading.value = true
  pending.value = false
  errorText.value = ''
  try {
    const page = await peopleApi.list({ libraryId: libraryFilter.value ?? library.currentId ?? undefined, size: 200 })
    people.value = page.items
  } catch (error) {
    if (isContractPending(error)) {
      pending.value = true
      errorText.value = contractHint(error, '§7.4 API-ORG-06/08') ?? ''
    } else {
      errorText.value = errorMessage(error)
    }
  } finally {
    loading.value = false
  }
}

async function rename(person: Person): Promise<void> {
  try {
    const { value } = await ElMessageBox.prompt('人物名称', '命名人物', {
      inputValue: person.name,
      confirmButtonText: '保存',
      cancelButtonText: '取消',
      inputPattern: /^.{1,64}$/,
      inputErrorMessage: '名称长度需为 1–64'
    })
    const updated = await peopleApi.rename(person.id, value.trim())
    const index = people.value.findIndex((item) => item.id === person.id)
    if (index >= 0) people.value.splice(index, 1, { ...person, ...updated })
    ElMessage.success('已更新人物名称')
  } catch (error) {
    if (error === 'cancel' || error === 'close') return
    if (isContractPending(error)) ElMessage.warning(contractHint(error, '§7.4 API-ORG-06') ?? '')
    else ElMessage.error(errorMessage(error))
  }
}

function openMerge(person: Person): void {
  mergeSource.value = person
  mergeTarget.value = null
  mergeVisible.value = true
}

async function merge(): Promise<void> {
  if (!mergeSource.value || !mergeTarget.value) return
  try {
    await peopleApi.merge(mergeSource.value.id, mergeTarget.value)
    ElMessage.success('人物已合并')
    mergeVisible.value = false
    await load()
  } catch (error) {
    if (isContractPending(error)) ElMessage.warning(contractHint(error, '§7.4 API-ORG-08') ?? '')
    else ElMessage.error(errorMessage(error))
  }
}

function open(person: Person): void {
  void router.push({ name: 'person-detail', params: { id: person.id } })
}

onMounted(async () => {
  if (!library.libraries.length) await library.load()
  await loadModels()
  await load()
})
</script>

<template>
  <div class="ca-page">
    <div class="ca-toolbar">
      <div>
        <h2 class="ca-page-title">人物</h2>
        <p class="ca-page-subtitle">人脸聚类结果 · 命名与合并只影响索引，不修改原件</p>
      </div>
      <div class="spacer" />
      <el-input v-model="keyword" placeholder="搜索人物" clearable :prefix-icon="Search" style="width: 180px" />
      <el-select v-model="libraryFilter" placeholder="全部媒体库" clearable style="width: 160px" @change="load">
        <el-option v-for="item in library.libraries" :key="item.id" :label="item.name" :value="item.id" />
      </el-select>
      <el-input-number v-model="threshold" :min="0.35" :max="0.55" :step="0.01" :precision="2"
                       size="small" :disabled="!modelsReady" />
      <el-button type="primary" :icon="Camera" :disabled="!modelsReady" :loading="faceRunning" @click="recognizePeople">人物识别</el-button>
      <el-button :icon="Aim" :disabled="!modelsReady" :loading="faceRunning" @click="clusterFaces">聚类</el-button>
      <el-button :icon="Refresh" :loading="loading" @click="load">刷新</el-button>
    </div>

    <div v-if="loading" class="ca-card">
      <el-skeleton :rows="5" animated />
    </div>

    <div v-else-if="pending" class="ca-card">
      <EmptyState
        title="人物接口待接入"
        :description="errorText"
        icon="👤"
        pending
        :error="errorText"
        @retry="load"
      />
    </div>

    <div v-else-if="!filtered.length" class="ca-card">
      <EmptyState
        title="还没有人物聚类"
        description="安装本地模型（scripts/fetch-face-models）后，点击上方“索引人脸”生成聚类；也可在任务中心查看进度。"
        icon="👤"
      />
    </div>

    <div v-else class="people-grid">
      <article
        v-for="person in filtered"
        :key="person.id"
        class="person-card ca-card"
        tabindex="0"
        @click="open(person)"
        @keydown.enter="open(person)"
      >
        <div class="avatar">
          <img v-if="person.coverUrl" :src="withToken(person.coverUrl)" :alt="person.name" loading="lazy" />
          <el-icon v-else :size="30"><User /></el-icon>
        </div>
        <h3>{{ person.name || '未命名人物' }}</h3>
        <p class="ca-muted">{{ person.faceCount ?? person.assetCount }} 张照片</p>
        <el-tag v-if="person.needsReview" size="small" type="warning">待确认 {{ person.needsReview }}</el-tag>
        <div class="person-actions" @click.stop>
          <el-button v-if="auth.can('EDIT_META')" link size="small" @click="rename(person)">命名</el-button>
          <el-button v-if="auth.can('EDIT_META')" link size="small" @click="openMerge(person)">合并</el-button>
          <el-button v-if="auth.can('EDIT_META')" link type="danger" size="small" @click="resetPerson(person)">重置</el-button>
        </div>
      </article>
    </div>

    <el-dialog v-model="mergeVisible" title="合并人物" width="440px">
      <p class="ca-muted">将「{{ mergeSource?.name || '未命名人物' }}」合并到目标人物，资产不会删除。</p>
      <el-select v-model="mergeTarget" placeholder="选择目标人物" style="width: 100%" filterable>
        <el-option
          v-for="person in people.filter((item) => item.id !== mergeSource?.id)"
          :key="person.id"
          :label="`${person.name || '未命名'}（${person.assetCount}）`"
          :value="person.id"
        />
      </el-select>
      <template #footer>
        <el-button @click="mergeVisible = false">取消</el-button>
        <el-button type="primary" :disabled="!mergeTarget" @click="merge">确认合并</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.people-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(160px, 1fr));
  gap: 14px;
}
.person-card {
  text-align: center;
  cursor: pointer;
  transition: transform 0.16s ease, box-shadow 0.16s ease;
}
.person-card:hover,
.person-card:focus-visible {
  transform: translateY(-2px);
  box-shadow: var(--ca-shadow);
}
.avatar {
  width: 84px;
  height: 84px;
  margin: 0 auto 10px;
  border-radius: 50%;
  overflow: hidden;
  background: #eef2ff;
  color: #a5b4fc;
  display: grid;
  place-items: center;
}
.avatar img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}
h3 {
  margin: 0;
  font-size: 14px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
p {
  margin: 4px 0 8px;
  font-size: 12px;
}
.person-actions {
  display: flex;
  justify-content: center;
  gap: 4px;
}
</style>