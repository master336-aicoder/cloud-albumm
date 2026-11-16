<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Refresh, UploadFilled } from '@element-plus/icons-vue'
import type { Backend, BrowseItem } from '@/api/types'
import { storageApi } from '@/api/modules/storage'
import { errorMessage } from '@/utils/error'
import { formatBytes, formatDate } from '@/utils/format'

interface ProtocolField {
  key: string
  label: string
  placeholder?: string
  password?: boolean
  required?: boolean
  type?: 'text' | 'password' | 'select' | 'switch'
  options?: Array<{ label: string; value: string }>
  defaultValue?: string
}

interface ProtocolDef {
  value: string
  label: string
  description: string
  rootHint: string
  fields: ProtocolField[]
  available: boolean
}

const TLS_OPTIONS = [
  { label: '不加密（FTP）', value: 'none' },
  { label: '显式 FTPS（AUTH TLS）', value: 'explicit' },
  { label: '隐式 FTPS（端口 990）', value: 'implicit' }
]

const AUTH_OPTIONS = [
  { label: 'Basic', value: 'basic' },
  { label: 'Digest', value: 'digest' },
  { label: 'Bearer Token', value: 'bearer' }
]

const protocols: ProtocolDef[] = [
  {
    value: 'local',
    label: '本地文件系统',
    description: '挂载本机或已挂载到本机的磁盘路径。',
    rootHint: 'D:/Photos 或 ./data/sample-photos',
    fields: [],
    available: true
  },
  {
    value: 'mock',
    label: '演示存储',
    description: '无需真实文件，用于联调与演示。',
    rootHint: '留空或任意路径',
    fields: [],
    available: true
  },
  {
    value: 'webdav',
    label: 'WebDAV',
    description: 'PROPFIND 列目录、Range 取流、PUT/MOVE/DELETE；支持 Basic/Digest/Bearer。',
    rootHint: '远端相对路径，例如 photos；留空表示根目录',
    fields: [
      { key: 'url', label: '服务地址', placeholder: 'https://dav.example.com/dav', required: true },
      { key: 'username', label: '用户名' },
      { key: 'password', label: '密码', password: true },
      { key: 'authType', label: '认证方式', type: 'select', options: AUTH_OPTIONS, defaultValue: 'basic' },
      { key: 'token', label: 'Bearer Token', password: true },
      { key: 'allowLoopback', label: '允许回环地址', type: 'switch', defaultValue: 'false' },
      { key: 'trustSelfSigned', label: '信任自签证书', type: 'switch', defaultValue: 'false' }
    ],
    available: true
  },
  {
    value: 'smb',
    label: 'SMB / CIFS',
    description: 'SMB 2.1/3.x 局域网共享；支持域认证、分页列目录与 Range 读取。',
    rootHint: '共享内相对路径，例如 photo/2024',
    fields: [
      { key: 'host', label: '主机', placeholder: '192.168.1.10', required: true },
      { key: 'port', label: '端口', placeholder: '445', defaultValue: '445' },
      { key: 'share', label: '共享名', placeholder: 'photo', required: true },
      { key: 'domain', label: '域（可选）' },
      { key: 'username', label: '用户名' },
      { key: 'password', label: '密码', password: true },
      { key: 'smb1', label: '启用 SMB1', type: 'switch', defaultValue: 'false' },
      { key: 'dfs', label: '启用 DFS', type: 'switch', defaultValue: 'false' }
    ],
    available: true
  },
  {
    value: 's3',
    label: 'S3 兼容',
    description: 'AWS S3 / MinIO / OSS / R2；ListObjectsV2 分页、Range、Multipart 上传。',
    rootHint: '对象前缀（伪目录），例如 photos/2024；留空表示桶根',
    fields: [
      { key: 'endpoint', label: 'Endpoint', placeholder: 'https://s3.example.com', required: true },
      { key: 'bucket', label: 'Bucket', required: true },
      { key: 'region', label: 'Region', placeholder: 'us-east-1', defaultValue: 'us-east-1' },
      { key: 'accessKey', label: 'Access Key' },
      { key: 'secretKey', label: 'Secret Key', password: true },
      { key: 'pathStyle', label: 'Path-style 访问', type: 'switch', defaultValue: 'false' }
    ],
    available: true
  },
  {
    value: 'ftp',
    label: 'FTP / FTPS',
    description: '被动/主动模式、UTF-8 文件名、MLSD 列目录、REST 断点续读。',
    rootHint: '远端目录，例如 /photos',
    fields: [
      { key: 'host', label: '主机', required: true },
      { key: 'port', label: '端口', placeholder: '21', defaultValue: '21' },
      { key: 'username', label: '用户名' },
      { key: 'password', label: '密码', password: true },
      { key: 'tls', label: '传输加密', type: 'select', options: TLS_OPTIONS, defaultValue: 'none' },
      { key: 'passive', label: '被动模式', type: 'switch', defaultValue: 'true' },
      { key: 'encoding', label: '文件名编码', placeholder: 'UTF-8', defaultValue: 'UTF-8' },
      { key: 'trustSelfSigned', label: '信任自签证书', type: 'switch', defaultValue: 'false' }
    ],
    available: true
  },
  {
    value: 'sftp',
    label: 'SFTP',
    description: 'SSH 文件传输；支持密码/私钥、Host Key 校验、Range 读取。',
    rootHint: '远端目录，例如 ~/photos 或 /share/photos',
    fields: [
      { key: 'host', label: '主机', required: true },
      { key: 'port', label: '端口', placeholder: '22', defaultValue: '22' },
      { key: 'username', label: '用户名', required: true },
      { key: 'password', label: '密码', password: true },
      { key: 'privateKey', label: '私钥路径/内容', password: true },
      { key: 'privateKeyPassphrase', label: '私钥口令', password: true },
      { key: 'knownHosts', label: 'known_hosts 路径' },
      { key: 'strictHostKeyChecking', label: '严格校验 Host Key', type: 'switch', defaultValue: 'true' }
    ],
    available: true
  }
]

const backends = ref<Backend[]>([])
const loading = ref(false)
const dialog = ref(false)
const submitting = ref(false)
const editing = ref<Backend | null>(null)
const testResult = ref<Record<number, { ok: boolean; message: string; latencyMs: number }>>({})
const probing = ref<number | null>(null)

const form = reactive({
  name: '',
  protocol: 'local',
  rootPath: './data/sample-photos',
  readOnly: false,
  config: {} as Record<string, string>
})

const browseVisible = ref(false)
const browseBackend = ref<Backend | null>(null)
const browsePath = ref('')
const browseItems = ref<BrowseItem[]>([])
const browseLoading = ref(false)
const browsePurpose = ref<'inspect' | 'pick'>('inspect')

const currentProtocol = computed(() => protocols.find((item) => item.value === form.protocol))
const writableCount = computed(() => backends.value.filter((item) => !item.readOnly).length)

function statusType(status: string): 'success' | 'warning' | 'danger' | 'info' {
  if (status === 'ONLINE') return 'success'
  if (status === 'AUTH_FAILED') return 'danger'
  if (status === 'OFFLINE') return 'warning'
  return 'info'
}

function capabilityChips(backend: Backend): Array<{ key: string; label: string; ok: boolean }> {
  const caps = backend.capabilities ?? {}
  const defs = [
    { key: 'canWrite', label: '写' },
    { key: 'canMove', label: '移动' },
    { key: 'canDelete', label: '删除' },
    { key: 'supportsRange', label: 'Range' },
    { key: 'supportsPagedList', label: '分页' },
    { key: 'supportsMtime', label: 'mtime' },
    { key: 'supportsHash', label: '哈希' }
  ]
  return defs.map((def) => ({ ...def, ok: Boolean(caps[def.key]) }))
}

async function load(): Promise<void> {
  loading.value = true
  try {
    backends.value = await storageApi.list()
  } catch (error) {
    ElMessage.error(errorMessage(error, '加载存储后端失败'))
  } finally {
    loading.value = false
  }
}

function defaultRootPath(protocol: string): string {
  if (protocol === 'local') return './data/sample-photos'
  if (protocol === 'mock') return '/'
  return '/'
}

function resetConfig(protocol: string): void {
  const def = protocols.find((item) => item.value === protocol)
  const next: Record<string, string> = {}
  for (const field of def?.fields ?? []) {
    next[field.key] = field.defaultValue ?? ''
  }
  form.config = next
}

function openCreate(): void {
  editing.value = null
  form.name = ''
  form.protocol = 'local'
  form.rootPath = defaultRootPath('local')
  form.readOnly = false
  form.config = {}
  dialog.value = true
}

function openEdit(backend: Backend): void {
  editing.value = backend
  form.name = backend.name
  form.protocol = backend.protocol
  form.rootPath = backend.rootPath
  form.readOnly = backend.readOnly
  form.config = Object.fromEntries(
    Object.entries(backend.config ?? {}).map(([key, value]) => [key, value == null ? '' : String(value)])
  )
  dialog.value = true
}

function onProtocolChange(value: string): void {
  form.rootPath = defaultRootPath(value)
  resetConfig(value)
}

async function submit(): Promise<void> {
  if (!form.name.trim()) {
    ElMessage.warning('名称不能为空')
    return
  }
  if (!currentProtocol.value) return
  for (const field of currentProtocol.value.fields) {
    if (field.required && !String(form.config[field.key] ?? '').trim()) {
      ElMessage.warning(`请填写「${field.label}」`)
      return
    }
  }
  const rootPath = form.rootPath.trim() || (currentProtocol.value.value === 'local' ? '' : '/')
  if (!rootPath) {
    ElMessage.warning('根路径不能为空')
    return
  }
  submitting.value = true
  try {
    const config: Record<string, string> = {}
    for (const [key, value] of Object.entries(form.config)) {
      if (value !== undefined && value !== null) config[key] = String(value)
    }
    const payload = {
      name: form.name.trim(),
      protocol: form.protocol,
      rootPath,
      readOnly: form.readOnly,
      config
    }
    const saved = editing.value
      ? await storageApi.update(editing.value.id, payload)
      : await storageApi.create(payload)
    ElMessage.success(editing.value ? '存储后端已更新' : '存储后端已创建')
    dialog.value = false
    await load()
    if (!editing.value && saved.id) {
      await test(saved)
    }
  } catch (error) {
    ElMessage.error(errorMessage(error, '保存存储后端失败'))
  } finally {
    submitting.value = false
  }
}

async function test(backend: Backend): Promise<void> {
  try {
    const result = await storageApi.test(backend.id)
    testResult.value = { ...testResult.value, [backend.id]: { ok: result.ok, message: result.message, latencyMs: result.latencyMs } }
    ElMessage[result.ok ? 'success' : 'warning'](
      result.ok ? `连接正常（${result.latencyMs} ms）` : `连接失败：${result.code} ${result.message}`
    )
    await load()
  } catch (error) {
    ElMessage.error(errorMessage(error, '连接测试失败'))
  }
}

async function probe(backend: Backend): Promise<void> {
  probing.value = backend.id
  try {
    const caps = await storageApi.probe(backend.id)
    ElMessage.success(`能力探测完成：${Object.entries(caps).filter(([, value]) => value === true).length} 项可用`)
    await load()
  } catch (error) {
    ElMessage.error(errorMessage(error, '能力探测失败'))
  } finally {
    probing.value = null
  }
}

async function remove(backend: Backend): Promise<void> {
  try {
    await ElMessageBox.confirm(`确认删除存储后端「${backend.name}」？已挂载的媒体库需先卸载。`, '删除确认', { type: 'warning' })
    await storageApi.remove(backend.id)
    ElMessage.success('已删除')
    await load()
  } catch (error) {
    if (error === 'cancel' || error === 'close') return
    ElMessage.error(errorMessage(error, '删除失败'))
  }
}

async function openBrowse(backend: Backend, purpose: 'inspect' | 'pick' = 'inspect'): Promise<void> {
  browseBackend.value = backend
  browsePurpose.value = purpose
  browsePath.value = ''
  browseVisible.value = true
  await loadBrowse('')
}

async function loadBrowse(path: string): Promise<void> {
  if (!browseBackend.value) return
  browseLoading.value = true
  try {
    browseItems.value = await storageApi.browse(browseBackend.value.id, path)
    browsePath.value = path
  } catch (error) {
    ElMessage.error(errorMessage(error, '目录浏览失败'))
  } finally {
    browseLoading.value = false
  }
}

function goUp(): void {
  if (!browsePath.value) return
  const parts = browsePath.value.split('/').filter(Boolean)
  parts.pop()
  void loadBrowse(parts.join('/'))
}

function enter(item: BrowseItem): void {
  if (item.directory) void loadBrowse(item.path)
}

function pickPath(): void {
  form.rootPath = browsePath.value || browseBackend.value?.rootPath || ''
  browseVisible.value = false
}

onMounted(load)
</script>

<template>
  <div class="ca-page">
    <div class="ca-toolbar">
      <div>
        <h2 class="ca-page-title">存储设置</h2>
        <p class="ca-page-subtitle">
          连接本地磁盘或远端协议；原件只读优先，能力探测决定可写操作 ·
          {{ backends.length }} 个后端 / {{ writableCount }} 个可写
        </p>
      </div>
      <div class="spacer" />
      <el-button :icon="Refresh" :loading="loading" @click="load">刷新</el-button>
      <el-button type="primary" :icon="Plus" @click="openCreate">新建后端</el-button>
    </div>

    <el-alert
      class="protocol-note"
      type="info"
      :closable="false"
      show-icon
      title="已支持 local / mock / SMB 2-3 / FTP-FTPS / SFTP / WebDAV / S3 兼容（AWS、MinIO、OSS、R2）；连接测试与能力探测会给出协议级结果。"
    />

    <div v-if="loading" class="ca-card">
      <el-skeleton :rows="6" animated />
    </div>

    <div v-else class="backend-grid">
      <article v-for="backend in backends" :key="backend.id" class="backend-card ca-card">
        <header class="backend-head">
          <div class="backend-icon">{{ backend.protocol.slice(0, 1).toUpperCase() }}</div>
          <div class="backend-title">
            <h3>{{ backend.name }}</h3>
            <p>{{ backend.protocol }} · {{ backend.readOnly ? '只读' : '可写' }}</p>
          </div>
          <el-tag :type="statusType(backend.status)" size="small">{{ backend.status }}</el-tag>
        </header>

        <p class="root-path" :title="backend.rootPath">{{ backend.rootPath }}</p>

        <div class="cap-row">
          <el-tag
            v-for="cap in capabilityChips(backend)"
            :key="cap.key"
            size="small"
            :type="cap.ok ? 'success' : 'info'"
            :effect="cap.ok ? 'light' : 'plain'"
          >{{ cap.label }}</el-tag>
        </div>

        <div class="backend-meta">
          <span>最近检查：{{ backend.lastCheckedAt ? formatDate(backend.lastCheckedAt, true) : '未检查' }}</span>
          <span v-if="backend.lastError" class="error-text">{{ backend.lastError }}</span>
        </div>

        <el-alert
          v-if="testResult[backend.id]"
          class="test-result"
          :type="testResult[backend.id].ok ? 'success' : 'warning'"
          :closable="false"
          show-icon
          :title="testResult[backend.id].ok ? `连接正常（${testResult[backend.id].latencyMs} ms）` : testResult[backend.id].message"
        />

        <div class="backend-actions">
          <el-button size="small" @click="test(backend)">测试</el-button>
          <el-button size="small" :loading="probing === backend.id" @click="probe(backend)">探测能力</el-button>
          <el-button size="small" @click="openBrowse(backend)">浏览</el-button>
          <el-button size="small" @click="openEdit(backend)">编辑</el-button>
          <el-button size="small" type="danger" plain @click="remove(backend)">删除</el-button>
        </div>
      </article>

      <button type="button" class="backend-add" @click="openCreate">
        <el-icon :size="26"><Plus /></el-icon>
        <span>添加存储后端</span>
      </button>
    </div>

    <el-dialog v-model="dialog" :title="editing ? '编辑存储后端' : '新建存储后端'" width="640px">
      <el-form label-width="100px" label-position="left">
        <el-form-item label="名称" required>
          <el-input v-model="form.name" placeholder="例如：家里的照片盘" maxlength="64" />
        </el-form-item>
        <el-form-item label="协议">
          <el-select v-model="form.protocol" style="width: 100%" @change="onProtocolChange">
            <el-option
              v-for="item in protocols"
              :key="item.value"
              :label="item.label"
              :value="item.value"
            />
          </el-select>
          <div class="form-tip">{{ currentProtocol?.description }}</div>
        </el-form-item>
        <el-form-item label="根路径" required>
          <el-input v-model="form.rootPath" :placeholder="currentProtocol?.rootHint">
            <template #append>
              <el-button v-if="editing" @click="openBrowse(editing!, 'pick')">浏览</el-button>
            </template>
          </el-input>
          <div class="form-tip">远端协议表示挂载前缀；本地协议表示磁盘目录。</div>
        </el-form-item>
        <el-form-item v-for="field in currentProtocol?.fields" :key="field.key" :label="field.label" :required="field.required">
          <el-switch
            v-if="field.type === 'switch'"
            v-model="form.config[field.key]"
            active-value="true"
            inactive-value="false"
          />
          <el-select v-else-if="field.type === 'select'" v-model="form.config[field.key]" style="width: 100%">
            <el-option v-for="option in field.options" :key="option.value" :label="option.label" :value="option.value" />
          </el-select>
          <el-input
            v-else
            v-model="form.config[field.key]"
            :type="field.password ? 'password' : 'text'"
            :show-password="field.password"
            :placeholder="field.password ? '留空或 *** 表示保持不变' : field.placeholder"
          />
        </el-form-item>
        <el-form-item label="只读">
          <el-switch v-model="form.readOnly" />
          <span class="form-tip">只读后端不能上传或写入；浏览与取流不受影响。</span>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialog = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submit">{{ editing ? '保存' : '创建并测试' }}</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="browseVisible" :title="`浏览：${browseBackend?.name ?? ''}`" width="720px">
      <div class="browse-path">
        <el-button size="small" @click="goUp">上一级</el-button>
        <span class="path-text">/{{ browsePath }}</span>
        <div class="spacer" />
        <el-button size="small" @click="loadBrowse(browsePath)">刷新</el-button>
        <el-button v-if="browsePurpose === 'pick'" size="small" type="primary" @click="pickPath">使用此路径</el-button>
      </div>
      <el-table :data="browseItems" size="small" v-loading="browseLoading" max-height="400" @row-click="enter">
        <el-table-column label="名称" min-width="260">
          <template #default="{ row }">
            <span>{{ row.directory ? '📁' : '🖼️' }} {{ row.name }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="path" label="相对路径" min-width="240" show-overflow-tooltip />
        <el-table-column label="大小" width="100">
          <template #default="{ row }">{{ row.directory ? '—' : formatBytes(row.size) }}</template>
        </el-table-column>
        <el-table-column label="修改时间" width="150">
          <template #default="{ row }">{{ row.lastModified ? formatDate(row.lastModified, true) : '—' }}</template>
        </el-table-column>
      </el-table>
    </el-dialog>
  </div>
</template>

<style scoped>
.protocol-note {
  margin-bottom: 16px;
}
.backend-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(320px, 1fr));
  gap: 14px;
}
.backend-card {
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.backend-head {
  display: flex;
  align-items: center;
  gap: 10px;
}
.backend-icon {
  width: 38px;
  height: 38px;
  border-radius: 10px;
  background: linear-gradient(135deg, #eef2ff, #e0f2fe);
  color: var(--ca-brand);
  font-weight: 800;
  display: grid;
  place-items: center;
}
.backend-title {
  flex: 1;
  min-width: 0;
}
.backend-title h3 {
  margin: 0;
  font-size: 14px;
}
.backend-title p {
  margin: 2px 0 0;
  font-size: 11px;
  color: var(--ca-muted);
}
.root-path {
  font-family: ui-monospace, monospace;
  font-size: 11px;
  color: #475569;
  background: #f8fafc;
  border-radius: 6px;
  padding: 6px 8px;
  margin: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.cap-row {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
}
.backend-meta {
  display: flex;
  flex-direction: column;
  gap: 2px;
  font-size: 10px;
  color: var(--ca-muted);
}
.error-text {
  color: #dc2626;
  word-break: break-all;
}
.test-result {
  font-size: 11px;
}
.backend-actions {
  display: flex;
  gap: 4px;
  flex-wrap: wrap;
  margin-top: auto;
}
.backend-add {
  border: 1.5px dashed #c7d2fe;
  border-radius: var(--ca-radius);
  background: #f8faff;
  color: var(--ca-brand);
  min-height: 200px;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 8px;
  cursor: pointer;
  font-size: 13px;
}
.backend-add:hover {
  border-color: var(--ca-brand);
  background: #eef2ff;
}
.form-tip {
  font-size: 11px;
  color: var(--ca-muted);
  line-height: 1.6;
  margin-top: 4px;
  margin-left: 8px;
}
.browse-path {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 8px 10px;
  background: #f8fafc;
  border-radius: 8px;
  margin-bottom: 10px;
  font-size: 12px;
}
.path-text {
  color: #475569;
  font-family: ui-monospace, monospace;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.spacer {
  flex: 1;
}
@media (max-width: 767px) {
  .backend-grid {
    grid-template-columns: 1fr;
  }
}
</style>