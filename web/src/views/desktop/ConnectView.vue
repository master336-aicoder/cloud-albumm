<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Monitor, Link, Key, FolderOpened, Refresh } from '@element-plus/icons-vue'
import { useAuthStore } from '@/stores/auth'
import { useConnectionStore } from '@/stores/connection'
import { isDesktop, native } from '@/desktop/bridge'
import { bindCurrentDevice, deviceName, pairDevice, refreshDeviceSession } from '@/desktop/deviceSession'
import { authApi } from '@/api/modules/auth'

const auth = useAuthStore()
const connection = useConnectionStore()
const router = useRouter()

const tab = ref<'remote' | 'pair' | 'local'>('remote')
const loading = ref(false)
const testing = ref(false)
const latency = ref<number | null>(null)
const serverInput = ref(connection.activeProfile?.url ?? '')
const accountName = ref('')
const accountPassword = ref('')
const pairCode = ref('')
const localReady = ref(false)
const localMessage = ref('')
const rememberDevice = ref(true)

const profileOptions = computed(() =>
  connection.profiles.map((item) => ({ label: item.name, value: item.id }))
)

const activeName = computed({
  get: () => connection.activeProfileId,
  set: (value: string) => connection.selectProfile(value)
})

function normalize(input: string): string {
  const value = input.trim().replace(/\/+$/, '')
  if (!value) return ''
  if (/^https?:\/\//i.test(value)) return value
  return `http://${value}`
}

function applyServer(): boolean {
  const url = normalize(serverInput.value)
  if (!url) {
    ElMessage.warning('请输入服务器地址')
    return false
  }
  connection.setMode('remote')
  const profile = connection.upsertProfile(url.replace(/^https?:\/\//, ''), url)
  connection.selectProfile(profile.id)
  return true
}

async function testConnection(): Promise<void> {
  if (!isDesktop) {
    ElMessage.info('浏览器环境将直接使用当前站点')
    return
  }
  if (!applyServer()) return
  testing.value = true
  latency.value = null
  try {
    const result = await native.probeHealth(connection.serverBase)
    if (result.ok) {
      latency.value = result.latencyMs
      ElMessage.success(`连接成功（${result.latencyMs} ms）`)
    } else {
      ElMessage.error(result.detail || '连接失败，请检查地址与网络')
    }
  } catch (error) {
    ElMessage.error((error as Error).message)
  } finally {
    testing.value = false
  }
}

async function loginRemote(): Promise<void> {
  if (!applyServer()) return
  if (!accountName.value || !accountPassword.value) {
    ElMessage.warning('请输入账号与口令')
    return
  }
  loading.value = true
  try {
    const user = await auth.login(accountName.value, accountPassword.value)
    if (isDesktop && rememberDevice.value && (user.role === 'OWNER' || user.role === 'ADMIN')) {
      const token = (await import('@/api/token')).tokenStore.get()
      if (token) {
        const ok = await bindCurrentDevice(connection.serverBase, token, deviceName())
        if (!ok) ElMessage.warning('本设备未能自动绑定，重启后需重新登录')
      }
    }
    ElMessage.success('登录成功')
    await router.replace('/')
  } catch {
    // http 拦截器已提示
  } finally {
    loading.value = false
  }
}

async function submitPair(): Promise<void> {
  if (!applyServer()) return
  const code = pairCode.value.trim()
  if (code.length < 6) {
    ElMessage.warning('请输入 8 位配对码')
    return
  }
  loading.value = true
  try {
    const result = await pairDevice(connection.serverBase, code, deviceName())
    auth.applySession({ accessToken: result.accessToken, user: result.user })
    ElMessage.success(`设备已绑定：${result.user.displayName || result.user.username}`)
    await router.replace('/')
  } catch (error) {
    ElMessage.error((error as Error).message || '配对失败')
  } finally {
    loading.value = false
  }
}

async function startLocal(): Promise<void> {
  if (!isDesktop) {
    ElMessage.info('单机模式仅在桌面客户端可用')
    return
  }
  loading.value = true
  localMessage.value = '正在启动本地服务…'
  try {
    const ready = await connection.ensureLocalRuntime()
    localReady.value = ready
    localMessage.value = ready
      ? `本地服务已就绪：${connection.runtime?.baseUrl ?? ''}`
      : connection.runtime?.message || '启动失败，请查看日志'
    if (ready) {
      try {
        const status = await authApi.setupStatus()
        if (!status.initialized) {
          await router.push('/setup')
        }
      } catch {
        // 状态检查失败时保留登录表单
      }
    }
  } finally {
    loading.value = false
  }
}

async function loginLocal(): Promise<void> {
  if (!localReady.value) {
    ElMessage.warning('请先启动本地服务')
    return
  }
  if (!accountName.value || !accountPassword.value) {
    ElMessage.warning('请输入账号与口令')
    return
  }
  loading.value = true
  try {
    await auth.login(accountName.value, accountPassword.value)
    ElMessage.success('登录成功')
    await router.replace('/')
  } catch {
    // 已提示
  } finally {
    loading.value = false
  }
}

async function restoreSession(): Promise<void> {
  if (!isDesktop || connection.mode !== 'remote' || !connection.serverBase) return
  const result = await refreshDeviceSession(connection.serverBase)
  if (result) {
    auth.applySession({ accessToken: result.accessToken, user: result.user })
    await router.replace('/')
  }
}

let unsubscribe: (() => void) | null = null

onMounted(async () => {
  connection.bindRuntimeEvents()
  unsubscribe = await nativeOnRuntime()
  if (connection.mode === 'local') {
    tab.value = 'local'
    const status = await native.runtimeStatus().catch(() => null)
    if (status) {
      connection.runtime = status
      localReady.value = status.state === 'ready'
      localMessage.value = status.baseUrl ?? status.message ?? ''
    }
  } else {
    tab.value = 'remote'
    await restoreSession()
  }
})

async function nativeOnRuntime(): Promise<(() => void) | null> {
  if (!isDesktop) return null
  const { onEvent } = await import('@/desktop/bridge')
  return onEvent('runtime://status', () => {
    if (connection.runtime?.state === 'ready') {
      localReady.value = true
      localMessage.value = `本地服务已就绪：${connection.runtime.baseUrl ?? ''}`
    }
  })
}

onBeforeUnmount(() => {
  unsubscribe?.()
})
</script>

<template>
  <div class="connect-shell">
    <div class="connect-card">
      <header class="brand">
        <div class="brand-mark">CA</div>
        <div>
          <h1>CloudAlbum 桌面版</h1>
          <p class="ca-muted">连接自托管实例，或直接在本机运行</p>
        </div>
      </header>

      <el-tabs v-model="tab" class="connect-tabs">
        <el-tab-pane name="remote">
          <template #label><el-icon><Monitor /></el-icon><span>远程实例</span></template>
          <el-form label-position="top" @submit.prevent="loginRemote">
            <el-form-item v-if="profileOptions.length" label="已保存的实例">
              <el-select v-model="activeName" placeholder="选择实例" style="width: 100%">
                <el-option v-for="item in profileOptions" :key="item.value" :label="item.label" :value="item.value" />
              </el-select>
            </el-form-item>
            <el-form-item label="服务器地址">
              <el-input v-model="serverInput" placeholder="https://album.example.com 或 192.168.1.10:8080">
                <template #prepend>URL</template>
              </el-input>
            </el-form-item>
            <div class="inline-actions">
              <el-button :icon="Link" :loading="testing" @click="testConnection">测试连接</el-button>
              <span v-if="latency !== null" class="ca-muted">延迟 {{ latency }} ms</span>
            </div>
            <el-divider />
            <el-form-item label="账号">
              <el-input v-model="accountName" placeholder="admin" autocomplete="username" />
            </el-form-item>
            <el-form-item label="口令">
              <el-input v-model="accountPassword" type="password" show-password autocomplete="current-password" @keyup.enter="loginRemote" />
            </el-form-item>
            <el-checkbox v-model="rememberDevice">将本设备绑定到账号（重启免登录）</el-checkbox>
            <el-button type="primary" class="submit" :loading="loading" @click="loginRemote">登录远程实例</el-button>
            <p class="hint">
              设备绑定需管理员账号；绑定后可在「用户与权限 → 设备」远程下线。VIEWER 账号每次启动需重新登录。
            </p>
          </el-form>
        </el-tab-pane>

        <el-tab-pane name="pair">
          <template #label><el-icon><Key /></el-icon><span>配对码</span></template>
          <el-form label-position="top" @submit.prevent="submitPair">
            <el-form-item label="服务器地址">
              <el-input v-model="serverInput" placeholder="https://album.example.com" />
            </el-form-item>
            <el-form-item label="8 位配对码">
              <el-input
                v-model="pairCode"
                maxlength="8"
                placeholder="ABCD2345"
                class="code-input"
                @input="pairCode = pairCode.toUpperCase()"
                @keyup.enter="submitPair"
              />
            </el-form-item>
            <p class="hint">
              在 Web 管理端「系统设置 → 设备配对」生成配对码，10 分钟内有效且仅可使用一次。
            </p>
            <el-button type="primary" class="submit" :loading="loading" @click="submitPair">配对并登录</el-button>
          </el-form>
        </el-tab-pane>

        <el-tab-pane name="local">
          <template #label><el-icon><FolderOpened /></el-icon><span>单机模式</span></template>
          <div class="local-panel">
            <p class="local-desc">
              无需 Docker / 外部数据库：客户端内置本地服务（H2 文件库），数据保存在用户目录，退出后保留。
            </p>
            <div class="runtime-status" :class="connection.runtime?.state ?? 'stopped'">
              <span class="dot" />
              <span>{{ localMessage || '本地服务未启动' }}</span>
            </div>
            <div class="inline-actions">
              <el-button type="primary" plain :icon="Refresh" :loading="loading" @click="startLocal">
                启动本地服务
              </el-button>
              <el-button v-if="connection.runtime?.state === 'ready'" @click="connection.stopLocalRuntime()">
                停止
              </el-button>
              <el-button link @click="native.openDataDir()">打开数据目录</el-button>
            </div>
            <el-divider />
            <el-form label-position="top" @submit.prevent="loginLocal">
              <el-form-item label="本地账号">
                <el-input v-model="accountName" placeholder="admin" autocomplete="username" />
              </el-form-item>
              <el-form-item label="口令">
                <el-input v-model="accountPassword" type="password" show-password autocomplete="current-password" @keyup.enter="loginLocal" />
              </el-form-item>
              <el-button type="primary" class="submit" :loading="loading" @click="loginLocal">登录本地实例</el-button>
            </el-form>
            <p class="hint">首次运行沿用种子账号 <code>admin / CloudAlbum@2026</code>，登录后请立即修改口令；本地服务仅绑定 127.0.0.1。</p>
          </div>
        </el-tab-pane>
      </el-tabs>

      <footer class="connect-footer">
        <span class="ca-muted">桌面端 v0.1.0 · Tauri 2</span>
        <span class="ca-muted">{{ isDesktop ? '原生能力已启用' : '浏览器模式（原生能力降级）' }}</span>
      </footer>
    </div>
  </div>
</template>

<style scoped>
.connect-shell {
  min-height: 100%;
  display: grid;
  place-items: center;
  padding: 28px;
  background:
    radial-gradient(1200px 600px at 15% 0%, #312e81 0%, transparent 58%),
    radial-gradient(900px 520px at 92% 92%, #0e7490 0%, transparent 55%),
    #0f172a;
}
.connect-card {
  width: min(560px, 100%);
  background: #fff;
  border-radius: 20px;
  padding: 28px 30px 20px;
  box-shadow: 0 30px 80px rgba(0, 0, 0, 0.35);
}
.brand {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 16px;
}
.brand-mark {
  width: 46px;
  height: 46px;
  border-radius: 14px;
  display: grid;
  place-items: center;
  font-weight: 800;
  color: #fff;
  background: linear-gradient(135deg, var(--ca-brand), #22d3ee);
}
h1 {
  margin: 0;
  font-size: 20px;
}
.brand p {
  margin: 4px 0 0;
  font-size: 12px;
}
.connect-tabs :deep(.el-tabs__item) {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}
.submit {
  width: 100%;
  margin-top: 10px;
}
.inline-actions {
  display: flex;
  align-items: center;
  gap: 12px;
  margin: 4px 0 8px;
}
.code-input :deep(input) {
  letter-spacing: 8px;
  font-size: 20px;
  font-family: ui-monospace, SFMono-Regular, Consolas, monospace;
  text-transform: uppercase;
}
.hint {
  margin: 10px 0 0;
  font-size: 12px;
  line-height: 1.7;
  color: var(--ca-muted);
}
.local-panel {
  padding-top: 4px;
}
.local-desc {
  font-size: 13px;
  line-height: 1.75;
  color: #374151;
  margin: 0 0 12px;
}
.runtime-status {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12px;
  padding: 9px 12px;
  border-radius: 9px;
  background: #f3f4f6;
  color: #4b5563;
  margin-bottom: 12px;
}
.runtime-status .dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: #9ca3af;
}
.runtime-status.ready .dot {
  background: #10b981;
}
.runtime-status.starting .dot {
  background: #f59e0b;
}
.runtime-status.failed .dot {
  background: #ef4444;
}
.connect-footer {
  display: flex;
  justify-content: space-between;
  margin-top: 18px;
  padding-top: 12px;
  border-top: 1px solid #f1f5f9;
  font-size: 11px;
}
</style>
