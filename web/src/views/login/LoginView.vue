<script setup lang="ts">
import { onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Lock } from '@element-plus/icons-vue'
import { authApi, type SetupStatus } from '@/api/modules/auth'
import { ApiError } from '@/api/http'
import { useAuthStore } from '@/stores/auth'

const auth = useAuthStore()
const router = useRouter()
const route = useRoute()
const loading = ref(false)
const errorText = ref('')
const setupStatus = ref<SetupStatus | null>(null)
const lockSeconds = ref(0)
const form = reactive({ username: 'admin', password: 'CloudAlbum@2026' })
let timer: number | undefined

const lockLabel = ref('')

function startLock(seconds: number): void {
  lockSeconds.value = seconds
  if (timer) window.clearInterval(timer)
  timer = window.setInterval(() => {
    lockSeconds.value = Math.max(0, lockSeconds.value - 1)
    if (lockSeconds.value <= 0) {
      lockLabel.value = ''
      if (timer) window.clearInterval(timer)
    } else {
      const minutes = Math.floor(lockSeconds.value / 60)
      const rest = lockSeconds.value % 60
      lockLabel.value = `${minutes} 分 ${String(rest).padStart(2, '0')} 秒`
    }
  }, 1000)
  const minutes = Math.floor(seconds / 60)
  const rest = seconds % 60
  lockLabel.value = `${minutes} 分 ${String(rest).padStart(2, '0')} 秒`
}

async function submit(): Promise<void> {
  if (lockSeconds.value > 0) return
  errorText.value = ''
  if (!form.username || !form.password) {
    errorText.value = '请输入用户名与口令'
    return
  }
  loading.value = true
  try {
    await auth.login(form.username, form.password)
    const redirect = typeof route.query.redirect === 'string' && /^\/(?!\/)/.test(route.query.redirect)
      ? route.query.redirect
      : '/'
    await router.replace(redirect)
  } catch (error) {
    const apiError = error instanceof ApiError ? error : null
    if (apiError?.status === 423 || apiError?.code === 'CA-ACC-004') {
      startLock(Math.max(apiError.retryAfter ?? 60, 30))
      errorText.value = '账号已临时锁定，请等待倒计时结束后重试。'
    } else if (apiError?.status === 401) {
      errorText.value = '用户名或密码错误。'
    } else if (apiError?.status === 403) {
      errorText.value = apiError.message
    } else {
      errorText.value = apiError?.message ?? '登录失败，请稍后重试。'
    }
  } finally {
    loading.value = false
  }
}

onMounted(async () => {
  try {
    setupStatus.value = await authApi.setupStatus()
  } catch {
    setupStatus.value = null
  }
})

onBeforeUnmount(() => {
  if (timer) window.clearInterval(timer)
})
</script>

<template>
  <div class="login-shell">
    <div class="login-card">
      <div class="brand">
        <div class="brand-mark">CA</div>
        <div>
          <h1>CloudAlbum</h1>
          <p class="ca-muted">自托管云相册 · 一处索引，多源存储</p>
        </div>
      </div>

      <el-alert
        v-if="setupStatus && !setupStatus.initialized"
        class="setup-alert"
        type="info"
        :closable="false"
        show-icon
        title="实例尚未初始化"
        description="首次使用需要创建管理员账号与默认媒体库。"
      >
        <template #default>
          <el-button type="primary" size="small" @click="router.push('/setup')">进入首启向导</el-button>
        </template>
      </el-alert>

      <el-form label-position="top" @submit.prevent="submit">
        <el-form-item label="用户名">
          <el-input v-model="form.username" size="large" placeholder="admin" autocomplete="username" />
        </el-form-item>
        <el-form-item label="口令">
          <el-input
            v-model="form.password"
            size="large"
            type="password"
            show-password
            placeholder="请输入口令"
            autocomplete="current-password"
            @keyup.enter="submit"
          />
        </el-form-item>

        <el-alert v-if="errorText" class="login-error" type="error" :closable="false" show-icon :title="errorText" />
        <el-alert
          v-if="lockSeconds > 0"
          class="login-error"
          type="warning"
          :closable="false"
          show-icon
          :title="`锁定剩余 ${lockLabel}`"
        />

        <el-button type="primary" size="large" class="submit" :loading="loading" :disabled="lockSeconds > 0" @click="submit">
          <el-icon v-if="lockSeconds > 0" style="margin-right: 6px"><Lock /></el-icon>
          {{ lockSeconds > 0 ? '已锁定' : '登录' }}
        </el-button>
      </el-form>

      <div class="hint">
        默认账号：<code>admin / CloudAlbum@2026</code> 或 <code>family / Family@2026</code>
      </div>
    </div>
    <p class="footer-note">CloudAlbum · 数据留在自己的存储与设备上</p>
  </div>
</template>

<style scoped>
.login-shell {
  min-height: 100%;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  background:
    radial-gradient(1200px 600px at 20% 0%, #312e81 0%, transparent 60%),
    radial-gradient(900px 500px at 90% 90%, #0e7490 0%, transparent 55%),
    #0f172a;
  padding: 24px;
  gap: 16px;
}
.login-card {
  width: min(420px, 100%);
  background: #fff;
  border-radius: 18px;
  padding: 30px;
  box-shadow: 0 30px 80px rgba(0, 0, 0, 0.35);
}
.brand {
  display: flex;
  gap: 12px;
  align-items: center;
  margin-bottom: 22px;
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
  font-size: 22px;
}
.brand p {
  margin: 3px 0 0;
  font-size: 12px;
}
.setup-alert {
  margin-bottom: 16px;
}
.login-error {
  margin-bottom: 12px;
}
.submit {
  width: 100%;
  margin-top: 4px;
}
.hint {
  margin-top: 18px;
  font-size: 12px;
  color: var(--ca-muted);
  text-align: center;
  line-height: 1.8;
}
code {
  background: #f3f4f6;
  padding: 1px 6px;
  border-radius: 4px;
}
.footer-note {
  color: rgba(255, 255, 255, 0.55);
  font-size: 11px;
}
</style>