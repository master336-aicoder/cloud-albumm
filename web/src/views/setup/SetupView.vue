<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Check, Picture } from '@element-plus/icons-vue'
import { authApi } from '@/api/modules/auth'
import { libraryApi } from '@/api/modules/library'
import { ApiError } from '@/api/http'
import { useAuthStore } from '@/stores/auth'

const router = useRouter()
const auth = useAuthStore()

const step = ref(0)
const checking = ref(true)
const submitting = ref(false)
const created = ref(false)
const errorText = ref('')
const scanLoading = ref(false)

const form = reactive({
  username: 'admin',
  displayName: '管理员',
  password: '',
  confirm: '',
  instanceName: 'CloudAlbum',
  libraryName: '我的相册'
})

const rules = {
  username: (value: string) => /^[a-zA-Z0-9_.-]{3,64}$/.test(value) || '用户名需 3–64 位，仅允许字母、数字与 _.-',
  password: (value: string) => /^(?=.*[A-Za-z])(?=.*\d).{10,128}$/.test(value) || '口令至少 10 位，且同时包含字母与数字',
  confirm: (value: string) => value === form.password || '两次输入的口令不一致'
}

function next(): void {
  errorText.value = ''
  if (step.value === 0) {
    const usernameError = rules.username(form.username)
    if (usernameError !== true) {
      errorText.value = usernameError
      return
    }
    const passwordError = rules.password(form.password)
    if (passwordError !== true) {
      errorText.value = passwordError
      return
    }
    const confirmError = rules.confirm(form.confirm)
    if (confirmError !== true) {
      errorText.value = confirmError
      return
    }
    step.value = 1
    return
  }
  if (step.value === 1) void submit()
}

async function submit(): Promise<void> {
  submitting.value = true
  errorText.value = ''
  try {
    const session = await authApi.setup({
      instanceName: form.instanceName.trim() || undefined,
      username: form.username.trim(),
      password: form.password,
      displayName: form.displayName.trim() || undefined,
      libraryName: form.libraryName.trim() || undefined
    })
    auth.applySession(session)
    created.value = true
    step.value = 2
    ElMessage.success('实例初始化完成')
  } catch (error) {
    if (error instanceof ApiError && error.code === 'CA-ACC-011') {
      errorText.value = '实例已完成初始化，正在返回登录页…'
      window.setTimeout(() => void router.replace('/login'), 1500)
    } else {
      errorText.value = error instanceof ApiError ? `${error.message}（${error.code}）` : '初始化失败，请稍后重试'
    }
  } finally {
    submitting.value = false
  }
}

async function scanAndEnter(): Promise<void> {
  scanLoading.value = true
  try {
    const libraries = await libraryApi.list()
    if (libraries[0]) {
      await libraryApi.scan(libraries[0].id)
      ElMessage.success('示例图库扫描已提交，缩略图会在后台生成')
    }
    await router.replace('/')
  } catch {
    await router.replace('/')
  } finally {
    scanLoading.value = false
  }
}

onMounted(async () => {
  try {
    const status = await authApi.setupStatus()
    if (status.initialized) {
      await router.replace('/login')
      return
    }
  } catch {
    // 状态接口不可用时仍允许提交，服务端会二次校验
  } finally {
    checking.value = false
  }
})
</script>

<template>
  <div class="setup-shell">
    <div class="setup-card">
      <header class="setup-head">
        <div class="brand-mark">CA</div>
        <div>
          <h1>欢迎使用 CloudAlbum</h1>
          <p class="ca-muted">三步完成实例初始化；所有照片仍留在原有存储。</p>
        </div>
      </header>

      <el-skeleton v-if="checking" :rows="5" animated />

      <template v-else>
        <el-steps :active="step" finish-status="success" align-center class="steps">
          <el-step title="管理员账号" description="创建 OWNER" />
          <el-step title="实例与媒体库" description="命名与默认图库" />
          <el-step title="完成" description="开始使用" />
        </el-steps>

        <el-alert v-if="errorText" class="setup-error" type="error" :closable="false" show-icon :title="errorText" />

        <el-form v-if="step === 0" label-position="top" @submit.prevent="next">
          <el-form-item label="管理员用户名" required>
            <el-input v-model="form.username" size="large" autocomplete="username" />
            <div class="form-tip">3–64 位，仅允许字母、数字与 _ . -</div>
          </el-form-item>
          <el-form-item label="显示名称">
            <el-input v-model="form.displayName" size="large" />
          </el-form-item>
          <el-form-item label="口令" required>
            <el-input v-model="form.password" type="password" show-password size="large" autocomplete="new-password" />
            <div class="form-tip">至少 10 位，且同时包含字母与数字</div>
          </el-form-item>
          <el-form-item label="确认口令" required>
            <el-input v-model="form.confirm" type="password" show-password size="large" autocomplete="new-password" @keyup.enter="next" />
          </el-form-item>
        </el-form>

        <el-form v-else-if="step === 1" label-position="top" @submit.prevent="next">
          <el-form-item label="实例名称">
            <el-input v-model="form.instanceName" size="large" placeholder="CloudAlbum" />
          </el-form-item>
          <el-form-item label="默认媒体库名称">
            <el-input v-model="form.libraryName" size="large" placeholder="我的相册" />
          </el-form-item>
          <div class="defaults">
            <p>将自动创建：</p>
            <ul>
              <li><b>本地演示图库</b> 存储后端（根路径 <code>./data/sample-photos</code>）</li>
              <li><b>{{ form.libraryName || '我的相册' }}</b> 媒体库并挂载上述后端</li>
              <li>家庭组与 OWNER 成员关系</li>
            </ul>
            <p class="ca-muted">可在「存储设置 / 媒体库」中随时新增真实磁盘或远端协议。</p>
          </div>
        </el-form>

        <div v-else class="done">
          <el-result icon="success" title="初始化完成" :sub-title="`管理员 ${form.username} 已创建，媒体库「${form.libraryName}」已就绪。`">
            <template #extra>
              <el-button :icon="Picture" :loading="scanLoading" type="primary" @click="scanAndEnter">扫描示例图库并进入</el-button>
              <el-button @click="router.replace('/')">直接进入</el-button>
            </template>
          </el-result>
        </div>

        <footer v-if="step < 2" class="setup-actions">
          <el-button v-if="step > 0" @click="step -= 1">上一步</el-button>
          <div class="spacer" />
          <el-button type="primary" :loading="submitting" @click="next">
            {{ step === 0 ? '下一步' : '完成初始化' }}
          </el-button>
        </footer>
      </template>
    </div>
  </div>
</template>

<style scoped>
.setup-shell {
  min-height: 100%;
  display: grid;
  place-items: center;
  padding: 24px;
  background:
    radial-gradient(900px 500px at 10% 0%, rgba(99, 102, 241, 0.16), transparent 55%),
    radial-gradient(900px 500px at 90% 100%, rgba(14, 116, 144, 0.14), transparent 55%),
    #f5f6fa;
}
.setup-card {
  width: min(680px, 100%);
  background: #fff;
  border-radius: 18px;
  padding: 30px;
  box-shadow: 0 24px 60px rgba(15, 23, 42, 0.12);
}
.setup-head {
  display: flex;
  gap: 12px;
  align-items: center;
  margin-bottom: 22px;
}
.brand-mark {
  width: 44px;
  height: 44px;
  border-radius: 13px;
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
.setup-head p {
  margin: 4px 0 0;
  font-size: 12px;
}
.steps {
  margin-bottom: 26px;
}
.setup-error {
  margin-bottom: 16px;
}
.form-tip {
  font-size: 11px;
  color: var(--ca-muted);
  margin-top: 4px;
}
.defaults {
  background: #f8fafc;
  border: 1px solid var(--ca-border);
  border-radius: 10px;
  padding: 12px 16px;
  font-size: 12px;
  color: #475569;
  line-height: 1.8;
}
.defaults p {
  margin: 0;
}
.defaults ul {
  margin: 4px 0;
  padding-left: 18px;
}
code {
  background: #eef2ff;
  padding: 1px 5px;
  border-radius: 4px;
}
.setup-actions {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-top: 22px;
}
.spacer {
  flex: 1;
}
@media (max-width: 767px) {
  .setup-card {
    padding: 20px;
  }
}
</style>