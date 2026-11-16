<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Delete, FolderAdd, FolderOpened, Refresh, Bell, UploadFilled, Monitor } from '@element-plus/icons-vue'
import type { Library } from '@/api/types'
import { libraryApi } from '@/api/modules/library'
import { useLibraryStore } from '@/stores/library'
import { useConnectionStore } from '@/stores/connection'
import {
  defaultSettings,
  isDesktop,
  native,
  readBrowserSettings,
  writeBrowserSettings,
  type AppInfo,
  type DesktopSettings,
  type RuntimeStatus,
  type UpdateInfo
} from '@/desktop/bridge'
import {
  loadWatchers,
  saveWatchers,
  startWatcher,
  stopWatcher,
  type WatcherRule
} from '@/desktop/watchers'
import { clearDeviceSession } from '@/desktop/deviceSession'

const connection = useConnectionStore()
const library = useLibraryStore()

const settings = reactive<DesktopSettings>(defaultSettings())
const info = ref<AppInfo | null>(null)
const runtime = ref<RuntimeStatus | null>(null)
const watchers = ref<WatcherRule[]>([])
const libraries = ref<Library[]>([])
const loading = ref(false)
const saving = ref(false)
const updateChecking = ref(false)
const updateInfo = ref<UpdateInfo | null>(null)
const watcherDialog = ref(false)

const draft = reactive<WatcherRule>({
  id: '',
  path: '',
  recursive: true,
  extensions: ['jpg', 'jpeg', 'png', 'webp', 'gif', 'bmp', 'tif', 'tiff', 'heic', 'heif', 'avif', 'mp4', 'mov', 'm4v', 'avi', 'mkv', 'webm'],
  exclude: [],
  debounceMs: 5000,
  mode: 'INGEST',
  libraryId: null,
  label: null,
  enabled: true
})

const extensionsText = ref(draft.extensions.join(','))
const excludeText = ref('')
const platformLabel = computed(() => {
  if (!info.value) return '浏览器'
  const names: Record<string, string> = { windows: 'Windows', macos: 'macOS', linux: 'Linux' }
  return `${names[info.value.platform] ?? info.value.platform} · ${info.value.arch}`
})
const runtimeStateLabel = computed(() => {
  const labels: Record<string, string> = {
    stopped: '未启动',
    starting: '启动中',
    ready: '运行中',
    stopping: '停止中',
    failed: '异常'
  }
  return labels[runtime.value?.state ?? 'stopped'] ?? '未知'
})

async function load(): Promise<void> {
  loading.value = true
  try {
    if (isDesktop) {
      info.value = await native.info()
      const remote = await native.getSettings()
      if (remote) Object.assign(settings, remote)
      runtime.value = await native.runtimeStatus()
    } else {
      Object.assign(settings, readBrowserSettings())
    }
    watchers.value = loadWatchers()
    if (!library.libraries.length) await library.load()
    libraries.value = library.libraries
  } finally {
    loading.value = false
  }
}

async function save(): Promise<void> {
  saving.value = true
  try {
    if (isDesktop) {
      const result = await native.saveSettings({ ...settings })
      if (result) Object.assign(settings, result)
    } else {
      writeBrowserSettings({ ...settings })
    }
    saveWatchers(watchers.value)
    ElMessage.success('桌面设置已保存')
  } catch (error) {
    ElMessage.error((error as Error).message)
  } finally {
    saving.value = false
  }
}

async function browseFolder(): Promise<void> {
  if (!isDesktop) {
    ElMessage.info('目录选择仅在桌面端可用')
    return
  }
  try {
    const { open } = await import('@tauri-apps/plugin-dialog')
    const selected = await open({ directory: true, multiple: false, title: '选择监视目录' })
    if (typeof selected === 'string') draft.path = selected
  } catch (error) {
    ElMessage.error((error as Error).message)
  }
}

function openWatcherDialog(rule?: WatcherRule): void {
  if (rule) {
    Object.assign(draft, rule)
    extensionsText.value = rule.extensions.join(',')
    excludeText.value = rule.exclude.join(',')
  } else {
    Object.assign(draft, {
      id: `watch-${crypto.randomUUID().slice(0, 8)}`,
      path: '',
      recursive: true,
      extensions: ['jpg', 'jpeg', 'png', 'webp', 'gif', 'bmp', 'tif', 'tiff', 'heic', 'heif', 'avif', 'mp4', 'mov', 'm4v', 'avi', 'mkv', 'webm'],
      exclude: [],
      debounceMs: 5000,
      mode: 'INGEST',
      libraryId: library.currentId,
      label: null,
      enabled: true
    })
    extensionsText.value = draft.extensions.join(',')
    excludeText.value = ''
  }
  watcherDialog.value = true
}

async function submitWatcher(): Promise<void> {
  if (!draft.path.trim()) {
    ElMessage.warning('请选择监视目录')
    return
  }
  if (!draft.libraryId) {
    ElMessage.warning('请选择目标媒体库')
    return
  }
  const rule: WatcherRule = {
    ...draft,
    path: draft.path.trim(),
    label: draft.label?.trim() || null,
    extensions: extensionsText.value.split(',').map((item) => item.trim().replace(/^\./, '')).filter(Boolean),
    exclude: excludeText.value.split(',').map((item) => item.trim()).filter(Boolean)
  }
  const existing = watchers.value.findIndex((item) => item.id === rule.id)
  if (isDesktop && rule.enabled) {
    try {
      if (existing >= 0) await stopWatcher(rule.id)
      await startWatcher(rule)
    } catch (error) {
      ElMessage.error((error as Error).message)
      return
    }
  }
  if (existing >= 0) watchers.value.splice(existing, 1, rule)
  else watchers.value.push(rule)
  saveWatchers(watchers.value)
  watcherDialog.value = false
  ElMessage.success('监视规则已保存')
}

async function toggleWatcher(rule: WatcherRule): Promise<void> {
  if (!isDesktop) {
    ElMessage.info('监视文件夹仅在桌面端可用')
    return
  }
  try {
    if (rule.enabled) await startWatcher(rule)
    else await stopWatcher(rule.id)
    saveWatchers(watchers.value)
  } catch (error) {
    ElMessage.error((error as Error).message)
  }
}

async function removeWatcher(rule: WatcherRule): Promise<void> {
  await ElMessageBox.confirm(`删除监视规则「${rule.path}」？`, '确认删除', { type: 'warning' })
  if (isDesktop) await stopWatcher(rule.id).catch(() => undefined)
  watchers.value = watchers.value.filter((item) => item.id !== rule.id)
  saveWatchers(watchers.value)
}

async function startRuntime(): Promise<void> {
  try {
    await native.runtimeStart()
    ElMessage.info('正在启动本地服务…')
    const timer = window.setInterval(async () => {
      runtime.value = await native.runtimeStatus()
      if (runtime.value.state === 'ready' || runtime.value.state === 'failed') window.clearInterval(timer)
    }, 800)
  } catch (error) {
    ElMessage.error((error as Error).message)
  }
}

async function stopRuntime(): Promise<void> {
  runtime.value = await native.runtimeStop()
}

async function testNotification(): Promise<void> {
  try {
    await native.notify('CloudAlbum 通知测试', '监视文件夹与上传完成后将在这里提醒你。')
    ElMessage.success('已发送测试通知')
  } catch (error) {
    ElMessage.error((error as Error).message)
  }
}

async function checkUpdate(): Promise<void> {
  if (!isDesktop) {
    ElMessage.info('更新仅在桌面端可用')
    return
  }
  updateChecking.value = true
  try {
    updateInfo.value = await native.updateCheck()
    if (!updateInfo.value) ElMessage.success('当前已是最新版本')
  } catch (error) {
    ElMessage.error((error as Error).message)
  } finally {
    updateChecking.value = false
  }
}

async function installUpdate(): Promise<void> {
  try {
    await native.updateInstall()
  } catch (error) {
    ElMessage.error((error as Error).message)
  }
}

async function forgetDevice(): Promise<void> {
  await ElMessageBox.confirm('清除本机保存的设备令牌并退出登录？', '确认', { type: 'warning' })
  await clearDeviceSession()
  ElMessage.success('设备令牌已清除')
}

onMounted(load)
</script>

<template>
  <div class="desktop-settings" v-loading="loading">
    <header class="page-head">
      <div>
        <h2>桌面设置</h2>
        <p class="ca-muted">托盘、开机自启、监视文件夹、单机模式与更新通道</p>
      </div>
      <el-tag v-if="!isDesktop" type="info" effect="plain">浏览器模式 · 原生能力降级</el-tag>
      <el-tag v-else type="success" effect="plain">{{ platformLabel }}</el-tag>
    </header>

    <el-card shadow="never" class="section">
      <template #header><span class="section-title">连接</span></template>
      <el-form label-width="140px" label-position="left">
        <el-form-item label="连接模式">
          <el-radio-group v-model="settings.connectionMode" @change="connection.setMode(settings.connectionMode)">
            <el-radio-button value="remote">远程实例</el-radio-button>
            <el-radio-button value="local">单机模式</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="当前服务器">
          <div class="inline">
            <el-tag :type="connection.online ? 'success' : connection.state === 'offline' ? 'danger' : 'info'" effect="plain">
              {{ connection.online ? '在线' : connection.state === 'offline' ? '离线' : '未知' }}
            </el-tag>
            <span class="ca-muted">{{ connection.serverBase || '未配置' }}</span>
            <el-button size="small" :loading="connection.state === 'checking'" @click="connection.check()">检测</el-button>
          </div>
        </el-form-item>
        <el-form-item v-if="connection.mode === 'remote'" label="实例列表">
          <div class="profile-list">
            <div v-for="item in connection.profiles" :key="item.id" class="profile-row">
              <el-radio :value="item.id" :model-value="connection.activeProfileId" @change="connection.selectProfile(item.id)">
                {{ item.name }} <span class="ca-muted">{{ item.url }}</span>
              </el-radio>
              <el-button link type="danger" :icon="Delete" @click="connection.removeProfile(item.id)" />
            </div>
            <span v-if="!connection.profiles.length" class="ca-muted">尚未添加实例，可在连接页填写地址。</span>
          </div>
        </el-form-item>
      </el-form>
    </el-card>

    <el-card shadow="never" class="section">
      <template #header><span class="section-title">启动与托盘</span></template>
      <el-form label-width="140px" label-position="left">
        <el-form-item label="开机自启">
          <el-switch v-model="settings.launchAtLogin" :disabled="!isDesktop" />
          <span class="tip">登录系统后自动启动并最小化到托盘</span>
        </el-form-item>
        <el-form-item label="启动时隐藏">
          <el-switch v-model="settings.startHidden" :disabled="!isDesktop" />
        </el-form-item>
        <el-form-item label="关闭时最小化到托盘">
          <el-switch v-model="settings.minimizeToTray" :disabled="!isDesktop" />
          <span class="tip">退出请使用托盘菜单「退出 CloudAlbum」</span>
        </el-form-item>
      </el-form>
    </el-card>

    <el-card shadow="never" class="section">
      <template #header><span class="section-title">通知与上传</span></template>
      <el-form label-width="140px" label-position="left">
        <el-form-item label="系统通知">
          <el-switch v-model="settings.notifications" />
          <el-button size="small" :icon="Bell" class="ml" @click="testNotification">发送测试</el-button>
        </el-form-item>
        <el-form-item label="上传并发">
          <el-input-number v-model="settings.uploadConcurrency" :min="1" :max="8" />
          <span class="tip">同时上传的文件数（1–8），过高会占用带宽</span>
        </el-form-item>
        <el-form-item label="拖拽上传">
          <span class="ca-muted">拖动文件到窗口任意位置即可上传到当前媒体库</span>
        </el-form-item>
      </el-form>
    </el-card>

    <el-card shadow="never" class="section">
      <template #header>
        <div class="card-head">
          <span class="section-title">监视文件夹</span>
          <el-button type="primary" size="small" :icon="FolderAdd" @click="openWatcherDialog()">添加目录</el-button>
        </div>
      </template>
      <p class="section-desc">
        递归监听本地目录，变更防抖 5 秒后自动登记到目标媒体库（不复制原件）。仅承诺本地磁盘，网络盘请使用服务端扫描。
      </p>
      <el-table v-if="watchers.length" :data="watchers" size="small">
        <el-table-column prop="path" label="目录" min-width="220" show-overflow-tooltip />
        <el-table-column label="媒体库" width="130">
          <template #default="{ row }">
            {{ libraries.find((item) => item.id === row.libraryId)?.name ?? `#${row.libraryId}` }}
          </template>
        </el-table-column>
        <el-table-column label="规则" width="120">
          <template #default="{ row }">
            <span class="ca-muted">{{ row.extensions.length || '全部' }} 类 · {{ row.recursive ? '递归' : '单层' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="最近导入" width="130">
          <template #default="{ row }">
            <span v-if="row.lastRunAt" class="ca-muted">
              {{ row.lastAccepted ?? 0 }} / {{ (row.lastAccepted ?? 0) + (row.lastSkipped ?? 0) }}
            </span>
            <span v-else class="ca-muted">—</span>
          </template>
        </el-table-column>
        <el-table-column label="启用" width="80">
          <template #default="{ row }">
            <el-switch v-model="row.enabled" :disabled="!isDesktop" @change="toggleWatcher(row)" />
          </template>
        </el-table-column>
        <el-table-column label="操作" width="150" fixed="right" class-name="ca-op-col">
          <template #default="{ row }">
            <el-button link size="small" @click="openWatcherDialog(row)">编辑</el-button>
            <el-button link size="small" type="danger" @click="removeWatcher(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-empty v-else description="尚未配置监视文件夹" :image-size="70" />
    </el-card>

    <el-card shadow="never" class="section">
      <template #header>
        <div class="card-head">
          <span class="section-title">单机模式</span>
          <el-tag :type="runtime?.state === 'ready' ? 'success' : runtime?.state === 'failed' ? 'danger' : 'info'" effect="plain">
            {{ runtimeStateLabel }}
          </el-tag>
        </div>
      </template>
      <el-form label-width="140px" label-position="left">
        <el-form-item label="数据目录">
          <el-input v-model="settings.dataDir" placeholder="留空使用默认用户目录" :disabled="!isDesktop" />
        </el-form-item>
        <el-form-item label="服务地址">
          <span class="ca-muted">{{ runtime?.baseUrl || '未启动' }}</span>
          <span v-if="runtime?.port" class="ca-muted ml">端口 {{ runtime.port }}</span>
        </el-form-item>
        <el-form-item v-if="runtime?.logPath" label="日志">
          <div class="inline">
            <span class="ca-muted ellipsis">{{ runtime.logPath }}</span>
            <el-button size="small" @click="native.revealPath(runtime!.logPath!)">定位</el-button>
          </div>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" plain :icon="Refresh" :disabled="!isDesktop" @click="startRuntime">启动本地服务</el-button>
          <el-button :disabled="!isDesktop || runtime?.state !== 'ready'" @click="stopRuntime">停止</el-button>
          <el-button :icon="FolderOpened" :disabled="!isDesktop" @click="native.openDataDir()">打开数据目录</el-button>
        </el-form-item>
      </el-form>
      <p v-if="runtime?.message" class="runtime-message">{{ runtime.message }}</p>
    </el-card>

    <el-card shadow="never" class="section">
      <template #header><span class="section-title">更新与安全</span></template>
      <el-form label-width="140px" label-position="left">
        <el-form-item label="更新通道">
          <el-radio-group v-model="settings.updateChannel">
            <el-radio-button value="stable">稳定版</el-radio-button>
            <el-radio-button value="beta">测试版</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="检查更新">
          <el-button :loading="updateChecking" :disabled="!isDesktop" @click="checkUpdate">立即检查</el-button>
          <template v-if="updateInfo">
            <el-tag type="warning" effect="plain" class="ml">v{{ updateInfo.version }}</el-tag>
            <el-button type="primary" size="small" class="ml" @click="installUpdate">安装并重启</el-button>
          </template>
        </el-form-item>
        <el-form-item label="设备令牌">
          <el-button size="small" type="danger" plain :disabled="!isDesktop" @click="forgetDevice">清除本机令牌</el-button>
          <span class="tip">令牌使用系统凭据库/AES-GCM 加密，不以明文落盘</span>
        </el-form-item>
        <el-form-item label="版本">
          <span class="ca-muted">
            CloudAlbum Desktop v{{ info?.version ?? '0.1.0' }} · Tauri {{ info?.tauriVersion ?? '2.x' }}
          </span>
        </el-form-item>
      </el-form>
    </el-card>

    <div class="actions">
      <el-button type="primary" size="large" :loading="saving" @click="save">保存设置</el-button>
    </div>

    <el-dialog v-model="watcherDialog" title="监视文件夹规则" width="560px">
      <el-form label-width="110px" label-position="left">
        <el-form-item label="目录">
          <div class="inline full">
            <el-input v-model="draft.path" placeholder="D:\Photos\Inbox" />
            <el-button :icon="FolderOpened" @click="browseFolder">浏览</el-button>
          </div>
        </el-form-item>
        <el-form-item label="规则名称">
          <el-input v-model="draft.label" placeholder="例如：相机导入" />
        </el-form-item>
        <el-form-item label="目标媒体库">
          <el-select v-model="draft.libraryId" placeholder="选择媒体库" style="width: 100%">
            <el-option v-for="item in libraries" :key="item.id" :label="item.name" :value="item.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="包含扩展名">
          <el-input v-model="extensionsText" placeholder="jpg,png,heic,mp4（留空表示全部）" />
        </el-form-item>
        <el-form-item label="排除关键字">
          <el-input v-model="excludeText" placeholder="例如：thumb,thumbnail,_tmp" />
        </el-form-item>
        <el-form-item label="递归子目录">
          <el-switch v-model="draft.recursive" />
        </el-form-item>
        <el-form-item label="防抖">
          <el-input-number v-model="draft.debounceMs" :min="1000" :max="60000" :step="1000" />
          <span class="tip">毫秒；默认 5000，避免拷贝过程中重复导入</span>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="watcherDialog = false">取消</el-button>
        <el-button type="primary" @click="submitWatcher">保存并启用</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.desktop-settings {
  max-width: 1020px;
  margin: 0 auto;
  padding: 20px 24px 48px;
}
.page-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 16px;
}
.page-head h2 {
  margin: 0 0 4px;
  font-size: 20px;
}
.page-head p {
  margin: 0;
  font-size: 12px;
}
.section {
  margin-bottom: 14px;
  border: 1px solid var(--ca-border);
  border-radius: 12px;
}
.section-title {
  font-weight: 700;
  font-size: 14px;
}
.section-desc {
  margin: 0 0 10px;
  font-size: 12px;
  color: var(--ca-muted);
  line-height: 1.7;
}
.card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.inline {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}
.inline.full {
  width: 100%;
}
.inline.full .el-input {
  flex: 1;
}
.profile-list {
  display: flex;
  flex-direction: column;
  gap: 6px;
  width: 100%;
}
.profile-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}
.tip {
  margin-left: 10px;
  font-size: 11px;
  color: var(--ca-muted);
}
.ml {
  margin-left: 8px;
}
.ellipsis {
  max-width: 420px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.runtime-message {
  margin: 4px 0 0;
  font-size: 12px;
  color: #b45309;
}
.actions {
  display: flex;
  justify-content: flex-end;
}
</style>